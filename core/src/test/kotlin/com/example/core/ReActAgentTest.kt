package com.example.core
import com.example.core.agent.Agent
import com.example.core.agent.ReActAgent
import com.example.core.llm.LlmClient
import com.example.core.llm.LlmResponse
import com.example.core.message.Role
import com.example.core.message.ToolCall
import com.example.core.message.Message
import com.example.core.tool.ToolSpec
import com.example.core.tool.ToolRegistry

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReActAgentTest {

    private class FakeClient(private val responses: List<LlmResponse>) : LlmClient {
        var callCount = 0
        val receivedMessages = mutableListOf<List<Message>>()

        override fun chat(messages: List<Message>, tools: List<ToolSpec>, onToken: (String) -> Unit): LlmResponse {
            receivedMessages.add(messages.toList())
            return responses.getOrNull(callCount++) ?: LlmResponse("done")
        }
    }

    @Test
    fun `stops when no tool calls`() {
        val client = FakeClient(listOf(LlmResponse("answer")))
        val agent: Agent = ReActAgent(client, ToolRegistry())

        val result = agent.run("question")

        assertEquals("answer", result.answer)
        assertEquals(1, client.callCount)
        assertEquals(1, result.steps)
        // 最终回答也要作为 AIMessage 写进对话，否则下一轮请求的历史里会缺少上一轮的回答。
        assertEquals(Role.ASSISTANT, result.messages.last().role)
        assertEquals("answer", result.messages.last().content)
    }

    @Test
    fun `executes tool calls in sequence`() {
        val registry = ToolRegistry()
        var executed = false
        registry.register(
            ToolSpec("echo", "Echo text", mapOf("text" to ToolSpec.ParameterSpec())),
        ) { args ->
            executed = true
            "echo: ${args["text"]}"
        }

        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "echo", """{"text":"hello"}"""))),
                LlmResponse("final answer"),
            ),
        )
        val agent: Agent = ReActAgent(client, registry)

        val result = agent.run("question")

        assertTrue(executed)
        assertEquals("final answer", result.answer)
        assertEquals(2, client.callCount)
        assertTrue(result.messages.any { it.role == Role.TOOL && it.content == "echo: hello" })
    }

    @Test
    fun `respects max steps`() {
        val infiniteTool = LlmResponse("", listOf(ToolCall("1", "unknown", "{}")))
        val client = FakeClient(List(20) { infiniteTool })
        val agent: Agent = ReActAgent(client, ToolRegistry(), maxSteps = 3)

        val result = agent.run("question")

        assertEquals(3, result.steps)
        assertEquals(3, client.callCount)
    }

    @Test
    fun `reports tool execution failure`() {
        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "missing", "{}"))),
                LlmResponse("ok"),
            ),
        )
        val agent: Agent = ReActAgent(client, ToolRegistry())

        val result = agent.run("question")

        assertTrue(result.messages.any { it.content?.contains("Unknown tool") == true })
    }
}
