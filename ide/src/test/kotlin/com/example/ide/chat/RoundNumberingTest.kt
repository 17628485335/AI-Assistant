package com.example.ide.chat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * 回答 ask_user 之后的轮次续编号。
 *
 * 回答会发一次新请求，但它不是新一轮对话：模型调用序号由 [ConversationTurn] 统一分配，
 * 接着这一轮已有的最大序号数，否则界面会在回答后重新冒出「第 1 轮」。
 */
class RoundNumberingTest {

    @Test
    fun `answer continues numbering of the current turn`() {
        val items = listOf(
            UiItem.User("帮我查一下构建失败"),
            UiItem.Tool("read_file", "{}", 1, "call-1"),
            UiItem.Thinking("再确认一下日志", 2),
            UiItem.Tool("ask_user", "{}", 2, "ask-1"),
            UiItem.User("第二段", answering = true),
        )
        // 这一轮已经用到第 2 次模型调用：下一段从第 3 次开始。
        assertEquals(3, ConversationTurn.forAnswer(items)?.nextRound)
    }

    @Test
    fun `earlier turns do not raise the base`() {
        val items = listOf(
            UiItem.User("上一轮"),
            UiItem.Tool("read_file", "{}", 8, "old"),
            UiItem.User("新的问题"),
            UiItem.Tool("read_file", "{}", 1, "call-1"),
            UiItem.User("回答", answering = true),
        )
        // 只看本轮自己的序号：更早的轮次用过 8 也不能把续编号抬到 9。
        assertEquals(2, ConversationTurn.forAnswer(items)?.nextRound)
    }

    @Test
    fun `turn without model calls starts at one`() {
        val items = listOf(
            UiItem.User("问题"),
            UiItem.User("回答", answering = true),
        )
        assertEquals(1, ConversationTurn.forAnswer(items)?.nextRound)
    }

    @Test
    fun `a new question starts its own turn`() {
        val items = listOf(
            UiItem.User("上一轮"),
            UiItem.Tool("read_file", "{}", 4, "old"),
            UiItem.User("新问题"),
        )
        // 新的提问是一个新 Turn：root 换人，序号从 1 重新开始。
        val turn = ConversationTurn.restore(items)
        assertEquals("新问题", turn?.root?.text)
        assertEquals(1, turn?.nextRound)
    }

    @Test
    fun `round sequence keeps advancing across runs`() {
        val turn = ConversationTurn(UiItem.User("问题"))
        val base = turn.beginRun()
        assertEquals(0, base)
        turn.recordRound(base + 1)
        turn.recordRound(base + 2)
        // 第二次执行（回答卡片）接着上一段数，不从 1 重置。
        assertEquals(2, turn.beginRun())
    }
}
