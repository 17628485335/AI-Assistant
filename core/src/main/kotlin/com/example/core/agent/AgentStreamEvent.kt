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
