package com.example.ide.tools

import com.example.core.tool.ToolFailure
import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.intellij.openapi.application.PathManager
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
 * - 给 `class`：只输出该类的公开成员签名与常量取值（`javap -public -constants`，不带字节码）。
 */
@ToolMeta(
    name = "library_api",
    description = "查看第三方库的 API。只传 class（完整类名）即可：先在项目依赖里找，再查 ~/.m2 与 Gradle 缓存，" +
        "最后才退回 IDE 自带副本，不需要自己拼路径；返回该类的公开成员签名与常量取值（javap，无方法体）。" +
        "只想确认某个方法/字段时加 member（正则，如 \"send|complete\"），不要为了找一行签名去读整份源码；" +
        "确实需要实现细节才传 include_source=true（会先去掉 license 头与 import，超长时把全文写入临时文件）。" +
        "只想确定某个类在哪个库时只传 filter（不传 jar），会在项目依赖里按类名搜索。" +
        "确认库的类或方法时用它，不要用 run_command 跑 javap / unzip 读 class。",
    icon = ToolIcons.LIBRARY,
    params = [
        ToolParam(
            name = "class",
            description = "完整类名，含包名（内部类写 Outer.Inner）；只传它即可自动定位 jar",
        ),
        ToolParam(name = "jar", description = "可选；只在自动定位不准或要指定版本时传，支持绝对路径与 ~/ 前缀", required = false),
        ToolParam(name = "filter", description = "类名关键词（不区分大小写）：不传 jar 时在项目依赖里搜索，传 jar 时列出该 jar 内类名"),
        ToolParam(name = "max_classes", type = ToolParamType.INTEGER, description = "最多列出多少个类，默认 50"),
        ToolParam(
            name = "include_source",
            type = ToolParamType.BOOLEAN,
            description = "有 sources jar 时附上源码（先去掉 license 头与 import），默认 false：默认只给成员签名",
        ),
        ToolParam(
            name = "member",
            description = "可选；按正则/子串只查匹配的成员，如 \"send|complete\"；只在签名模式下生效",
            required = false,
        ),
    ],
)
class LibraryApiTool(private val project: Project) {

    fun handle(args: Map<String, Any?>): String {
        val rawJar = (args["jar"] as? String)?.trim().orEmpty()
        val className = (args["class"] as? String)?.trim().orEmpty()
        val filter = (args["filter"] as? String)?.trim().orEmpty()
        val includeSource = args["include_source"] as? Boolean ?: false
        val member = (args["member"] as? String)?.trim().orEmpty()
        val maxClasses = (args["max_classes"] as? Number)?.toInt()?.coerceIn(1, 500) ?: 50

        if (rawJar.isEmpty()) {
            if (className.isNotEmpty()) return withLocated(className, includeSource, member)
            // 「这个类到底在哪个库」的常态问法：直接在项目依赖里搜，别逼模型自己拼 jar 路径。
            if (filter.isNotEmpty()) return searchProjectLibraries(filter, maxClasses)
            return "缺少参数：只传 class（完整类名，如 org.springframework.ai.openai.api.OpenAiApi）即可自动定位 jar；" +
                "不知道类名时传 filter 在项目依赖里搜索。"
        }

        val jarPath = resolveJar(rawJar)
        require(Files.isRegularFile(jarPath)) { "jar 不存在: $jarPath" }
        return if (className.isNotEmpty()) {
            signaturesOf(Located(jarPath, sourcesOf(jarPath), "指定 jar"), className, includeSource, member)
        } else {
            listClasses(jarPath, filter, maxClasses)
        }
    }

    /** 定位结果：类所在的根（jar 或 class 目录）、可用的源码根，以及这个根从哪来。 */
    private class Located(val root: Path, val sources: List<Path>, val origin: String)

    /**
     * 没有显式 jar 时：按类名自己找。
     *
     * 结果头部回写命中路径与出处，模型不必再全盘搜索一遍，也能据此判断版本对不对。
     */
    private fun withLocated(className: String, includeSource: Boolean, member: String): String {
        val located = locate(className) ?: return notFoundHint(className)
        return "jar: ${located.root}（${located.origin}）\n" +
            versionMismatchHint(located) +
            signaturesOf(located, className, includeSource, member)
    }

