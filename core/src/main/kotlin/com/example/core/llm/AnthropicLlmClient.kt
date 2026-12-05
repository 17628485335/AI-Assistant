package com.example.core.llm

import com.example.core.message.HumanMessage
import com.example.core.message.Message
import com.example.core.message.Role
import com.example.core.message.ToolCall
import com.example.core.tool.ToolSpec
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Anthropic Messages API（`POST /v1/messages`）客户端。
 *
 * 与 OpenAI 兼容协议的差异都收敛在这一个类里，上层（ReActAgent / 会话）只看到
 * [Message]、[ToolCall] 与 [LlmStreamEvent]，不感知协议：
 * - **system 不是一条消息**，而是请求体顶层的 `system` 字符串，所以所有系统消息合并后单独发送；
 * - **角色必须交替**：「tool 结果 + 图片说明」在历史里是连续两条 user 消息，发送前要合成一条；
 * - **工具结果进 user 消息**（`tool_result` 块，`tool_use_id` 指向上一条 assistant 的 `tool_use`）；
 * - **`max_tokens` 必填**，不传直接 400，与 OpenAI「不传走服务端默认」不同；
 * - **SSE 事件按类型分块**（`content_block_delta` 等），不是 OpenAI 那种 `choices[].delta`。
 *
 * 刻意不启用扩展思考（`thinking`）：开启后每一轮工具调用都必须把带 `signature` 的思考块
 * 原样回传，而 [Message] 不保存思考块，第二轮就会被服务端拒掉。只解析服务端主动给出的
 * `thinking_delta`，不主动要求；但设置选「关闭」时会显式发 `thinking: disabled`，
 * 因为新版 Claude 默认就思考，不发字段等于让服务端按自己的默认来。
 */
class AnthropicLlmClient(protected val config: LlmConfig) : LlmClient {

    /** 重试进度通知器：界面状态行用；单槽就够（一份 client 同一时刻只服务一轮请求）。 */
    @Volatile
    private var retryListener: ((LlmRetryNotice?) -> Unit)? = null

    override fun setRetryListener(listener: ((LlmRetryNotice?) -> Unit)?) {
        retryListener = listener
    }

    /** 新一轮开始与停止点击可能同时发生，清标记和置标记放在同一把锁里。 */
    private val cancelLock = Any()

    /** 用户是否已请求停止本轮（见 [cancelStream]）。 */
    @Volatile
    private var canceled: Boolean = false

    /** 正在读的响应体：取消时关掉它，阻塞在 socket 读上的请求线程才能立刻返回。 */
    @Volatile
    private var activeBody: InputStream? = null

    /**
     * 还在等响应头的请求：这段窗口没有响应体可关，只能取消 future 本身。
     * 请求完成即移除，停止时不会拿到已经结束的句柄。
     */
    private val activeRequests = ConcurrentHashMap.newKeySet<CompletableFuture<*>>()

    override fun beginTurn() = synchronized(cancelLock) {
        canceled = false
    }

    override fun cancelStream() {
        synchronized(cancelLock) { canceled = true }
        // 先取消在途请求：等响应头时 activeBody 还是 null，只关流没有用。
        activeRequests.toList().forEach { future -> runCatching { future.cancel(true) } }
        // 再关已经拿到响应体、正在读 token 的流。
        runCatching { activeBody?.close() }
    }

    /**
     * 被网关接受过的输出额度：null = 还没降过档，使用默认值。
     *
     * 只在「用默认额度被拒」时记住：用户/旁路请求显式配了 maxTokens 的时候，降档会篡改它们的本意。
     * 记在这份 client 上（agent 按配置缓存后能跨请求复用），降过一次就不会每轮再被拒一次。
     */
    @Volatile
    private var acceptedMaxTokens: Int? = null

    /**
     * 当前模型是否接受非默认 `temperature`。
     *
     * 新版 Claude（如 `claude-sonnet-5-5`）直接报「does not support non-default temperature」，
     * 只接受服务端默认值。被点名一次就摘掉该字段并记在这份 client 上，
     * 否则每一轮都要先被拒一次。
     */
    @Volatile
    private var temperatureAccepted: Boolean = true

