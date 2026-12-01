package com.example.ide.tools

import com.example.core.tool.ToolFileChange
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/**
 * 写工具的前后快照：子代理的改动靠它回到主对话的 diff 卡片。
 *
 * 这里只测「快照怎么算」，不测怎么套到工具上——那一步要 Project；
 * 而新建 / 删除 / 空操作这些判定，才是会让变更列表悄悄多记或少记一行的地方。
 */
class FileChangeWatchTest {

    @TempDir
    lateinit var dir: Path

    private fun file(name: String, body: String): String =
        dir.resolve(name).also { Files.writeString(it, body) }.toString()

    @Test
    fun `modification carries both sides`() {
        val path = file("A.kt", "b\n")

        assertEquals(listOf(ToolFileChange(path, "a\n", "b\n")), snapshotOf(mapOf(path to "a\n")))
    }

    @Test
    fun `new file has no before side`() {
        val path = file("B.kt", "hello\n")

        assertEquals(listOf(ToolFileChange(path, null, "hello\n")), snapshotOf(mapOf(path to null)))
    }

    @Test
    fun `deleted file has no after side`() {
        val path = dir.resolve("Gone.kt").toString()

        assertEquals(listOf(ToolFileChange(path, "old\n", null)), snapshotOf(mapOf(path to "old\n")))
    }

    @Test
    fun `unchanged and still-missing files are not changes`() {
        val same = file("Same.kt", "x\n")
        val missing = dir.resolve("Nope.kt").toString()

        // 写工具「跑了但什么也没改」是常见情况：记进来会让「本轮变更」多出一张空卡片。
        assertTrue(snapshotOf(mapOf(same to "x\n", missing to null)).isEmpty())
    }

    @Test
    fun `throwaway probes never reach the change list`() {
        // 不必落在真实临时目录：只看路径与文件名这几条规则本身。
        assertTrue(isThrowawayProbe("/p/Probe.kt"))
        assertTrue(isThrowawayProbe("/p/probe/Scratch.kt"))
        assertFalse(isThrowawayProbe("/p/problemSolver/ProblemSolver.kt"), "正常类名不该被当成探针")
    }
}
