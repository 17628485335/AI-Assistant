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
    fun `user message with images is sent as multimodal parts`() = runBlocking {
        // 回归闸门：有图必须走 parts 数组（text + image_url），纯字符串 content 会被网关忽略图片。
        val sse = "data: {\"choices\":[{\"delta\":{\"content\":\"ok\"}}]}\n\ndata: [DONE]\n\n"
        val bodies = mutableListOf<String>()
        val server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/v1/chat/completions") { exchange ->
            bodies += exchange.requestBody.bufferedReader(StandardCharsets.UTF_8).readText()
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { it.write(sse.toByteArray(StandardCharsets.UTF_8)) }
        }
        server.start()

        try {
            val client = OpenAiLlmClient(
                LlmConfig("http://localhost:${server.address.port}/v1", "test-key", "test-model"),
            )
            val image = "data:image/png;base64,AAAA"
            client.chatStream(listOf(Message.user("看这张图", listOf(image)))).toList()

            val content = JsonParser.parseString(bodies.single())
                .asJsonObject.getAsJsonArray("messages")[0]
                .asJsonObject.getAsJsonArray("content")
            assertEquals("text", content[0].asJsonObject.get("type").asString)
            assertEquals("看这张图", content[0].asJsonObject.get("text").asString)
            assertEquals("image_url", content[1].asJsonObject.get("type").asString)
            assertEquals(image, content[1].asJsonObject.getAsJsonObject("image_url").get("url").asString)
        } finally {
            server.stop(0)
        }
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

    @Test
    fun `side channel limits are absent until configured`() = runBlocking {
        // 主路径靠「不写这两个字段」保持请求体与改造前逐字节相同：
        // 多一个空数组也会让服务端的前缀缓存失效，所以只能为空时不输出。
        val bodies = requestBodies { url ->
            OpenAiLlmClient(LlmConfig(url, "k", "m")).chat(listOf(Message.user("hi")))
            OpenAiLlmClient(LlmConfig(url, "k", "m", maxTokens = 160, stop = listOf("\n")))
                .chat(listOf(Message.user("hi")))
        }

        val plain = JsonParser.parseString(bodies[0]).asJsonObject
        assertTrue(!plain.has("max_tokens") && !plain.has("stop"))
        val limited = JsonParser.parseString(bodies[1]).asJsonObject
        assertEquals(160, limited.get("max_tokens").asInt)
        assertEquals("\n", limited.getAsJsonArray("stop")[0].asString)
    }

    @Test
    fun `prediction request keeps the main request as an exact prefix`() = runBlocking {
        // 轮末预测靠「主请求 messages 是预测请求 messages 的逐字节前缀」吃缓存，
        // 尾部追加一条指令不会动到前面任何一个字节。
        val main = listOf(Message.system("RULES"), Message.user("q"), Message.assistant("a"))
        val bodies = requestBodies { url ->
            val client = OpenAiLlmClient(LlmConfig(url, "k", "m"))
            client.chat(main)
            client.chat(main + Message.system("PREDICT"))
        }

        val first = JsonParser.parseString(bodies[0]).asJsonObject.getAsJsonArray("messages").toString()
        val second = JsonParser.parseString(bodies[1]).asJsonObject.getAsJsonArray("messages").toString()
        // 去掉收尾的 `]` 后，第二个数组应以第一个数组的全部内容开头。
        assertTrue(second.startsWith(first.dropLast(1)), "prefix drifted: $second")
    }

    /** 起一个本地网关，按顺序收集每个请求的请求体，再用 [calls] 发请求。 */
    private fun requestBodies(calls: (String) -> Unit): List<String> {
        val bodies = java.util.concurrent.CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/v1/chat/completions") { exchange ->
            bodies += exchange.requestBody.bufferedReader(StandardCharsets.UTF_8).readText()
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { it.write("data: [DONE]\n\n".toByteArray(StandardCharsets.UTF_8)) }
        }
        server.start()
        try {
            calls("http://localhost:${server.address.port}/v1")
        } finally {
            server.stop(0)
        }
        return bodies
    }
}
