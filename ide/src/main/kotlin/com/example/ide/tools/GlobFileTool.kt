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
    name = "glob_files",
    description = "按 glob 模式查找文件，如 **/*.kt、src/**/*.java。",
    icon = ToolIcons.GLOB_FILES,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "pattern", description = "glob 模式", required = true),
        ToolParam(name = "max_results", type = ToolParamType.INTEGER, description = "最多返回数量，默认 100"),
    ],
)
class GlobFileTool(private val project: Project) {
    fun handle(args: Map<String, Any?>): String {
        val cwd = args[ToolParams.CWD] as? String
        val pattern = args["pattern"] as? String ?: throw IllegalArgumentException("缺少 pattern 参数")
        val maxResults = (args["max_results"] as? Number)?.toInt()?.coerceIn(1, 500) ?: 100
        val base = ToolPaths.resolveDirectory(project, cwd, ".")
        val matcher = try {
            FileSystems.getDefault().getPathMatcher("glob:$pattern")
        } catch (_: Exception) {
            return "非法 glob 模式: $pattern"
        }

        val files = Files.walk(base).use { stream: Stream<Path> ->
            stream
                .filter { Files.isRegularFile(it) }
                .filter { !ToolFiles.isSkipped(it) }
                .filter { matcher.matches(base.relativize(it)) }
                .map { ToolPaths.relative(base, it) }
                .sorted()
                .limit(maxResults.toLong())
                .toList()
        }

        return ToolText.truncate(files.joinToString("\n").ifEmpty { "(没有匹配的文件)" })
    }
}
