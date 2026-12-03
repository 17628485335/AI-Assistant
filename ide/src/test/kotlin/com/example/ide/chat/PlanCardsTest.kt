package com.example.ide.chat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 消息流里的计划卡（`todo_write`）取舍。
 *
 * 一份计划只在它刚写出来的那一轮露一次面：后续轮次的 `todo_write` 只是进度更新，
 * 全都留下就是同一份清单在对话里反复叠。计划走完后，新任务要能重新出一张。
 */
class PlanCardsTest {

    private fun plan(vararg lines: String): UiItem.Tool =
        UiItem.Tool(
            name = TODO_WRITE_TOOL,
            arguments = """{"items":"${lines.joinToString("\\n")}"}""",
        ).apply { ok = true }

    private fun keptPlanCards(items: List<UiItem>): List<UiItem.Tool> =
        keepPlanCards(items).filterIsInstance<UiItem.Tool>().filter { it.name == TODO_WRITE_TOOL }

    @Test
    fun `同一份计划只在写出来的那一轮留一张卡`() {
        val first = plan("[ ] 读代码", "[ ] 改代码")
        val progress = plan("[x] 读代码", "[~] 改代码")
        val items = listOf(
            UiItem.User("改一下这个功能"),
            first,
            UiItem.Tool("ask_user", """{"question":"按这个计划执行吗？"}"""),
            UiItem.User("开始执行"),
            progress,
        )

        val kept = keptPlanCards(items)

        assertEquals(1, kept.size, "进度更新不该再贴一张计划卡")
        assertTrue(kept.single() === first, "留下的应当是刚写出来的那一份")
    }

    @Test
    fun `计划走完后新任务重新出卡`() {
        val first = plan("[ ] 读代码", "[ ] 改代码")
        val finished = plan("[x] 读代码", "[x] 改代码")
        val next = plan("[ ] 换个模块")
        val items = listOf(
            UiItem.User("改一下这个功能"),
            first,
            UiItem.User("开始执行"),
            finished,
            UiItem.User("再改另一个地方"),
            next,
        )

        val kept = keptPlanCards(items)

        assertEquals(2, kept.size, "计划已经收尾，下一个任务应当重新出卡")
        assertTrue(kept[0] === first)
        assertTrue(kept[1] === next)
    }

    @Test
    fun `写失败的计划不占这一轮的名额`() {
        val failed = plan("[ ] 读代码").apply { ok = false }
        val retried = plan("[ ] 读代码", "[ ] 改代码")
        val items = listOf(
            UiItem.User("改一下这个功能"),
            failed,
            retried,
        )

        val kept = keptPlanCards(items)

        assertEquals(1, kept.size)
        assertFalse(kept.contains(failed), "失败的那次没有落地，不该画成计划")
        assertTrue(kept.single() === retried)
    }

    @Test
    fun `还在执行的计划先按已写出算`() {
        // ToolCallStarted 到 ToolExecuted 之间 ok 为 null：卡片不能等结果回来才出现。
        val running = plan("[ ] 读代码").apply { ok = null }
        val items = listOf(UiItem.User("改一下这个功能"), running)

        assertEquals(listOf(running), keptPlanCards(items))
    }

    @Test
    fun `回答 ask_user 后这一轮的计划卡收起`() {
        val card = plan("[ ] 读代码")
        val ask = UiItem.Tool("ask_user", """{"question":"按这个计划执行吗？"}""")
        val items = listOf(
            UiItem.User("改一下这个功能"),
            card,
            ask,
            UiItem.User("开始执行", answering = true),
        )

        ask.answer = "开始执行"
        collapseRoundPlans(items, ask)

        assertEquals(false, card.planExpanded, "计划已经交到用户手里，静态卡该收成一行")
    }

    @Test
    fun `计划卡不进过程折叠组`() {
        val card = plan("[ ] 读代码")
        val items = listOf(
            UiItem.User("改一下这个功能"),
            UiItem.Tool("read_file", """{"path":"A.kt"}""", round = 1, callId = "call_1"),
            card,
        )

        val units = buildRenderUnits(items, streaming = false)

        assertTrue(
            units.any { it is RenderUnit.Single && it.item === card },
            "折进过程组会让用户看不到要确认的清单",
        )
    }
}