    /**
     * 缓存命中但项目用的是另一个版本时的警示。
     *
     * 项目依赖里没有这个类、只剩缓存可选时，~/.m2 与 Gradle 缓存往往并存多个版本，
     * 按文件名匹配很容易拿旧版（实测命中过 5.5.8，而项目用的是 6.x）：
     * 签名本身读得到，模型照着写却会编译失败。这里只说事实与下一步。
     */
    private fun versionMismatchHint(located: Located): String {
        if (located.origin != ORIGIN_CACHE) return ""
        val stem = artifactStem(located.root.fileName?.toString()) ?: return ""
        val projectJar = ProjectLibraries.roots(project)
            .map { it.root }
            .firstOrNull { jar ->
                jar != located.root && artifactStem(jar.fileName?.toString()) == stem
            } ?: return ""
        return "注意：项目依赖里的同一构件是 ${projectJar.fileName}，本次命中的是缓存中的另一版本，" +
            "签名可能对不上；要看项目实际用的那份请传 jar=\"$projectJar\"。\n"
    }

    /**
     * jar 文件名里的构件名：去掉版本号与扩展名（`spring-web-5.5.8.jar` → `spring-web`）。
     *
     * 不带版本号的文件（`lombok.jar`）不做提示：拿不到版本就无从判断对不对得上。
     */
    private fun artifactStem(fileName: String?): String? {
        val name = fileName?.removeSuffix(".jar") ?: return null
        val versionStart = Regex("""-\d[\w.\-]*$""").find(name)?.range?.first ?: return null
        return name.take(versionStart).takeIf { it.isNotBlank() }
    }

    /**
     * 定位顺序：项目依赖 → Maven/Gradle 缓存 → IDE 自带副本。
     *
     * 项目依赖排第一，因为它一定是「这次编译用的版本」，而且 IDEA 已把 sources 挂好了；
     * 缓存只能按文件名猜，可能命中同名的旧版本。
     */
    private fun locate(className: String): Located? {
        val entries = entryCandidates(className)
        // IDE 平台类只可能来自 IDE 自身，先查它省掉无用的缓存扫描。
        if (isPlatformClass(className)) {
            DependencyJarCache.ideJars().firstOrNull { containsEntry(it, entries) }
                ?.let { return Located(it, sourcesOf(it), "IDE 平台") }
        }

        ProjectLibraries.roots(project).firstOrNull { containsEntry(it.root, entries) }
            ?.let { return Located(it.root, it.sources + sourcesOf(it.root), "项目依赖") }

        val deadline = System.currentTimeMillis() + LOCATE_BUDGET_MILLIS
        var tried = 0
        for (jar in candidateJars(className)) {
            if (tried >= MAX_JARS_TRIED || System.currentTimeMillis() > deadline) break
            tried++
            if (containsEntry(jar, entries)) return Located(jar, sourcesOf(jar), ORIGIN_CACHE)
        }

        // 依赖里确实没有才退回 IDE 自带那份，并写明版本可能对不上。
        return DependencyJarCache.ideJars().firstOrNull { containsEntry(it, entries) }
            ?.let { Located(it, sourcesOf(it), "IDE 自带版本，项目依赖里没有该类，签名可能不一致") }
    }

    private fun isPlatformClass(className: String): Boolean =
        PLATFORM_PREFIXES.any { className.startsWith(it) }

    /** root 可能是 jar，也可能是 class 目录（项目库有时直接指向 out/classes）。 */
    private fun containsEntry(root: Path, entries: List<String>): Boolean = runCatching {
        if (Files.isDirectory(root)) {
            entries.any { Files.isRegularFile(root.resolve(it)) }
        } else {
            JarFile(root.toFile()).use { archive -> entries.any { archive.getEntry(it) != null } }
        }
    }.getOrDefault(false)

    /**
     * root 里的全部类名（jar 条目或目录下的 .class），统一成点分二进制名。
     *
     * 读不到（损坏的 jar、无权限）返回 null：调用方据此给「无法读取」而不是误报「没找到」。
     */
    private fun classNamesIn(root: Path): List<String>? = runCatching {
        if (Files.isDirectory(root)) {
            Files.walk(root).use { stream ->
                stream
                    .filter { it.fileName?.toString()?.endsWith(".class") == true }
                    .map { toBinaryName(root, it.toString()) }
                    .toList()
            }
        } else {
            JarFile(root.toFile()).use { jar ->
                jar.entries().asSequence()
                    .map { it.name }
                    .filter { it.endsWith(".class") }
                    .map { it.removeSuffix(".class").replace('/', '.') }
                    .toList()
            }
        }
    }.getOrNull()

