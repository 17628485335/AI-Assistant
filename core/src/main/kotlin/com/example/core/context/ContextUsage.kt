package com.example.core.context

/**
 * 一次请求的上下文用量：本地估算 + 服务端实测。
 *
 * 两个数字的时间点不同，界面必须区分：
 * - [estimatedTokens] 是**当前**完整上下文（system + 历史 + 本轮提问）的本地 tiktoken 估算；
 * - [measuredTokens] / [measuredCompletionTokens] 是服务端最后一次 LLM 调用的
 *   `usage.prompt_tokens` / `usage.completion_tokens`，只对**最近一次已完成的请求**有效。
 *
 * 为什么上下文用量是「输入 + 输出」而不是只看输入：本轮输出（含思考与工具调用）
 * 会原样进入历史，成为下一轮 prompt 的一部分。只取输入会稳定低估一个输出量，
 * 而估算侧（[estimatedTokens]）算的是含本轮回答的落定历史，两边会差出一个量级相近的差值。
 *
 * [measuredAgainstEstimate] 保存那次请求发出前的估算值，用来算偏差：
 * 两者针对同一批内容，差值才是真实的「估算误差」，而不是被本轮新增消息放大后的假偏差。
 * 它只衡量**输入估算**的准确度（对应 [measuredTokens]，不含 [measuredCompletionTokens]）。
 */
data class ContextUsage(
    val estimatedTokens: Int,
    val measuredTokens: Int = 0,
    val measuredCompletionTokens: Int = 0,
    val measuredAgainstEstimate: Int = 0,
    val budgetTokens: Int,
    val encoding: String,
) {
    /** 状态条上显示的数字：有实测用实测（输入+输出），没有才用估算。
     *
     * 不能反过来优先估算：一轮结束后估算会变成下一次发送前的新值，
     * 但标签仍写着「实测」，两个数字对不上，用户会以为是同一件事。
     */
    val tokens: Int
        get() = if (measuredTokens > 0) measuredTokens + measuredCompletionTokens else estimatedTokens

    /** 占可用预算的比例；预算未配置（<=0）时为 0。 */
    val ratio: Double get() = if (budgetTokens > 0) tokens.toDouble() / budgetTokens else 0.0

    /** 是否已有服务端实测值。 */
    val hasMeasurement: Boolean get() = measuredTokens > 0

    /**
     * 输入部分的「实测 / 估算」偏差；1.08 = 实测比估算高 8%，null = 无法比较。
     *
     * 分子只用 [measuredTokens] 而不用 [tokens]：分母 [measuredAgainstEstimate] 是那次请求
     * 发出前的估算（只含历史与提问，不含回答），两边必须对应同一批内容。
     */
    val driftRatio: Double?
        get() = if (measuredTokens > 0 && measuredAgainstEstimate > 0) {
            measuredTokens.toDouble() / measuredAgainstEstimate
        } else {
            null
        }
}
