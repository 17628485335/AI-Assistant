package com.example.core.context

/**
 * 输入兜底守卫：识别「字面上不构成请求」的用户输入，并为该轮生成一段一次性提示。
 *
 * 背景：模型经常在上一轮自我拟造编号列表（"1) … 2) …"），用户回一个 `1)` 时，
 * 语义完全依赖模型的自我指涉。提示词只能降低它「静默猜一个意图然后连调工具」的概率，
 * 不能保证；本守卫提供一条确定性路径——对可疑输入强制注入「先说清理解、再动手」的指令。
 *
 * 边界：只做形态判断（极短、纯编号、纯标点、少数续接词），不做语义理解。
 * 误判的代价是多一句提示，漏判的代价是模型跑偏，因此宁可宽松。
 *
 * 提示文本随当轮用户消息一起写入历史（历史只追加、不重写，前缀缓存才能命中），
 * 界面展示前由 `ConversationContextBuilder.stripTurnContext` 去掉。
 */
object InputGuard {

    const val NOTE_OPEN: String = "<input_note>"
    const val NOTE_CLOSE: String = "</input_note>"

    /** 超过该长度的输入不再按「极短输入」处理。 */
    const val MAX_SHORT_LENGTH: Int = 12

    /** 纯编号：`1`、`1)`、`(1)`、`1.`、`1、`、`A)`、`第一项`、`选2`。 */
    private val BARE_CHOICE = Regex(
        "^[（(\\[【]?\\s*(?:选|第)?\\s*(?:\\d{1,2}|[A-Za-z]|[一二三四五六七八九十]{1,2})\\s*" +
            "(?:项|个|条|号)?\\s*[)）\\]】,，.。、:：!！]?$",
    )

    /** 只有标点：`?`、`？`、`...`、`。。。`。 */
    private val PUNCTUATION_ONLY = Regex("^[\\s?？.。,，!！~～\\-—_]+$")

    /** 续接词：本身不携带任何请求，语义完全依赖上一条回复。 */
    private val BARE_CONTINUATION = setOf(
        "继续", "接着", "往下", "然后呢", "再来", "再来一次", "重试", "重来",
        "go on", "continue", "next", "retry", "again",
    )

    /** 判断本轮输入是否需要在提问尾部附上提示。 */
    fun isAmbiguous(input: String): Boolean {
        val text = input.trim()
        if (text.isEmpty() || text.length > MAX_SHORT_LENGTH) return false
        if (BARE_CHOICE.matches(text)) return true
        if (PUNCTUATION_ONLY.matches(text)) return true
        return BARE_CONTINUATION.contains(text.lowercase())
    }

    /** 需要提示时返回提示原文，否则返回 null。 */
    fun noteIfAmbiguous(input: String): String? =
        if (isAmbiguous(input)) noteFor(input) else null

    /** 生成随当轮提问一起发送、并写入历史的提示块。 */
    fun noteFor(input: String): String {
        val quoted = input.trim().replace(Regex("\\s+"), " ").take(40)
        return buildString {
            appendLine(NOTE_OPEN)
            appendLine("本轮提问在字面上不构成可执行请求（原文：`$quoted`）。")
            appendLine("它可能是在选择你上一条回复里自拟的列表项，也可能只是误触发送。注意：编号体系来自你自己，用户没有义务与你共享同一套假设。")
            appendLine("处理规则（优先于其它工具规则）：")
            appendLine("1. 不要静默假设，也不得以「空文本 + 工具调用」开始本轮；")
            appendLine("2. 回复的第一句必须写明你采用的理解，例如「按上一条第 1 项：先看模块结构。」，之后才可以调用工具；")
            appendLine("3. 若无法判断它在选什么，只用一句话反问，本轮不要调用任何工具。")
            append(NOTE_CLOSE)
        }
    }
}
