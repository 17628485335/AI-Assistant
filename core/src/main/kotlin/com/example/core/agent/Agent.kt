package com.example.core.agent

import com.example.core.llm.LlmRetryNotice
import com.example.core.message.Message
import com.example.core.message.Role
import com.example.core.tool.ToolSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

interface Agent {

    /**
     * 安装模型请求重试的通知器；null = 移除。
     *
     * 默认空实现：不关心进度的 Agent（测试替身、旁路 agent）直接忽略。
     * 回调收到通知表示即将退避等待，收到 null 表示等待结束、准备重发。
     * 回调跑在请求线程上，实现必须自行切到 UI 线程。
     */
    fun setRetryListener(listener: ((LlmRetryNotice?) -> Unit)?) {}

    /**
     * 设置本轮是否授予 `dispatch_subagent`（取值见 [DispatchPolicy]）。
     *
     * 每轮请求前由宿主按任务形状设置，与 [setRetryListener] 同一口径。
     * 默认空实现：不派子代理的 Agent（子代理自己、测试替身）直接忽略。
     */
    fun setDispatchPolicy(policy: DispatchPolicy) {}

    /**
     * 安装本轮危险命令的审批通道；null = 移除。
     *
     * 默认空实现：不执行 shell 的 Agent（测试替身、纯规划节点）不需要它。
     * 真实实现必须在每次请求前重装，并在收尾时摘掉——见 [CommandApprovalHandler]。
     */
    fun setCommandApprovalHandler(handler: CommandApprovalHandler?) {}

    /**
     * 开启新一轮：宿主在挂停止句柄之前调用，清掉上一轮的取消状态。
     *
     * 默认空实现：不复用连接状态、也不关心停止的 Agent 无需处理。
     * 真实实现必须在这里清，而不是等 runStream 启动再清——否则「发送后立刻点停止」
     * 会被流启动时的重置吃掉，用户点了却照常跑。
     */
    fun beginTurn() {}

    /**
     * 让当前这一轮尽快停下。
     *
     * 默认空实现：不持有外部连接的 Agent（测试替身）无需实现。
     * 真实实现要做两件事：标记「已取消」让循环在下一个检查点退出，
     * 并关掉正在读的响应流——只标记是等不到中断的，首个 token 到达之前根本没有任何事件可检查。
     */
    fun cancel() {}

    /**
     * 每次请求随 tools 字段重发的工具声明开销（token）。
     *
     * 界面在发请求前估算上下文用量时必须把它算进去：只算 messages 会低估几个千 token，
     * 显示的用量会低于实际发出量。
     */
    fun toolSchemaTokens(): Int = 0

    /**
     * 本次请求随 tools 字段发出的工具声明。
     *
     * 旁路请求（如轮末的下一句预测）要和主请求共用一份缓存前缀，tools 必须逐字节相同——
     * 它也是前缀的一部分，少一个工具整段命中就没了。
     */
    fun toolSpecs(): List<ToolSpec> = emptyList()

    /** 追加式入口：把 [userInput] 包装成 user 消息追加到 [initialContext] 之后。 */
    fun run(
        userInput: String,
        initialContext: List<Message> = emptyList(),
        onToken: (String) -> Unit = {},
    ): AgentResult

    fun runStream(
        userInput: String,
        initialContext: List<Message> = emptyList(),
    ): Flow<AgentStreamEvent> = flow {
        val tokens = mutableListOf<String>()
        val result = run(userInput, initialContext) { tokens += it }
        tokens.forEach { emit(AgentStreamEvent.Token(it)) }
        emit(AgentStreamEvent.Complete(result))
    }

    /**
     * 完整上下文入口：直接使用调用方组装好的消息序列（system + 历史 + 本轮 user），
     * 最后一条必须是 user 消息，agent 不再自行追加。
     *
     * 默认实现拆出最后一条 user 走旧入口，便于只实现了追加式 API 的 Agent 复用。
     */
    fun run(messages: List<Message>, onToken: (String) -> Unit = {}): AgentResult {
        val last = messages.lastOrNull()
        if (last == null || last.role != Role.USER) return AgentResult(messages.toList(), "", 0)
        return run(last.content.orEmpty(), messages.dropLast(1), onToken)
    }

    fun runStream(messages: List<Message>): Flow<AgentStreamEvent> = flow {
        val tokens = mutableListOf<String>()
        val result = run(messages) { tokens += it }
        tokens.forEach { emit(AgentStreamEvent.Token(it)) }
        emit(AgentStreamEvent.Complete(result))
    }
}