    /**
     * 当前模型/网关是否接受 `thinking: {"type":"disabled"}`。
     *
     * 老模型没有扩展思考，收到该字段可能直接 400；被点名一次就摘掉并记在这份 client 上。
     */
    @Volatile
    private var thinkingOffSupported: Boolean = true

    /**
     * 实际请求地址。
     *
     * 设置页填的是「根地址」，各家写法不一：官方是 `https://api.anthropic.com`，
     * 兼容网关常带 `/v1` 或厂商前缀（如 `https://host/anthropic`）。这里按后缀补全，
     * 已经写到 `/messages` 的原样使用，避免拼出 `/v1/v1/messages`。
     */
    val chatEndpoint: String
        get() {
            val base = config.baseUrl.trim().trimEnd('/')
            return when {
                base.endsWith("/messages") -> base
                base.endsWith("/v1") -> "$base/messages"
                else -> "$base/v1/messages"
            }
        }

    override fun chat(
        messages: List<Message>,
        tools: List<ToolSpec>,
        onToken: (String) -> Unit,
    ): LlmResponse {
        var result: LlmResponse? = null
        for (event in streamEvents(messages, tools)) {
            when (event) {
                is LlmStreamEvent.ThinkingToken -> Unit
                is LlmStreamEvent.Token -> onToken(event.text)
                is LlmStreamEvent.Complete -> result = event.response
            }
        }
        return result ?: LlmResponse()
    }

    override fun chatStream(
        messages: List<Message>,
        tools: List<ToolSpec>,
    ): Flow<LlmStreamEvent> = flow {
        // 取消状态由 beginTurn() 在挂停止句柄前重置；这里绝不能清，
        // 否则「发送后立刻点停止」会被 flow 启动时的一句 reset 吃掉。
        for (event in streamEvents(messages, tools)) {
            emit(event)
        }
    }.flowOn(Dispatchers.IO)

