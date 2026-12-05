package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParams
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.nio.file.Path

@ToolMeta(
    name = "apply_patch",
    description = "应用多文件补丁，支持 *** Begin Patch 与标准 unified diff 格式。" +
        "同一文件的多个不连续修改可以放在一个 Update File 块里用多个 @@ hunk 一次提交。",
    icon = ToolIcons.APPLY_PATCH,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "patch", description = "补丁内容", required = true),
    ],
)
class ApplyPatchTool(private val project: Project) {
    fun handle(args: Map<String, Any?>): String {
        val cwd = args[ToolParams.CWD] as? String
        val patch = args["patch"] as? String ?: throw IllegalArgumentException("缺少 patch 参数")
        val ops = parsePatch(patch)
        if (ops.isEmpty()) return "补丁为空或格式不支持"

        val pending = mutableListOf<Pending>()
        for (op in ops) {
            when (op) {
                is AddFile -> {
                    val target = ToolPaths.resolveTarget(project, cwd, op.path)
                    if (Files.exists(target)) return "文件已存在: ${op.path}"
                    pending += Pending(target, op.lines.joinToString("\n", postfix = "\n"))
                }
                is DeleteFile -> {
                    val target = ToolPaths.resolveFile(project, cwd, op.path)
                    pending += Pending(target, null)
                }
                is UpdateFile -> {
                    val target = ToolPaths.resolveFile(project, cwd, op.path)
                    val original = ToolText.readLines(target)
                    // 上下文可能直接从 read_file 输出复制（正文带 `L12: ` 行号）：
                    // 先原样匹配，不成再把行号剥掉重试，否则模型只能反复重写同一份补丁。
                    val updated = applyHunks(original, op.hunks)
                        ?: applyHunks(original, stripLineNumberPrefixes(op.hunks))
                        ?: return "补丁上下文不匹配: ${op.path}（若上下文是从 read_file 复制的，记得去掉每行开头的 `L12: ` 行号）"
                    pending += Pending(target, updated.joinToString("\n", postfix = "\n"))
                }
            }
        }

        ApplicationManager.getApplication().invokeAndWait {
            WriteCommandAction.runWriteCommandAction(project) {
                pending.forEach { change ->
                    val vfile = LocalFileSystem.getInstance().findFileByPath(change.path.toString())
                    if (change.content == null) {
                        vfile?.delete(this)
                    } else {
                        if (vfile == null) {
                            val parent = VfsUtil.createDirectoryIfMissing(change.path.parent.toString())
                            val created = parent?.createChildData(this, change.path.fileName.toString())
                            created?.setBinaryContent(change.content.toByteArray(UTF_8))
                        } else {
                            vfile.setBinaryContent(change.content.toByteArray(UTF_8))
                        }
                    }
                }
            }
        }

        return "已应用补丁（${pending.size} 个文件）"
    }

    private data class Pending(val path: Path, val content: String?)

    private sealed interface PatchOp

    private data class PatchHunk(
        val oldLines: List<String>,
        val newLines: List<String>,
        val startLine: Int?,
    )

    private data class UpdateFile(val path: String, val hunks: List<PatchHunk>) : PatchOp

    private data class AddFile(val path: String, val lines: List<String>) : PatchOp

    private data class DeleteFile(val path: String) : PatchOp

    private fun parsePatch(patch: String): List<PatchOp> {
        val ops = mutableListOf<PatchOp>()
        var mode: String? = null
        var path: String? = null
        var hunks = mutableListOf<PatchHunk>()
        var addLines = mutableListOf<String>()
        var oldLines = mutableListOf<String>()
        var newLines = mutableListOf<String>()
        var hunkStart: Int? = null

        fun flushHunk() {
            if (oldLines.isNotEmpty() || newLines.isNotEmpty()) {
                hunks += PatchHunk(oldLines.toList(), newLines.toList(), hunkStart)
            }
            oldLines = mutableListOf()
            newLines = mutableListOf()
            hunkStart = null
        }

        fun flushOp() {
            flushHunk()
            when (mode) {
                "update" -> path?.let { ops += UpdateFile(it, hunks.toList()) }
                "add" -> path?.let { ops += AddFile(it, addLines.toList()) }
                "delete" -> path?.let { ops += DeleteFile(it) }
            }
            mode = null
            path = null
            hunks = mutableListOf()
            addLines = mutableListOf()
            hunkStart = null
        }

        patch.lineSequence().forEach { raw ->
            val line = raw.trimEnd('\r')
            when {
                line.startsWith("*** Begin Patch") -> Unit
                line.startsWith("*** End Patch") -> flushOp()
                line.startsWith("*** Update File:") -> {
                    flushOp()
                    mode = "update"
                    path = line.removePrefix("*** Update File:").trim()
                }
                line.startsWith("*** Add File:") -> {
                    flushOp()
                    mode = "add"
                    path = line.removePrefix("*** Add File:").trim()
                }
                line.startsWith("*** Delete File:") -> {
                    flushOp()
                    mode = "delete"
                    path = line.removePrefix("*** Delete File:").trim()
                }
                line.startsWith("--- ") && mode == null -> {
                    mode = "update"
                    path = cleanDiffPath(line.removePrefix("--- "))
                }
                line.startsWith("+++ ") && mode == "update" -> Unit
                line.startsWith("@@") -> {
                    flushHunk()
                    hunkStart = parseHunkStart(line)
                }
                line.startsWith("\\ No newline") -> Unit
                line.startsWith("+") && mode == "add" -> addLines += line.drop(1)
                line.startsWith("-") -> oldLines += line.drop(1)
                line.startsWith("+") -> newLines += line.drop(1)
                line.startsWith(" ") -> {
                    val content = line.drop(1)
                    oldLines += content
                    newLines += content
                }
            }
        }
        flushOp()
        return ops
    }

    private fun applyHunks(original: List<String>, hunks: List<PatchHunk>): List<String>? {
        var working = original
        for (hunk in hunks) {
            if (hunk.oldLines.isEmpty()) {
                val at = ((hunk.startLine ?: 1) - 1).coerceIn(0, working.size)
                working = working.subList(0, at) + hunk.newLines + working.subList(at, working.size)
            } else {
                val index = indexOfSequence(working, hunk.oldLines) ?: return null
                working = working.subList(0, index) + hunk.newLines +
                    working.subList(index + hunk.oldLines.size, working.size)
            }
        }
        return working
    }

    private fun indexOfSequence(source: List<String>, target: List<String>): Int? {
        if (target.isEmpty()) return 0
        for (i in 0..source.size - target.size) {
            if (source.subList(i, i + target.size) == target) return i
        }
        return null
    }

    /** 把补丁上下文行里的 `L12: ` 前缀剥掉：有的块本来就不带行号，剥不动时原样返回。 */
    private fun stripLineNumberPrefixes(hunks: List<PatchHunk>): List<PatchHunk> {
        fun strip(lines: List<String>): List<String> =
            ToolText.stripLineNumbers(lines.joinToString("\n"), minLines = 2)?.lines() ?: lines
        return hunks.map { it.copy(oldLines = strip(it.oldLines), newLines = strip(it.newLines)) }
    }

    private fun cleanDiffPath(raw: String): String {
        val value = raw.trim()
        return if (value.startsWith("a/") || value.startsWith("b/")) value.substring(2) else value
    }

    private fun parseHunkStart(line: String): Int? =
        Regex("""^@@ -(\d+)(?:,\d+)? \+\d+(?:,\d+)? @@""")
            .find(line)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
}
