package com.example.ide.chat

import com.example.core.llm.LlmUsage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

/**
 * 一次对话的显式状态：阶段、待回答卡片、跨执行轮次、整轮用量与耗时。
 *
 * 以前这些语义散在条目上（回答靠 `answering`、轮次靠扫条目、用量只有单次请求一份），
 * 这里验证收成 [ConversationTurn] 之后的口径。
 */
class ConversationTurnTest {

    private fun question(text: String = "查一下构建失败") = UiItem.User(text)

    private fun askUser(answer: String? = null) =
        UiItem.Tool("ask_user", """{"question":"要继续吗"}""", 2, "ask-1").also { it.answer = answer }

    private fun answer(
        text: String = "是依赖版本冲突",
        prompt: Int = 1200,
        completion: Int = 80,
        seconds: Double = 3.5,
        usage: LlmUsage? = LlmUsage(promptTokens = 1200, completionTokens = 80, cachedTokens = 900),
    ) = UiItem.Assistant(text, 2).also {
        it.promptTokens = prompt
        it.tokens = completion
        it.seconds = seconds
        it.usage = usage
    }

    @Test
    fun `restore marks a turn waiting for an answer`() {
        val card = askUser()
        val items = listOf(question(), card)
        val turn = ConversationTurn.restore(items)!!
        assertEquals(TurnPhase.AwaitingAnswer, turn.phase)
        assertSame(card, turn.pendingAnswer)
        // 提问卡自己占了第 2 次调用：回答后的下一段从 3 开始。
        assertEquals(3, turn.nextRound)
    }

    @Test
    fun `a stale unanswered card does not keep the turn awaiting`() {
        // 同一批问了两句、只答了第二张：第一张留在历史里没人答，但这一段已经结束。
        // 恢复时不能因为「历史里还有未答卡片」就把整轮变回 Awaiting。
        val stale = UiItem.Tool("ask_user", "{}", 1, "ask-1")
        val answered = UiItem.Tool("ask_user", "{}", 2, "ask-2").also { it.answer = "继续" }
        val items = listOf(
            question(),
            stale,
            answered,
            UiItem.User("继续", answering = true),
            answer(),
        )
        val turn = ConversationTurn.restore(items)!!
        assertEquals(TurnPhase.Done, turn.phase)
        assertNull(turn.pendingAnswer)
    }

    @Test
    fun `restore marks a finished turn`() {
        val turn = ConversationTurn.restore(listOf(question(), answer()))!!
        assertEquals(TurnPhase.Done, turn.phase)
        assertNull(turn.pendingAnswer)
    }

    @Test
    fun `restore marks an interrupted turn as stopped`() {
        val items = listOf(question(), UiItem.Tool("read_file", "{}", 1, "call-1"))
        val turn = ConversationTurn.restore(items)!!
        assertEquals(TurnPhase.Stopped, turn.phase)
    }

    @Test
    fun `answering resumes the same turn`() {
        val turn = ConversationTurn.restore(
            listOf(question(), askUser()),
        )!!
        assertEquals(TurnPhase.AwaitingAnswer, turn.phase)
        turn.resumeFromAnswer()
        assertEquals(TurnPhase.Running, turn.phase)
        assertNull(turn.pendingAnswer)
    }

    @Test
    fun `usage and seconds accumulate across runs`() {
        val turn = ConversationTurn(question())
        turn.addRun(
            prompt = 1000,
            completion = 100,
            cached = 600,
            cacheMiss = 400,
            measured = true,
            seconds = 2.0,
        )
        // 回答卡片之后的第二段执行：前缀会重发，计费口径上同样计入整轮。
        turn.addRun(
            prompt = 1800,
            completion = 60,
            cached = 1200,
            cacheMiss = 600,
            measured = true,
            seconds = 1.5,
        )
        val usage = turn.snapshotUsage()!!
        assertEquals(2800, usage.promptTokens)
        assertEquals(160, usage.completionTokens)
        assertEquals(1800, usage.cachedTokens)
        assertEquals(1000, usage.cacheMissTokens)
        assertEquals(3.5, usage.seconds)
        assertEquals(true, usage.measured)
    }

