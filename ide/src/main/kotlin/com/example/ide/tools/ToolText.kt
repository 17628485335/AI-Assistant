package com.example.ide.tools

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.nio.file.Path

object ToolText {
    /** 通用上限（约 3k token）：单条工具结果不应超过这个量级，超出的部分对模型没有新信息。 */
    const val DEFAULT_MAX_CHARS = 12_000

    /** 列举类上限（目录、glob、大纲）：一行一个路径，条数多但信息密度低。 */
    const val LIST_MAX_CHARS = 6_000

    /** 搜索结果上限：分组后的「文件 + 行号 + 代码」信息密度更高，可以多给一点。 */
    const val SEARCH_MAX_CHARS = 8_000

    const val MAX_FILE_BYTES = 2L * 1024 * 1024

    /** 单次 read_file 最多返回的行数；超出时返回前 N 行并提示下一段范围。 */
    const val DEFAULT_MAX_LINES = 400

    fun truncate(text: String, maxChars: Int = DEFAULT_MAX_CHARS): String =
        if (text.length <= maxChars) {
            text
        } else {
            text.take(maxChars) + "\n...[已截断 ${text.length - maxChars} 字符]"
        }

    /**
     * 保留头 1/4 + 尾 3/4：日志类输出真正有用的是结尾（崩在哪、最后一行报什么）。
     *
     * 在工具内先裁到 agent 的单条限额以下，比让 agent 层事后截断更划算：
     * 那里已经拿不到「开头」与「结尾」的比例，也控制不了说明文案。
     */
    fun clipTail(text: String, maxChars: Int): String {
        if (text.length <= maxChars) return text
        val head = maxChars / 4
        val tail = maxChars - head
        val omitted = text.length - head - tail
        return buildString(maxChars + 128) {
            append(text, 0, head)
            append("\n...[中间省略 $omitted 字符]...\n")
            append(text, text.length - tail, text.length)
        }
    }

