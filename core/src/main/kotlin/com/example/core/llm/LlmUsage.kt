package com.example.core.llm

/**
 * 一次请求的 token 用量，取自 OpenAI 兼容响应的 `usage` 字段。
 *
 * 不同网关的字段名不一致，解析侧统一收敛到这里：
 * - OpenAI：`prompt_tokens`、`completion_tokens`、
 *   `prompt_tokens_details.cached_tokens`、`completion_tokens_details.reasoning_tokens`
 * - DeepSeek：额外提供 `prompt_cache_hit_tokens` / `prompt_cache_miss_tokens`
 * - Anthropic 风格网关：`cache_read_input_tokens` / `cache_creation_input_tokens`
 *
 * 拿不到的字段：缓存明细用 -1 表示「未知」，其余用 0。
 */
data class LlmUsage(
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val cachedTokens: Int = 0,
    /** 缓存未命中的输入 token；-1 表示服务端未单列该字段，由 [resolvedCacheMissTokens] 推算。 */
    val cacheMissTokens: Int = -1,
    /** 写入缓存的输入 token；OpenAI 没有这个概念，固定为 0。 */
    val cacheWriteTokens: Int = 0,
    /** 思考（reasoning）token，包含在 [completionTokens] 里。 */
    val reasoningTokens: Int = 0,
) {
    val totalTokens: Int get() = promptTokens + completionTokens

    /** 缓存命中率（0..1）；没有输入 token 时返回 0。 */
    val cacheHitRate: Double
        get() = if (promptTokens > 0) cachedTokens.toDouble() / promptTokens else 0.0

    /** 未命中 token：优先用服务端字段，否则按 `输入 - 命中` 推算。 */
    val resolvedCacheMissTokens: Int
        get() = if (cacheMissTokens >= 0) cacheMissTokens else (promptTokens - cachedTokens).coerceAtLeast(0)

    /** 回复正文的 token：输出总量减去思考部分。 */
    val replyTokens: Int get() = (completionTokens - reasoningTokens).coerceAtLeast(0)
}
