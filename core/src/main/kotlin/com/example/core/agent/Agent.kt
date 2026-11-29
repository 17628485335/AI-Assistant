package com.example.core.agent

import com.example.core.message.Message
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

interface Agent {
    fun run(
        userInput: String,
        initialContext: List<Message> = emptyList(),
        onToken: (String) -> Unit = {},
    ): AgentResult

    fun runStream(
        userInput: String,
        initialContext: List<Message> = emptyList(),
    ): Flow<AgentStreamEvent> = flow {
        val tokens = mutableListOf<String>()
        val result = run(userInput, initialContext) { tokens += it }
        tokens.forEach { emit(AgentStreamEvent.Token(it)) }
        emit(AgentStreamEvent.Complete(result))
    }
}
