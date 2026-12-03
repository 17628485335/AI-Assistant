package com.example.ide.tools

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 计划条目解析的两个口径：工具结果要限长（逐轮重发），界面展示要完整。
 *
 * 为什么必须单测：截断不会报错，只会让用户看到半句话；plan 模式的计划卡走的正是
 * 这份解析，而实测一份 8 条的计划里有 5 条超过 120 字。
 */
class TodoWriteItemsTest {

    @Test
    fun `context parsing truncates long items`() {
        val long = "核查 " + "很长的说明".repeat(30)
        val item = TodoWriteTool.itemsOf("[ ] $long").single()

        assertEquals(TodoWriteTool.MAX_ITEM_CHARS, item.text.length)
        assertTrue(item.text.length < long.length)
    }

    @Test
    fun `display parsing keeps the full item`() {
        val long = "核查 " + "很长的说明".repeat(30)
        val item = TodoWriteTool.itemsOf("[ ] $long", maxItemChars = Int.MAX_VALUE).single()

        assertEquals(TodoWriteTool.State.PENDING, item.state)
        assertEquals(long, item.text)
    }

    @Test
    fun `display parsing still reads every marker`() {
        val items = TodoWriteTool.itemsOf(
            "[x] 已完成\n[~] 进行中\n[ ] 待办\n[-] 已取消",
            maxItemChars = Int.MAX_VALUE,
        )

        assertEquals(
            listOf(
                TodoWriteTool.State.DONE,
                TodoWriteTool.State.ACTIVE,
                TodoWriteTool.State.PENDING,
                TodoWriteTool.State.CANCELLED,
            ),
            items.map { it.state },
        )
    }
}
