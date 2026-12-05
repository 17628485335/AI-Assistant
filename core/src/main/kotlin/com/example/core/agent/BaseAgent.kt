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
    override fun setRetryListener(listener: ((LlmRetryNotice?) -> Unit)?) {
        client.setRetryListener(listener)
    }

    /**
     * 用户是否已经请求停止本轮（见 [cancel]）。
     *
     * 同一份 agent 会被同一会话反复复用，但清标记的时机很关键：
     * 只能由宿主在挂停止句柄前通过 [beginTurn] 清，不能在 runStream 启动时清——
     * 后者会把「发送后立刻点停止」的意图冲掉。
     */
    @Volatile
    protected var canceled: Boolean = false
        private set

    /** beginTurn / cancel / runStream 初始化三者可能跨线程同时发生，用同一把锁排开。 */
    private val turnLock = Any()

    /** 宿主已经为下一轮调用过 beginTurn：此时 runStream 初始化不能再清标记。 */
    private var turnBegun = false

    override fun beginTurn() = synchronized(turnLock) {
        turnBegun = true
        canceled = false
        client.beginTurn()
    }

    override fun cancel() {
        synchronized(turnLock) { canceled = true }
        // 关流是关键：等首个 token 的那几十秒里，循环一事件都没有，光靠标记停不下来。
        client.cancelStream()
    }

    /** 取消检查点：每个可能长时间等待的位置前面都要过一次。 */
    protected fun checkCanceled() {
        if (canceled) throw CancellationException(CANCELED_MESSAGE)
    }

    /**
     * runStream 启动时的初始化。
     *
     * 宿主已经 beginTurn 时只消费这个信号，不清状态；
     * 直接调用 runStream 的调用方（子代理、测试）没有 beginTurn，这里仍按老逻辑重置。
     */
    protected fun resetCancellation() = synchronized(turnLock) {
        if (turnBegun) {
            turnBegun = false
            return
        }
        canceled = false
        client.beginTurn()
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
