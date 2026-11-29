package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParams
import com.intellij.openapi.project.Project

@ToolMeta(
    name = "read_file",
    description = "读取指定文件的文本内容。path 可以是绝对路径，也可以基于执行目录 cwd。",
    icon = ToolIcons.READ_FILE,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "path", description = "文件路径", required = true),
    ],
)
class ReadFileTool(private val project: Project) {
    fun handle(args: Map<String, Any?>): String {
        val cwd = args[ToolParams.CWD] as? String
        val path = args["path"] as? String ?: return "缺少 path 参数"
        val file = ToolPaths.resolveFile(project, cwd, path)
        return ToolText.truncate(ToolText.readFile(file))
    }
}
