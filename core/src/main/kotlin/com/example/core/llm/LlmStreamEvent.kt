package com.example.core.llm

sealed interface LlmStreamEvent {
    data class ThinkingToken(val text: String) : LlmStreamEvent
    data class Token(val text: String) : LlmStreamEvent
    data class Complete(val response: LlmResponse) : LlmStreamEvent
}
