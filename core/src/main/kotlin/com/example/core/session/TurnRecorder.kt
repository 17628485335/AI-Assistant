package com.example.core.session

import java.util.Collections
import java.util.IdentityHashMap

/**
 * 一轮对话的过程记录写入器：事件一到就落盘，不再攒到整轮结束。
 *
 * 老做法把 thinking / process_text / tool 等 UI 投影攒在内存列表里，等轮末一次性
 * append。用户点「停止」后进程可能立刻退出，catch 里的补写还没执行，界面上已经
 * 出现的卡片就永远留在内存里了。这里改为每条记录到达时立即追加，停止按钮再同步
 * flush 一次，把磁盘历史与屏幕内容对齐。
 *
 * 同一条记录只写一次（[flushed] 按对象身份记账）：重复写 thinking / process_text
 * 会让历史里出现两份过程说明；工具记录虽然有 callId 去重，也不能依赖它兜底。
 *
 * 写盘失败不吞：交给 [onWriteError] 记日志，记录留在待写集合里，停止或轮末再试。
 */
class TurnRecorder(
    private val sessionId: String,
    private val store: ChatSessionStore,
    private val onWriteError: (Exception) -> Unit = {},
) {
    private val lock = Any()
    private val records = mutableListOf<StoredMessage>()
    private val flushed = Collections.newSetFromMap(IdentityHashMap<StoredMessage, Boolean>())

    /** 当前这轮的全部过程记录（含尚未落盘的），按事件到达顺序。 */
    fun snapshot(): List<StoredMessage> = synchronized(lock) { records.toList() }

    fun lastOrNull(): StoredMessage? = synchronized(lock) { records.lastOrNull() }

    /**
     * 收下一条过程记录。
     *
     * @param defer 只进内存、不立刻写。末尾那张还没回答的 ask_user 卡要用它：
     *   轮末得把这张卡排到最终回答之后（见 ChatTurns 的 tailPrompt），先写就排不回去了。
     */
    fun add(record: StoredMessage, defer: Boolean = false) {
        synchronized(lock) {
            records += record
            if (!defer) write(record)
        }
    }

    /**
     * 补写所有还没落盘的记录。
     *
     * @param skip 跳过这条（留给调用方与别的记录合并写，以保证顺序）；返回它是否仍未落盘。
     * @return 被跳过且仍未落盘的记录（0 或 1 条）
     */
    fun flushPending(skip: StoredMessage? = null): List<StoredMessage> = synchronized(lock) {
        val skipped = if (skip != null && skip !in flushed && records.any { it === skip }) {
            listOf(skip)
        } else {
            emptyList()
        }
        records.forEach { record ->
            if (record !== skip && record !in flushed) write(record)
        }
        skipped
    }

    /** 只在 [lock] 内调用。 */
    private fun write(record: StoredMessage) {
        try {
            store.appendMessages(sessionId, listOf(record))
            flushed += record
        } catch (e: Exception) {
            onWriteError(e)
        }
    }
}
