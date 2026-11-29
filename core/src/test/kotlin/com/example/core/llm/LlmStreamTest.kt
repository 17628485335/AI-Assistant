package com.example.core.llm

import com.example.core.message.Message
import com.example.core.tool.ToolSpec
import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets

class LlmStreamTest {

    @Test
    fun `default chatStream emits buffered tokens then complete`() = runBlocking {
        val client = object : LlmClient {
            override fun chat(messages: List<Message>, tools: List<ToolSpec>, onToken: (String) -> Unit): LlmResponse {
                onToken("he")
                onToken("llo")
                return LlmResponse("hello")
            }
        }

        val events = client.chatStream(listOf(Message.user("hi"))).toList()

        assertEquals(listOf("he", "llo"), events.filterIsInstance<LlmStreamEvent.Token>().map { it.text })
        assertEquals("hello", (events.last() as LlmStreamEvent.Complete).response.content)
    }

    @Test
    fun `chatStream emits SSE tokens and final response with tool calls`() = runBlocking {
        val sse = listOf(
            """data: {"choices":[{"delta":{"content":"你"},"finish_reason":null}]}""",
            """data: {"choices":[{"delta":{"content":"好"},"finish_reason":null}]}""",
            """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","function":{"name":"echo","arguments":"{\"x\":"}}]}}]}""",
            """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"1}"}}]},"finish_reason":"tool_calls"}]}""",
            "data: [DONE]",
        ).joinToString("\n\n") + "\n\n"

        val server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/v1/chat/completions") { exchange ->
            val request = exchange.requestBody.bufferedReader(StandardCharsets.UTF_8).readText()
            assertTrue(JsonParser.parseString(request).asJsonObject.get("stream").asBoolean)
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { it.write(sse.toByteArray(StandardCharsets.UTF_8)) }
        }
        server.start()

        try {
            val client = OpenAiLlmClient(
                LlmConfig("http://localhost:${server.address.port}/v1", "test-key", "test-model"),
            )
            val events = client.chatStream(listOf(Message.user("hi"))).toList()

            assertEquals(listOf("你", "好"), events.filterIsInstance<LlmStreamEvent.Token>().map { it.text })
            val complete = events.last() as LlmStreamEvent.Complete
            assertEquals("你好", complete.response.content)
            assertEquals("tool_calls", complete.response.finishReason)
            assertEquals(1, complete.response.toolCalls.size)
            assertEquals("echo", complete.response.toolCalls[0].name)
            assertEquals("""{"x":1}""", complete.response.toolCalls[0].arguments)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `reasoning tokens are separated from answer tokens`() = runBlocking {
        val sse = listOf(
            """data: {"choices":[{"delta":{"reasoning_content":"先"},"finish_reason":null}]}""",
            """data: {"choices":[{"delta":{"reasoning_content":"思考"},"finish_reason":null}]}""",
            """data: {"choices":[{"delta":{"content":"答案"},"finish_reason":"stop"}]}""",
            "data: [DONE]",
        ).joinToString("\n\n") + "\n\n"

        val server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/v1/chat/completions") { exchange ->
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { it.write(sse.toByteArray(StandardCharsets.UTF_8)) }
        }
        server.start()

        try {
            val client = OpenAiLlmClient(
                LlmConfig("http://localhost:${server.address.port}/v1", "key", "model"),
            )
            val events = client.chatStream(listOf(Message.user("hi"))).toList()

            assertEquals(
                listOf("先", "思考"),
                events.filterIsInstance<LlmStreamEvent.ThinkingToken>().map { it.text },
            )
            assertEquals(listOf("答案"), events.filterIsInstance<LlmStreamEvent.Token>().map { it.text })
            val complete = events.last() as LlmStreamEvent.Complete
            assertEquals("答案", complete.response.content)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `chat still delivers tokens via callback`() = runBlocking {
        val sse = listOf(
            """data: {"choices":[{"delta":{"content":"a"},"finish_reason":null}]}""",
            """data: {"choices":[{"delta":{"content":"b"},"finish_reason":"stop"}]}""",
            "data: [DONE]",
        ).joinToString("\n\n") + "\n\n"

        val server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/v1/chat/completions") { exchange ->
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { it.write(sse.toByteArray(StandardCharsets.UTF_8)) }
        }
        server.start()

        try {
            val client = OpenAiLlmClient(
                LlmConfig("http://localhost:${server.address.port}/v1", "test-key", "test-model"),
            )
            val tokens = mutableListOf<String>()
            val response = client.chat(listOf(Message.user("hi")), onToken = { tokens += it })

            assertEquals(listOf("a", "b"), tokens)
            assertEquals("ab", response.content)
            assertEquals("stop", response.finishReason)
        } finally {
            server.stop(0)
        }
    }
}
