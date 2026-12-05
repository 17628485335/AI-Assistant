package com.example.core.session

import com.example.core.message.Role
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ConversationCounterTest {

    private fun user(text: String = "开始") = StoredMessage(role = Role.USER, content = text)

    /** 带工具调用的中间消息：不是收尾，不能结束一次对话。 */
    private fun toolCallRound(round: Int) = StoredMessage(
        role = Role.ASSISTANT,
        content = "我先看一下",
        toolCalls = listOf(StoredToolCall("call-$round", "read_file", "{}")),
        round = round,
    )

    private fun answer(text: String = "好了", final: Boolean? = true) =
        StoredMessage(role = Role.ASSISTANT, content = text, round = 1, finalReply = final)

    private fun askUser(callId: String = "ask-1", ok: Boolean = true, executed: Boolean = true) =
        StoredMessage.tool("ask_user", """{"question":"继续吗"}""", "继续吗", ok, callId, executed = executed)

    @Test
    fun `counts one conversation from question to final reply`() {
        val messages = listOf(user(), answer())
        assertEquals(1, ConversationCounter.count(messages))
    }

    @Test
    fun `answer to ask_user continues the same conversation`() {
        val messages = listOf(user("改一下这个"), askUser(), answer("我先读文件"), user("1)"), answer("改完了"))
        assertEquals(1, ConversationCounter.count(messages))
    }

    @Test
    fun `several ask_user rounds still count once`() {
        val messages = listOf(
            user(),
            askUser("ask-1"),
            user("A"),
            askUser("ask-2"),
            user("继续执行"),
            answer(),
        )
        assertEquals(1, ConversationCounter.count(messages))
    }

    @Test
    fun `waiting for an answer is not a complete conversation`() {
        val messages = listOf(user(), askUser())
        assertEquals(0, ConversationCounter.count(messages))
    }

    @Test
    fun `cancelled turn with explicit non-final notice is not counted`() {
        val messages = listOf(user(), answer("已取消", final = false))
        assertEquals(0, ConversationCounter.count(messages))
    }

    @Test
    fun `intermediate tool-call message does not close the conversation`() {
        val messages = listOf(user(), toolCallRound(1), answer())
        assertEquals(1, ConversationCounter.count(messages))
    }

    @Test
    fun `legacy records without the final flag fall back to content`() {
        val legacyAnswer = StoredMessage(role = Role.ASSISTANT, content = "结论")
        val legacyProcess = StoredMessage.processText("我先读一下", round = 1)
        val messages = listOf(user(), legacyProcess, legacyAnswer)
        assertEquals(1, ConversationCounter.count(messages))
    }

    @Test
    fun `legacy ask_user turn with text on the tool-call message counts once`() {
        // 升级前没有 finalReply：ask_user 那一轮的正文与 toolCall 在同一条助手消息上，
        // 它带着工具调用，不能被当成最终回复把这一轮提前结算。
        val messages = listOf(
            user("查一下构建"),
            StoredMessage(
                role = Role.ASSISTANT,
                content = "我先查一下日志",
                toolCalls = listOf(StoredToolCall("ask-1", "ask_user", "{}")),
                round = 1,
            ),
            askUser(),
            user("继续"),
            StoredMessage(role = Role.ASSISTANT, content = "是依赖版本冲突", round = 1),
        )
        assertEquals(1, ConversationCounter.count(messages))
    }

    @Test
    fun `reply without a user initiation is ignored`() {
        val messages = listOf(answer("凭空出现的回答"))
        assertEquals(0, ConversationCounter.count(messages))
    }

    @Test
    fun `blocked ask_user does not turn the next user message into an answer`() {
        // 闸门拦下的 ask_user 没有把选择交到用户手里：下一句仍是新的发起。
        val blocked = askUser(ok = false, executed = false)
        val messages = listOf(user("第一件事"), answer(), blocked, user("第二件事"), answer())
        assertEquals(2, ConversationCounter.count(messages))
    }

    @Test
    fun `two completed conversations are counted separately`() {
        val messages = listOf(user("一问"), answer("一答"), user("二问"), answer("二答"))
        assertEquals(2, ConversationCounter.count(messages))
    }
}
