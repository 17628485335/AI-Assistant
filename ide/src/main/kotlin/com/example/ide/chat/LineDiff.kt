package com.example.ide.chat

/**
 * 简化的行级 diff。
 *
 * 只做「去公共前缀 / 去公共后缀，中间整段视为删除 + 新增」，
 * 足以支撑 `apply_edit` 这类局部替换的 `+N / -M` 统计与变更预览；
 * 整文件重写时会退化为全量增删，这是可接受的近似。
 *
 * 不追求精确的 LCS：避免在几千行文件上跑 O(n×m) 的 DP 阻塞工具调用。
 */
object LineDiff {

    data class Result(
        val added: Int,
        val removed: Int,
        /** `+` / `-` 前缀的逐行文本，超过 [MAX_DIFF_LINES] 时截断。 */
        val diff: String,
    )

    private const val MAX_DIFF_LINES = 200

    fun compute(oldText: String, newText: String): Result {
        if (oldText == newText) return Result(0, 0, "")

        val oldLines = toLines(oldText)
        val newLines = toLines(newText)

        var prefix = 0
        val maxPrefix = minOf(oldLines.size, newLines.size)
        while (prefix < maxPrefix && oldLines[prefix] == newLines[prefix]) prefix++

        var suffix = 0
        while (suffix < maxPrefix - prefix &&
            oldLines[oldLines.size - 1 - suffix] == newLines[newLines.size - 1 - suffix]
        ) {
            suffix++
        }

        val removedLines = oldLines.subList(prefix, oldLines.size - suffix)
        val addedLines = newLines.subList(prefix, newLines.size - suffix)

        val builder = StringBuilder()
        removedLines.take(MAX_DIFF_LINES).forEach { builder.append('-').append(it).append('\n') }
        addedLines.take(MAX_DIFF_LINES).forEach { builder.append('+').append(it).append('\n') }
        if (removedLines.size > MAX_DIFF_LINES || addedLines.size > MAX_DIFF_LINES) {
            builder.append("… diff 已截断")
        }

        return Result(
            added = addedLines.size,
            removed = removedLines.size,
            diff = builder.toString().trimEnd(),
        )
    }

    /**
     * 空文本视为 0 行，并丢掉文件末尾换行产生的空行，
     * 否则「新建空文件」会被算成删了一行、「清空文件」会被算成加了一行。
     */
    private fun toLines(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val lines = text.split('\n')
        return if (lines.isNotEmpty() && lines.last().isEmpty()) lines.dropLast(1) else lines
    }
}
