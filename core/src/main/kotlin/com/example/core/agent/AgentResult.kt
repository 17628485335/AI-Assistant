package com.example.core.agent
import com.example.core.message.Message

data class AgentResult(
    val messages: List<Message>,
    val answer: String,
    val steps: Int,
)
