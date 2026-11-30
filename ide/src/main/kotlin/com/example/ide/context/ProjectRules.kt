package com.example.ide.context

import com.intellij.openapi.project.Project
import java.io.File

/**
 * 读取项目根目录的「规则文件」，作为团队约定的补充注入系统提示词。
 *
 * 支持主流 AI 编码工具的约定文件名，命中多个时按顺序拼接；总长度限制在 [MAX_CHARS]，
 * 避免把整份文档塞进 system 前缀（内容稳定时不影响前缀缓存）。
 */
object ProjectRules {

    private val FILE_NAMES = listOf(
        "AGENTS.md",
        "CLAUDE.md",
        ".cursorrules",
        ".github/copilot-instructions.md",
    )

    private const val MAX_CHARS = 4_000

    fun load(project: Project?): String? {
        val basePath = project?.basePath ?: return null
        val root = File(basePath)
        if (!root.isDirectory) return null

        val sections = ArrayList<String>()
        var budget = MAX_CHARS
        for (name in FILE_NAMES) {
            if (budget <= 0) break
            val file = File(root, name)
            if (!file.isFile) continue
            val text = runCatching { file.readText() }.getOrNull()?.trim().orEmpty()
            if (text.isEmpty()) continue
            val clipped = if (text.length > budget) text.take(budget) + "\n... [已截断]" else text
            budget -= clipped.length
            sections += "<!-- $name -->\n$clipped"
        }
        return sections.takeIf { it.isNotEmpty() }?.joinToString("\n\n")
    }
}
