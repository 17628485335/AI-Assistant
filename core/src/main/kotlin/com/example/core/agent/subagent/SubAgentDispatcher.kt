package com.example.core.agent.subagent

import com.example.core.context.ContextPolicy
import com.example.core.llm.LlmClient
import com.example.core.tool.Tool

/**
 * 子代理派发入口：按 [SubAgentRequest.type] 选择策略，用独立上下文执行。
 *
 * 策略用映射表而不是 `when`：新增类型只需在这里加一行登记，漏登记时还能给出「没有这个策略」的明确报错；
 * 而 `when` 一旦漏分支，编译器只会要求在末尾补一个 else，很容易被草草写成「不支持」。
 *
 * [allowWrites] 由调用方按当前模式传入：Chat（只读）模式下只允许派生只读子代理。
 * 光靠父 agent 的只读白名单不够——派发本身不改文件，真正动手的是子代理内的写工具。
 *
 * [decorateTools] 同样是给宿主的钩子：子代理的写操作发生在独立上下文里，
 * 只有把它下发的写工具套上「前后快照」，改动才能随结果回到主对话的变更卡片。
 */
class SubAgentDispatcher(
    private val client: LlmClient,
    private val budget: ContextPolicy.Budget,
    /** 父 agent 的工具表（惰性取用：注册表在 agent 构造时还没填完）。 */
    private val availableTools: () -> List<Tool>,
    private val rootPath: String? = null,
    private val allowWrites: Boolean = true,
    /** 工具装饰器；宿主不关心就不传，子代理的行为与原来完全一致。 */
    private val decorateTools: (Tool) -> Tool = { it },
    /**
     * 命令级只读守卫：只读子代理的 `run_command` 逐条过它，返回拒绝原因或 null。
     *
     * 由宿主注入（IDE 侧是 `CommandGuards.readOnlyViolation`）：命令能不能执行取决于
     * 具体平台的命令集，core 不硬编码一份白名单；不传时只读子代理的 `run_command` 会在执行时被拒。
     */
    private val readOnlyCommandGuard: ((String) -> String?)? = null,
) {

    private val strategies: Map<SubAgentType, SubAgentStrategy> = mapOf(
        SubAgentType.EXPLORER to ExplorerSubAgent(),
        SubAgentType.EXECUTOR to ExecutorSubAgent(),
    )

    fun dispatch(request: SubAgentRequest): SubAgentResult {
        if (request.task.isBlank()) {
            return SubAgentResult.failed(request.type, "task 不能为空：写清这一步要查清/改完什么")
        }
        if (!allowWrites && !request.type.readOnly) {
            return SubAgentResult.failed(
                request.type,
                "当前是 Chat（只读）模式：只能派生 explorer。需要改代码请切到 Craft 模式再派 executor。",
            )
        }
        val strategy = strategies[request.type]
            ?: return SubAgentResult.failed(request.type, "没有登记子代理策略：${request.type.id}")
        return try {
            strategy.run(
                SubAgentContext(
                    client, budget, availableTools(), rootPath, decorateTools, readOnlyCommandGuard,
                ),
                request,
            )
        } catch (e: Exception) {
            // 子代理内部的失败不能把编排器那一轮一起崩掉：把原因带回主线，它还能换策略继续。
            SubAgentResult.failed(request.type, "子代理执行失败：${e.message ?: e.javaClass.simpleName}")
        }
    }
}
