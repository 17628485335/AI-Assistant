package com.example.ide.agent

import com.example.core.agent.DispatchPolicy
import com.example.core.agent.TaskShapePolicy
import com.example.ide.context.TurnContextBuilder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

/**
 * 取数环节：把发送现场的原始值折算成 [com.example.core.agent.TaskShape]。
 *
 * 判据在 core（`TaskShapePolicy`），这里只钉住「取数没取错」：
 * 当前文件、多段选区、@ 引用里的目录，各自都要落到正确的字段上。
 */
class DispatchSignalsTest {

    private val base: Path = Files.createTempDirectory("dispatch-signals").toRealPath()

    private fun snapshot(
        active: String?,
        selections: List<TurnContextBuilder.Selection> = emptyList(),
    ): TurnContextBuilder.EditorSnapshot = TurnContextBuilder.EditorSnapshot(
        activeFile = active?.substringAfterLast('/'),
        activeAbsolutePath = active,
        cursorLine = null,
        diagnostics = emptyList(),
        selections = selections,
    )

    @Test
    fun `active file becomes the only entry and the request stays verbatim`() {
        val shape = DispatchSignals.shape(
            request = "这个类有什么 bug",
            mentionedFiles = emptyList(),
            editor = snapshot("$base/src/main/java/demo/AuthController.java"),
            basePath = base.toString(),
        )

        assertEquals(listOf("src/main/java/demo/AuthController.java"), shape.entryFiles)
        assertEquals(0, shape.selectedRanges)
        assertEquals(0, shape.mentionedDirectories)
        assertEquals(DispatchPolicy.FORBIDDEN, TaskShapePolicy.decide(shape))
    }

    @Test
    fun `mentioned directory is counted as a directory not as an entry`() {
        Files.createDirectories(base.resolve("core/agent"))

        val shape = DispatchSignals.shape(
            request = "看看这个目录",
            mentionedFiles = listOf("core/agent"),
            editor = null,
            basePath = base.toString(),
        )

        assertEquals(1, shape.mentionedDirectories)
        assertTrue(shape.entryFiles.isEmpty())
        // 引用了目录：范围天然是宽的，允许派。
        assertEquals(DispatchPolicy.ALLOWED, TaskShapePolicy.decide(shape))
    }

    @Test
    fun `multi selection files are entries and their count is kept`() {
        val first = TurnContextBuilder.Selection(1, 2, "java", "a", "src/A.java")
        val second = TurnContextBuilder.Selection(3, 4, "java", "b", "src/B.java")

        val shape = DispatchSignals.shape(
            request = "这两段为什么不一样",
            mentionedFiles = emptyList(),
            editor = snapshot("$base/src/A.java", listOf(first, second)),
            basePath = base.toString(),
        )

        assertEquals(listOf("src/A.java", "src/B.java"), shape.entryFiles)
        assertEquals(2, shape.selectedRanges)
    }

    @Test
    fun `absolute active path is folded back to a project relative one`() {
        val shape = DispatchSignals.shape(
            request = "auth controller 的鉴权分支",
            mentionedFiles = emptyList(),
            editor = snapshot("$base/gmcs-upms/src/main/java/JushuitanAuthController.java"),
            basePath = base.toString(),
        )

        assertEquals(listOf("gmcs-upms/src/main/java/JushuitanAuthController.java"), shape.entryFiles)
    }
}
