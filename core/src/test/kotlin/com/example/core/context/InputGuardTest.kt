package com.example.core.context

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class InputGuardTest {

    @Test
    fun `bare ordinal is ambiguous`() {
        assertTrue(InputGuard.isAmbiguous("1)"))
        assertTrue(InputGuard.isAmbiguous("2."))
        assertTrue(InputGuard.isAmbiguous("(3)"))
        assertTrue(InputGuard.isAmbiguous("1、"))
        assertTrue(InputGuard.isAmbiguous("A)"))
        assertTrue(InputGuard.isAmbiguous("第一项"))
        assertTrue(InputGuard.isAmbiguous("选2"))
    }

    @Test
    fun `punctuation only is ambiguous`() {
        assertTrue(InputGuard.isAmbiguous("?"))
        assertTrue(InputGuard.isAmbiguous("？"))
        assertTrue(InputGuard.isAmbiguous("..."))
        assertTrue(InputGuard.isAmbiguous("。。。"))
    }

    @Test
    fun `continuation word is ambiguous`() {
        assertTrue(InputGuard.isAmbiguous("继续"))
        assertTrue(InputGuard.isAmbiguous("Go On"))
        assertTrue(InputGuard.isAmbiguous("重试"))
    }

    @Test
    fun `real request is not ambiguous`() {
        assertFalse(InputGuard.isAmbiguous("排查一下模块结构"))
        assertFalse(InputGuard.isAmbiguous("把 SingletonShowcase 的警告修掉"))
        assertFalse(InputGuard.isAmbiguous("1. 需要把 demo-api 加入模块"))
        assertFalse(InputGuard.isAmbiguous("继续实现 InputGuard 的单元测试"))
        assertFalse(InputGuard.isAmbiguous(""))
    }

    @Test
    fun `note quotes input and demands intent first`() {
        val note = InputGuard.noteIfAmbiguous("1)")
        assertNotNull(note)
        val text = note!!
        assertTrue(text.startsWith(InputGuard.NOTE_OPEN))
        assertTrue(text.endsWith(InputGuard.NOTE_CLOSE))
        assertTrue(text.contains("`1)`"))
        assertTrue(text.contains("空文本 + 工具调用"))
    }

    @Test
    fun `no note for clear request`() {
        assertNull(InputGuard.noteIfAmbiguous("解释一下 ReActAgent 的循环退出条件"))
    }

    @Test
    fun `plan resume note carries original plan and forbids rewriting`() {
        val plan = "[x] 读 information_schema\n[~] profiler.py 建 Table\n[ ] 跑测试"
        val note = InputGuard.noteForPlanResume(plan)
        assertTrue(note.startsWith(InputGuard.NOTE_OPEN))
        assertTrue(note.endsWith(InputGuard.NOTE_CLOSE))
        assertTrue(note.contains(plan))
        assertTrue(note.contains("不是新任务"))
        assertTrue(note.contains("不要重新规划"))
    }
}
