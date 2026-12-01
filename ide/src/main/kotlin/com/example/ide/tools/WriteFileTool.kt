package com.example.ide.tools

import com.example.core.tool.ToolFailure
import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParams
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VfsUtil
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.nio.file.Path

@ToolMeta(
    name = "write_file",
    description = "创建或覆盖文件内容，父目录不存在时自动创建。" +
        "调试用的复现文件只保留一个：同目录已有 Probe*.java/kt 时请直接修改它，不要新建 Probe2、Probe3。",
    icon = ToolIcons.WRITE_FILE,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "path", description = "目标文件路径", required = true),
        ToolParam(name = "content", description = "文件完整内容", required = true),
    ],
)
class WriteFileTool(private val project: Project) {
    fun handle(args: Map<String, Any?>): String {
        val cwd = args[ToolParams.CWD] as? String
        val path = args["path"] as? String ?: throw IllegalArgumentException("缺少 path 参数")
        val content = args["content"] as? String ?: throw IllegalArgumentException("缺少 content 参数")
        val target = ToolPaths.resolveTarget(project, cwd, path)
        probeVariantConflict(target)?.let { throw ToolFailure(it) }

        // path 已在本轮参数里，回显一次白付一次 token；失败分支才需要给路径定位。
        var result = "已写入"
        // 写进 .iml / .idea / build 目录的内容会被重新导入或重新构建覆盖，
        // 成功时就要说清楚，不能让模型以为问题已永久修复。
        val generated = ToolFiles.generatedNote(ToolPaths.root(project), target)
        ApplicationManager.getApplication().invokeAndWait {
            WriteCommandAction.runWriteCommandAction(project) {
                val parent = VfsUtil.createDirectoryIfMissing(target.parent.toString())
                if (parent == null) {
                    result = "无法创建父目录: ${target.parent}"
                } else {
                    val file = parent.findChild(target.fileName.toString())
                        ?: parent.createChildData(this, target.fileName.toString())
                    file.setBinaryContent(content.toByteArray(UTF_8))
                }
            }
        }
        return if (generated == null) result else "$result\n$generated"
    }

    /**
     * 「只保留一个复现文件」：同目录已有 Probe.java / ProbeN.java 时，拒绝再新建 Probe2、Probe3…
     *
     * 换一个文件名就等于重开一次调试循环（历史会话在 `target/probe` 下堆到 6 个文件、跑满 68 轮）。
     * 提示词里虽然有这条规则，但模型在长上下文下守不住，所以在工具层兜底：
     * 修改已存在的文件不受限制，只有「新建编号变体」会被拦。
     */
    private fun probeVariantConflict(target: Path): String? {
        val name = target.fileName.toString()
        val match = PROBE_VARIANT.matchEntire(name) ?: return null
        if (Files.exists(target)) return null
        val dir = target.parent ?: return null
        if (!Files.isDirectory(dir)) return null
        val ext = match.groupValues[1]
        val siblings = runCatching {
            Files.list(dir).use { stream -> stream.toList() }
        }.getOrDefault(emptyList()).map { it.fileName.toString() }
        val base = siblings.firstOrNull { it.equals("Probe.$ext", ignoreCase = true) }
            ?: siblings.firstOrNull { it != name && PROBE_ANY.matches(it) && it.endsWith(".$ext", ignoreCase = true) }
            ?: return null
        return "同目录已有复现文件 $base，不要再新建 $name；直接改 $base" +
            "（换一个文件名等于重开一次调试循环）。"
    }

    private companion object {
        /** Probe2.java / probe3.kt 这类「编号变体」。 */
        val PROBE_VARIANT = Regex("^[Pp]robe\\d+\\.(\\w+)$")

        /** 任意 Probe 开头的复现文件（Probe.java、Probe2.java…）。 */
        val PROBE_ANY = Regex("^[Pp]robe\\d*\\.\\w+$")
    }
}
