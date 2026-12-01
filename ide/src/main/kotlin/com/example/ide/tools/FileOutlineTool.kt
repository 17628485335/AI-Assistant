package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.example.core.tool.ToolParams
import com.intellij.openapi.project.Project

@ToolMeta(
    name = "file_outline",
    description = "列出文件的声明结构（类/接口/函数/方法/字段及行号），" +
        "比逐段 read_file 更快建立全局印象。支持 Kotlin/Java/Python/JS/TS/Go。",
    icon = ToolIcons.FILE_OUTLINE,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "path", description = "目标文件", required = true),
        ToolParam(name = "max_items", type = ToolParamType.INTEGER, description = "最多返回条目，默认 120"),
    ],
)
class FileOutlineTool(private val project: Project) {

    fun handle(args: Map<String, Any?>): String {
        val cwd = args[ToolParams.CWD] as? String
        val path = args["path"] as? String ?: throw IllegalArgumentException("缺少 path 参数")
        val maxItems = (args["max_items"] as? Number)?.toInt()?.coerceIn(10, 500) ?: 120
        val file = ToolPaths.resolveFile(project, cwd, path)
        val lines = ToolText.readLines(file)
        val rules = rulesFor(file.fileName.toString().substringAfterLast('.', ""))
        if (rules.isEmpty()) return "不支持的文件类型: ${file.fileName}（支持 kt/java/py/js/ts/tsx/go/rs）"

        val out = StringBuilder()
        // 不重复 path（已在参数里），只留行数：它是判断「要不要分段读」的关键信息。
        out.appendLine("${lines.size} lines")
        var shown = 0
        for ((index, line) in lines.withIndex()) {
            if (shown >= maxItems) break
            if (line.isBlank()) continue
            val match = rules.firstNotNullOfOrNull { rule -> rule.find(line)?.value } ?: continue
            val indent = "  ".repeat((line.length - line.trimStart().length) / 4)
            out.appendLine("$indent${index + 1}: ${match.trim()}")
            shown++
        }
        if (shown == 0) out.appendLine("(没有识别到声明)")
        if (shown >= maxItems) out.appendLine("... [已达上限 $maxItems 条，可增大 max_items]")
        return ToolText.truncate(out.toString().trimEnd(), ToolText.LIST_MAX_CHARS)
    }

    /** 每种语言一组「声明行」正则，命中即输出该行；不做完整语法解析，但足以建立结构印象。 */
    private fun rulesFor(ext: String): List<Regex> = when (ext.lowercase()) {
        "kt", "kts" -> listOf(
            Regex("""^\s*(?:@\w+\s*)*(?:(?:public|private|protected|internal|open|abstract|final|data|sealed|enum|annotation|value|inner|static|override|actual|expect)\s+)*(?:class|interface|object|typealias)\s+\w+"""),
            Regex("""^\s*(?:@\w+\s*)*(?:(?:public|private|protected|internal|open|abstract|final|override|suspend|inline|operator|infix|external|actual|expect|tailrec)\s+)*fun\s+(?:<[^>]+>\s*)?[\w.<>?]*\w+\s*\("""),
            Regex("""^\s*(?:(?:public|private|protected|internal|const|lateinit|override|open|actual|expect)\s+)*(?:val|var)\s+\w+"""),
        )
        "java" -> listOf(
            Regex("""^\s*(?:(?:public|private|protected|static|final|abstract|sealed|non-sealed)\s+)*(?:class|interface|enum|record|@interface)\s+\w+"""),
            Regex("""^\s*(?:(?:public|private|protected|static|final|abstract|synchronized|native|default)\s+)+(?:<[^>]+>\s*)?[\w.<>\[\]?]+\s+\w+\s*\("""),
        )
        "py" -> listOf(
            Regex("""^\s*(?:class|def|async\s+def)\s+\w+"""),
        )
        "js", "jsx", "ts", "tsx", "mjs", "cjs" -> listOf(
            Regex("""^\s*(?:export\s+)?(?:default\s+)?(?:class|function|interface|type|enum|namespace)\s+\w+"""),
            Regex("""^\s*(?:export\s+)?(?:const|let|var)\s+\w+\s*=\s*(?:async\s*)?(?:\(|function)"""),
        )
        "go" -> listOf(
            Regex("""^\s*func\s+(?:\([^)]*\)\s*)?\w+"""),
            Regex("""^\s*type\s+\w+\s+(?:struct|interface)"""),
        )
        "rs" -> listOf(
            Regex("""^\s*(?:pub\s+)?(?:struct|enum|trait|impl|fn|mod)\s+\w+"""),
        )
        else -> emptyList()
    }
}
