package com.example.core.search

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * DeepSeek 官方搜索接口（`POST https://api.deepseek.com/v1/tools/search`）的封装。
 *
 * 鉴权与 Chat API 共用同一套 Bearer Key；只取 `title / url / summary`：
 * `summary` 是官方为模型准备的长摘要（600~800 字符），比 `snippet` 信息量大得多，
 * 又比 `content`（整页正文，需要 `need_content=true`）省得多——整页交给 `fetch_url` 按需补读。
 */
class DeepSeekSearchClient(private val apiKey: String) {

    fun search(query: String, maxResults: Int = 5): String {
        if (apiKey.isBlank()) {
            return "未配置 DeepSeek API Key：请在「设置 - 联网搜索」填写，或把模型设置为 DeepSeek 以复用其 Key。"
        }
        if (query.isBlank()) return "搜索关键词不能为空"

        val body = JsonObject().apply {
            addProperty("query", query)
            addProperty("count", maxResults.coerceIn(1, 50))
            // 正文默认不取：一次 5 条整页会把上下文撑满，需要时由 fetch_url 单独抓。
            addProperty("need_content", false)
        }.toString()

        val request = HttpRequest.newBuilder(URI.create("$BASE_URL/v1/tools/search"))
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .timeout(Duration.ofSeconds(30))
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()

        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() !in 200..299) {
            return errorMessage(response.statusCode(), response.body())
        }

        return try {
            val root = JsonParser.parseString(response.body()).asJsonObject
            val results = root.get("results")
                ?.takeIf { it.isJsonArray }
                ?.asJsonArray
                ?.toList()
                .orEmpty()
                .mapIndexedNotNull { index, element -> formatResult(index, element) }

            if (results.isEmpty()) "未找到相关结果" else results.joinToString("\n\n")
        } catch (e: Exception) {
            "解析 DeepSeek 搜索响应失败: ${e.message}"
        }
    }

    /** 单条结果：标题（带发布日期）+ 链接 + 摘要；字段缺失到连标题链接都没有时整条丢掉。 */
    private fun formatResult(index: Int, element: JsonElement): String? {
        if (!element.isJsonObject) return null
        val item = element.asJsonObject
        val title = item.stringOrNull("title").orEmpty()
        val url = item.stringOrNull("url").orEmpty()
        if (title.isBlank() && url.isBlank()) return null
        // summary 缺失（或需更长内容时）退回 snippet，两者都没有就只给标题与链接。
        val summary = (item.stringOrNull("summary") ?: item.stringOrNull("snippet").orEmpty())
            .take(MAX_SUMMARY_CHARS)
        val published = item.stringOrNull("date")?.take(10)

        return buildString {
            append("${index + 1}. ").append(title.ifBlank { url })
            if (published != null) append("（").append(published).append("）")
            append("\n").append(url)
            if (summary.isNotBlank()) append("\n").append(summary)
        }
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        get(key)?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }

    /**
     * 错误提示写成模型能据此行动的话：Key 无效 / 余额不足 / 限流都在这里说清，
     * 其它情况优先取服务端返回的 `error.message`，比状态码本身有用。
     */
    private fun errorMessage(code: Int, body: String): String = when (code) {
        401 -> "DeepSeek API Key 无效或缺失，请在「设置 - 联网搜索」检查。"
        402 -> "DeepSeek 账号余额不足，无法调用搜索接口。"
        429 -> "DeepSeek 搜索请求过于频繁（超出 QPS 限制），请稍后重试。"
        else -> {
            val detail = runCatching {
                JsonParser.parseString(body).asJsonObject
                    .get("error")?.takeIf { it.isJsonObject }?.asJsonObject
                    ?.stringOrNull("message")
            }.getOrNull()
            "DeepSeek 搜索失败 HTTP $code: ${detail ?: body.take(300)}"
        }
    }

    companion object {
        private const val BASE_URL = "https://api.deepseek.com"

        /** 单条摘要上限：官方 summary 通常 600~800 字，再长对判断相关性没有增益。 */
        private const val MAX_SUMMARY_CHARS = 500

        private val httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build()
    }
}
