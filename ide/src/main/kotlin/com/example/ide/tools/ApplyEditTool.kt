package com.example.ide.tools

import com.example.core.tool.ToolFailure
import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.example.core.tool.ToolParams
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile

@ToolMeta(
    name = "apply_edit",
    description = "把文件中**唯一**的一段 old_text 替换为 new_text（要求逐字符匹配，含缩进）。" +
        "多处命中会直接失败并给出行号：请带上更多上下文重来，或确认后传 replace_all=true。" +
        "同一文件有多处不连续修改时，优先用 apply_patch 一次提交多个 hunk；" +
        "也可在同一批里发多个 apply_edit。按行号替换请用 edit_lines。新建文件请用 write_file。",
    icon = ToolIcons.APPLY_EDIT,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "path", description = "文件路径", required = true),
        ToolParam(name = "old_text", description = "要替换的原文（含缩进，尽量多带上下文以保证唯一）", required = true),
        ToolParam(name = "new_text", description = "替换后的新文本；传空字符串表示删除这段", required = true),
        ToolParam(
            name = "replace_all",
            type = ToolParamType.BOOLEAN,
            description = "true = 替换全部命中（仅用于批量改名等明确场景），默认 false",
        ),
    ],
)
class ApplyEditTool(private val project: Project) {
    fun handle(args: Map<String, Any?>): String {
        val target = ToolPaths.resolveFile(project, args[ToolParams.CWD], args["path"])
        val oldText = args["old_text"] as? String ?: throw IllegalArgumentException("缺少 old_text 参数")
        var newText = args["new_text"] as? String ?: throw IllegalArgumentException("缺少 new_text 参数")
        if (oldText.isEmpty()) throw ToolFailure("old_text 不能为空")
        val replaceAll = args["replace_all"] as? Boolean ?: false

        val file = localFile(target)
        val text = readText(file)

        // CRLF 文件里 old_text 通常是模型按 read_file 的输出（LF）拼的，先原样试，失败再按文件换行符归一。
        var needle = normalizeEol(oldText, text)
        var hits = occurrences(text, needle)
        // read_file 正文每行带 `L12: ` 前缀，模型常整段复制过来：先剥行号再试一次。
        // 不处理就会回「未找到 old_text」，模型只能再读一遍文件（实测正是如此）。
        var strippedNumbers = false
        if (hits.isEmpty()) {
            val stripped = ToolText.stripLineNumbers(oldText)?.let { normalizeEol(it, text) }
            if (stripped != null && stripped != needle) {
                val retry = occurrences(text, stripped)
                if (retry.isNotEmpty()) {
                    needle = stripped
                    hits = retry
                    strippedNumbers = true
                }
            }
        }
        if (hits.isEmpty()) {
            throw ToolFailure(
                "未找到 old_text（第一行：${oldText.lineSequence().firstOrNull()?.trim()?.take(80)}）。" +
                    "文件共 ${text.count { it == '\n' } + 1} 行，建议先 read_file 复核当前内容再改。",
            )
        }
        if (hits.size > 1 && !replaceAll) {
            // 静默替换全部是这里最危险的行为：`return null`、`}` 这种片段能一次改坏整个文件。
            val lines = hits.take(8).map { lineOf(text, it) }
            throw ToolFailure(
                "old_text 命中了 ${hits.size} 处（第 ${lines.joinToString(", ")} 行），" +
                    "为避免误改未执行。请带上更多上下文使其唯一；确需全部替换请传 replace_all=true。" +
                    if (hits.size > 8) "（行号只列前 8 处）" else "",
            )
        }

        // 与 old_text 同理：从 read_file 输出整段复制的多行块也带行号，写进去就是往源码里插 `L12: `。
        // old_text 已经证明是从工具输出来的（剥过行号），单行 new_text 也一并处理。
        ToolText.stripLineNumbers(newText, minLines = if (strippedNumbers) 1 else 2)?.let { newText = it }

        val updated = if (replaceAll) {
            text.replace(needle, newText)
        } else {
            val at = hits.first()
            text.replaceRange(at, at + needle.length, newText)
        }
        if (updated == text) return "文件内容未变化（new_text 与 old_text 等价）"
        writeText(file, updated, project)

        val line = lineOf(text, hits.first())
        val relative = ToolPaths.relative(ToolPaths.root(project), target)
        // 改在 .iml / .idea / build 目录里的内容会被重新导入或重新构建覆盖：
        // 不提醒的话，模型会把「波浪线消失了」当成问题已修好（实测正是如此）。
        val generated = ToolFiles.generatedNote(ToolPaths.root(project), target)?.let { "\n$it" }.orEmpty()
        val numberNote = if (strippedNumbers) "（old_text 的行号前缀已自动去掉）" else ""
        return if (replaceAll) {
            "已更新 $relative：替换 ${hits.size} 处（首个在第 $line 行）$numberNote" + position(relative, line) + generated
        } else {
            "已更新 $relative（第 $line 行）$numberNote" + position(relative, line) + generated
        }
    }
}

