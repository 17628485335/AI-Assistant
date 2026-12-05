package com.example.ide.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.core.session.StoredUsage

/**
 * 一次对话（用户发起 → 模型最终回复）的显式状态。
 *
 * 一次对话可能包含多次执行（ask_user 停下来提问，用户回答后接着跑），
 * 以前这些语义散在条目上：回答靠 `answering` 标记、轮次靠扫 entries 推、用量与耗时只有
 * 单次请求的一份。这里收成一个聚合：
 * - [phase]：这一轮现在在跑、在等回答，还是已经结束；
 * - [pendingAnswer]：正在等用户回答的那张提问卡（答完由 [resumeFromAnswer] 清掉）；
 * - [nextRound]：跨执行连续的模型调用序号，回答之后不会再冒出「第 1 轮」；
 * - 用量与耗时：按**对话**累加（每次执行各加一份），供最终回答展示整轮合计。
 *
 * 状态只活在一份会话里；重启后由 `restore` 按落盘条目重建，行为与在线时一致。
 */
internal class ConversationTurn(
    /** 开启这一轮的那条用户提问；回答不换 root。 */
    val root: UiItem.User,
    val startedAt: Long = System.currentTimeMillis(),
    roundsUsed: Int = 0,
) {
    var phase by mutableStateOf(TurnPhase.Running)
        private set

    var pendingAnswer by mutableStateOf<UiItem.Tool?>(null)
        private set

    /**
     * 下一个可分配的模型调用序号（1-based，跨执行连续）。
     *
     * 只在 [recordRound] 里由请求线程推进，下一次执行开始前（EDT）才读，
     * 两次执行不会重叠，因此一个 [Volatile] 就够，不必上锁。
     */
    @Volatile
    var nextRound: Int = roundsUsed + 1
        private set

    var promptTokens: Int = 0
        private set
    var completionTokens: Int = 0
        private set
    var cachedTokens: Int = 0
        private set
    var cacheMissTokens: Int = 0
        private set
    var cacheWriteTokens: Int = 0
        private set
    var reasoningTokens: Int = 0
        private set

    /** 各次执行的生成耗时之和（不含用户看卡片、思考回答的时间）。 */
    var seconds: Double = 0.0
        private set

    /** 累计了几次执行；0 = 还没有可展示的用量。 */
    var runs: Int = 0
        private set

    /** 所有执行都拿到了服务端 usage 才为 true；有一次是估算，整轮就按估算标注。 */
    private var allMeasured: Boolean = true

    /** 开始一次执行，返回本次请求内的 `event.round` 要加的偏移（0 = 从 1 开始数）。 */
    fun beginRun(): Int {
        phase = TurnPhase.Running
        return nextRound - 1
    }

    /** 记下一次模型调用的序号；事件重放不会把序号多推进一格。 */
    fun recordRound(round: Int) {
        if (round >= nextRound) nextRound = round + 1
    }

    /** 累加一次执行的用量与耗时；[measured] = 这次请求是否拿到了服务端 usage。 */
    fun addRun(
        prompt: Int,
        completion: Int,
        cached: Int = 0,
        cacheMiss: Int = 0,
        cacheWrite: Int = 0,
        reasoning: Int = 0,
        measured: Boolean,
        seconds: Double = 0.0,
    ) {
        runs++
        allMeasured = allMeasured && measured
        promptTokens += prompt
        completionTokens += completion
        cachedTokens += cached
        cacheMissTokens += cacheMiss
        cacheWriteTokens += cacheWrite
        reasoningTokens += reasoning
        if (seconds > 0) this.seconds += seconds
    }

    /** 只补耗时（取消/异常时可能没有任何 usage 可用）。 */
    fun addSeconds(value: Double) {
        if (value > 0) seconds += value
    }

    /** 这次执行以 ask_user 收尾：把正在等回答的卡片交给状态。 */
    fun finishAwaiting(card: UiItem.Tool?) {
        pendingAnswer = card
        phase = TurnPhase.AwaitingAnswer
    }

    /** 用户回答了卡片：同一轮继续，等待态清掉。 */
    fun resumeFromAnswer() {
        pendingAnswer = null
        phase = TurnPhase.Running
    }

    /** 这一轮拿到了模型的最终回复。 */
    fun finishDone() {
        pendingAnswer = null
        phase = TurnPhase.Done
    }

    /** 这一轮没收尾就结束了（取消、失败、超时、没有最终回复）。 */
    fun finishStopped() {
        pendingAnswer = null
        phase = TurnPhase.Stopped
    }

    /** 整轮用量快照（没有执行过时返回 null）；展示口径与单次回答的 [StoredUsage] 一致。 */
    fun snapshotUsage(): StoredUsage? {
        if (runs == 0) return null
        return StoredUsage(
            promptTokens = promptTokens,
            completionTokens = completionTokens,
            cachedTokens = cachedTokens,
            cacheMissTokens = cacheMissTokens,
            cacheWriteTokens = cacheWriteTokens,
            reasoningTokens = reasoningTokens,
            seconds = seconds,
            measured = allMeasured,
        )
    }

    companion object {
        /** 从恢复出来的条目重建：root = 最后一次真正开启新一轮的提问。 */
        fun restore(items: List<UiItem>): ConversationTurn? {
            val rootIndex = items.indexOfLast { it is UiItem.User && it.startsRound() }
            if (rootIndex < 0) return null
            val root = items[rootIndex] as UiItem.User
            val tail = items.subList(rootIndex + 1, items.size)
            val last = tail.lastOrNull()
            // 只有「这一段的最后一条就是未回答的卡片」才算在等回答：
            // 更早段遗留的未答卡（同一批问了两句只答了一句）不能让整轮在重启后变回 Awaiting。
            val pending = (last as? UiItem.Tool)?.takeIf {
                it.name == ASK_USER_TOOL && it.answer == null
            }
            val turn = ConversationTurn(root, roundsUsed = tail.maxOfOrNull { it.round } ?: 0)
            turn.seedUsage(tail)
            if (pending != null) {
                turn.finishAwaiting(pending)
            } else if (last?.let {
                    // 展示上算最终回复、且不是取消/失败补的收尾提示，才算这一轮正常结束。
                    it is UiItem.Assistant && it.isFinal && it.finalReply != false
                } == true
            ) {
                turn.finishDone()
            } else {
                // 末条不是最终回复：历史在收尾前就断了（取消 / 崩溃），这一轮没有完整结束。
                turn.finishStopped()
            }
            return turn
        }

        /**
         * 回答 ask_user 时找回这一轮的 root 与轮次序号。
         *
         * 正常路径上 `session.activeTurn` 还在，不会走到这里；恢复出来的会话或途中切走再回来时兜底。
         */
        fun forAnswer(items: List<UiItem>): ConversationTurn? {
            val rootIndex = items.indexOfLast { it is UiItem.User && it.startsRound() }
            if (rootIndex < 0) return null
            val root = items[rootIndex] as UiItem.User
            val tail = items.subList(rootIndex + 1, items.size)
            return ConversationTurn(root, roundsUsed = tail.maxOfOrNull { it.round } ?: 0)
                .also { it.seedUsage(tail) }
        }

        /** 提问工具名，与 `ReActAgent.ASK_USER_TOOL` / `AskUserTool` 的元数据一致。 */
        const val ASK_USER_TOOL: String = "ask_user"
    }

    /**
     * 恢复时从落盘的回答里还原整轮用量。
     *
     * 新数据里每段请求的最终回答挂的是**截至当时**的整轮合计（见 `ChatTurns`），
     * 所以只取最后一条带数字的回答，不能再把各段 chip 相加——那会把重发的上下文算两遍。
     * 旧数据是每段请求各自的数字，取最后一条会少算前一段；那是升级前的历史，无从区分。
     */
    private fun seedUsage(tail: List<UiItem>) {
        val last = tail.asReversed().firstOrNull {
            it is UiItem.Assistant && (it.usage != null || it.promptTokens > 0 || it.tokens > 0)
        } as? UiItem.Assistant
        if (last == null) {
            // 没有回答带数字：耗时仍可能挂在没有用量的回答上（取消收尾）。
            tail.filterIsInstance<UiItem.Assistant>().forEach { addSeconds(it.seconds) }
            return
        }
        val saved = last.usage
        if (saved != null) {
            addRun(
                prompt = last.promptTokens,
                completion = last.tokens,
                cached = saved.cachedTokens,
                cacheMiss = saved.resolvedCacheMissTokens,
                cacheWrite = saved.cacheWriteTokens,
                reasoning = saved.reasoningTokens,
                measured = true,
                seconds = last.seconds,
            )
        } else {
            addRun(
                prompt = last.promptTokens,
                completion = last.tokens,
                measured = false,
                seconds = last.seconds,
            )
        }
    }
}

