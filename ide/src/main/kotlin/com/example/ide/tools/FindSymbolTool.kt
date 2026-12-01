package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.example.core.tool.ToolParams
import com.intellij.openapi.project.Project
import java.nio.file.Files
import java.nio.file.Path
import java.util.stream.Stream

@ToolMeta(
    name = "find_symbol",
    description = "按名称查找类、接口、对象、函数或属性声明。",
    icon = ToolIcons.FIND_SYMBOL,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "symbol", description = "符号名称", required = true),
        ToolParam(name = "kind", description = "class/function/property/any，默认 any"),
        ToolParam(name = "path", description = "搜索目录，默认当前执行目录"),
        ToolParam(name = "max_results", type = ToolParamType.INTEGER, description = "最多返回数量，默认 50"),
    ],
)
class FindSymbolTool(private val project: Project) {
    fun handle(args: Map<String, Any?>): String {
        val cwd = args[ToolParams.CWD] as? String
        val symbol = args["symbol"] as? String ?: throw IllegalArgumentException("缺少 symbol 参数")
        if (symbol.isBlank()) throw IllegalArgumentException("symbol 不能为空")

        val kind = (args["kind"] as? String ?: "any").lowercase()
        val searchPath = args["path"] as? String ?: "."
        val base = ToolPaths.resolveDirectory(project, cwd, searchPath)
        val maxResults = (args["max_results"] as? Number)?.toInt()?.coerceIn(1, 200) ?: 50
        val escaped = Regex.escape(symbol)

        val declaration = when (kind) {
            "class" -> """\b(class|interface|object)\s+$escaped\b"""
            "function" -> """\bfun\s+$escaped\b"""
            "property" -> """\b(val|var)\s+$escaped\b"""
            "any" -> """\b(class|interface|object|fun|val|var)\s+$escaped\b"""
            else -> return "不支持的 kind: $kind"
        }
        val regex = Regex(declaration)

        val results = LinkedHashMap<String, MutableList<String>>()
        var hits = 0
        Files.walk(base).use { stream: Stream<Path> ->
            stream
                .filter { Files.isRegularFile(it) }
                .filter { !ToolFiles.isSkippedBelow(base, it) }
                .filter { it.fileName.toString().endsWith(".kt") || it.fileName.toString().endsWith(".java") }
                .forEach { file ->
                    if (hits >= maxResults) return@forEach
                    // 同理：单个文件的编码/IO 异常不应中断整个符号搜索。
                    val lines = runCatching { ToolText.readLines(file) }.getOrNull() ?: return@forEach
                    val bucket = results.getOrPut(ToolPaths.relative(base, file)) { mutableListOf() }
                    lines.forEachIndexed { index, line ->
                        if (hits >= maxResults) return@forEachIndexed
                        if (regex.containsMatchIn(line)) {
                            bucket += "L${index + 1}: ${line.trim()}"
                            hits++
                        }
                    }
                }
        }

        if (hits == 0) return "(没有找到符号)"
        return ToolText.truncate(ToolText.renderGrouped(results), ToolText.SEARCH_MAX_CHARS)
    }
}
