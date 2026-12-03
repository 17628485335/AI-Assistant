package com.example.core.agent

import com.example.core.llm.LlmClient
import com.example.core.llm.LlmResponse
import com.example.core.llm.LlmStreamEvent
import com.example.core.message.Message
import com.example.core.message.ToolCall
import com.example.core.tool.ToolSpec
import com.example.core.tool.ToolRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 派发策略与工具表：框架授予什么，模型就只能用什么。
 *
 * 提示词只负责「什么时候派」，真正的门禁在这里——判成单点任务时本轮干脆不声明
 * [com.example.core.agent.subagent.DISPATCH_SUBAGENT_TOOL]，模型就算想派也调不到。
 */
class DispatchToolTableTest {

    private class ToolRecordingClient(
        private val rounds: List<LlmResponse>,
    ) : LlmClient {
        var callCount = 0
        val toolNames = mutableListOf<List<String>>()

        override fun chat(messages: List<Message>, tools: List<ToolSpec>, onToken: (String) -> Unit): LlmResponse =
            error("ReActAgent should use chatStream")

        override fun chatStream(messages: List<Message>, tools: List<ToolSpec>): Flow<LlmStreamEvent> = flow {
            toolNames += tools.map { it.name }
            emit(LlmStreamEvent.Complete(rounds[callCount++]))
        }
    }

    private fun registry(thenAnswer: () -> String = { "done" }): ToolRegistry = ToolRegistry().apply {
        register(
            ToolSpec(
                "dispatch_subagent",
                "dispatch",
                mapOf("type" to ToolSpec.ParameterSpec(), "task" to ToolSpec.ParameterSpec()),
            ),
        ) { "explorer 报告" }
        register(ToolSpec("read_file", "read", mapOf("path" to ToolSpec.ParameterSpec()))) { "文件内容" }
        register(ToolSpec("search_code", "search", mapOf("query" to ToolSpec.ParameterSpec()))) { "搜索结果" }
        register(ToolSpec("echo", "echo")) { thenAnswer() }
    }

    @Test
    fun `forbidden policy keeps the table byte stable and blocks execution`() = runBlocking {
        // 前缀缓存要求 tools 逐字节稳定：禁用派发只改执行层，不改声明。
        val client = ToolRecordingClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "dispatch_subagent", """{"type":"explorer","task":"x"}"""))),
                LlmResponse("最终答案"),
            ),
        )
        val agent = ReActAgent(client, registry())
        assertTrue(agent.toolSpecs().any { it.name == "dispatch_subagent" })

        agent.setDispatchPolicy(DispatchPolicy.FORBIDDEN)

        assertTrue(agent.toolSpecs().any { it.name == "dispatch_subagent" })

        val events = agent.runStream("这个类有什么 bug").toList()

        // 声明里还在，但每一步发出的工具表与禁用前逐字节相同。
        assertTrue(client.toolNames.all { it.any { name -> name == "dispatch_subagent" } })
        val executed = events.filterIsInstance<AgentStreamEvent.ToolExecuted>().single()
        assertFalse(executed.ok)
        assertTrue(executed.content.contains("没有授予派发"))
    }

    @Test
    fun `allowed policy keeps the tool declared`() = runBlocking {
        val client = ToolRecordingClient(listOf(LlmResponse("直接回答")))
        val agent = ReActAgent(client, registry())
        agent.setDispatchPolicy(DispatchPolicy.ALLOWED)

        agent.runStream("全项目排查一下").toList()

        assertTrue(client.toolNames.single().any { it == "dispatch_subagent" })
    }

    @Test
    fun `soft step limit keeps the table stable and blocks expand tools`() = runBlocking {
        // explorer 的处境：步骤快用完时再给它 search/list_directory，它就会继续扩范围，
        // 到硬上限被截断。软上限之后这些调用必须拿不到结果——但声明要留着，否则前缀缓存整段作废。
        val client = ToolRecordingClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "search_code", """{"query":"a"}"""))),
                LlmResponse("", listOf(ToolCall("2", "search_code", """{"query":"b"}"""))),
                LlmResponse("", listOf(ToolCall("3", "search_code", """{"query":"c"}"""))),
                LlmResponse("结论"),
            ),
        )
        val agent = ReActAgent(
            client = client,
            registry = registry(),
            maxSteps = 4,
            softSteps = 3,
            convergeAfterSoftSteps = true,
            readOnlyTools = true,
        )

        val events = agent.runStream("摸清这个模块").toList()

        // 每一步的工具表逐字节相同（收尾轮按设计置空，单独排除）：收窄只发生在执行层。
        assertTrue(client.toolNames.size >= 3)
        assertTrue(client.toolNames[0] == client.toolNames[1])
        assertTrue(client.toolNames[1] == client.toolNames[2])
        assertTrue(client.toolNames[2].contains("search_code"))
        assertTrue(client.toolNames[2].contains("read_file"))
        // 软上限后的那条 search 被拦下，回执说明扩范围已关闭。
        val blocked = events.filterIsInstance<AgentStreamEvent.ToolExecuted>()
            .filter { it.name == "search_code" && !it.ok }
        assertTrue(blocked.isNotEmpty())
        assertTrue(blocked.last().content.contains("软上限"))
    }
}
