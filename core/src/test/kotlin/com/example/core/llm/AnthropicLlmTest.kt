package com.example.core.llm

import com.example.core.message.Message
import com.example.core.message.ToolCall
import com.example.core.tool.ToolSpec
import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets

class AnthropicLlmTest {

    @Test
    fun `endpoint is completed from root, v1 or full path`() {
        // 设置页填根地址；兼容网关常带 /v1 或厂商前缀，补全不能拼出 /v1/v1/messages。
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            AnthropicLlmClient(LlmConfig("https://api.anthropic.com/", "k", "m")).chatEndpoint,
        )
        assertEquals(
            "https://host/anthropic/v1/messages",
            AnthropicLlmClient(LlmConfig("https://host/anthropic", "k", "m")).chatEndpoint,
        )
        assertEquals(
            "https://host/v1/messages",
            AnthropicLlmClient(LlmConfig("https://host/v1", "k", "m")).chatEndpoint,
        )
        assertEquals(
            "https://host/v1/messages",
            AnthropicLlmClient(LlmConfig("https://host/v1/messages", "k", "m")).chatEndpoint,
        )
    }

    @Test
    fun `request sends system separately and folds tool results into user turn`() = runBlocking {
        val bodies = mutableListOf<String>()
        val headers = mutableListOf<Map<String, List<String>>>()
        val sse = listOf(
            """data: {"type":"message_start","message":{"usage":{"input_tokens":10,"output_tokens":1}}}""",
            """data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"ok"}}""",
            """data: {"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":2}}""",
            """data: {"type":"message_stop"}""",
        ).joinToString("\n\n") + "\n\n"

        val server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/v1/messages") { exchange ->
            bodies += exchange.requestBody.bufferedReader(StandardCharsets.UTF_8).readText()
            headers += exchange.requestHeaders.mapValues { it.value.toList() }
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { it.write(sse.toByteArray(StandardCharsets.UTF_8)) }
        }
        server.start()

        try {
            // baseUrl 只有根地址：请求必须落到 /v1/messages（见上面的 endpoint 测试）。
            val client = AnthropicLlmClient(
                LlmConfig("http://localhost:${server.address.port}", "sk-ant", "claude-sonnet-4-5"),
            )
            val image = "data:image/png;base64,AAAA"
            client.chat(
                listOf(
                    Message.system("RULES"),
                    Message.user("q"),
                    Message.assistant(null, listOf(ToolCall("toolu_1", "read_file", """{"path":"a.kt"}"""))),
                    Message.tool("文件内容", "toolu_1"),
                    // 工具读图的说明与图片：与 tool_result 同属 user 轮，必须合流而不是各发一条。
                    Message.user("上面这张图", listOf(image), synthetic = true),
                ),
                listOf(ToolSpec("read_file", "读文件")),
            )

            val body = JsonParser.parseString(bodies.single()).asJsonObject
            // system 不是消息，而是顶层字段。
            assertEquals("RULES", body.get("system").asString)
            // max_tokens 必填：没配也要给默认额度。
            assertEquals(8192, body.get("max_tokens").asInt)
            assertEquals(true, body.get("stream").asBoolean)
            // Anthropic 不认这两个 OpenAI 字段，发出去只会被拒。
            assertFalse(body.has("stream_options"))
            assertFalse(body.has("reasoning"))

            val messages = body.getAsJsonArray("messages")
            // system 已单独发送；assistant 的 tool_use 与随后的 tool_result 各成一轮，role 交替。
            assertEquals(listOf("user", "assistant", "user"), messages.map { it.asJsonObject.get("role").asString })

            val assistant = messages[1].asJsonObject.getAsJsonArray("content")
            assertEquals("tool_use", assistant[0].asJsonObject.get("type").asString)
            assertEquals("toolu_1", assistant[0].asJsonObject.get("id").asString)
            assertEquals("a.kt", assistant[0].asJsonObject.getAsJsonObject("input").get("path").asString)

            val last = messages[2].asJsonObject.getAsJsonArray("content")
            assertEquals("tool_result", last[0].asJsonObject.get("type").asString)
            assertEquals("toolu_1", last[0].asJsonObject.get("tool_use_id").asString)
            assertEquals("text", last[1].asJsonObject.get("type").asString)
            val imageBlock = last[2].asJsonObject
            assertEquals("image", imageBlock.get("type").asString)
            val source = imageBlock.getAsJsonObject("source")
            assertEquals("base64", source.get("type").asString)
            assertEquals("image/png", source.get("media_type").asString)
            assertEquals("AAAA", source.get("data").asString)

            val tool = body.getAsJsonArray("tools")[0].asJsonObject
            assertEquals("read_file", tool.get("name").asString)
            assertEquals("object", tool.getAsJsonObject("input_schema").get("type").asString)

            // 官方只认 x-api-key；兼容网关常读 Authorization，两个都要带。
            // 头名大小写按 HTTP 规定不敏感，这里也按不敏感取值。
            fun header(name: String): String? = headers.single()
                .entries.firstOrNull { it.key.equals(name, ignoreCase = true) }
                ?.value
                ?.joinToString()
            assertEquals("sk-ant", header("x-api-key"))
            assertEquals("Bearer sk-ant", header("Authorization"))
            assertEquals("2023-06-01", header("anthropic-version"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `rejected temperature is dropped and remembered`() = runBlocking {
        // 实测`claude-sonnet-5-5` 只接受默认 temperature：带 0.7 直接 400。
        // 被点名后摘掉字段重试，并记住不再发送，否则每一轮都要先被拒一次。
        val sentTemperatures = java.util.concurrent.CopyOnWriteArrayList<Float?>()
        val server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/v1/messages") { exchange ->
            val body = JsonParser.parseString(
                exchange.requestBody.bufferedReader(StandardCharsets.UTF_8).readText(),
            ).asJsonObject
            sentTemperatures += body.get("temperature")?.asFloat
            if (body.has("temperature")) {
                val error = """{"type":"error","error":{"message":"claude-sonnet-5-5 does not support non-default temperature"}}"""
                val bytes = error.toByteArray(StandardCharsets.UTF_8)
                exchange.sendResponseHeaders(400, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
                return@createContext
            }
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use {
                it.write(
                    """data: {"type":"message_delta","delta":{"stop_reason":"end_turn"}}""".toByteArray(StandardCharsets.UTF_8),
                )
            }
        }
        server.start()

        try {
            val client = AnthropicLlmClient(
                LlmConfig("http://localhost:${server.address.port}", "k", "claude-sonnet-5-5", temperature = 0.7),
            )
            client.chat(listOf(Message.user("hi")))
            client.chat(listOf(Message.user("hi")))

            // 第一轮：0.7 被拒 → 不带 temperature 重试；第二轮直接不带。
            assertEquals(listOf(0.7f, null, null), sentTemperatures.toList())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `too large max_tokens is halved once and remembered`() = runBlocking {
        // 实测网关差异：官方额度可以很大，但部分兼容网关/旧模型只接受 4096，
        // 传 8192 直接 400。被点名 max_tokens 时降一档重试，并记住新额度。
        val sentMaxTokens = java.util.concurrent.CopyOnWriteArrayList<Int>()
        val server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/v1/messages") { exchange ->
            val body = JsonParser.parseString(
                exchange.requestBody.bufferedReader(StandardCharsets.UTF_8).readText(),
            ).asJsonObject
            val maxTokens = body.get("max_tokens").asInt
            sentMaxTokens += maxTokens
            if (maxTokens > 4096) {
                val error = """{"type":"error","error":{"type":"invalid_request_error","message":"max_tokens: $maxTokens > 4096"}}"""
                val bytes = error.toByteArray(StandardCharsets.UTF_8)
                exchange.sendResponseHeaders(400, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
                return@createContext
            }
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use {
                it.write(
                    """data: {"type":"message_delta","delta":{"stop_reason":"end_turn"}}""".toByteArray(StandardCharsets.UTF_8),
                )
            }
        }
        server.start()

        try {
            val client = AnthropicLlmClient(LlmConfig("http://localhost:${server.address.port}", "k", "m"))
            client.chat(listOf(Message.user("hi")))
            client.chat(listOf(Message.user("hi")))

            // 第一轮：8192 被拒 → 4096 重试；第二轮直接用 4096，不再先撞一次。
            assertEquals(listOf(8192, 4096, 4096), sentMaxTokens.toList())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `stream separates thinking tokens and reassembles tool arguments`() = runBlocking {
        val sse = listOf(
            """data: {"type":"message_start","message":{"usage":{"input_tokens":10,"cache_read_input_tokens":5,"cache_creation_input_tokens":3,"output_tokens":1}}}""",
            """data: {"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":""}}""",
            """data: {"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"先想"}}""",
            """data: {"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"toolu_9","name":"echo"}}""",
            """data: {"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"{\"x\":"}}""",
            """data: {"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"1}"}}""",
            """data: {"type":"message_delta","delta":{"stop_reason":"tool_use"},"usage":{"output_tokens":42}}""",
            """data: {"type":"message_stop"}""",
        ).joinToString("\n\n") + "\n\n"

        val server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/v1/messages") { exchange ->
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { it.write(sse.toByteArray(StandardCharsets.UTF_8)) }
        }
        server.start()

        try {
            val client = AnthropicLlmClient(
                LlmConfig("http://localhost:${server.address.port}/v1", "key", "model"),
            )
            val events = client.chatStream(listOf(Message.user("hi"))).toList()

            assertEquals(
                listOf("先想"),
                events.filterIsInstance<LlmStreamEvent.ThinkingToken>().map { it.text },
            )
            val complete = events.last() as LlmStreamEvent.Complete
            // 停止原因翻译成 OpenAI 的叫法：上层文案与日志按这三个值判断。
            assertEquals("tool_calls", complete.response.finishReason)
            assertEquals(1, complete.response.toolCalls.size)
            assertEquals("echo", complete.response.toolCalls[0].name)
            assertEquals("""{"x":1}""", complete.response.toolCalls[0].arguments)

            val usage = complete.response.usage
            assertEquals(18, usage?.promptTokens)
            assertEquals(42, usage?.completionTokens)
            assertEquals(5, usage?.cachedTokens)
            assertEquals(3, usage?.cacheWriteTokens)
            assertEquals(10, usage?.cacheMissTokens)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `tool arguments that are not json degrade to an empty object`() = runBlocking {
        val bodies = mutableListOf<String>()
        val server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/v1/messages") { exchange ->
            bodies += exchange.requestBody.bufferedReader(StandardCharsets.UTF_8).readText()
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use {
                it.write(
                    """data: {"type":"message_delta","delta":{"stop_reason":"end_turn"}}""".toByteArray(StandardCharsets.UTF_8),
                )
            }
        }
        server.start()

        try {
            // 历史里可能存着被截断的参数：整轮失败比空对象更糟。
            AnthropicLlmClient(LlmConfig("http://localhost:${server.address.port}", "k", "m")).chat(
                listOf(
                    Message.user("q"),
                    Message.assistant("", listOf(ToolCall("toolu_2", "echo", "{\"x\":"))),
                    Message.tool("done", "toolu_2"),
                ),
            )

            val assistant = JsonParser.parseString(bodies.single()).asJsonObject
                .getAsJsonArray("messages")[1].asJsonObject
                .getAsJsonArray("content")[0].asJsonObject
            assertTrue(assistant.getAsJsonObject("input").entrySet().isEmpty())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `reasoning off is sent as thinking disabled and other levels send nothing`() = runBlocking {
        // 「不发字段」≠「关掉思考」：新版 Claude 默认就思考，必须显式声明 disabled。
        // 其余档位不发：开启扩展思考需要回传带 signature 的思考块，[Message] 存不下，
        // 工具循环第二轮就会被服务端拒。
        val bodies = java.util.concurrent.CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/v1/messages") { exchange ->
            bodies += exchange.requestBody.bufferedReader(StandardCharsets.UTF_8).readText()
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use {
                it.write(
                    """data: {"type":"message_delta","delta":{"stop_reason":"end_turn"}}""".toByteArray(StandardCharsets.UTF_8),
                )
            }
        }
        server.start()

        try {
            val base = "http://localhost:${server.address.port}"
            AnthropicLlmClient(LlmConfig(base, "k", "m", reasoningEffort = "off"))
                .chat(listOf(Message.user("hi")))
            AnthropicLlmClient(LlmConfig(base, "k", "m", reasoningEffort = "high"))
                .chat(listOf(Message.user("hi")))

            val off = JsonParser.parseString(bodies[0]).asJsonObject
            assertEquals("disabled", off.getAsJsonObject("thinking").get("type").asString)
            assertFalse(JsonParser.parseString(bodies[1]).asJsonObject.has("thinking"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `rejected thinking is dropped and remembered`() = runBlocking {
        // 老模型没有扩展思考，收到 thinking 直接 400；被点名后摘掉重试并记住。
        val sentThinking = java.util.concurrent.CopyOnWriteArrayList<Boolean>()
        val server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/v1/messages") { exchange ->
            val body = JsonParser.parseString(
                exchange.requestBody.bufferedReader(StandardCharsets.UTF_8).readText(),
            ).asJsonObject
            sentThinking += body.has("thinking")
            if (body.has("thinking")) {
                val error = """{"type":"error","error":{"message":"thinking is not supported by this model"}}"""
                val bytes = error.toByteArray(StandardCharsets.UTF_8)
                exchange.sendResponseHeaders(400, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
                return@createContext
            }
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use {
                it.write(
                    """data: {"type":"message_delta","delta":{"stop_reason":"end_turn"}}""".toByteArray(StandardCharsets.UTF_8),
                )
            }
        }
        server.start()

        try {
            val client = AnthropicLlmClient(
                LlmConfig("http://localhost:${server.address.port}", "k", "m", reasoningEffort = "off"),
            )
            client.chat(listOf(Message.user("hi")))
            client.chat(listOf(Message.user("hi")))

            // 第一轮：带 thinking 被拒 → 不带重试；第二轮直接不带。
            assertEquals(listOf(true, false, false), sentThinking.toList())
        } finally {
            server.stop(0)
        }
    }
}
