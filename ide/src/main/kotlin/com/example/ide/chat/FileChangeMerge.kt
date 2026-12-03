@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.example.ide.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Size as GeometrySize
import com.example.core.tool.ToolFileChange
import com.example.ide.tools.readFileText
import com.intellij.openapi.project.Project
import java.io.File


// ---------------------------------------------------------------------------
// 文件变更卡片：diff 计算
// ---------------------------------------------------------------------------

/** 用执行前后的内容逐个文件算变更摘要；没有实际变化的不展示。 */
internal fun computeFileChanges(project: Project, tool: UiItem.Tool): List<FileChangeUi> {
    if (tool.pendingFiles.isEmpty()) return emptyList()
    return tool.pendingFiles.mapNotNull { (path, oldText) ->
        fileChangeOf(project, path, oldText, readFileText(path), tool.name)
    }
}

/**
 * 子代理带回来的改动：执行前后的全文都在事件里，直接算 diff，不用再读一次文件。
 *
 * 与 [computeFileChanges] 的差别只在数据来源：子代理的写操作发生在它自己的上下文里，
 * 主对话从没记过 `pendingFiles`，事后再读也只能看到改完的样子。
 */
internal fun subAgentChanges(project: Project, toolName: String, changes: List<ToolFileChange>): List<FileChangeUi> =
    changes.mapNotNull { change -> fileChangeOf(project, change.path, change.before, change.after, toolName) }

/** 单个文件的变更摘要；两侧内容都取不到、或前后完全一致时返回 null（不进卡片）。 */
private fun fileChangeOf(
    project: Project,
    path: String,
    oldText: String?,
    newText: String?,
    toolName: String,
): FileChangeUi? {
    val relative = displayRelativePath(project, path)
    return when {
        // 文件被删除。
        oldText != null && newText == null -> {
            val diff = LineDiff.compute(oldText, "")
            FileChangeUi(
                path = relative,
                kind = FileChangeKind.DELETE,
                added = 0,
                removed = diff.removed,
                diff = diff.diff,
                oldText = oldText,
                newText = null,
                toolName = toolName,
                absolutePath = path,
            )
        }
        // 新建或修改。
        newText != null -> {
            val diff = LineDiff.compute(oldText.orEmpty(), newText)
            val unchanged = oldText != null && diff.added == 0 && diff.removed == 0
            if (unchanged) {
                null
            } else {
                FileChangeUi(
                    path = relative,
                    kind = if (oldText == null) FileChangeKind.CREATE else FileChangeKind.MODIFY,
                    added = diff.added,
                    removed = diff.removed,
                    diff = diff.diff,
                    oldText = oldText,
                    newText = newText,
                    toolName = toolName,
                    absolutePath = path,
                )
            }
        }
        else -> null
    }
}

/**
 * 把一次工具调用产生的变更并入汇总列表，同一个文件只保留一行：
 * 旧内容沿用最早一次的值（撤销要还原到会话开始前的状态），增删行数累加，
 * 新建后又删除的文件仍然按「新建」处理，撤销时才会把残留文件删掉。
 */
internal fun mergeChanges(target: MutableList<FileChangeUi>, incoming: List<FileChangeUi>) {
    incoming.forEach { change ->
        val index = target.indexOfFirst { it.absolutePath == change.absolutePath }
        if (index < 0) {
            target += change
        } else {
            val old = target[index]
            target[index] = old.copy(
                kind = if (old.kind == FileChangeKind.CREATE) FileChangeKind.CREATE else change.kind,
                added = old.added + change.added,
                removed = old.removed + change.removed,
                diff = change.diff,
                newText = change.newText,
                toolName = change.toolName.ifBlank { old.toolName },
            )
        }
    }
}

internal fun displayRelativePath(project: Project, path: String): String {
    val base = project.basePath ?: return path
    return runCatching {
        File(base).toPath().relativize(File(path).toPath()).toString().replace(File.separatorChar, '/')
    }.getOrNull()?.ifBlank { path } ?: path
}
