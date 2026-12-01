package com.example.ide.tools

import java.nio.file.Files
import java.nio.file.Path

object ToolFiles {
    private val SKIP_DIRS = setOf(
        ".git", ".idea", ".gradle", ".intellijplatform",
        "build", "out", "node_modules", "dist", "target", "coverage",
        ".venv", "venv", "__pycache__", ".tox",
    )

    private val BINARY_EXTENSIONS = setOf(
        // svg 是文本（XML），不列入；其余按扩展名直接判二进制。
        "png", "jpg", "jpeg", "gif", "webp", "ico",
        "zip", "jar", "class", "bin", "dat", "pdf",
        "woff", "woff2", "ttf", "eot",
    )

    /**
     * 路径中任意一段命中构建/依赖目录就跳过。
     * 只比较文件名不够：`demo-api/target/classes/x.properties` 的文件名是 `x.properties`，
     * 但整棵目录都应该排除（里面常有 GBK/ISO-8859-1 编码的构建产物）。
     */
    fun isSkipped(path: Path): Boolean = containsSkippedSegment(path)

    /**
     * 只检查 [root] 之下的路径段，根目录自身不进判断。
     *
     * 用于显式列举：用户点名要看 `.idea` / `.git` 时，被列出的目录本身不该把它自己过滤掉，
     * 否则返回的是「(空目录)」——与实际不符，还会让模型误以为目录是空的。
     * 根目录中「再往下」的构建/依赖子目录仍然跳过。
     */
    fun isSkippedBelow(root: Path, path: Path): Boolean {
        val relative = runCatching { root.relativize(path) }.getOrNull() ?: return isSkipped(path)
        return containsSkippedSegment(relative)
    }

    private fun containsSkippedSegment(path: Path): Boolean {
        for (segment in path) {
            val name = segment.fileName?.toString()?.lowercase() ?: continue
            if (name in SKIP_DIRS) return true
        }
        return false
    }

    fun isProbablyText(path: Path): Boolean {
        if (!Files.isRegularFile(path)) return false
        val name = path.fileName.toString()
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext !in BINARY_EXTENSIONS
    }
}
