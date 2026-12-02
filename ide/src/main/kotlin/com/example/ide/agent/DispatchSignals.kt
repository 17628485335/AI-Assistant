package com.example.ide.agent

import com.example.core.agent.TaskShape
import com.example.ide.context.TurnContextBuilder
import java.io.File

/**
 * 把「发送这一刻的现场」折算成 [TaskShape]，交给 [com.example.core.agent.TaskShapePolicy] 判定。
 *
 * 为什么在发送路径上算、而不是让 agent 自己从 `<turn_context>` 里反推：
 * 一是 turn_context 是渲染给模型看的文本，按它反解既脆弱（措辞一改就失效）又晚一步；
 * 二是发送路径手上本来就有原始值（用户正文、@ 解析结果、编辑器快照），换算只是一次字符串与路径判断。
 *
 * 判据本身不在这里：`core` 的 `TaskShapePolicy` 才是唯一的出口，本类只负责「取数」，
 * 这样单测可以绕开 IDE，直接用 [shape] 的入参断言。
 */
object DispatchSignals {

    /**
     * @param request 用户这一轮的原文。
     * @param mentionedFiles 已解析出的 @ 引用（相对 cwd 或绝对路径，见 `mentionedPaths`）。
     * @param editor 发送时快照的编辑器现场（当前文件 / 选区）。
     * @param basePath 工程根目录：只用来判断 @ 引用是文件还是目录，并把绝对路径折回相对路径。
     */
    fun shape(
        request: String,
        mentionedFiles: List<String>,
        editor: TurnContextBuilder.EditorSnapshot?,
        basePath: String?,
    ): TaskShape {
        val directories = mentionedFiles.count { isDirectory(it, basePath) }
        // 入口 = @ 引用的文件 + 当前文件 + 多段选区各自的文件。
        // 单段选区的 Selection.file 是 null（文件由 Active File 给出），所以还要取 activeFile。
        val entries = buildList {
            mentionedFiles.filterNot { isDirectory(it, basePath) }.forEach { add(it) }
            (editor?.activeAbsolutePath ?: editor?.activeFile)?.let { add(it) }
            editor?.selections?.mapNotNull { it.file }?.forEach { add(it) }
        }.map { relativeTo(it, basePath) }
            .filter { it.isNotBlank() }
            .distinct()

        return TaskShape(
            request = request,
            entryFiles = entries,
            selectedRanges = editor?.selections?.size ?: 0,
            mentionedDirectories = directories,
        )
    }

    /** @ 引用里既有文件也有目录：目录按工程根解析，绝对路径直接看。 */
    private fun isDirectory(path: String, basePath: String?): Boolean {
        val file = File(path).let { if (it.isAbsolute || basePath == null) it else File(basePath, path) }
        return file.isDirectory
    }

    /** 绝对路径折成相对工程根的路径；本来就相对的保持原样（含工程外的绝对路径）。 */
    private fun relativeTo(path: String, basePath: String?): String {
        if (basePath.isNullOrBlank()) return path
        val base = basePath.trimEnd('/', '\\')
        val normalized = path.replace('\\', '/')
        val prefix = "$base/"
        return if (normalized.startsWith(prefix, ignoreCase = true)) {
            normalized.substring(prefix.length)
        } else {
            path
        }
    }
}
