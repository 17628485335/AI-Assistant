package com.example.ide.chat

import com.example.ide.tools.TodoWriteTool
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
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
    fun `计划卡只读写下那一刻的清单`() {
        val card = plan("[ ] 读代码", "[ ] 改代码")
        assertTrue(todoItemsOf(card).all { it.state == TodoWriteTool.State.PENDING })

        // 后续每次 todo_write / PlanUpdated 都是新的记录，不会改写这张卡。
        val progress = plan("[x] 读代码", "[~] 改代码")
        val items = listOf(UiItem.User("改一下这个功能"), card, progress)

        assertEquals(1, keptPlanCards(items).size)
        assertTrue(
            todoItemsOf(card).all { it.state == TodoWriteTool.State.PENDING },
            "保留下来的计划卡是确认依据，不能被后续进度改写",
        )
        assertEquals(
            listOf(TodoWriteTool.State.DONE, TodoWriteTool.State.ACTIVE),
            todoItemsOf(progress).map { it.state },
            "进度在最新那条记录上，输入框上方的进度卡从它读取",
        )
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
    fun `进度更新不改写上一轮保留的计划卡`() {
        val first = plan("[ ] 读代码", "[ ] 改代码")
        val items = mutableListOf<UiItem>(
            UiItem.User("改一下这个功能"),
            first,
            UiItem.Tool("ask_user", """{"question":"按这个计划执行吗？"}"""),
            UiItem.User("开始执行"),
        )
        assertSame(first, livePlanCardOf(items))

        // 执行轮里的进度更新是一张被过滤掉的记录：保留的那张卡仍是只读快照。
        items += plan("[x] 读代码", "[~] 改代码").apply { ok = null }

        assertSame(first, livePlanCardOf(items))
        assertTrue(
            todoItemsOf(first).all { it.state == TodoWriteTool.State.PENDING },
            "卡片停在写下的那一刻，进度看输入框上方那张",
        )
        assertEquals(1, keptPlanCards(items).size)
        assertSame(first, keptPlanCards(items).single())
    }

    @Test
    fun `重新提交确认的计划在提问卡前另出一张`() {
        val first = plan("[ ] 读代码", "[ ] 改代码")
        val progress = plan("[x] 读代码", "[~] 改代码")
        val next = plan("[ ] 换个模块").apply { planAwaitingApproval = true }
        val items = listOf(
            UiItem.User("改一下这个功能"),
            first,
            UiItem.Tool("ask_user", """{"question":"按这个计划执行吗？"}"""),
            UiItem.User("开始执行"),
            progress,
            next,
            UiItem.Tool("ask_user", """{"question":"按新计划执行吗？"}"""),
        )

        val kept = keptPlanCards(items)

        assertEquals(2, kept.size, "上一份没走完也不能挡住新计划的确认卡")
        assertTrue(kept[0] === first)
        assertTrue(kept[1] === next)
        assertSame(next, livePlanCardOf(items), "后续进度要写回新卡，而不是旧卡")
    }

    @Test
    fun `闸门报待确认时把本轮计划标成新卡`() {
        val session = UiSession("test")
        val first = plan("[ ] 读代码", "[ ] 改代码")
        session.items += UiItem.User("改一下这个功能")
        session.items += first
        session.items += UiItem.Tool("ask_user", """{"question":"按这个计划执行吗？"}""")
            .apply { answer = "开始执行" }
        session.items += UiItem.User("开始执行", answering = true)
        val next = plan("[ ] 换个模块").apply { ok = null }
        session.items += next

        markPlanForApproval(session, round = 2)

        assertTrue(next.planAwaitingApproval)
        assertEquals(listOf(first, next), keptPlanCards(session.items))
        assertSame(next, livePlanCardOf(session.items))
    }

    @Test
    fun `执行中途重写的计划标成已重写`() {
        val session = UiSession("test")
        val first = plan("[ ] 读代码", "[ ] 改代码")
        session.items += UiItem.User("重构这个模块")
        session.items += first
        session.items += UiItem.Tool("ask_user", """{"question":"按这个计划执行吗？"}""")
            .apply { answer = "开始执行" }
        session.items += UiItem.User("开始执行", answering = true)
        val next = plan("[ ] 读代码", "[ ] 改代码", "[ ] 补验证")
        session.items += next

        markPlanForApproval(session, round = 2, rewritten = true)

        assertTrue(next.planAwaitingApproval)
        assertTrue(next.planRewritten, "闸门报重写时，新卡要标「已重写」")
        assertFalse(first.planRewritten, "被重写的是新卡，旧卡保持原样")
    }

    @Test
    fun `闸门没说重写时计划卡不标已重写`() {
        val session = UiSession("test")
        val first = plan("[x] 读代码")
        session.items += UiItem.User("重构这个模块")
        session.items += first
        session.items += UiItem.Tool("ask_user", """{"question":"按这个计划执行吗？"}""")
            .apply { answer = "开始执行" }
        session.items += UiItem.User("开始执行", answering = true)
        val next = plan("[ ] 换个模块")
        session.items += next

        markPlanForApproval(session, round = 2)

        assertTrue(next.planAwaitingApproval)
        assertFalse(next.planRewritten, "上一份已收尾，这张是新任务，不是重写")
    }

    @Test
    fun `执行中途的提问不再另贴计划卡`() {
        val session = UiSession("test")
        val first = plan("[ ] 读代码", "[ ] 改代码")
        session.items += UiItem.User("改一下这个功能")
        session.items += first
        session.items += UiItem.Tool("ask_user", """{"question":"按这个计划执行吗？"}""")
            .apply { answer = "开始执行" }
        session.items += UiItem.User("开始执行", answering = true)
        session.items += UiItem.Tool("ask_user", """{"question":"剩余步骤继续吗？"}""", round = 2)

        // 计划只在写出来时贴一张；中途提问前面不再补一份清单（进度卡就在输入框上方）。
        assertEquals(listOf(first), keptPlanCards(session.items))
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
    fun `plan 模式的进度记录同样参与归档`() {
        // plan 模式每一步进度也落成一条 todo_write 记录（与 Craft 同形）：
        // 计划收尾后同样能在轮末并入消息流，而不是卡片直接消失。
        val first = planCardOf("[ ] 读代码", round = 1)!!
        val done = planCardOf("[x] 读代码", round = 1)!!
        val items = listOf(
            UiItem.User("重构这个模块"),
            first,
            done,
            UiItem.Assistant("做完了").apply { isFinal = true },
        )

        val units = buildRenderUnits(keepPlanCards(items), streaming = false, archiveSource = items)

        val archived = units.filterIsInstance<RenderUnit.RoundProgress>().single()
        assertEquals(TodoWriteTool.State.DONE, archived.plan.single().state)
        assertEquals(listOf(first), keptPlanCards(items), "记录再多也只贴第一张计划卡")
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
    fun `下一轮开启后上一轮收尾的计划进度归档成折叠卡`() {
        val first = planCardOf("[ ] 读代码", round = 1)!!
        val progress = planCardOf("[x] 读代码\n[x] 改代码", round = 1)!!
        val items = listOf(
            UiItem.User("重构这个模块"),
            first,
            progress,
            UiItem.Assistant("都做完了").apply { isFinal = true },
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
    fun `回答开启的新一轮前留出轮间间距`() {
        val ask = UiItem.Tool("ask_user", """{"question":"按这个计划执行吗？"}""", round = 1)
        ask.answer = "开始执行"
        val items = listOf(
            UiItem.User("重构这个模块"),
            planCardOf("[ ] 读代码", round = 1)!!,
            ask,
            UiItem.User("开始执行", answering = true),
            UiItem.Assistant("做完了", round = 1).apply { isFinal = true },
        )

        val units = buildRenderUnits(keepPlanCards(items), streaming = false, archiveSource = items)

        val gap = units.indexOfFirst { it is RenderUnit.TurnGap }
        val reply = units.indexOfFirst { it is RenderUnit.Single && it.item is UiItem.Assistant }
        assertTrue(gap >= 0 && gap < reply, "回答不画气泡，两轮之间要由 TurnGap 拉开：$units")
    }

    @Test
    fun `回答后新出现的进度仍属于同一轮并归档在最终回复之后`() {
        val ask = UiItem.Tool("ask_user", """{"question":"按这个计划执行吗？"}""", round = 1)
        val answer = UiItem.User("开始执行", answering = true)
        // 回答之后是同一轮里的继续：模型调用从第 1 步重新计，但轮次归属不变。
        val progress = planCardOf("[x] 读代码\n[x] 改代码", round = 1)!!
        val reply = UiItem.Assistant("都做完了", round = 1).apply { isFinal = true }
        val question = UiItem.User("重构这个模块")
        val items = listOf(
            question,
            planCardOf("[ ] 读代码\n[ ] 改代码", round = 1)!!,
            ask,
            answer,
            progress,
            reply,
        )
        ask.answer = "开始执行"

        val units = buildRenderUnits(keepPlanCards(items), streaming = false, archiveSource = items)

        val archived = units.filterIsInstance<RenderUnit.RoundProgress>().single()
        assertSame(question, archived.owner, "回答不开启新一轮：归档仍属于这一轮")
        val replyIndex = units.indexOfFirst { it is RenderUnit.Single && it.item === reply }
        assertTrue(replyIndex >= 0 && replyIndex < units.indexOf(archived), "归档排在最终回复之后")
    }

    @Test
    fun `中途提问不是收尾，当时不归档`() {
        // 模型停下来提问（ask_user）：这一轮还没给出最终回复，进度与变更都不该归档。
        val ask = UiItem.Tool("ask_user", """{"question":"按这个计划执行吗？"}""", round = 1)
        val items = listOf(
            UiItem.User("重构这个模块"),
            planCardOf("[ ] 读代码", round = 1)!!,
            ask,
        )
        ask.answer = "开始执行"

        val units = buildRenderUnits(keepPlanCards(items), streaming = false, archiveSource = items)

        assertTrue(
            units.none { it is RenderUnit.RoundProgress },
            "提问只是暂停，不是一轮的终止信号：$units",
        )
    }

    @Test
    fun `计划已收尾但还在提问时也不归档`() {
        // 计划走完了，但这一轮以提问收尾（还没给最终回复）：归档要等用户回答后的最终回复。
        val ask = UiItem.Tool("ask_user", """{"question":"还要我继续优化吗？"}""", round = 1)
        val items = listOf(
            UiItem.User("重构这个模块"),
            planCardOf("[x] 读代码", round = 1)!!,
            ask,
        )
        ask.answer = "不用了"

        val units = buildRenderUnits(keepPlanCards(items), streaming = false, archiveSource = items)

        assertTrue(
            units.none { it is RenderUnit.RoundProgress },
            "最终回复才是终止信号，提问不算：$units",
        )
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
    fun `没走完的计划不归档进度`() {
        // 这份计划还是「当前计划」：输入框上方的进度卡正在展示它，归档就是同一份清单的第二份拷贝。
        val card = planCardOf("[x] 读代码\n[~] 改代码", round = 1)!!
        val items = listOf(
            UiItem.User("重构这个模块"),
            card,
            UiItem.Assistant("先读了入口文件").apply { isFinal = true },
            UiItem.User("继续"),
        )

        val units = buildRenderUnits(keepPlanCards(items), streaming = false, archiveSource = items)

        assertTrue(
            units.none { it is RenderUnit.RoundProgress },
            "没走完的计划仍由输入框上方的卡片展示，对话流里不该再贴一张",
        )
    }

    @Test
    fun `计划收尾后当轮就并入消息流`() {
        // 生成还没停：先留在输入框上方，让用户看着最后几项落地。
        val card = planCardOf("[ ] 读代码", round = 1)!!
        val progress = planCardOf("[x] 读代码", round = 1)!!
        val items = listOf(
            UiItem.User("重构这个模块"),
            card,
            progress,
            UiItem.Assistant("做完了").apply { isFinal = true },
        )

        val streamingUnits = buildRenderUnits(keepPlanCards(items), streaming = true, archiveSource = items)
        assertTrue(streamingUnits.none { it is RenderUnit.RoundProgress }, "生成中先不交接")

        // 生成结束：不必等用户再发一句，进度卡就归档到这一轮末尾。
        val doneUnits = buildRenderUnits(keepPlanCards(items), streaming = false, archiveSource = items)
        val archived = doneUnits.filterIsInstance<RenderUnit.RoundProgress>().single()
        assertEquals(TodoWriteTool.State.DONE, archived.plan.single().state)
        assertEquals(listOf("读代码"), archived.plan.map { it.text })
    }

    @Test
    fun `当前轮没走完的计划不归档`() {
        // 当前轮还没收尾：进度卡仍在输入框上方，归档要等计划完成（或下一轮）。
        val card = planCardOf("[x] 读代码\n[~] 改代码", round = 1)!!
        val items = listOf(UiItem.User("重构这个模块"), card)

        val units = buildRenderUnits(keepPlanCards(items), streaming = false, archiveSource = items)

        assertTrue(units.none { it is RenderUnit.RoundProgress }, "没走完的计划交给输入框上方的卡片")
    }

    @Test
    fun `执行中途只提问不写计划时进度卡不消失`() {
        val session = UiSession("test")
        session.items += UiItem.User("改一下这个功能")
        session.items += plan("[ ] 读代码", "[ ] 改代码")
        session.items += UiItem.Tool("ask_user", """{"question":"按这个计划执行吗？"}""")
            .apply { answer = "开始执行" }
        session.items += UiItem.User("开始执行", answering = true)
        // 执行轮推进了进度：每条 todo_write 都是一份新的进度快照。
        session.items += plan("[x] 读代码", "[~] 改代码")
        // 之后只提澄清问题，没有重发 todo_write，也没有补计划卡。
        session.items += UiItem.Tool("ask_user", """{"question":"app 用哪个库？"}""")
            .apply { answer = "asksource_helper" }
        session.items += UiItem.User("asksource_helper", answering = true)

        val plan = currentRoundPlan(session)

        assertEquals(listOf("读代码", "改代码"), plan.map { it.text })
        assertEquals(TodoWriteTool.State.ACTIVE, plan[1].state, "进度由最新那条记录带过来")
    }

    @Test
    fun `已完成的旧计划不会被带进新一轮`() {
        val session = UiSession("test")
        val card = plan("[x] 读代码", "[x] 改代码")
        session.items += UiItem.User("改一下这个功能")
        session.items += card
        session.items += UiItem.Tool("ask_user", """{"question":"按这个计划执行吗？"}""")
            .apply { answer = "开始执行" }
        session.items += UiItem.User("开始执行", answering = true)
        session.items += UiItem.User("再看看别的文件")

        assertTrue(currentRoundPlan(session).isEmpty(), "收尾的计划不该继续挂在输入框上方")
    }

    @Test
    fun `闸门拦下的派发不显示成失败`() {
        val session = UiSession("test")
        val blocked = UiItem.Tool(
            SUBAGENT_TOOL,
            """{"type":"executor","task":"改代码"}""",
            round = 1,
            callId = "c1",
        ).apply {
            ok = false
            executed = false
            result = "本轮不执行 dispatch_subagent：计划刚写出，用户还没有确认"
        }
        session.items += UiItem.User("改一下这个功能")
        session.items += blocked

        val agents = currentRoundSubAgents(session)

        assertEquals(1, agents.size)
        assertEquals(SubAgentState.SKIPPED, agents.single().state)
        assertEquals("code-executor", agents.single().label)
    }

    @Test
    fun `三张归档卡插在最终回复与操作行之间`() {
        val dispatch = UiItem.Tool(SUBAGENT_TOOL, """{"type":"explorer"}""", round = 1, callId = "c1")
            .apply { ok = true }
        val file = UiItem.Tool("apply_patch", """{"path":"A.kt"}""", round = 1, callId = "c2").apply {
            ok = true
            changes = listOf(FileChangeUi("A.kt", FileChangeKind.MODIFY, 1, 1, "@@", "a", "b"))
        }
        val items = listOf(
            UiItem.User("改一下这个功能"),
            dispatch,
            file,
            UiItem.Assistant("改好了").apply { isFinal = true },
        )

        val units = buildRenderUnits(items, streaming = false, archiveSource = items)

        val answer = units.indexOfFirst { it is RenderUnit.Single && it.item is UiItem.Assistant }
        val agents = units.indexOfFirst { it is RenderUnit.RoundSubAgents }
        val changes = units.indexOfFirst { it is RenderUnit.RoundChanges }
        val meta = units.indexOfFirst { it is RenderUnit.AnswerMeta }
        assertTrue(answer >= 0 && answer < agents, "归档要在最终回复之后：$units")
        assertTrue(agents < changes, "顺序与输入框上方的卡片一致：子代理 → 变更 → 进度")
        assertTrue(changes < meta, "操作行（复制/用量/耗时）必须在归档之后")
        assertFalse(
            (units[answer] as RenderUnit.Single).showMeta,
            "正文自己不再画操作行，避免它挡在归档卡上面",
        )
    }

    @Test
    fun `生成中不归档三张汇总卡`() {
        val dispatch = UiItem.Tool(SUBAGENT_TOOL, """{"type":"explorer"}""", round = 1, callId = "c1")
            .apply { ok = true }
        val file = UiItem.Tool("apply_patch", """{"path":"A.kt"}""", round = 1, callId = "c2").apply {
            ok = true
            changes = listOf(FileChangeUi("A.kt", FileChangeKind.MODIFY, 1, 1, "@@", "a", "b"))
        }
        val items = listOf(UiItem.User("改一下这个功能"), dispatch, file)

        val units = buildRenderUnits(items, streaming = true, archiveSource = items)

        assertTrue(units.none { it is RenderUnit.RoundSubAgents || it is RenderUnit.RoundChanges })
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
