package com.example.core.llm
import com.example.core.message.ToolCall

data class LlmResponse(
    val content: String = "",
    val toolCalls: List<ToolCall> = emptyList(),
    val finishReason: String? = null,
    /** 服务端返回的 token 用量；网关不支持 `stream_options.include_usage` 时为 null。 */
    val usage: LlmUsage? = null,
)
