package com.example.core
import com.example.core.context.ContextPolicy
import com.example.core.message.Role
import com.example.core.message.Message
import com.example.core.message.ToolCall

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

    @Test
    fun `compact leaves history untouched when under budget`() {
        val messages = listOf(
            Message.system("s"),
            Message.user("q1"),
            Message.assistant("a1"),
        )
        assertEquals(messages, ContextPolicy.compact(messages, ContextPolicy.Budget(maxTokens = 4096)))
    }

    @Test
    fun `compact folds whole turns and inserts an omission note`() {
        val messages = listOf(
            Message.system("s"),
            Message.user("u".repeat(300)), Message.assistant("a".repeat(300)),
            Message.user("v".repeat(300)), Message.assistant("b".repeat(300)),
            Message.user("latest"),
        )
        val budget = ContextPolicy.Budget(maxTokens = 150, reserveForAnswer = 0, charsPerToken = 4)
        val result = ContextPolicy.compact(messages, budget)

        assertTrue(result.size < messages.size)
        assertEquals(Role.SYSTEM, result[0].role)
        assertEquals("s", result[0].content)
        // 省略说明紧跟在静态系统提示词之后，折叠后形成新的稳定前缀
        assertTrue(result[1].content.orEmpty().contains("省略"))
        assertEquals("latest", result.last().content)
    }

    @Test
    fun `truncation never splits a tool call pair`() {
        val call = ToolCall("1", "read_file", """{"path":"a.kt"}""")
        val messages = listOf(
            Message.system("s"),
            Message.user("q1"),
            Message.assistant("", listOf(call)),
            Message.tool("r".repeat(1200), "1"),
            Message.assistant("done"),
            Message.user("q2"),
            Message.assistant("a2"),
        )
        val budget = ContextPolicy.Budget(maxTokens = 120, reserveForAnswer = 0, charsPerToken = 4)
        val result = ContextPolicy.fit(messages, budget)

        val hasToolCall = result.any { it.role == Role.ASSISTANT && it.toolCalls.isNotEmpty() }
        val hasToolResult = result.any { it.role == Role.TOOL }
        assertEquals(hasToolCall, hasToolResult)
    }
}
