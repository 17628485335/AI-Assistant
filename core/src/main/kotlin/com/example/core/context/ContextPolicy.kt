package com.example.core.context

/**
 * 上下文预算定义。
 *
 * 这里只描述「模型上下文窗口有多少可用 token」，不含任何压缩或截断逻辑：
 * 历史按调用方给出的原样发送，不再按预算折叠整轮。
 *
 * 预算按 token 计（[TokenCounter] 本地 tiktoken 估算），不再按字符数近似：
 * 中文一字符出 1~2 token，按「4 字符/token」会把中文会话估小一半。
 */
object ContextPolicy {

    data class Budget(
        val maxTokens: Int,
        val reserveForAnswer: Int = 1024,
        /** 仅在 tiktoken 词表不可用时的降级比例；正常路径不读它。 */
        val charsPerToken: Int = 4,
        /** 用于选择 tiktoken 编码；为空时按 cl100k_base 估算。 */
        val model: String = "",
    ) {
        /** 输入侧的 token 预算：总预算扣除给回复预留的部分。 */
        val tokenLimit: Int get() = (maxTokens - reserveForAnswer).coerceAtLeast(0)
    }
}
