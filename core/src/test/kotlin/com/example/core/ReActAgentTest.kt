package com.example.core
import com.example.core.agent.Agent
import com.example.core.agent.PlanApproval
import com.example.core.agent.PlanSnapshot
import com.example.core.agent.ReActAgent
import com.example.core.llm.LlmClient
import com.example.core.llm.LlmResponse
import com.example.core.message.Role
import com.example.core.message.ToolCall
import com.example.core.message.HumanMessage
import com.example.core.message.Message
import com.example.core.tool.ToolFailure
import com.example.core.tool.ToolOutput
import com.example.core.tool.ToolSpec
import com.example.core.tool.ToolRegistry

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

class ReActAgentTest {

    private class FakeClient(private val responses: List<LlmResponse>) : LlmClient {
        var callCount = 0
        val receivedMessages = mutableListOf<List<Message>>()
        val receivedTools = mutableListOf<List<ToolSpec>>()

        override fun chat(messages: List<Message>, tools: List<ToolSpec>, onToken: (String) -> Unit): LlmResponse {
            receivedMessages.add(messages.toList())
            receivedTools.add(tools.toList())
            return responses.getOrNull(callCount++) ?: LlmResponse("done")
        }
    }

    @Test
    fun `stops when no tool calls`() {
        val client = FakeClient(listOf(LlmResponse("answer")))
        val agent: Agent = ReActAgent(client, ToolRegistry())

        val result = agent.run("question")

        assertEquals("answer", result.answer)
        assertEquals(1, client.callCount)
        assertEquals(1, result.steps)
        // 最终回答也要作为 AIMessage 写进对话，否则下一轮请求的历史里会缺少上一轮的回答。
        assertEquals(Role.ASSISTANT, result.messages.last().role)
        assertEquals("answer", result.messages.last().content)
    }

    /** 同一批里「新计划 + 写操作」：写操作必须被闸门丢掉，计划本身照常执行。 */
    @Test
    fun `blocks write calls in the batch that introduces a plan`() {
        val registry = ToolRegistry()
        var writes = 0
        registry.register(ToolSpec("todo_write", "plan", mapOf("items" to ToolSpec.ParameterSpec()))) { "计划已保存" }
        registry.register(ToolSpec("write_demo", "write", mapOf("text" to ToolSpec.ParameterSpec()))) {
            writes++
            "written"
        }

        val client = FakeClient(
            listOf(
                LlmResponse(
                    "",
                    listOf(
                        ToolCall("1", "todo_write", """{"items":"[ ] 读代码\n[ ] 改实现\n[ ] 跑测试"}"""),
                        ToolCall("2", "write_demo", """{"text":"x"}"""),
                    ),
                ),
                LlmResponse("final answer"),
            ),
        )

        ReActAgent(client, registry).run("do it")

        assertEquals(0, writes)
    }

