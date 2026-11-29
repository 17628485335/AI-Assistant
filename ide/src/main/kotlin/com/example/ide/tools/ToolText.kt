package com.example.ide.tools

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.nio.file.Path

object ToolText {
    const val DEFAULT_MAX_CHARS = 20_000
    const val MAX_FILE_BYTES = 2L * 1024 * 1024

    fun truncate(text: String, maxChars: Int = DEFAULT_MAX_CHARS): String =
        if (text.length <= maxChars) {
            text
        } else {
            text.take(maxChars) + "\n...[已截断 ${text.length - maxChars} 字符]"
        }

    fun readFile(path: Path): String {
        if (Files.size(path) > MAX_FILE_BYTES) {
            return "[文件过大，已跳过: $path]"
        }
        return String(Files.readAllBytes(path), UTF_8)
    }

    fun readLines(path: Path): List<String> {
        if (Files.size(path) > MAX_FILE_BYTES) return emptyList()
        return Files.readAllLines(path, UTF_8)
    }
}
