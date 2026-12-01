package com.example.ide.tools

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/**
 * `read_file` 的单行 range：自动扩成前后各 40 行的上下文窗口。
 *
 * 回归的是实测里的一次白跑：`range="500"` 只回了那一行（136 字符），尾部还提示
 * 「继续读 501-575」，模型只能再发一次 read_file 才看到上下文。
 */
class ToolTextRangeTest {

    @TempDir
    lateinit var dir: Path

    // 末尾不留换行：readText(...).lines() 会把行尾的空串也算一行，
    // 行号断言就会被这个尾行带偏一格。
    private fun numberedFile(name: String, lines: Int): Path =
        dir.resolve(name).also { path ->
            Files.writeString(path, (1..lines).joinToString("\n") { "line $it" })
        }

    @Test
    fun `single line range expands to a context window`() {
        val target = numberedFile("Big.java", 600)

        val text = ToolText.readFileRange(target, "500")

        // 请求行前后各 40 行：一个方法或测试用例通常就在这个范围内。
        assertTrue(text.startsWith("Lines 460-540 of 600"), text)
        assertTrue(text.contains("已扩展到第 460 行起的上下文窗口"), text)
        assertTrue(text.contains("line 460"), text)
        assertTrue(text.contains("line 540"), text)
    }

    @Test
    fun `single line range near the head is clamped`() {
        val target = numberedFile("Small.java", 30)

        val text = ToolText.readFileRange(target, "3")

        assertTrue(text.startsWith("Lines 1-30 of 30"), text)
    }

    @Test
    fun `explicit range is returned as requested`() {
        val target = numberedFile("Mid.java", 600)

        val text = ToolText.readFileRange(target, "100-120")

        assertTrue(text.startsWith("Lines 100-120 of 600"), text)
        // 显式范围是模型的明确意图，不该被扩窗改写。
        assertFalse(text.contains("已扩展到"), text)
    }

    /**
     * 正文每行带 `L<行号>: ` 前缀。
     *
     * 回归的是实测里的重复取证：回复要求引用写成 `路径:行号`，而整份读只有头部有个
     * 「Lines 100-120」范围，模型只能再搜一次才拿到具体行号（333 会话最后三轮全是这个）。
     * 前缀还要计入字符预算，否则加行号会把尾部的 range 提示挤掉。
     */
    @Test
    fun `body lines carry their line numbers`() {
        val target = numberedFile("Numbered.java", 600)

        val text = ToolText.readFileRange(target, "100-120")

        assertTrue(text.contains("\nL100: line 100\n"), text)
        assertTrue(text.contains("\nL120: line 120"), text)
    }

    @Test
    fun `tail hint survives the line number prefixes`() {
        val target = numberedFile("Long.java", 900)

        val text = ToolText.readFileRange(target, null)

        assertTrue(text.length <= ToolText.DEFAULT_MAX_CHARS, "超了单条上限：${text.length}")
        assertTrue(text.contains("未读，若结论依赖这部分必须继续读取"), text.takeLast(400))
    }

    /**
     * 行号前缀必须能剥回来：模型会把 read_file 的整段输出直接当 old_text/new_text 用，
     * 不剥就会「未找到 old_text」白跑一轮，或直接把 `L12: ` 写进源码。
     */
    @Test
    fun `line number prefixes are stripped from copied blocks`() {
        val copied = "L12: class A {\nL13:     fun b() = 1\nL14: }"

        assertEquals("class A {\n    fun b() = 1\n}", ToolText.stripLineNumbers(copied))
        // 不成「递增整块」的普通代码不能被误伤。
        assertNull(ToolText.stripLineNumbers("class A {\n    val x = 1\n}"))
        assertNull(ToolText.stripLineNumbers("L1: only one line", minLines = 2))
    }
}
