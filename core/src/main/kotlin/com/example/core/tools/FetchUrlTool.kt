package com.example.core.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets.UTF_8
import java.time.Duration

/**
 * 抓取网页正文：`web_search` 只返回 400 字摘要，读到具体文档时需要它补全。
 *
 * 不引入 HTML 解析库：先去 script/style，再用换行化块级标签、剥离剩余标签、还原常见实体，
 * 对文档站/博客足够，遇到强依赖 JS 渲染的页面会返回空正文并给出提示。
 */
@ToolMeta(
    name = "fetch_url",
    description = "抓取指定 URL 的正文（HTML 自动转纯文本），用于阅读 web_search 结果、官方文档或错误页。",
    icon = ToolIcons.FETCH_URL,
    params = [
        ToolParam(name = "url", description = "完整 http/https 地址", required = true),
        ToolParam(name = "max_chars", type = ToolParamType.INTEGER, description = "最多返回字符数，默认 6000"),
    ],
)
class FetchUrlTool {

    fun handle(args: Map<String, Any?>): String {
        val url = (args["url"] as? String)?.trim().orEmpty()
        require(url.startsWith("http://") || url.startsWith("https://")) {
            "url 必须以 http:// 或 https:// 开头"
        }
        val maxChars = (args["max_chars"] as? Number)?.toInt()?.coerceIn(500, 40_000) ?: 6_000

        val client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build()
        val request = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(20))
            .header("User-Agent", "Mozilla/5.0 (compatible; Praxis/1.0)")
            .header("Accept", "text/html,application/json,text/plain,*/*")
            .GET()
            .build()

        // 先按字节截断再解码：整页 HTML 可能几十 MB，BodyHandlers.ofString 会先整份读进内存。
        val response = client.send(request, HttpResponse.BodyHandlers.ofInputStream())
        val status = response.statusCode()
        if (status !in 200..299) {
            response.body().close()
            return "HTTP $status for $url"
        }
        val contentType = response.headers().firstValue("content-type").orElse("")
        val raw = response.body().use { it.readNBytes(MAX_BODY_BYTES + 1) }
        val oversized = raw.size > MAX_BODY_BYTES
        val body = String(raw, 0, minOf(raw.size, MAX_BODY_BYTES), UTF_8)
        val text = if (contentType.contains("html", ignoreCase = true)) htmlToText(body) else body.trim()
        if (text.isBlank()) {
            return "(正文为空：页面可能依赖 JavaScript 渲染)"
        }
        // url 与 status 在成功时没有信息量：url 是刚传的参数，status 非 2xx 已在上面单独返回。
        val clipped = if (text.length > maxChars) {
            text.take(maxChars) + "\n\n... [已截断，共 ${text.length} 字符]"
        } else {
            text
        }
        // 超限时说明「只读了前 5MB」，避免模型以为页面到这里就结束了。
        return if (oversized) {
            clipped + "\n\n[响应体超过 ${MAX_BODY_BYTES / 1024 / 1024}MB，只读取了开头部分]"
        } else {
            clipped
        }
    }

    private fun htmlToText(html: String): String {
        var text = html
            .replace(Regex("(?is)<(script|style|noscript|svg|template)[^>]*>.*?</\\1>"), " ")
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</(p|div|li|tr|h[1-6]|section|article|pre|blockquote)>"), "\n")
            .replace(Regex("(?s)<[^>]+>"), " ")
        for ((entity, char) in ENTITIES) {
            text = text.replace(entity, char)
        }
        return text.lineSequence()
            .map { it.replace('\u00A0', ' ').replace(Regex("[ \\t]{2,}"), " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private companion object {
        /** 响应体硬上限：超过就只读开头，避免一个几十 MB 的页面先把堆内存吃满。 */
        const val MAX_BODY_BYTES = 5 * 1024 * 1024

        val ENTITIES = listOf(
            "&nbsp;" to " ",
            "&amp;" to "&",
            "&lt;" to "<",
            "&gt;" to ">",
            "&quot;" to "\"",
            "&#39;" to "'",
            "&apos;" to "'",
            "&mdash;" to "—",
            "&ndash;" to "–",
        )
    }
}
