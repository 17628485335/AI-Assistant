package com.example.ide.tools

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

@ToolMeta(
    name = "write_file",
    description = "创建或覆盖文件内容，父目录不存在时自动创建。",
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

        var result = "已写入 $path"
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
        return result
    }
}
