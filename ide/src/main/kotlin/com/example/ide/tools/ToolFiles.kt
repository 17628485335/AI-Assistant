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
        "png", "jpg", "jpeg", "gif", "webp", "ico", "svg",
        "zip", "jar", "class", "bin", "dat", "pdf",
        "woff", "woff2", "ttf", "eot",
    )

    /**
     * 路径中任意一段命中构建/依赖目录就跳过。
     * 只比较文件名不够：`demo-api/target/classes/x.properties` 的文件名是 `x.properties`，
     * 但整棵目录都应该排除（里面常有 GBK/ISO-8859-1 编码的构建产物）。
     */
    fun isSkipped(path: Path): Boolean {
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
