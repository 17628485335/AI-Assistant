package com.example.ide.chat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 历史恢复时把回答配回用户点的那张提问卡。
 *
 * 同一批里模型可能问了不止一句：只靠「前一张未答卡」的相邻关系会把答案配到最后一张，
 * 与用户实际点的那张不一致。落盘的 callId 才是权威依据。
 */
class AskUserRestoreTest {

    private fun card(callId: String, question: String) =
        UiItem.Tool("ask_user", """{"question":"$question","options":"A|B"}""", 1, callId)

    @Test
    fun `answer is paired with the card it names`() {
        val first = card("ask-1", "先做哪个？")
        val second = card("ask-2", "要先停吗？")
        // 恢复出来的提问默认不是「回答样式」：由配对结果决定。
        val answer = UiItem.User("A").also { it.answersCallId = "ask-1" }

        restoreAskUserAnswers(listOf(first, second, answer))

        assertEquals("A", first.answer)
        // 同批里没答的那张锁成「已跳过」：一次回答只有一句 user 消息，不能留着可点。
        assertEquals(ASK_USER_SKIPPED_ANSWER, second.answer)
        assertTrue(answer.answering)
        assertEquals(answer, first.answerUser)
    }

    @Test
    fun `legacy answer without a call id falls back to the preceding card`() {
        val first = card("ask-1", "先做哪个？")
        val second = card("ask-2", "要先停吗？")
        // 旧数据没有 answersCallId：按相邻关系，答案属于它前面最后一张卡。
        val answer = UiItem.User("A")

        restoreAskUserAnswers(listOf(first, second, answer))

        assertEquals(ASK_USER_SKIPPED_ANSWER, first.answer)
        assertEquals("A", second.answer)
        assertTrue(answer.answering)
    }

    @Test
    fun `sibling questions only come from the current turn`() {
        // 上一轮也用到了 round 1 的卡片：不能被当成这一批的「未回答提问」写进提示。
        val old = card("old", "旧问题")
        val root = UiItem.User("新问题")
        val first = card("ask-1", "q1")
        val second = card("ask-2", "q2")
        val items = listOf(old, UiItem.User("旧回答"), root, first, second)

        assertEquals(listOf("q2"), siblingAskQuestions(items, first))
    }

    @Test
    fun `only same-round cards of the current turn are skipped`() {
        val root = UiItem.User("新问题")
        val first = card("ask-1", "q1")
        val second = card("ask-2", "q2")
        val later = UiItem.Tool("ask_user", """{"question":"q3"}""", 2, "ask-3")
        // 上一轮也用到了 round 1 的卡片：不能被这一轮的跳过波及。
        val old = card("old", "旧问题")
        val items = listOf(old, UiItem.User("旧回答"), root, first, second, later)

        first.answer = "A"
        skipSiblingAskCards(items, first)

        assertEquals(ASK_USER_SKIPPED_ANSWER, second.answer)
        assertNull(later.answer)
        assertNull(old.answer)
    }

    @Test
    fun `a missing target card does not steal another card`() {
        val only = card("ask-1", "先做哪个？")
        val answer = UiItem.User("A").also { it.answersCallId = "gone" }

        restoreAskUserAnswers(listOf(only, answer))

        assertNull(only.answer)
        assertFalse(answer.answering)
    }
}
