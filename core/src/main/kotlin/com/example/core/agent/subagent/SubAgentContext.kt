package com.example.core.agent.subagent

import com.example.core.agent.ReActAgent
import com.example.core.context.ContextPolicy
import com.example.core.llm.LlmClient
import com.example.core.message.Message
import com.example.core.tool.Tool
import com.example.core.tool.ToolRegistry
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.runBlocking

/**
 * 一次派发可用的资源：模型客户端、上下文预算、父 agent 的工具表与项目根目录。
 *
 * 工具按 [SubAgentType.allowedTools] 重新过滤后注册成一份独立的 [ToolRegistry]：
 * 子代理看不到父 agent 的对话历史，也不该看到父 agent 的全部工具
 * （写工具只交给 executor，递归派发一律不给）。工具实例本身无状态（handler 与 project 绑定），
 * 直接复用父 agent 的那批即可，不需要重建。
 *
 * [decorate] 由宿主提供：它给下发的工具套上一层改写（如写工具的前后快照），
 * 子代理在独立上下文里的改动才能随工具结果回到主对话的变更卡片。
 */
class SubAgentContext(
    private val client: LlmClient,
    private val budget: ContextPolicy.Budget,
    private val available: List<Tool>,
    val rootPath: String? = null,
    private val decorate: (Tool) -> Tool = { it },
) {

    fun toolsFor(type: SubAgentType): List<Tool> =
        available
            .filter { it.spec.name in type.allowedTools && it.spec.name != DISPATCH_SUBAGENT_TOOL }
            // 只装饰真正下发的工具：被裁掉的写工具不必读一遍文件。
            .map(decorate)

    /** 提示词里统一的路径基准：子代理拿不到 `<turn_context>`，根目录只能从这句话来。 */
    val rootNote: String
        get() = rootPath?.takeIf { it.isNotBlank() }
            ?.let { "项目根目录：$it（工具里的相对路径都以它为基准，cwd 通常不用传）" }
            ?: "所有路径都相对于项目根目录"

    /**
     * 在独立上下文里跑一轮子代理对话，并把过程记进 [SubAgentTrace]。
     *
     * 这里用 `runBlocking`：调用方是工具的同步 handler，本身就跑在 IO 线程上；
     * 子代理的 flow 另起调度器（`flowOn(Dispatchers.IO)`），不会与当前线程互相等死。
     */
    fun run(type: SubAgentType, systemPrompt: String, userPrompt: String): SubAgentTrace {
        val trace = SubAgentTrace(type)
        val registry = ToolRegistry().also { target -> toolsFor(type).forEach(target::register) }
        val agent = ReActAgent(
            client,
            registry,
            budget,
            maxSteps = type.maxSteps,
            softSteps = type.softSteps,
            // 只读型子代理在工具层兜底：工具表万一被配置改宽，写操作仍然执行不了。
            readOnlyTools = type.readOnly,
        )
        runBlocking {
            agent.runStream(listOf(Message.system(systemPrompt), Message.user(userPrompt)))
                .collect { trace.record(it) }
        }
        return trace
    }
}