    private fun streamEvents(
        messages: List<Message>,
        tools: List<ToolSpec>,
    ): Sequence<LlmStreamEvent> = sequence {
        // 停止可能发生在「点发送」与「真正开始请求」之间：这里直接退出，不再发请求。
        if (canceled) throw CancellationException(CANCELED_MESSAGE)
        val response = send(buildRequestBody(messages, tools))
        // 停止可能恰好卡在「拿到响应、还没开始读」这一瞬：这里没有可关的流，直接放弃。
        if (canceled) {
            runCatching { response.body().close() }
            throw CancellationException(CANCELED_MESSAGE)
        }

        val content = StringBuilder()
        val toolCalls = LinkedHashMap<Int, PartialToolCall>()
        var finishReason: String? = null
        // 输入侧的三个字段分开返回，输出侧只在 message_delta 里给累计值。
        var inputTokens = 0
        var cacheReadTokens = 0
        var cacheWriteTokens = 0
        var outputTokens = 0

        readStream(response.body()) { lines ->
            lines.forEach { line ->
                if (!line.startsWith("data:")) return@forEach
                val data = line.removePrefix("data:").trim()
                if (data.isEmpty()) return@forEach
                val event = runCatching { JsonParser.parseString(data).asJsonObject }.getOrNull()
                    ?: return@forEach
                when (event.stringField("type")) {
                    "message_start" -> event.objectField("message")?.objectField("usage")?.let { usage ->
                        inputTokens = usage.intField("input_tokens") ?: 0
                        cacheReadTokens = usage.intField("cache_read_input_tokens") ?: 0
                        cacheWriteTokens = usage.intField("cache_creation_input_tokens") ?: 0
                        outputTokens = usage.intField("output_tokens") ?: 0
                    }

                    "content_block_start" -> {
                        val index = event.intField("index") ?: 0
                        val block = event.objectField("content_block") ?: return@forEach
                        when (block.stringField("type")) {
                            "tool_use" -> {
                                val partial = toolCalls.getOrPut(index) { PartialToolCall() }
                                block.stringField("id")?.let { partial.id = it }
                                block.stringField("name")?.let { partial.name.append(it) }
                            }
                            // 部分网关会在 start 里就带上第一段文本/思考；为空时留给 delta。
                            "text" -> block.stringField("text")?.takeIf { it.isNotEmpty() }?.let { text ->
                                content.append(text)
                                yield(LlmStreamEvent.Token(text))
                            }
                            "thinking" -> block.stringField("thinking")?.takeIf { it.isNotEmpty() }?.let { text ->
                                yield(LlmStreamEvent.ThinkingToken(text))
                            }
                        }
                    }

                    "content_block_delta" -> {
                        val index = event.intField("index") ?: 0
                        val delta = event.objectField("delta") ?: return@forEach
                        when (delta.stringField("type")) {
                            "text_delta" -> delta.stringField("text")?.takeIf { it.isNotEmpty() }?.let { text ->
                                content.append(text)
                                yield(LlmStreamEvent.Token(text))
                            }
                            "thinking_delta" -> delta.stringField("thinking")?.takeIf { it.isNotEmpty() }?.let { text ->
                                yield(LlmStreamEvent.ThinkingToken(text))
                            }
                            // 工具参数是分片到达的 JSON 字符串，按块索引拼回来再整体解析。
                            "input_json_delta" -> delta.stringField("partial_json")?.let { json ->
                                toolCalls.getOrPut(index) { PartialToolCall() }.arguments.append(json)
                            }
                        }
                    }

                    "message_delta" -> {
                        event.objectField("delta")?.stringField("stop_reason")?.let {
                            finishReason = openAiFinishReason(it)
                        }
                        event.objectField("usage")?.intField("output_tokens")?.let { outputTokens = it }
                    }

                    "error" -> {
                        val message = event.objectField("error")?.stringField("message") ?: data
                        throw RuntimeException("LLM API error: $message")
                    }
                }
            }
        }

        yield(
            LlmStreamEvent.Complete(
                LlmResponse(
                    content = content.toString(),
                    toolCalls = toolCalls.values.map { ToolCall(it.id, it.name.toString(), it.arguments.toString()) },
                    finishReason = finishReason,
                    usage = LlmUsage(
                        // Anthropic 的 input_tokens 不含缓存读写（两者单列），合并成 promptTokens
                        // 才能让缓存命中率与 OpenAI 口径一致（命中数 / 总输入）。
                        promptTokens = inputTokens + cacheReadTokens + cacheWriteTokens,
                        completionTokens = outputTokens,
                        cachedTokens = cacheReadTokens,
                        cacheMissTokens = inputTokens,
                        cacheWriteTokens = cacheWriteTokens,
                        reasoningTokens = 0,
                    ),
                ),
            ),
        )
    }

    /**
     * 读完整个流；用户点停止时响应体会被另一个线程关掉。
     *
     * 读到 IOException 也可能是取消而不是网络故障，按 [canceled] 区分：
     * 不区分的话，停止会在界面上显示成「调用失败: closed」。
     * 服务端连上后沉默则由 [StreamIdleTimeout] 关流，转成明确的超时提示。
     */
    private inline fun readStream(stream: InputStream, block: (Sequence<String>) -> Unit) {
        activeBody = stream
        val timedOut = AtomicBoolean(false)
        val lastProgress = AtomicLong(System.nanoTime())
        val watchdog = StreamIdleTimeout.watch(stream, config.streamIdleTimeoutSeconds, lastProgress) {
            if (activeBody === stream && timedOut.compareAndSet(false, true)) {
                runCatching { stream.close() }
            }
        }
        try {
            stream.bufferedReader(Charsets.UTF_8).use { reader ->
                block(generateSequence { reader.readLine()?.also { lastProgress.set(System.nanoTime()) } })
            }
        } catch (e: IOException) {
            when {
                canceled -> throw CancellationException(CANCELED_MESSAGE)
                timedOut.get() -> throw LlmStreamTimeoutException(config.streamIdleTimeoutSeconds)
                else -> throw e
            }
        } finally {
            watchdog.cancel(false)
            // 只有自己关掉的才是自己登记的；并发流时不能把后来那条的句柄抹掉。
            if (activeBody === stream) activeBody = null
        }
    }

