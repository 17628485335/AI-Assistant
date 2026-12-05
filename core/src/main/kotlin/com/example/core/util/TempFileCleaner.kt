package com.example.core.util

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/**
 * 按最后修改时间删除过期临时文件的纯文件逻辑。
 *
 * 根目录、保留期、活跃文件白名单由调用方决定；这里只负责扫描和删除，
 * 方便在没有 IDE 平台的 core 模块里单测。
 */
object TempFileCleaner {

    data class Result(
        val scanned: Int = 0,
        val deleted: Int = 0,
        val skipped: Int = 0,
        val failed: Int = 0,
    ) {
        operator fun plus(other: Result): Result = Result(
            scanned = scanned + other.scanned,
            deleted = deleted + other.deleted,
            skipped = skipped + other.skipped,
            failed = failed + other.failed,
        )
    }

    /**
     * 删除 [root] 下最后修改时间不晚于 [retainedUntil] 的普通文件。
     *
     * [protected] 中的路径（通常是仍在使用的进程日志）即使过期也跳过。
     * 不删除目录本身：调用方依赖工具输出目录始终存在，删除目录会让溢出结果的路径失效。
     */
    fun deleteExpired(
        root: Path,
        retainedUntil: Long,
        nameMatches: (String) -> Boolean = { true },
        protected: Set<Path> = emptySet(),
        maxDepth: Int = Int.MAX_VALUE,
    ): Result {
        if (!Files.isDirectory(root, NOFOLLOW_LINKS)) return Result()
        val protectedPaths = protected.map { it.toAbsolutePath().normalize() }.toSet()
        var result = Result()
        runCatching {
            Files.walk(root, maxDepth).use { paths ->
                paths.forEach { path ->
                    val file = path.toAbsolutePath().normalize()
                    if (!Files.isRegularFile(file, NOFOLLOW_LINKS) || !nameMatches(file.fileName.toString())) {
                        return@forEach
                    }
                    result = result.copy(scanned = result.scanned + 1)
                    if (file in protectedPaths || lastModified(file) > retainedUntil) {
                        result = result.copy(skipped = result.skipped + 1)
                        return@forEach
                    }
                    runCatching { Files.deleteIfExists(file) }.fold(
                        onSuccess = { removed ->
                            result = if (removed) {
                                result.copy(deleted = result.deleted + 1)
                            } else {
                                // 扫描后被其他线程/进程删除：不需要报错。
                                result.copy(skipped = result.skipped + 1)
                            }
                        },
                        onFailure = {
                            result = result.copy(failed = result.failed + 1)
                        },
                    )
                }
            }
        }.onFailure {
            result = result.copy(failed = result.failed + 1)
        }
        return result
    }

    private fun lastModified(file: Path): Long =
        runCatching { Files.getLastModifiedTime(file).toMillis() }.getOrDefault(Long.MAX_VALUE)
}
