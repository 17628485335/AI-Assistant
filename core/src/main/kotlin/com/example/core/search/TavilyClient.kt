package com.example.core.search

import com.google.gson.JsonParser
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

class TavilyClient(private val apiKey: String) {

    fun search(query: String, maxResults: Int = 5): String {
        if (apiKey.isBlank()) return "未配置 Tavily API Key，请在设置中填写。"
        if (query.isBlank()) return "搜索关键词不能为空"

        val body = com.google.gson.JsonObject().apply {
            addProperty("api_key", apiKey)
            addProperty("query", query)
            addProperty("search_depth", "basic")
            addProperty("max_results", maxResults.coerceIn(1, 10))
            addProperty("include_answer", true)
        }.toString()

        val request = HttpRequest.newBuilder(URI.create("https://api.tavily.com/search"))
            .header("Content-Type", "application/json")
            .timeout(Duration.ofSeconds(30))
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()

        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() !in 200..299) {
            return "Tavily API 错误 ${response.statusCode()}: ${response.body().take(300)}"
        }

        return try {
            val json = JsonParser.parseString(response.body()).asJsonObject
            val answer = json.get("answer")?.asString?.takeIf { it.isNotBlank() }
            val results = json.getAsJsonArray("results")?.mapIndexed { i, element ->
                val item = element.asJsonObject
                val title = item.get("title")?.asString.orEmpty()
                val url = item.get("url")?.asString.orEmpty()
                // 每条摘要 300 字符：足够判断相关性，再多模型也不需要。
                val content = item.get("content")?.asString.orEmpty().take(300)
                "${i + 1}. $title\n$url\n$content"
            }.orEmpty()

            buildString {
                if (!answer.isNullOrBlank()) append("摘要: $answer\n\n")
                if (results.isEmpty()) append("未找到相关结果")
                else append(results.joinToString("\n\n"))
            }
        } catch (e: Exception) {
            "解析 Tavily 响应失败: ${e.message}"
        }
    }

    companion object {
        private val httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build()
    }
}