    private fun buildRequestBody(messages: List<Message>, tools: List<ToolSpec>): JsonObject {
        // 系统提示词在 Anthropic 里是请求体顶层字段：多条按顺序拼成一段，保持原有先后关系。
        val system = messages
            .filter { it.role == Role.SYSTEM }
            .mapNotNull { it.content?.takeIf { text -> text.isNotBlank() } }
            .joinToString("\n\n")

        val turns = mutableListOf<JsonObject>()
        messages.forEach { message ->
            if (message.role == Role.SYSTEM) return@forEach
            val role = if (message.role == Role.TOOL) ROLE_USER else message.role.name.lowercase()
            val blocks = contentBlocks(message)
            if (blocks.size() == 0) return@forEach
            val last = turns.lastOrNull()
            // 相邻同角色合并：Anthropic 要求 user/assistant 交替，而历史里
            // 「工具结果」与紧随其后的图片说明都是 user；合成一条后 role 天然交替。
            if (last != null && last.stringField("role") == role) {
                last.getAsJsonArray("content").addAll(blocks)
            } else {
                turns += JsonObject().apply {
                    addProperty("role", role)
                    add("content", blocks)
                }
            }
        }

        return JsonObject().apply {
            addProperty("model", config.model)
            // 必填项：空配置时也要给一个额度，否则每次请求都是 400。
            addProperty("max_tokens", config.maxTokens ?: acceptedMaxTokens ?: DEFAULT_MAX_TOKENS)
            addProperty("stream", true)
            // Anthropic 的 temperature 只接受 0..1（设置页允许到 2.0），按协议封顶而不是报错。
            // 模型明确只吃默认值时整个字段不输出（见 [temperatureAccepted]）。
            if (temperatureAccepted) {
                addProperty("temperature", config.temperature.coerceIn(0.0, 1.0))
            }
            if (system.isNotEmpty()) addProperty("system", system)
            add("messages", JsonArray().apply { turns.forEach { add(it) } })
            if (tools.isNotEmpty()) {
                add("tools", JsonArray().apply { tools.forEach { add(toolToJson(it)) } })
            }
            // 「关闭」必须显式声明：新版 Claude 默认就思考，不传字段等于让服务端按默认来。
            // 其余档位一律不开启扩展思考（思考块无法回传给下一轮，见类注释），
            // 所以这里只在 off 时输出，不把 high/medium/low 翻译成 budget_tokens。
            if (thinkingOffSupported && reasoningOffRequested()) {
                add("thinking", JsonObject().apply { addProperty("type", "disabled") })
            }
            // 旁路请求的封口：主请求为空时同样不输出该字段（见 LlmConfig.stop）。
            if (config.stop.isNotEmpty()) {
                add("stop_sequences", JsonArray().apply { config.stop.forEach { add(it) } })
            }
        }
    }

    /** 设置里的推理强度是否为「关闭」；Anthropic 只有「思考/不思考」，其余档位不翻译。 */
    private fun reasoningOffRequested(): Boolean =
        config.reasoningEffort?.trim()?.lowercase() == "off"

    /** 单条消息 → content 块数组；没有可发送内容的块时返回空数组（该消息整条略过）。 */
    private fun contentBlocks(message: Message): JsonArray = JsonArray().apply {
        when (message.role) {
            Role.USER -> {
                message.content?.takeIf { it.isNotBlank() }?.let { add(textBlock(it)) }
                (message as? HumanMessage)?.images.orEmpty().forEach { url ->
                    imageBlock(url)?.let { add(it) }
                }
            }

            Role.ASSISTANT -> {
                message.content?.takeIf { it.isNotBlank() }?.let { add(textBlock(it)) }
                message.toolCalls.forEach { call ->
                    add(JsonObject().apply {
                        addProperty("type", "tool_use")
                        addProperty("id", call.id)
                        addProperty("name", call.name)
                        add("input", parseArguments(call.arguments))
                    })
                }
            }

            // tool 消息在 Anthropic 里是 user 轮里的 tool_result 块，靠 id 关联上面的 tool_use。
            Role.TOOL -> message.toolCallId?.let { id ->
                add(JsonObject().apply {
                    addProperty("type", "tool_result")
                    addProperty("tool_use_id", id)
                    addProperty("content", message.content.orEmpty())
                })
            }

            Role.SYSTEM -> Unit
        }
    }

