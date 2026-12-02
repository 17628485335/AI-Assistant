package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolOutput
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.example.core.tool.ToolParams
import com.intellij.openapi.project.Project
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.PathMatcher
import java.util.stream.Stream

@ToolMeta(
    name = "search_code",
    description = "在项目文件中搜索文本或正则，返回命中的文件和行。",
    icon = ToolIcons.SEARCH_CODE,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "query", description = "搜索文本或正则表达式", required = true),
        ToolParam(name = "path", description = "搜索目录或单个文件，默认当前执行目录；指到文件时只搜这个文件"),
        ToolParam(name = "file_pattern", description = "文件 glob 过滤，如 **/*.kt"),
        ToolParam(name = "regex", type = ToolParamType.BOOLEAN, description = "query 是否按正则解析；不传时先按字面量，零命中且 query 含 | 等符号会自动按正则重搜"),
        ToolParam(name = "case_sensitive", type = ToolParamType.BOOLEAN, description = "是否区分大小写"),
        ToolParam(name = "max_results", type = ToolParamType.INTEGER, description = "最多返回数量，默认 100"),
    ],
)
class SearchCodeTool(private val project: Project) {
    /** 返回 String 或 [ToolOutput]：零命中时要额外带一个「没有新信息」的控制位（见 [render]）。 */
    fun handle(args: Map<String, Any?>): Any {
        val cwd = args[ToolParams.CWD] as? String
        // `pattern` 是 glob_files 的参数名，模型常顺手写在这里。报「缺少 query」等于白跑一轮，
        // 而语义完全一致（都是搜一段文本），直接当 query 用。
        val query = (args["query"] as? String)?.takeIf { it.isNotBlank() }
            ?: (args["pattern"] as? String)?.takeIf { it.isNotBlank() }
        if (query == null) throw IllegalArgumentException("缺少 query 参数（搜索文本放在 query；pattern 只作兼容别名）")

        // path 可以是目录，也可以是单个文件：模型常写「某文件里有哪些 xxx」，
        // 之前一律按目录解析，回一句「不是目录」就白跑一轮（实测 333 的第 20 次调用）。
        val base = ToolPaths.resolveTarget(project, cwd, args["path"] as? String ?: ".")
        // 指到项目根时 relativize 出来是空串：范围标签会变成「搜索范围：——只在这个范围内搜过」，
        // 等于把最关键的边界写没了（实测模型据此以为搜过的地方比实际多）。
        val baseLabel = ToolPaths.relative(ToolPaths.root(project), base).ifBlank { "./（项目根）" }
        if (!Files.exists(base)) throw IllegalArgumentException("搜索路径不存在: $baseLabel")
        require(Files.isDirectory(base) || Files.isRegularFile(base)) { "不是文件或目录: $baseLabel" }
        if (Files.isRegularFile(base) && !ToolFiles.isProbablyText(base)) {
            return "$baseLabel 是二进制文件，不能按文本搜索。查 jar 里的类与方法请用 library_api（只传完整类名即可自动定位 jar）。"
        }
        val filePattern = args["file_pattern"] as? String
        val fileMatcher = filePattern?.let { ToolFiles.globMatcher(it) }
        // 三态：显式 true / false 一律照办；不传时先按字面量，零命中再回退正则（见下）。
        val regexFlag = args["regex"] as? Boolean
        val caseSensitive = args["case_sensitive"] as? Boolean ?: true
        val maxResults = (args["max_results"] as? Number)?.toInt()?.coerceIn(1, 300) ?: 100
        // 把搜过的范围写进结果：实测在 demo-api/src 下没搜到，模型就写成「全项目搜不到」，
        // 它把自己的取证边界当成了项目边界。范围写出来，结论就只能限定在这个范围里。
        val scopeNote = "\n\n[搜索范围：$baseLabel——只在这个范围内搜过]"

        if (regexFlag == true) {
            val regex = runCatching { compile(query, caseSensitive) }.getOrElse { error ->
                return "regex 解析失败（${error.message ?: "语法错误"}）：请修正 query，或去掉 regex 参数按字面量搜索。"
            }
            return render(find(base, fileMatcher, regex, query, caseSensitive, maxResults), scopeNote)
        }

        val first = find(base, fileMatcher, null, query, caseSensitive, maxResults)
        // 字面量零命中、query 又带着 | / .* / \b 这类正则写法：按正则再搜一次。
        // 模型普遍按 rg 语义写 `A|B`，静默给一个空结果它会去整份读文件复核（实测多花两轮）。
        if (first.hits == 0 && regexFlag == null && looksLikeRegex(query)) {
            val regex = runCatching { compile(query, caseSensitive) }.getOrNull()
            val retry = regex?.let { find(base, fileMatcher, it, query, caseSensitive, maxResults) }
            if (retry != null && retry.hits > 0) {
                val note = "\n\n（query 含 | 等正则符号且按字面量没有命中，本次已自动按正则解析；" +
                    "要按字面量搜索请显式传 regex=false）"
                return ToolText.truncate(
                    ToolText.renderGrouped(retry.groups),
                    ToolText.SEARCH_MAX_CHARS - note.length,
                ) + note + scopeNote
            }
        }
        return render(first, scopeNote)
    }

