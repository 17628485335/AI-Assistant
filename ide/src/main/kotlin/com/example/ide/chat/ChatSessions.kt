@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.example.ide.chat

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import com.example.core.session.ChatSessionStore
import com.intellij.openapi.application.ApplicationManager.getApplication

internal fun ChatModel.newSession() {
    val meta = store.createSession(ChatSessionStore.DEFAULT_TITLE)
    val session = UiSession(meta.id).also { it.title = meta.title }
    sessions += session
    switchSession(sessions.lastIndex)
    persistOpenSessions()
}

internal fun ChatModel.switchSession(index: Int) {
    if (index !in sessions.indices) return
    activeIndex = index
    // 切过来就算看过了：星芒表示「有结果你还没看」，不是「这个会话完成过」。
    sessions[index].unseenCompletion = false
    // 索引落盘是一次同步覆盖写（临时文件 + ATOMIC_MOVE），而调用点在 EDT 上：
    // 会话一多，每次点标签都要先等一次磁盘，切换手感直接取决于它。
    // 「当前会话」只用于重启时定位，丢了无关紧要，丢到后台线程即可（与 persistUsage 同一口径）。
    val sessionId = sessions[index].id
    getApplication().let { app ->
        runCatching {
            app.executeOnPooledThread { runCatching { store.setActiveSessionId(sessionId) } }
        }
    }
}

/**
 * 关闭一个标签页：只是把它从标签栏收起来，会话与历史都还在，随时能从「历史会话」里重新打开。
 *
 * 真正删除数据只走 [deleteHistorySession]：两个动作分开，点一次 × 不会丢掉整段对话。
 * 例外是一次都没用过的空会话（没提问、没消息、标题还是默认值）：没有内容可留，收起等同于丢弃。
 */
internal fun ChatModel.closeSession(index: Int) {
    val session = sessions.getOrNull(index) ?: return
    if (session.busy) {
        notify("该会话正在生成回复或还有排队消息，请先停止再关闭")
        return
    }
    parkOrDelete(session)
    dropSessionTab(index)
}

/** 右键菜单「关闭左侧会话」：只收起当前标签左边的那些。 */
internal fun ChatModel.closeSessionsLeftOf(index: Int) = closeSessionsMatching { it < index }

/** 右键菜单「关闭右侧会话」。 */
internal fun ChatModel.closeSessionsRightOf(index: Int) = closeSessionsMatching { it > index }

/** 右键菜单「关闭所有会话」：全部收起后 [dropSessionTab] 会补一个新的空会话。 */
internal fun ChatModel.closeAllSessions() = closeSessionsMatching { true }

/**
 * 批量收起。
 *
 * 不逐个调 [closeSession]：那样每个「正在生成」的会话都会各弹一次提示，
 * 这里先挑出能关的，跳过的合并成一条。从后往前删，前面待删的下标不会因为
 * 后面的删除而失效。
 */
internal fun ChatModel.closeSessionsMatching(shouldClose: (Int) -> Boolean) {
    val targets = sessions.indices.filter(shouldClose)
    if (targets.isEmpty()) return
    val closable = targets.filter { !sessions[it].busy }
    val skipped = targets.size - closable.size
    if (skipped > 0) {
        notify(
            if (closable.isEmpty()) "有 $skipped 个会话正在生成回复或还有排队消息，请先停止再关闭"
            else "已跳过 $skipped 个正在生成回复的会话",
        )
    }
    closable.sortedDescending().forEach { index ->
        sessions.getOrNull(index)?.let(::parkOrDelete)
        dropSessionTab(index)
    }
}

/** 收起时整份留内存，空会话直接丢盘：见 [closeSession] 的注释。 */
internal fun ChatModel.parkOrDelete(session: UiSession) {
    // 排队提问可能还没上屏（上一轮生成中连发时），队列非空就绝不能当空会话删掉。
    val untouched = session.items.isEmpty() && session.messages.isEmpty() &&
        session.queue.isEmpty() && session.title == ChatSessionStore.DEFAULT_TITLE
    if (untouched) {
        deleteSessionFiles(session.id)
    } else {
        // 收起不是丢弃：内存态整份留在这里，从历史里重新打开时直接放回标签栏，
        // 未确认改动的原文也还在，「撤销」不会因为关了一次标签就失效。
        parkedSessions[session.id] = session
    }
}

/**
 * 从标签栏移掉一页；删到空时补一个新的空会话，「至少有一个标签」始终成立。
 *
 * 当前页被移掉时下标要跟着左移一位（删的页在它前面）；直接夹到 lastIndex
 * 会让选中项跳到别的会话上，看起来像「关掉一个、另一个内容变了」。
 */
internal fun ChatModel.dropSessionTab(index: Int) {
    if (index !in sessions.indices) return
    sessions.removeAt(index)
    if (sessions.isEmpty()) {
        val meta = store.createSession(ChatSessionStore.DEFAULT_TITLE)
        sessions += UiSession(meta.id).also { it.title = meta.title }
        activeIndex = 0
    } else {
        activeIndex = (if (index < activeIndex) activeIndex - 1 else activeIndex)
            .coerceIn(sessions.indices)
    }
    store.setActiveSessionId(activeSession.id)
    persistOpenSessions()
}

/**
 * 记录当前开着的标签：关闭只是「收起」，重启后不该又全部冒出来。
 *
 * 整份索引重写是同步 IO，而这里在切标签、新建、关闭时都会被调到：
 * 连续操作会排队写同一份文件。落盘丢到后台线程，并且只保留最后一次——
 * 中间那几次的清单必然会被后一次覆盖，写它们纯属浪费。
 */