    private fun textBlock(text: String): JsonObject = JsonObject().apply {
        addProperty("type", "text")
        addProperty("text", text)
    }

    /**
     * 图片块：协议只认 base64 与 url 两种来源。
     *
     * 我们的图片一律是 data URL（见 [HumanMessage.images]）；http(s) 链接原样交给服务端拉取；
     * 其余形态静默跳过——发一个服务端不认的 source 会让整轮请求 400。
     */
    private fun imageBlock(url: String): JsonObject? {
        if (url.startsWith("data:")) {
            val comma = url.indexOf(',')
            if (comma < 0) return null
            val mediaType = url.substring(DATA_PREFIX.length, comma).substringBefore(';').ifBlank { "image/png" }
            val data = url.substring(comma + 1)
            if (data.isEmpty()) return null
            return JsonObject().apply {
                addProperty("type", "image")
                add("source", JsonObject().apply {
                    addProperty("type", "base64")
                    addProperty("media_type", mediaType)
                    addProperty("data", data)
                })
            }
        }
        if (url.startsWith("http://") || url.startsWith("https://")) {
            return JsonObject().apply {
                addProperty("type", "image")
                add("source", JsonObject().apply {
                    addProperty("type", "url")
                    addProperty("url", url)
                })
            }
        }
        return null
    }

    /** 工具参数是模型产出的 JSON 文本；解析不出对象时发空对象，避免整轮请求失败。 */
    private fun parseArguments(arguments: String): JsonObject =
        runCatching { JsonParser.parseString(arguments) }
            .getOrNull()
            ?.takeIf { it.isJsonObject }
            ?.asJsonObject
            ?: JsonObject()

    private fun toolToJson(spec: ToolSpec): JsonObject = JsonObject().apply {
        addProperty("name", spec.name)
        addProperty("description", spec.description)
        // Anthropic 用 input_schema，结构等价于 OpenAI 的 function.parameters。
        add("input_schema", JsonObject().apply {
            addProperty("type", "object")
            add("properties", JsonObject().apply {
                spec.parameters.forEach { (name, param) ->
                    add(name, JsonObject().apply {
                        addProperty("type", param.type.schemaName)
                        addProperty("description", param.description)
                    })
                }
            })
            if (spec.required.isNotEmpty()) {
                add("required", JsonArray().apply { spec.required.forEach { add(it) } })
            }
        })
    }

    private fun send(body: JsonObject): HttpResponse<InputStream> {
        var response = post(body)
        var downgrades = 0
        // 被点名的字段逐个退让后重试：各家（甚至同一家的不同模型）对可选字段的约束不一样，
        // 硬性提前剪掉会让另一部分模型拿不到想要的行为，所以先发、被拒再退。
        while (response.statusCode() in REJECTED_STATUS && downgrades < MAX_DOWNGRADES) {
            val error = readErrorHead(response)
            when {
                // 老模型没有扩展思考：整段摘掉，后续不再发送。
                body.has("thinking") && error.contains("thinking", ignoreCase = true) -> {
                    body.remove("thinking")
                    thinkingOffSupported = false
                }
                // 新版 Claude 只接受默认 temperature：整段摘掉，不再发送。
                body.has("temperature") && error.contains("temperature", ignoreCase = true) -> {
                    body.remove("temperature")
                    temperatureAccepted = false
                }
                // 部分网关/旧模型只让输出 4096，用默认额度被点名就降一档并记住。
                config.maxTokens == null && body.has("max_tokens") &&
                    error.contains("max_tokens", ignoreCase = true) -> {
                    val reduced = (body.get("max_tokens").asInt / 2).coerceAtLeast(MIN_MAX_TOKENS)
                    acceptedMaxTokens = reduced
                    body.addProperty("max_tokens", reduced)
                }
                else -> throw RuntimeException("LLM API ${response.statusCode()}: $error")
            }
            downgrades++
            response = post(body)
        }
        if (response.statusCode() !in 200..299) {
            throw RuntimeException("LLM API ${response.statusCode()}: ${readErrorHead(response)}")
        }
        return response
    }

