package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.example.core.tool.ToolParams
import com.intellij.openapi.project.Project
import java.nio.file.FileSystems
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
    fun handle(args: Map<String, Any?>): String {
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
        val matcher = glob?.let { FileSystems.getDefault().getPathMatcher("glob:$it") }

        val lines = Files.walk(dir, maxDepth).use { stream: Stream<Path> ->
            stream
                .filter { it != dir }
                // 只跳过 dir 之下的构建目录：显式列 `.idea` / `.git` 时，被肯定的目录不该把自己过滤掉。
                .filter { !ToolFiles.isSkippedBelow(dir, it) }
                .filter { matcher == null || matcher.matches(dir.relativize(it)) }
                .map { ToolPaths.relative(dir, it) + if (Files.isDirectory(it)) "/" else "" }
                .sorted()
                // 多取一条仅用于判断「还有更多」，而不是把 300 个路径当默认输出。
                .limit((MAX_ENTRIES + 1).toLong())
                .toList()
        }
        if (lines.isEmpty()) return "(空目录)"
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
        return ToolText.truncate(shown.joinToString("\n") + more + deep, ToolText.LIST_MAX_CHARS)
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
    }
}
