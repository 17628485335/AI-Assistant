package com.example.core.agent

sealed interface AgentStreamEvent {
    data class LlmCallStarted(val round: Int) : AgentStreamEvent
    data class ThinkingToken(val text: String) : AgentStreamEvent
    data class Token(val text: String) : AgentStreamEvent
    data class LlmCallFinished(val round: Int, val hasToolCalls: Boolean) : AgentStreamEvent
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
    ) : AgentStreamEvent
    data class Complete(val result: AgentResult) : AgentStreamEvent
}
