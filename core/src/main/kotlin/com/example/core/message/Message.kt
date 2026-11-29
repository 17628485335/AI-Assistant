package com.example.core.message

sealed class Message {
    abstract val role: Role
    abstract val content: String?
    open val toolCalls: List<ToolCall> = emptyList()
    open val toolCallId: String? = null

    companion object {
        fun system(content: String): Message = SystemMessage(content)
        fun user(content: String): Message = HumanMessage(content)
        fun assistant(content: String?, toolCalls: List<ToolCall> = emptyList()): Message =
            AiMessage(content, toolCalls)
        fun tool(content: String, toolCallId: String): Message = ToolMessage(content, toolCallId)
    }
}

data class SystemMessage(
    override val content: String,
) : Message() {
    override val role: Role = Role.SYSTEM
}

data class HumanMessage(
    override val content: String,
) : Message() {
    override val role: Role = Role.USER
}

data class AiMessage(
    override val content: String?,
    override val toolCalls: List<ToolCall> = emptyList(),
) : Message() {
    override val role: Role = Role.ASSISTANT
}

data class ToolMessage(
    override val content: String,
    override val toolCallId: String,
) : Message() {
    override val role: Role = Role.TOOL
}
