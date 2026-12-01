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
    name = "search_code",
    description = "在项目文件中搜索文本或正则，返回命中的文件和行。",
    icon = ToolIcons.SEARCH_CODE,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "query", description = "搜索文本或正则表达式", required = true),
        ToolParam(name = "path", description = "搜索目录，默认当前执行目录"),
        ToolParam(name = "file_pattern", description = "文件 glob 过滤，如 **/*.kt"),
        ToolParam(name = "regex", type = ToolParamType.BOOLEAN, description = "query 是否按正则解析"),
        ToolParam(name = "case_sensitive", type = ToolParamType.BOOLEAN, description = "是否区分大小写"),
        ToolParam(name = "max_results", type = ToolParamType.INTEGER, description = "最多返回数量，默认 100"),
    ],
)
class SearchCodeTool(private val project: Project) {
    fun handle(args: Map<String, Any?>): String {
        val cwd = args[ToolParams.CWD] as? String
        val query = args["query"] as? String
        if (query.isNullOrBlank() && args["pattern"] is String) {
            throw IllegalArgumentException("缺少 query 参数：搜索文本请放在 query；pattern 是 glob_files 的参数名")
        }
        if (query.isNullOrBlank()) throw IllegalArgumentException("缺少 query 参数")

        val searchPath = args["path"] as? String ?: "."
        val base = ToolPaths.resolveDirectory(project, cwd, searchPath)
        val filePattern = args["file_pattern"] as? String
        val fileMatcher = filePattern?.let { FileSystems.getDefault().getPathMatcher("glob:$it") }
        val useRegex = args["regex"] as? Boolean ?: false
        val caseSensitive = args["case_sensitive"] as? Boolean ?: true
        val maxResults = (args["max_results"] as? Number)?.toInt()?.coerceIn(1, 300) ?: 100

        val regex = if (useRegex) {
            Regex(query, if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE))
        } else {
            null
        }
        val needle = if (caseSensitive) query else query.lowercase()

        val results = LinkedHashMap<String, MutableList<String>>()
        var hits = 0
        Files.walk(base).use { stream: Stream<Path> ->
            stream
                .filter { Files.isRegularFile(it) }
                .filter { !ToolFiles.isSkipped(it) }
                .filter { ToolFiles.isProbablyText(it) }
                .filter { fileMatcher == null || fileMatcher.matches(base.relativize(it)) }
                .forEach { file ->
                    if (hits >= maxResults) return@forEach
                    // 单个文件读失败（编码异常、遍历途中被删除）只跳过它，不能中断整次搜索。
                    val lines = runCatching { ToolText.readLines(file) }.getOrNull() ?: return@forEach
                    val bucket = results.getOrPut(ToolPaths.relative(base, file)) { mutableListOf() }
                    lines.forEachIndexed { index, line ->
                        if (hits >= maxResults) return@forEachIndexed
                        val matched = if (regex != null) {
                            regex.containsMatchIn(line)
                        } else {
                            val target = if (caseSensitive) line else line.lowercase()
                            target.contains(needle)
                        }
                        if (matched) {
                            bucket += "L${index + 1}: ${line.trim()}"
                            hits++
                        }
                    }
                }
        }

        if (hits == 0) return "(没有匹配结果)"
        return ToolText.truncate(ToolText.renderGrouped(results), ToolText.SEARCH_MAX_CHARS)
    }
}
