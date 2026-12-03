package com.example.core.agent.subagent

import com.example.core.agent.ReActAgent
import com.example.core.context.ContextPolicy
import com.example.core.llm.LlmClient
import com.example.core.message.Message
import com.example.core.message.Role
import com.example.core.tool.Tool
import com.example.core.tool.ToolFailure
import com.example.core.tool.ToolRegistry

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
    /**
     * 只读命令的 shell 包装：给定原文，返回可直接执行的等价形式；null 表示不包装。
     *
     * `run_command` 以 argv 执行、不经过 shell，`find ... | wc -l` 这类只读管道会被
     * 它的 shell 语法检查整条拒掉。命令集与管道是否安全由宿主判定（IDE 侧是
     * `CommandGuards.readOnlyShellWrap`），core 只负责在 [readOnlyCommandGuard] 放行后替换命令。
     */
    private val readOnlyShellWrap: ((String) -> String?)? = null,
    /**
     * 宿主的共享规则：语气、安全边界、引用格式、项目规范这类「与角色无关」的规矩。
     *
     * 子代理看不到主对话的 system 提示词，用户和项目级的约定只能由这里补进去。
     * 用 lambda 而不是 String：设置改了之后，下一个子代理会话就该拿到新内容，
     * 不必等宿主把派发器重建一遍。
     *
     * 由核心决定「怎么拼」（接在角色段之后、包在 `<shared_rules>` 里），由宿主决定「给什么」：
     * 编排器专属的规则（派发、计划、todo）必须由宿主挡在外面——子代理没有那些工具，
     * 给了只会得到一串它做不到的指令。
     */
    private val sharedRules: () -> String = { "" },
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
            // 只读管道（`find ... | wc -l`）按 argv 执行会整条失败：宿主给出等价的可执行形式
            // 时换成它。校验仍在上方——包装里的每一段都已过白名单。
            val wrapped = command?.let { readOnlyShellWrap?.invoke(it) }
            tool.handler(if (wrapped == null) args else args + (COMMAND_ARG to wrapped))
        })
    }
    /** 提示词里统一的路径基准：子代理拿不到 `<turn_context>`，根目录只能从这句话来。 */
    val rootNote: String
        get() = rootPath?.takeIf { it.isNotBlank() }
            ?.let { "项目根目录：$it（工具里的相对路径都以它为基准，cwd 通常不用传）" }
            ?: "所有路径都相对于项目根目录"

    /**
     * 子代理的系统提示词 = 角色段 + 共享段。
     *
     * 顺序固定：角色段的末尾是交付格式，共享段必须排在它之后，不能插进格式说明中间，
     * 否则模型会把格式要求只当作上一段内容的一部分。共享段为空时保持原文不变，
     * 不输出空标签。
     */
    fun systemPromptFor(rolePrompt: String): String {
        val shared = sharedRules().trim()
        if (shared.isEmpty()) return rolePrompt
        return rolePrompt.trimEnd() + "\n\n<shared_rules>\n" + SHARED_ADAPTER + "\n" + shared + "\n</shared_rules>"
    }

    /**
     * 按类型建一个可续聊的子代理会话。
     *
     * 工具表在这里就裁好并注册进独立 registry：会话后续的每一轮都复用同一份工具与 agent 实例，
     * 与主对话按会话复用 agent 同一口径（工具缓存、步数状态都留在这一份里）。
     *
     * [history] 为空表示首轮，用 `system + user(prompt)` 起头；恢复时由宿主传完整历史（含 system）。
     */
    fun startSession(
        type: SubAgentType,
        request: SubAgentRequest,
        sessionId: String,
        systemPrompt: String,
        history: List<Message> = emptyList(),
        /**
         * 覆盖类型的软上限；null = 用 [SubAgentType.softSteps]。
         *
         * 规划节点要读到入口文件才写得准：默认 8 步实测只够列目录（见 PlanNode）。
         * 只覆盖这一次会话，普通 explorer 派发仍按 8 步收敛。
         */
        softSteps: Int? = null,
        /** 软上限后给模型的话；null = 用该类型的通用文案（见 `ReActAgent`）。 */
        convergeHint: String? = null,
    ): SubAgentSession {
        val registry = ToolRegistry().also { target -> toolsFor(type).forEach(target::register) }
        val agent = ReActAgent(
            client,
            registry,
            budget,
            maxSteps = type.maxSteps,
            softSteps = softSteps ?: type.softSteps,
            // 只读型子代理在工具层兜底：工具表万一被配置改宽，写操作仍然执行不了。
            readOnlyTools = type.readOnly,
            // 只读子代理放行 run_command，但每条命令都要过宿主给的只读守卫；
            // 没有守卫就不放行，避免出现「工具在、却没人校验命令」的窗口。
            readOnlyShell = type.readOnly && readOnlyCommandGuard != null,
            // 只读探索到软上限后收窄工具表：它是「扫完再写报告」的活，
            // 继续放行 search / find 只会把剩余步数花在扩范围上，到硬上限被截断（详见 ReActAgent）。
            convergeAfterSoftSteps = type.readOnly,
            // 规划类调用方可以换掉「按交付格式输出报告」：它交的不是报告，是计划清单。
            convergeHint = convergeHint,
            // 同一批里多条命令能否并发，取决于它们是不是只读。
            readOnlyCommandGuard = readOnlyCommandGuard,
        )
        // 恢复时宿主传的是落盘历史（不含 system）：系统提示词必须在这里补在最前面，
        // 否则恢复出来的子代理会丢掉角色设定与工具约定，接着聊的语气和边界全变。
        val messages = when {
            history.isEmpty() -> listOf(Message.system(systemPrompt), Message.user(request.prompt()))
            history.first().role == Role.SYSTEM -> history
            else -> listOf(Message.system(systemPrompt)) + history
        }
        return SubAgentSession(sessionId, type, request, agent, messages)
    }

    private companion object {
        /** `run_command` 的命令参数名：与工具声明一致。 */
        const val COMMAND_ARG = "command"

        /**
         * 共享段前的适配句：主对话那套规矩里含有「先问用户/先确认」的要求。
         *
         * 子代理看不到用户，没有这个转换就会停在那里等一个永远不会来的回答；
         * 也不能让它自作主张——正确的出口是把问题写进报告，由编排器转达。
         */
        const val SHARED_ADAPTER =
            "以下规矩同样适用于子代理；但「问用户 / 请用户确认」一律换成写进最终报告、由编排器转达——子代理看不到用户。"
    }
}