    @Test
    fun `one estimated run marks the whole turn as estimated`() {
        val turn = ConversationTurn(question())
        turn.addRun(prompt = 1000, completion = 100, measured = true, seconds = 1.0)
        turn.addRun(prompt = 1200, completion = 0, measured = false, seconds = 1.0)
        assertEquals(false, turn.snapshotUsage()!!.measured)
    }

    @Test
    fun `no runs means no usage snapshot`() {
        assertNull(ConversationTurn(question()).snapshotUsage())
    }

    @Test
    fun `restore takes the turn total from the last answer`() {
        val first = answer("我先确认一下", prompt = 900, completion = 20, seconds = 1.0)
        // 第二段回答挂了截至当时的整轮合计：900 + 1600，而不是自己那一段的 1600。
        val second = answer("是依赖版本冲突", prompt = 2500, completion = 110, seconds = 3.5)
        val turn = ConversationTurn.restore(listOf(question(), first, askUser("继续"), UiItem.User("继续", answering = true), second))!!
        val usage = turn.snapshotUsage()!!
        // 只取最后一条：chips 相加会把重发的上下文算两遍。
        assertEquals(2500, usage.promptTokens)
        assertEquals(110, usage.completionTokens)
        assertEquals(3.5, usage.seconds)
        assertEquals(true, usage.measured)
    }

    @Test
    fun `restore keeps a stopped turn and its spend`() {
        // 取消补的收尾提示按展示口径也算 isFinal，但 finalReply=false：这一轮没有正常结束。
        val notice = answer("已取消", prompt = 1300, completion = 40, seconds = 2.0)
            .also { it.finalReply = false }
        val turn = ConversationTurn.restore(
            listOf(question(), UiItem.Tool("read_file", "{}", 1, "call-1"), notice),
        )!!
        assertEquals(TurnPhase.Stopped, turn.phase)
        // 用量仍然跟着提示落盘：重启后这一轮的花费不能消失。
        assertEquals(1300, turn.snapshotUsage()!!.promptTokens)
        assertEquals(40, turn.snapshotUsage()!!.completionTokens)
        assertEquals(2.0, turn.snapshotUsage()!!.seconds)
    }

    @Test
    fun `one turn shows the usage chip only once`() {
        // 回答 ask_user 之前那段回答也挂了当时的合计；第二段跑完后两份 chip 会同时留在屏幕上。
        val first = answer("我先确认一下", prompt = 900, completion = 20, seconds = 1.0)
        val second = answer("是依赖版本冲突", prompt = 2500, completion = 110, seconds = 3.5)
        val items = listOf(
            question(),
            first,
            askUser("继续"),
            UiItem.User("继续", answering = true),
            second,
        )
        keepOneUsagePerTurn(items)
        assertEquals(0, first.tokens)
        assertEquals(0, first.promptTokens)
        assertEquals(0.0, first.seconds)
        assertNull(first.usage)
        // 合计留在这一轮的最后一条回答上，数字不变。
        assertEquals(2500, second.promptTokens)
        assertEquals(110, second.tokens)
        assertEquals(3.5, second.seconds)
    }

    @Test
    fun `each turn keeps its own usage chip`() {
        val first = answer("第一轮结论", prompt = 900, completion = 20, seconds = 1.0)
        val second = answer("第二轮结论", prompt = 2500, completion = 110, seconds = 3.5)
        val items = listOf(question("问题一"), first, question("问题二"), second)
        keepOneUsagePerTurn(items)
        // 分属两轮：后一轮的 chip 不能把前一轮的清掉。
        assertEquals(900, first.promptTokens)
        assertEquals(2500, second.promptTokens)
    }

    @Test
    fun `stopped turn keeps the tokens already spent`() {
        val turn = ConversationTurn(question())
        turn.addRun(prompt = 500, completion = 30, measured = true, seconds = 4.0)
        turn.finishStopped()
        assertEquals(TurnPhase.Stopped, turn.phase)
        assertEquals(530, turn.snapshotUsage()!!.let { it.promptTokens + it.completionTokens })
    }
}
