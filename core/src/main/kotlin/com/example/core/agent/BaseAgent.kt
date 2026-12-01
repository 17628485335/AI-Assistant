package com.example.core.agent
import com.example.core.context.ContextPolicy
import com.example.core.context.TokenCounter
import com.example.core.llm.LlmClient
import com.example.core.llm.LlmResponse
import com.example.core.llm.LlmRetryNotice
import com.example.core.llm.LlmStreamEvent
import com.example.core.message.ToolCall
import kotlinx.coroutines.flow.Flow
import com.example.core.message.Message
import com.example.core.tool.Tool
import com.example.core.tool.ToolResult
import com.example.core.tool.ToolSpec

abstract class BaseAgent(
    protected val client: LlmClient,
    protected val tools: List<Tool>,
    protected val contextBudget: ContextPolicy.Budget = ContextPolicy.Budget(maxTokens = 32_000),
    protected val maxSteps: Int = 8,
) : Agent {

    /** tools 数组每个请求都要重发，估算上下文时计入（见 [Agent.toolSchemaTokens]）。 */
    override fun toolSchemaTokens(): Int =
        TokenCounter.estimateTools(tools.map { it.spec }, contextBudget.model)

    override fun toolSpecs(): List<ToolSpec> = tools.map { it.spec }

    /** 转给模型客户端：子代理与父 agent 共用同一份 client，所以两边都能收到。 */
    override fun setRetryListener(listener: ((LlmRetryNotice) -> Unit)?) {
        client.setRetryListener(listener)
    }

    protected fun chat(messages: List<Message>, onToken: (String) -> Unit): LlmResponse =
        client.chat(messages, tools.map { it.spec }, onToken)

    protected fun chatStream(messages: List<Message>): Flow<LlmStreamEvent> =
        client.chatStream(messages, tools.map { it.spec })

    protected fun executeTool(call: ToolCall): ToolResult =
        tools.firstOrNull { it.spec.name == call.name }?.execute(call.arguments)
            ?: ToolResult(false, "Unknown tool: ${call.name}")
}
