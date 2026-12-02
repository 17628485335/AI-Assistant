package com.example.ide.chat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 消息列（LazyColumn）的单元 key 唯一性。
 *
 * LazyColumn 对同一个 key 出现两次是硬失败：抛 IllegalArgumentException 后整列都量不出来，
 * 面板直接空白（没有报错弹窗，只能去 idea.log 里找）。这类碰撞编译期发现不了，
 * 所以把「一轮 = 提问气泡 + 过程折叠组 + 最终回复」这条最常见的形状钉住。
 */
class RenderUnitKeysTest {

    /** 一轮完整的过程：提问、思考、工具调用、最终回复。 */
    private fun completedRound() = listOf(
        UiItem.User("看看这个类为什么报错"),
        UiItem.Thinking("先确认调用方", round = 1),
        UiItem.Tool("read_file", """{"path":"A.kt"}""", round = 1, callId = "call_1"),
        UiItem.Assistant("原因是……"),
    )

    @Test
    fun `units never share a key within one round`() {
        val units = buildRenderUnits(completedRound(), streaming = false)

        // 提问气泡与它的过程组必然同时可见：两者曾经都以这条提问自身当 key。
        assertTrue(units.any { it is RenderUnit.Single && it.item is UiItem.User })
        assertTrue(units.any { it is RenderUnit.Process })

        val keys = units.map { it.key }
        assertEquals(
            keys.size,
            keys.distinct().size,
            "同一列里出现重复 key，LazyColumn 会整列渲染失败：$keys",
        )
    }

    @Test
    fun `keys are stable across rebuilds`() {
        val items = completedRound()

        val first = buildRenderUnits(items, streaming = false).map { it.key }
        val second = buildRenderUnits(items, streaming = false).map { it.key }

        // key 必须只由条目对象决定：每次重组都换 key 等于每次都整列重建，Markdown 也会重解析。
        assertEquals(first, second)
    }

    @Test
    fun `streaming round stays flat`() {
        // 生成过程中不折叠：过程条目各自成单元，实时可见。
        val units = buildRenderUnits(completedRound(), streaming = true)

        assertTrue(units.none { it is RenderUnit.Process })
        assertEquals(units.size, units.map { it.key }.distinct().size)
    }
}
