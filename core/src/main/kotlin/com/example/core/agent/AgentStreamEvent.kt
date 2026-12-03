package com.example.core.agent

import com.example.core.llm.LlmUsage
import com.example.core.tool.ToolFileChange

sealed interface AgentStreamEvent {
    data class LlmCallStarted(val round: Int) : AgentStreamEvent
    data class ThinkingToken(val text: String) : AgentStreamEvent
    data class Token(val text: String) : AgentStreamEvent
    data class LlmCallFinished(
        val round: Int,
        val hasToolCalls: Boolean,
        /** 本轮服务端返回的 token 用量；网关不返回 usage 时为 null。 */
        val usage: LlmUsage? = null,
    ) : AgentStreamEvent
    data class ToolCallStarted(
        val name: String,
        val arguments: String,
        val callId: String = "",
        /** 工具元信息里声明的 SVG 图标，UI 可直接渲染。 */
        val icon: String = "",
    ) : AgentStreamEvent
    /**
     * 一条 `run_command` 被宿主判成危险命令，执行前先请用户拍板。
     *
     * 与 [ToolCallStarted] / [ToolExecuted] 分开：那两条是「已经在执行 / 执行完了」，
     * 而这张卡出现时进程一定还没启动。UI 必须在 [CommandApprovalRequest.id] 上把
     * 用户的决定送回 `Agent.setCommandApprovalHandler`，否则这一轮会一直挂在这里。
     */
    data class CommandApprovalRequested(val request: CommandApprovalRequest) : AgentStreamEvent

    data class ToolExecuted(
        val name: String,
        val content: String,
        val ok: Boolean,
        val arguments: String = "",
        val callId: String = "",
        /**
         * 这次调用造成的文件变更（绝对路径 + 前后全文）。
         *
         * 为什么不走 [content]：它们是给界面画 diff、给撤销用的全文，进历史会把上下文撑爆。
         * 子代理的写操作也是靠这条通道汇总回主对话的（见 `dispatch_subagent`）。
         */
        val changes: List<ToolFileChange> = emptyList(),
    ) : AgentStreamEvent
    /**
     * 计划的审批状态变了（见 [PlanApproval]）。
     *
     * 为什么必须单独报：界面要把输入框上方的计划卡切成「计划待确认」，
     * 而真正决定这件事的是 agent 的闸门状态，不是「ask_user 卡片到了没有」——
     * 模型先写计划、再读几份文件、最后才提问，中间那几步里卡片会一直误报「任务进度 0/N」。
     * 由写计划的那一刻直接报出来，界面不必再猜。
     */
    data class PlanStateChanged(val approval: PlanApproval) : AgentStreamEvent

    /**
     * plan 模式的计划正文变了（`[ ] / [~] / [x] / [-]`，每行一项）。
     *
     * 为什么不并进 [PlanStateChanged]：审批是闸门状态，正文是用户在计划卡上要看的清单；
     * 合成一条会让 Craft 模式（只有闸门、没有编排器计划）每次审批都把计划卡覆盖成空。
     *
     * 与 `todo_write` 工具卡的区别：plan 模式的计划写在编排器状态里，子代理拿不到那个工具，
     * 消息流里根本没有这张卡——界面只能靠这条事件拿到清单。
     */
    data class PlanUpdated(val items: String) : AgentStreamEvent

    data class Complete(val result: AgentResult) : AgentStreamEvent

    /**
     * 较早的轮次已被压成摘要。
     *
     * [summary] 是摘要正文，[anchor] 是未摘要历史的起点指纹。
     * 调用方应把两者覆写进该会话的摘要文件，重启后据此拼回同一份上下文。
     */
    data class HistorySummarized(
        val summary: String,
        val anchor: String,
    ) : AgentStreamEvent
}
