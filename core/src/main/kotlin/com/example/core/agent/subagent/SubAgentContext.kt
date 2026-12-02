package com.example.core.agent.subagent

import com.example.core.agent.ReActAgent
import com.example.core.context.ContextPolicy
import com.example.core.llm.LlmClient
import com.example.core.message.Message
import com.example.core.tool.Tool
import com.example.core.tool.ToolFailure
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
    /**
     * 命令级只读守卫：返回 null 放行，否则是拒绝原因。
     *
     * 只读子代理的 `run_command` 全靠它把关——工具名在白名单里不等于命令只读：
     * `find . -delete`、`git checkout .` 与 `grep -rn` 用的是同一个工具。
     * 为 null 时不下发只读子代理的 `run_command`：工具在、却永远执行不了，
     * 只会诱发模型换参数重试，不如干脆看不到。
     */
    private val readOnlyCommandGuard: ((String) -> String?)? = null,
) {

    fun toolsFor(type: SubAgentType): List<Tool> =
        available
            .filter { tool ->
                if (tool.spec.name !in type.allowedTools || tool.spec.name == DISPATCH_SUBAGENT_TOOL) {
                    return@filter false
                }
                // 没有守卫就裁掉只读子代理的 shell：能看见却永远执行不了，比看不见更贵。
                !(type.readOnly && tool.spec.name == RUN_COMMAND_TOOL && readOnlyCommandGuard == null)
            }
            .map { guardCommand(it, type) }
            // 只装饰真正下发的工具：被裁掉的写工具不必读一遍文件。
            .map(decorate)

    /**
     * 给只读子代理下发的 `run_command` 套一层命令级守卫。
     *
     * 守卫包在工具外面而不是写进 `RunCommandTool`：同一个工具实例被主 agent 与 executor
     * 共用，一旦把只读约束写进工具本身，正常改代码的那条路也会被一起卡住。
     */
    private fun guardCommand(tool: Tool, type: SubAgentType): Tool {
        val guard = readOnlyCommandGuard ?: return tool
        if (!type.readOnly || tool.spec.name != RUN_COMMAND_TOOL) return tool
        return tool.copy(handler = { args ->
            val command = args[COMMAND_ARG] as? String
            guard(command.orEmpty())?.let { throw ToolFailure(it) }
            tool.handler(args)
        })
    }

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
            // 只读子代理放行 run_command，但每条命令都要过宿主给的只读守卫；
            // 没有守卫就不放行，避免出现「工具在、却没人校验命令」的窗口。
            readOnlyShell = type.readOnly && readOnlyCommandGuard != null,
        )
        runBlocking {
            agent.runStream(listOf(Message.system(systemPrompt), Message.user(userPrompt)))
                .collect { trace.record(it) }
        }
        return trace
    }

    private companion object {
        /** `run_command` 的命令参数名：与工具声明一致。 */
        const val COMMAND_ARG = "command"
    }
}