    /**
     * root 里类名包含 keyword 的类，最多取 limit 个。
     *
     * 不先拼出全部类名再过滤：大包的类名有十几万个，逐个搜关键词时没必要把整个包名列表驻留内存。
     */
    private fun matchingClasses(root: Path, keyword: String, limit: Int): List<String> = runCatching {
        if (limit <= 0) return@runCatching emptyList()
        if (Files.isDirectory(root)) {
            Files.walk(root).use { stream ->
                stream
                    .filter { it.fileName?.toString()?.endsWith(".class") == true }
                    .map { toBinaryName(root, it.toString()) }
                    .filter { it.contains(keyword, ignoreCase = true) }
                    .limit(limit.toLong())
                    .toList()
            }
        } else {
            JarFile(root.toFile()).use { jar ->
                jar.entries().asSequence()
                    .map { it.name }
                    .filter { it.endsWith(".class") }
                    .map { it.removeSuffix(".class").replace('/', '.') }
                    .filter { it.contains(keyword, ignoreCase = true) }
                    .take(limit)
                    .toList()
            }
        }
    }.getOrDefault(emptyList())

    private fun toBinaryName(root: Path, file: String): String =
        root.relativize(Path.of(file)).toString()
            .removeSuffix(".class")
            .replace(File.separatorChar, '/')
            .replace('/', '.')

    private fun candidateJars(className: String): List<Path> {
        val tokens = searchTokens(className)
        return DependencyJarCache.jars().sortedWith(
            compareByDescending<Path> { jar -> tokenScore(jar, tokens) }
                // 同分时新的优先：多版本并存时模型多半要最近构建用到的那个。
                .thenByDescending { jar -> runCatching { Files.getLastModifiedTime(jar).toMillis() }.getOrDefault(0L) },
        )
    }

    private fun tokenScore(jar: Path, tokens: List<String>): Int {
        if (tokens.isEmpty()) return 0
        val name = jar.fileName.toString().lowercase()
        return tokens.count { name.contains(it) }
    }

    /**
     * 从类名提取用于匹配 jar 文件名的关键词。
     *
     * `org.springframework.ai.openai.api.OpenAiApi` → [springframework, openai, openaiapi]，
     * 去掉 com/org/api/model 这类到处都有的段，否则每个 jar 都算「命中」，排序就失去意义。
     */
    private fun searchTokens(className: String): List<String> =
        className.trim()
            .removeSuffix(".class")
            .lowercase()
            .split('.', '$', '/')
            .filter { it.length >= 3 && it !in GENERIC_SEGMENTS }
            .distinct()

    /** 依赖缓存里翻了一遍也找不到时的提示：列出最接近的候选，而不是只回一句「没找到」。 */
    private fun notFoundHint(className: String): String {
        if (!className.contains('.')) {
            return "需要完整类名（含包名），例如 `org.springframework.ai.openai.api.OpenAiApi`；" +
                "只知道简单类名时传 filter（如 filter=\"OpenAiApi\"），会在项目依赖里搜索。"
        }
        val likely = candidateJars(className).take(3)
        return buildString {
            appendLine("没有在项目依赖、Maven 仓库、Gradle 缓存与 IDE 平台库里找到 $className。")
            appendLine("常见原因：依赖还没下载（先构建一次）、类名写错、或内部类没写成 Outer.Inner。")
            if (likely.isNotEmpty()) {
                appendLine("最接近的候选 jar：")
                likely.forEach { appendLine("- $it") }
                append("确认后可直接传 jar=\"<上面的路径>\" 再查一次。")
            }
        }.trimEnd()
    }

