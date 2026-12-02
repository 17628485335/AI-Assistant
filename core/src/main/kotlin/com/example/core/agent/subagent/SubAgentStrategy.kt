package com.example.core.agent.subagent

/**
 * 子代理策略：一种 [SubAgentType] 对应一个实现。
 *
 * 策略只负责「用哪套提示词、怎么把执行过程收成 [SubAgentResult]」；
 * 工具裁剪、预算、步数上限由 [SubAgentContext] 按类型统一提供，
 * 所以新增类型时策略里不会出现工具名单这种与实现无关的细节。
 *
 * 系统提示词单独暴露（而不是只留在 `run` 里）：会话重启后要继续聊，
 * 必须能把同一份提示词重新拼出来，否则恢复出来的子代理会变成另一个角色。
 */
interface SubAgentStrategy {

    val type: SubAgentType

    /** 子代理的系统提示词；`{{root}}` 之类的占位由策略自己按 [SubAgentContext.rootNote] 替换。 */
    fun systemPrompt(context: SubAgentContext): String

    /** 把一次执行的记账收成结果：成功判据由类型决定（如 executor 还看验证是否通过）。 */
    fun report(trace: SubAgentTrace): SubAgentResult

    /** 一次性派发：建会话、跑完、收结果。逐轮事件由调用方通过 [SubAgentDispatcher] 转发给宿主。 */
    fun run(context: SubAgentContext, request: SubAgentRequest, sessionId: String): SubAgentResult {
        val session = context.startSession(type, request, sessionId, systemPrompt(context))
        session.stream()
        return report(session.trace)
    }
}
