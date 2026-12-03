package com.example.ide.tools

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile

/**
 * 构建命令成功后，把「这次产出了什么」直接附在结果里。
 *
 * 为什么放在这里，而不是再给模型一个工具：一次「打包插件」的任务实测 20 轮，
 * 其中 r11–r18 整整 7 轮都在问同一件事——产物在哪、里面有什么。
 * 链条是「构建 → 找产物路径 → 看产物里有什么 → 再确认某个条目」，
 * 后三步全部依赖上一步的输出，天然只能一轮一轮走。
 *
 * `archive_inspect` 把「看产物里有什么」压成了一次调用，但模型仍要先知道路径。
 * 构建命令自己就知道产物落在哪：那正是它刚刚写出来的东西。把清单附在构建结果末尾，
 * 「产物在哪 + 有几个 + 各多大」这三问在同一个结果里就答完了，
 * 模型下一步可以直接进 `archive_inspect`，或者干脆不需要再问。
 *
 * 只报**本次命令新写出的文件**（按 mtime 与命令启动时间比对）：
 * 旧产物留在目录里是常态，把它们列出来只会让模型去追一个上一轮就已经存在的东西。
 */
internal object BuildArtifacts {

    /**
     * 本次构建产出的清单；没有新产物时返回空串。
     *
     * @param dir 命令的执行目录（构建产物的基准）
     * @param tokens 实际执行的 argv，用来确认这确实是一条构建命令
     * @param startedAt 命令启动的毫秒时间戳
     */
    fun summary(dir: Path, tokens: List<String>, startedAt: Long): String {
        if (!isBuildCommand(tokens)) return ""
        val since = startedAt - CLOCK_SKEW_MS
        val produced = collect(dir, since)
        if (produced.isEmpty()) return ""
        return buildString {
            append("\n\n[本次构建产物（${produced.size} 个）]")
            produced.forEach { artifact ->
                append("\n  ").append(artifact.label)
                append("  ").append(formatBytes(artifact.size))
                entryCount(artifact.path)?.let { append("  $it 项") }
            }
            append("\n[要看产物里具体有哪些文件用 archive_inspect(path=<上面的路径>)]")
        }
    }

    /**
     * 是不是构建命令。
     *
     * 只看可执行文件名：`./gradlew build`、`tools/.../bin/mvn package`、`npm run build` 都算。
     * wrapper 没有扩展名，与 `BuildCommands.Spec` 里的名称各覆盖一半（那边按构建文件找可执行，
     * 这边按 argv 判断），两份都要认。
     */
    private fun isBuildCommand(tokens: List<String>): Boolean {
        val first = tokens.firstOrNull()?.substringAfterLast('/')?.substringAfterLast('\\') ?: return false
        return first in BUILD_PROGRAMS
    }

    /** 收集 [since] 之后新写出的产物，最多 [MAX_ARTIFACTS] 个，按体积降序。 */
    private fun collect(dir: Path, since: Long): List<Artifact> {
        val roots = moduleDirs(dir)
        val found = mutableListOf<Artifact>()
        roots.forEach { module ->
            OUTPUT_DIRS.forEach { relative ->
                val output = module.resolve(relative)
                if (!Files.isDirectory(output)) return@forEach
                // 只看这一层：target/classes、build/tmp 里是几千个中间文件，
                // 递归会把「打出来的包」淹没在中间产物里。
                val files = runCatching {
                    Files.list(output).use { stream ->
                        stream.filter { Files.isRegularFile(it) }
                            .filter { lastModified(it) >= since }
                            .toList()
                    }
                }.getOrDefault(emptyList())
                files.forEach { path ->
                    found += Artifact(
                        path = path,
                        label = ToolPaths.relative(dir, path),
                        size = runCatching { Files.size(path) }.getOrDefault(0L),
                    )
                }
            }
        }
        return found
            .distinctBy { it.path }
            .filter { it.size > 0 }
            .sortedByDescending { it.size }
            .take(MAX_ARTIFACTS)
    }

    /** 构建目录本身 + 它的一层子目录（多模块仓库里产物落在各模块的 build/ 下）。 */
    private fun moduleDirs(dir: Path): List<Path> = buildList {
        add(dir)
        runCatching {
            Files.list(dir).use { stream ->
                stream.filter { Files.isDirectory(it) }
                    .filter { !ToolFiles.isSkippedBelow(dir, it) }
                    .filter { Files.isDirectory(it.resolve("build")) || Files.isDirectory(it.resolve("target")) }
                    .limit(MODULE_SCAN_LIMIT.toLong())
                    .toList()
            }
        }.getOrDefault(emptyList()).let { addAll(it) }
    }

    /** 归档的条目数：模型最常问的就是「这个包里到底打进了多少东西」。 */
    private fun entryCount(path: Path): String? {
        val name = path.fileName.toString().lowercase()
        if (ARCHIVE_EXTENSIONS.none { name.endsWith(it) }) return null
        if (runCatching { Files.size(path) }.getOrDefault(0L) > MAX_ARCHIVE_BYTES) return null
        return runCatching {
            ZipFile(path.toFile()).use { it.entries().toList().size }
        }.getOrNull()?.toString()
    }

    private fun lastModified(path: Path): Long =
        runCatching { Files.getLastModifiedTime(path).toMillis() }.getOrDefault(0L)

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024 -> String.format("%.1f MB", bytes / 1024.0 / 1024.0)
        bytes >= 1024L -> String.format("%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    private data class Artifact(val path: Path, val label: String, val size: Long)

    /** argv 里会被当成构建命令的程序名（wrapper 与真实可执行名都算）。 */
    private val BUILD_PROGRAMS = setOf("gradlew", "mvnw", "gradle", "mvn", "npm")

    /**
     * 构建产物的已知落点。
     *
     * 不遍历整棵 build/：那里 99% 是中间产物（classes、tmp、kotlin 编译缓存），
     * 真正会被交付的只有这几个目录。
     */
    private val OUTPUT_DIRS = listOf(
        "build/libs",
        "build/distributions",
        "build/outputs",
        "build/publications",
        "build/bundle",
        "target",
        "dist",
        "out",
    )

    private val ARCHIVE_EXTENSIONS = listOf(".jar", ".zip", ".war", ".aar", ".apk", ".jpi")

    /** 最多报几个产物：再多也只是一份清单，模型关心的是「打出来的那个」。 */
    private const val MAX_ARTIFACTS = 6

    /** 多模块扫描上限：常规仓库远达不到，只是防病态目录树。 */
    private const val MODULE_SCAN_LIMIT = 20

    /** 读条目数的体积上限：再大的包读一遍中心目录也不便宜，而这时的收益只剩一个数字。 */
    private const val MAX_ARCHIVE_BYTES = 200L * 1024 * 1024

    /** mtime 与命令启动时间的容差：文件系统时间精度通常只到秒。 */
    private const val CLOCK_SKEW_MS = 2_000L
}