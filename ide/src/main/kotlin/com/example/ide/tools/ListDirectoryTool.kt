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
import java.util.stream.Stream

@ToolMeta(
    name = "list_directory",
    description = "列出目录中的文件和子目录，可用 glob 过滤；默认最多 100 项，超出时提示缩小范围。",
    icon = ToolIcons.LIST_DIRECTORY,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "path", description = "要列出的目录，默认当前执行目录"),
        ToolParam(name = "recursive", type = ToolParamType.BOOLEAN, description = "是否递归列出；max_depth > 1 时自动开启"),
        ToolParam(name = "max_depth", type = ToolParamType.INTEGER, description = "递归最大深度，默认 5"),
        ToolParam(name = "glob", description = "glob 过滤，如 **/*.kt"),
    ],
)
class ListDirectoryTool(private val project: Project) {
    /** 返回 String 或 [ToolOutput]：空目录要额外带一个「没有新信息」的控制位。 */
    fun handle(args: Map<String, Any?>): Any {
        val cwd = args[ToolParams.CWD] as? String
        val path = args["path"] as? String ?: "."
        val dir = ToolPaths.resolveDirectory(project, cwd, path)
        val recursive = args["recursive"] as? Boolean ?: false
        // 只传 max_depth 而漏传 recursive 是很常见的调用：深度参数已经表达了「要往下看」，
        // 这里静默退回 1 层会让模型以为子目录不存在，只能再换 glob 反复试。
        val requestedDepth = (args["max_depth"] as? Number)?.toInt()?.coerceIn(1, MAX_DEPTH)
        val maxDepth = when {
            requestedDepth != null && (recursive || requestedDepth > 1) -> requestedDepth
            recursive -> DEFAULT_DEPTH
            else -> 1
        }
        val glob = args["glob"] as? String
        val matcher = glob?.let { ToolFiles.globMatcher(it) }
        var hiddenBinaries = 0

        val lines = Files.walk(dir, maxDepth).use { stream: Stream<Path> ->
            stream
                .filter { it != dir }
                // 只跳过 dir 之下的构建目录：显式列 `.idea` / `.git` 时，被肯定的目录不该把自己过滤掉。
                .filter { !ToolFiles.isSkippedBelow(dir, it) }
                .filter { matcher == null || matcher.matches(dir.relativize(it)) }
                // 构建产物（.class/.jar）对「这里有什么文件」没有信息量，
                // 实测列根目录时 9 条 `out-test/*.class` 把真正要看的东西挤到了后面。
                // 只数一下，末尾交代一句，不静默删。
                .filter {
                    if (Files.isDirectory(it)) return@filter true
                    val text = ToolFiles.isProbablyText(it)
                    if (!text) hiddenBinaries++
                    text
                }
                .map { ToolPaths.relative(dir, it) + if (Files.isDirectory(it)) "/" else "" }
                .sorted()
                // 多取一条仅用于判断「还有更多」，而不是把 300 个路径当默认输出。
                .limit((MAX_ENTRIES + 1).toLong())
                .toList()
        }
        // 列的就是工作目录本身时，顺带说明这里有没有构建文件。
        // 实测模型为了确认「根目录有没有 pom.xml」专门列一次目录，列完还得在一堆条目里自己找。
        val buildNote = if (runCatching {
                dir == ToolPaths.resolveDirectory(project, cwd, ".")
            }.getOrDefault(false)
        ) {
            buildFileNote(dir)
        } else {
            ""
        }
        if (lines.isEmpty()) {
            // 空则同样是结论。实测模型对空目录的反应不是「问到这里」，而是换个深度或 glob 再列一次，
            // 每次都给一个空结果、每轮都算一步进展。区分「真的空」与「glob 把东西滤掉了」——
            // 两者该做的事不一样，回同一句「空目录」会让模型按错误的前提继续。
            val head = if (glob == null) "(空目录)" else "(没有符合 glob 的条目)"
            // 递归有深度上限：超出 maxDepth 的层根本没被遍历，「零命中」不等于「不存在」。
            // 只对**显式传入**的 max_depth 提示：默认深度是工具的常规覆盖范围，
            // 那时零命中就是「这个范围内没有」，再提示「可能更深」只会让模型无谓地重试。
            val depthLimited = glob != null && requestedDepth != null && maxDepth < MAX_DEPTH
            val note = if (depthLimited) {
                "\n（只遍历到 max_depth=$maxDepth：更深的文件没有被搜索，这不是「文件不存在」。" +
                    "找具体文件用 glob_files（不限深度，如 pattern=**/*.java），或调大 max_depth 再列一次。）"
            } else {
                EMPTY_LISTING_NOTE
            }
            // 深度受限时重试是合理动作，不能标成「没有新信息」——那会被判成原地打转。
            return ToolOutput(head + binaryNote(hiddenBinaries) + buildNote + note, noNewInfo = !depthLimited)
        }
        val shown = lines.take(MAX_ENTRIES)
        val more = if (lines.size > MAX_ENTRIES) "\n... [只显示前 $MAX_ENTRIES 项，用 glob / max_depth 缩小范围]" else ""
        // 递归列表超过一页时，其中绝大多数是无关子树（实测列 tools/ 深度 3 吐出 4KB Maven 安装目录）。
        // 提示一句「找具体文件用 glob」，比让它逐条读完再猜更省上下文。
        val deep = if (maxDepth > 1 && shown.size >= DEEP_LIST_HINT_AT) {
            val dirs = shown.count { it.endsWith("/") }
            "\n[递归列出 ${shown.size} 项（目录 $dirs 个）；找具体文件请用 glob_files（如 **/*.java），比逐层列目录更短]"
        } else {
            ""
        }
        return ToolText.truncate(
            shown.joinToString("\n") + more + deep + binaryNote(hiddenBinaries) + buildNote,
            ToolText.LIST_MAX_CHARS,
        )
    }

