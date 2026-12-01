package com.example.ide.chat

import com.example.ide.context.TurnContextBuilder

/**
 * 编辑器里一段被选中的代码：右键菜单（添加到对话 / 编辑 / 解释代码…）的输入。
 *
 * 在点击菜单的瞬间采集，之后即使编辑器选区消失（用户点进输入框）也依然有效：
 * 发送时由 [toEditorSnapshot] 覆盖实时采集到的编辑器快照。
 */
data class CodeSelection(
    /** 展示路径：工程内是相对 cwd 的路径，工程外保留绝对路径。 */
    val displayPath: String,
    val absolutePath: String,
    val startLine: Int,
    val endLine: Int,
    /** 代码块的语言标识（markdown fence 用），如 kotlin / python。 */
    val language: String,
    val code: String,
) {
    val fileName: String get() = displayPath.substringAfterLast('/').ifBlank { displayPath }

    /**
     * 单段选区转成本轮的编辑器快照。
     *
     * 保留实时快照里的诊断信息（只有同一个文件时才有意义），并把 Active File 指向代码所在文件，
     * 于是 turn_context 仍用原有的 `Selected Code (Lines a-b)` 格式（不带路径）。
     * 即使用户在点击菜单后又切了文件，本轮指的仍然是这份代码。
     */
    fun toEditorSnapshot(live: TurnContextBuilder.EditorSnapshot?): TurnContextBuilder.EditorSnapshot {
        val sameFile = live?.activeAbsolutePath == absolutePath
        return TurnContextBuilder.EditorSnapshot(
            activeFile = displayPath,
            activeAbsolutePath = absolutePath,
            cursorLine = if (sameFile) live?.cursorLine else null,
            diagnostics = if (sameFile) live?.diagnostics.orEmpty() else emptyList(),
            selections = listOf(toSelection(file = null)),
        )
    }

    /**
     * 转成 turn_context 里的一段选中代码。
     *
     * [file] 默认带上展示路径：多段选区时 Active File 未必是来源文件，必须逐段标明；
     * 单段传 null，保持旧格式不变（模型靠 Active File 定位）。
     */
    fun toSelection(file: String? = displayPath): TurnContextBuilder.Selection =
        TurnContextBuilder.Selection(startLine, endLine, language, code, file)
}
