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
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

/** 危险命令审批：卡片必须先上屏、决定回来之前命令一定不能启动。 */
class CommandApprovalTest {

    /** 测试里最多两次请求（工具轮 + 收尾轮），第二次直接返回正文。 */
    private class TwoRoundClient(
        private val toolResponse: LlmResponse,
    ) : LlmClient {
        var calls = 0
        val requests = mutableListOf<List<Message>>()

        override fun chat(messages: List<Message>, tools: List<ToolSpec>, onToken: (String) -> Unit): LlmResponse =
            error("ReActAgent should use chatStream")

        override fun chatStream(messages: List<Message>, tools: List<ToolSpec>): Flow<LlmStreamEvent> = flow {
            requests += messages.toList()
            calls++
            emit(
                LlmStreamEvent.Complete(
                    if (calls == 1) toolResponse else LlmResponse("done"),
                ),
            )
        }
    }

    private fun commandTool(executions: AtomicInteger): ToolRegistry {
        val registry = ToolRegistry()
        registry.register(
            ToolSpec(
                "run_command",
                "Run a command",
                mapOf("command" to ToolSpec.ParameterSpec()),
            ),
        ) { args ->
            executions.incrementAndGet()
            "ran: ${args["command"]}"
        }
        return registry
    }

    private fun toolCall(): LlmResponse = LlmResponse(
        "",
        listOf(ToolCall("cmd-1", "run_command", """{"command":"rm -rf build"}""")),
    )

    private fun agent(client: LlmClient, executions: AtomicInteger): ReActAgent = ReActAgent(
        client,
        commandTool(executions),
        dangerousCommandGuard = { command -> if (command.startsWith("rm")) "删除文件" else null },
    )

    @Test
    fun `allows only after the approval event reaches the host`() = runBlocking {
        val executions = AtomicInteger(0)
        val client = TwoRoundClient(toolCall())
        val agent = agent(client, executions)
        agent.setCommandApprovalHandler { request ->
            // 决定送回来之前，工具不能已经跑过。
            assertEquals(0, executions.get())
            assertEquals("rm -rf build", request.command)
            assertEquals("删除文件", request.reason)
            assertEquals("cmd-1", request.callId)
            CommandDecision.ALLOW
        }

        val events = agent.runStream("question").toList()

        assertEquals(1, executions.get())
        val requestIndex = events.indexOfFirst { it is AgentStreamEvent.CommandApprovalRequested }
        val executedIndex = events.indexOfFirst { it is AgentStreamEvent.ToolExecuted && it.name == "run_command" }
        assertTrue(requestIndex >= 0)
        assertTrue(executedIndex > requestIndex)
        assertEquals(2, client.calls)
    }

    @Test
    fun `skip leaves a result for the model without running the command`() = runBlocking {
        val executions = AtomicInteger(0)
        val agent = agent(TwoRoundClient(toolCall()), executions)
        agent.setCommandApprovalHandler { CommandDecision.SKIP }

        val events = agent.runStream("question").toList()

        assertEquals(0, executions.get())
        val result = events.filterIsInstance<AgentStreamEvent.ToolExecuted>().single()
        assertFalse(result.ok)
        assertTrue(result.content.contains("跳过"))
        assertEquals("done", (events.last() as AgentStreamEvent.Complete).result.answer)
    }

    @Test
    fun `cancel stops the round without waiting for another user message`() = runBlocking {
        val executions = AtomicInteger(0)
        val agent = agent(TwoRoundClient(toolCall()), executions)
        agent.setCommandApprovalHandler { CommandDecision.CANCEL }

        val events = agent.runStream("question").toList()

        assertEquals(0, executions.get())
        val result = events.filterIsInstance<AgentStreamEvent.ToolExecuted>().single()
        assertFalse(result.ok)
        assertTrue(result.content.contains("取消"))
        val complete = events.last() as AgentStreamEvent.Complete
        assertFalse(complete.result.awaitingUserInput)
        assertTrue(complete.result.answer.contains("取消"))
        // 点取消就结束本轮，不会再给模型一次请求去收尾。
        assertEquals(1, (events.filterIsInstance<AgentStreamEvent.LlmCallStarted>()).size)
    }
}
