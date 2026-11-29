package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParams
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem

@ToolMeta(
    name = "apply_edit",
    description = "将文件中匹配的 old_text 替换为 new_text，需要精确匹配。",
    icon = ToolIcons.APPLY_EDIT,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "path", description = "文件路径", required = true),
        ToolParam(name = "old_text", description = "要替换的原始文本", required = true),
        ToolParam(name = "new_text", description = "替换后的新文本", required = true),
    ],
)
class ApplyEditTool(private val project: Project) {
    fun handle(args: Map<String, Any?>): String {
        val cwd = args[ToolParams.CWD] as? String
        val path = args["path"] as? String ?: throw IllegalArgumentException("缺少 path 参数")
        val oldText = args["old_text"] as? String ?: throw IllegalArgumentException("缺少 old_text 参数")
        val newText = args["new_text"] as? String ?: throw IllegalArgumentException("缺少 new_text 参数")
        val target = ToolPaths.resolveFile(project, cwd, path)
        val file = LocalFileSystem.getInstance().findFileByPath(target.toString())
            ?: return "文件不存在: $target"

        var result = "已更新 $path"
        ApplicationManager.getApplication().invokeAndWait {
            WriteCommandAction.runWriteCommandAction(project) {
                val text = String(file.contentsToByteArray(), Charsets.UTF_8)
                if (!text.contains(oldText)) {
                    result = "未找到要替换的文本: $oldText"
                } else {
                    file.setBinaryContent(text.replace(oldText, newText).toByteArray(Charsets.UTF_8))
                }
            }
        }
        return result
    }
}