    /** 空目录 / 零命中的结论语气：没有条目就是没有线索，换个参数重列也变不出来。 */
    private val EMPTY_LISTING_NOTE =
        "\n（没有条目就是结论：这个范围内没有可看的内容——不要换个 max_depth / glob 再列一次；" +
            "要找具体文件请往上列父目录，或用 glob_files。）"

    /** 被跳过的二进制/产物文件：交代一句，避免模型以为这些文件不存在。 */
    private fun binaryNote(hidden: Int): String =
        if (hidden > 0) "\n[已省略 $hidden 个二进制/构建产物文件（.class、.jar 等；要看产物请直接列具体子目录）]" else ""

    /** 工作目录里有没有构建文件；没有也要写明，省掉模型自己再找一次。 */
    private fun buildFileNote(dir: Path): String {
        val found = BUILD_FILES.firstOrNull { Files.isRegularFile(dir.resolve(it)) }
        return if (found != null) {
            "\n[构建文件：$found（测试 / 构建相关的问题直接走 run_tests、run_command）]"
        } else {
            "\n[本目录没有构建文件：构建配置在子目录（单模块仓库常见），run_tests 会自动下探一层]"
        }
    }

    private companion object {
        /** 默认列举条目数：再多也无法据此定位，只会占满上下文。 */
        const val MAX_ENTRIES = 100

        /** 递归时的默认深度：覆盖 src/main/kotlin/... 这类常规层级。 */
        const val DEFAULT_DEPTH = 5

        /** 深度上限：再深基本是在遍历构建产物。 */
        const val MAX_DEPTH = 20

        /** 递归结果超过该条目数时，额外提示改用 glob：一页清单对定位帮助很有限。 */
        const val DEEP_LIST_HINT_AT = 40

        /** 识别「这是不是个项目/模块根目录」的构建文件，按优先级从高到低排。 */
        val BUILD_FILES = listOf(
            "pom.xml", "build.gradle.kts", "build.gradle", "settings.gradle.kts", "settings.gradle",
            "package.json", "go.mod", "Cargo.toml", "pyproject.toml",
        )
    }
}