    /**
     * 不传 jar 时按类名关键词在项目依赖里搜索。
     *
     * 「这个类到底在哪个库」是模型最需要又最不该自己猜的事：交给它搜索结果，
     * 就不会出现模型去 unzip 每个 jar 找类名。
     */
    private fun searchProjectLibraries(keyword: String, maxClasses: Int): String {
        val roots = ProjectLibraries.roots(project).map { it.root }
        val deadline = System.currentTimeMillis() + SEARCH_BUDGET_MILLIS
        val hits = ArrayList<Pair<String, Path>>()
        var scanned = 0
        for (root in roots) {
            if (hits.size >= maxClasses || System.currentTimeMillis() > deadline) break
            scanned++
            matchingClasses(root, keyword, maxClasses - hits.size).forEach { hits += it to root }
        }
        if (hits.isNotEmpty()) return renderHits(hits, maxClasses)
        if (roots.isNotEmpty()) return "项目 $scanned 个依赖库里没有匹配 '$keyword' 的类（已按大小写不敏感搜类名）。"

        // 空 roots 是**瞬时状态**（项目模型还没导入完），不是一个结论。只回「稍等几秒后重试」
        // 等于让这一步作废——而实测按 class 查的那条路本来就会退到缓存，两条路的就绪条件不一致。
        // 这里做同样的事：按 jar 文件名挑候选再搜类名，并说清命中的不是项目实际用的版本。
        val cached = searchCacheJars(keyword, maxClasses, deadline)
        val head = "项目依赖索引还没就绪（IDE 尚未完成导入或正在刷新），本次只在 Maven/Gradle 缓存里搜过，" +
            "命中的版本可能和项目实际用的不一致——「项目没有依赖」不是结论。导入完成后可再查一次，" +
            "也可以传 jar + filter 指定具体 jar。"
        if (cached.isEmpty()) {
            throw ToolFailure(head + "\n缓存里也没有匹配 '$keyword' 的类（候选 jar 按文件名挑，不覆盖全部缓存）。")
        }
        return head + "\n\n" + renderHits(cached, maxClasses)
    }

    /** 搜索结果正文：类名 + 所在 jar，末尾给出下一步怎么查签名。 */
    private fun renderHits(hits: List<Pair<String, Path>>, maxClasses: Int): String {
        val shown = hits.sortedBy { it.first }.take(maxClasses)
        return ToolText.truncate(
            buildString {
                appendLine(
                    "匹配 ${hits.size} 个类" +
                        if (hits.size >= maxClasses) "（已达 $maxClasses 上限，可加长关键词缩小范围）" else "",
                )
                shown.forEach { (name, root) -> appendLine("- $name  [${root.fileName}]") }
                appendLine()
                append("用 class 参数查签名，例如：class=\"${shown.first().first}\"")
            },
            ToolText.SEARCH_MAX_CHARS,
        )
    }

    /**
     * 在依赖缓存里按类名找（只在项目模型还没就绪时走这条路）。
     *
     * 全量一千多个 jar 逐个开在预算内扫不完，所以先按 jar 文件名挑候选：与 [locate]
     * 同一个上限与预算，只是这里要枚举类名而不是查单个类是否存在。
     */
    private fun searchCacheJars(keyword: String, maxClasses: Int, deadline: Long): List<Pair<String, Path>> {
        val hits = ArrayList<Pair<String, Path>>()
        var tried = 0
        for (jar in cacheCandidates(keyword)) {
            if (hits.size >= maxClasses || tried >= MAX_JARS_TRIED || System.currentTimeMillis() > deadline) break
            tried++
            matchingClasses(jar, keyword, maxClasses - hits.size).forEach { hits += it to jar }
        }
        return hits
    }

    /**
     * filter 的候选 jar 排序。
     *
     * 不能直接复用 [candidateJars]：它按完整类名的包名段匹配 jar 文件名，而 filter 是类名片段
     *（`OpenAiApi`），拆不出 jar 名里的 `openai`。这里按驼峰再切一刀，目标 jar 才排得到前面。
     */
    private fun cacheCandidates(keyword: String): List<Path> {
        val tokens = filterTokens(keyword)
        val jars = DependencyJarCache.jars()
        if (tokens.isEmpty()) return jars
        return jars.sortedByDescending { jar ->
            val name = jar.fileName.toString().lowercase()
            tokens.count { name.contains(it) }
        }
    }

