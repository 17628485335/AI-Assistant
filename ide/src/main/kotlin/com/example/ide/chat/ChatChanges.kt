@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.example.ide.chat

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.vfs.LocalFileSystem
import java.io.File

// -----------------------------------------------------------------------
// 文件变更汇总卡片（输入框上方）
// -----------------------------------------------------------------------

/**
 * 保留：文件维持改动后的状态，卡片收起，对应的 Diff 标签页一并关掉。
 *
 * 保留从不碰文件内容——这里只清列表、关标签页；写回旧内容只发生在 [applyRevert]。
 */
internal fun ChatModel.keepAllChanges() {
    val changes = activeSession.pendingChanges.toList()
    activeSession.pendingChanges.clear()
    changes.forEach {
        activeSession.settledChanges[it.absolutePath] = true
        closeFileDiff(project, it)
        syncEditorWithDisk(it)
    }
    persistChangeState(activeSession)
}

/**
 * 保留单个文件：文件保持改动后的内容，不再需要确认。
 *
 * 同时关闭「查看变更」打开的 Diff 标签页——保留意味着这处对比已经处理完，
 * 留在编辑器里既占位置，也容易让人误以为还有改动待确认。
 * 这里不写任何文件内容。
 */
internal fun ChatModel.keepChange(change: FileChangeUi) {
    activeSession.pendingChanges.removeAll { it.absolutePath == change.absolutePath }
    activeSession.settledChanges[change.absolutePath] = true
    persistChangeState(activeSession)
    closeFileDiff(project, change)
    syncEditorWithDisk(change)
}

/**
 * 让编辑器显示「保留的版本」。
 *
 * 文件内容本来就是工具写入后的新内容（在磁盘上），这里只刷新 VFS、并让未修改的文档重新加载，
 * 避免 Diff 标签页关掉后编辑器仍停留在改动前的旧副本，看起来像文件被还原了。
 * 有未保存修改的文档一律不动（那是用户自己的编辑）。
 */
internal fun ChatModel.syncEditorWithDisk(change: FileChangeUi) {
    val path = change.absolutePath.ifBlank { change.path }
    refreshVfs(path)
    val virtualFile = LocalFileSystem.getInstance()
        .findFileByPath(path.replace(File.separatorChar, '/')) ?: return
    val manager = FileDocumentManager.getInstance()
    val document = manager.getDocument(virtualFile) ?: return
    val diskText = runCatching { File(path).readText() }.getOrNull() ?: return
    if (document.text == diskText || manager.isDocumentUnsaved(document)) return
    runCatching { manager.reloadFromDisk(document) }
}

/** 撤销全部：把所有文件还原成本次会话改动前的内容，新建的文件直接删除。 */
internal fun ChatModel.revertAllChanges() {
    val changes = activeSession.pendingChanges.toList()
    if (changes.isEmpty()) return
    val message = buildString {
        append("将 ${changes.size} 个文件还原到本次会话修改前的状态？")
        if (changes.any { it.oldText == null }) append("\n新建的文件会被删除。")
    }
    val confirmed = Messages.showYesNoDialog(project, message, "撤销文件变更", Messages.getWarningIcon()) == Messages.YES
    if (confirmed) applyRevert(changes)
}

/** 撤销单个文件。 */
internal fun ChatModel.revertChange(change: FileChangeUi) {
    applyRevert(listOf(change))
}

internal fun ChatModel.showDiff(change: FileChangeUi) = openFileDiff(project, change)

/** 落盘还原；写文件包在 WriteCommandAction 里，IDE 的本地历史才能把它记成一次可再撤销的改动。 */
internal fun ChatModel.applyRevert(changes: List<FileChangeUi>) {
    var reverted = 0
    var failed = 0
    val revertedPaths = HashSet<String>()
    WriteCommandAction.runWriteCommandAction(project) {
        changes.forEach { change ->
            if (revertFile(change)) {
                reverted++
                revertedPaths += change.absolutePath
            } else {
                failed++
            }
        }
    }
    // 只把真正还原成功的算作已处理：失败的那几处继续留在待确认列表，用户还能再点一次。
    revertedPaths.forEach { activeSession.settledChanges[it] = false }
    activeSession.pendingChanges.removeAll { it.absolutePath in revertedPaths }
    if (revertedPaths.isNotEmpty()) persistChangeState(activeSession)
    // 撤销后这处对比已经失效（文件已回到改动前），连同「查看变更」打开的 Diff 标签页一起关掉。
    // 注意放在 WriteCommandAction 之外：关闭编辑器不需要（也不应该）在写动作里做。
    changes.forEach { closeFileDiff(project, it) }
    when {
        reverted == 0 && failed == 0 -> Unit
        failed > 0 -> notify("已撤销 $reverted 个文件，$failed 个失败")
        else -> notify("已撤销 $reverted 个文件")
    }
}

internal fun ChatModel.revertFile(change: FileChangeUi): Boolean {
    val path = change.absolutePath.ifBlank { change.path }
    val file = File(path)
    val done = runCatching {
        val oldText = change.oldText
        if (oldText == null) {
            // 会话内新建的文件：撤销即删除。
            !file.exists() || file.delete()
        } else {
            file.parentFile?.mkdirs()
            file.writeText(oldText)
            true
        }
    }.getOrDefault(false)
    if (done) refreshVfs(path)
    return done
}

internal fun ChatModel.refreshVfs(path: String) {
    val local = LocalFileSystem.getInstance()
    val portable = path.replace(File.separatorChar, '/')
    // 父目录一并刷新：新建/删除的文件要靠刷新父目录才能同步到 VFS。
    File(path).absoluteFile.parent?.let { local.refreshAndFindFileByPath(it.replace(File.separatorChar, '/')) }
    local.refreshAndFindFileByPath(portable)
}
