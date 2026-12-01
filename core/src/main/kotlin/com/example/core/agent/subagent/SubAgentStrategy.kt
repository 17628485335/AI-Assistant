package com.example.core.agent.subagent

/**
 * 子代理策略：一种 [SubAgentType] 对应一个实现。
 *
 * 策略只负责「用哪套提示词、怎么把执行过程收成 [SubAgentResult]」；
 * 工具裁剪、预算、步数上限由 [SubAgentContext] 按类型统一提供，
 * 所以新增类型时策略里不会出现工具名单这种与实现无关的细节。
 */
interface SubAgentStrategy {

    val type: SubAgentType

    fun run(context: SubAgentContext, request: SubAgentRequest): SubAgentResult
}
