package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.intellij.openapi.project.Project
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.jar.JarFile

/**
 * 查看第三方 jar 的 API。
 *
 * 为什么需要它：`search_code` 只能搜项目内的文本文件，jar 是二进制；
 * 模型想确认某个库的类/方法时只能跑 `javap -c`，而 `-c` 会输出完整字节码（几十万字符），
 * 既挤爆上下文又被截断，于是反复重试同一条命令。这里把两件事拆开、都做小：
 * - 给 `filter`：只列匹配的类名（几 KB）；
 * - 给 `class`：只输出该类的公开成员签名（`javap -public`，不带字节码）。
 */
@ToolMeta(
    name = "library_api",
    description = "查看 jar 里的 API：传 filter 列出匹配的类名，传 class 返回该类内容" +
        "（有 -sources.jar 时优先返回 Java 源码，否则返回公开成员签名）。" +
        "确认第三方库（Maven/Gradle 缓存里的 jar）有哪些类或方法时用它，不要用 run_command 跑 javap。",
    icon = ToolIcons.LIBRARY,
    params = [
        ToolParam(name = "jar", description = "jar 文件路径，支持绝对路径与 ~/ 前缀", required = true),
        ToolParam(name = "filter", description = "类名关键词（不区分大小写），用于列出候选类"),
        ToolParam(name = "class", description = "完整类名，返回源码或公开成员签名"),
        ToolParam(name = "max_classes", type = ToolParamType.INTEGER, description = "最多列出多少个类，默认 100"),
        ToolParam(
            name = "include_source",
            type = ToolParamType.BOOLEAN,
            description = "有 sources jar 时返回源码，默认 true；设为 false 只看签名",
        ),
    ],
)
class LibraryApiTool(private val project: Project) {

    fun handle(args: Map<String, Any?>): String {
        val rawJar = (args["jar"] as? String)?.trim().orEmpty()
        require(rawJar.isNotEmpty()) { "缺少 jar 参数" }
        val jarPath = resolveJar(rawJar)
        require(Files.isRegularFile(jarPath)) { "jar 不存在: $jarPath" }

        val className = (args["class"] as? String)?.trim().orEmpty()
        if (className.isNotEmpty()) {
            val includeSource = args["include_source"] as? Boolean ?: true
            return signaturesOf(jarPath, className, includeSource)
        }

        val filter = (args["filter"] as? String)?.trim().orEmpty()
        val maxClasses = (args["max_classes"] as? Number)?.toInt()?.coerceIn(1, 500) ?: 100
        return listClasses(jarPath, filter, maxClasses)
    }

    private fun listClasses(jarPath: Path, filter: String, maxClasses: Int): String {
        val all = runCatching {
            JarFile(jarPath.toFile()).use { jar ->
                jar.entries().asSequence()
                    .map { it.name }
                    .filter { it.endsWith(".class") }
                    // 内部类/匿名类默认不列，避免一个类刷出几十条；确实需要时用更精确的 filter。
                    .map { it.removeSuffix(".class").replace('/', '.') }
                    .filter { name -> filter.isBlank() || name.contains(filter, ignoreCase = true) }
                    .sorted()
                    .toList()
            }
        }.getOrElse { return "无法读取 jar: ${it.message}" }

        if (all.isEmpty()) return "在 $jarPath 中没有找到匹配 '$filter' 的类。"
        val shown = all.take(maxClasses)
        return buildString {
            appendLine("jar: ${jarPath.fileName}")
            if (filter.isNotBlank()) appendLine("filter: $filter")
            appendLine("匹配 ${all.size} 个类" + if (all.size > shown.size) "（只显示前 $maxClasses 个）" else "")
            shown.forEach { appendLine("- $it") }
            appendLine()
            append("用 class 参数查看某个类的签名，例如：class=\"${shown.first()}\"")
        }
    }

