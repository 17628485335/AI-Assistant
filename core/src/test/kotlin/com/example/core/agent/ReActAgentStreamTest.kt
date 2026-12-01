package com.example.core.agent

import com.example.core.context.ContextPolicy
import com.example.core.context.HistorySummarizer
import com.example.core.llm.LlmClient
import com.example.core.llm.LlmResponse
import com.example.core.llm.LlmStreamEvent
import com.example.core.llm.LlmUsage
import com.example.core.message.Message
import com.example.core.message.Role
import com.example.core.message.ToolCall
import com.example.core.tool.ToolSpec
import com.example.core.tool.ToolRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReActAgentStreamTest {

    private class StreamingClient(
        private val rounds: List<Pair<List<String>, LlmResponse>>,
    ) : LlmClient {
        var callCount = 0
        val requests = mutableListOf<List<Message>>()

        override fun chat(messages: List<Message>, tools: List<ToolSpec>, onToken: (String) -> Unit): LlmResponse {
            error("ReActAgent should use chatStream")
        }

        override fun chatStream(messages: List<Message>, tools: List<ToolSpec>): Flow<LlmStreamEvent> = flow {
            requests += messages.toList()
            val (tokens, response) = rounds[callCount++]
            tokens.forEach { emit(LlmStreamEvent.Token(it)) }
            emit(LlmStreamEvent.Complete(response))
        }
    }

    @Test
    fun `runStream emits tokens tool result and complete`() = runBlocking {
        val registry = ToolRegistry()
        registry.register(ToolSpec("echo", "Echo text", mapOf("text" to ToolSpec.ParameterSpec()))) { args ->
            "echo: ${args["text"]}"
        }
        val client = StreamingClient(
            listOf(
                listOf("调用", "工具") to LlmResponse("", listOf(ToolCall("1", "echo", """{"text":"hi"}"""))),
                listOf("最终", "答案") to LlmResponse("最终答案"),
            ),
        )
        val agent = ReActAgent(client, registry)

        val events = agent.runStream("question").toList()

        assertEquals(
            listOf("调用", "工具", "最终", "答案"),
            events.filterIsInstance<AgentStreamEvent.Token>().map { it.text },
        )
        val toolEvent = events.filterIsInstance<AgentStreamEvent.ToolExecuted>().single()
        assertEquals("echo", toolEvent.name)
        assertEquals("echo: hi", toolEvent.content)
        assertTrue(toolEvent.ok)

        val complete = events.last() as AgentStreamEvent.Complete
        assertEquals("最终答案", complete.result.answer)
        assertEquals(2, complete.result.steps)
        assertEquals(2, client.callCount)

        val kinds = events.map { it::class.simpleName }
        assertEquals(
            listOf(
                "LlmCallStarted", "Token", "Token", "LlmCallFinished",
                "ToolCallStarted", "ToolExecuted",
                "LlmCallStarted", "Token", "Token", "LlmCallFinished",
                "Complete",
            ),
            kinds,
        )
        assertEquals(1, (events[0] as AgentStreamEvent.LlmCallStarted).round)
        assertEquals(true, (events[3] as AgentStreamEvent.LlmCallFinished).hasToolCalls)
        assertEquals(false, (events[9] as AgentStreamEvent.LlmCallFinished).hasToolCalls)
        val started = events[4] as AgentStreamEvent.ToolCallStarted
        assertEquals("echo", started.name)
        assertEquals("""{"text":"hi"}""", started.arguments)
    }

    @Test
    fun `over-budget request keeps full history and system prompt`() = runBlocking {
        val client = StreamingClient(listOf(listOf("ok") to LlmResponse("done")))
        val agent = ReActAgent(
            client,
            ToolRegistry(),
            ContextPolicy.Budget(maxTokens = 400, reserveForAnswer = 0),
        )
        // 历史早已超出 400 token：现在不做裁剪，预算只用于判断是否要摘图片。
        agent.runStream(
            listOf(
                Message.system("RULES"),
                Message.user("word ".repeat(400)),
                Message.assistant("ok"),
                Message.user("q"),
            ),
        ).toList()

        val request = client.requests.single()
        assertEquals(Role.SYSTEM, request.first().role)
        assertEquals("RULES", request.first().content)
        assertEquals("q", request.last().content)
        // 历史不再按预算裁剪：system + 3 条历史全部原样发出。
        assertEquals(4, request.size)
    }

    /** 对话走流式；摘要请求走阻塞 chat，固定返回一段摘要。 */
    private class SummarizingClient(private val first: LlmResponse) : LlmClient {
        val summaryRequests = mutableListOf<List<Message>>()

        override fun chat(messages: List<Message>, tools: List<ToolSpec>, onToken: (String) -> Unit): LlmResponse {
            summaryRequests += messages.toList()
            return LlmResponse("旧任务的结论：已修复登录。")
        }

        override fun chatStream(messages: List<Message>, tools: List<ToolSpec>): Flow<LlmStreamEvent> = flow {
            emit(LlmStreamEvent.Complete(first))
        }
    }

    @Test
    fun `summarizes older turns when the measured context passes 90 percent`() = runBlocking {
        val client = SummarizingClient(
            LlmResponse("done", usage = LlmUsage(promptTokens = 950)),
        )
        val agent = ReActAgent(
            client,
            ToolRegistry(),
            ContextPolicy.Budget(maxTokens = 1_000, reserveForAnswer = 0),
        )

        val events = agent.runStream(
            listOf(
                Message.system("RULES"),
                Message.user("u1"), Message.assistant("a1"),
                Message.user("u2"), Message.assistant("a2"),
                Message.user("u3"),
            ),
        ).toList()

        // 摘要请求：原历史前缀原样 + 末尾一条指令（前缀缓存才能继续命中）。
        val summaryRequest = client.summaryRequests.single()
        assertEquals(Role.USER, summaryRequest.last().role)
        assertEquals(listOf("RULES", "u1", "a1"), summaryRequest.dropLast(1).map { it.content })

        // 摘要事件同时带出「未摘要历史从哪条开始」，调用方据此落盘并在重启后还原。
        val summarized = events.filterIsInstance<AgentStreamEvent.HistorySummarized>().single()
        assertEquals("旧任务的结论：已修复登录。", summarized.summary)
        assertEquals(
            2,
            HistorySummarizer.cutIndex(
                listOf(
                    Message.user("u1"), Message.assistant("a1"),
                    Message.user("u2"), Message.assistant("a2"),
                    Message.user("u3"),
                ),
                summarized.anchor,
            ),
        )

        // 结果历史：system + 摘要（也是 System）+ 最近两轮 + 本轮回答，最早的 u1 已被折叠。
        val messages = (events.last() as AgentStreamEvent.Complete).result.messages
        assertEquals(Role.SYSTEM, messages[1].role)
        assertTrue(messages[1].content.orEmpty().startsWith(HistorySummarizer.SUMMARY_PREFIX))
        assertTrue(messages.none { it.content == "u1" })
        assertEquals("u3", messages.last { it.role == Role.USER }.content)
    }

    @Test
    fun `summarizes even when only one finished turn exists`() = runBlocking {
        val client = SummarizingClient(
            LlmResponse("done", usage = LlmUsage(promptTokens = 950)),
        )
        val agent = ReActAgent(
            client,
            ToolRegistry(),
            ContextPolicy.Budget(maxTokens = 1_000, reserveForAnswer = 0),
        )

        val events = agent.runStream(
            listOf(
                Message.system("RULES"),
                Message.user("u1"), Message.assistant("a1"),
                Message.user("u2"),
            ),
        ).toList()

        // 两轮就溢出（长时间工具循环的常见形态）：保留窗口降到 1 轮，仍然要压缩。
        assertEquals(listOf("RULES", "u1", "a1"), client.summaryRequests.single().dropLast(1).map { it.content })
        val messages = (events.last() as AgentStreamEvent.Complete).result.messages
        assertTrue(messages.none { it.content == "u1" })
        assertEquals("u2", messages.last { it.role == Role.USER }.content)
    }

    @Test
    fun `run still delivers tokens through callback`() = runBlocking {
        val client = StreamingClient(listOf(listOf("a", "b") to LlmResponse("ab")))
        val agent: Agent = ReActAgent(client, ToolRegistry())
        val tokens = mutableListOf<String>()

        val result = agent.run("question", onToken = { tokens += it })

        assertEquals(listOf("a", "b"), tokens)
        assertEquals("ab", result.answer)
    }
}
