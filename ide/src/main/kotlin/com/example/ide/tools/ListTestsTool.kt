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
        var hitLimit = false

        runReadAction {
            index.iterateContent { file ->
                if (found.size >= maxResults) {
                    hitLimit = true
                    return@iterateContent false
                }
                if (!file.isValid || file.isDirectory) return@iterateContent true
                if (file.extension !in TEST_FILE_EXTENSIONS) return@iterateContent true
                if (!index.isInTestSourceContent(file)) return@iterateContent true
                val name = file.nameWithoutExtension
                if (!looksLikeTest(name)) return@iterateContent true
                if (filter.isNotEmpty() && !matches(file, name, filter)) return@iterateContent true

                val qualified = qualifiedName(index, file) ?: name
                val module = index.getModuleForFile(file)?.name ?: "?"
                val relative = ToolPaths.relative(ToolPaths.root(project), Paths.get(file.path))
                found += "- $qualified  [$module]  $relative"
                true
            }
        }

        if (found.isEmpty()) {
            val scope = if (filter.isBlank()) "" else "匹配 '$filter' 的"
            return "没有找到${scope}测试类（已查所有测试源根下的 .kt/.java）。" +
                "确认测试源码目录是否已被 IDE 识别为 test 源根，或用 glob_files 找 *Test*。"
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
