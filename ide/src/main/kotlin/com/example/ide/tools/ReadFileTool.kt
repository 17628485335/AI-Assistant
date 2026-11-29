package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParams
import com.intellij.openapi.project.Project

@ToolMeta(
    name = "read_file",
    description = "读取文件内容。先定位再读取：大文件先用 search_code / find_symbol / list_directory 找到目标，" +
        "再用 range 只读需要的行（如 range=\"120-180\"）。不带 range 且文件超过 400 行时只返回前 400 行，" +
        "并提示下一段该用哪个 range。",
    icon = ToolIcons.READ_FILE,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "path", description = "文件路径", required = true),
        ToolParam(
            name = "range",
            description = "行范围，支持 \"120-180\"、\"120-\"、\"-180\"、\"42\"；省略表示从第 1 行开始读（超长会截断）",
            required = false,
        ),
    ],
)
class ReadFileTool(private val project: Project) {
    fun handle(args: Map<String, Any?>): String {
        val cwd = args[ToolParams.CWD] as? String
        val path = args["path"] as? String ?: throw IllegalArgumentException("缺少 path 参数")
        val range = args["range"] as? String
        val file = ToolPaths.resolveFile(project, cwd, path)
        return ToolText.truncate(ToolText.readFileRange(file, range))
    }
}