    /**
     * 计划只是推进（勾状态、条目不变多）时写操作照常执行，不能把正常推进拦成多一轮。
     *
     * 推进发生在用户回应之后：第一轮写出计划就该停在这里等确认，
     * 下一次 run 才是「用户已回应」，这时同一批里勾进度 + 改文件应当放行。
     */
    @Test
    fun `allows writes when the plan only progresses after the user responds`() {
        val registry = ToolRegistry()
        var writes = 0
        registry.register(ToolSpec("todo_write", "plan", mapOf("items" to ToolSpec.ParameterSpec()))) { "计划已保存" }
        registry.register(ToolSpec("write_demo", "write", mapOf("text" to ToolSpec.ParameterSpec()))) {
            writes++
            "written"
        }

        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "todo_write", """{"items":"[ ] a\n[ ] b\n[ ] c"}"""))),
                LlmResponse("计划写好了，等你确认"),
                // 用户回应后的同一批：勾掉一步再继续改文件，属于已确认计划内的推进。
                LlmResponse(
                    "",
                    listOf(
                        ToolCall("2", "todo_write", """{"items":"[x] a\n[~] b\n[ ] c"}"""),
                        ToolCall("3", "write_demo", """{"text":"x"}"""),
                    ),
                ),
                LlmResponse("final answer"),
            ),
        )
        val agent: Agent = ReActAgent(client, registry)

        agent.run("do it")
        agent.run("开始执行")

        assertEquals(1, writes)
    }

    /**
     * 同一条命令在下一轮必须真正重跑。
     *
     * 旧的行为按「工具名 + 参数」缓存成功结果：改完代码再跑同一条 `mvn compile`，
     * 拿到的是上一次的日志（实测连「已省略 N 行」都一模一样），模型据此宣布验证通过。
     */
    @Test
    fun `never reuses a command result across turns`() {
        val registry = ToolRegistry()
        var runs = 0
        registry.register(
            ToolSpec("run_command", "Run a command", mapOf("command" to ToolSpec.ParameterSpec())),
        ) { _ ->
            runs++
            "BUILD SUCCESS $runs"
        }

        val command = """{"command":"mvn -o -q compile"}"""
        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "run_command", command))),
                LlmResponse("编译通过"),
                LlmResponse("", listOf(ToolCall("2", "run_command", command))),
                LlmResponse("再次通过"),
            ),
        )
        val agent: Agent = ReActAgent(client, registry)

        agent.run("编译")
        agent.run("重新编译")

        assertEquals(2, runs)
    }

    @Test
    fun `executes tool calls in sequence`() {
        val registry = ToolRegistry()
        var executed = false
        registry.register(
            ToolSpec("echo", "Echo text", mapOf("text" to ToolSpec.ParameterSpec())),
        ) { args ->
            executed = true
            "echo: ${args["text"]}"
        }

        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "echo", """{"text":"hello"}"""))),
                LlmResponse("final answer"),
            ),
        )
        val agent: Agent = ReActAgent(client, registry)

        val result = agent.run("question")

        assertTrue(executed)
        assertEquals("final answer", result.answer)
        assertEquals(2, client.callCount)
        assertTrue(result.messages.any { it.role == Role.TOOL && it.content == "echo: hello" })
    }

    @Test
    fun `respects max steps`() {
        val infiniteTool = LlmResponse("", listOf(ToolCall("1", "unknown", "{}")))
        val client = FakeClient(List(20) { infiniteTool })
        val agent: Agent = ReActAgent(client, ToolRegistry(), maxSteps = 3)

        val result = agent.run("question")

        assertEquals(3, result.steps)
        assertEquals(3, client.callCount)
    }

    /**
     * 收尾轮不下发任何工具：只靠提示词劝不住。
     *
     * 实测 explorer 第 12 步的 thinking 是「system hint says enough info, but let me do a couple
     * final targeted reads」，正文为空又继续要 search_code / read_file——这一轮的调用不会执行，
     * 于是子代理交回空结论被判失败，前 11 步的取证全丢。从协议层拿掉工具表，模型只能写文本。
     */
    @Test
    fun `final round is requested without tools`() {
        val registry = ToolRegistry()
        registry.register(ToolSpec("read_file", "read a file", mapOf("path" to ToolSpec.ParameterSpec()))) { "内容" }
        val client = FakeClient(
            List(6) { i -> LlmResponse("", listOf(ToolCall("$i", "read_file", """{"path":"A.kt"}"""))) },
        )
        val agent: Agent = ReActAgent(client, registry, maxSteps = 3)

        agent.run("question")

        // 前两步照常带着工具表，第三步（收尾）清空，并在正文尾声明「工具已关闭」。
        assertTrue(client.receivedTools[0].isNotEmpty())
        assertTrue(client.receivedTools[1].isNotEmpty())
        assertTrue(client.receivedTools[2].isEmpty())
        assertTrue(client.receivedMessages[2].any { it.content?.contains("本轮工具已关闭") == true })
    }

    /**
     * 软上限提示要写出剩余步数。
     *
     * 只说「已经很多步」时模型会按原节奏继续读（实测第 8 步收到提示后仍读到第 12 步）；
     * 把「还剩几步、用完只能写结论」写出来，它才开始收敛。
     */
    @Test
    fun `soft step hint carries the remaining step count`() {
        val registry = ToolRegistry()
        registry.register(ToolSpec("read_file", "read a file", mapOf("path" to ToolSpec.ParameterSpec()))) { args ->
            // 每轮输出都不同，避开「无收获」判定，否则提示会提前变成强制收尾。
            "文件内容：${args["path"]} —— 这里是一段足够长的正文，用来避开输出指纹去重。"
        }
        val client = FakeClient(
            // 路径用字母而不是数字：数字会被结果指纹归一化抹掉，两轮就变成「同一份输出」。
            List(8) { i -> LlmResponse("", listOf(ToolCall("$i", "read_file", """{"path":"F${('a' + i)}.kt"}"""))) },
        )
        val agent: Agent = ReActAgent(client, registry, maxSteps = 12, softSteps = 8)

        agent.run("question")

        // 第 8 步的请求（下标 7）带软上限提示：距硬上限 12 步还剩 4 步。
        assertTrue(client.receivedMessages[7].any { it.content?.contains("还剩 4 步") == true })
    }

    /**
     * 收尾轮正文为空时用已执行的工具清单兜底。
     *
     * 子代理的成败就看 answer 是否为空（`ExplorerSubAgent.report`）：空串会把十几步的取证
     * 一起丢掉，编排器连「看过哪里」都问不出来。兜底只交回工具名与目标，不伪造结论。
     */
    @Test
    fun `summarizes executed tools when the final round has no text`() {
        val registry = ToolRegistry()
        registry.register(ToolSpec("read_file", "read a file", mapOf("path" to ToolSpec.ParameterSpec()))) { "内容" }
        val client = FakeClient(
            List(6) { i -> LlmResponse("", listOf(ToolCall("$i", "read_file", """{"path":"A.kt"}"""))) },
        )
        val agent: Agent = ReActAgent(client, registry, maxSteps = 3)

        val result = agent.run("question")

        assertTrue(result.answer.contains("框架补写"))
        assertTrue(result.answer.contains("read_file A.kt"))
        // 收尾轮的调用不执行：assistant 里带 tool_calls 却没有对应的 tool 结果，网关会判 400。
        assertEquals(2, result.messages.count { it.role == Role.TOOL })
    }

    @Test
    fun `stops repeating when tool output never changes`() {
        val registry = ToolRegistry()
        var executed = 0
        registry.register(
            ToolSpec("poll", "Poll endpoint", mapOf("q" to ToolSpec.ParameterSpec())),
        ) { _ ->
            // 参数每轮都不同（绕过「完全相同调用」的去重），但输出结构一模一样。
            // 数字会被指纹归一化掉，因此这仍然是「没有新信息」。
            executed++
            "http=404 time=${executed}.123456 0000000 { \"timestamp\": 17960089$executed }"
        }
        // 第 1 轮是新输出，之后每轮都只是重复：连着两轮无收获就提示，三轮直接收尾。
        // 比原来「同一份结果出现 5 次才停」更早——实测这类轮次就是纯浪费。
        val client = FakeClient(List(4) { i -> LlmResponse("", listOf(ToolCall("$i", "poll", """{"q":"$i"}"""))) })
        val agent: Agent = ReActAgent(client, registry, maxSteps = 25, softSteps = 15)

        val result = agent.run("question")

        assertEquals(4, executed)
        assertEquals(5, result.steps)
        assertEquals(5, client.callCount)
        // 收尾轮要求「只总结、不执行工具」。
        assertTrue(client.receivedMessages.last().any { it.content?.contains("本轮必须结束") == true })
        assertEquals("done", result.answer)
    }

    /**
     * 输出本身几乎没有信息量（空串、一句状态用语）时，整轮都应该算「没有收获」。
     *
     * 对应实测里的浪费形态：连着几次 `mvn -q` 参数各不相同、输出全是同一句无输出，
     * 单条结果太短，指纹比对根本不会给它计数。
     */
    @Test
    fun `counts rounds that produce no information at all`() {
        val registry = ToolRegistry()
        var executed = 0
        registry.register(
            ToolSpec("quiet_cmd", "Silent command", mapOf("arg" to ToolSpec.ParameterSpec())),
        ) { _ ->
            executed++
            ""
        }
        val client = FakeClient(List(3) { i -> LlmResponse("", listOf(ToolCall("$i", "quiet_cmd", """{"arg":"$i"}"""))) })
        val agent: Agent = ReActAgent(client, registry, maxSteps = 25, softSteps = 15)

        val result = agent.run("question")

        // 每轮都是空输出：第 2 轮提示、第 3 轮收尾。
        assertEquals(3, executed)
        assertEquals(4, result.steps)
        assertTrue(client.receivedMessages[2].any { it.content?.contains("没有带来任何新信息") == true })
        assertEquals("done", result.answer)
    }

    /**
     * 零命中的搜索结果同样是「没有收获」。
     *
     * 实测浪费形态：搜 `cors|CORS|跨域` 零命中 → 换个词再搜 → 仍然零命中，来回好几轮；
     * 这类输出长度够长、每次又都不同，按指纹判重永远抓不到，于是每轮都被当成一步进展。
     */
    @Test
    fun `counts zero-hit searches as no information`() {
        val registry = ToolRegistry()
        var executed = 0
        registry.register(
            ToolSpec("search_code", "Search text", mapOf("query" to ToolSpec.ParameterSpec())),
        ) { _ ->
            executed++
            ToolOutput(
                "(没有匹配结果)\n\n[搜索范围：src——只在这个范围内搜过]\n（零命中就是结论）",
                noNewInfo = true,
            )
        }
        val client = FakeClient(List(3) { i -> LlmResponse("", listOf(ToolCall("$i", "search_code", """{"query":"q$i"}"""))) })
        val agent: Agent = ReActAgent(client, registry, maxSteps = 25, softSteps = 15)

        val result = agent.run("question")

        // 第 2 轮就要求换思路，第 3 轮判定无收获并收尾。
        assertEquals(3, executed)
        assertEquals(4, result.steps)
        assertTrue(client.receivedMessages[2].any { it.content?.contains("没有带来任何新信息") == true })
    }

    /**
     * 成功的写操作永远算进展，哪怕回执文案逐字相同。
     *
     * 同一文件连改三处时，回执只是行号不同，而指纹会把数字抹掉——
     * 若把它算进「无收获」，正常修改中段就会被当成死循环收尾。
     */
    @Test
    fun `successful writes always count as progress`() {
        val registry = ToolRegistry()
        var executed = 0
        registry.register(
            ToolSpec("apply_edit", "Edit a line", mapOf("n" to ToolSpec.ParameterSpec())),
        ) { args ->
            executed++
            "已更新 A.java（第 ${args["n"]} 行）\n位置：A.java:${args["n"]}"
        }
        val client = FakeClient(List(6) { i -> LlmResponse("", listOf(ToolCall("$i", "apply_edit", """{"n":"$i"}"""))) })
        val agent: Agent = ReActAgent(client, registry, maxSteps = 25, softSteps = 15)

        agent.run("question")

        // 6 轮全部真正执行：没有一轮被判为「无收获」。
        assertEquals(6, executed)
    }

    /**
     * 工具已经给出结论后，同类取证不再执行。
     *
     * 对应实测里的浪费形态：project_dependencies 第 2 轮就报了「0 个依赖 + 项目模型未同步」，
     * 之后模型又读 .iml、`ls ~/.m2`、换 filter 再查，把同一件事实验了七遍。
     */
    @Test
    fun `short-circuits dependency probing after a conclusive answer`() {
        val registry = ToolRegistry()
        // 只读工具会并发执行（见 ReActAgent 的 resolveToolCalls），计数器必须是原子的，
        // 否则两条 read_file 同时执行时会丢一次自增，测试偶发失败。
        val probes = AtomicInteger()
        val reads = AtomicInteger()
        registry.register(
            ToolSpec("project_dependencies", "List deps", mapOf("filter" to ToolSpec.ParameterSpec())),
        ) { _ ->
            probes.incrementAndGet()
            ToolOutput(
                "模块依赖共 0 个\n模块 classpath 里一个库都没有：项目模型没导入成功。",
                conclusive = true,
            )
        }
        registry.register(ToolSpec("read_file", "Read file", mapOf("path" to ToolSpec.ParameterSpec()))) { _ ->
            reads.incrementAndGet()
            "文件内容"
        }

        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "project_dependencies", """{"filter":"spring"}"""))),
                LlmResponse(
                    "",
                    listOf(
                        ToolCall("2", "read_file", """{"path":"app.iml"}"""),
                        ToolCall("3", "read_file", """{"path":"src/A.java"}"""),
                        // 带 pattern 问的是另一个问题（「pom 里声明了没」），不该被结论闸门拦掉。
                        ToolCall("4", "read_file", """{"path":"pom.xml","pattern":"starter-security"}"""),
                    ),
                ),
                LlmResponse("final answer"),
            ),
        )

        val result = ReActAgent(client, registry).run("why cannot resolve")

        // 零命中只查一次；.iml 取证被拦下，普通源码文件与带 pattern 的搜串照读。
        assertEquals(1, probes.get())
        assertEquals(2, reads.get())
        val receipt = result.messages.mapNotNull { it.content }.first { "已经就这件事给出结论" in it }
        // 回执只说「别重复了」，不把结论原文再贴一遍：同一份证据不该付两次 token。
        assertFalse(receipt.contains("模块 classpath 里一个库都没有"))
        assertTrue(receipt.contains("不必执行"))
    }

    /**
     * 结论短路只在结论后的几步内生效，之后放行。
     *
     * 用户可能在结论给出后重新导入了项目模型，这时同一份取证会得出不同答案；
     * 永久封死就再没有拿到新结果的机会。但窗口也不能只有一步：实测结论往往与一批
     * 「再确认一下」的读取排在同一批或多走一步，只拦一步时后面照样把文件读满。
     */
    @Test
    fun `lets the model re-probe once the conclusion window expires`() {
        val registry = ToolRegistry()
        val probes = AtomicInteger()
        val reads = AtomicInteger()
        registry.register(
            ToolSpec("project_dependencies", "List deps", mapOf("filter" to ToolSpec.ParameterSpec())),
        ) { _ ->
            probes.incrementAndGet()
            ToolOutput("模块 classpath 里一个库都没有", conclusive = true)
        }
        registry.register(ToolSpec("read_file", "Read file", mapOf("path" to ToolSpec.ParameterSpec()))) { _ ->
            val n = reads.incrementAndGet()
            "文件内容{$n}"
        }

        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "project_dependencies", """{"filter":"spring"}"""))),
                // 第 2、3、4 步都在窗口内（CONCLUSION_WINDOW = 3）：全部被拦。
                // 换文件名而不是换行范围：同参数的重复调用会被逐字节判重拦掉，混淆了要验证的这道门。
                LlmResponse("", listOf(ToolCall("2", "read_file", """{"path":"a.iml"}"""))),
                LlmResponse("", listOf(ToolCall("3", "read_file", """{"path":"b.iml"}"""))),
                LlmResponse("", listOf(ToolCall("4", "read_file", """{"path":"c.iml"}"""))),
                // 窗口已过期（第 5 步）：放行。
                LlmResponse("", listOf(ToolCall("5", "read_file", """{"path":"d.iml"}"""))),
                LlmResponse("final answer"),
            ),
        )

        ReActAgent(client, registry).run("why cannot resolve")

        assertEquals(1, probes.get())
        assertEquals(1, reads.get())
    }

    /**
     * 结论之后整份读构建脚本属同类取证，按行范围或按关键字取一段照读。
     *
     * 实测：project_dependencies 报零依赖后紧接一步整份读 pom（4.3k 字符），
     * 而声明已经在工具输出里；反过来，准备改动构建脚本时的定点读不该被拦。
     */
    @Test
    fun `blocks bulk reads of build scripts after a conclusive answer`() {
        val registry = ToolRegistry()
        registry.register(
            ToolSpec("project_dependencies", "List deps", mapOf("filter" to ToolSpec.ParameterSpec())),
        ) { _ -> ToolOutput("模块 classpath 里一个库都没有", conclusive = true) }
        var reads = 0
        registry.register(
            ToolSpec(
                "read_file",
                "Read file",
                mapOf(
                    "path" to ToolSpec.ParameterSpec(),
                    "range" to ToolSpec.ParameterSpec(),
                    "pattern" to ToolSpec.ParameterSpec(),
                ),
            ),
        ) { _ ->
            reads++
            "文件内容"
        }

        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "project_dependencies", """{"filter":"spring"}"""))),
                LlmResponse(
                    "",
                    listOf(
                        ToolCall("2", "read_file", """{"path":"pom.xml"}"""),
                        ToolCall("3", "read_file", """{"path":"pom.xml","range":"1-40"}"""),
                        ToolCall("4", "read_file", """{"path":"build.gradle"}"""),
                    ),
                ),
                LlmResponse("final answer"),
            ),
        )

        ReActAgent(client, registry).run("why cannot resolve")

        // 整份读被拦下，带 range 的定点读照执行。
        assertEquals(1, reads)
    }

    /**
     * 结论刚出时跑测试：照常执行，但结果里补一句「这不能反证」。
     *
     * 对应实测里的浪费形态：已确认「IDE 模型未同步」后，模型仍把 57 个用例全跑了一遍来自证，
     * 结论一个字没变。不拦执行（改过代码确实要验证），只把这一点说清楚。
     */
    @Test
    fun `marks build self-check that runs right after a conclusive answer`() {
        val registry = ToolRegistry()
        registry.register(
            ToolSpec("project_dependencies", "List deps", mapOf("filter" to ToolSpec.ParameterSpec())),
        ) { _ -> ToolOutput("模块 classpath 里一个库都没有", conclusive = true) }
        var ran = 0
        registry.register(ToolSpec("run_tests", "Run tests", mapOf("target" to ToolSpec.ParameterSpec()))) { _ ->
            ran++
            "57 tests passed"
        }

        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "project_dependencies", """{"filter":"spring"}"""))),
                LlmResponse("", listOf(ToolCall("2", "run_tests", """{"target":"*"}"""))),
                LlmResponse("final answer"),
            ),
        )

        val result = ReActAgent(client, registry).run("why cannot resolve")

        // 照常执行：改动后确实需要验证，这里只加提醒，不拦。
        assertEquals(1, ran)
        val toolMessage = result.messages.first { it.role == Role.TOOL && it.content?.contains("57 tests passed") == true }
        assertTrue(toolMessage.content!!.contains("与 IDE 索引是否同步无关"))
    }

    /**
     * 同一文件的同一行段反复读，计入停滞。
     *
     * 逐字节判重兜不住这种形态：参数确实不同（换了 pattern），但拿到的还是同一行段的同一件事。
     * 注意 range 必须固定——range 一变就是另一份证据了（见下一条用例）。
     */
    @Test
    fun `counts repeated reads of the same range as stagnation`() {
        val registry = ToolRegistry()
        var reads = 0
        registry.register(
            ToolSpec(
                "read_file",
                "Read file",
                mapOf(
                    "path" to ToolSpec.ParameterSpec(),
                    "range" to ToolSpec.ParameterSpec(),
                    "pattern" to ToolSpec.ParameterSpec(),
                ),
            ),
        ) { args ->
            reads++
            // 每次输出都不同（连数字抹掉后也不同）：让结果指纹不参与判定，单独验证「同一目标」这一道。
            val marker = 'a' + reads
            "$marker pattern=${args["pattern"]} " + "内容".repeat(100)
        }

        val patterns = listOf("csrf", "permitAll", "formLogin", "cors", "headers", "session")
        val client = FakeClient(
            List(6) { i ->
                LlmResponse(
                    "",
                    listOf(
                        ToolCall(
                            "$i", "read_file",
                            """{"path":"app.iml","range":"120-180","pattern":"${patterns[i]}"}""",
                        ),
                    ),
                )
            },
        )

        val result = ReActAgent(client, registry, maxSteps = 25, softSteps = 15).run("question")

        // 第 3 次开始提示换目标，第 5 次判定停滞：第 5 次仍然执行，第 6 轮收尾不再执行。
        assertEquals(5, reads)
        assertEquals(6, result.steps)
        assertTrue(client.receivedMessages[3].any { it.content?.contains("同一个目标") == true })
    }

    /**
     * 同一文件的不同行段是不同目标：分段精读大文件不该被判成绕圈。
     *
     * 实测读一份 1969 行的文件，1-400 / 401-800 … 第 5 段就撞上停滞判定，
     * 整轮被强制收尾、工具表被清空，模型只剩一段「工具已关闭」的收尾提示。
     */
    @Test
    fun `does not count different ranges of one file as stagnation`() {
        val registry = ToolRegistry()
        var reads = 0
        registry.register(
            ToolSpec(
                "read_file",
                "Read file",
                mapOf("path" to ToolSpec.ParameterSpec(), "range" to ToolSpec.ParameterSpec()),
            ),
        ) { args ->
            reads++
            val marker = 'a' + reads
            "$marker range=${args["range"]} " + "内容".repeat(100)
        }

        val client = FakeClient(
            List(6) { i ->
                val from = i * 400 + 1
                LlmResponse("", listOf(ToolCall("$i", "read_file", """{"path":"big.kt","range":"$from-${from + 399}"}""")))
            },
        )

        val result = ReActAgent(client, registry, maxSteps = 25, softSteps = 15).run("question")

        // 六段全部执行，且没有任何一轮被注入「同一个目标」的提示。
        assertEquals(6, reads)
        assertTrue(client.receivedMessages.none { it.any { m -> m.content?.contains("同一个目标") == true } })
    }

    /**
     * `read_file` 换个 pattern 再问一遍，仍是同一份证据。
     *
     * 实测同一份 89 行的配置类被读了三次：整读 → pattern 查关键字 → 换 pattern 再查。
     * 旧判定把 pattern 算进目标键，三次都被当成「不同目标」，第 3 次零命中还被当成新发现。
     */
    @Test
    fun `counts reads with different patterns as the same target`() {
        val registry = ToolRegistry()
        var reads = 0
        registry.register(
            ToolSpec(
                "read_file",
                "Read file",
                mapOf("path" to ToolSpec.ParameterSpec(), "pattern" to ToolSpec.ParameterSpec()),
            ),
        ) { args ->
            reads++
            // 每次输出连数字抹掉后也不同：让结果指纹不参与判定，单独验证「同一目标」这一道。
            val marker = 'a' + reads
            "$marker pattern=${args["pattern"]} " + "内容".repeat(100)
        }

        val patterns = listOf("PUBLIC_PATHS", "anyRequest", "csrf", "permitAll", "formLogin", "cors")
        val client = FakeClient(
            List(6) { i ->
                LlmResponse(
                    "",
                    listOf(ToolCall("$i", "read_file", """{"path":"SecurityConfig.java","pattern":"${patterns[i]}"}""")),
                )
            },
        )

        val result = ReActAgent(client, registry, maxSteps = 25, softSteps = 15).run("question")

        // 与「同文件不同行段」一致：第 3 次提示换目标，第 5 次判定停滞，第 6 轮不再执行。
        assertEquals(5, reads)
        assertEquals(6, result.steps)
        assertTrue(client.receivedMessages[3].any { it.content?.contains("同一个目标") == true })
    }

    @Test
    fun `soft step limit asks to converge before the hard cap`() {
        val infinite = LlmResponse("", listOf(ToolCall("1", "unknown", "{}")))
        val client = FakeClient(List(20) { infinite })
        val agent: Agent = ReActAgent(client, ToolRegistry(), maxSteps = 10, softSteps = 3)

        agent.run("question")

        // 前两轮不注入提示，第 3 轮开始要求收敛。
        assertTrue(client.receivedMessages[1].none { it.content?.contains("先回顾已有输出") == true })
        assertTrue(client.receivedMessages[2].any { it.content?.contains("先回顾已有输出") == true })
    }

    /**
     * 收敛提示不能把「需要用户拍板」一起禁掉。
     *
     * 实测模型把它读成「这一轮不许再调工具」，于是把「A 还是 B」写进正文末尾：
     * 界面上没有可点的选项，用户从输入框回答会被当成新一轮任务。
     */
    @Test
    fun `soft step hint still allows asking the user`() {
        val infinite = LlmResponse("", listOf(ToolCall("1", "unknown", "{}")))
        val client = FakeClient(List(20) { infinite })
        val agent: Agent = ReActAgent(client, ToolRegistry(), maxSteps = 10, softSteps = 3)

        agent.run("question")

        val hint = client.receivedMessages[2].last().content.orEmpty()
        assertTrue(hint.contains("ask_user"))
        assertTrue(hint.contains("不要写成正文末尾"))
    }

    /**
     * 提示挂在最后一条工具结果尾部，而不是再追加一条 System。
     *
     * 追加 System 会让这次请求多出一条尾部消息：网关若把散落的 System 归并回头部，
     * 从第一个字节起就和上一次对不上，整段前缀缓存作废。并进正文只动尾巴。
     */
    @Test
    fun `soft step hint rides on the last tool message`() {
        val infinite = LlmResponse("", listOf(ToolCall("1", "unknown", "{}")))
        val client = FakeClient(List(20) { infinite })
        val agent: Agent = ReActAgent(client, ToolRegistry(), maxSteps = 10, softSteps = 3)

        agent.run("question")

        val request = client.receivedMessages[2]
        // 尾部仍是 tool 消息本身，提示并进了它的正文。
        assertEquals(Role.TOOL, request.last().role)
        assertTrue(request.last().content.orEmpty().endsWith("</system_hint>"))
        assertEquals(0, request.count { it.role == Role.SYSTEM })

        // 提示不进历史：下一次请求里只有本次这一条，上一步的工具回执仍是原文。
        assertEquals(1, client.receivedMessages[3].count { it.content?.contains("<system_hint>") == true })
    }

    /**
     * 看图之后的那一步，提示要挂在补出来的那条带图用户消息上。
     *
     * 工具读图后 agent 会在 tool 消息之后补一条 synthetic 用户消息，那一步的尾部就不是 tool。
     * 若这里退回「追加 System」，Claude 类协议会把 System 搬到 prompt 最前面（system 是顶层字段），
     * 整段前缀当场作废——正好是这次改动要消除的形态。
     */
    @Test
    fun `hint rides on the synthetic image note`() {
        val registry = ToolRegistry()
        registry.register(ToolSpec("read_image", "读图", mapOf("path" to ToolSpec.ParameterSpec()))) {
            ToolOutput("已读取", images = listOf("data:image/png;base64,AAA"))
        }
        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "read_image", """{"path":"a.png"}"""))),
                LlmResponse("done"),
            ),
        )
        val agent: Agent = ReActAgent(client, registry, maxSteps = 10, softSteps = 2)

        val result = agent.run("这是啥")

        // 第 2 步尾部是「上面这张图…」：提示并进它，图片仍随它发出。
        val request = client.receivedMessages[1]
        assertEquals(Role.USER, request.last().role)
        val note = request.last() as HumanMessage
        assertTrue(note.images.isNotEmpty())
        assertTrue(note.content.startsWith("（上面这张图由 read_image 读取）"))
        assertTrue(note.content.endsWith("</system_hint>"))
        assertEquals(0, request.count { it.role == Role.SYSTEM })
        // 落盘/重放用的历史仍是原文：提示不进任何一条消息。
        assertTrue(result.messages.none { it.content?.contains("<system_hint>") == true })
    }

    @Test
    fun `tool failure is reported with ok false`() {
        val registry = ToolRegistry()
        registry.register(
            ToolSpec("boom", "Fails", emptyMap()),
        ) { throw ToolFailure("exitCode=1\n编译失败") }

        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "boom", "{}"))),
                LlmResponse("换个思路"),
            ),
        )
        val agent: Agent = ReActAgent(client, registry)

        val result = agent.run("question")

        // 失败内容原样进入 tool 消息，不带 "Tool 'x' failed:" 前缀。
        assertTrue(result.messages.any { it.role == Role.TOOL && it.content == "exitCode=1\n编译失败" })
        assertEquals("换个思路", result.answer)
    }

    @Test
    fun `reports tool execution failure`() {
        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "missing", "{}"))),
                LlmResponse("ok"),
            ),
        )
        val agent: Agent = ReActAgent(client, ToolRegistry())

        val result = agent.run("question")

        assertTrue(result.messages.any { it.content?.contains("Unknown tool") == true })
    }

    /**
     * 计划刚写出、用户还没确认：这一轮立刻收尾，不等模型再开下一批。
     *
     * 旧版只拦「同一批」的写操作，模型下一批直接派 executor 就绕过了确认环节；
     * 而提示词只是「倾向」先确认，实测它常接着用只读工具多调研几轮。现在计划一落地
     * 就结束本轮，把确认卡片交给用户，连下一批调用都不再发生。
     */
    @Test
    fun `plan write ends the turn and waits for approval`() {
        val registry = ToolRegistry()
        var executorRuns = 0
        registry.register(ToolSpec("todo_write", "plan", mapOf("items" to ToolSpec.ParameterSpec()))) { "计划已保存" }
        registry.register(
            ToolSpec("dispatch_subagent", "sub agent", mapOf("type" to ToolSpec.ParameterSpec())),
        ) {
            executorRuns++
            "改完了"
        }

        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "todo_write", """{"items":"[ ] a\n[ ] b"}"""))),
                LlmResponse("", listOf(ToolCall("2", "dispatch_subagent", """{"type":"executor"}"""))),
                LlmResponse("plan ready"),
            ),
        )

        val result = ReActAgent(client, registry).run("do it")

        assertEquals(0, executorRuns)
        assertEquals(1, client.callCount, "计划写出后不该再发起下一次模型调用")
        assertEquals(1, result.steps)
        assertTrue(result.awaitingUserInput, "收尾必须把确认权交给用户")
    }

    /**
     * 已确认的计划被改写成另一份：同批写操作必须重新拦下。
     *
     * 用户确认的是具体内容；把第 2 步改成另一件事、再顺手照着改文件，
     * 等于拿没被看过的计划去动工作区。只看「条目数有没有变多」漏掉了这一类。
     */
    @Test
    fun `blocks writes when the approved plan is rewritten in the same batch`() {
        val registry = ToolRegistry()
        var writes = 0
        registry.register(ToolSpec("todo_write", "plan", mapOf("items" to ToolSpec.ParameterSpec()))) { "计划已保存" }
        registry.register(ToolSpec("write_demo", "write", mapOf("text" to ToolSpec.ParameterSpec()))) {
            writes++
            "written"
        }

        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "todo_write", """{"items":"[ ] a\n[ ] b\n[ ] c"}"""))),
                LlmResponse("plan ready"),
                // 用户回应后计划被改写（条目数一样、正文不同）：同批写必须被拦。
                LlmResponse(
                    "",
                    listOf(
                        ToolCall("2", "todo_write", """{"items":"[ ] a\n[ ] 换成 X\n[ ] c"}"""),
                        ToolCall("3", "write_demo", """{"text":"x"}"""),
                    ),
                ),
                LlmResponse("final answer"),
            ),
        )
        val agent: Agent = ReActAgent(client, registry)

        agent.run("do it")
        agent.run("换成 X")

        assertEquals(0, writes)
    }

    /**
     * explorer 返回后还没据此写计划就派 executor：必须拦下。
     *
     * 实测最容易被绕过的形态——探索报告一回来，模型顺手就派执行子代理，
     * 用户第一次看到计划时文件已经改完。用户回应之后，同一份计划的执行才放行。
     */
    @Test
    fun `blocks executor until the exploration is turned into a confirmed plan`() {
        val registry = ToolRegistry()
        var executorRuns = 0
        registry.register(
            ToolSpec("dispatch_subagent", "sub agent", mapOf("type" to ToolSpec.ParameterSpec())),
        ) { args ->
            if (args["type"] == "executor") executorRuns++
            "探索结论：核心入口在 ChatComposePanel"
        }
        registry.register(ToolSpec("todo_write", "plan", mapOf("items" to ToolSpec.ParameterSpec()))) { "计划已保存" }
        registry.register(ToolSpec("ask_user", "ask", mapOf("question" to ToolSpec.ParameterSpec()))) { _ ->
            ToolOutput("按这个计划执行吗？", stop = true)
        }

        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "dispatch_subagent", """{"type":"explorer","task":"摸清入口"}"""))),
                // 探索回来直接派执行：被拦。
                LlmResponse("", listOf(ToolCall("2", "dispatch_subagent", """{"type":"executor","task":"改入口"}"""))),
                // 改走「计划 + 确认」：这一批照常执行，ask_user 结束本轮。
                LlmResponse(
                    "",
                    listOf(
                        ToolCall("3", "todo_write", """{"items":"[ ] 改入口\n[ ] 跑测试"}"""),
                        ToolCall("4", "ask_user", """{"question":"按这个计划执行吗？"}"""),
                    ),
                ),
                // 用户确认后的下一轮：执行放行。
                LlmResponse("", listOf(ToolCall("5", "dispatch_subagent", """{"type":"executor","task":"改入口"}"""))),
                LlmResponse("done"),
            ),
        )
        val agent: Agent = ReActAgent(client, registry)

        val planned = agent.run("看看入口，然后改")

        assertEquals(0, executorRuns)
        assertTrue(planned.messages.any { it.content?.contains("explorer 已经把现状查清") == true })
        assertTrue(planned.awaitingUserInput)

        agent.run("开始执行")

        assertEquals(1, executorRuns)
    }

    /**
     * 重建后的 agent 接着上次的进度继续：已确认计划里勾进度 + 改文件照常放行。
     *
     * 恢复的是原文（含标记），条目数由它现算。若条目数没恢复（当成 0），
     * 这一批就会被误判成「新计划」而多问一次——多问还能忍，真正要防的是相反方向。
     */
    @Test
    fun `keeps step progress across a rebuild`() {
        val registry = ToolRegistry()
        var writes = 0
        registry.register(ToolSpec("todo_write", "plan", mapOf("items" to ToolSpec.ParameterSpec()))) { "计划已保存" }
        registry.register(ToolSpec("write_demo", "write", mapOf("text" to ToolSpec.ParameterSpec()))) {
            writes++
            "written"
        }

        val snapshots = mutableListOf<PlanSnapshot>()
        val client = FakeClient(
            listOf(
                LlmResponse(
                    "",
                    listOf(
                        ToolCall("1", "todo_write", """{"items":"[x] a\n[x] b\n[ ] c"}"""),
                        ToolCall("2", "write_demo", """{"text":"x"}"""),
                    ),
                ),
                LlmResponse("final answer"),
            ),
        )
        val agent: Agent = ReActAgent(
            client,
            registry,
            initialPlan = PlanSnapshot("[x] a\n[~] b\n[ ] c", PlanApproval.APPROVED),
            onPlanChanged = { snapshots += it },
        )

        agent.run("继续")

        assertEquals(1, writes)
        // 勾完的那一步也落了盘：step 进度不是只活在内存里的。
        assertTrue(snapshots.last().items.contains("[x] b"))
    }

    /**
     * 重建时恢复「探索完、还没写计划」：直接派 executor 必须被拦。
     *
     * 这个标记不依赖用户回应：用户没看到过任何计划，就算这次重启后的第一句话是
     * 「开始改」，模型也不能拿探索报告当许可。
     */
    @Test
    fun `blocks executor restored as exploration without a plan`() {
        val registry = ToolRegistry()
        var executorRuns = 0
        registry.register(
            ToolSpec("dispatch_subagent", "sub agent", mapOf("type" to ToolSpec.ParameterSpec())),
        ) {
            executorRuns++
            "改完了"
        }

        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "dispatch_subagent", """{"type":"executor","task":"改入口"}"""))),
                LlmResponse("done"),
            ),
        )
        val agent: Agent = ReActAgent(
            client,
            registry,
            initialPlan = PlanSnapshot(items = "", approval = PlanApproval.NONE, exploredSincePlan = true),
        )

        val result = agent.run("开始执行")

        assertEquals(0, executorRuns)
        assertTrue(result.messages.any { it.content?.contains("explorer 已经把现状查清") == true })
    }

    /**
     * 已确认的计划只是把条目写得更具体：写操作照常执行。
     *
     * 实测这种「润色」被逐字比对判成「改写了计划」，于是每改一次措辞就重新确认一轮；
     * 模型明说「This is a loop trap」之后干脆不再更新计划，进度卡停在 2/5。
     */
    @Test
    fun `allows writes when the approved plan is only reworded`() {
        val registry = ToolRegistry()
        var writes = 0
        registry.register(ToolSpec("todo_write", "plan", mapOf("items" to ToolSpec.ParameterSpec()))) { "计划已保存" }
        registry.register(ToolSpec("write_demo", "write", mapOf("text" to ToolSpec.ParameterSpec()))) {
            writes++
            "written"
        }

        val client = FakeClient(
            listOf(
                LlmResponse(
                    "",
                    listOf(
                        ToolCall(
                            "1",
                            "todo_write",
                            """{"items":"[ ] 修 UserRealNameServiceImpl 空指针\n[ ] mvn compile 验证"}""",
                        ),
                    ),
                ),
                LlmResponse("plan ready"),
                // 用户回应后：同一片地，只是写得更具体（加了「已确认」与「最终」）。
                LlmResponse(
                    "",
                    listOf(
                        ToolCall(
                            "2",
                            "todo_write",
                            """{"items":"[~] 修 UserRealNameServiceImpl 空指针（已确认）\n[ ] mvn compile 最终验证"}""",
                        ),
                        ToolCall("3", "write_demo", """{"text":"x"}"""),
                    ),
                ),
                LlmResponse("final answer"),
            ),
        )
        val agent: Agent = ReActAgent(client, registry)

        agent.run("do it")
        agent.run("开始执行")

        assertEquals(1, writes)
    }

    /**
     * 已确认的计划被换成另一片地（不同类）：同批写操作仍然要拦。
     *
     * 「措辞变化」与「换目标」的区分就在这里：中文怎么改都可以，
     * 但出现了已确认计划没提过的类名，就等于拿用户没看过的范围去改文件。
     */
    @Test
    fun `blocks writes when the approved plan switches target`() {
        val registry = ToolRegistry()
        var writes = 0
        registry.register(ToolSpec("todo_write", "plan", mapOf("items" to ToolSpec.ParameterSpec()))) { "计划已保存" }
        registry.register(ToolSpec("write_demo", "write", mapOf("text" to ToolSpec.ParameterSpec()))) {
            writes++
            "written"
        }

        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "todo_write", """{"items":"[ ] 修 UserService 空指针"}"""))),
                LlmResponse("plan ready"),
                LlmResponse(
                    "",
                    listOf(
                        ToolCall("2", "todo_write", """{"items":"[ ] 修 OrderService 空指针"}"""),
                        ToolCall("3", "write_demo", """{"text":"x"}"""),
                    ),
                ),
                LlmResponse("final answer"),
            ),
        )
        val agent: Agent = ReActAgent(client, registry)

        agent.run("do it")
        agent.run("换一个")

        assertEquals(0, writes)
    }

    /**
     * 单条计划不必让用户再点一次：他发起「修这个 NPE」时已经表达了意图。
     *
     * 实测小改动也会写 todo_write（为了显示进度），旧口径下每写一次就回到待确认，
     * 模型只能再 ask_user 一次，它在思考里把这条链叫作 "a loop trap"。
     */
    @Test
    fun `a single step plan runs without asking for confirmation`() {
        val registry = ToolRegistry()
        var edits = 0
        registry.register(ToolSpec("todo_write", "plan", mapOf("items" to ToolSpec.ParameterSpec()))) { "计划已保存" }
        registry.register(ToolSpec("apply_edit", "edit", mapOf("path" to ToolSpec.ParameterSpec()))) {
            edits++
            "edited"
        }

        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "todo_write", """{"items":"[~] 修 UserService 的空指针"}"""))),
                LlmResponse("", listOf(ToolCall("2", "apply_edit", """{"path":"A.kt"}"""))),
                LlmResponse("done"),
            ),
        )

        val result = ReActAgent(client, registry).run("修一下这个 NPE")

        assertEquals(1, edits)
        assertTrue(result.messages.none { it.content?.contains("用户还没有确认") == true })
    }

    /** 单条里带破坏性动作时照旧要点头：删除、重置正是用户最想看一眼的那类改动。 */
    @Test
    fun `a single destructive step still waits for confirmation`() {
        val registry = ToolRegistry()
        var edits = 0
        registry.register(ToolSpec("todo_write", "plan", mapOf("items" to ToolSpec.ParameterSpec()))) { "计划已保存" }
        registry.register(ToolSpec("apply_edit", "edit", mapOf("path" to ToolSpec.ParameterSpec()))) {
            edits++
            "edited"
        }

        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "todo_write", """{"items":"[ ] 删除 ssh 包与 MyFeignInterceptor"}"""))),
                LlmResponse("", listOf(ToolCall("2", "apply_edit", """{"path":"A.kt"}"""))),
                LlmResponse("done"),
            ),
        )

        val result = ReActAgent(client, registry).run("清理掉不该提交的东西")

        assertEquals(0, edits)
        assertEquals(1, client.callCount, "计划写出后这一轮就收尾了")
        assertTrue(result.awaitingUserInput)
    }

    /**
     * 同一批里的多个 dispatch 只放行第一个。
     *
     * 实测一轮「查这个项目的 bug」在**同一条 assistant 消息**里并行派了三个 explorer
     * （biz 主代码 / ssh+api / 配置脚本），三路互相看不到结论，却各自付了一遍开机成本；
     * 而派发不在并发名单里，实际是串行执行，墙钟时间照样相加。
     */
    @Test
    fun `dispatches only one sub agent per batch`() {
        val registry = ToolRegistry()
        val tasks = mutableListOf<String>()
        registry.register(
            ToolSpec(
                "dispatch_subagent",
                "sub agent",
                mapOf("type" to ToolSpec.ParameterSpec(), "task" to ToolSpec.ParameterSpec()),
            ),
        ) { args ->
            tasks += args["task"] as String
            "探索结论"
        }

        val client = FakeClient(
            listOf(
                LlmResponse(
                    "",
                    listOf(
                        ToolCall("1", "dispatch_subagent", """{"type":"explorer","task":"查 biz"}"""),
                        ToolCall("2", "dispatch_subagent", """{"type":"explorer","task":"查 ssh"}"""),
                        ToolCall("3", "dispatch_subagent", """{"type":"explorer","task":"查配置"}"""),
                    ),
                ),
                LlmResponse("final answer"),
            ),
        )

        val result = ReActAgent(client, registry).run("查这个项目的 bug")

        assertEquals(listOf("查 biz"), tasks)
        assertTrue(result.messages.any { it.content?.contains("同一步里只派一个") == true })
        // 回执要把下一路的 files 口径说清：3~5 个具体入口文件，而不是「缩小范围」这种空话。
        assertTrue(result.messages.any { it.content?.contains("3~5 个具体入口文件") == true })
    }

    /**
     * 重启后处于「待确认」：用户这句话就是回应，解锁并落盘 approved。
     *
     * 解锁只改审批状态，计划正文（含 step 进度）原样保留——否则重启一次就从第 1 步重来。
     */
    @Test
    fun `restored pending plan is approved by the next turn`() {
        val registry = ToolRegistry()
        var writes = 0
        registry.register(ToolSpec("write_demo", "write", mapOf("text" to ToolSpec.ParameterSpec()))) {
            writes++
            "written"
        }

        val snapshots = mutableListOf<PlanSnapshot>()
        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "write_demo", """{"text":"x"}"""))),
                LlmResponse("done"),
            ),
        )
        val agent: Agent = ReActAgent(
            client,
            registry,
            initialPlan = PlanSnapshot("[x] a\n[~] b", PlanApproval.PENDING),
            onPlanChanged = { snapshots += it },
        )

        agent.run("开始执行")

        assertEquals(1, writes)
        assertEquals(PlanApproval.APPROVED, snapshots.first().approval)
        assertEquals("[x] a\n[~] b", snapshots.first().items)
    }

    /**
     * 等用户确认期间，闸门回执不能被算成「没有收获」。
     *
     * 形态：explorer 刚回来、计划还没写，模型连着几轮尝试改文件，每轮都被审批闸门拦下，
     * 回执逐字相同。旧实现把它当「同一份输出重复出现」+「整轮无收获」，
     * 几轮之内就判定绕圈、关掉工具，用户看到的是一句「本轮工具已关闭」。
     */
    @Test
    fun `gate receipts do not count as stagnation`() {
        val registry = ToolRegistry()
        var writes = 0
        registry.register(
            ToolSpec(
                "dispatch_subagent",
                "sub agent",
                mapOf("type" to ToolSpec.ParameterSpec(), "task" to ToolSpec.ParameterSpec()),
            ),
        ) { "探索结论" }
        // 必须是写类工具名：审批闸门只拦「会改工作区」的调用，只读工具根本不进闸门。
        registry.register(ToolSpec("apply_edit", "edit", mapOf("path" to ToolSpec.ParameterSpec()))) {
            writes++
            "edited"
        }

        // 第 1 轮探索完（还没写计划，exploredSincePlan 让闸门生效），之后 6 轮都想改文件：全部被拦下。
        val responses = listOf(
            LlmResponse(
                "",
                listOf(ToolCall("0", "dispatch_subagent", """{"type":"explorer","task":"查入口"}""")),
            ),
        ) + List(6) { i ->
            LlmResponse("", listOf(ToolCall("w$i", "apply_edit", """{"path":"f$i.kt"}""")))
        }
        val client = FakeClient(responses)

        val result = ReActAgent(client, registry, maxSteps = 25, softSteps = 15).run("查一下再改")

        // 一次都没改成，但也没有被强制收尾：6 轮拦截之后仍等到模型自己交正文。
        assertEquals(0, writes)
        assertEquals(8, result.steps)
        assertNull(result.stopReason)
        // 收尾轮没有被要求「只总结」。
        assertTrue(client.receivedMessages.none { it.any { m -> m.content?.contains("本轮必须结束") == true } })
    }

    /**
     * 判定停滞时把原因报给宿主：界面要据此说明「工具为什么被关」。
     *
     * 只报一句「无效循环」对四种触发点没有区分度，用户没法判断该换思路还是该改配置。
     */
    @Test
    fun `reports why the framework closed the tools`() {
        val registry = ToolRegistry()
        var executed = 0
        registry.register(ToolSpec("poll", "Poll endpoint", mapOf("q" to ToolSpec.ParameterSpec()))) { _ ->
            executed++
            "http=404 time=${executed}.123456 0000000 { \"timestamp\": 17960089$executed }"
        }
        val client = FakeClient(List(4) { i -> LlmResponse("", listOf(ToolCall("$i", "poll", """{"q":"$i"}"""))) })

        val result = ReActAgent(client, registry, maxSteps = 25, softSteps = 15).run("question")

        // 连续三轮无收获触发收尾，原因要说明是「没有新信息」而不是笼统的无效循环。
        assertTrue(result.stopReason?.contains("没有带来任何新信息") == true)
    }

    /**
     * 收敛提示可被调用方替换：规划节点交的是计划清单，不是探索报告。
     *
     * 通用文案要求「按交付格式输出报告」；规划节点一旦照做，`PlanText` 就解析不到
     * `[ ]` 条目，整份计划被丢掉。这条测试锁住「调用方可以换掉那句话」。
     */
    @Test
    fun `converge hint can be replaced by the caller`() {
        val registry = ToolRegistry()
        registry.register(ToolSpec("search_code", "Search", mapOf("query" to ToolSpec.ParameterSpec()))) { _ ->
            "命中若干结果"
        }
        val client = FakeClient(
            List(10) { i -> LlmResponse("", listOf(ToolCall("$i", "search_code", """{"query":"q$i"}"""))) },
        )
        val agent: Agent = ReActAgent(
            client,
            registry,
            maxSteps = 10,
            softSteps = 3,
            convergeAfterSoftSteps = true,
            convergeHint = "你是规划节点：只写 [ ] 步骤行，不要写报告。",
        )

        agent.run("question")

        // 第 3 步起进入收窄：尾部提示必须换成调用方给的那句。
        val hint = client.receivedMessages[2].last().content.orEmpty()
        assertTrue(hint.contains("只写 [ ] 步骤行"))
        assertFalse(hint.contains("按交付格式输出报告"))
    }
}
