package com.example.core.message

sealed class Message {
    abstract val role: Role
    abstract val content: String?
    open val toolCalls: List<ToolCall> = emptyList()
    open val toolCallId: String? = null

    companion object {
        fun system(content: String): Message = SystemMessage(content)
        /** @param images 图片 data URL（`data:image/png;base64,…`），非空时按多模态格式发送。 */
        fun user(
            content: String,
            images: List<String> = emptyList(),
            synthetic: Boolean = false,
        ): Message = HumanMessage(content, images, synthetic)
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
    /**
     * 图片 data URL 列表（`data:image/png;base64,…`）。
     *
     * 为什么存 data URL 而不是文件路径：消息要能原样重放（历史、会话恢复、
     * 发送给不同厂商的网关），路径会在文件被移动后失效；也让序列化层不必再碰磁盘。
     */
    val images: List<String> = emptyList(),
    /**
     * 由 agent 补出的消息，不对应真实用户输入（目前只有「上面这张图…」这类图片说明）。
     *
     * 为什么需要这个标记：图片本身不落盘，若把说明文字当成普通用户消息存下去，
     * 恢复会话后模型会读到一句指向不存在图片的注释，界面也会多出一个用户气泡。
     */
    val synthetic: Boolean = false,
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
