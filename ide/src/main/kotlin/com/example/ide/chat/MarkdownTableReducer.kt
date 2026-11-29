package com.example.ide.chat

/**
 * 把 Markdown 表格降级为项目符号列表。
 *
 * Jewel 的 Markdown 渲染器不支持 GFM 表格，模型一旦输出 `| a | b |`，
 * 整段会变成一条竖线密布的纯文本。这里在交给渲染器前做一次保守转换：
 * - 只处理「连续以 `|` 开头的行 + 分隔行」组成的表格块；
 * - 只处理「压缩到一行」的表格（竖线数量明显超过正常文本且含 `---`）；
 * - 代码块（``` 围栏）里的内容一律不动；
 * - 任何无法识别的结构原样返回，宁可丑也不误伤正常文本。
 *
 * 转换规则：首列作为列表项标题，其余列用 `：` 连接成说明，
 * 例如 `| AuthService.java | 改为返回 Optional |` → `- AuthService.java：改为返回 Optional`。
 */
object MarkdownTableReducer {

    fun reduce(text: String): String {
        if (!text.contains('|')) return text
        return try {
            transform(text)
        } catch (_: Exception) {
            text
        }
    }

    private fun transform(text: String): String {
        val lines = text.split('\n')
        val out = ArrayList<String>(lines.size)
        var inFence = false
        var index = 0

        while (index < lines.size) {
            val line = lines[index]
            if (line.trimStart().startsWith("```")) {
                inFence = !inFence
                out += line
                index++
                continue
            }
            if (inFence) {
                out += line
                index++
                continue
            }

            // 情况一：整张表被压成一行。
            if (isCompactTableLine(line)) {
                val expanded = expandCompactTable(line)
                if (expanded != null) {
                    out += tableToList(expanded)
                    index++
                    continue
                }
            }

            // 情况二：标准的多行表格块。
            if (isTableRow(line)) {
                val end = tableBlockEnd(lines, index)
                if (end > index + 1) {
                    out += tableToList(lines.subList(index, end))
                    index = end
                    continue
                }
            }

            out += line
            index++
        }
        return out.joinToString("\n")
    }

    private fun isTableRow(line: String): Boolean {
        val trimmed = line.trim()
        return trimmed.startsWith("|") && trimmed.count { it == '|' } >= 2
    }

    private fun isSeparatorRow(line: String): Boolean {
        val cells = cellsOf(line)
        return cells.isNotEmpty() && cells.all(::isSeparatorCell)
    }

    private fun isSeparatorCell(cell: String): Boolean =
        cell.contains('-') && cell.all { it == '-' || it == ':' }

    /**
     * 压缩到一行的表格：同一行里出现 **多个** `---` 单元格。
     * 标准分隔行（`|---|---|`）虽然也全是分隔单元格，但它的第一个单元格就是分隔符，
     * [expandCompactTable] 会因 `separatorIndex <= 0` 放弃，不会被误改。
     */
    private fun isCompactTableLine(line: String): Boolean {
        val trimmed = line.trim()
        if (!trimmed.contains("---")) return false
        return cellsOf(trimmed).count(::isSeparatorCell) >= 2
    }

    private fun cellsOf(line: String): List<String> =
        line.split('|').map { it.trim() }.filter { it.isNotEmpty() }

    /** 返回表格块的结束下标（不含）；块内没有分隔行时返回 start。 */
    private fun tableBlockEnd(lines: List<String>, start: Int): Int {
        var cursor = start
        var separatorSeen = false
        while (cursor < lines.size && isTableRow(lines[cursor])) {
            if (isSeparatorRow(lines[cursor])) separatorSeen = true
            cursor++
        }
        return if (separatorSeen) cursor else start
    }

    private fun tableToList(block: List<String>): List<String> {
        val rows = block.map(::cellsOf).filter { it.isNotEmpty() }
        if (rows.size < 2) return block
        val separatorIndex = rows.indexOfFirst { row -> row.all(::isSeparatorCell) }
        val data = if (separatorIndex >= 0) rows.drop(separatorIndex + 1) else rows.drop(1)
        val bullets = data.mapNotNull { row ->
            val label = row.firstOrNull()?.trim().orEmpty()
            if (label.isEmpty()) return@mapNotNull null
            val rest = row.drop(1).joinToString("：").trim()
            if (rest.isEmpty()) "- $label" else "- $label：$rest"
        }
        return bullets.ifEmpty { block }
    }

    /** 把压缩成一行的表格还原成标准的多行表格。 */
    private fun expandCompactTable(line: String): List<String>? {
        val cells = cellsOf(line)
        if (cells.size < 4) return null

        val separatorIndex = cells.indexOfFirst(::isSeparatorCell)
        if (separatorIndex <= 0) return null

        var separators = 1
        while (separatorIndex + separators < cells.size && isSeparatorCell(cells[separatorIndex + separators])) {
            separators++
        }
        val columns = separators.coerceAtLeast(1)
        val header = cells.take(separatorIndex)
        val data = cells.drop(separatorIndex + separators)
        // 表头列数必须与分隔行完全一致：多出来的单元格说明表格前面混了正文，
        // 这时放弃转换，保留原文更安全。
        if (data.isEmpty() || header.size != columns) return null

        val rows = ArrayList<String>(data.size / columns + 2)
        rows += "| " + header.take(columns).joinToString(" | ") + " |"
        rows += "| " + List(columns) { "---" }.joinToString(" | ") + " |"
        data.chunked(columns).forEach { row ->
            rows += "| " + row.joinToString(" | ") + " |"
        }
        return rows
    }
}