    /** 读错误正文的开头（已关闭流）；错误信息只用于报错，不能把整页 HTML 读进内存。 */
    private fun readErrorHead(response: HttpResponse<InputStream>): String = runCatching {
        response.body().bufferedReader(Charsets.UTF_8).use { reader ->
            val buffer = CharArray(ERROR_HEAD_CHARS)
            val count = reader.read(buffer)
            if (count <= 0) "" else String(buffer, 0, count)
        }
    }.getOrDefault("")

    private fun post(body: JsonObject): HttpResponse<InputStream> {
        val request = HttpRequest.newBuilder(URI.create(chatEndpoint))
            .header("Content-Type", "application/json")
            // 官方 API 只认 x-api-key；不少兼容网关转发时只读 Authorization。
            // 两个都带上，官方会忽略多余的那个，网关则至少能命中一个。
            .header("x-api-key", config.apiKey)
            .header("Authorization", "Bearer ${config.apiKey}")
            .header("anthropic-version", ANTHROPIC_VERSION)
            .timeout(Duration.ofSeconds(config.timeoutSeconds))
            .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
            .build()
        // 取一次快照：回调可能在这期间被清掉（本轮结束），不该对着 null 调用。
        val listener = retryListener
        return LlmHttp.send(
            request,
            onRetry = { notice -> listener?.invoke(notice) },
            onRetryFinished = { listener?.invoke(null) },
            isCanceled = { canceled },
            onRequest = { future ->
                activeRequests += future
                future.whenComplete { _, _ -> activeRequests.remove(future) }
            },
        )
    }

    /**
     * 停止原因翻译成 OpenAI 的叫法。
     *
     * 上层（聊天面板的兜底提示、日志）已经是按 `stop` / `tool_calls` / `length` 写的，
     * 原样透出 `end_turn` 只会让同一件事在两种协议下显示成两种文案。
     */
    private fun openAiFinishReason(stopReason: String): String = when (stopReason) {
        "end_turn", "stop_sequence" -> "stop"
        "tool_use" -> "tool_calls"
        "max_tokens" -> "length"
        else -> stopReason
    }

    private fun JsonObject.stringField(name: String): String? =
        get(name)?.takeIf { it.isJsonPrimitive }?.asString

    private fun JsonObject.intField(name: String): Int? =
        get(name)?.takeIf { it.isJsonPrimitive }?.asInt

    private fun JsonObject.objectField(name: String): JsonObject? =
        get(name)?.takeIf { it.isJsonObject }?.asJsonObject

    private class PartialToolCall {
        var id: String = ""
        val name = StringBuilder()
        val arguments = StringBuilder()
    }

    private companion object {
        const val ROLE_USER = "user"

        /** 不传版本头会被官方直接拒绝；写死当前稳定版本，升级时只改这一处。 */
        const val ANTHROPIC_VERSION = "2023-06-01"

        /** `max_tokens` 必填但设置页主请求不配该项时的兜底额度。 */
        const val DEFAULT_MAX_TOKENS = 8192

        /** 降档后的最小额度：再小就写不出一段完整回答，宁可把网关的报错抛给用户。 */
        const val MIN_MAX_TOKENS = 1024

        /** 视为「参数不被接受」的状态码：400 是标准用法，422 见于把校验失败当语义错误的网关。 */
        val REJECTED_STATUS = setOf(400, 422)

        /** 读错误正文只看开头，够找到 max_tokens 字样就行。 */
        const val ERROR_HEAD_CHARS = 2048

        /** 一轮请求最多退让几个字段：thinking / temperature / max_tokens 各一次。 */
        const val MAX_DOWNGRADES = 3

        const val DATA_PREFIX = "data:"
    }
}
