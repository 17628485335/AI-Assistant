package com.example.core.context
import com.example.core.message.Role
import com.example.core.message.Message

/**
 * 上下文预算策略。
 *
 * 设计前提：LLM 的前缀缓存按「请求前缀逐字节相同」命中，所以历史必须只追加、不重写。
 * 因此这里有两个入口，分工不同：
 *
 * - [compact]：会话级压缩。只在总量超过预算时触发，并从最旧的「整轮」开始丢弃，
 *   直到降到低水位；折叠后在最前面补一条固定的省略说明，形成一个新的稳定前缀。
 *   低水位的作用是滞回：压缩一次可以撑很多轮，避免每轮都改前缀导致缓存全废。
 * - [fit]：单次请求的最后兜底（例如刚恢复的历史过大）。同样按整轮丢弃，
 *   但不插入说明，尽量保持与上一次请求一致的前缀。
 *
 * 两者都按「轮」粒度裁剪：一轮 = 一条 user 消息 + 其后的全部消息。
 * 这样 `AiMessage(toolCalls)` 与对应的 `ToolMessage` 永远不会被拆散。
 */
object ContextPolicy {

    data class Budget(
        val maxTokens: Int,
        val reserveForAnswer: Int = 1024,
        val charsPerToken: Int = 4,
    ) {
        /** 计入上下文的字符预算（总预算扣除给回复预留的部分）。 */
        val charLimit: Int get() = (maxTokens - reserveForAnswer).coerceAtLeast(0) * charsPerToken
    }

    /** 压缩后保留到低水位，给后续若干轮留出增长空间，减少压缩频次。 */
    private const val LOW_WATER_RATIO = 0.6

    /**
     * 折叠历史时插入的固定说明；文本恒定，避免影响前缀稳定性。
     * 它是历史里唯一允许存在的 System 消息，装配上下文时据此保留（见 ConversationContextBuilder）。
     */
    const val OMITTED_NOTE =
        "（较早的对话已按上下文预算省略。如需其中的信息，请重新提问或让助手重新读取相关文件。）"

    /**
     * 会话级压缩：未超预算时原样返回（保证前缀不变）；
     * 超预算时丢弃最旧的整轮直到低水位，并在静态系统提示词之后插入一条固定的省略说明。
     */
    fun compact(messages: List<Message>, budget: Budget): List<Message> {
        if (messages.isEmpty()) return messages
        if (cost(messages) <= budget.charLimit) return messages
        val kept = truncate(messages, (budget.charLimit * LOW_WATER_RATIO).toInt())
        if (kept.size >= messages.size) return messages
        // 头部连续的 System（静态提示词）原样保留；旧的折叠说明丢掉后重新插一条，避免叠加。
        val head = kept.takeWhile { it.role == Role.SYSTEM && it.content != OMITTED_NOTE }
        val body = kept.drop(head.size).filterNot { it.role == Role.SYSTEM && it.content == OMITTED_NOTE }
        return head + Message.system(OMITTED_NOTE) + body
    }

    /** 单次请求兜底：超预算时按整轮丢弃最早的历史，尽量保住更近的上下文。 */
    fun fit(messages: List<Message>, budget: Budget): List<Message> {
        if (messages.isEmpty()) return emptyList()
        if (cost(messages) <= budget.charLimit) return messages
        return truncate(messages, budget.charLimit)
    }

    /**
     * 保留静态系统提示词与最近若干整轮，直到总字符数不超过 [targetChars]。
     * 最近一轮即使超预算也会保留，避免请求里只剩系统提示词。
     */
    private fun truncate(messages: List<Message>, targetChars: Int): List<Message> {
        // 头部连续的 System 一律钉住：静态提示词与折叠说明本身很小，且属于稳定前缀。
        val headCount = messages.takeWhile { it.role == Role.SYSTEM }.size
        val head = messages.take(headCount)
        val turns = splitTurns(messages.drop(headCount))
        val kept = ArrayDeque<List<Message>>()
        var used = head.sumOf { cost(it) }
        for (turn in turns.asReversed()) {
            val turnCost = cost(turn)
            if (kept.isNotEmpty() && used + turnCost > targetChars) break
            kept.addFirst(turn)
            used += turnCost
        }
        return head + kept.flatten()
    }

    /** 按 user 消息切轮：每条 user 开启新一轮，其余消息归入当前轮。 */
    private fun splitTurns(messages: List<Message>): List<List<Message>> {
        val turns = mutableListOf<MutableList<Message>>()
        messages.forEach { message ->
            if (message.role == Role.USER || turns.isEmpty()) {
                turns += mutableListOf(message)
            } else {
                turns.last() += message
            }
        }
        return turns
    }

    private fun cost(messages: List<Message>): Int = messages.sumOf { cost(it) }

    private fun cost(message: Message): Int =
        (message.content?.length ?: 0) + message.toolCalls.sumOf { it.arguments.length }
}
