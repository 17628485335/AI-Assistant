package com.example.core
import com.example.core.agent.Agent
import com.example.core.agent.ReActAgent
import com.example.core.llm.LlmClient
import com.example.core.llm.LlmResponse
import com.example.core.message.Role
import com.example.core.message.ToolCall
import com.example.core.message.Message
import com.example.core.tool.ToolFailure
import com.example.core.tool.ToolSpec
import com.example.core.tool.ToolRegistry

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReActAgentTest {

    private class FakeClient(private val responses: List<LlmResponse>) : LlmClient {
        var callCount = 0
        val receivedMessages = mutableListOf<List<Message>>()

        override fun chat(messages: List<Message>, tools: List<ToolSpec>, onToken: (String) -> Unit): LlmResponse {
            receivedMessages.add(messages.toList())
            return responses.getOrNull(callCount++) ?: LlmResponse("done")
        }
    }

    @Test
    fun `stops when no tool calls`() {
        val client = FakeClient(listOf(LlmResponse("answer")))
        val agent: Agent = ReActAgent(client, ToolRegistry())

        val result = agent.run("question")

        assertEquals("answer", result.answer)
        assertEquals(1, client.callCount)
        assertEquals(1, result.steps)
        // 最终回答也要作为 AIMessage 写进对话，否则下一轮请求的历史里会缺少上一轮的回答。
        assertEquals(Role.ASSISTANT, result.messages.last().role)
        assertEquals("answer", result.messages.last().content)
    }

    @Test
    fun `executes tool calls in sequence`() {
        val registry = ToolRegistry()
        var executed = false
        registry.register(
            ToolSpec("echo", "Echo text", mapOf("text" to ToolSpec.ParameterSpec())),
        ) { args ->
            executed = true
            "echo: ${args["text"]}"
        }

        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "echo", """{"text":"hello"}"""))),
                LlmResponse("final answer"),
            ),
        )
        val agent: Agent = ReActAgent(client, registry)

        val result = agent.run("question")

        assertTrue(executed)
        assertEquals("final answer", result.answer)
        assertEquals(2, client.callCount)
        assertTrue(result.messages.any { it.role == Role.TOOL && it.content == "echo: hello" })
    }

    @Test
    fun `respects max steps`() {
        val infiniteTool = LlmResponse("", listOf(ToolCall("1", "unknown", "{}")))
        val client = FakeClient(List(20) { infiniteTool })
        val agent: Agent = ReActAgent(client, ToolRegistry(), maxSteps = 3)

        val result = agent.run("question")

        assertEquals(3, result.steps)
        assertEquals(3, client.callCount)
    }

    @Test
    fun `stops repeating when tool output never changes`() {
        val registry = ToolRegistry()
        var executed = 0
        registry.register(
            ToolSpec("poll", "Poll endpoint", mapOf("q" to ToolSpec.ParameterSpec())),
        ) { _ ->
            // 参数每轮都不同（绕过「完全相同调用」的去重），但输出结构一模一样。
            // 数字会被指纹归一化掉，因此这仍然是「没有新信息」。
            executed++
            "http=404 time=${executed}.123456 0000000 { \"timestamp\": 17960089$executed }"
        }
        // 5 轮工具调用后判定死循环，第 6 轮强制总结。
        val client = FakeClient(List(5) { i -> LlmResponse("", listOf(ToolCall("$i", "poll", """{"q":"$i"}"""))) })
        val agent: Agent = ReActAgent(client, registry, maxSteps = 25, softSteps = 15)

        val result = agent.run("question")

        assertEquals(5, executed)
        assertEquals(6, result.steps)
        assertEquals(6, client.callCount)
        // 收尾轮要求「只总结、不执行工具」。
        assertTrue(client.receivedMessages.last().any { it.content?.contains("本轮必须结束") == true })
        assertEquals("done", result.answer)
    }

    @Test
    fun `soft step limit asks to converge before the hard cap`() {
        val infinite = LlmResponse("", listOf(ToolCall("1", "unknown", "{}")))
        val client = FakeClient(List(20) { infinite })
        val agent: Agent = ReActAgent(client, ToolRegistry(), maxSteps = 10, softSteps = 3)

        agent.run("question")

        // 前两轮不注入提示，第 3 轮开始要求收敛。
        assertTrue(client.receivedMessages[1].none { it.content?.contains("先回顾已有输出") == true })
        assertTrue(client.receivedMessages[2].any { it.content?.contains("先回顾已有输出") == true })
    }

    @Test
    fun `tool failure is reported with ok false`() {
        val registry = ToolRegistry()
        registry.register(
            ToolSpec("boom", "Fails", emptyMap()),
        ) { throw ToolFailure("exitCode=1\n编译失败") }

        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "boom", "{}"))),
                LlmResponse("换个思路"),
            ),
        )
        val agent: Agent = ReActAgent(client, registry)

        val result = agent.run("question")

        // 失败内容原样进入 tool 消息，不带 "Tool 'x' failed:" 前缀。
        assertTrue(result.messages.any { it.role == Role.TOOL && it.content == "exitCode=1\n编译失败" })
        assertEquals("换个思路", result.answer)
    }

    @Test
    fun `reports tool execution failure`() {
        val client = FakeClient(
            listOf(
                LlmResponse("", listOf(ToolCall("1", "missing", "{}"))),
                LlmResponse("ok"),
            ),
        )
        val agent: Agent = ReActAgent(client, ToolRegistry())

        val result = agent.run("question")

        assertTrue(result.messages.any { it.content?.contains("Unknown tool") == true })
    }
}
