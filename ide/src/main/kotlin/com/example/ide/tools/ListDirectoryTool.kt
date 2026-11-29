package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.example.core.tool.ToolParams
import com.intellij.openapi.project.Project
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.util.stream.Stream

@ToolMeta(
    name = "list_directory",
    description = "列出目录中的文件和子目录，可用 glob 过滤。",
    icon = ToolIcons.LIST_DIRECTORY,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "path", description = "要列出的目录，默认当前执行目录"),
        ToolParam(name = "recursive", type = ToolParamType.BOOLEAN, description = "是否递归列出"),
        ToolParam(name = "max_depth", type = ToolParamType.INTEGER, description = "递归最大深度，默认 5"),
        ToolParam(name = "glob", description = "glob 过滤，如 **/*.kt"),
    ],
)
class ListDirectoryTool(private val project: Project) {
    fun handle(args: Map<String, Any?>): String {
        val cwd = args[ToolParams.CWD] as? String
        val path = args["path"] as? String ?: "."
        val dir = ToolPaths.resolveDirectory(project, cwd, path)
        val recursive = args["recursive"] as? Boolean ?: false
        val maxDepth = if (recursive) {
            (args["max_depth"] as? Number)?.toInt()?.coerceIn(1, 20) ?: 5
        } else {
            1
        }
        val glob = args["glob"] as? String
        val matcher = glob?.let { FileSystems.getDefault().getPathMatcher("glob:$it") }

        val lines = Files.walk(dir, maxDepth).use { stream: Stream<Path> ->
            stream
                .filter { it != dir }
                .filter { !ToolFiles.isSkipped(it) }
                .filter { matcher == null || matcher.matches(dir.relativize(it)) }
                .map { ToolPaths.relative(dir, it) + if (Files.isDirectory(it)) "/" else "" }
                .sorted()
                .limit(300)
                .toList()
        }

        return ToolText.truncate(lines.joinToString("\n").ifEmpty { "(空目录)" })
    }
}
