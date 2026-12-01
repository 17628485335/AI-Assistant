package com.example.ide.context

import com.example.ide.settings.MemoryItem
import com.example.ide.settings.MemorySettings

/**
 * 长期记忆在 `<turn_context>` 里的渲染。
 *
 * 记忆不放进静态 SystemMessage：它可能在对话中途被写入，一旦改动就会让整段 system 前缀失效，
 * 后续每一轮都只能从断点重新命中缓存。放进当轮快照后，记忆只出现在**新增**的那条用户消息里，
 * 旧消息逐字节不变，前缀照常命中；下一轮又以同样的方式带上最新记忆。
 *
 * 关闭开关或列表为空时不产生任何行，字段整段省略。
 */
object LongTermMemory {

    /** 条数与字符双上限：每轮都要发送，记忆不能挤占历史与工具结果的预算。 */
    private const val MAX_ITEMS = 20
    private const val MAX_CHARS = 4000

    /** 当前项目生效的记忆行（`标题：内容`）；未启用或没有记忆时返回空列表。 */
    fun lines(projectBasePath: String?): List<String> {
        val store = MemorySettings.getInstance()
        return if (store.enabled()) render(store.itemsFor(projectBasePath)) else emptyList()
    }

    /** 纯函数版本，便于单独验证：把记忆压成每行一条的列表项。 */
    fun render(items: List<MemoryItem>): List<String> {
        val lines = mutableListOf<String>()
        var used = 0
        for (item in items) {
            if (lines.size >= MAX_ITEMS) break
            val title = item.title.trim()
            // 正文压成一行：跨行会被模型当成多条记忆，也没法控制长度。
            val content = oneLine(item.content)
            if (title.isEmpty() || content.isEmpty()) continue
            val line = "$title：$content"
            val extra = if (lines.isEmpty()) line.length else line.length + 1
            if (used + extra > MAX_CHARS) break
            lines += line
            used += extra
        }
        return lines
    }

    private fun oneLine(text: String): String = text.replace(WHITESPACE, " ").trim()

    private val WHITESPACE = Regex("\\s+")
}