internal fun ChatModel.persistOpenSessions() {
    val ids = sessions.map { it.id }
    pendingOpenSessionIds = ids
    if (openSessionFlushScheduled) return
    openSessionFlushScheduled = true
    getApplication().let { app ->
        runCatching {
            app.executeOnPooledThread {
                // 在后台线程取「最后一次」的清单：排在前面的那几次已经被覆盖掉了。
                val latest = pendingOpenSessionIds
                openSessionFlushScheduled = false
                if (latest != null) runCatching { store.writeOpenSessionIds(latest) }
            }
        }.onFailure { openSessionFlushScheduled = false }
    }
}

// ---------------------------------------------------------------------------
// 历史会话浮层：列表、打开、删除
// ---------------------------------------------------------------------------

internal fun ChatModel.openHistory() {
    refreshHistory()
    historyOpen = true
}

internal fun ChatModel.closeHistory() {
    historyOpen = false
}

internal fun ChatModel.refreshHistory() {
    historySessions.clear()
    // updatedAt 由 appendMessages / renameSession 维护，越新越靠前。
    historySessions += store.listSessions().sortedByDescending { it.updatedAt }
}

/**
 * 从历史浮层打开一个会话。
 *
 * 已经在标签栏里的直接切过去：同一会话开两个标签会各自持有一份内存态，
 * 两边发送的消息会互相覆盖。不在的直接按落盘内容重建，恢复流程与启动时一致。
 */
internal fun ChatModel.openHistorySession(sessionId: String) {
    historyOpen = false
    val openIndex = sessions.indexOfFirst { it.id == sessionId }
    if (openIndex >= 0) {
        switchSession(openIndex)
        return
    }
    // 刚收起过的会话：内存态直接放回标签栏，比按磁盘重建更完整。
    val parked = parkedSessions.remove(sessionId)
    if (parked != null) {
        sessions += parked
        switchSession(sessions.lastIndex)
        persistOpenSessions()
        return
    }
    val meta = historySessions.firstOrNull { it.id == sessionId } ?: return
    // 三次读盘（消息 / 变更结论 / 用量）原先都在 EDT 上串行做：会话文件越大，
    // 「点历史会话 → 界面出来」之间那段卡顿就越长。这里先一次性读回，读完再回 EDT 建界面。
    getApplication().let { app ->
        runCatching {
            app.executeOnPooledThread {
                val stored = runCatching { store.loadMessages(meta.id) }.getOrNull() ?: return@executeOnPooledThread
                val changeState = runCatching { store.readChangeState(meta.id) }.getOrNull()
                val usage = runCatching { store.readUsage(meta.id) }.getOrNull()
                // Compose 状态只能在 EDT 上写。
                runCatching {
                    app.invokeLater {
                        val session = UiSession(meta.id).also { it.title = meta.title }
                        restore(session, stored)
                        applyRestoredChangeState(session, changeState)
                        applyRestoredUsage(meta.id, usage)
                        sessions += session
                        switchSession(sessions.lastIndex)
                        persistOpenSessions()
                    }
                }
            }
        }
    }
}

/**
 * 删除一个历史会话：落盘文件、标签页、内存缓存一起清。
 *
 * 标签页必须跟着关：会话已不在索引里，[ChatSessionStore.appendMessages] 会直接丢弃后续写入，
 * 留着它只会得到一段「界面上还能聊、重启后全部消失」的对话。
 *
 * 正在生成或还有排队消息的会话会被拒绝：agent 还在往这个会话追加事件，文件删了之后
 * 后续写入会落到空处，界面则停在一条已经不存在的话题上。
 */
internal fun ChatModel.deleteHistorySession(sessionId: String) {
    val target = sessions.firstOrNull { it.id == sessionId }
    if (target != null && target.busy) {
        notify("该会话正在生成回复或还有排队消息，请先停止再删除")
        return
    }
    val openIndex = sessions.indexOfFirst { it.id == sessionId }
    deleteSessionFiles(sessionId)
    if (openIndex >= 0) dropSessionTab(openIndex)
    refreshHistory()
}

/**
 * 清空全部历史会话。
 *
 * 与 [deleteHistorySession] 同一套收尾（落盘文件、标签页、内存缓存一起清），
 * 区别只在「正在生成」的处理：单个删除是直接拒绝，批量删除则跳过这些、把跳过的数量合成一条提示，
 * 否则只要有一个会话在跑，整个清空就完全点不动。
 */
internal fun ChatModel.deleteAllHistorySessions() {
    val targets = historySessions.map { it.id }
    if (targets.isEmpty()) return
    val busyIds = targets.filterTo(HashSet()) { id ->
        sessions.firstOrNull { it.id == id }?.busy == true
    }
    val deletable = targets.filter { it !in busyIds }
    if (deletable.isEmpty()) {
        notify("有 ${busyIds.size} 个会话正在生成回复或还有排队消息，请先停止再删除")
        return
    }
    deletable.forEach(::deleteSessionFiles)
    // 逐个摘标签页：每次都重新定位下标，前面的删除不会让后面的定位失效。
    deletable.forEach { id ->
        val index = sessions.indexOfFirst { it.id == id }
        if (index >= 0) dropSessionTab(index)
    }
    if (busyIds.isNotEmpty()) notify("已跳过 ${busyIds.size} 个正在生成回复的会话")
    refreshHistory()
}
