package com.example.core.context

import com.example.core.llm.LlmClient
import com.example.core.llm.LlmResponse
import com.example.core.llm.LlmStreamEvent
import com.example.core.message.Message
import com.example.core.message.Role
import com.example.core.tool.ToolSpec
import kotlinx.coroutines.flow.Flow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HistorySummarizerTest {

    /** 记录每次请求、固定返回一段摘要的假客户端。 */
    private class RecordingClient(private val reply: String) : LlmClient {
        val requests = mutableListOf<List<Message>>()

        override fun chat(messages: List<Message>, tools: List<ToolSpec>, onToken: (String) -> Unit): LlmResponse {
            requests += messages.toList()
            return LlmResponse(reply)
        }

        override fun chatStream(messages: List<Message>, tools: List<ToolSpec>): Flow<LlmStreamEvent> =
            error("摘要不应走流式接口")
    }

    private fun history(vararg turns: Int): List<Message> = buildList {
        add(Message.system("RULES"))
        turns.forEach { i ->
            add(Message.user("u$i"))
            add(Message.assistant("a$i"))
        }
    }

    @Test
    fun `keeps the newest turns and folds the rest into one summary`() {
        val client = RecordingClient("摘要正文")
        val messages = history(1, 2, 3)

        val result = HistorySummarizer.summarize(messages, client)!!

        // 头部 system 钉住；摘要紧随其后（也是 System，正文包在标签里）；最近两轮（2、3）原样保留。
        assertEquals("摘要正文", result.summary)
        assertEquals(Role.SYSTEM, result.messages[0].role)
        assertEquals(Role.SYSTEM, result.messages[1].role)
        assertTrue(result.messages[1].content.orEmpty().startsWith(HistorySummarizer.SUMMARY_PREFIX))
        assertTrue(result.messages[1].content.orEmpty().contains(HistorySummarizer.SUMMARY_OPEN))
        assertTrue(result.messages[1].content.orEmpty().contains(HistorySummarizer.SUMMARY_CLOSE))
        assertEquals(listOf("u2", "a2", "u3", "a3"), result.messages.drop(2).map { it.content })
    }

    @Test
    fun `anchor points at the first unsummarized history message`() {
        val client = RecordingClient("摘要正文")
        val messages = history(1, 2, 3)

        val result = HistorySummarizer.summarize(messages, client)!!

        // 拼接时用锚点跳过已摘要的 u1/a1：返回的下标就是 u2 在历史里的位置。
        assertEquals(2, HistorySummarizer.cutIndex(messages.drop(1), result.anchor))
        // 锚点失效时回退到 0：宁可多带，不能把还没摘要的消息丢掉。
        assertEquals(0, HistorySummarizer.cutIndex(messages.drop(1), "USER:0"))
    }

    @Test
    fun `puts the instruction last so the history prefix stays byte-identical`() {
        val client = RecordingClient("摘要正文")
        val messages = history(1, 2, 3)

        HistorySummarizer.summarize(messages, client)

        val request = client.requests.single()
        // 指令是最后一条：前面的 system 与被摘要轮次原封不动，前缀缓存才能命中。
        assertEquals(Role.USER, request.last().role)
        assertEquals(messages.take(3), request.dropLast(1))
    }

    @Test
    fun `does nothing when there is no finished turn to fold`() {
        val client = RecordingClient("摘要正文")
        // 只剩当前轮：折掉就等于丢掉用户这次的提问，宁可超限也不能动。
        val result = HistorySummarizer.summarize(history(1), client)

        assertNull(result)
        assertTrue(client.requests.isEmpty())
    }

    @Test
    fun `folds the only finished turn when the window is already tight`() {
        val client = RecordingClient("摘要正文")
        // 只有「上一轮 + 当前轮」：长时间工具循环最常见的形态，保留窗口自动降到 1 轮。
        val messages = history(1, 2)

        val result = HistorySummarizer.summarize(messages, client)!!

        assertEquals(listOf("RULES", "u1", "a1"), client.requests.single().dropLast(1).map { it.content })
        assertEquals(listOf("u2", "a2"), result.messages.drop(2).map { it.content })
        assertEquals(2, HistorySummarizer.cutIndex(messages.drop(1), result.anchor))
    }

    @Test
    fun `anchor tells repeated questions apart`() {
        val client = RecordingClient("摘要正文")
        val repeated = "继续"
        val messages = listOf(
            Message.system("RULES"),
            Message.user(repeated), Message.assistant("a1"),
            Message.user(repeated), Message.assistant("a2"),
            Message.user(repeated), Message.assistant("a3"),
        )

        val result = HistorySummarizer.summarize(messages, client)!!

        // 三处提问一字不差：靠「上一条是被折叠段的末条」这一对指纹定位，不能落到第一条提问上。
        assertEquals(2, HistorySummarizer.cutIndex(messages.drop(1), result.anchor))
    }

    @Test
    fun `absorbs the previous summary instead of stacking two`() {
        val client = RecordingClient("新摘要")
        val messages = buildList {
            add(Message.system("RULES"))
            add(HistorySummarizer.summaryMessage("旧摘要"))
            add(Message.user("u1")); add(Message.assistant("a1"))
            add(Message.user("u2")); add(Message.assistant("a2"))
            add(Message.user("u3")); add(Message.assistant("a3"))
        }

        val result = HistorySummarizer.summarize(messages, client)!!

        // 旧摘要随被折叠轮次一起送进请求，结果里只能留一条：两条摘要并存会让模型读到两份背景。
        assertEquals(HistorySummarizer.summaryMessage("旧摘要"), client.requests.single()[1])
        assertEquals(1, result.messages.count { HistorySummarizer.isSummary(it) })
        assertEquals(listOf("u2", "a2", "u3", "a3"), result.messages.drop(2).map { it.content })
        // 旧摘要不在会话历史里，锚点要按真实历史（去掉摘要后的列表）解析。
        assertEquals(2, HistorySummarizer.cutIndex(messages.drop(2), result.anchor))
    }

    @Test
    fun `keeps the original history when the model returns nothing`() {
        val client = RecordingClient("   ")
        assertNull(HistorySummarizer.summarize(history(1, 2, 3), client))
    }
}