    /** 类名片段 → 用于匹配 jar 文件名的词：去掉通用段，并按驼峰拆开。 */
    private fun filterTokens(keyword: String): List<String> =
        (searchTokens(keyword) + CAMEL_BOUNDARY.split(keyword.removeSuffix(".class")))
            .map { it.trim().lowercase() }
            .filter { it.length >= 3 && it !in GENERIC_SEGMENTS }
            .distinct()

    private fun listClasses(root: Path, filter: String, maxClasses: Int): String {
        // 内部类/匿名类默认不列，避免一个类刷出几十条；确实需要时用更精确的 filter。
        val all = classNamesIn(root)
            ?.filter { name -> filter.isBlank() || name.contains(filter, ignoreCase = true) }
            ?.sorted()
            ?: return "无法读取 ${root.fileName}：既不是 jar 也不是 class 目录"

        if (all.isEmpty()) return "没有匹配 '$filter' 的类（${root.fileName}）"
        val shown = all.take(maxClasses)
        // jar 与 filter 都在参数里，不再回显；只留「有多少个、列了哪些」。
        return buildString {
            appendLine("匹配 ${all.size} 个类" + if (all.size > shown.size) "（只显示前 $maxClasses 个）" else "")
            shown.forEach { appendLine("- $it") }
            appendLine()
            append("用 class 参数查看某个类的签名，例如：class=\"${shown.first()}\"")
        }
    }

    private fun signaturesOf(
        located: Located,
        className: String,
        includeSource: Boolean,
        member: String,
    ): String {
        val root = located.root
        val candidates = entryCandidates(className)
        val entry = candidates.firstOrNull { containsEntry(root, listOf(it)) }
        if (entry == null) {
            val nested = nestedClasses(root, className)
            return buildString {
                appendLine("${root.fileName} 里没有类 $className（已尝试：${candidates.joinToString(" / ")}）。")
                if (nested.isNotEmpty()) {
                    appendLine("该外部类下存在这些嵌套类，请按完整名字重试：")
                    nested.forEach { appendLine("- $it") }
                } else {
                    append("可以用 filter 参数先列候选类名；内部类请写成 Outer\$Inner 或 Outer.Inner。")
                }
            }.trimEnd()
        }
        // 内部类的二进制名是 Outer$Inner：sources 查找与 javap 都必须用这个名字。
        val binaryName = entry.removeSuffix(".class").replace('/', '.')

        // 默认只给签名：查 API 时要的是「有哪些成员」，源码里大量是 license、import 与实现细节，
        // 一段 12k 的源码常常连类体都没开始就被截断。只有明确要求才看实现。
        // member 只能靠签名过滤：源码按成员切不可靠（泛型、注解、多行声明）。
        // 源码只取一次：后面判定「要了源码却拿不到」也用这一份结果。
        val source = sourceOf(located.sources, binaryName)
        if (includeSource && member.isEmpty()) {
            source?.let { return renderSource(binaryName, it) }
        }

        val javap = javapExecutable()
        if (javap == null) {
            // 没有 javap 时源码就是唯一来源：总比回一句「查不了」有用。
            source?.let { return renderSource(binaryName, it) }
            return "当前运行环境找不到 javap，也没有可用的源码；可改用 filter 列出类名。"
        }
        // 要了源码却拿不到（没挂 sources jar，或 sources 里没有这个类）：必须写在结果最前面。
        // 要求 include_source 却被静默降级时，模型会把自己推断的行为当成源码事实写进答案
        //（实测在最终回答里断言了 HttpSessionRequestCache 的内部行为，而工具从未返回过方法体）。
        val noSourceNote = if (includeSource && source == null) {
            "[没有可用源码：$binaryName 只有二进制签名，看不到方法体。" +
                "不要据此断言方法内部的实现或默认行为；需要行为证据请查项目内的调用方（search_code）或官方文档。]\n\n"
        } else {
            ""
        }
        val result = ProcessRunner.run(
            dir = ToolPaths.root(project),
            // -constants 不能省：没有它，`public static final int MAX = 3` 只打成「有这样一个字段」，
            // 模型拿到的是一个没有取值的常量，只能去猜（实测直接去查 pom / 反编译）。
            tokens = listOf(javap, "-public", "-constants", "-classpath", root.toString(), binaryName),
            timeoutMs = 20_000,
            maxOutputChars = 40_000,
        )
        if (result.exitCode != 0 || result.output.isBlank()) {
            return "javap 解析失败（exit=${result.exitCode}）：\n" + result.output.take(2_000)
        }
        val text = result.output.trim()
        val filtered = if (member.isEmpty()) text else filterMembers(text, member)
        val clipped = if (filtered.length > SIGNATURE_LIMIT) {
            filtered.take(SIGNATURE_LIMIT) + "\n... [签名过长已截断，共 ${filtered.length} 字符]"
        } else {
            filtered
        }
        // 写明「无方法体」：模型知道看不到实现就不会转头去 javap -c / 反编译。
        // 常量字段带取值（-constants）：只说「有这个常量」等于没给答案。
        return noSourceNote + "class: $binaryName（公开签名 + 常量取值，无方法体）\n\n$clipped"
    }

