package com.example.core.llm

import com.example.core.message.ToolCall
import com.example.core.message.Message
import com.example.core.tool.ToolSpec

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

abstract class BaseOpenAiCompatibleClient(
    protected val config: LlmConfig,
) : LlmClient {

    private val httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build()

    protected open val chatEndpoint: String
        get() = config.baseUrl.trimEnd('/') + "/chat/completions"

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
        for (event in streamEvents(messages, tools)) {
            emit(event)
        }
    }.flowOn(Dispatchers.IO)

    private fun streamEvents(
        messages: List<Message>,
        tools: List<ToolSpec>,
    ): Sequence<LlmStreamEvent> = sequence {
        val body = buildRequestBody(messages, tools)

        val request = HttpRequest.newBuilder(URI.create(chatEndpoint))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer ${config.apiKey}")
            .timeout(Duration.ofSeconds(config.timeoutSeconds))
            .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
            .build()

        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream())
        if (response.statusCode() !in 200..299) {
            val error = response.body().bufferedReader().readText().take(500)
            throw RuntimeException("LLM API ${response.statusCode()}: $error")
        }

        val content = StringBuilder()
        val toolCalls = LinkedHashMap<Int, PartialToolCall>()
        var finishReason: String? = null

        response.body().bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.forEach { line ->
                if (!line.startsWith("data:")) return@forEach
                val data = line.removePrefix("data:").trim()
                if (data.isEmpty() || data == "[DONE]") return@forEach
                val chunk = JsonParser.parseString(data).asJsonObject
                val choices = chunk.arrayField("choices") ?: return@forEach
                if (choices.size() == 0) return@forEach
                val choice = choices[0].asJsonObject
                choice.stringField("finish_reason")?.let { finishReason = it }
                val delta = choice.objectField("delta") ?: return@forEach

                val thinking = reasoningText(chunk, choice, delta)

                if (!thinking.isNullOrEmpty()) {
                    yield(LlmStreamEvent.ThinkingToken(thinking))
                }

                delta.stringField("content")?.let { token ->
                    content.append(token)
                    yield(LlmStreamEvent.Token(token))
                }

                val toolCallDeltas = delta.arrayField("tool_calls") ?: return@forEach
                toolCallDeltas.forEach { element ->
                    val obj = element.asJsonObject
                    val index = obj.get("index")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
                    val partial = toolCalls.getOrPut(index) { PartialToolCall() }
                    obj.stringField("id")?.let { partial.id = it }
                    val function = obj.objectField("function") ?: return@forEach
                    function.stringField("name")?.let { partial.name.append(it) }
                    function.stringField("arguments")?.let { partial.arguments.append(it) }
                }
            }
        }

        yield(
            LlmStreamEvent.Complete(
                LlmResponse(
                    content = content.toString(),
                    toolCalls = toolCalls.values.map { ToolCall(it.id, it.name.toString(), it.arguments.toString()) },
                    finishReason = finishReason,
                ),
            ),
        )
    }

    protected open fun buildRequestBody(messages: List<Message>, tools: List<ToolSpec>): JsonObject =
        JsonObject().apply {
            addProperty("model", config.model)
            addProperty("temperature", config.temperature)
            addProperty("stream", true)
            add("messages", JsonArray().apply { messages.forEach { add(messageToJson(it)) } })
            if (tools.isNotEmpty()) {
                add("tools", JsonArray().apply { tools.forEach { add(toolToJson(it)) } })
            }
        }

    protected open fun messageToJson(message: Message): JsonObject = JsonObject().apply {
        addProperty("role", message.role.name.lowercase())
        message.content?.let { addProperty("content", it) }
        message.toolCallId?.let { addProperty("tool_call_id", it) }
        if (message.toolCalls.isNotEmpty()) {
            add("tool_calls", JsonArray().apply {
                message.toolCalls.forEach { call ->
                    add(JsonObject().apply {
                        addProperty("id", call.id)
                        addProperty("type", "function")
                        add("function", JsonObject().apply {
                            addProperty("name", call.name)
                            addProperty("arguments", call.arguments)
                        })
                    })
                }
            })
        }
    }

    protected open fun toolToJson(spec: ToolSpec): JsonObject = JsonObject().apply {
        addProperty("type", "function")
        add("function", JsonObject().apply {
            addProperty("name", spec.name)
            addProperty("description", spec.description)
            add("parameters", JsonObject().apply {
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
        })
    }

    private fun reasoningText(chunk: JsonObject, choice: JsonObject, delta: JsonObject): String? {
        val keys = listOf("reasoning_content", "reasoning", "thinking", "thought")
        fun from(obj: JsonObject?): String? {
            obj ?: return null
            for (key in keys) {
                val value = obj.get(key) ?: continue
                when {
                    value.isJsonPrimitive -> {
                        val text = value.asString
                        if (text.isNotBlank()) return text
                    }
                    value.isJsonObject -> {
                        val nested = value.asJsonObject
                        nested.stringField("content")?.let { if (it.isNotBlank()) return it }
                        nested.stringField("text")?.let { if (it.isNotBlank()) return it }
                        nested.stringField("thinking")?.let { if (it.isNotBlank()) return it }
                    }
                }
            }
            return null
        }
        return from(delta) ?: from(choice.objectField("message") ?: choice) ?: from(chunk)
    }

    private fun JsonObject.stringField(name: String): String? =
        get(name)?.takeIf { it.isJsonPrimitive }?.asString

    private fun JsonObject.arrayField(name: String): JsonArray? =
        get(name)?.takeIf { it.isJsonArray }?.asJsonArray

    private fun JsonObject.objectField(name: String): JsonObject? =
        get(name)?.takeIf { it.isJsonObject }?.asJsonObject

    private class PartialToolCall {
        var id: String = ""
        val name = StringBuilder()
        val arguments = StringBuilder()
    }
}