@ToolMeta(
    name = "edit_lines",
    description = "按行号替换文件中的一段（1-based，含 end_line）。" +
        "整块重写方法体、删掉连续若干行时最稳，不依赖「找唯一片段」这个前提。" +
        "new_text 为空表示删除这些行；行号请先用 read_file 或 file_outline 确认。",
    icon = ToolIcons.APPLY_EDIT,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "path", description = "文件路径", required = true),
        ToolParam(name = "start_line", type = ToolParamType.INTEGER, description = "起始行（含），1-based", required = true),
        ToolParam(name = "end_line", type = ToolParamType.INTEGER, description = "结束行（含），等于 start_line 表示只改一行", required = true),
        ToolParam(name = "new_text", description = "替换后的内容，可多行；传空字符串表示删除这些行", required = true),
    ],
)
class EditLinesTool(private val project: Project) {

    fun handle(args: Map<String, Any?>): String {
        val target = ToolPaths.resolveFile(project, args[ToolParams.CWD], args["path"])
        val start = (args["start_line"] as? Number)?.toInt() ?: throw IllegalArgumentException("缺少 start_line 参数")
        val end = (args["end_line"] as? Number)?.toInt() ?: start
        val newText = (args["new_text"] as? String ?: throw IllegalArgumentException("缺少 new_text 参数"))
            // read_file 的正文带 `L<行号>: ` 前缀，整段复制过来会把行号当代码写进去。
            .let { ToolText.stripLineNumbers(it, minLines = 2) ?: it }
        if (start < 1 || end < start) throw ToolFailure("行号不合法：start_line=$start, end_line=$end（应为 1 ≤ start ≤ end）")

        val file = localFile(target)
        val text = readText(file)
        val eol = if (text.contains("\r\n")) "\r\n" else "\n"
        // 用 offsets 而不是重新拼接整个文件：能原样保留行尾（含文件末尾无换行的情况）。
        val offsets = lineStartOffsets(text)
        val total = offsets.size
        if (start > total) {
            throw ToolFailure("start_line=$start 超出文件范围（共 $total 行）")
        }
        if (end > total) throw ToolFailure("end_line=$end 超出文件范围（共 $total 行）")

        val from = offsets[start - 1]
        val to = if (end < total) offsets[end] else text.length
        // 末行原本没有换行符时，替换后也不补：否则会悄悄改变文件末尾结构。
        val keepNoEol = to == text.length && !text.endsWith("\n")
        val body = when {
            newText.isEmpty() -> ""
            keepNoEol -> newText.trimEnd('\n', '\r').replace("\r\n", "\n").replace("\n", eol)
            else -> newText.trimEnd('\n', '\r').replace("\r\n", "\n").replace("\n", eol) + eol
        }
        val updated = text.replaceRange(from, to, body)
        if (updated == text) return "文件内容未变化（第 $start-$end 行与 new_text 等价）"
        writeText(file, updated, project)

        val replaced = end - start + 1
        val inserted = if (body.isEmpty()) 0 else body.count { it == '\n' }
        val relative = ToolPaths.relative(ToolPaths.root(project), target)
        val generated = ToolFiles.generatedNote(ToolPaths.root(project), target)?.let { "\n$it" }.orEmpty()
        return "已更新 $relative：第 $start-$end 行（$replaced 行）→ $inserted 行" + position(relative, start) + generated
    }
}

/**
 * 机器可读的改动位置：`路径:行号`，单独一行方便模型原样抄写。
 *
 * 回复里的引用 chip 只有带行号才会跳到改动处（行号写入锚点见 `FilePathLinks.parse`）；
 * 让模型从「第 N 行」这种自然语言里抠数字并不可靠，直接给一个能照抄的串。
 */
private fun position(path: String, line: Int): String = "\n位置：$path:$line"

private fun localFile(target: java.nio.file.Path): VirtualFile =
    LocalFileSystem.getInstance().findFileByNioFile(target)
        ?: throw ToolFailure("文件不存在: $target")

private fun readText(file: VirtualFile): String =
    String(file.contentsToByteArray(), Charsets.UTF_8)

private fun writeText(file: VirtualFile, text: String, project: Project) {
    ApplicationManager.getApplication().invokeAndWait {
        WriteCommandAction.runWriteCommandAction(project) {
            file.setBinaryContent(text.toByteArray(Charsets.UTF_8))
        }
    }
}

/**
 * 按文件换行符归一模型给的文本：CRLF 文件里 old_text 通常是照 read_file（LF）拼的。
 * 已经在原文件里能直接命中时保持原样，避免把本来匹配的混合行尾改坏。
 */
private fun normalizeEol(raw: String, fileText: String): String = when {
    fileText.contains(raw) -> raw
    fileText.contains("\r\n") -> raw.replace("\r\n", "\n").replace("\n", "\r\n")
    else -> raw
}

/** old_text 在全文中的所有命中位置。 */
private fun occurrences(text: String, needle: String): List<Int> {
    if (needle.isEmpty()) return emptyList()
    val result = ArrayList<Int>()
    var index = text.indexOf(needle)
    while (index >= 0) {
        result += index
        index = text.indexOf(needle, index + needle.length)
    }
    return result
}

/** 字符偏移 → 1-based 行号。 */
private fun lineOf(text: String, offset: Int): Int {
    var line = 1
    for (i in 0 until minOf(offset, text.length)) if (text[i] == '\n') line++
    return line
}

/** 每行起始偏移；最后一行即使为空也算一行。 */
private fun lineStartOffsets(text: String): List<Int> {
    val offsets = ArrayList<Int>()
    offsets += 0
    text.forEachIndexed { index, c -> if (c == '\n' && index + 1 <= text.length - 1) offsets += index + 1 }
    return offsets
}
