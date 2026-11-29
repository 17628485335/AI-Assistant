package com.example.core
import com.example.core.context.ContextPolicy
import com.example.core.message.Role
import com.example.core.message.Message

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ContextPolicyTest {

    @Test
    fun `keeps all messages when under budget`() {
        val messages = listOf(
            Message.system("system"),
            Message.user("hello"),
            Message.assistant("hi"),
        )
        val result = ContextPolicy.fit(messages, ContextPolicy.Budget(maxTokens = 4096))
        assertEquals(messages, result)
    }

    @Test
    fun `always keeps system messages`() {
        val messages = listOf(
            Message.system("important system prompt"),
            Message.user("x".repeat(1000)),
            Message.user("y".repeat(1000)),
        )
        val result = ContextPolicy.fit(messages, ContextPolicy.Budget(maxTokens = 100, reserveForAnswer = 0, charsPerToken = 4))
        assertTrue(result.first().role == Role.SYSTEM)
        assertEquals("important system prompt", result.first().content)
    }

    @Test
    fun `drops oldest messages when over budget`() {
        val messages = listOf(
            Message.system("s"),
            Message.user("a".repeat(200)),
            Message.user("b".repeat(200)),
            Message.user("latest"),
        )
        val result = ContextPolicy.fit(messages, ContextPolicy.Budget(maxTokens = 100, reserveForAnswer = 0, charsPerToken = 4))
        assertEquals("latest", result.last().content)
        assertTrue(result.size < messages.size)
    }

    @Test
    fun `empty input returns empty list`() {
        assertEquals(emptyList<Message>(), ContextPolicy.fit(emptyList(), ContextPolicy.Budget(100)))
    }
}
