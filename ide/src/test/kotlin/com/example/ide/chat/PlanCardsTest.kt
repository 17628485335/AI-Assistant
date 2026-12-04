package com.example.ide.chat

import com.example.ide.tools.TodoWriteTool
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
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
    fun `计划卡读取最新进度而不是调用时的入参快照`() {
        val card = plan("[ ] 读代码", "[ ] 改代码")
        assertTrue(todoItemsOf(card).all { it.state == TodoWriteTool.State.PENDING })

        // 后续每次 todo_write / PlanUpdated 只更新保留下来的那张卡。
        card.livePlanItems = "[x] 读代码\n[~] 改代码"
        val updated = todoItemsOf(card)
        assertEquals(TodoWriteTool.State.DONE, updated[0].state)
        assertEquals(TodoWriteTool.State.ACTIVE, updated[1].state)
        assertEquals(listOf("读代码", "改代码"), updated.map { it.text })
    }

    @Test
    fun `入参里的 items 原文能被解析出来`() {
        val card = plan("[x] 读代码")
        assertEquals("[x] 读代码", planItemsArgument(card.arguments))
        assertNull(planItemsArgument("""{"other":"value"}"""))
    }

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

    @Test
    fun `plan 模式补出的计划卡与 craft 同形`() {
        // plan 模式没有 todo_write 调用，计划卡由编排器事件补出（见 planCardOf）：
        // 解析结果必须与 Craft 那张卡读到的完全一致。
        val card = requireNotNull(planCardOf("[x] 读代码\n[~] 改代码", round = 2))

        assertEquals(TODO_WRITE_TOOL, card.name)
        assertEquals(listOf("读代码", "改代码"), todoItemsOf(card).map { it.text })
        assertNull(planCardOf(""), "空计划不该贴出一张空卡")
    }

    @Test
    fun `plan 模式的进度更新同样只留第一张卡`() {
        val first = planCardOf("[ ] 读代码", round = 1)!!
        val progress = planCardOf("[~] 读代码", round = 1)!!
        val items = listOf(
            UiItem.User("重构这个模块"),
            first,
            progress,
        )

        assertEquals(listOf(first), keptPlanCards(items), "进度更新不该再贴一张计划卡")
    }

    @Test
    fun `plan 获批后上一轮的计划卡收起`() {
        val card = planCardOf("[ ] 读代码")!!
        val items = listOf(
            UiItem.User("改一下这个功能"),
            card,
            UiItem.User("开始执行", answering = true),
        )

        collapseApprovedPlans(items)

        assertEquals(false, card.planExpanded, "确认之后静态卡该收成一行，进度交给输入框上方的卡")
    }

    @Test
    fun `下一轮开启后上一轮的计划进度归档成折叠卡`() {
        val first = planCardOf("[ ] 读代码", round = 1)!!
        val progress = planCardOf("[x] 读代码\n[~] 改代码", round = 1)!!
        val items = listOf(
            UiItem.User("重构这个模块"),
            first,
            progress,
            UiItem.Assistant("第一步做完了").apply { isFinal = true },
            UiItem.User("继续"),
        )

        // 与 ChatScreen 同一口径：渲染用 keepPlanCards 过滤后的条目，归档读完整条目流。
        val units = buildRenderUnits(keepPlanCards(items), streaming = false, archiveSource = items)

        val archived = units.filterIsInstance<RenderUnit.RoundProgress>().single()
        assertEquals(listOf("读代码", "改代码"), archived.plan.map { it.text })
        assertEquals(
            TodoWriteTool.State.DONE,
            archived.plan[0].state,
            "归档的是这一轮最后一次写入，不是刚写出来的那一份",
        )
        assertFalse(archived.owner.roundProgressExpanded, "归档卡默认收成一行")
    }

    @Test
    fun `一步都没推进的轮次不归档进度`() {
        // 模型写完计划就弹确认：这时的进度必然是 0/N，而同一份清单已经在该轮的计划卡上。
        val card = planCardOf("[ ] 读代码\n[ ] 改代码", round = 1)!!
        val ask = UiItem.Tool("ask_user", """{"question":"按这个计划执行吗？"}""")
        val items = listOf(
            UiItem.User("重构这个模块"),
            card,
            ask,
            UiItem.User("开始执行", answering = true),
        )
        ask.answer = "开始执行"

        val units = buildRenderUnits(keepPlanCards(items), streaming = false, archiveSource = items)

        assertTrue(
            units.none { it is RenderUnit.RoundProgress },
            "再贴一行「任务进度 · 0/2」只是把计划卡说第二遍",
        )
    }

    @Test
    fun `开工过的计划即使一步没完成也要归档`() {
        // 有一条 ▸ 就算开工：这时「当时做到哪一步」有信息量，不能因为完成数是 0 就丢掉。
        val card = planCardOf("[~] 读代码\n[ ] 改代码", round = 1)!!
        val items = listOf(
            UiItem.User("重构这个模块"),
            card,
            UiItem.Assistant("先读了入口文件").apply { isFinal = true },
            UiItem.User("继续"),
        )

        val units = buildRenderUnits(keepPlanCards(items), streaming = false, archiveSource = items)

        val archived = units.filterIsInstance<RenderUnit.RoundProgress>().single()
        assertEquals(0, archived.plan.count { it.state.settled() }, "一条都还没落定")
        assertEquals(TodoWriteTool.State.ACTIVE, archived.plan[0].state)
    }

    @Test
    fun `当前轮的计划进度不归档`() {
        val card = planCardOf("[x] 读代码", round = 1)!!
        val items = listOf(UiItem.User("重构这个模块"), card)

        val units = buildRenderUnits(keepPlanCards(items), streaming = false, archiveSource = items)

        assertTrue(units.none { it is RenderUnit.RoundProgress }, "当前轮的进度交给输入框上方的卡片")
    }

    @Test
    fun `下一轮开启后上一轮的子代理归档成折叠卡`() {
        val dispatch = UiItem.Tool(SUBAGENT_TOOL, """{"type":"explorer"}""", round = 1, callId = "call_1")
            .apply { ok = true }
        val items = listOf(
            UiItem.User("看看这个模块"),
            dispatch,
            UiItem.User("继续"),
        )

        val units = buildRenderUnits(keepPlanCards(items), streaming = false, archiveSource = items)

        val archived = units.filterIsInstance<RenderUnit.RoundSubAgents>().single()
        assertEquals(listOf("code-explorer"), archived.agents.map { it.label })
        assertEquals(SubAgentState.DONE, archived.agents.single().state)
    }
}
