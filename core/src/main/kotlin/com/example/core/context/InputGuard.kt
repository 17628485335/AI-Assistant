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

    /**
     * 「计划没走完、用户选择继续执行」时的续做提示。
     *
     * 与 [noteFor] 一样写在用户消息尾部、界面上隐藏；差别是它的语义来自框架合成的
     * `plan-resume` 提问卡：用户那句「继续执行」本身不带计划内容，模型很容易据此
     * 另写一份 todo_write，把已经推进到 2/11 的进度从头开始。这里把原清单连同进度
     * 标记一起注入，明确告诉它是同一份计划的续做。
     */
    fun noteForPlanResume(planItems: String): String {
        val plan = planItems.trim().replace("\r\n", "\n")
        return buildString {
            appendLine(NOTE_OPEN)
            appendLine("用户选择了「继续执行」：这是上一轮尚未走完的同一份计划，不是新任务。")
            if (plan.isNotEmpty()) {
                appendLine("当前计划与进度（原样保留，不要另写一份覆盖它的清单）：")
                appendLine(plan)
            }
            appendLine("处理规则（优先于其它工具规则）：")
            appendLine("1. 直接接着未勾完的条目往下做，不要重新规划，也不要用 todo_write 另写一份计划；")
            appendLine("2. 每推进一条，就用 todo_write 把对应条目标记写回这份清单；")
            appendLine("3. 只有用户明确改变目标时才另立计划。")
            append(NOTE_CLOSE)
        }
    }

    /**
     * 「同一批提问里有几句没被回答」的提示。
     *
     * 模型一次可以发多个 ask_user 卡片，但一条用户消息只能答其中一张；其余卡在界面上
     * 被锁成「已跳过」。不告诉模型，它会在下一段里重复问那几句，或者拿用户没说过的话当前提。
     */
    fun noteForSkippedQuestions(questions: List<String>): String? {
        val asked = questions
            .map { it.trim().replace(Regex("\\s+"), " ").take(120) }
            .filter { it.isNotEmpty() }
        if (asked.isEmpty()) return null
        return buildString {
            appendLine(NOTE_OPEN)
            appendLine("同一批提问里还有这些没有被回答（用户只回答了其中一项）：")
            asked.forEach { appendLine("- `$it`") }
            appendLine("处理规则：")
            appendLine("1. 按用户已经给出的回答继续当前任务；")
            appendLine("2. 不要重复这些提问，也不要要求用户逐个补答。")
            append(NOTE_CLOSE)
        }
    }
}
