package com.example.core.context
import com.example.core.message.Role
import com.example.core.message.Message

object ContextPolicy {

    data class Budget(
        val maxTokens: Int,
        val reserveForAnswer: Int = 1024,
        val charsPerToken: Int = 4,
    )

    fun fit(messages: List<Message>, budget: Budget): List<Message> {
        if (messages.isEmpty()) return emptyList()
        val limit = (budget.maxTokens - budget.reserveForAnswer).coerceAtLeast(0) * budget.charsPerToken
        val system = messages.filter { it.role == Role.SYSTEM }
        val rest = messages.filter { it.role != Role.SYSTEM }

        val kept = ArrayDeque<Message>()
        var used = system.sumOf { it.content?.length ?: 0 }
        for (message in rest.asReversed()) {
            val cost = (message.content?.length ?: 0) +
                message.toolCalls.sumOf { it.arguments.length }
            if (used + cost > limit && kept.isNotEmpty()) break
            kept.addFirst(message)
            used += cost
        }
        return system + kept.toList()
    }
}
