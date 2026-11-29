package com.example.core.llm
import com.example.core.message.ToolCall

data class LlmResponse(
    val content: String = "",
    val toolCalls: List<ToolCall> = emptyList(),
    val finishReason: String? = null,
)
