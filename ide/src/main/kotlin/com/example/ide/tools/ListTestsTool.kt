package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.intellij.openapi.application.runReadAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.vfs.VirtualFile
import java.nio.file.Paths

/**
 * 列测试类，供 `run_tests` 的 target 直接使用。
 *
 * 为什么需要它：`run_tests` 的 `--tests` / `-Dtest=` 要的是**完整类名**，
 * 模型凭印象拼一个名字就失败一次往返。这里直接把「模块 + 完整类名」列出来，
 * 顺带按关键字过滤，省掉那一次失败。
 */
@ToolMeta(
    name = "list_tests",
    description = "列出项目里的测试类（完整类名，可直接作为 run_tests 的 target）。" +
        "不确定测试叫什么、或想跑某个目录下的全部测试时先用它，不要凭印象拼类名。",
    icon = ToolIcons.LIST_TESTS,
    params = [
        ToolParam(name = "filter", description = "按类名/目录名过滤（不区分大小写），如 openai、Controller"),
        ToolParam(name = "max_results", type = ToolParamType.INTEGER, description = "最多列出多少个，默认 60"),
    ],
)
class ListTestsTool(private val project: Project) {

    fun handle(args: Map<String, Any?>): String {
        val filter = (args["filter"] as? String)?.trim().orEmpty()
        val maxResults = ((args["max_results"] as? Number)?.toInt() ?: 60).coerceIn(1, 300)
        val index = ProjectFileIndex.getInstance(project)
        val found = ArrayList<String>()
        // 未过滤的测试类清单 + 两个计数：filter 零命中时要靠它们区分
        // 「项目里真的没有测试」「IDE 压根没导入模型」与「只是过滤词没对上」。
        val all = ArrayList<String>()
        var testFileCount = 0
        var contentFileCount = 0
        var hitLimit = false

        runReadAction {
            index.iterateContent { file ->
                if (!file.isValid || file.isDirectory) return@iterateContent true
                contentFileCount++
                if (file.extension !in TEST_FILE_EXTENSIONS) return@iterateContent true
                if (!index.isInTestSourceContent(file)) return@iterateContent true
                val name = file.nameWithoutExtension
                if (!looksLikeTest(name)) return@iterateContent true
                testFileCount++
                if (all.size < maxResults) all += render(index, file, name)
                if (filter.isNotEmpty() && !matches(file, name, filter)) return@iterateContent true
                if (found.size >= maxResults) {
                    hitLimit = true
                    return@iterateContent false
                }
                found += render(index, file, name)
                true
            }
        }

        if (found.isEmpty()) {
            if (testFileCount > 0 && filter.isNotEmpty()) {
                // filter 未命中 ≠ 没有测试。老文案把两者混成一句「没有找到测试类」，
                // 实测模型据此认定「测试目录没被识别」，接着改用全量 run_tests 兜底，白花一轮。
                val scope = if (testFileCount > all.size) {
                    "前 ${all.size} 个（共 $testFileCount 个）"
                } else {
                    "全部 $testFileCount 个"
                }
                val more = if (testFileCount > all.size) "\n... [只列前 ${all.size} 个，可调大 max_results]" else ""
                return "filter '$filter' 没有匹配到测试类：filter 只匹配类名与文件路径，不搜文件内容。" +
                    "下面是${scope}测试类，从中挑合适的 target：\n" +
                    all.joinToString("\n") + more
            }
            return if (contentFileCount == 0) {
                "IDE 项目模型里没有任何内容文件（classpath 未导入），测试源根无从识别——" +
                    "这不是「项目没有测试」。请先让用户在 Maven / Gradle 面板点 Reload 再重试；" +
                    "在此之前用 glob_files 找 **/*Test* 只能拿到文件路径，拿不到可用的完整类名。"
            } else {
                "项目里没有测试源根下的测试类（枚举到 $contentFileCount 个内容文件，其中 0 个在测试源根）。" +
                    "若确实有测试却没被识别，是目录没被标成 test 源根（Maven / Gradle 项目请 Reload）。"
            }
        }
        val header = "${found.size} 个测试类" + (if (filter.isBlank()) "" else "（过滤：$filter）") +
            (if (hitLimit) "，已达上限" else "") + "："
        return ToolText.truncate(
            header + "\n" + found.joinToString("\n") +
                "\n\n用 run_tests(target=\"上面的完整类名\") 运行；跑整个包可传 target=\"com.example.*Test\"。",
            ToolText.SEARCH_MAX_CHARS,
        )
    }

    private fun matches(file: VirtualFile, name: String, filter: String): Boolean {
        if (name.contains(filter, ignoreCase = true)) return true
        return file.path.contains(filter, ignoreCase = true)
    }

    /**
     * 测试类命名判定必须区分大小写：`contains("IT", ignoreCase = true)` 会把 Edit / Unit / Limit 全卷进来。
     */
    private fun looksLikeTest(name: String): Boolean =
        name.endsWith("Test") || name.endsWith("Tests") || name.endsWith("Spec") ||
            name.endsWith("IT") || name.endsWith("ITCase")

    /** 一行结果：完整类名 + 模块名 + 仓库相对路径。 */
    private fun render(index: ProjectFileIndex, file: VirtualFile, name: String): String {
        val qualified = qualifiedName(index, file) ?: name
        val module = index.getModuleForFile(file)?.name ?: "?"
        val relative = ToolPaths.relative(ToolPaths.root(project), Paths.get(file.path))
        return "- $qualified  [$module]  $relative"
    }

    /** 完整类名 = 源根相对目录（转成包名）+ 文件名；拿不到源根时退回文件名。 */
    private fun qualifiedName(index: ProjectFileIndex, file: VirtualFile): String? {
        val name = file.nameWithoutExtension
        val root: VirtualFile = index.getSourceRootForFile(file) ?: return name
        val relativeDir = runCatching {
            root.path.takeIf { file.path.startsWith(it) }
                ?.let { prefix -> file.path.removePrefix(prefix).trimStart('/').substringBeforeLast('/', "") }
        }.getOrNull().orEmpty()
        if (relativeDir.isEmpty()) return name
        return relativeDir.replace('/', '.') + "." + name
    }

    private companion object {
        val TEST_FILE_EXTENSIONS = setOf("kt", "java")
    }
}
