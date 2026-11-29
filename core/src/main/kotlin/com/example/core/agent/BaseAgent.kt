package com.example.core.agent
import com.example.core.context.ContextPolicy
import com.example.core.llm.LlmClient
import com.example.core.llm.LlmResponse
import com.example.core.llm.LlmStreamEvent
import com.example.core.message.ToolCall
import kotlinx.coroutines.flow.Flow
import com.example.core.message.Message
import com.example.core.tool.Tool
import com.example.core.tool.ToolResult

abstract class BaseAgent(
    protected val client: LlmClient,
    protected val tools: List<Tool>,
    protected val contextBudget: ContextPolicy.Budget = ContextPolicy.Budget(maxTokens = 32_000),
    protected val maxSteps: Int = 8,
) : Agent {

    protected fun fitContext(messages: List<Message>): List<Message> =
        ContextPolicy.fit(messages, contextBudget)

    protected fun chat(messages: List<Message>, onToken: (String) -> Unit): LlmResponse =
        client.chat(messages, tools.map { it.spec }, onToken)

    protected fun chatStream(messages: List<Message>): Flow<LlmStreamEvent> =
        client.chatStream(messages, tools.map { it.spec })

    protected fun executeTool(call: ToolCall): ToolResult =
        tools.firstOrNull { it.spec.name == call.name }?.execute(call.arguments)
            ?: ToolResult(false, "Unknown tool: ${call.name}")
}