    private fun signaturesOf(jarPath: Path, className: String, includeSource: Boolean): String {
        val entry = className.replace('.', '/') + ".class"
        val exists = runCatching {
            JarFile(jarPath.toFile()).use { jar -> jar.getEntry(entry) != null }
        }.getOrDefault(false)
        if (!exists) {
            return "jar 里没有类 $className。可以用 filter 参数先列候选类名。"
        }

        // 有 sources jar 时优先给源码：比签名更有信息量，且同样是纯文本、可控长度。
        if (includeSource) {
            val sourcesJar = sourcesJarOf(jarPath)
            sourceOf(sourcesJar, className)?.let { source ->
                return buildString {
                    appendLine("class: $className")
                    appendLine("source: ${sourcesJar?.fileName}")
                    appendLine()
                    append(clipSource(source))
                }
            }
        }

        val javap = javapExecutable()
            ?: return "当前运行环境找不到 javap，无法解析签名；可改用 filter 列出类名。"
        val result = ProcessRunner.run(
            dir = ToolPaths.root(project),
            tokens = listOf(javap, "-public", "-classpath", jarPath.toString(), className),
            timeoutMs = 20_000,
            maxOutputChars = 40_000,
        )
        if (result.exitCode != 0 || result.output.isBlank()) {
            return "javap 解析失败（exit=${result.exitCode}）：\n" + result.output.take(2_000)
        }
        val text = result.output.trim()
        val clipped = if (text.length > SIGNATURE_LIMIT) {
            text.take(SIGNATURE_LIMIT) + "\n... [签名过长已截断，共 ${text.length} 字符]"
        } else {
            text
        }
        return "class: $className\n\n$clipped"
    }

    /** 同目录下的 `xxx-sources.jar`；传入的本身就是 sources jar 时返回它自己。 */
    private fun sourcesJarOf(jarPath: Path): Path? {
        val name = jarPath.fileName.toString()
        if (!name.endsWith(".jar")) return null
        if (name.endsWith("-sources.jar")) return jarPath
        return jarPath.resolveSibling(name.removeSuffix(".jar") + "-sources.jar")
    }

    private fun sourceOf(sourcesJar: Path?, className: String): String? {
        if (sourcesJar == null || !Files.isRegularFile(sourcesJar)) return null
        return runCatching {
            JarFile(sourcesJar.toFile()).use { jar ->
                val entry = jar.getEntry(className.replace('.', '/') + ".java") ?: return@use null
                jar.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }
        }.getOrNull()
    }

    private fun clipSource(source: String): String =
        if (source.length <= SOURCE_LIMIT) {
            source
        } else {
            source.take(SOURCE_LIMIT) +
                "\n... [源码已截断：共 ${source.length} 字符；传 include_source=false 可只看成员签名]"
        }

    /** IDE 运行时自带 JDK（JBR），优先用它的 javap；找不到再退回 PATH。 */
    private fun javapExecutable(): String? {
        val home = System.getProperty("java.home").orEmpty()
        if (home.isNotEmpty()) {
            val name = if (System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)) "javap.exe" else "javap"
            val candidate = File(File(home, "bin"), name)
            if (candidate.canExecute()) return candidate.absolutePath
        }
        return "javap"
    }

    private fun resolveJar(raw: String): Path {
        val expanded = if (raw.startsWith("~/")) {
            System.getProperty("user.home").orEmpty() + raw.substring(1)
        } else {
            raw
        }
        val path = Paths.get(expanded)
        return if (path.isAbsolute) path.normalize() else ToolPaths.root(project).resolve(path).normalize()
    }

    private companion object {
        /** 单次签名的上限：正常类的公开成员远小于这个值，超出的基本是畸形输出。 */
        const val SIGNATURE_LIMIT = 12_000

        /** 单次源码输出上限；约 4k token，避免一个大类把上下文吃掉。 */
        const val SOURCE_LIMIT = 16_000
    }
}
