package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.example.core.tool.ToolParams
import com.intellij.openapi.application.runReadAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.PsiShortNamesCache
import com.intellij.psi.search.searches.ReferencesSearch

/**
 * 基于 PSI 的引用查找（语义级，不是文本匹配）。
 *
 * 先用 `PsiShortNamesCache` 找到同名声明，再对每个声明跑 `ReferencesSearch`；
 * 找不到声明时提示改用 find_symbol / search_code，避免给出误导性的空结果。
 */
@ToolMeta(
    name = "find_references",
    description = "查找某个类/方法/字段在项目内的所有引用（基于 PSI 语义）。" +
        "修改签名、重命名、确认影响面时用它，比 search_code 的文本匹配更可靠。",
    icon = ToolIcons.FIND_REFERENCES,
    params = [
        ToolParam(name = "symbol", description = "符号名（类名、方法名或字段名）", required = true),
        ToolParam(name = "max_results", type = ToolParamType.INTEGER, description = "最多返回条数，默认 60"),
    ],
)
class FindReferencesTool(private val project: Project) {

    fun handle(args: Map<String, Any?>): String {
        val symbol = (args["symbol"] as? String)?.trim().orEmpty()
        if (symbol.isEmpty()) throw IllegalArgumentException("缺少 symbol 参数")
        val maxResults = (args["max_results"] as? Number)?.toInt()?.coerceIn(1, 300) ?: 60

        if (DumbService.getInstance(project).isDumb) {
            return "索引尚未就绪（IDE 正在建立索引），请稍后重试；急用可先 search_code。"
        }

        val scope = GlobalSearchScope.projectScope(project)
        val declarations = runReadAction {
            val cache = PsiShortNamesCache.getInstance(project)
            buildList<PsiElement> {
                addAll(cache.getClassesByName(symbol, scope))
                addAll(cache.getMethodsByName(symbol, scope))
                addAll(cache.getFieldsByName(symbol, scope))
            }
        }
        if (declarations.isEmpty()) {
            return "索引里没有找到符号 '$symbol' 的声明。可先用 find_symbol 确认精确名称，" +
                "或对 Kotlin 顶层函数用 search_code 做文本检索。"
        }

        val (groups, count) = runReadAction {
            val seen = HashSet<String>()
            val groups = LinkedHashMap<String, MutableList<String>>()
            var count = 0
            for (declaration in declarations) {
                if (count >= maxResults) break
                val references = ReferencesSearch.search(declaration, scope).findAll()
                for (reference in references) {
                    if (count >= maxResults) break
                    val element = reference.element
                    val virtualFile = element.containingFile?.virtualFile ?: continue
                    val document = FileDocumentManager.getInstance().getDocument(virtualFile) ?: continue
                    val offset = element.textRange?.startOffset ?: continue
                    val line = runCatching { document.getLineNumber(offset) + 1 }.getOrDefault(0)
                    if (line <= 0) continue
                    val key = "${virtualFile.path}:$line"
                    if (!seen.add(key)) continue
                    val lineText = runCatching {
                        val range = TextRange(document.getLineStartOffset(line - 1), document.getLineEndOffset(line - 1))
                        document.getText(range).trim()
                    }.getOrDefault("")
                    val relative = ToolPaths.relative(ToolPaths.root(project), java.nio.file.Paths.get(virtualFile.path))
                    groups.getOrPut(relative) { mutableListOf() } += "L$line: $lineText"
                    count++
                }
            }
            groups to count
        }

        if (count == 0) {
            return "'$symbol' 有 ${declarations.size} 处声明，但没有找到项目内的引用（可能是入口点或未被调用）。"
        }
        return ToolText.truncate(
            "$count 条引用（${declarations.size} 处声明）：\n" + ToolText.renderGrouped(groups),
            ToolText.SEARCH_MAX_CHARS,
        )
    }
}
