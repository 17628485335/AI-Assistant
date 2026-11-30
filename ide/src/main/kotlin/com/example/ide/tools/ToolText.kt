package com.example.ide.tools

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.nio.file.Path

object ToolText {
    const val DEFAULT_MAX_CHARS = 20_000
    const val MAX_FILE_BYTES = 2L * 1024 * 1024

    /** 单次 read_file 最多返回的行数；超出时返回前 N 行并提示下一段范围。 */
    const val DEFAULT_MAX_LINES = 400

    fun truncate(text: String, maxChars: Int = DEFAULT_MAX_CHARS): String =
        if (text.length <= maxChars) {
            text
        } else {
            text.take(maxChars) + "\n...[已截断 ${text.length - maxChars} 字符]"
        }

    fun readFile(path: Path): String {
        if (Files.size(path) > MAX_FILE_BYTES) {
            return "[文件过大，已跳过: $path]"
        }
        return readText(path)
    }

    /**
     * 宽松解码：非法字节替换成 U+FFFD，**绝不**抛 `MalformedInputException`。
     *
     * 项目里常混有 GBK / ISO-8859-1 编码的文件（尤其 `.properties` 与构建产物），
     * 用 `Files.readAllLines(UTF_8)` 会直接抛 "Input length = 1"，把整个搜索带崩。
     */
    fun readText(path: Path): String = String(Files.readAllBytes(path), UTF_8)

    fun readLines(path: Path): List<String> {
        if (Files.size(path) > MAX_FILE_BYTES) return emptyList()
        return readText(path).lines()
    }

    /**
     * 按行范围读取文件。
     *
     * [range] 支持 `120-180`、`120-`、`-180`、`42` 四种写法；为空时从第 1 行开始。
     * 单次最多返回 [maxLines] 行，被截断时在末尾提示后续范围，引导模型分段读取而不是整文件灌入。
     */
    fun readFileRange(
        path: Path,
        range: String?,
        maxLines: Int = DEFAULT_MAX_LINES,
    ): String {
        if (Files.size(path) > MAX_FILE_BYTES) return "[文件过大，已跳过: $path]"
        val lines = readText(path).lines()
        val total = lines.size
        if (total == 0) return "[$path] 空文件"

        val limit = if (maxLines > 0) maxLines else total
        val parsed = parseRange(range, total)
        val start = parsed.first.coerceIn(1, total)
        val end = parsed.second.coerceIn(start, minOf(total, start + limit - 1))
        val body = lines.subList(start - 1, end).joinToString("\n")

        val header = "[$path] Lines $start-$end of $total"
        if (end >= total) return "$header\n$body"

        val nextStart = end + 1
        val nextEnd = minOf(total, end + limit)
        return "$header\n$body\n\n" +
            "[已截断：共 $total 行，本次返回 $start-$end。继续读取请用 range=\"$nextStart-$nextEnd\"，" +
            "或先用 search_code / find_symbol 定位目标行。]"
    }

    /** 解析范围表达式；解析失败时退回「从头开始」。 */
    private fun parseRange(range: String?, total: Int): Pair<Int, Int> {
        val text = range?.trim().orEmpty()
        if (text.isEmpty()) return 1 to total
        val parts = text.split('-', limit = 2)
        val start = parts[0].trim().toIntOrNull()
        val end = if (parts.size > 1) parts[1].trim().toIntOrNull() else start
        return when {
            start != null && start > 0 && end != null && end >= start -> start to end
            start != null && start > 0 -> start to total
            end != null && end > 0 -> 1 to end
            else -> 1 to total
        }
    }
}