/** 这条回答底部是否挂着 token / 耗时 chip。 */
internal fun UiItem.Assistant.hasUsageChip(): Boolean =
    usage != null || promptTokens > 0 || tokens > 0 || seconds > 0

/** 撤掉这条回答底部的 chip（整轮合计只留一份，见 [keepOneUsagePerTurn]）。 */
internal fun UiItem.Assistant.clearUsageChip() {
    usage = null
    promptTokens = 0
    tokens = 0
    seconds = 0.0
}

/**
 * 一次对话（一轮）只保留一份用量与耗时。
 *
 * 一轮可由多段执行组成（以 ask_user 停下，用户回答后接着跑），每段都会把「截至当时的整轮合计」
 * 落到落盘记录里（合法计费口径）。恢复时若把每条都还原成 chip，同一次对话就会摆出两份数字。
 * 这里按轮切片（与会话渲染同一口径：一条开启新一轮的提问到下一次提问之前），
 * 只保留每轮最后一条带数字的回答——它挂着的是整轮合计，前几段只是半程。
 *
 * 幂等：重复调用不会改动已经只剩一份的轮次，因此可以在收尾与恢复时无脑调用。
 */
internal fun keepOneUsagePerTurn(items: List<UiItem>) {
    val answers = ArrayList<UiItem.Assistant>()
    fun settle() {
        val keep = answers.lastOrNull { it.hasUsageChip() }
        answers.forEach { if (it !== keep) it.clearUsageChip() }
        answers.clear()
    }
    items.forEach { item ->
        when {
            item is UiItem.User && item.startsRound() -> settle()
            item is UiItem.Assistant -> answers += item
        }
    }
    settle()
}

/** 一次对话的生命周期。 */
internal enum class TurnPhase {
    /** 有执行在跑（或即将开跑）。 */
    Running,

    /** 模型用 ask_user 停了下来，正在等用户回答。 */
    AwaitingAnswer,

    /** 拿到了模型的最终回复。 */
    Done,

    /** 取消、失败、超时，或没有最终回复就结束了。 */
    Stopped,
}
