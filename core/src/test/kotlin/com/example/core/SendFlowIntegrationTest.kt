package com.example.core

import com.example.core.agent.ReActAgent
import com.example.core.llm.LlmClient
import com.example.core.llm.LlmResponse
import com.example.core.message.Message
import com.example.core.message.ToolCall
import com.example.core.tool.ToolRegistry
import com.example.core.tool.ToolSpec
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SendFlowIntegrationTest {

    private class FakeClient : LlmClient {
        var callCount = 0
        override fun chat(messages: List<Message>, tools: List<ToolSpec>, onToken: (String) -> Unit): LlmResponse {
            callCount++
            // 第一次请求应带上自动注册的工具
            if (callCount == 1) {
                assertTrue(tools.any { it.name == "greet" }, "SPI 注册的工具应出现在请求中")
                onToken("调用工具中...")
                return LlmResponse("", listOf(ToolCall("1", "greet", """{"who":"bob"}""")))
            }
            onToken("回答完成")
            return LlmResponse("最终答案")
        }
    }

    @Test
    fun `send flow works end to end`() {
        val client = FakeClient()
        val registry = ToolRegistry()
        registry.autoRegister(TestContext)

        val agent = ReActAgent(client, registry)
        val result = agent.run("问题", emptyList())

        assertEquals(2, client.callCount)
        assertTrue(result.messages.any { it.role == com.example.core.message.Role.TOOL && it.content == "hi bob" })
        assertEquals("最终答案", result.answer)
    }
}
