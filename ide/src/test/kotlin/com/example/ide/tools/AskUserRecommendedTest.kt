package com.example.ide.tools

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * `recommended` 参数解析：序号与选项原文都要落到同一个下标。
 *
 * 为什么要单测：这个字段只影响一枚徽标，标错位置不会有任何报错，
 * 用户只会看到一个「模型乱推荐」的界面；认不出时必须退回「没有推荐」。
 */
class AskUserRecommendedTest {

    private val options = AskUserTool.optionsOf("开始执行|先调整计划|先不动")

    @Test
    fun `keeps option text clean and reports recommendation separately`() {
        val output = AskUserTool().handle(
            mapOf("question" to "按这个计划执行吗？", "options" to "开始执行|先调整计划", "recommended" to "2"),
        )

        val text = output.text
        assertTrue(text.contains("2) 先调整计划（推荐）"), "推荐项要标在给模型看的那一份里：$text")
        assertFalse(text.contains("1) 开始执行（推荐）"))
        assertTrue(output.stop)
    }

    @Test
    fun `accepts index, quoted index, option text and trailing punctuation`() {
        assertEquals(1, AskUserTool.recommendedIndexOf(options, "2"))
        assertEquals(1, AskUserTool.recommendedIndexOf(options, " 2) "))
        assertEquals(1, AskUserTool.recommendedIndexOf(options, "2。"))
        assertEquals(1, AskUserTool.recommendedIndexOf(options, "先调整计划"))
        // gson 把 JSON 数字解成 Double，也要认。
        assertEquals(1, AskUserTool.recommendedIndexOf(options, 2.0))
    }

    @Test
    fun `unknown or out of range recommendation means none`() {
        assertEquals(-1, AskUserTool.recommendedIndexOf(options, null))
        assertEquals(-1, AskUserTool.recommendedIndexOf(options, ""))
        assertEquals(-1, AskUserTool.recommendedIndexOf(options, "0"))
        assertEquals(-1, AskUserTool.recommendedIndexOf(options, "9"))
        assertEquals(-1, AskUserTool.recommendedIndexOf(options, 1.5))
        assertEquals(-1, AskUserTool.recommendedIndexOf(options, "随便"))
        assertEquals(-1, AskUserTool.recommendedIndexOf(emptyList(), "1"))
    }
}
