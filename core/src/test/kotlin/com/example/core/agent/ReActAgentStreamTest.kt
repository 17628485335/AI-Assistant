package com.example.core.agent

import com.example.core.context.ContextPolicy
import com.example.core.context.HistorySummarizer
import com.example.core.llm.LlmClient
import com.example.core.llm.LlmResponse
import com.example.core.llm.LlmStreamEvent
import com.example.core.llm.LlmUsage
import com.example.core.message.Message
import com.example.core.message.Role
import com.example.core.message.ToolCall
import com.example.core.tool.ToolFailure
import com.example.core.tool.ToolOutput
import com.example.core.tool.ToolSpec
import com.example.core.tool.ToolRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReActAgentStreamTest {

    private class StreamingClient(
        private val rounds: List<Pair<List<String>, LlmResponse>>,
    ) : LlmClient {
        var callCount = 0
        val requests = mutableListOf<List<Message>>()

        override fun chat(messages: List<Message>, tools: List<ToolSpec>, onToken: (String) -> Unit): LlmResponse {
            error("ReActAgent should use chatStream")
        }

        override fun chatStream(messages: List<Message>, tools: List<ToolSpec>): Flow<LlmStreamEvent> = flow {
            requests += messages.toList()
            val (tokens, response) = rounds[callCount++]
            tokens.forEach { emit(LlmStreamEvent.Token(it)) }
            emit(LlmStreamEvent.Complete(response))
        }
    }

    @Test
    fun `runStream emits tokens tool result and complete`() = runBlocking {
        val registry = ToolRegistry()
        registry.register(ToolSpec("echo", "Echo text", mapOf("text" to ToolSpec.ParameterSpec()))) { args ->
            "echo: ${args["text"]}"
        }
        val client = StreamingClient(
            listOf(
                listOf("调用", "工具") to LlmResponse("", listOf(ToolCall("1", "echo", """{"text":"hi"}"""))),
                listOf("最终", "答案") to LlmResponse("最终答案"),
            ),
        )
        val agent = ReActAgent(client, registry)

        val events = agent.runStream("question").toList()

        assertEquals(
            listOf("调用", "工具", "最终", "答案"),
            events.filterIsInstance<AgentStreamEvent.Token>().map { it.text },
        )
        val toolEvent = events.filterIsInstance<AgentStreamEvent.ToolExecuted>().single()
        assertEquals("echo", toolEvent.name)
        assertEquals("echo: hi", toolEvent.content)
        assertTrue(toolEvent.ok)

        val complete = events.last() as AgentStreamEvent.Complete
        assertEquals("最终答案", complete.result.answer)
        assertEquals(2, complete.result.steps)
        assertEquals(2, client.callCount)

        val kinds = events.map { it::class.simpleName }
        assertEquals(
            listOf(
                "LlmCallStarted", "Token", "Token", "LlmCallFinished",
                "ToolCallStarted", "ToolExecuted",
                "LlmCallStarted", "Token", "Token", "LlmCallFinished",
                "Complete",
            ),
            kinds,
        )
        assertEquals(1, (events[0] as AgentStreamEvent.LlmCallStarted).round)
        assertEquals(true, (events[3] as AgentStreamEvent.LlmCallFinished).hasToolCalls)
        assertEquals(false, (events[9] as AgentStreamEvent.LlmCallFinished).hasToolCalls)
        val started = events[4] as AgentStreamEvent.ToolCallStarted
        assertEquals("echo", started.name)
        assertEquals("""{"text":"hi"}""", started.arguments)
    }

    @Test
    fun `over-budget request keeps full history and system prompt`() = runBlocking {
        val client = StreamingClient(listOf(listOf("ok") to LlmResponse("done")))
        val agent = ReActAgent(
            client,
            ToolRegistry(),
            ContextPolicy.Budget(maxTokens = 400),
        )
        // 历史早已超出 400 token：现在不做裁剪，预算只用于判断是否要摘图片。
        agent.runStream(
            listOf(
                Message.system("RULES"),
                Message.user("word ".repeat(400)),
                Message.assistant("ok"),
                Message.user("q"),
            ),
        ).toList()

        val request = client.requests.single()
        assertEquals(Role.SYSTEM, request.first().role)
        assertEquals("RULES", request.first().content)
        assertEquals("q", request.last().content)
        // 历史不再按预算裁剪：system + 3 条历史全部原样发出。
        assertEquals(4, request.size)
    }

    /** 对话走流式；摘要请求走阻塞 chat，固定返回一段摘要。 */
    private class SummarizingClient(private val first: LlmResponse) : LlmClient {
        val summaryRequests = mutableListOf<List<Message>>()

        override fun chat(messages: List<Message>, tools: List<ToolSpec>, onToken: (String) -> Unit): LlmResponse {
            summaryRequests += messages.toList()
            return LlmResponse("旧任务的结论：已修复登录。")
        }

        override fun chatStream(messages: List<Message>, tools: List<ToolSpec>): Flow<LlmStreamEvent> = flow {
            emit(LlmStreamEvent.Complete(first))
        }
    }

    @Test
    fun `summarizes older turns when the measured context passes 90 percent`() = runBlocking {
        val client = SummarizingClient(
            LlmResponse("done", usage = LlmUsage(promptTokens = 950)),
        )
        val agent = ReActAgent(
            client,
            ToolRegistry(),
            ContextPolicy.Budget(maxTokens = 1_000),
        )

        val events = agent.runStream(
            listOf(
                Message.system("RULES"),
                Message.user("u1"), Message.assistant("a1"),
                Message.user("u2"), Message.assistant("a2"),
                Message.user("u3"),
            ),
        ).toList()

        // 摘要请求：原历史前缀原样 + 末尾一条指令（前缀缓存才能继续命中）。
        val summaryRequest = client.summaryRequests.single()
        assertEquals(Role.USER, summaryRequest.last().role)
        assertEquals(listOf("RULES", "u1", "a1"), summaryRequest.dropLast(1).map { it.content })

        // 摘要事件同时带出「未摘要历史从哪条开始」，调用方据此落盘并在重启后还原。
        val summarized = events.filterIsInstance<AgentStreamEvent.HistorySummarized>().single()
        assertEquals("旧任务的结论：已修复登录。", summarized.summary)
        assertEquals(
            2,
            HistorySummarizer.cutIndex(
                listOf(
                    Message.user("u1"), Message.assistant("a1"),
                    Message.user("u2"), Message.assistant("a2"),
                    Message.user("u3"),
                ),
                summarized.anchor,
            ),
        )

        // 结果历史：system + 摘要（也是 System）+ 最近两轮 + 本轮回答，最早的 u1 已被折叠。
        val messages = (events.last() as AgentStreamEvent.Complete).result.messages
        assertEquals(Role.SYSTEM, messages[1].role)
        assertTrue(messages[1].content.orEmpty().startsWith(HistorySummarizer.SUMMARY_PREFIX))
        assertTrue(messages.none { it.content == "u1" })
        assertEquals("u3", messages.last { it.role == Role.USER }.content)
    }

    @Test
    fun `summarizes even when only one finished turn exists`() = runBlocking {
        val client = SummarizingClient(
            LlmResponse("done", usage = LlmUsage(promptTokens = 950)),
        )
        val agent = ReActAgent(
            client,
            ToolRegistry(),
            ContextPolicy.Budget(maxTokens = 1_000),
        )

        val events = agent.runStream(
            listOf(
                Message.system("RULES"),
                Message.user("u1"), Message.assistant("a1"),
                Message.user("u2"),
            ),
        ).toList()

        // 两轮就溢出（长时间工具循环的常见形态）：保留窗口降到 1 轮，仍然要压缩。
        assertEquals(listOf("RULES", "u1", "a1"), client.summaryRequests.single().dropLast(1).map { it.content })
        val messages = (events.last() as AgentStreamEvent.Complete).result.messages
        assertTrue(messages.none { it.content == "u1" })
        assertEquals("u2", messages.last { it.role == Role.USER }.content)
    }

    @Test
    fun `run still delivers tokens through callback`() = runBlocking {
        val client = StreamingClient(listOf(listOf("a", "b") to LlmResponse("ab")))
        val agent: Agent = ReActAgent(client, ToolRegistry())
        val tokens = mutableListOf<String>()

        val result = agent.run("question", onToken = { tokens += it })

        assertEquals(listOf("a", "b"), tokens)
        assertEquals("ab", result.answer)
    }

    /**
     * 计划一写出就收尾：框架自己补一张确认卡片，不再给模型继续跑的机会。
     *
     * 正文里的问题没有可点的选项，用户只能打字，而打字在界面上会被当成新一轮任务，
     * 刚写好的计划与变更当场被切开。卡片必须与真正的 ask_user 同形，界面才不用区分两者。
     */
    @Test
    fun `plan write ends the turn with a synthetic approval card`() = runBlocking {
        val registry = ToolRegistry()
        registry.register(
            ToolSpec("todo_write", "Plan", mapOf("items" to ToolSpec.ParameterSpec())),
        ) { "计划已保存" }
        val client = StreamingClient(
            listOf(
                emptyList<String>() to LlmResponse(
                    "",
                    listOf(ToolCall("1", "todo_write", """{"items":"[ ] a\n[ ] b"}""")),
                ),
                listOf("范围是 A 还是 B？") to LlmResponse("有一件事必须你定：范围是 A 还是 B？"),
            ),
        )
        val agent = ReActAgent(client, registry)

        val events = agent.runStream("重构").toList()

        val prompted = events.filterIsInstance<AgentStreamEvent.ToolExecuted>().filter { it.name == "ask_user" }
        assertEquals(1, prompted.size)
        assertEquals("plan-approval", prompted.single().callId)
        // 计划落地即收尾：第二次请求（哪怕已经备好）不该被发出。
        assertEquals(1, client.callCount)
        assertTrue(prompted.single().arguments.contains("开始执行|先调整计划"))
        // 兜底卡片不替模型表态：框架合成的提问没有依据给某一项打「推荐」。
        assertFalse(
            prompted.single().arguments.contains("recommended"),
            "框架补的确认卡不该带推荐项：${prompted.single().arguments}",
        )
        // 卡片必须排在正文之后：先给结论、再请用户拍板。
        assertEquals(
            listOf("ToolCallStarted", "ToolExecuted", "Complete"),
            events.takeLast(3).map { it::class.simpleName },
        )
        val complete = events.last() as AgentStreamEvent.Complete
        assertTrue(complete.result.awaitingUserInput)
        // 卡片只走界面，不进历史：凭空多一条 tool 消息而没有对应的 tool_calls，网关会判 400。
        assertTrue(complete.result.messages.none { it.content?.contains("开始执行") == true })
    }

    /**
     * 计划一落地就把审批状态报给界面：状态事件、计划卡、确认卡按这个顺序一次发完。
     *
     * 界面靠这条事件把输入框上方的卡片切成「计划待确认」。旧版只能等模型下一步真去调
     * ask_user（它常先再读几份文件），那几步里卡片会误报「任务进度 0/N」；
     * 现在计划落地就收尾，这一段窗口整个消失了。
     */
    @Test
    fun `reports plan approval as soon as the plan lands`() = runBlocking {
        val registry = ToolRegistry()
        registry.register(
            ToolSpec("todo_write", "Plan", mapOf("items" to ToolSpec.ParameterSpec())),
        ) { "计划已保存" }
        var reads = 0
        registry.register(
            ToolSpec("read_file", "Read", mapOf("path" to ToolSpec.ParameterSpec())),
        ) { reads++; "content" }
        val client = StreamingClient(
            listOf(
                emptyList<String>() to LlmResponse(
                    "",
                    listOf(ToolCall("1", "todo_write", """{"items":"[ ] a\n[ ] b"}""")),
                ),
                // 模型本来还想再读一份文件：计划已待确认，这一轮必须就此收尾。
                emptyList<String>() to LlmResponse(
                    "",
                    listOf(ToolCall("2", "read_file", """{"path":"A.kt"}""")),
                ),
                listOf("按这个计划执行吗？") to LlmResponse("有一件事必须你定"),
            ),
        )
        val agent = ReActAgent(client, registry)

        val events = agent.runStream("重构").toList()

        val states = events.filterIsInstance<AgentStreamEvent.PlanStateChanged>()
        assertEquals(listOf(PlanApproval.PENDING), states.map { it.approval })
        // 状态必须早于提问卡片：界面在提问到达之前就要把标题切成「计划待确认」。
        val stateIndex = events.indexOfFirst { it is AgentStreamEvent.PlanStateChanged }
        val askIndex = events.indexOfFirst {
            it is AgentStreamEvent.ToolCallStarted && it.name == "ask_user"
        }
        assertTrue(stateIndex in 0 until askIndex, "状态事件应排在提问卡片之前")
        assertEquals(0, reads, "计划待确认时不该再开下一批只读调用")
        assertEquals(1, client.callCount)
    }

    /**
     * 执行中途把计划改大：事件要标成「重写版」，确认卡也要直说这是新计划。
     *
     * 否则界面只能看到又冒出一张计划卡，用户不知道它跟自己刚确认的那份是不是一回事。
     */
    @Test
    fun `rewritten plan is reported as a new plan`() = runBlocking {
        val registry = ToolRegistry()
        registry.register(
            ToolSpec("todo_write", "Plan", mapOf("items" to ToolSpec.ParameterSpec())),
        ) { "计划已保存" }
        val client = StreamingClient(
            listOf(
                emptyList<String>() to LlmResponse(
                    "",
                    listOf(ToolCall("1", "todo_write", """{"items":"[ ] a\n[ ] b"}""")),
                ),
                // 用户确认后执行到中途，模型把清单改大（多一条）。
                emptyList<String>() to LlmResponse(
                    "",
                    listOf(ToolCall("2", "todo_write", """{"items":"[ ] a\n[ ] b\n[ ] c"}""")),
                ),
            ),
        )
        val agent = ReActAgent(client, registry)

        val first = agent.runStream("重构").toList()
        val firstState = first.filterIsInstance<AgentStreamEvent.PlanStateChanged>().single()
        assertEquals(PlanApproval.PENDING, firstState.approval)
        assertFalse(firstState.rewritten, "第一次写出的计划不是重写版")

        val second = agent.runStream("开始执行").toList()
        val states = second.filterIsInstance<AgentStreamEvent.PlanStateChanged>()
        assertEquals(listOf(PlanApproval.APPROVED, PlanApproval.PENDING), states.map { it.approval })
        assertTrue(states.last().rewritten, "执行中途扩充计划要标成重写版")
        val ask = second.filterIsInstance<AgentStreamEvent.ToolExecuted>().single { it.name == "ask_user" }
        assertTrue(
            ask.arguments.contains("计划已重写"),
            "确认卡要直说是新计划，而不是「按这个计划执行吗」：${ask.arguments}",
        )
        assertEquals(PlanApproval.PENDING, states.last().approval)
    }

    @Test
    fun `审批闸门拦下的调用标记为未执行`() = runBlocking {
        val registry = ToolRegistry()
        registry.register(
            ToolSpec(
                "dispatch_subagent",
                "Sub agent",
                mapOf("type" to ToolSpec.ParameterSpec(), "task" to ToolSpec.ParameterSpec()),
            ),
        ) { "探索结论" }
        var edits = 0
        registry.register(
            ToolSpec("apply_edit", "Edit", mapOf("path" to ToolSpec.ParameterSpec())),
        ) { edits++; "done" }
        val client = StreamingClient(
            listOf(
                // explorer 刚回来、计划还没写：exploredSincePlan 让审批闸门生效。
                emptyList<String>() to LlmResponse(
                    "",
                    listOf(ToolCall("1", "dispatch_subagent", """{"type":"explorer","task":"查入口"}""")),
                ),
                emptyList<String>() to LlmResponse(
                    "",
                    listOf(ToolCall("2", "apply_edit", """{"path":"A.kt"}""")),
                ),
                listOf("收尾") to LlmResponse("收尾"),
            ),
        )
        val agent = ReActAgent(client, registry)

        val events = agent.runStream("改一下").toList()
        val blocked = events.filterIsInstance<AgentStreamEvent.ToolExecuted>().single { it.name == "apply_edit" }

        assertFalse(blocked.ok)
        assertFalse(blocked.executed, "闸门回执只是说明，工具根本没跑")
        assertTrue(blocked.content.contains("本轮不执行"))
        assertEquals(0, edits)
        assertTrue(
            events.filterIsInstance<AgentStreamEvent.ToolExecuted>()
                .single { it.name == "dispatch_subagent" }.executed,
        )
    }

    /** 模型自己调了 ask_user：它那张就是入口，不能再补一张。 */
    @Test
    fun `does not add a second prompt when the model asked itself`() = runBlocking {
        val registry = ToolRegistry()
        registry.register(
            ToolSpec("todo_write", "Plan", mapOf("items" to ToolSpec.ParameterSpec())),
        ) { "计划已保存" }
        registry.register(
            ToolSpec("ask_user", "Ask", mapOf("question" to ToolSpec.ParameterSpec())),
        ) { ToolOutput("按这个计划执行吗？", stop = true) }
        val client = StreamingClient(
            listOf(
                // 计划与提问在同一批：模型自己交出了选择权，框架不再补卡。
                emptyList<String>() to LlmResponse(
                    "",
                    listOf(
                        ToolCall("1", "todo_write", """{"items":"[ ] a\n[ ] b"}"""),
                        ToolCall("2", "ask_user", """{"question":"按这个计划执行吗？"}"""),
                    ),
                ),
            ),
        )
        val agent = ReActAgent(client, registry)

        val events = agent.runStream("重构").toList()

        val prompted = events.filterIsInstance<AgentStreamEvent.ToolExecuted>().filter { it.name == "ask_user" }
        assertEquals(1, prompted.size)
        assertEquals("2", prompted.single().callId)
        assertEquals(1, client.callCount)
    }

    /**
     * 只读 agent 默认连 shell 一起关，开了 `readOnlyShell` 才放行。
     *
     * 这条开关只有一个消费者（只读子代理）：命令能不能执行由派发方在工具外包一层校验，
     * 所以这里只钉住「开关没开就不放行」——否则 Chat 模式的写保护就只剩提示词。
     */
    @Test
    fun `read only agent opens the shell only when read only shell is enabled`() = runBlocking {
        fun registry(): ToolRegistry = ToolRegistry().apply {
            register(ToolSpec("run_command", "Run")) { "exitCode=0" }
        }
        fun client() = StreamingClient(
            listOf(
                emptyList<String>() to LlmResponse(
                    "",
                    listOf(ToolCall("1", "run_command", """{"command":"ls"}""")),
                ),
                emptyList<String>() to LlmResponse("看完了"),
            ),
        )

        val closed = ReActAgent(client(), registry(), readOnlyTools = true).runStream("看目录").toList()
        val refused = closed.filterIsInstance<AgentStreamEvent.ToolExecuted>().single()
        assertFalse(refused.ok)
        assertTrue(refused.content.contains("Chat 模式"))

        val opened = ReActAgent(client(), registry(), readOnlyTools = true, readOnlyShell = true)
            .runStream("看目录").toList()
        assertTrue(opened.filterIsInstance<AgentStreamEvent.ToolExecuted>().single().ok)
    }

    /**
     * 同一批里的命令能否并发，取决于它们全部只读。
     *
     * 跨轮往返省不掉（每轮仍是一次请求），能省的只有等待：实测打包类任务每轮 2~3 条互不相关的
     * 命令（列目录、看 zip、查产物），串行等于把每条的超时/耗时叠加。
     * 判据由宿主注入——core 不知道具体平台的命令集，所以没有判据时必须退回串行。
     */
    @Test
    fun `read only commands in one batch run concurrently`() = runBlocking {
        assertEquals(2, peakConcurrency(guard = { null }), "两条只读命令应同时执行")
    }

    @Test
    fun `command rejected by the guard keeps the batch sequential`() = runBlocking {
        // 判据返回拒绝原因 = 这条命令不是只读：整批退回串行，避免两个写命令互相覆盖。
        assertEquals(1, peakConcurrency(guard = { "不是只读命令" }))
    }

    @Test
    fun `missing guard keeps the batch sequential`() = runBlocking {
        assertEquals(1, peakConcurrency(guard = null), "没有判据就不能假定命令只读")
    }

    /** 跑一轮含两条互不相关的 `run_command` 的对话，返回 handler 的并发峰值。 */
    private fun peakConcurrency(guard: ((String) -> String?)?): Int = runBlocking {
        val current = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val registry = ToolRegistry().apply {
            register(ToolSpec("run_command", "Run", mapOf("command" to ToolSpec.ParameterSpec()))) { args ->
                val now = current.incrementAndGet()
                peak.updateAndGet { maxOf(it, now) }
                Thread.sleep(150)
                current.decrementAndGet()
                "ran ${args["command"]}"
            }
        }
        // 两条命令参数必须不同：逐字节相同会被判成「重复调用」直接回执，测到的就不是并发了。
        val client = StreamingClient(
            listOf(
                emptyList<String>() to LlmResponse(
                    "",
                    listOf(
                        ToolCall("1", "run_command", """{"command":"ls"}"""),
                        ToolCall("2", "run_command", """{"command":"pwd"}"""),
                    ),
                ),
                emptyList<String>() to LlmResponse("完成"),
            ),
        )
        ReActAgent(client, registry, readOnlyCommandGuard = guard).runStream("看目录").toList()
        peak.get()
    }

    /**
     * 测试用的工具表：名字对得上即可。
     *
     * 返回内容带上参数，否则五条 `read_file` 的结果逐字相同，会先被「输出指纹重复」判成死循环，
     * 测到的东西就不再是扫描闸门了。
     */
    private fun scanRegistry(delegates: Boolean = true): ToolRegistry = ToolRegistry().apply {
        listOfNotNull(
            "search_code", "list_directory", "glob_files", "find_symbol",
            "read_file", "apply_edit", "run_command", "git_info",
            // 子代理的工具表里没有 dispatch_subagent（见 SubAgentContext.toolsFor）。
            "dispatch_subagent".takeIf { delegates },
        )
            .forEach { name ->
                register(ToolSpec(name, name)) { args ->
                    "$name " + args.entries.joinToString { "${it.key}=${it.value}" }
                }
            }
    }

    /**
     * 宽范围排查：主对话自己扫到第 4 次就不再执行。
     *
     * 实测「查找这个项目的bug」一轮 27 条工具结果、0 次 dispatch，模型在 thinking 里四次复述
     * 「broad read-only sweeps must start with one explorer call」之后仍然自己读了二十多步。
     * 提示词对它只是背景音，只有「不执行」这个信号能把它掰回来。
     */
    @Test
    fun `blocks the fourth self scan of a turn`() = runBlocking {
        val client = StreamingClient(
            listOf(
                emptyList<String>() to LlmResponse(
                    "",
                    listOf(
                        ToolCall("1", "list_directory", """{"path":"."}"""),
                        ToolCall("2", "search_code", """{"query":"bug"}"""),
                        ToolCall("3", "glob_files", """{"pattern":"**/*.java"}"""),
                        ToolCall("4", "find_symbol", """{"name":"Foo"}"""),
                    ),
                ),
                emptyList<String>() to LlmResponse("先派 explorer 看看"),
            ),
        )
        val agent = ReActAgent(client, scanRegistry())

        val executed = agent.runStream("查找这个项目的bug")
            .toList().filterIsInstance<AgentStreamEvent.ToolExecuted>()

        assertEquals(4, executed.size)
        assertTrue(executed.take(3).all { it.ok })
        val blocked = executed.last()
        assertEquals("find_symbol", blocked.name)
        assertFalse(blocked.ok)
        assertTrue(blocked.content.contains("先派 explorer"))
        assertTrue(blocked.content.contains("dispatch_subagent"))
    }

    /**
     * 子代理自己不受这道闸门约束。
     *
     * 扫描正是 explorer 的工作，而它的工具表里没有 `dispatch_subagent`——拦下来只会给出一个
     * 它做不到的指令（「下一步只有派 explorer 或收尾」），把只读探索卡死在第四次扫描上。
     */
    @Test
    fun `sub-agents without dispatch_subagent are not gated`() = runBlocking {
        val client = StreamingClient(
            listOf(
                emptyList<String>() to LlmResponse(
                    "",
                    (1..5).map { ToolCall("$it", "search_code", """{"query":"bug$it"}""") },
                ),
                emptyList<String>() to LlmResponse("扫完了"),
            ),
        )
        val agent = ReActAgent(client, scanRegistry(delegates = false))

        val executed = agent.runStream("扫一遍 api 模块")
            .toList().filterIsInstance<AgentStreamEvent.ToolExecuted>()

        assertEquals(5, executed.size)
        assertTrue(executed.all { it.ok }, "子代理不该撞上扫描闸门：${executed.map { it.content }}")
    }

    /** 派过一次子代理，闸门就解除：之后的扫描是执行，不是侦察。 */
    @Test
    fun `a dispatched explorer releases the scan gate`() = runBlocking {
        val client = StreamingClient(
            listOf(
                emptyList<String>() to LlmResponse(
                    "",
                    listOf(
                        ToolCall("1", "list_directory", """{"path":"."}"""),
                        ToolCall("2", "search_code", """{"query":"bug"}"""),
                        ToolCall("3", "glob_files", """{"pattern":"**/*.java"}"""),
                        ToolCall(
                            "4", "dispatch_subagent",
                            """{"type":"explorer","task":"扫一遍 api 模块"}""",
                        ),
                    ),
                ),
                emptyList<String>() to LlmResponse(
                    "",
                    listOf(ToolCall("5", "find_symbol", """{"name":"Foo"}""")),
                ),
                emptyList<String>() to LlmResponse("汇总完成"),
            ),
        )
        val agent = ReActAgent(client, scanRegistry())

        val executed = agent.runStream("查找这个项目的bug")
            .toList().filterIsInstance<AgentStreamEvent.ToolExecuted>()

        assertTrue(executed.all { it.ok }, "派过 explorer 之后不该再拦：${executed.map { it.content }}")
        assertEquals(5, executed.size)
    }

    /**
     * 动过文件之后解禁：那之后的扫描是改动的前提与复查，拦下只会让改动失去验证。
     *
     * 不加上会被真实场景咬到：搜两次、看一眼目录、改一处、再搜一次验证——最后那次被拒，
     * 模型手里就只剩一个没验证过的编辑。
     */
    @Test
    fun `a successful edit releases the scan gate`() = runBlocking {
        val client = StreamingClient(
            listOf(
                emptyList<String>() to LlmResponse(
                    "",
                    listOf(
                        ToolCall("1", "list_directory", """{"path":"."}"""),
                        ToolCall("2", "search_code", """{"query":"bug"}"""),
                        ToolCall("3", "glob_files", """{"pattern":"**/*.java"}"""),
                        ToolCall("4", "apply_edit", """{"path":"A.java"}"""),
                    ),
                ),
                emptyList<String>() to LlmResponse(
                    "",
                    listOf(ToolCall("5", "find_symbol", """{"name":"Foo"}""")),
                ),
                emptyList<String>() to LlmResponse("改完并核对过"),
            ),
        )
        val agent = ReActAgent(client, scanRegistry())

        val executed = agent.runStream("修掉这个 bug")
            .toList().filterIsInstance<AgentStreamEvent.ToolExecuted>()

        assertTrue(executed.all { it.ok }, "动过文件之后不该再拦：${executed.map { it.content }}")
        assertEquals(5, executed.size)
    }

    /**
     * shell 里的同类动作同样计数。
     *
     * `grep -rn` / `find .` / `git log` 与 `search_code` 问的是同一件事；只认工具名等于给闸门
     * 留一道后门，模型换个入口接着扫就行。
     */
    @Test
    fun `read-only shell sweeps count as scans`() = runBlocking {
        val client = StreamingClient(
            listOf(
                emptyList<String>() to LlmResponse(
                    "",
                    listOf(
                        ToolCall("1", "run_command", """{"command":"grep -rn bug src"}"""),
                        ToolCall("2", "run_command", """{"command":"find . -name *.java"}"""),
                        ToolCall("3", "run_command", """{"command":"git -C src log --oneline"}"""),
                        ToolCall("4", "run_command", """{"command":"rg Layout"}"""),
                    ),
                ),
                emptyList<String>() to LlmResponse("先派 explorer 看看"),
            ),
        )
        val agent = ReActAgent(client, scanRegistry())

        val executed = agent.runStream("查找这个项目的bug")
            .toList().filterIsInstance<AgentStreamEvent.ToolExecuted>()

        assertEquals(4, executed.size)
        assertTrue(executed.take(3).all { it.ok })
        val blocked = executed.last()
        assertEquals("run_command", blocked.name)
        assertFalse(blocked.ok)
        assertTrue(blocked.content.contains("先派 explorer"))
    }

    /**
     * `git_info` 与 shell 里的 `git` 是同一个动作，同样计数；限定到某个文件的 diff 例外。
     *
     * 只认 shell 等于给闸门留了一道后门：模型改用这个专用工具，`git status` / `git log`
     * 就能无限次执行。而 `git diff -- 某个文件` 读的是指定文件，与 `read_file` 同类，
     * 改完文件看自己的 diff 属于验证，不该被拦。
     */
    @Test
    fun `git_info counts as a scan unless it is scoped to a path`() = runBlocking {
        val client = StreamingClient(
            listOf(
                emptyList<String>() to LlmResponse(
                    "",
                    listOf(
                        ToolCall("1", "git_info", """{"action":"status"}"""),
                        ToolCall("2", "git_info", """{"action":"log"}"""),
                        // 带路径的 diff：看的是指定文件，不计数。
                        ToolCall("3", "run_command", """{"command":"git diff -- src/A.java"}"""),
                        ToolCall("4", "git_info", """{"action":"diff","path":"src/A.java"}"""),
                    ),
                ),
                emptyList<String>() to LlmResponse(
                    "",
                    listOf(
                        ToolCall("5", "git_info", """{"action":"status"}"""),
                        // 参数必须与前面的不同：完全相同的调用会先撞上「重复调用」那条路，测不到闸门。
                        ToolCall("6", "git_info", """{"action":"log","max_lines":30}"""),
                    ),
                ),
                emptyList<String>() to LlmResponse("先派 explorer 看看"),
            ),
        )
        val agent = ReActAgent(client, scanRegistry())

        val executed = agent.runStream("查找这个项目的bug")
            .toList().filterIsInstance<AgentStreamEvent.ToolExecuted>()

        assertEquals(6, executed.size)
        assertTrue(executed.take(5).all { it.ok }, "带路径的 diff 不该被拦：${executed.map { it.content }}")
        val blocked = executed.last()
        assertEquals("git_info", blocked.name)
        assertFalse(blocked.ok)
        assertTrue(blocked.content.contains("先派 explorer"))
    }

    /**
     * 派发失败（explorer 步数耗尽、没给出结论）同样解禁。
     *
     * 只认成功会把整轮锁死：失败时主对话必须能接着自己读——实测就是这一步之后
     * 两次验证调用被拦，而回执还写着「explorer 已派出即刻解除」。
     */
    @Test
    fun `a failed dispatch still releases the scan gate`() = runBlocking {
        val registry = ToolRegistry().apply {
            listOf("search_code", "list_directory", "glob_files", "find_symbol").forEach { name ->
                register(ToolSpec(name, name)) { args ->
                    "$name " + args.entries.joinToString { "${it.key}=${it.value}" }
                }
            }
            register(ToolSpec("dispatch_subagent", "sub agent")) {
                throw ToolFailure("explorer 没有给出完整结论（步数耗尽）")
            }
        }
        val client = StreamingClient(
            listOf(
                emptyList<String>() to LlmResponse(
                    "",
                    listOf(
                        ToolCall("1", "list_directory", """{"path":"."}"""),
                        ToolCall("2", "search_code", """{"query":"bug"}"""),
                        ToolCall("3", "glob_files", """{"pattern":"**/*.java"}"""),
                        ToolCall("4", "dispatch_subagent", """{"type":"explorer","task":"扫一遍 api 模块"}"""),
                    ),
                ),
                emptyList<String>() to LlmResponse(
                    "",
                    listOf(ToolCall("5", "find_symbol", """{"name":"Foo"}""")),
                ),
                emptyList<String>() to LlmResponse("自己接着看完了"),
            ),
        )
        val agent = ReActAgent(client, registry)

        val executed = agent.runStream("查找这个项目的bug")
            .toList().filterIsInstance<AgentStreamEvent.ToolExecuted>()

        assertEquals(5, executed.size)
        assertFalse(executed[3].ok)
        assertTrue(executed.last().ok, "派发失败之后主对话必须能接着自己读：${executed.last().content}")
    }

    /**
     * 构建、测试、带重定向的命令不计入。
     *
     * 拦下它们等于把验证环节一起掐掉：`./gradlew test` 是「改完该做的事」，不是侦察。
     */
    @Test
    fun `build commands are not scans`() = runBlocking {
        val commands = listOf(
            "./gradlew compileJava",
            "./gradlew :core:test",
            "mvn -q compile",
            "grep bug src > /tmp/out.txt",
            "python3 tools/check.py",
        )
        val client = StreamingClient(
            listOf(
                emptyList<String>() to LlmResponse(
                    "",
                    commands.mapIndexed { i, cmd -> ToolCall("$i", "run_command", """{"command":"$cmd"}""") },
                ),
                emptyList<String>() to LlmResponse("跑完了"),
            ),
        )
        val agent = ReActAgent(client, scanRegistry())

        val executed = agent.runStream("跑一下构建").toList()
            .filterIsInstance<AgentStreamEvent.ToolExecuted>()

        assertEquals(5, executed.size)
        assertTrue(executed.all { it.ok }, "构建类命令不该被拦：${executed.map { it.content }}")
    }

    /** `read_file` 不计入：定位之后的精读是正常动作，改一个小 bug 读四个文件不该被拦。 */
    @Test
    fun `reads are not counted as scans`() = runBlocking {
        val client = StreamingClient(
            listOf(
                emptyList<String>() to LlmResponse(
                    "",
                    (1..5).map { ToolCall("$it", "read_file", """{"path":"F$it.java"}""") },
                ),
                emptyList<String>() to LlmResponse("看完了"),
            ),
        )
        val agent = ReActAgent(client, scanRegistry())

        val executed = agent.runStream("看看这几个文件")
            .toList().filterIsInstance<AgentStreamEvent.ToolExecuted>()

assertEquals(5, executed.size)
        assertTrue(executed.all { it.ok })
    }

/**
     * 计划已确认、还有条目没勾完，模型只交正文：先注入一次提示，再给它一轮。
     *
     * 这是「进度卡停在 2/8、却已经给出最终回复」的直接复原：旧口径下 `toolCalls.isEmpty()`
     * 立刻 break，摘要写得再像结论也没人问「剩下的 6 步呢」。提示只注入一次，
     * 因此第二次仍收尾时必须停下，不能被模型拖成无限循环。
     */
    @Test
    fun `open plan gets one hint before ending`() = runBlocking {
        val client = StreamingClient(
            listOf(
                emptyList<String>() to LlmResponse("先把 A 做了一半"),
                emptyList<String>() to LlmResponse("A 已完成，建议下一步做 B"),
            ),
        )
        val agent = ReActAgent(
            client,
            ToolRegistry(),
            initialPlan = PlanSnapshot("[ ] a\n[ ] b", PlanApproval.APPROVED),
        )

        val events = agent.runStream("继续做").toList()

        // 第一次收尾被拽回来：多付一轮请求，第二轮带着「不许收尾」的提示。
        assertEquals(2, client.callCount)
        assertTrue(client.requests[1].any { it.content?.contains("还有未勾完的条目") == true })
        // 第二次仍不走完：补一张「继续执行」卡片，而不是把正文当最终回答。
        val prompted = events.filterIsInstance<AgentStreamEvent.ToolExecuted>()
            .filter { it.name == "ask_user" && it.callId == "plan-resume" }
        assertEquals(1, prompted.size)
        assertTrue(prompted.single().arguments.contains("继续执行|先停一下"))
        assertTrue((events.last() as AgentStreamEvent.Complete).result.awaitingUserInput)
    }

    /** 计划全部勾完时照常收尾：没有「未走完」可拦，不能把正常结束也变成一张卡。 */
    @Test
    fun `finished plan ends without a resume prompt`() = runBlocking {
        val client = StreamingClient(
            listOf(emptyList<String>() to LlmResponse("都做完了")),
        )
        val agent = ReActAgent(
            client,
            ToolRegistry(),
            initialPlan = PlanSnapshot("[x] a\n[x] b", PlanApproval.APPROVED),
        )

        val events = agent.runStream("继续做").toList()

        val prompted = events.filterIsInstance<AgentStreamEvent.ToolExecuted>()
            .filter { it.name == "ask_user" }
        assertEquals(0, prompted.size)
        assertEquals(1, client.callCount)
        assertFalse((events.last() as AgentStreamEvent.Complete).result.awaitingUserInput)
    }
}