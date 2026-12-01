package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolOutput
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.module.ModuleManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.OrderEnumerator
import com.intellij.openapi.roots.OrderRootType
import com.intellij.openapi.util.io.FileUtil
import java.nio.file.Path

/**
 * 模块依赖清单：IDE 实际挂在 classpath 上的库坐标与 jar 路径。
 *
 * 为什么需要它：`pom.xml` 里有依赖、代码里却报 `Cannot resolve symbol`，根因通常是
 * **项目模型没同步**（IDE 没重新导入 Maven/Gradle）。没有这个工具时，模型只能
 * `ls ~/.m2`、`mvn dependency:list`、`cat 临时文件` 一步步拼证据——实测一次会话为
 * 拿「精确 jar 路径」花了 12 轮。一调用就能看到「模块 classpath 里到底有没有那个库」，
 * 而且直接回答「缺什么、该 Reload 还是该改构建文件」。
 */
@ToolMeta(
    name = "project_dependencies",
    description = "列出 IDE 解析出的模块依赖（坐标 + jar 路径），排查「构建文件里有依赖但代码报 Cannot resolve」" +
        "这类项目模型未同步的问题。一次调用即可看清模块 classpath 里有没有某个库，" +
        "不要用 run_command 反复 ls ~/.m2 或跑 mvn dependency:tree 拼证据。",
    icon = ToolIcons.DEPENDENCIES,
    params = [
        ToolParam(name = "filter", description = "按坐标或 jar 名过滤，不区分大小写，如 security", required = false),
        ToolParam(name = "module", description = "只看某个模块（模块名或路径的模糊匹配）", required = false),
        ToolParam(
            name = "include_jars",
            type = ToolParamType.BOOLEAN,
            description = "是否附上 jar 绝对路径，默认 true；只想确认坐标是否在时传 false",
        ),
    ],
)
class ProjectDependenciesTool(private val project: Project) {
    fun handle(args: Map<String, Any?>): ToolOutput {
        val filter = (args["filter"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val moduleFilter = (args["module"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val includeJars = args["include_jars"] as? Boolean ?: true

        val modules = ReadAction.compute<List<ModuleDeps>, RuntimeException> {
            // sortedModules 而不是 modules：Kotlin 侧 `getModules` 在这个平台的元数据里不可见，
            // 而排序后的数组语义相同（同一批模块）。
            ModuleManager.getInstance(project).sortedModules.toList()
                .filter { moduleFilter == null || it.name.contains(moduleFilter, true) }
                .map { module ->
                    val entries = LinkedHashMap<String, Dep>()
                    OrderEnumerator.orderEntries(module).librariesOnly().forEachLibrary { library ->
                        val label = libraryLabel(library.name)
                        library.getFiles(OrderRootType.CLASSES).forEach { file ->
                            val jar = localPath(file) ?: return@forEach
                            entries.putIfAbsent(jar.toString(), Dep(label, jar))
                        }
                        true
                    }
                    ModuleDeps(module.name, entries.values.toList())
                }
        }
        if (modules.isEmpty()) {
            return ToolOutput(
                if (moduleFilter == null) {
                    "没有可用的模块：项目可能未导入或尚未同步。"
                } else {
                    "没有匹配「$moduleFilter」的模块。"
                },
                // 连模块都没有，依赖层面没有什么可再查的了。
                conclusive = true,
            )
        }

        val matched = modules.map { deps ->
            deps.copy(deps = deps.deps.filter { filter == null || it.matches(filter) })
        }
        val total = modules.sumOf { it.deps.size }
        val hits = matched.sumOf { it.deps.size }

        val text = buildString {
            append("模块依赖共 $total 个")
            if (filter != null) append("，匹配「$filter」的 $hits 个")
            append('\n')
            matched.forEach { deps ->
                append("\n## ${deps.module}（${deps.deps.size} 个）\n")
                if (deps.deps.isEmpty()) {
                    append("  (无匹配依赖)\n")
                    return@forEach
                }
                deps.deps.take(MAX_LINES_PER_MODULE).forEach { dep ->
                    append("  ").append(dep.label)
                    if (includeJars) append("  ").append(dep.jar)
                    append('\n')
                }
                if (deps.deps.size > MAX_LINES_PER_MODULE) {
                    append("  …还有 ${deps.deps.size - MAX_LINES_PER_MODULE} 个未列出，用 filter 缩小范围\n")
                }
            }
            // 零命中是这次调用里最有价值的信息，直接把下一步说清：
            // 光看「没匹配」模型会以为是过滤词写错，于是换词再查。
            when {
                total == 0 -> append('\n').append(NO_DEPS_HINT)
                filter != null && hits == 0 -> append('\n').append(NO_MATCH_HINT)
            }
        }.let { ToolText.truncate(it, ToolText.DEFAULT_MAX_CHARS) }
        // 零命中是「查到底」的结论：再换 filter、再读 .iml、再去 ~/.m2 找 jar 都是同一个答案。
        // 交给 agent 把后续同类取证直接拦掉，模型不会再花十几轮拼一份重复的证据。
        return ToolOutput(text, conclusive = total == 0 || (filter != null && hits == 0))
    }

    /** `Maven: g:a:v` / `Gradle: g:a:v` → `g:a:v`；模块级库直接给出原名。 */
    private fun libraryLabel(name: String?): String {
        val raw = name?.trim().orEmpty().ifEmpty { "(未命名库)" }
        return raw.substringAfter(':', raw).trim().ifEmpty { raw }
    }

    /** jrt:// 与嵌套 jar 里的根没有本地路径，跳过即可。 */
    private fun localPath(file: com.intellij.openapi.vfs.VirtualFile): Path? = runCatching {
        if (!file.isInLocalFileSystem) null else Path.of(FileUtil.toSystemDependentName(file.path))
    }.getOrNull()

    private data class Dep(val label: String, val jar: Path) {
        fun matches(filter: String): Boolean =
            label.contains(filter, true) || jar.fileName.toString().contains(filter, true)
    }

    private data class ModuleDeps(val module: String, val deps: List<Dep>)

    private companion object {
        /** 单个模块最多列出多少条：再多也读不完，靠 filter 缩小。 */
        const val MAX_LINES_PER_MODULE = 120

        /** 过滤零命中时的结论与下一步。 */
        const val NO_MATCH_HINT =
            "没有任何命中：说明模块 classpath 里确实没有这个库。若 pom.xml / build.gradle 里已声明，" +
                "根因是项目模型没同步——请在 Maven/Gradle 面板点「Reload / 刷新」重新导入，" +
                "不要手改 .iml（IDE 生成物，下次导入就被覆盖）。" +
                "要确认构建脚本里有没有声明，用 read_file 带 pattern（如 pattern=\"spring-boot-starter-security\"）" +
                "一行就能问到，不要整份读 pom/build.gradle。"

        /**
         * 整个模块 classpath 为空时的结论。
         *
         * 只报「0 个」时模型会怀疑过滤词写错，于是换 filter、读 .iml、去 ~/.m2 找 jar
         * 一步步拼证据（实测一次会话为此花了十几轮，其中两份 .iml 就占了输出的一半）。
         * 根因和下一步必须写在这次结果里，而不是留给模型自己推断。
         */
        const val NO_DEPS_HINT =
            "模块 classpath 里一个库都没有：项目模型没导入成功，不是过滤词写错。" +
                "请在 Maven/Gradle 面板点「Reload / 刷新」重新导入；导入完成前不要读 .iml、" +
                "也不要去 ~/.m2 找 jar——那是构建工具的本地仓库，与 IDE 实际解析出的 classpath 无关。" +
                "要确认构建脚本里到底声明没声明，用 read_file 带 pattern" +
                "（如 pattern=\"spring-boot-starter-security\"）一行就能问到，不要整份读 pom/build.gradle：" +
                "已声明 + classpath 为空 = 就是 IDE 没同步，结论到此已完整。"
    }
}
