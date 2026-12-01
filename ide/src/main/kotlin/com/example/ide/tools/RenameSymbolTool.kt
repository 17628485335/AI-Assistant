package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParams
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.runReadAction
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiMember
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.PsiShortNamesCache
import com.intellij.psi.search.searches.ReferencesSearch
import com.intellij.refactoring.rename.RenameProcessor

/**
 * 语义重命名：走 IDE 的 RenameProcessor，所有引用一起改，比 apply_edit 文本替换安全。
 *
 * 同名声明多于一处时不做猜测，直接列出候选让模型用 `Class.member` 形式再调一次。
 */
@ToolMeta(
    name = "rename_symbol",
    description = "安全重命名类/方法/字段（基于 PSI，会同步修改所有引用）。" +
        "symbol 可写成 ClassName.member 以消除同名歧义。属于写操作，Chat 模式不可用。",
    icon = ToolIcons.RENAME,
    params = [
        ToolParam(name = "symbol", description = "现有名称，支持 ClassName.member 形式", required = true),
        ToolParam(name = "new_name", description = "新名称", required = true),
    ],
)
class RenameSymbolTool(private val project: Project) {

    fun handle(args: Map<String, Any?>): String {
        val raw = (args["symbol"] as? String)?.trim().orEmpty()
        val newName = (args["new_name"] as? String)?.trim().orEmpty()
        if (raw.isEmpty()) throw IllegalArgumentException("缺少 symbol 参数")
        require(newName.isNotEmpty()) { "缺少 new_name 参数" }
        require(newName.matches(Regex("[A-Za-z_$][A-Za-z0-9_$]*"))) { "new_name 不是合法标识符: $newName" }

        if (DumbService.getInstance(project).isDumb) {
            return "索引尚未就绪（IDE 正在建立索引），请稍后重试。"
        }

        val qualifier = raw.substringBeforeLast('.', "").takeIf { it.isNotEmpty() && it != raw }
        val name = raw.substringAfterLast('.')

        val candidates = runReadAction {
            val scope = GlobalSearchScope.projectScope(project)
            val cache = PsiShortNamesCache.getInstance(project)
            buildList<PsiElement> {
                addAll(cache.getClassesByName(name, scope))
                addAll(cache.getMethodsByName(name, scope))
                addAll(cache.getFieldsByName(name, scope))
            }
        }.filter { element ->
            qualifier == null || ownerName(element) == qualifier
        }

        if (candidates.isEmpty()) {
            return "没有找到 '$raw' 的声明。可先用 find_symbol 确认名称，Kotlin 顶层函数请改用 apply_edit。"
        }
        if (candidates.size > 1) {
            val list = candidates.take(8).joinToString("\n") { "  - ${describe(it)}" }
            return "'$name' 有 ${candidates.size} 处同名声明，请用 ClassName.member 精确指定：\n$list"
        }

        val target = candidates.single()
        // 引用数在重命名前统计（重命名后引用位置不变，但便于给出影响面）。
        val affected = runReadAction {
            ReferencesSearch.search(target, GlobalSearchScope.projectScope(project)).findAll().size + 1
        }
        ApplicationManager.getApplication().invokeAndWait {
            WriteCommandAction.runWriteCommandAction(project) {
                RenameProcessor(project, target, newName, false, false).run()
            }
        }
        // 新名称已在参数里，只回影响面：它是模型判断「要不要再验证」的依据。
        return "已重命名，影响 $affected 处（含声明）。"
    }

    private fun ownerName(element: PsiElement): String? = when (element) {
        is PsiMember -> element.containingClass?.name
        else -> element.containingFile?.name?.substringBeforeLast('.')
    }

    private fun describe(element: PsiElement): String {
        val file = element.containingFile?.virtualFile?.path ?: "?"
        val owner = ownerName(element) ?: "?"
        return "$owner（$file）"
    }
}
