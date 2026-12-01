package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.intellij.openapi.application.runReadAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiMethod
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.PsiShortNamesCache
import com.intellij.psi.search.searches.ReferencesSearch

/**
 * 调用链（只往上走：谁调用了我 → 那些人又被谁调用）。
 *
 * 和 `find_references` 的分工：后者只给「哪些位置出现了这个符号」，
 * 改一个公共方法前真正要判断的是**传递影响面**——直接调用者往往只是转发，
 * 真正的使用者在上两层。用 ReferencesSearch 逐层上溯即可，不依赖 Java 插件的
 * CallHierarchyProvider（那是 java 插件的 API，非 Java IDE 里不存在）。
 */
@ToolMeta(
    name = "call_hierarchy",
    description = "查看某个方法被谁调用（逐层上溯，默认 2 层，基于 PSI 语义）。" +
        "改公共方法前评估影响面用它，find_references 只给出现位置、给不了传递关系。" +
        "symbol 传方法名即可；同名方法较多时用 Class.method 限定。",
    icon = ToolIcons.CALL_HIERARCHY,
    params = [
        ToolParam(name = "symbol", description = "方法名，或 Class.method（如 OpenAiApi.prompt）", required = true),
        ToolParam(name = "depth", type = ToolParamType.INTEGER, description = "向上追溯层数，默认 2，最多 3"),
        ToolParam(name = "max_results", type = ToolParamType.INTEGER, description = "最多返回调用者条数，默认 40"),
    ],
)
class CallHierarchyTool(private val project: Project) {

    fun handle(args: Map<String, Any?>): String {
        val symbol = (args["symbol"] as? String)?.trim().orEmpty()
        if (symbol.isEmpty()) throw IllegalArgumentException("缺少 symbol 参数")
        val depth = ((args["depth"] as? Number)?.toInt() ?: 2).coerceIn(1, MAX_DEPTH)
        val maxResults = ((args["max_results"] as? Number)?.toInt() ?: 40).coerceIn(1, 200)
        if (DumbService.getInstance(project).isDumb) {
            return "索引尚未就绪（IDE 正在建立索引），请稍后重试。"
        }

        val qualifier = symbol.substringBeforeLast('.', "").substringAfterLast('.')
        val methodName = symbol.substringAfterLast('.').substringBefore('(').trim()
        if (methodName.isEmpty()) throw IllegalArgumentException("symbol 不合法：$symbol")

        val scope = GlobalSearchScope.projectScope(project)
        val roots = runReadAction {
            PsiShortNamesCache.getInstance(project)
                .getMethodsByName(methodName, scope)
                .filter { method -> qualifier.isEmpty() || method.containingClass?.name == qualifier }
        }
        if (roots.isEmpty()) {
            return "项目里没有找到方法 '$methodName' 的声明（类限定：${qualifier.ifBlank { "无" }}）。" +
                "可先用 find_symbol 确认签名，或传不带类名的方法名。"
        }

        val deadline = System.currentTimeMillis() + BUDGET_MILLIS
        val lines = ArrayList<String>()
        var total = 0
        val visited = HashSet<PsiMethod>()

        runReadAction {
            fun walk(method: PsiMethod, level: Int) {
                if (level > depth || total >= maxResults) return
                if (!visited.add(method)) return
                val pad = "  ".repeat(level - 1)
                for (reference in ReferencesSearch.search(method, scope).findAll()) {
                    if (total >= maxResults || System.currentTimeMillis() > deadline) return
                    val element = reference.element
                    // 调用者 = 包含这个引用的方法；字段初始化器/顶层表达式没有外层方法，跳过。
                    val caller = PsiTreeUtil.getParentOfType(element, PsiMethod::class.java, false) ?: continue
                    val where = locationOf(caller) ?: locationOf(element) ?: continue
                    lines += "$pad- ${labelOf(caller)}  ${where.first}:${where.second}"
                    total++
                    walk(caller, level + 1)
                }
            }
            roots.forEach { walk(it, 1) }
        }

        val header = buildString {
            append("${roots.joinToString(", ") { labelOf(it) }} 的调用者")
            append("（${depth} 层内的 ${roots.size} 处声明，共 $total 条）")
        }
        if (total == 0) {
            return "$header：没有找到调用者。它可能是事件回调 / 框架入口 / 反射调用，查一下接口实现或配置。"
        }
        val suffix = if (total >= maxResults) "\n（已达上限 $maxResults 条，可提高 max_results 或降低 depth）" else ""
        return ToolText.truncate(header + "\n" + lines.joinToString("\n") + suffix, ToolText.SEARCH_MAX_CHARS)
    }

    private fun labelOf(method: PsiMethod): String {
        val owner = method.containingClass?.name ?: return method.name
        return "$owner.${method.name}"
    }

    private fun locationOf(element: PsiElement): Pair<String, Int>? {
        val virtualFile = element.containingFile?.virtualFile ?: return null
        val document = FileDocumentManager.getInstance().getDocument(virtualFile) ?: return null
        val offset = element.textRange?.startOffset ?: return null
        val line = runCatching { document.getLineNumber(offset) + 1 }.getOrDefault(0)
        if (line <= 0) return null
        val relative = ToolPaths.relative(ToolPaths.root(project), java.nio.file.Paths.get(virtualFile.path))
        return relative to line
    }

    private companion object {
        const val MAX_DEPTH = 3

        /** 上溯的总时间预算：ReferencesSearch 在超大项目里可能很慢，宁可少给几层。 */
        const val BUDGET_MILLIS = 4_000L
    }
}