    /**
     * 按成员名过滤 javap 输出。
     *
     * 「这个类是不是有个 send 方法」只需看一行签名，没必要把整类成员（往往上千字符）都发出去；
     * 首两行（`Compiled from` 与类声明）永远保留，否则结果看不出是哪个类的。
     */
    private fun filterMembers(text: String, pattern: String): String {
        val regex = runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }.getOrNull()
            ?: return text
        val lines = text.lines()
        val kept = lines.filterIndexed { index, line -> index < 2 || regex.containsMatchIn(line) }
        if (kept.size <= 2) {
            return "没有匹配 member=\"$pattern\" 的成员；换个更短的关键词，或不传 member 看全部签名。\n\n$text"
        }
        return kept.joinToString("\n") +
            "\n\n（已按 member=\"$pattern\" 过滤，命中 ${kept.size - 2} 项；不传 member 可看全部）"
    }

    /** 源码模式的结果：明确告知已去噪，并给出回看完整源码的方式。 */
    private fun renderSource(binaryName: String, source: String): String = buildString {
        // class 名要回显（内部类可能被自动纠正过），源文件名没有决策价值。
        appendLine("class: $binaryName" + if ('$' in binaryName) "（内部类，源码在外部类文件中）" else "")
        appendLine("（源码模式；只看签名传 include_source=false）")
        appendLine()
        append(clipSource(binaryName, source))
    }

    /**
     * 一个类名可能对应的 jar 内路径。
     *
     * 调用方常按源码写法传 `Outer.Inner`，而 jar 里的二进制名是 `Outer$Inner`；
     * 反过来也可能拿 `$` 写法来查。两种都试，避免「类明明存在却报不存在」。
     */
    private fun entryCandidates(className: String): List<String> {
        val name = className.trim().removeSuffix(".class").replace('$', '.')
        val result = LinkedHashSet<String>()
        result += name.replace('.', '/') + ".class"
        if (name.contains('.')) {
            val parts = name.split('.')
            // a.b.C.D -> a/b/C$D.class：不要把包名当外部类，从最内层开始试。
            for (split in parts.size - 1 downTo 1) {
                val outer = parts.subList(0, split).joinToString("/")
                val inner = parts.subList(split, parts.size).joinToString("\$")
                result += "$outer\$$inner.class"
            }
        }
        return result.toList()
    }

    /** 外部类下的嵌套类（二进制名以 `Outer$` 开头），用于纠正内部类写法。 */
    private fun nestedClasses(root: Path, className: String): List<String> {
        val outer = className.trim().removeSuffix(".class").substringBefore('$').replace('$', '.')
        val prefix = outer + "\$"
        return classNamesIn(root).orEmpty()
            .asSequence()
            .filter { it.startsWith(prefix) }
            .sorted()
            .take(20)
            .toList()
    }

    /** 可用的源码根：项目库挂载的 sources 目录/jar，加上同目录的 `xxx-sources.jar`。 */
    private fun sourcesOf(root: Path): List<Path> =
        listOfNotNull(sourcesJarOf(root)).filter { Files.isRegularFile(it) }

    /** 同目录下的 `xxx-sources.jar`；传入的本身就是 sources jar 时返回它自己。 */
    private fun sourcesJarOf(jarPath: Path): Path? {
        val name = jarPath.fileName.toString()
        if (!name.endsWith(".jar")) return null
        if (name.endsWith("-sources.jar")) return jarPath
        return jarPath.resolveSibling(name.removeSuffix(".jar") + "-sources.jar")
    }

    /** 在多个源码根（jar 或目录）里找该类对应的 .java。 */
    private fun sourceOf(roots: List<Path>, className: String): String? {
        // 内部类的源码写在外部类文件里：com.foo.Outer$Inner -> com/foo/Outer.java
        val entry = className.substringBefore('$').replace('.', '/') + ".java"
        for (root in roots) {
            val text = runCatching {
                if (Files.isDirectory(root)) {
                    val file = root.resolve(entry)
                    if (Files.isRegularFile(file)) Files.readString(file) else null
                } else {
                    JarFile(root.toFile()).use { jar ->
                        val target = jar.getEntry(entry) ?: return@use null
                        jar.getInputStream(target).bufferedReader(Charsets.UTF_8).use { it.readText() }
                    }
                }
            }.getOrNull()
            if (text != null) return text
        }
        return null
    }

    /**
     * 源码去噪 + 限长。
     *
     * 先去掉 package 之前的 license 头与全部 import：Spring / Apache 系的文件开头就是二十来行版权声明，
     * 再叠上几十行 import，12k 预算里常常还没看到类体就被截断。import 保留成一行（类名来源仍是线索）。
     * 仍超长时把完整源码写到临时文件，给出路径：需要看某个方法时能 read_file 配 range 精确取，
     * 而不是靠再调一次工具把前 12k 重发一遍。
     */
    private fun clipSource(binaryName: String, source: String): String {
        val cleaned = stripSourceNoise(source)
        if (cleaned.length <= SOURCE_LIMIT) return cleaned
        val spilled = spillSource(binaryName, source)
        val howToRead = if (spilled != null) "；完整源码已写入 $spilled，可用 read_file 配 range 查看某个成员" else ""
        return cleaned.take(SOURCE_LIMIT) +
            "\n... [源码已截断：共 ${source.length} 字符$howToRead；只看签名传 include_source=false]"
    }

    /** 去掉 license 头（package 之前）与 import 行，并把 import 压成一行注释。 */
    private fun stripSourceNoise(source: String): String {
        val pkg = PACKAGE_LINE.find(source)
        val body = if (pkg != null) source.substring(pkg.range.first) else source
        val imports = IMPORT_LINE.findAll(body)
            .map { it.value.substringAfter("import").substringBefore(';').trim() }
            .toList()
        val withoutImports = body.replace(IMPORT_LINE, "").replace(BLANK_RUN, "\n\n")
        if (imports.isEmpty()) return withoutImports.trimStart()
        val header = if (imports.joinToString(", ").length <= IMPORT_SUMMARY_CHARS) {
            "// imports: " + imports.joinToString(", ")
        } else {
            "// imports: " + imports.take(8).joinToString(", ") + " …（共 ${imports.size} 项）"
        }
        return header + "\n" + withoutImports.trimStart()
    }

    /** 把完整源码落到 agent 能读回的临时目录（与工具结果溢出目录一致）。 */
    private fun spillSource(binaryName: String, source: String): String? = runCatching {
        val dir = Path.of(System.getProperty("java.io.tmpdir"), "praxis-tool-output")
        Files.createDirectories(dir)
        val file = dir.resolve(binaryName.replace('.', '_') + "-source.java")
        Files.writeString(file, source)
        file.toString()
    }.getOrNull()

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

        /** 单次源码输出上限；与 agent 层对 library_api 的限额对齐，避免被二次截断。 */
        const val SOURCE_LIMIT = 12_000

        /** import 压成一行时的字符上限：超出就只列前几条，避免这行自己又占掉半个预算。 */
        const val IMPORT_SUMMARY_CHARS = 400

        private val PACKAGE_LINE = Regex("""(?m)^package\s+[\w.]+\s*;""")
        private val IMPORT_LINE = Regex("""(?m)^import\s+(?:static\s+)?[\w.*]+\s*;[ \t]*\n?""")
        private val BLANK_RUN = Regex("""\n{3,}""")

        /** 自动定位的预算：最多开这么多个 jar、最多花这么久，超过就回退到「找不到」提示。 */
        const val MAX_JARS_TRIED = 300
        const val LOCATE_BUDGET_MILLIS = 5_000L

        /** 命中来源标记：缓存命中需要额外提示版本可能对不上（见 versionMismatchHint）。 */
        const val ORIGIN_CACHE = "缓存自动定位"

        /** 类名里的驼峰边界：`OpenAiApi` → open / ai / api，用来匹配 jar 文件名。 */
        private val CAMEL_BOUNDARY = Regex("""(?<=[a-z0-9])(?=[A-Z])""")

        /** 在项目依赖里按类名搜索的预算：正常 JVM 项目几十个库，几百毫秒就能扫完。 */
        const val SEARCH_BUDGET_MILLIS = 4_000L

        /** 这些包里只有 IDE 平台自己会提供实现，先查 IDE 自带 jar 才不会绕远路。 */
        val PLATFORM_PREFIXES = listOf(
            "com.intellij.", "com.jetbrains.", "org.intellij.",
            "org.jetbrains.idea.", "org.jetbrains.uast.",
        )

        /** 类名里到处都有的段，不参与 jar 文件名匹配（否则每个 jar 都算「命中」）。 */
        val GENERIC_SEGMENTS = setOf(
            "com", "org", "net", "edu", "gov", "api", "core", "common",
            "util", "utils", "internal", "impl", "model", "java", "javax",
            "jakarta", "kotlin", "main", "test",
        )
    }
}

