package com.example.core.agent

import com.example.core.llm.LlmClient
import com.example.core.llm.LlmResponse
import com.example.core.llm.LlmStreamEvent
import com.example.core.message.Message
import com.example.core.message.ToolCall
import com.example.core.tool.ToolSpec
import com.example.core.tool.ToolRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReActAgentStreamTest {

    private class StreamingClient(
        private val rounds: List<Pair<List<String>, LlmResponse>>,
    ) : LlmClient {
        var callCount = 0

        override fun chat(messages: List<Message>, tools: List<ToolSpec>, onToken: (String) -> Unit): LlmResponse {
            error("ReActAgent should use chatStream")
        }

        override fun chatStream(messages: List<Message>, tools: List<ToolSpec>): Flow<LlmStreamEvent> = flow {
            val (tokens, response) = rounds[callCount++]
            tokens.forEach { emit(LlmStreamEvent.Token(it)) }
            emit(LlmStreamEvent.Complete(response))
        }
    }

    @Test
    fun `runStream emits tokens tool result and complete`() = runBlocking {
        val registry = ToolRegistry()
        registry.register(ToolSpec("echo", "Echo text", mapOf("text" to ToolSpec.ParameterSpec()))) { args ->
            "echo: ${args["text"]}"
        }
        val client = StreamingClient(
            listOf(
                listOf("调用", "工具") to LlmResponse("", listOf(ToolCall("1", "echo", """{"text":"hi"}"""))),
                listOf("最终", "答案") to LlmResponse("最终答案"),
            ),
        )
        val agent = ReActAgent(client, registry)

        val events = agent.runStream("question").toList()

        assertEquals(
            listOf("调用", "工具", "最终", "答案"),
            events.filterIsInstance<AgentStreamEvent.Token>().map { it.text },
        )
        val toolEvent = events.filterIsInstance<AgentStreamEvent.ToolExecuted>().single()
        assertEquals("echo", toolEvent.name)
        assertEquals("echo: hi", toolEvent.content)
        assertTrue(toolEvent.ok)

        val complete = events.last() as AgentStreamEvent.Complete
        assertEquals("最终答案", complete.result.answer)
        assertEquals(2, complete.result.steps)
        assertEquals(2, client.callCount)

        val kinds = events.map { it::class.simpleName }
        assertEquals(
            listOf(
                "LlmCallStarted", "Token", "Token", "LlmCallFinished",
                "ToolCallStarted", "ToolExecuted",
                "LlmCallStarted", "Token", "Token", "LlmCallFinished",
                "Complete",
            ),
            kinds,
        )
        assertEquals(1, (events[0] as AgentStreamEvent.LlmCallStarted).round)
        assertEquals(true, (events[3] as AgentStreamEvent.LlmCallFinished).hasToolCalls)
        assertEquals(false, (events[9] as AgentStreamEvent.LlmCallFinished).hasToolCalls)
        val started = events[4] as AgentStreamEvent.ToolCallStarted
        assertEquals("echo", started.name)
        assertEquals("""{"text":"hi"}""", started.arguments)
    }

    @Test
    fun `run still delivers tokens through callback`() = runBlocking {
        val client = StreamingClient(listOf(listOf("a", "b") to LlmResponse("ab")))
        val agent: Agent = ReActAgent(client, ToolRegistry())
        val tokens = mutableListOf<String>()

        val result = agent.run("question", onToken = { tokens += it })

        assertEquals(listOf("a", "b"), tokens)
        assertEquals("ab", result.answer)
    }
}
