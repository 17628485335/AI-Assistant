package com.example.core.agent.orchestrator

import com.example.core.agent.AgentStreamEvent
import com.example.core.agent.PlanApproval
import com.example.core.agent.subagent.SubAgentContext
import com.example.core.context.ContextPolicy
import com.example.core.llm.LlmClient
import com.example.core.llm.LlmResponse
import com.example.core.llm.LlmStreamEvent
import com.example.core.message.Message
import com.example.core.tool.Tool
import com.example.core.tool.ToolOutput
import com.example.core.tool.ToolSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Collections
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class PlanAndExecuteOrchestratorTest {

    /** 按顺序吐出预设回答的客户端：每个节点各消耗一条；耗尽后重复最后一条。 */
    private class ScriptedClient(private val answers: List<String>) : LlmClient {
        private var call = 0

        override fun chat(messages: List<Message>, tools: List<ToolSpec>, onToken: (String) -> Unit): LlmResponse =
            error("节点应走 chatStream")

        override fun chatStream(messages: List<Message>, tools: List<ToolSpec>): Flow<LlmStreamEvent> = flow {
            val answer = answers[minOf(call++, answers.lastIndex)]
            emit(LlmStreamEvent.Complete(LlmResponse(answer)))
        }
    }

    private fun contextOf(vararg answers: String) = SubAgentContext(
        client = ScriptedClient(answers.toList()),
        budget = ContextPolicy.Budget(maxTokens = 32_000),
        available = emptyList(),
    )

    @Test
    fun `plan pauses for approval then executes each step`() = runBlocking {
        val state = PlanAndExecuteState(userGoal = "修 NPE")
        // 同一个客户端跨两轮：计划、确认轮的原样重写、各步执行依次消耗。
        val context = SubAgentContext(
            client = ScriptedClient(
                listOf(
                    // plan：写出计划
                    "[ ] 读代码\n[ ] 改代码",
                    // 用户确认后的重新规划：原样重写，不该再拦一次
                    "[ ] 读代码\n[ ] 改代码",
                    // execute 第 0 步
                    "已读完代码",
                    // replan
                    "[x] 读代码\n[ ] 改代码",
                    // execute 第 1 步
                    "已改完代码",
                ),
            ),
            budget = ContextPolicy.Budget(maxTokens = 32_000),
            available = emptyList(),
        )

        val first = PlanAndExecuteOrchestrator(state = state, context = context).run()

        // 计划写完就停：用户点头之前不进 execute。
        assertEquals(listOf("plan", "pause"), first.trace)
        assertEquals(PlanApproval.PENDING, state.approval)
        assertEquals("[ ] 读代码\n[ ] 改代码", state.planItems)

        state.approvePending()
        val result = PlanAndExecuteOrchestrator(state = state, context = context).run()

        assertEquals(listOf("plan", "execute", "replan", "execute", "answer"), result.trace)
        assertFalse(result.truncated)
        assertTrue(state.allStepsDone)
        assertEquals("[x] 读代码\n[x] 改代码", state.planItems)
        assertEquals(2, state.stepSummaries.size)
        assertTrue(result.answer.contains("读代码"))
        // 最终输出是给人看的编号列表，不带 `[x]` / `[ ]` 这类内部进度标记。
        assertFalse(result.answer.contains("[x]"))
        assertFalse(result.answer.contains("[ ]"))
        // stepMessages 保留完整 ReAct 对话：system + user + 每轮 assistant。
        val firstStep = state.messagesOf(0)
        assertTrue(firstStep.size >= 3)
        assertEquals(com.example.core.message.Role.SYSTEM, firstStep.first().role)
        assertTrue(firstStep.any { it.role == com.example.core.message.Role.USER })
        assertTrue(firstStep.any { it.role == com.example.core.message.Role.ASSISTANT })
    }

    @Test
    fun `rewritten plan asks for approval again`() = runBlocking {
        val state = PlanAndExecuteState(userGoal = "修 NPE")
        state.updatePlan("[ ] 读代码\n[ ] 改代码")
        state.requestApproval()
        state.approvePending()
        state.acceptFeedback("改成先补测试")

        // 用户对计划的回应带来了新条目：正文变了，闸门必须重新合上。
        PlanAndExecuteOrchestrator(
            state = state,
            context = contextOf("[ ] 补测试\n[ ] 读代码\n[ ] 改代码"),
        ).run()

        assertEquals(PlanApproval.PENDING, state.approval)
        assertEquals("[ ] 补测试\n[ ] 读代码\n[ ] 改代码", state.planItems)
    }

    @Test
    fun `empty plan goes straight to answer`() = runBlocking {
        val state = PlanAndExecuteState(userGoal = "没事可做")
        val orchestrator = PlanAndExecuteOrchestrator(
            state = state,
            context = contextOf("无需改动，目标已满足"),
            answerer = { "直接回答" },
        )

        val result = orchestrator.run()

        assertEquals(listOf("plan", "answer"), result.trace)
        assertEquals("直接回答", result.answer)
    }

    @Test
    fun `replan keeps unfinished step open when execution fails`() = runBlocking {
        val state = PlanAndExecuteState(userGoal = "改签名")
        // 执行子代理恒定不给结论 -> SubAgentResult.ok=false，条目保持 RUNNING。
        // 按系统提示词区分角色：规划/重规划给计划文本，执行给空串。
        val client = object : LlmClient {
            override fun chat(messages: List<Message>, tools: List<ToolSpec>, onToken: (String) -> Unit): LlmResponse =
                error("节点应走 chatStream")

            override fun chatStream(messages: List<Message>, tools: List<ToolSpec>): Flow<LlmStreamEvent> = flow {
                val system = messages.firstOrNull()?.content.orEmpty()
                val answer = if (system.contains("单步执行 agent")) "" else "[ ] 改签名"
                emit(LlmStreamEvent.Complete(LlmResponse(answer)))
            }
        }
        val orchestrator = PlanAndExecuteOrchestrator(
            state = state,
            context = SubAgentContext(
                client = client,
                budget = ContextPolicy.Budget(maxTokens = 32_000),
                available = emptyList(),
            ),
            answerer = { "未能完成" },
        )

        // 第一轮只规划：计划待确认时停在 pause，不执行。
        assertEquals(listOf("plan", "pause"), orchestrator.run(maxSteps = 20).trace)
        state.approvePending()
        val result = orchestrator.run(maxSteps = 20)

        // 同一步失败到 MAX_ATTEMPTS 就放弃，而不是耗到图的步数上限。
        assertTrue(result.trace.count { it == "execute" } <= 3)
        assertEquals(StepStatus.SKIPPED, state.steps[0].status)
        assertTrue(state.allStepsDone)
        assertFalse(result.truncated)
        assertEquals("未能完成", result.answer)
    }

    @Test
    fun `markStep writes back to planItems`() {
        val state = PlanAndExecuteState()
        state.updatePlan("[ ] a\n[~] b\n[ ] c")
        state.markStep(1, StepStatus.DONE)
        assertEquals("[ ] a\n[x] b\n[ ] c", state.planItems)
        assertEquals(StepStatus.DONE, state.steps[1].status)
        assertEquals(3, state.steps.size)
    }

    @Test
    fun `updatePlan realigns summaries when a step is inserted`() {
        val state = PlanAndExecuteState()
        state.updatePlan("[x] 读代码\n[x] 改代码")
        state.recordStepSummary(0, "读完了")
        state.recordStepSummary(1, "改完了")
        state.recordStepMessages(1, listOf(Message.user("改代码")))

        // replan 在第 1 步前插入一条：旧的两条摘要必须跟正文走，而不是留在原下标。
        state.updatePlan("[x] 读代码\n[ ] 补测试\n[x] 改代码")

        assertEquals("读完了", state.stepSummaries[0])
        assertEquals(null, state.stepSummaries[1])
        assertEquals("改完了", state.stepSummaries[2])
        assertEquals(1, state.messagesOf(2).size)
        assertTrue(state.messagesOf(1).isEmpty())
    }

    @Test
    fun `updatePlan drops summaries of removed steps`() {
        val state = PlanAndExecuteState()
        state.updatePlan("[x] a\n[x] b")
        state.recordStepSummary(0, "a 完成")
        state.recordStepSummary(1, "b 完成")

        state.updatePlan("[x] a")

        assertEquals(mapOf(0 to "a 完成"), state.stepSummaries)
    }

    @Test
    fun `plan format normalizes markers and drops prose`() {
        val parsed = PlanText.parse(
            """
            好的，计划如下：
            - [ ] 读代码
            * [x] 改代码
            [✓] 跑测试
            1. 这不是条目
            """.trimIndent(),
        )
        assertEquals("[ ] 读代码\n[x] 改代码\n[x] 跑测试", parsed)
    }

    @Test
    fun `plan format accepts full-width brackets and skips code fences`() {
        val parsed = PlanText.parse(
            """
            格式示例：
            ```
            [ ] 这是示例，不算条目
            ```
            ［ ］ 全角条目
            ［x］ 全角已完成
            """.trimIndent(),
        )
        assertEquals("[ ] 全角条目\n[x] 全角已完成", parsed)
    }

    @Test
    fun `plan format keeps bold titles and drops ordered numbering`() {
        // 计划是有序列表：序号只表示位置，入库时剥掉；`**标题**` 要留住，界面靠它加粗。
        val parsed = PlanText.parse(
            """
            1. [ ] **核查启动配置**：只读 bootstrap.yml
            2、[x] **补齐默认值**：nacos 端口改为 18848
            3) [-] **跳过 E2E**：环境不具备
            4. **不带状态标记的条目**：按待执行入库
            """.trimIndent(),
        )
        assertEquals(
            "[ ] **核查启动配置**：只读 bootstrap.yml\n" +
                "[x] **补齐默认值**：nacos 端口改为 18848\n" +
                "[-] **跳过 E2E**：环境不具备\n" +
                "[ ] **不带状态标记的条目**：按待执行入库",
            parsed,
        )
    }

    @Test
    fun `bracketless items use trailing tags for status`() {
        // 对外格式不带方括号：状态靠行尾的「（已完成）/（已取消：原因）」带回来。
        val parsed = PlanText.parse(
            """
            好的，计划如下：
            1. **核查启动配置**：只读 bootstrap.yml
            2. **补齐默认值**：nacos 端口改为 18848（已完成）
            3. **跳过 E2E**：环境不具备（已取消：没有测试库）
            4. 这不是条目：缺少加粗标题
            """.trimIndent(),
        )
        assertEquals(
            "[ ] **核查启动配置**：只读 bootstrap.yml\n" +
                "[x] **补齐默认值**：nacos 端口改为 18848\n" +
                "[-] **跳过 E2E**：环境不具备（已取消：没有测试库）",
            parsed,
        )
    }

    @Test
    fun `render shows numbered plan without bracket marks`() {
        val state = PlanAndExecuteState()
        state.updatePlan("[x] **读代码**：入口\n[ ] **改代码**：改签名")

        // 三个节点给模型看的计划都是这一份：编号 + 行尾完成标记，不带 `[ ]` / `[x]`。
        assertEquals("1. **读代码**：入口（已完成）\n2. **改代码**：改签名", PlanText.render(state.steps))
    }

    @Test
    fun `overlong plan items are clamped`() {
        // 一条 200+ 字的计划会让计划卡要滚三屏才读完：正文必须有硬上限。
        val long = "**核查订阅主流程**：" + "完整读一遍该服务并核查金额合计与退款计算精度".repeat(12)
        val parsed = PlanText.parse("1. [ ] $long\n2. [ ] **短条目**：一句话说明")

        val lines = parsed.lines()
        assertEquals(2, lines.size)
        assertTrue(lines[0].endsWith("…"))
        val body = lines[0].removePrefix("[ ] ")
        assertTrue(body.length <= PlanText.MAX_ITEM_CHARS + 1, "超长条目应收在硬上限内（实际 ${body.length}）")
        // 正常长度的条目一个字符都不动。
        assertEquals("[ ] **短条目**：一句话说明", lines[1])
    }

    @Test
    fun `advanceFromCurrent skips earlier open steps`() {
        val state = PlanAndExecuteState()
        // 第 0 条失败留在 open，第 1 条已完成，第 2 条待做；游标停在第 1 条。
        state.updatePlan("[~] a\n[x] b\n[ ] c")
        state.recordStepSummary(1, "b 完成")
        state.restoreTask(goal = "目标", currentStep = 1, summaries = mapOf(1 to "b 完成"), finalAnswer = null)

        state.advanceFromCurrent()

        // 不能回跳到第 0 条（那是 advance 的行为），要落到第 2 条。
        assertEquals(2, state.currentStep)
    }

    @Test
    fun `start clears the previous plan`() {
        val state = PlanAndExecuteState()
        state.updatePlan("[ ] 旧任务")
        state.requestApproval()

        state.start("新任务")

        assertFalse(state.hasPlan)
        assertEquals(PlanApproval.NONE, state.approval)
        assertEquals("新任务", state.userGoal)
    }

    /** 发出请求后卡住的客户端：取消时必须能把它叫醒，否则 UI 永远停在「生成中」。 */
    private class StallingClient : LlmClient {
        val started = CountDownLatch(1)
        private val released = CountDownLatch(1)

        @Volatile
        private var canceled = false

        override fun cancelStream() {
            canceled = true
            released.countDown()
        }

        override fun chat(messages: List<Message>, tools: List<ToolSpec>, onToken: (String) -> Unit): LlmResponse =
            error("节点应走 chatStream")

        override fun chatStream(messages: List<Message>, tools: List<ToolSpec>): Flow<LlmStreamEvent> = flow {
            started.countDown()
            // 一个 token 都不吐：等首个 token 的那段时间里没有任何事件可检查取消。
            released.await(10, TimeUnit.SECONDS)
            if (canceled) throw CancellationException("cancelled")
            emit(LlmStreamEvent.Complete(LlmResponse("[ ] 迟到的计划")))
        }
    }

    @Test
    fun `plan mode reports the plan and pauses for approval`() = runBlocking {
        val state = PlanAndExecuteState()
        val agent = PlanAndExecuteAgent(
            context = contextOf("[ ] 读代码\n[ ] 改代码"),
            state = state,
        )

        val events = agent.runStream("修 NPE").toList()

        // 计划正文必须真的发到界面：plan 模式没有 todo_write 卡，这是计划卡唯一的数据源。
        val updated = events.filterIsInstance<AgentStreamEvent.PlanUpdated>()
        assertEquals(listOf("[ ] 读代码\n[ ] 改代码"), updated.map { it.items })
        val approvals = events.filterIsInstance<AgentStreamEvent.PlanStateChanged>()
        assertEquals(listOf(PlanApproval.PENDING), approvals.map { it.approval })
        // 事件必须早于收尾：Complete 之后界面不再处理本轮事件。
        // 取最后一个 Complete：子代理的收尾事件同样会透传，第一个不是本轮的结束。
        val planIndex = events.indexOfFirst { it is AgentStreamEvent.PlanUpdated }
        val completeIndex = events.indexOfLast { it is AgentStreamEvent.Complete }
        assertTrue(planIndex in 0 until completeIndex)
        assertEquals(PlanApproval.PENDING, state.approval)
    }

    @Test
    fun `plan node asks again when no source was read`() = runBlocking {
        // hasReadTool 由工具表决定：没有 read_file 时不能追（测试/裁剪环境里模型做不到）。
        val readFile = Tool(
            ToolSpec("read_file", "读文件", mapOf("path" to ToolSpec.ParameterSpec())),
        ) { ToolOutput("class Demo {}") }
        val state = PlanAndExecuteState()
        val orchestrator = PlanAndExecuteOrchestrator(
            state = state,
            context = SubAgentContext(
                // 第一条回答只看目录（没有任何 read_file 痕迹），第二条才是计划。
                client = ScriptedClient(listOf("目录看起来是两层", "[ ] 审查全部模块")),
                budget = ContextPolicy.Budget(maxTokens = 32_000),
                available = listOf(readFile),
            ),
        )

        orchestrator.run()

        assertEquals("[ ] 审查全部模块", state.planItems)
        assertEquals(PlanApproval.PENDING, state.approval)
    }

    @Test
    fun `approval keeps the plan and does not ask again`() = runBlocking {
        val client = ScriptedClient(listOf("[ ] 读代码\n[ ] 改代码", "[ ] 读代码\n[ ] 改代码"))
        val state = PlanAndExecuteState()
        val agent = PlanAndExecuteAgent(
            context = SubAgentContext(
                client = client,
                budget = ContextPolicy.Budget(maxTokens = 32_000),
                available = emptyList(),
            ),
            state = state,
            maxSteps = 6,
        )

        agent.runStream("修 NPE").toList()
        assertEquals(PlanApproval.PENDING, state.approval)

        val second = agent.runStream("开始").toList()

        // 确认轮重新规划原样输出：计划保留、审批保持已批准，不会再拦一次。
        // 只断言审批口径：执行阶段会把条目标成 [~]，计划正文会正常变化。
        assertEquals(PlanApproval.APPROVED, state.approval)
        assertTrue(state.hasPlan)
        val approvals = second.filterIsInstance<AgentStreamEvent.PlanStateChanged>()
        assertTrue(approvals.none { it.approval == PlanApproval.PENDING })
    }

    @Test
    fun `cancel interrupts a plan run and still completes`() {
        val client = StallingClient()
        val agent = PlanAndExecuteAgent(
            context = SubAgentContext(
                client = client,
                budget = ContextPolicy.Budget(maxTokens = 32_000),
                available = emptyList(),
            ),
            state = PlanAndExecuteState(),
        )
        val events = Collections.synchronizedList(mutableListOf<AgentStreamEvent>())
        val worker = thread {
            runCatching {
                runBlocking { agent.runStream("改个 bug").toList() }
            }.onSuccess { events.addAll(it) }
        }
        assertTrue(client.started.await(5, TimeUnit.SECONDS), "规划节点应当已经开始请求")

        agent.cancel()
        worker.join(5_000)

        assertFalse(worker.isAlive, "取消后收集端仍阻塞在等 token 上")
        // 取消也要收尾：否则 UI 一直停在「生成中」。
        val complete = events.lastOrNull { it is AgentStreamEvent.Complete }
        assertNotNull(complete, "取消后应当仍发出 Complete")
        assertEquals(
            "本轮已取消",
            (complete as AgentStreamEvent.Complete).result.stopReason,
        )
    }
}