    /**
     * 把「文件 → 行列表」渲染成分组文本：同一文件的路径只出现一次，命中行只写行号。
     *
     * 搜索/符号/引用类结果默认逐行拼完整路径，同文件命中 20 行就重复 20 次同一前缀——
     * 这是这类工具结果里最大的 token 浪费，而且分组后并不损失任何定位信息。
     */
    fun renderGrouped(groups: Map<String, List<String>>): String =
        groups.filterValues { it.isNotEmpty() }.entries.joinToString("\n") { (path, lines) ->
            buildString {
                appendLine("$path (${lines.size})")
                lines.forEach { appendLine("  $it") }
            }.trimEnd()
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
     * [note] 是附在头部的补充说明（如符号链接指向），计入同一份字符预算——
     * 若由调用方在外面拼接，多出的字符会把尾部的 range 提示挤出预算。
     */
    fun readFileRange(
        path: Path,
        range: String?,
        maxLines: Int = DEFAULT_MAX_LINES,
        note: String? = null,
    ): String {
        if (!Files.isRegularFile(path)) return "[$path] 文件不存在或不是普通文件"
        // class/jar/图片解成 UTF-8 只会得到一堆乱码，发送给模型没有任何意义。
        if (!ToolFiles.isProbablyText(path)) {
            return "[$path] 是二进制文件，不能按文本读取。查 jar 里的类与方法请用 library_api（只传完整类名即可自动定位 jar）。"
        }
        if (Files.size(path) > MAX_FILE_BYTES) return "[文件过大，已跳过: $path]"
        val lines = readText(path).lines()
        val total = lines.size
        if (total == 0) return "[$path] 空文件"

        val limit = if (maxLines > 0) maxLines else total
        val parsed = parseRange(range, total)
        val start = parsed.first.coerceIn(1, total)
        val requestedEnd = parsed.second.coerceIn(start, minOf(total, start + limit - 1))

        // 大文件从头读取时附结构导读：让模型一次看到「有什么、大概在哪一行」，
        // 而不是把整文件分段读完才发现目标在最后一行。
        val outline = if (total >= OUTLINE_THRESHOLD && start == 1) outlineOf(lines) else null

        // 按字符预算切行：agent 对单条结果还有 12k 上限，超了会把尾部的
        //「继续读取用 range=…」一并截掉，模型就再也拿不到下一段范围，只能从头重读。
        val noteText = note?.let { if (it.endsWith("\n")) it else it + "\n" }.orEmpty()
        val budget = (DEFAULT_MAX_CHARS - HEADER_RESERVE - noteText.length - (outline?.length ?: 0) - TAIL_RESERVE)
            .coerceAtLeast(MIN_BODY_CHARS)
        val body = StringBuilder()
        var end = start - 1
        for (lineNo in start..requestedEnd) {
            val line = clampLine(lines[lineNo - 1])
            if (end >= start && body.length + line.length + 1 > budget) break
            if (body.isNotEmpty()) body.append('\n')
            body.append(line)
            end = lineNo
        }

        // 头部行号必须用实际返回的 end：按请求范围写会在字符预算提前截断时谎报，
        // 而模型正是拿这个数字推进下一次 range（于是重复读同一段或漏掉中间）。
        // 不重复 path：它已经在本轮 tool_calls.arguments 里，回显一次等于白付一次 token。
        val header = "Lines $start-$end of $total"
        val prefix = buildString {
            append(header).append('\n')
            append(noteText)
            if (outline != null) append(outline).append('\n')
        }

        if (end >= total) return prefix + body
        val nextStart = end + 1
        val nextEnd = minOf(total, end + limit)
        // 没取完请求的范围时要说清原因，否则模型会以为是文件只到这里。
        val trimmed = if (end < requestedEnd) "，已达单次字符上限" else ""
        return prefix + body + "\n\n[共 $total 行，本次返回 $start-$end$trimmed；" +
            "继续读取用 range=\"$nextStart-$nextEnd\"]"
    }

    /**
     * 在单个文件内按行搜串：只返回命中的行（带行号）。
     *
     * 为什么需要：模型手里只有整份读时，为了确认一个类名/坐标在不在往往把整个文件读完
     *（实测一次 105 行的 pom 占掉了本轮 62% 的工具输出）。搜串把「有没有」这类问题
     * 压成一行结果；[range] 仍可把搜索限在某个行段。
     *
     * 命中过多时只列前 [MAX_HITS] 处并报总数：继续缩小 pattern 比翻页省得多。
     * 零命中要说得足够死（「全文都没有」），否则模型会以为搜错地方而再整份读一遍。
     */
    fun searchFile(path: Path, pattern: String, range: String? = null): String {
        if (!Files.isRegularFile(path)) return "[$path] 文件不存在或不是普通文件"
        if (!ToolFiles.isProbablyText(path)) {
            return "[$path] 是二进制文件，不能按文本读取。查 jar 里的类与方法请用 library_api（只传完整类名即可自动定位 jar）。"
        }
        if (Files.size(path) > MAX_FILE_BYTES) return "[文件过大，已跳过: $path]"
        val lines = readText(path).lines()
        val total = lines.size
        if (total == 0) return "[$path] 空文件"

        val parsed = parseRange(range, total)
        val start = parsed.first.coerceIn(1, total)
        val end = parsed.second.coerceIn(start, total)
        val hits = ArrayList<String>()
        var matched = 0
        for (lineNo in start..end) {
            val line = clampLine(lines[lineNo - 1])
            if (!line.contains(pattern, ignoreCase = true)) continue
            matched++
            if (hits.size < MAX_HITS) hits += "L$lineNo: $line"
        }
        val scope = if (start == 1 && end == total) "全文 $total 行" else "第 $start-$end 行"
        if (matched == 0) {
            return "没有匹配：$scope 里没有出现「$pattern」（不区分大小写）。" +
                "这就是结论——需要确认的是「不存在」，不必再整份读这个文件。"
        }
        return buildString {
            append("匹配 $matched 处（$scope，不区分大小写）")
            if (matched > hits.size) append("，只列前 ${hits.size} 处，可缩小 pattern")
            append("：\n")
            hits.forEach { append(it).append('\n') }
        }.trimEnd()
    }

    /**
     * 单行过长时的硬截断。
     *
     * 压缩过的 JS/CSS、单行 JSON 都能到几十万字符，一行就能把整份预算吃完；
     * 这种情况下保留头部就够定位，没必要让一行挤掉后面所有行。
     */
    private fun clampLine(line: String): String =
        if (line.length <= LINE_MAX_CHARS) line else line.take(LINE_MAX_CHARS) + "…（本行过长，已截断）"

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

    /**
     * 超大文件的结构导读：只保留顶层声明（类型、函数、测试用例）。
     *
     * 缩进超过 [MAX_OUTLINE_INDENT] 的行属于方法体内部，全部跳过；
     * 命中项太少时不输出（说明这个文件不适合用声明来导航）。
     */
    fun outlineOf(lines: List<String>, limit: Int = MAX_OUTLINE_ITEMS): String? {
        val items = ArrayList<String>()
        lines.forEachIndexed { index, raw ->
            if (items.size >= limit) return@forEachIndexed
            val indent = raw.takeWhile { it == ' ' || it == '\t' }
            if (indent.length > MAX_OUTLINE_INDENT) return@forEachIndexed
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("//") || line.startsWith("*") || line.startsWith("/*")) {
                return@forEachIndexed
            }
            val isDeclaration = DECLARATION_PREFIXES.any { line.startsWith(it) } ||
                SHELL_FUNCTION.containsMatchIn(line)
            if (!isDeclaration) return@forEachIndexed
            items += "L${index + 1}: $line".take(OUTLINE_LINE_MAX)
        }
        if (items.size < MIN_OUTLINE_ITEMS) return null
        return buildString {
            appendLine("结构导读（顶层声明，已列 ${items.size} 项）：")
            items.forEach { appendLine("  $it") }
        }.trimEnd()
    }

