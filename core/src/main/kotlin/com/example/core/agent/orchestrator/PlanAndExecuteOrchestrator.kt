package com.example.core.agent.orchestrator

import com.example.core.agent.AgentStreamEvent
import com.example.core.agent.subagent.SubAgentContext

/**
 * 「先规划、再逐步执行」的编排器。
 *
 * ```
 * plan ──> pause                              （计划刚写出：等用户确认）
 *   │
 *   ├────> execute ──> replan ──> execute      （计划已确认，还有条目没做完）
 *   │          │           └────> answer        （全部做完 / 已取消）
 *   │          └────────────────> answer        （执行后计划已收尾）
 *   └───────────────────────────> answer        （计划为空：没什么可做）
 * ```
 *
 * 为什么执行完要经过 [RePlanNode] 而不是直接回 `plan`：执行结果会推翻前提
 *（签名不对、验证失败、范围变大），而计划是用户确认过的承诺——改写必须是显式动作。
 * 把「是否调整」交给一个专门节点，执行节点就只管做那一步，不会顺手往计划里加条目。
 *
 * 三个节点都靠 [SubAgentContext] 起独立上下文：读进来的源码与构建日志留在子代理里，
 * 主线只拿到「改了什么、过没过」。
 *
 * @param state 本次运行的状态。
 * @param context 子代理资源（模型客户端、工具表、预算、项目根目录）。
 * @param answerer 收尾：把目标与各步结论汇总成最终正文。默认直接拼各步结论。
 */
class PlanAndExecuteOrchestrator(
    state: PlanAndExecuteState,
    context: SubAgentContext,
    private val answerer: suspend (PlanAndExecuteState) -> String = ::defaultAnswer,
    /**
     * 节点内 ReAct 事件的出口。
     *
     * 由包装它的 agent 接到自己的 flow 上；默认空实现便于测试与旁路调用。
     */
    private val sink: (AgentStreamEvent) -> Unit = {},
    /**
     * 会话建立后的回调。
     *
     * 编排器在节点里起子代理会话，取消时必须能找到「正在跑的那一个」并关掉它的流；
     * 光取消外层协程打断不了节点内部的 `runBlocking`。
     */
    private val onSession: (com.example.core.agent.subagent.SubAgentSession) -> Unit = {},
) : Orchestrator<PlanAndExecuteState>(state) {

    /** 路由键：下一步该去哪个节点。 */
    private enum class Route { EXECUTE, REPLAN, PAUSE, ANSWER }

    init {
        addNode(PlanNode(context, sink, onSession))
        addNode(ExecuteNode(context, sink, onSession))
        addNode(RePlanNode(context, sink, onSession))
        addNode(PauseNode())
        addNode(AnswerNode())

        // 计划一写出就是「待确认」：先停图，等用户回话。
        // 只有已确认（或恢复自「已批准」）的计划才允许进执行节点。
        addConditionEdge(
            "plan",
            { s ->
                when {
                    s.awaitingApproval -> Route.PAUSE
                    s.hasPlan -> Route.EXECUTE
                    else -> Route.ANSWER
                }
            },
            PLAN_ROUTES,
        )
        addConditionEdge("execute", { s -> if (s.unfinished) Route.REPLAN else Route.ANSWER }, EXECUTE_ROUTES)
        addConditionEdge("replan", { s -> if (s.unfinished) Route.EXECUTE else Route.ANSWER }, REPLAN_ROUTES)
        // answer 没有出边：走到它就是链尾。
    }

    /**
     * 暂停节点：计划刚写出、用户还没回应。
     *
     * 为什么不复用 [AnswerNode]：那会调 `complete()` 把任务判成已收尾，
     * 下一轮用户确认后恢复出来的进度与游标都会错。这里只结束本轮的图，
     * 计划与审批状态原封不动留给下一轮。
     */
    private inner class PauseNode : Node<PlanAndExecuteState>() {
        override val name: String = "pause"

        override suspend fun run(state: PlanAndExecuteState): NodeResult {
            // 计划正文已经随流式输出交给用户；同一份再交回去，作为没有流式正文时的兜底。
            return NodeResult.Finish(state.planNarrative.ifBlank { "计划已生成，请确认后开始执行。" })
        }
    }

    /** 收尾节点：汇总成最终答案，显式结束整张图。 */
    private inner class AnswerNode : Node<PlanAndExecuteState>() {
        override val name: String = "answer"

        override suspend fun run(state: PlanAndExecuteState): NodeResult {
            val answer = answerer(state)
            state.complete(answer)
            return NodeResult.Finish(answer)
        }
    }

    private companion object {
        val PLAN_ROUTES: Map<Route, String> = mapOf(
            Route.PAUSE to "pause",
            Route.EXECUTE to "execute",
            Route.ANSWER to "answer",
        )
        val EXECUTE_ROUTES: Map<Route, String> = mapOf(Route.REPLAN to "replan", Route.ANSWER to "answer")
        val REPLAN_ROUTES: Map<Route, String> = mapOf(Route.EXECUTE to "execute", Route.ANSWER to "answer")

        /**
         * 默认收尾：按条目顺序列结论。
         *
         * 不调模型：各步结论已经是模型写的，再让模型复述一遍只会多付一轮请求，
         * 还可能把「验证失败」这类硬事实润色掉。需要更自然的措辞时由宿主注入 answerer。
         */
        fun defaultAnswer(state: PlanAndExecuteState): String {
            // 没有计划可执行：把规划节点说的话原样交出去，而不是一句「没有需要执行的步骤」。
            // 走到这里通常是模型没按格式写计划，它的正文才是用户真正需要看到的东西。
            if (state.stepSummaries.isEmpty()) {
                return state.planNarrative.ifBlank { "没有需要执行的步骤。" }
            }
            return buildString {
                append("## 完成情况\n")
                state.steps.forEach { step ->
                    // 与计划同一套编号格式：最终输出里不带 `[x]` 这类方括号标记，
                    // 没做成的条目单独说明（否则用户分不清「跳过」和「做完」）。
                    append(step.index + 1).append(". ").append(step.text)
                    if (step.isOpen) append("（未完成）")
                    append('\n')
                    state.stepSummaries[step.index]?.let { append("  ").append(it.trim().replace("\n", "\n  ")).append('\n') }
                }
            }.trimEnd()
        }
    }
}
