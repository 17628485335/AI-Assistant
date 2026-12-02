package com.example.ide.chat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * 气泡上的图片文件块落地成文件时的命名。
 *
 * 点名要开的是原图：名字写错轻则标签栏一串乱码，重则 IDE 认不出格式、把图片当二进制打开。
 * 这里把「保留原名」「补扩展名」「去掉非法字符」三条钉死。
 */
class ImageAttachmentTest {

    private val png = "data:image/png;base64,iVBORw0KGgo="
    private val jpeg = "data:image/jpeg;base64,/9j/4AAQ"

    @Test
    fun `keeps the plain file name`() {
        // 常见情况：什么都不用改，标签页上的名字就是用户看到的那个。
        assertEquals("截图 1.png", imageFileName("截图 1.png", png))
    }

    @Test
    fun `keeps only the last path segment`() {
        // 名字可能一路带着目录（历史数据、别处粘贴进来），落盘只能取最后的文件名。
        assertEquals("c.png", imageFileName("a/b/c.png", png))
        assertEquals("c.png", imageFileName("""a\b\c.png""", png))
    }

    @Test
    fun `appends extension from the mime type when missing`() {
        // 旧会话按序号兜底命名时没有扩展名；补一个，IDE 才会交给图片查看器。
        assertEquals("图片 1.png", imageFileName("图片 1", png))
        assertEquals("图片 2.jpg", imageFileName("图片 2", jpeg))
    }

    @Test
    fun `replaces characters a file name cannot hold`() {
        assertEquals("a_b_c_.png", imageFileName("""a:b*c?.png""", png))
    }

    @Test
    fun `falls back to a generic name for a blank label`() {
        assertEquals("image.png", imageFileName("   ", png))
    }
}