/**
 * 依赖缓存里的 jar 清单。
 *
 * 扫全量目录（本机约 1100 个 jar、4G）只做一次并缓存 [TTL_MILLIS]：
 * 构建过程中新下载的依赖稍后会自然可见，不需要重启 IDE。
 */
private object DependencyJarCache {

    private const val TTL_MILLIS = 5 * 60 * 1000L

    @Volatile private var deps: List<Path> = emptyList()
    @Volatile private var depsAt = 0L
    @Volatile private var ide: List<Path> = emptyList()
    @Volatile private var ideAt = 0L

    /** Maven 本地仓库 + Gradle 模块缓存里的 jar（按文件名排序后逐个试）。 */
    fun jars(): List<Path> {
        val now = System.currentTimeMillis()
        if (deps.isNotEmpty() && now - depsAt < TTL_MILLIS) return deps
        return synchronized(this) {
            if (deps.isEmpty() || System.currentTimeMillis() - depsAt >= TTL_MILLIS) {
                deps = scan(dependencyRoots())
                depsAt = System.currentTimeMillis()
            }
            deps
        }
    }

    /**
     * IDE 自身的平台 jar：插件开发者查 `com.intellij.*` 时全靠它。
     *
     * 用 [PathManager.getHomePath] 而不是写死安装路径：sandbox 运行时它指向沙箱 IDE，
     * 正好是当前真正在跑的版本。
     */
    fun ideJars(): List<Path> {
        val now = System.currentTimeMillis()
        if (ide.isNotEmpty() && now - ideAt < TTL_MILLIS) return ide
        return synchronized(this) {
            if (ide.isEmpty() || System.currentTimeMillis() - ideAt >= TTL_MILLIS) {
                ide = scan(ideRoots())
                ideAt = System.currentTimeMillis()
            }
            ide
        }
    }

    private fun scan(roots: List<String>): List<Path> {
        val found = ArrayList<Path>(2_000)
        for (root in roots) {
            val dir = Path.of(root)
            if (!Files.isDirectory(dir)) continue
            runCatching {
                Files.walk(dir).use { stream ->
                    stream
                        // 先按文件名过滤（不 stat），再确认普通文件：百万级目录也扛得住
                        .filter { it.fileName?.toString()?.endsWith(".jar") == true }
                        .filter { it.fileName.toString().let { n -> !n.endsWith("-sources.jar") && !n.endsWith("-javadoc.jar") } }
                        .filter { Files.isRegularFile(it) }
                        .forEach { found.add(it) }
                }
            }
        }
        return found
    }

    private fun dependencyRoots(): List<String> {
        val home = System.getProperty("user.home").orEmpty()
        if (home.isEmpty()) return emptyList()
        return listOf(
            "$home/.m2/repository",
            "$home/.gradle/caches/modules-2/files-2.1",
        )
    }

    private fun ideRoots(): List<String> =
        runCatching { PathManager.getHomePath() }.getOrNull()
            ?.let { listOf("$it/lib") }
            .orEmpty()
}
