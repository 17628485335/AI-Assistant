package com.example.ide.chat

/**
 * 把列表项行首的「标签：」前缀加粗，例如 `- 文件：Foo.kt` → `- **文件**：Foo.kt`。
 *
 * 模型经常输出「文件 / 改动 / 验证」这类固定开头的列表，但不会自己加粗；
 * 这里在交给 Markdown 渲染器前做一次确定性处理，历史消息也能生效，
 * 不依赖模型是否遵守提示词。
 *
 * 规则保持保守：
 * - 只处理行首（可带列表标记 `-`、`*`、`+`、`1.`），正文中间的「文件：」不动；
 * - 只加粗 [LABELS] 里的词，避免误伤普通句子；
 * - 已经写成 `**文件**：` 的行会被正则跳过，不会重复加粗；
 * - ``` 围栏里的代码一律不动。
 *
 * 加粗标记取自 [ChatInline]：它只管「在哪里插标记」，不关心标记长什么样。
 */
object MarkdownLabelBolder {

    /** 需要加粗的行首标签；新增标签只改这一处即可。 */
    private val LABELS = listOf(
        "文件", "改动", "同时", "验证",
        "原因", "方案", "结论", "说明",
        "影响", "风险", "注意", "建议",
    )

    private val LABEL_PREFIX = Regex(
        "^((?:\\s*(?:[-*+]|\\d+[.)])\\s+)?)(" + LABELS.joinToString("|") + ")([：:])",
    )

    fun reduce(text: String): String {
        if (LABELS.none { text.contains(it) }) return text
        return try {
            transform(text)
        } catch (_: Exception) {
            text
        }
    }

    private fun transform(text: String): String {
        val lines = text.split('\n')
        var inFence = false
        return lines.joinToString("\n") { line ->
            if (line.trimStart().startsWith(ChatInline.FENCE)) {
                inFence = !inFence
                line
            } else if (inFence) {
                line
            } else {
                boldLabel(line)
            }
        }
    }

    private fun boldLabel(line: String): String {
        val match = LABEL_PREFIX.find(line) ?: return line
        val marker = match.groupValues[1]
        val label = match.groupValues[2]
        val colon = match.groupValues[3]
        val rest = line.substring(match.range.last + 1)
        val mark = ChatInline.BOLD
        return "$marker$mark$label$mark$colon$rest"
    }
}
