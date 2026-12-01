package com.example.ide.chat

/**
 * 把「整行只有一段加粗」的段落升级为三级标题。
 *
 * 模型几乎不会主动写 `###`：小节名通常写成 `**第一层：静态 SystemMessage**`。
 * 在 Jewel 里那只是一个普通段落，拿到的是和正文一样的块间距，
 * 于是「小节名」与「列表」在视觉上同级，长回复的层级直接塌成一整片。
 * 这里在渲染前做一次保守升级，让 [ChatComposePanel] 里为 H3 配的上下 padding 真正生效。
 *
 * 规则保持保守（标记字符统一取自 [ChatInline]，改语法不用逐处找）：
 * - 整行（去掉首尾空白）以 `**` 开头、以 `**` 结尾；
 * - 中间不再出现 `**`（`**A**：**B**` 这类多段加粗是行文强调，不是小节名）；
 * - 去掉标记后的长度不超过 [MAX_TITLE_CHARS]（超长的大段加粗是强调句）；
 * - ``` 围栏里的内容、已是 `#` 标题的行、列表项/引用变体一律不动；
 * - 升级后去掉外层 `**`：H3 样式本身已带字重，再叠一层加粗没有收益。
 */
object MarkdownSectionTitles {

    /** 小节名的字数上限；超过它基本是一整句加粗的强调文字。 */
    private const val MAX_TITLE_CHARS = 48

    fun reduce(text: String): String {
        if (!text.contains(ChatInline.BOLD)) return text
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
            val trimmed = line.trim()
            when {
                trimmed.startsWith(ChatInline.FENCE) -> {
                    inFence = !inFence
                    line
                }
                inFence -> line
                else -> {
                    val title = titleOf(trimmed) ?: return@joinToString line
                    val indent = line.takeWhile { it == ' ' || it == '\t' }
                    "$indent### $title"
                }
            }
        }
    }

    /** 返回可升级成标题的正文（已去掉外层 `**`）；不该升级时返回 null。 */
    private fun titleOf(trimmed: String): String? {
        val mark = ChatInline.BOLD
        // `**x**` 至少比一对标记多一个字。
        if (trimmed.length < mark.length * 2 + 1) return null
        if (!trimmed.startsWith(mark) || !trimmed.endsWith(mark)) return null
        if (trimmed.startsWith("#")) return null
        val inner = trimmed.substring(mark.length, trimmed.length - mark.length)
        if (inner.isBlank()) return null
        if (inner.contains(mark)) return null
        if (inner.length > MAX_TITLE_CHARS) return null
        // 行内自带块级标记时说明它仍属于上一层的结构，不参与升级。
        val head = inner.trimStart()
        if (head.startsWith("- ") || head.startsWith("* ") || head.startsWith("> ")) return null
        return inner.trim()
    }
}
