package com.example.ide.chat

import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 行内标记的扫描与渲染。
 *
 * 过程说明是流式文本：未闭合的标记、被代码包住的星号、围栏里的块级代码都会不断出现，
 * 这里把每种边界钉死——猜错一次，用户就会看到半截标记来回跳。
 */
class ChatInlineTest {

    private val styles = mapOf(
        ChatInline.Kind.CODE to SpanStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
        ChatInline.Kind.BOLD to SpanStyle(fontWeight = FontWeight.Bold),
    )

    @Test
    fun `scans inline code and bold in order`() {
        val marks = ChatInline.scan("**粗** 与 `code`")

        assertEquals(listOf(ChatInline.Kind.BOLD, ChatInline.Kind.CODE), marks.map { it.kind })
        assertEquals("粗", "**粗** 与 `code`".substring(marks[0].start, marks[0].end))
        assertEquals("code", "**粗** 与 `code`".substring(marks[1].start, marks[1].end))
    }

    @Test
    fun `keeps markers of unclosed bold as plain text`() {
        // 流式输出到一半：`**` 只有开头，不能猜边界把后半句吞进粗体。
        assertTrue(ChatInline.scan("**还没写完").isEmpty())
        assertEquals("**还没写完", ChatInline.annotate("**还没写完", styles).text)
    }

    @Test
    fun `keeps empty emphasis as plain text`() {
        // `****` 是四颗星而不是空粗体：吞掉它等于凭空删掉用户看得见的字符。
        assertTrue(ChatInline.scan("****").isEmpty())
        assertEquals("****", ChatInline.annotate("****", styles).text)
    }

    @Test
    fun `does not treat stars inside code as marks`() {
        val marks = ChatInline.scan("`a ** b`")

        assertEquals(listOf(ChatInline.Kind.CODE), marks.map { it.kind })
        assertEquals("a ** b", "`a ** b`".substring(marks[0].start, marks[0].end))
    }

    @Test
    fun `skips fenced blocks and keeps scanning after them`() {
        val text = "```\n**块内**\n```\n**块外**"
        val marks = ChatInline.scan(text)

        // 围栏内的星号属于代码内容；围栏之后的标记仍要生效。
        assertEquals(1, marks.size)
        assertEquals(ChatInline.Kind.BOLD, marks[0].kind)
        assertEquals("块外", text.substring(marks[0].start, marks[0].end))
    }

    @Test
    fun `renders code nested inside bold`() {
        val rendered = ChatInline.annotate("**a `b` c**", styles)

        // 标记全部剥掉；两层样式各占一段（外层粗体 + 内层代码）。
        assertEquals("a b c", rendered.text)
        assertEquals(2, rendered.spanStyles.size)
    }

    @Test
    fun `keeps marks whose style is not provided`() {
        // 没给样式的语法原样保留：宁可露字符，也不静默吞内容。
        val onlyCode = mapOf(ChatInline.Kind.CODE to SpanStyle())
        val rendered = ChatInline.annotate("**a** 与 `b`", onlyCode)

        assertEquals("**a** 与 b", rendered.text)
    }
}
