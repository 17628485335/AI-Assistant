package com.example.core.llm

import com.example.core.message.Message
import com.example.core.tool.ToolSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

interface LlmClient {
    fun chat(
        messages: List<Message>,
        tools: List<ToolSpec> = emptyList(),
        onToken: (String) -> Unit = {},
    ): LlmResponse

    fun chatStream(
        messages: List<Message>,
        tools: List<ToolSpec> = emptyList(),
    ): Flow<LlmStreamEvent> = flow {
        val tokens = mutableListOf<String>()
        val response = chat(messages, tools) { tokens += it }
        tokens.forEach { emit(LlmStreamEvent.Token(it)) }
        emit(LlmStreamEvent.Complete(response))
    }
}
