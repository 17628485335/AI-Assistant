package com.example.core.agent
import com.example.core.context.ContextPolicy
import com.example.core.context.TokenCounter
import com.example.core.llm.CANCELED_MESSAGE
import com.example.core.llm.LlmClient
import com.example.core.llm.LlmResponse
import com.example.core.llm.LlmRetryNotice
import com.example.core.llm.LlmStreamEvent
import com.example.core.message.ToolCall
import kotlinx.coroutines.CancellationException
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

    /**
     * 用户是否已经请求停止本轮（见 [cancel]）。
     *
     * 同一份 agent 会被同一会话反复复用，所以每次新请求开始时要清掉（见 [ReActAgent.runStream]）。
     */
    @Volatile
    protected var canceled: Boolean = false
        private set

    override fun cancel() {
        canceled = true
        // 关流是关键：等首个 token 的那几十秒里，循环一事件都没有，光靠标记停不下来。
        client.cancelStream()
    }

    /** 取消检查点：每个可能长时间等待的位置前面都要过一次。 */
    protected fun checkCanceled() {
        if (canceled) throw CancellationException(CANCELED_MESSAGE)
    }

    /** 新一轮开始前清掉上一轮的取消标记（同一份 agent 会被同一会话反复复用）。 */
    protected fun resetCancellation() {
        canceled = false
    }

    protected fun chat(messages: List<Message>, onToken: (String) -> Unit): LlmResponse =
        client.chat(messages, tools.map { it.spec }, onToken)

    protected fun chatStream(messages: List<Message>): Flow<LlmStreamEvent> =
        chatStream(messages, tools.map { it.spec })

    /**
     * 指定工具表的一轮请求：传空表就是「这一轮不允许调用任何工具」。
     *
     * 收尾轮必须走这条口子，而不是只靠提示词劝阻：实测子代理第 12 步被提示「不要再调用工具」后
     * 仍在要 search_code / read_file，正文为空——正文一空，上层就把十几步的取证判成「没有结论」。
     */
    protected fun chatStream(messages: List<Message>, toolSpecs: List<ToolSpec>): Flow<LlmStreamEvent> =
        client.chatStream(messages, toolSpecs)

    protected fun executeTool(call: ToolCall): ToolResult =
        // 调用 id 一并传下去：需要「我是哪一次调用」的工具从 ToolCallScope 取
        //（如 dispatch_subagent 拿它当子代理会话 id，界面据此把卡片与会话对上）。
        tools.firstOrNull { it.spec.name == call.name }?.execute(call.arguments, call.id)
            ?: ToolResult(false, "Unknown tool: ${call.name}")
}
