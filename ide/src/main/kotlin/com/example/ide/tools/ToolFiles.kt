package com.example.ide.tools

import java.nio.file.Files
import java.nio.file.Path

object ToolFiles {
    private val SKIP_DIRS = setOf(
        ".git", ".idea", ".gradle", ".intellijPlatform",
        "build", "out", "node_modules", "dist",
    )

    private val BINARY_EXTENSIONS = setOf(
        "png", "jpg", "jpeg", "gif", "webp", "ico", "svg",
        "zip", "jar", "class", "bin", "dat", "pdf",
        "woff", "woff2", "ttf", "eot",
    )

    fun isSkipped(path: Path): Boolean =
        (path.fileName?.toString() ?: "") in SKIP_DIRS

    fun isProbablyText(path: Path): Boolean {
        if (!Files.isRegularFile(path)) return false
        val name = path.fileName.toString()
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext !in BINARY_EXTENSIONS
    }
}