    private fun render(found: Found, scopeNote: String): Any =
        if (found.hits == 0) {
            // 零命中本身就是一个结论，不是「还没查到」。旧文案（「这里没命中不代表别处没有」）
            // 反而在鼓励继续猜：实测到这里模型会换个近义关键词再搜一遍，或在最终回答里
            // 仍按「它存在」推测影响。所以把话说死，并用 noNewInfo 告诉 agent 这一步没有收获。
            ToolOutput("(没有匹配结果)$scopeNote$ZERO_HIT_NOTE", noNewInfo = true)
        } else {
            val note = scriptNote(found.groups.keys)
            ToolText.truncate(
                ToolText.renderGrouped(found.groups),
                ToolText.SEARCH_MAX_CHARS - note.length - scopeNote.length,
            ) + note + scopeNote
        }

    /**
     * 命中集中在脚本/批处理文件时点明来源。
     *
     * 实测搜「TODO|FIXME|BUG」时整份结果都来自 vendored 的安装脚本与 `mvn.cmd`（8.1KB 全噪声），
     * 源码一行没有。说明一句来源，模型才会改用 file_pattern，而不是把人家的构建脚本当线索。
     */
    private fun scriptNote(paths: Set<String>): String {
        if (paths.isEmpty()) return ""
        val scripts = paths.filter { path ->
            SCRIPT_EXTENSIONS.any { ext -> path.endsWith(".$ext", ignoreCase = true) }
        }
        if (scripts.size == 0 || scripts.size * 2 < paths.size) return ""
        return "\n\n[命中来自脚本/批处理文件（${scripts.size}/${paths.size} 个文件）：" +
            "要只看源码请传 file_pattern（如 **/*.java、**/*.kt）或把 path 指到具体模块]"
    }

    private val SCRIPT_EXTENSIONS = setOf("sh", "bash", "zsh", "fish", "cmd", "bat", "ps1", "psm1")

    /** 零命中的结论语气：把「没查到」说成「不存在」，并封死「换个词再搜」与「整份读复核」。 */
    private val ZERO_HIT_NOTE = "\n（零命中就是结论：这个范围里没有这类内容——不要据此推测它的影响，" +
        "也不要换个近义关键词再搜一遍；只有怀疑搜错了范围时才换 path / file_pattern 重搜一次，" +
        "整份读文件复核不算。）"

    /** 一次遍历的结果：按文件分组的命中行与总命中数。 */
    private class Found(val groups: LinkedHashMap<String, MutableList<String>>, val hits: Int)

    /** 逐行搜索 [base]（目录或单个文件）：给了 [regex] 走正则，否则 [query] 按字面量（大小写由 [caseSensitive] 决定）。 */
    private fun find(
        base: Path,
        fileMatcher: PathMatcher?,
        regex: Regex?,
        query: String,
        caseSensitive: Boolean,
        maxResults: Int,
    ): Found {
        val results = LinkedHashMap<String, MutableList<String>>()
        var hits = 0
        // 单个文件：结果路径用项目根相对（与回复里的 `路径:行号` 同一写法），
        // 否则 relativize 出空串，模型拿不到能点击的引用。
        val singleLabel = if (Files.isRegularFile(base)) ToolPaths.relative(ToolPaths.root(project), base) else null
        val scanFile: (Path) -> Unit = scan@{ file ->
            if (hits >= maxResults) return@scan
            // 单个文件读失败（编码异常、遍历途中被删除）只跳过它，不能中断整次搜索。
            val lines = runCatching { ToolText.readLines(file) }.getOrNull() ?: return@scan
            val bucket = results.getOrPut(singleLabel ?: ToolPaths.relative(base, file)) { mutableListOf() }
            lines.forEachIndexed { index, line ->
                if (hits >= maxResults) return@forEachIndexed
                val matched = if (regex != null) {
                    regex.containsMatchIn(line)
                } else {
                    line.contains(query, ignoreCase = !caseSensitive)
                }
                if (matched) {
                    bucket += "L${index + 1}: ${line.trim()}"
                    hits++
                }
            }
        }
        if (singleLabel != null) {
            // 单文件与目录共用同一套逐行扫描：只在「怎么拿到文件清单」上分叉，
            // 匹配语义（字面量/正则、大小写、行号格式）必须完全一致。
            scanFile(base)
        } else {
            Files.walk(base).use { stream: Stream<Path> ->
                stream
                    .filter { Files.isRegularFile(it) }
                    .filter { !ToolFiles.isSkippedBelow(base, it) }
                    .filter { ToolFiles.isProbablyText(it) }
                    .filter { fileMatcher == null || fileMatcher.matches(base.relativize(it)) }
                    .forEach(scanFile)
            }
        }
        return Found(results, hits)
    }

    private fun compile(query: String, caseSensitive: Boolean): Regex =
        Regex(query, if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE))

    /**
     * query 是否明显是按正则/或逻辑写的。
     *
     * 只收强信号（`|`、`.*`、`\b` 等）：普通代码片段里的小括号、加号很常见，
     * 把它们当正则会让「其实就是字面量」的搜索白白换一种语义。
     */
    private fun looksLikeRegex(query: String): Boolean =
        '|' in query || ".*" in query ||
            listOf("\\b", "\\d", "\\w", "\\s", "(?:", "[^").any { it in query }
}