    /** 超过该行数才附结构导读：小文件直接读完更省事。 */
    private const val OUTLINE_THRESHOLD = 800

    /** 文件内搜串最多列出的命中行数：再多就该缩小 pattern 了。 */
    private const val MAX_HITS = 40

    /** 单行超过这个长度就截断：压缩过的 JS/CSS 一行几十万字符，一条就吃光预算。 */
    private const val LINE_MAX_CHARS = 2_000

    /** 头部「Lines a-b of c」的字符预留：行号位数变化不影响预算，按最大值估。 */
    private const val HEADER_RESERVE = 40

    /** 给尾部「继续读取用 range=…」提示预留的字符：它绝不能被截掉。 */
    private const val TAIL_RESERVE = 220

    /** 正文预算的下限：至少要能显示几行，否则调用方看到的永远是空白。 */
    private const val MIN_BODY_CHARS = 2_000

    /** 结构导读只收顶层声明；超过该缩进的都是方法体内部。 */
    private const val MAX_OUTLINE_INDENT = 4

    private const val MAX_OUTLINE_ITEMS = 60
    private const val MIN_OUTLINE_ITEMS = 5
    private const val OUTLINE_LINE_MAX = 120

    private val DECLARATION_PREFIXES = listOf(
        "class ", "interface ", "object ", "enum ", "record ", "@interface",
        "fun ", "def ", "function ", "export ", "async function ",
        "public ", "private ", "protected ", "internal ", "static ",
        "describe(", "it(", "test(",
    )

    /** shell 函数的 `name() {` 写法。 */
    private val SHELL_FUNCTION = Regex("""^[\w.\-]+\s*\(\s*\)\s*\{""")
}
