package com.example.core
import com.example.core.agent.Agent
import com.example.core.agent.ReActAgent
import com.example.core.llm.LlmClient
import com.example.core.llm.LlmResponse
import com.example.core.message.Role
import com.example.core.message.ToolCall
import com.example.core.message.Message
import com.example.core.tool.ToolFailure
import com.example.core.tool.ToolOutput
import com.example.core.tool.ToolSpec
import com.example.core.tool.ToolRegistry

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReActAgentTest {

    private class FakeClient(private val responses: List<LlmResponse>) : LlmClient {
        var callCount = 0
        val receivedMessages = mutableListOf<List<Message>>()

        override fun chat(messages: List<Message>, tools: List<ToolSpec>, onToken: (String) -> Unit): LlmResponse {
            receivedMessages.add(messages.toList())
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

    /** 计划只是推进（勾状态、条目不变多）时同批写操作照常执行，不能把正常推进拦成多一轮。 */
    @Test
    fun `allows writes when the plan only progresses`() {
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

        ReActAgent(client, registry).run("do it")

        assertEquals(1, writes)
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
        var probes = 0
        var reads = 0
        registry.register(
            ToolSpec("project_dependencies", "List deps", mapOf("filter" to ToolSpec.ParameterSpec())),
        ) { _ ->
            probes++
            ToolOutput(
                "模块依赖共 0 个\n模块 classpath 里一个库都没有：项目模型没导入成功。",
                conclusive = true,
            )
        }
        registry.register(ToolSpec("read_file", "Read file", mapOf("path" to ToolSpec.ParameterSpec()))) { _ ->
            reads++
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
        assertEquals(1, probes)
        assertEquals(2, reads)
        val receipt = result.messages.mapNotNull { it.content }.first { "已经就这件事给出结论" in it }
        // 回执只说「别重复了」，不把结论原文再贴一遍：同一份证据不该付两次 token。
        assertFalse(receipt.contains("模块 classpath 里一个库都没有"))
        assertTrue(receipt.contains("不必执行"))
    }

    /**
     * 同一目标反复查（同一文件的不同行范围）计入停滞。
     *
     * 逐字节判重兜不住这种形态：参数确实不同，但拿到的还是同一件事。
     */
    @Test
    fun `counts repeated reads of the same target as stagnation`() {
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
            // 每次输出都不同（连数字抹掉后也不同）：让结果指纹不参与判定，单独验证「同一目标」这一道。
            val marker = 'a' + reads
            "$marker range=${args["range"]} " + "内容".repeat(100)
        }

        val client = FakeClient(
            List(6) { i ->
                LlmResponse("", listOf(ToolCall("$i", "read_file", """{"path":"app.iml","range":"$i-"}""")))
            },
        )

        val result = ReActAgent(client, registry, maxSteps = 25, softSteps = 15).run("question")

        // 第 3 次开始提示换目标，第 5 次判定停滞：第 5 次仍然执行，第 6 轮收尾不再执行。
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
}
