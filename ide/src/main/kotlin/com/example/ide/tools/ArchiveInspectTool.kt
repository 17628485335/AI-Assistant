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
import java.util.zip.ZipFile

/**
 * 读 zip / jar 的条目清单，不执行任何外部命令。
 *
 * 为什么需要专用工具：`unzip -l` 与 `jar tf` 被 `RunCommandTool.binaryDumpHint` 拦下——
 * 一个 Spring 包列出来几千行，截断后既看不全又无法定位。实测在处理「打包插件」
 * 这类任务时，模型会为了确认「产物里到底有什么」连开六七轮请求，每轮换一种命令写法，
 * 每次都被拦或只拿到头尾。真正的需求是三个可回答的问题，这里一次全给：
 *
 * - 包里有几项、压缩后多大（[ArchiveSummary]）；
 * - 顶层有哪些目录（按目录聚合，几百项压成十几行）；
 * - 某几条路径在不在（[EntryFilter]），以及按扩展名各有多少。
 *
 * 只读 FS，不走 IDE 的 VFS：构建产物目录常常被排除在 VFS 索引之外（`build/` 在
 * [ToolFiles.SKIP_DIRS] 里），走 VFS 反而读不到最新一次的构建结果。
 */
@ToolMeta(
    name = "archive_inspect",
    description = "读取 zip / jar / war 等归档文件的条目清单：按目录聚合并统计扩展名，" +
        "可用 glob 只看某一类条目。用于确认构建产物里到底打进了哪些文件。" +
        "不读取归档内文件的内容（看 jar 里的类与方法请用 library_api）。",
    icon = ToolIcons.ARCHIVE,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "path", description = "归档文件路径，相对 cwd 或绝对路径", required = true),
        ToolParam(name = "glob", description = "条目过滤，如 **/*.jar、META-INF/**；省略时列全部条目"),
        ToolParam(name = "max_entries", type = ToolParamType.INTEGER, description = "最多列出条目数，默认 80；超出时按目录聚合"),
    ],
)
class ArchiveInspectTool(private val project: Project) {
    fun handle(args: Map<String, Any?>): Any {
        val cwd = args[ToolParams.CWD] as? String
        val rawPath = (args["path"] as? String)?.trim().orEmpty()
        if (rawPath.isEmpty()) throw IllegalArgumentException("缺少 path 参数")
        val archive = ToolPaths.resolveFile(project, cwd, rawPath)
        val glob = (args["glob"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val maxEntries = (args["max_entries"] as? Number)?.toInt()?.coerceIn(1, MAX_LISTED) ?: DEFAULT_LISTED

        val entries = try {
            ZipFile(archive.toFile()).use { zip ->
                zip.entries().toList().map { entry ->
                    ArchiveEntry(
                        name = entry.name,
                        isDirectory = entry.isDirectory,
                        size = entry.size,
                        compressedSize = entry.compressedSize,
                    )
                }
            }
        } catch (e: Exception) {
            // 不是 zip（改了扩展名的 tar、下载了一半的文件）：说清真因，别让模型换路径重试。
            throw IllegalArgumentException(
                "无法作为 zip/jar 打开：$rawPath（${e.javaClass.simpleName}: ${e.message}）。" +
                    "archive_inspect 只支持 zip 格式（jar / war / aar / apk 等都是 zip）。",
            )
        }
        if (entries.isEmpty()) {
            return ToolOutput(
                "归档 $rawPath 是有效的 zip，但里面没有任何条目（空包）。",
                noNewInfo = true,
            )
        }

        val matcher = glob?.let { ToolFiles.globMatcher(it) }
        val matched = if (matcher == null) {
            entries
        } else {
            entries.filter { entry ->
                // zip 条目名是正斜杠开的相对路径，PathMatcher 在 Windows 上也能匹配。
                matcher.matches(Path.of(entry.name.trimEnd('/')))
            }
        }
        if (matched.isEmpty()) {
            return ToolOutput(
                "归档 $rawPath 共 ${entries.size} 项，没有匹配 `$glob` 的条目。" +
                    "没有匹配就是结论：换个 glob 再查一次通常也查不到，" +
                    "去掉 glob 重新调用即可看到按目录聚合的全貌。",
                noNewInfo = true,
            )
        }

        return ToolText.truncate(render(archive, rawPath, entries, matched, glob, maxEntries), ToolText.LIST_MAX_CHARS)
    }

    private fun render(
        archive: Path,
        rawPath: String,
        all: List<ArchiveEntry>,
        matched: List<ArchiveEntry>,
        glob: String?,
        maxEntries: Int,
    ): String = buildString {
        val totalSize = all.sumOf { it.size.coerceAtLeast(0) }
        append("$rawPath：${all.size} 项，解压后 ${formatBytes(totalSize)}")
        Files.size(archive).takeIf { it >= 0 }?.let { append("，归档本身 ${formatBytes(it)}") }
        if (glob != null) append("\nglob=`$glob` 命中 ${matched.size} 项")
        append('\n')

        // 扩展名统计先说：模型最常问的是「打进去的 jar 有多少个」，这比逐条读名字更快回答。
        extensionCounts(matched).let { counts ->
            if (counts.isNotEmpty()) {
                append("扩展名：" + entriesPreview(counts))
                append('\n')
            }
        }

        val files = matched.filterNot { it.isDirectory }
        append('\n')

        // 条目少的时候直接全列：再聚合成一行「xx/ 123 项」反而把要看的东西藏起来了。
        // 只有条目多到一页放不下时才按目录聚合——那是「几千项压成十几行」的场合。
        if (files.size <= maxEntries) {
            append("条目：\n")
            files.forEach { entry ->
                append("  ${entry.name}")
                if (entry.size >= 0) append("  ${formatBytes(entry.size)}")
                append('\n')
            }
            return@buildString
        }

        // 按目录聚合：取条目路径的前两段（如 `META-INF/services/`、`com/example/`），
        // 同一层里再往下就归到这一组，不再细拆——细拆只会把「哪一块最占体积」这个结论冲淡。
        val grouped = LinkedHashMap<String, MutableList<ArchiveEntry>>()
        files.forEach { entry ->
            grouped.getOrPut(directoryKey(entry.name)) { mutableListOf() } += entry
        }
        append("共 ${files.size} 项，超过 $maxEntries 项，按目录聚合（加 glob 可看具体条目）：\n")
        grouped.entries.sortedByDescending { it.value.size }.take(maxEntries).forEach { (dir, list) ->
            append("  ${dir.ifEmpty { "(根目录)" }}  ${list.size} 项  ${formatBytes(list.sumOf { it.size.coerceAtLeast(0) })}\n")
        }
        if (grouped.size > maxEntries) {
            append("  ... 另有 ${grouped.size - maxEntries} 个目录（调大 max_entries 或加 glob）\n")
        }
    }

    /**
     * 目录聚合的键：取路径的前两段。
     *
     * 前一段（`com/`、`META-INF/`）太粗，后三段开始就接近逐条列举；两段正好把
     * 「打进去的类集中在哪个包、资源在哪个目录」说清，又不至于一行一个类。
     */
    private fun directoryKey(name: String): String {
        val segments = name.trimEnd('/').split('/')
        if (segments.size <= 1) return ""
        return segments.take(minOf(GROUP_DEPTH, segments.size - 1)).joinToString("/") + "/"
    }

    /** 扩展名统计的一行，过长时只保留前几项并交代还有多少种。 */
    private fun entriesPreview(counts: Map<String, Int>): String = buildString {
        append(counts.entries.take(EXTENSION_ROWS).joinToString("、") { "${it.key}×${it.value}" })
        if (counts.size > EXTENSION_ROWS) append("，另有 ${counts.size - EXTENSION_ROWS} 种")
    }

    /** 目录聚合用的键：按前 [depth] 段拼回去，根目录条目返回空串。 */
    private fun directoryKey(name: String, depth: Int): String {
        val segments = name.trimEnd('/').split('/')
        if (segments.size <= 1) return ""
        return segments.take(minOf(depth, segments.size - 1)).joinToString("/") + "/"
    }

    private fun extensionCounts(entries: List<ArchiveEntry>): Map<String, Int> =
        entries.asSequence()
            .filterNot { it.isDirectory }
            .map { it.name.substringAfterLast('/').substringAfterLast('.', "").lowercase().ifEmpty { "(无扩展名)" } }
            .filter { it.isNotEmpty() }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .associate { it.key to it.value }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024 -> String.format("%.1f MB", bytes / 1024.0 / 1024.0)
        bytes >= 1024L -> String.format("%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    private data class ArchiveEntry(
        val name: String,
        val isDirectory: Boolean,
        val size: Long,
        val compressedSize: Long,
    )

    private companion object {
        /** 目录聚合取前两段：一段太粗（`com/` 一个目录吃掉全部类），三段已接近逐条列举。 */
        const val GROUP_DEPTH = 2

        const val DEFAULT_LISTED = 80
        const val MAX_LISTED = 400

        /** 扩展名统计最多列几种：再多也只是把「其他」拆成十几行噪音。 */
        const val EXTENSION_ROWS = 8
    }
}