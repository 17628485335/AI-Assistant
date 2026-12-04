@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.example.ide.chat

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.example.core.agent.CommandApprovalRequest
import com.example.core.agent.CommandDecision
import com.example.core.message.Message
import com.example.core.message.Role
import com.example.core.session.ChatSessionStore
import com.example.core.session.QueuedTurnDraft
import com.example.core.session.SessionChangeState
import com.example.core.session.SessionMeta
import com.example.core.session.SessionUiState
import com.example.core.session.SessionUsage
import com.example.core.session.StoredApproval
import com.example.core.session.StoredMessage
import com.example.core.session.StoredUsage
import com.example.core.session.toStored
import com.example.core.context.ContextUsage
import com.example.core.context.TokenCounter
import com.example.ide.context.ConversationContextBuilder
import com.example.ide.context.TurnContextBuilder
import com.example.ide.session.ChatSessionStoreService
import com.example.ide.settings.LlmSettings
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager.getApplication
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import kotlinx.coroutines.flow.first
import java.io.File
import javax.swing.SwingUtilities


internal class ChatModel(val project: Project) {

    // 服务本身实现了 ChatSessionStore，直接当仓库用。
    internal val store: ChatSessionStore = ChatSessionStoreService.getInstance(project)

    val sessions = mutableStateListOf<UiSession>()
    var activeIndex by mutableStateOf(0)
    /** 输入框内容（含光标/选区）：删除文件块时要按光标位置判断是否整块移除。 */
    var input by mutableStateOf(TextFieldValue(""))
    /** 输入框的纯文本，供发送/润色/占位符判断使用。 */
    val inputText: String get() = input.text

    /**
     * 待发送的图片：输入框里的图片块名字 → data URL。
     *
     * 图片与 `@文件名` 共用同一套块：输入框里只留一行 `@截图.png`（同样的强调色标签、
     * 同样整块退格），真实图片数据挂在这张表上，发送时按正文里还剩哪些块取用。
     * 只放内存：base64 落盘能把一个会话文件撑到几十 MB，
     * 且重启后旧截图对模型已无意义（需要时重新贴/重新 read_image）。
     */
    internal val imageChips = mutableStateMapOf<String, String>()

    /** 图片块名字；与文件块一起交给输入框做高亮与整块删除。 */
    val imageChipNames: List<String> get() = imageChips.keys.toList()

    /** 是否已经贴了图片（发送按钮的可用态据此判断）。 */
    val hasImages: Boolean get() = imageChips.isNotEmpty()

    /**
     * 右键菜单带入、尚未消费的代码选区；随下一次发送全部写进 turn_context 后清空。
     * 连续点「添加到对话」会往这里累计（同一文件同一区间只保留一份）。
     */
    internal val pendingSelections = ArrayList<CodeSelection>()

    /** 递增后由输入区把焦点交还输入框（右键菜单「添加到对话 / 编辑」用）。 */
    var inputFocusTick by mutableStateOf(0)
        private set

    /** 提示词润色请求进行中（按钮显示转圈、禁止重复触发）。 */
    var polishing by mutableStateOf(false)

    /**
     * 轮末预测出的「用户下一句」（最多三条）。
     *
     * 只存候选、不存草稿：输入框为空时把第一条当占位符显示，候选本身绝不写进 [input]，
     * 否则 @ 文件块的字符偏移与光标位置全会错位。
     */
    var suggestions by mutableStateOf<List<String>>(emptyList())
        internal set

    /** 候选归属的会话：切标签页后旧结果不能盖到新会话的输入框上。 */
    internal var suggestionSessionId: String? = null

    /** 预测请求代次：新一轮发出后自增，旧请求回来的结果一律丢弃。 */
    internal var suggestionGeneration = 0

    /**
     * 排队提问的自增 id。
     *
     * 排队卡片按它做行 key，插队重排后按钮不会错位；恢复队列时从磁盘上的最大 id 续上，
     * 避免重启后新入队的 id 与旧行撞车。
     */
    internal var nextQueuedTurnId = 0L

    /** 当前会话可用的候选；切走标签页后旧结果一律不显示。 */
    private val currentSuggestions: List<String>
        get() = if (suggestionSessionId == activeSession.id) suggestions else emptyList()

    /** 当前会话的候选列表：首条用于占位符/内联补全，其余在输入框上方列出。 */
    val suggestionList: List<String>
        get() = currentSuggestions

    /** 当前会话的首条候选；输入框为空时作为占位符显示。 */
    val suggestedInput: String?
        get() = suggestionList.firstOrNull()

    /** 点击候选（第 2、3 条）：直接填入输入框，光标落到末尾。 */
    fun applySuggestion(text: String) {
        if (text.isEmpty()) return
        input = TextFieldValue(text, TextRange(text.length))
    }

    /**
     * 把回答里的一段原文加进输入框。
     *
     * 正文用 [QUOTED_ANSWER_OPEN] 包起来：这段话是模型上一轮说的，不是用户写的。
     * 标签随消息原样进入 `<user_input>`，是模型区分两者的唯一依据；光标落在闭合标签之后，
     * 用户接着打的就是自己的问题。
     *
     * @param asNewSession true 时先新开一个会话再放进去。草稿是全局一份，不清空的话
     *   原来没写完的问句会被一起带到新会话里，看起来像「新对话继承了上一个话题」。
     */
    fun addAnswerText(text: String, asNewSession: Boolean) {
        val snippet = text.trim()
        if (snippet.isEmpty()) return
        if (asNewSession) {
            newSession()
            input = TextFieldValue("")
        }
        insertSnippetAtCursor(snippet, quoted = true)
    }

    /**
     * 把收藏夹里的一段文本加进输入框。
     *
     * 与 [addAnswerText] 的唯一差别是不包 `<quoted_answer>`：收藏是用户自己挑下来的素材
     * （一段要求、一份清单），下次多半要在此基础上改写，贴成「引用」反而要多删一次标签。
     */
    fun insertFavoriteText(text: String) {
        val snippet = text.trim()
        if (snippet.isEmpty()) return
        insertSnippetAtCursor(snippet, quoted = false)
    }

    /**
     * 把一段文本插到光标处（有选区时替换选区），前后按需补空行。
     *
     * 搬过来的多半是一整段话或代码，和上下文黏在同一行就会被当成同一段。
     * 加完把焦点交回输入框，接着补问题即可。
     *
     * @param quoted true 时给正文包一层引用标签，且光标落在闭合标签之后（用户接着写的就是自己的话）；
     *   false 时光标直接停在插入内容末尾——纯文本插进去就是用户要写的东西的一部分。
     */
    private fun insertSnippetAtCursor(snippet: String, quoted: Boolean) {
        val value = input
        val raw = value.text
        val start = value.selection.min.coerceIn(0, raw.length)
        val end = value.selection.max.coerceIn(0, raw.length)
        val before = raw.substring(0, start)
        val after = raw.substring(end)
        val lead = when {
            before.isEmpty() -> ""
            before.endsWith("\n\n") -> ""
            before.endsWith("\n") -> "\n"
            else -> "\n\n"
        }
        val body = if (quoted) quotedAnswerBlock(snippet) else snippet
        val tail = when {
            // 引用块后面固定留两行：光标停在那里，用户的提问天然与引用分开，不会混进标签里。
            quoted -> if (after.startsWith("\n")) "" else "\n\n"
            // 纯文本只在后面还有内容时才分隔：空草稿里插一条，末尾不该凭空多出空行。
            after.isEmpty() || after.startsWith("\n") -> ""
            else -> "\n\n"
        }
        val block = lead + body + tail
        val caret = if (quoted) before.length + block.length else before.length + lead.length + body.length
        input = TextFieldValue(before + block + after, TextRange(caret))
        // 焦点交回输入框：光标已经落在该继续写的位置，不需要再点一下。
        inputFocusTick++
    }

    /**
     * 打字时的内联补全尾巴：草稿是某条候选的前缀时返回剩余部分，否则为空。
     *
     * 只交给 [MentionHighlightTransformation] 画在显示层，绝不写进 [input]：
     * @ 文件块的定位、光标与选区全部基于 `input.text` 的字符偏移，多一个字符就会整体错位。
     * 也不是状态：草稿一变它自然重算，不需要跟输入同步。
     */
    val ghostSuffix: String
        get() {
            val value = input
            val draft = value.text
            if (draft.isEmpty()) return ""
            // 只在光标停在末尾时补全：插入点不在尾部，尾巴就没有正确的落笔位置。
            if (!value.selection.collapsed || value.selection.end != draft.length) return ""
            val hit = currentSuggestions.firstOrNull {
                it.length > draft.length && it.startsWith(draft)
            } ?: return ""
            return hit.substring(draft.length)
        }

    /**
     * Tab：接受补全。空输入用首条候选整句，否则把 ghost 尾巴接上去。
     *
     * @return 是否真的接受了内容（没命中时返回 false，Tab 继续走焦点切换）。
     */
    fun acceptSuggestion(): Boolean {
        val draft = input.text
        if (draft.isEmpty()) {
            val first = currentSuggestions.firstOrNull() ?: return false
            input = TextFieldValue(first, TextRange(first.length))
            return true
        }
        val suffix = ghostSuffix
        if (suffix.isEmpty()) return false
        val text = draft + suffix
        input = TextFieldValue(text, TextRange(text.length))
        return true
    }

    /** Esc：收起本轮候选；正在飞行的预测结果也一并作废。 */
    fun dismissSuggestions(): Boolean {
        if (suggestions.isEmpty()) return false
        suggestions = emptyList()
        suggestionGeneration++
        return true
    }

    /** 每次发送消息后自增，用于把消息列表强制滚到底部。 */
    var scrollToBottomTick by mutableStateOf(0)

    /**
     * 每个会话最近一次的上下文用量（key = 会话 id）。
     *
     * 按会话存而不是全局存一份：切换标签页后显示的是那个会话自己的量，
     * 不必为了看数字重建 system prompt 重算。数字随会话落盘（见 [persistUsage]），
     * 重启后由 [restoreUsage] 读回；分母与编码标签按当前设置重算。
     */
    internal val usageBySession = mutableStateMapOf<String, ContextUsage>()

    /** 当前会话的上下文用量；本次进程还没发过请求时为 null（输入区不显示用量）。 */
    val contextUsage: ContextUsage? get() = usageBySession[activeSession.id]

    /**
     * 恢复会话时把上次的用量读回内存。
     *
     * 只有数字来自磁盘：当时按那份历史算出的估算与实测值，历史没变就仍然成立。
     * 预算与编码标签必须按当前设置重算——两次启动之间换了模型（或改了上下文窗口），
     * 旧分母就是错的，进度环会画偏。
     */
    private fun restoreUsage(sessionId: String) {
        applyRestoredUsage(sessionId, store.readUsage(sessionId))
    }

    /**
     * 把已经读回来的用量快照装进内存。
     *
     * 与 [restoreUsage] 分开是为了让读盘能发生在后台线程：历史会话打开时先一次性读回
     * 消息 / 变更 / 用量，回到 EDT 再逐个装填，避免三次同步 IO 串在点击路径上。
     */
    internal fun applyRestoredUsage(sessionId: String, saved: SessionUsage?) {
        if (saved == null) return
        usageBySession[sessionId] = ContextUsage(
            estimatedTokens = saved.estimatedTokens,
            measuredTokens = saved.measuredTokens,
            measuredCompletionTokens = saved.measuredCompletionTokens,
            measuredAgainstEstimate = saved.measuredAgainstEstimate,
            budgetTokens = currentBudgetTokens(),
            encoding = currentEncodingLabel(),
        )
    }

    /** 当前可用预算；与发送时用同一口径，否则环的比例会跳。 */
    private fun currentBudgetTokens(): Int {
        val settings = LlmSettings.getInstance().settings
        return settings.activeContextLength().coerceAtLeast(1)
    }

    private fun currentEncodingLabel(): String =
        TokenCounter.encodingLabelFor(LlmSettings.getInstance().settings.getActiveModel().name)

    /**
     * 把会话当前的用量落盘，供下次启动恢复。
     *
     * 每个更新点都要调一次（实测到达、轮末估算刷新、本轮回滚）：用量只有这几个入口，
     * 落盘越靠后漏的窗口越大。写盘丢到后台线程——调用点都在 EDT 上，
     * 而这只是一次几百字节的覆盖写。
     */
    internal fun persistUsage(sessionId: String) {
        val usage = usageBySession[sessionId] ?: return
        val snapshot = SessionUsage(
            estimatedTokens = usage.estimatedTokens,
            measuredTokens = usage.measuredTokens,
            measuredCompletionTokens = usage.measuredCompletionTokens,
            measuredAgainstEstimate = usage.measuredAgainstEstimate,
            budgetTokens = usage.budgetTokens,
            encoding = usage.encoding,
        )
        getApplication().let { app ->
            // 关窗/退出时线程池已经拒绝新任务：用量丢了无关紧要，不能让异常冒到 EDT 上。
            runCatching {
                app.executeOnPooledThread { runCatching { store.writeUsage(sessionId, snapshot) } }
            }
        }
    }

    /** 历史提问跳转的目标条目；由消息列表负责滚动与高亮。 */
    var historyJumpTarget by mutableStateOf<UiItem.User?>(null)
        private set

    /** 跳转序号：重复选中同一条也要重新触发一次滚动。 */
    var historyJumpTick by mutableStateOf(0L)
        private set

    /** 历史提问浮层里的选中项（最近一次跳转的提问）。 */
    var selectedHistoryQuestion by mutableStateOf<UiItem.User?>(null)
        private set

    /** @ 引用选择器：是否展开、搜索词、当前高亮项。 */
    var mentionOpen by mutableStateOf(false)
    var mentionQuery by mutableStateOf("")
    var mentionSelected by mutableStateOf(0)

    /**
     * 粘贴模式：false = 原样贴文字；true = 把剪贴板里的代码换成 `@文件#L起-止` 引用块。
     *
     * 开关在输入卡片上方工具行的最后一个按钮，悬停可查看当前模式。
     */
    var pasteAsReference by mutableStateOf(false)

    /**
     * 输入框里 `@文件名` → 真实相对路径。
     * 输入框只展示文件名，发送时需要靠这张表还原成路径；同名文件以最近一次插入的为准。
     */
    internal val mentionResolution = HashMap<String, String>()

    /**
     * 已通过文件选择器插入的文件名，输入框据此把它们渲染成「文件块」。
     * 只认这些名字：用户手敲出来的普通文字永远不会被并进文件块。
     */
    val mentionNames: List<String> get() = mentionResolution.keys.toList()

    /** 当前运行模式：Craft（可改代码）/ Chat（只对话），同时作为 turn_context 的 Mode 字段。 */
    var mode by mutableStateOf("Craft")

    /** 已经请求过自动标题的会话 id：每个标签页最多自动生成一次，避免多轮重复请求。 */
    internal val autoTitleRequested = HashSet<String>()

    internal companion object {
        /** 一条消息最多附几张图：再多既贵又没必要，批量看多图请用 read_image。 */
        const val MAX_ATTACHED_IMAGES = 4

        /** 选择 / 粘贴时认得的图片扩展名：文件选择器的过滤器与剪贴板判断共用这一份。 */
        val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "gif", "webp")

        /**
         * 剪贴板里可能承载图片的 MIME。
         *
         * 很多应用（CleanShot、微信、浏览器）不放位图，只放这几类字节流；
         * 少了这几条就会出现「复制了图片但粘贴没反应」。
         */
        val IMAGE_CLIPBOARD_MIMES = listOf("image/png", "image/jpeg")
    }

    /** 正在进行中的标题请求（自动 + 手动共用），防止同一会话并发请求。 */
    internal val titleRequestInFlight = HashSet<String>()

    init {
        val metas = store.listSessions()
        val byId = metas.associateBy { it.id }
        // 只恢复上次还开着的标签；没有记录（升级前的老索引）就沿用「全部打开」的老口径，
        // 并在下面把这份清单落盘，之后关掉标签才不会再被重启复活。
        val toRestore = store.readOpenSessionIds()?.let { ids -> ids.mapNotNull { byId[it] } } ?: metas
        toRestore.forEach { meta ->
            val session = UiSession(meta.id)
            session.title = meta.title
            restore(session, store.loadMessages(meta.id))
            // 上一轮改过文件的处理结论：重开时卡片上的行状态靠它恢复。
            restoreChangeState(session)
            // 历史已恢复成上一次的样子，用量数字同样可以直接用回上次的。
            restoreUsage(meta.id)
            sessions += session
        }
        if (sessions.isEmpty()) {
            val meta = store.createSession(ChatSessionStore.DEFAULT_TITLE)
            sessions += UiSession(meta.id).also { it.title = meta.title }
        }
        val activeId = store.getActiveSessionId()
        activeIndex = sessions.indexOfFirst { it.id == activeId }.takeIf { it >= 0 } ?: 0
        store.setActiveSessionId(activeSession.id)
        persistOpenSessions()
        // 关项目时没有「轮末」可等：把每个会话的过程记录、界面状态与标签清单同步写完。
        Disposer.register(project, object : Disposable {
            override fun dispose() {
                sessions.toList().forEach { flushSession(it) }
                parkedSessions.values.toList().forEach { flushSession(it) }
                pendingOpenSessionIds?.let { ids ->
                    try {
                        store.writeOpenSessionIds(ids)
                    } catch (e: Exception) {
                        REQUEST_LOG.warn("flush open sessions on shutdown failed", e)
                    }
                }
            }
        })
    }

    val activeSession: UiSession get() = sessions[activeIndex.coerceIn(sessions.indices)]

    /**
     * 恢复上一轮的变更处理结论。
     *
     * 只有轮次对得上才套用：结论里记的轮次比当前轮小，说明留着它的是更早的改动，
     * 而卡片只展示当前轮，套上就会把「已保留」张冠李戴到新改的文件上。
     */
    private fun restoreChangeState(session: UiSession) {
        applyRestoredChangeState(session, store.readChangeState(session.id))
    }

    /**
     * 把已经读回来的变更结论装进会话。
     *
     * 与 [restoreChangeState] 分开是为了让读盘挪到后台线程（见 [openHistorySession]）。
     */
    internal fun applyRestoredChangeState(session: UiSession, state: SessionChangeState?) {
        if (state == null) return
        if (state.round != roundIndexOf(session)) return
        session.settledChanges.putAll(state.settled)
    }

    /** 把当前轮的结论落盘：每次保留/撤销都整份覆写，只留最近一轮。 */
    internal fun persistChangeState(session: UiSession) {
        store.writeChangeState(
            session.id,
            SessionChangeState(round = roundIndexOf(session), settled = session.settledChanges.toMap()),
        )
    }

    /**
     * 轮次序号（1-based），与卡片上「本轮」的口径一致：最后一条提问排在前面时取的是它的序号。
     *
     * 一轮 = 用户发一次请求到模型给出最终回复。ask_user 的回答也是一次发送，
     * 因而同样是一轮的开头，一起计数（见 [UiItem.User.answering]：那里只影响这条消息画不画气泡）。
     */
    private fun roundIndexOf(session: UiSession): Int =
        session.items.count { it is UiItem.User }

    /**
     * 把最新一份计划写到本轮消息流里那张计划卡上。
     *
     * [keepPlanCards] 一个计划周期只保留第一张卡：后续每次 todo_write / PlanUpdated
     * 追加的新卡都会被过滤掉，界面于是永远停在「刚写出来」的 0/N。这里改为原地更新
     * 被保留的那张，卡片和折叠进度才跟着模型推进。
     */
    internal fun updatePlanCard(session: UiSession, round: Int, items: String) {
        if (items.isBlank()) return
        val start = session.items.indexOfLast { it is UiItem.User }
        if (start < 0) return
        // 与 keepPlanCards 同一个口径：本轮第一张 ok != false 的 todo_write 卡。
        val kept = session.items.subList(start + 1, session.items.size)
            .firstOrNull { it is UiItem.Tool && it.name == TODO_WRITE_TOOL && it.ok != false }
        if (kept is UiItem.Tool) {
            kept.livePlanItems = items
        } else {
            planCardOf(items, round)?.let { session.items += it }
        }
    }

    /** 折叠状态的稳定 key：保存与恢复必须算出同一个值，否则重启后贴不回原条目。 */
    private fun expandedKey(item: UiItem, userIndex: Int): String = when (item) {
        is UiItem.User -> "user:$userIndex"
        is UiItem.Thinking -> "thinking:${item.round}"
        is UiItem.Tool -> if (item.callId.isNotBlank()) {
            "tool:${item.callId}"
        } else {
            "tool:${item.round}:${item.name}"
        }
        else -> ""
    }

    /**
     * 把当前会话的界面状态整份落盘：排队提问、审批结论、各类折叠状态。
     *
     * 在停止、审批决定、队列变动与项目关闭时调用。整份覆写而非增量追加——
     * 队列会重排、折叠会反复切换，没有可追加的「事件」语义。
     */
    internal fun persistUiState(session: UiSession) {
        val expanded = HashMap<String, Boolean>()
        val approvals = ArrayList<StoredApproval>()
        var userIndex = 0
        session.items.forEach { item ->
            val key = expandedKey(item, userIndex)
            if (item is UiItem.User) userIndex++
            when (item) {
                is UiItem.User -> {
                    expanded["$key:context"] = item.contextExpanded
                    expanded["$key:process"] = item.processExpanded
                    item.todosExpanded?.let { expanded["$key:todos"] = it }
                    item.changesExpanded?.let { expanded["$key:changes"] = it }
                    expanded["$key:roundChanges"] = item.roundChangesExpanded
                    expanded["$key:roundSubAgents"] = item.roundSubAgentsExpanded
                    expanded["$key:roundProgress"] = item.roundProgressExpanded
                    expanded["$key:subAgents"] = item.subAgentsExpanded
                }
                is UiItem.Thinking -> expanded["$key:expanded"] = item.expanded
                is UiItem.Tool -> {
                    expanded["$key:expanded"] = item.expanded
                    item.askUserExpanded?.let { expanded["$key:askUser"] = it }
                    item.planExpanded?.let { expanded["$key:plan"] = it }
                    expanded["$key:changes"] = item.changesExpanded
                    item.commandApproval?.let { a ->
                        approvals += StoredApproval(
                            id = a.request.id,
                            callId = a.request.callId,
                            command = a.request.command,
                            cwd = a.request.cwd.orEmpty(),
                            reason = a.request.reason,
                            decision = a.decision?.name.orEmpty(),
                        )
                    }
                }
                else -> Unit
            }
        }
        // data URL 不进侧文件：沿用消息图片的指纹文件名，恢复时再换回。
        val imageNames = session.queue.map { turn ->
            runCatching { store.saveImages(session.id, turn.images) }.getOrDefault(emptyList())
        }
        val queue = session.queue.mapIndexed { index, turn ->
            QueuedTurnDraft(
                id = turn.id,
                text = turn.text,
                imageNames = imageNames[index],
                imageLabels = turn.imageLabels,
                mode = turn.mode,
                answersAskUser = turn.answersAskUser,
                mentionResolution = turn.mentionResolution,
                mentionNames = turn.mentionNames,
            )
        }
        try {
            store.writeUiState(
                session.id,
                SessionUiState(
                    queue = queue,
                    queuePaused = session.pausedForAnswer || session.queuePausedByStop,
                    approvals = approvals,
                    expanded = expanded,
                ),
            )
        } catch (e: Exception) {
            REQUEST_LOG.warn("persist ui state failed: session=${session.id}", e)
        }
    }

    /** 把界面快照贴回刚恢复的会话；调用时 items 已由 [restore] 重建完。 */
    internal fun applyRestoredUiState(session: UiSession, state: SessionUiState?) {
        if (state == null) return
        var userIndex = 0
        session.items.forEach { item ->
            val key = expandedKey(item, userIndex)
            if (item is UiItem.User) userIndex++
            when (item) {
                is UiItem.User -> {
                    state.expanded["$key:context"]?.let { item.contextExpanded = it }
                    state.expanded["$key:process"]?.let { item.processExpanded = it }
                    state.expanded["$key:todos"]?.let { item.todosExpanded = it }
                    state.expanded["$key:changes"]?.let { item.changesExpanded = it }
                    state.expanded["$key:roundChanges"]?.let { item.roundChangesExpanded = it }
                    state.expanded["$key:roundSubAgents"]?.let { item.roundSubAgentsExpanded = it }
                    state.expanded["$key:roundProgress"]?.let { item.roundProgressExpanded = it }
                    state.expanded["$key:subAgents"]?.let { item.subAgentsExpanded = it }
                }
                is UiItem.Thinking -> state.expanded["$key:expanded"]?.let { item.expanded = it }
                is UiItem.Tool -> {
                    state.expanded["$key:expanded"]?.let { item.expanded = it }
                    state.expanded["$key:askUser"]?.let { item.askUserExpanded = it }
                    state.expanded["$key:plan"]?.let { item.planExpanded = it }
                    state.expanded["$key:changes"]?.let { item.changesExpanded = it }
                }
                else -> Unit
            }
        }
        // 已决的审批卡恢复成只读形态：decision 非空，按钮区自动隐藏（见 CommandApprovalCard）。
        val approvals = state.approvals.associateBy { it.callId }
        session.items.forEach { item ->
            if (item !is UiItem.Tool) return@forEach
            val saved = approvals[item.callId] ?: return@forEach
            // 没写下决定就重启（进程被强杀）时按取消处理：进程里已经没有等这个 deferred 的 agent，
            // 留成「待决定」会让卡片永远可点却点不动。
            val decision = runCatching { CommandDecision.valueOf(saved.decision) }.getOrNull()
                ?: CommandDecision.CANCEL
            item.commandApproval = CommandApprovalUi(
                CommandApprovalRequest(
                    id = saved.id,
                    callId = saved.callId,
                    command = saved.command,
                    cwd = saved.cwd.ifBlank { null },
                    reason = saved.reason,
                ),
            ).also { it.decision = decision }
        }
        state.queue.forEach { draft ->
            session.queue += QueuedTurn(
                id = draft.id,
                text = draft.text,
                images = runCatching { store.loadImages(session.id, draft.imageNames) }.getOrDefault(emptyList()),
                imageLabels = draft.imageLabels,
                mode = draft.mode,
                answersAskUser = draft.answersAskUser,
                mentionResolution = draft.mentionResolution,
                mentionNames = draft.mentionNames,
                // 编辑器现场是发送那一刻的快照，重启后已过时，不落盘。
                editorSnapshot = null,
            )
        }
        // 恢复出来的队列一律不自动跑：点「插队」或再发一句才放行。
        session.queuePausedByStop = state.queuePaused || session.queue.isNotEmpty()
        nextQueuedTurnId = maxOf(nextQueuedTurnId, session.queue.maxOfOrNull { it.id + 1 } ?: 0)
    }

    /** 项目关闭前把这一轮尚未落盘的过程记录和界面状态都写完。 */
    private fun flushSession(session: UiSession) {
        try {
            session.turnRecorder?.flushPending()
            persistUiState(session)
        } catch (e: Exception) {
            REQUEST_LOG.warn("flush session on shutdown failed: session=${session.id}", e)
        }
    }

    internal fun restore(session: UiSession, stored: List<StoredMessage>) {
        // 图片只落文件名，字节另存：这里统一读回 data URL，供气泡上的文件名块与下一轮请求共用。
        // 逐张读而不是一把读：某一张读不出来（旧数据、文件被删）时连它的名字一起跳过，
        // 否则后面几张的文件名会整体前移，点点那张图就开出了别的图。
        val imagesByRecord = stored.associateWith { item ->
            item.images.indices.mapNotNull { index ->
                val url = store.loadImages(session.id, listOf(item.images[index])).firstOrNull()
                    ?: return@mapNotNull null
                url to item.imageLabels.getOrNull(index)
            }
        }
        val imageUrls = imagesByRecord.mapValues { (_, pairs) -> pairs.map { it.first } }
        // chip 的数字只有一份口径：正常轮与下面「补提」的轮走同一段代码。
        fun applyUsage(target: UiItem.Assistant, saved: StoredUsage) {
            target.tokens = saved.completionTokens
            target.promptTokens = saved.promptTokens
            target.seconds = saved.seconds
            target.usage = saved.toLlmUsageOrNull()
        }
        // 一轮的收尾检查：末轮带工具调用（ask_user）时正文只落成过程说明，照原样恢复会被折进过程组、
        // 底部的用量 chip 也消失（最后一轮的 usage 挂在带 toolCalls 的那条历史记录上，恢复时会被跳过）。
        // 所以每轮结束时再看一眼：这轮没有任何「最终回答」，就把最后一段正文提上来。
        // 只提「末轮自己写的那段」：早几轮的过程说明（「我先查一下」）被提成结论只会误导用户。
        var turnHasAnswer = false
        var lastTextItem: UiItem.Assistant? = null
        var turnLastRound = 0
        var turnUsage: StoredUsage? = null
        fun settleTurn() {
            val item = lastTextItem
            if (item != null && !turnHasAnswer && item.round == turnLastRound) {
                item.isFinal = true
                turnUsage?.let { applyUsage(item, it) }
            }
            turnHasAnswer = false
            lastTextItem = null
            turnLastRound = 0
            turnUsage = null
        }
        // 同一轮的同一段正文不画第二遍：过程说明与历史投影本来就是一条文本写两份，
        // 恢复时必须按「可见一次」处理（旧版本写下的数据里两份可能都不带 toolCalls）。
        fun textKey(round: Int, content: String): String = "$round\u0000$content"
        // 记下「这段文字已经渲染成哪个条目」：后面若来一条同文本的 assistant 记录，
        // 要把它提成最终回答，而不是只记一句「本轮有答案」就算了（见下面的去重分支）。
        val renderedTexts = HashMap<String, UiItem.Assistant>()
        stored.forEach { item ->
            when (item.kind) {
                StoredMessage.KIND_THINKING ->
                    session.items += UiItem.Thinking(item.content.orEmpty(), item.round).also { it.expanded = false }
                StoredMessage.KIND_TOOL ->
                    session.items += UiItem.Tool(
                        item.toolName.orEmpty(),
                        item.toolArgs.orEmpty(),
                        item.round,
                        item.toolCallId.orEmpty(),
                    ).also {
                        it.result = item.content
                        it.ok = item.ok
                        // 恢复落盘的变更摘要：历史轮次的折叠块与 Diff 都靠它重建。
                        it.changes = item.changes.mapNotNull { change -> change.toUi() }
                    }
                StoredMessage.KIND_PROCESS_TEXT -> {
                    val content = item.content.orEmpty()
                    if (content.isNotBlank()) {
                        val assistant = UiItem.Assistant(content, item.round).also { it.isFinal = false }
                        renderedTexts[textKey(item.round, content)] = assistant
                        session.items += assistant
                        lastTextItem = assistant
                    }
                }
                else -> when (item.role) {
                    // 历史里的用户消息头部带着当轮的 turn_context：
                    // 气泡只显示原始提问，快照仍可通过「本轮上下文」展开查看。
                    Role.USER -> {
                        // 新的一条提问就是新一轮的开头（ask_user 的回答也是）：上一轮到此归档。
                        settleTurn()
                        val content = item.content.orEmpty()
                        // 本轮贴过的图原样恢复：名字跟着图走，重启后气泡上看到的与发送时一致。
                        val pairs = imagesByRecord[item].orEmpty()
                        session.items += UiItem.User(
                            text = ConversationContextBuilder.stripTurnContext(content),
                            images = pairs.map { it.first },
                            imageLabels = pairs.map { it.second.orEmpty() },
                        ).also {
                            it.context = ConversationContextBuilder.extractTurnContext(content).ifBlank { null }
                        }
                    }
                    Role.ASSISTANT -> {
                        val content = item.content.orEmpty()
                        // round=0 是「历史投影」用的记录（见 Message.toStored：只有最终回答带真轮次）。
                        // 它若覆盖 turnLastRound，settleTurn 的 round 相等判断就永远不成立，
                        // 这一轮的正文只能留在过程组里——切回会话时列表末尾就只剩总览摘要行。
                        if (item.round > 0) turnLastRound = item.round
                        // 带 toolCalls 的那条可能就是最后一轮：它的 usage 要留给本轮「补提」的那段正文。
                        item.usage?.let { turnUsage = it }
                        if (item.toolCalls.isEmpty() && content.isNotBlank()) {
                            val already = renderedTexts[textKey(item.round, content)]
                            if (already == null) {
                                // 带上轮次：轮次标题与阶段分隔线靠它对齐，也能让摘要里的模型调用次数对得上。
                                val assistant = UiItem.Assistant(content, item.round).also {
                                    // 落过用量的回答：把 chip 的数字原样恢复，否则重启后只剩一个光秃秃的「复制」按钮。
                                    item.usage?.let { saved -> applyUsage(it, saved) }
                                }
                                renderedTexts[textKey(item.round, content)] = assistant
                                session.items += assistant
                                lastTextItem = assistant
                                turnHasAnswer = true
                            } else {
                                // 同一段文字已经作为过程说明显示过：不再画第二遍，但这一轮确实有最终回答。
                                // 必须就地提成 isFinal：只置 turnHasAnswer 的话，那条正文会一直留在过程组里，
                                // 而 settleTurn 也不会再提升它——界面上就是「最终回答消失、只剩摘要行」。
                                already.isFinal = true
                                item.usage?.let { saved -> applyUsage(already, saved) }
                                lastTextItem = already
                                turnHasAnswer = true
                            }
                        }
                    }
                    else -> Unit
                }
            }
        }
        // 最后一段（正在等的这一轮）也要收尾：否则末轮带 ask_user 的报告永远等不到「下一条提问」。
        settleTurn()
        // 把每条 ask_user 与它的下一条用户消息对上：重新打开会话时，
        // 已选项依然高亮、其余选项依然禁用，而不是又变回一张待回答的卡片。
        restoreAskUserAnswers(session.items)
        // 消息流里保留的那张计划卡：每次进度更新都落了一条新的 todo_write，
        // 恢复后把本轮最后一份进度贴回去，否则重启又退回「刚写出来」的 0/N。
        val lastUserIndex = stored.indexOfLast {
            it.kind == StoredMessage.KIND_MESSAGE && it.role == Role.USER
        }
        val lastPlanIndex = stored.indexOfLast {
            it.kind == StoredMessage.KIND_TOOL && it.toolName == TODO_WRITE_TOOL
        }
        if (lastPlanIndex >= 0 && lastPlanIndex > lastUserIndex) {
            val record = stored[lastPlanIndex]
            planItemsArgument(record.toolArgs.orEmpty())?.let { items ->
                updatePlanCard(session, record.round, items)
            }
        }
        // 界面快照在条目重建之后贴回：折叠态、审批结论、排队提问都按稳定 key 对号入座。
        applyRestoredUiState(session, runCatching { store.readUiState(session.id) }.getOrNull())
        // 完整历史（含 assistant/tool 消息）单独维护，供下一轮请求使用。
        session.messages += rebuildHistory(stored, imageUrls)
    }

    /** 最近一次要落盘的打开清单；后台线程取走后清空。 */
    @Volatile
    internal var pendingOpenSessionIds: List<String>? = null

    /** 是否已经有一次写盘在排队：连续调用只排一次，避免同一份索引被反复重写。 */
    @Volatile
    internal var openSessionFlushScheduled = false

    /**
     * 收起但仍在内存里的会话（key = 会话 id）。
     *
     * 为什么留着：从历史里重新打开时要原样恢复界面、图片缓存与「改动前全文」（撤销靠它），
     * 按磁盘内容重建会把这些丢掉。代价只是一个 UiSession 对象，与它原本在标签栏里占的一样。
     */
    internal val parkedSessions = HashMap<String, UiSession>()

    /** 删除会话的全部落盘内容，并清掉按会话 id 记账的内存缓存。 */
    internal fun deleteSessionFiles(sessionId: String) {
        store.deleteSession(sessionId)
        // 内存里收起的副本也不能留着：会话已经不存在，放回来只会得到一段存不下去的对话。
        parkedSessions.remove(sessionId)
        // 用量数据跟着会话走：会话没了，数字也得一起清掉，否则重建同 id 会话会显示旧值。
        usageBySession.remove(sessionId)
        // 标题请求的两份账也是按 id 记的：不清掉，将来重建同 id 会话会以为标题已经生成过。
        autoTitleRequested.remove(sessionId)
        titleRequestInFlight.remove(sessionId)
    }

    // -----------------------------------------------------------------------
    // 历史会话浮层
    // -----------------------------------------------------------------------

    /**
     * 历史浮层里列出的会话，按最近更新倒序。
     *
     * 每次展开都从索引重读一份快照：标签栏是「现在开着的」，浮层是「盘上存着的」，
     * 手动删除后两边会不一致，重读一遍比分情况建同步逻辑简单得多。
     */
    val historySessions = mutableStateListOf<SessionMeta>()

    /** 历史浮层是否展开；展开时它盖住整个对话页，只有它接受点击。 */
    var historyOpen by mutableStateOf(false)
        internal set

    /**
     * 停止当前会话的生成；排队中的提问原样保留，但暂停不再自动接下一条。
     *
     * 直接放队列继续跑会出现「点了停止却接着发下一条」；清空又会丢掉用户
     * 已经写好、只是还没轮到的提问。这里保留队列并置暂停态，排队卡片仍在，
     * 点「插队」或再发一句即可放行；状态整份落盘，重启后也还在。
     */
    fun stop() {
        val session = activeSession
        if (!session.busy) return
        cancelCurrentTurn(session)
        // 卡片已经上屏但还在等 catch 收尾：这里同步把剩余过程记录写完，
        // 用户点完停止立刻关掉 IDE 也不会丢掉刚出现的卡片。
        session.turnRecorder?.flushPending()
        val queued = session.queue.size
        if (queued > 0) session.queuePausedByStop = true
        // 取消意味着不再重试：那句「N 秒后重试」立刻收回，不跟下一轮混淆。
        session.retryNotice = null
        persistUiState(session)
        if (queued > 0) notify("已停止，$queued 条排队消息已保留；点「插队」可继续发送")
    }

    /**
     * 只掐断当前这一轮，不动队列。
     *
     * 与 [stop] 分开是因为「停止并插队」要的正是这个组合：断掉在飞请求、把队列留着，
     * 收尾时 `runTurn` 的 finally 会照常 `startNextTurn`，队首就是刚插上来的那条。
     */
    private fun cancelCurrentTurn(session: UiSession) {
        // 先真正断掉在飞的请求：只把 indicator 标成已取消要等下一个事件才被发现，
        // 而等首个 token（常几十秒）、等工具跑完这段时间里，点了等于没点。
        session.cancelTurn?.invoke()
        // 再从点击那一刻就给出反馈：工具已开跑时只能等它返回，没有提示会让人以为没点上。
        session.canceling = true
        // 取消句柄可能还没就位（发送后立刻点停止）：先记下意图，任务启动时自己取消。
        val indicator = session.indicator
        if (indicator != null) {
            indicator.cancel()
        } else if (session.generating) {
            session.stopRequested = true
        }
        // 取消意味着不再重试：那句「N 秒后重试」立刻收回，不跟下一轮混淆。
        session.retryNotice = null
    }

    // -----------------------------------------------------------------------
    // 排队消息：插队 / 停止并插队 / 删除
    // -----------------------------------------------------------------------

    /**
     * 把第 [index] 条排队提问提到队首。
     *
     * 正在生成时只是重排：当前轮收尾后 `startNextTurn` 取到的就是它。
     * 会话空闲时（理论上队列非空即 busy，这里兜一层）立刻开始执行。
     */
    fun promoteQueued(index: Int) {
        val session = activeSession
        val turn = session.queue.getOrNull(index) ?: return
        // 队首本来就是下一条，除非暂停中：那时点它等于「不回答这张卡片（或停止后继续），先跑这条」。
        if (index == 0 && !session.pausedForAnswer && !session.queuePausedByStop) return
        if (index != 0) {
            session.queue.removeAt(index)
            session.queue.add(0, turn)
        }
        // 用户明确要求先跑这一条：两种暂停到此为止，否则它会一直卡在队首。
        session.pausedForAnswer = false
        session.queuePausedByStop = false
        persistUiState(session)
        startNextTurn(session)
    }

    /**
     * 停掉当前这一轮，并把第 [index] 条排队提问提到队首。
     *
     * 与 [stop] 的区别：队列不清空。当前轮断流收尾后，`runTurn` 的 finally
     * 照常接队首，于是刚插上来的这条立刻开跑，其余排队项顺序不变。
     */
    fun stopAndPromoteQueued(index: Int) {
        val session = activeSession
        val turn = session.queue.getOrNull(index) ?: return
        if (index != 0) {
            session.queue.removeAt(index)
            session.queue.add(0, turn)
        }
        // 用户点这一下就是要它先跑：两种暂停都到此为止。
        session.queuePausedByStop = false
        if (session.generating) {
            cancelCurrentTurn(session)
        } else {
            session.pausedForAnswer = false
            startNextTurn(session)
        }
        persistUiState(session)
    }

    /**
     * 删掉第 [index] 条排队提问。
     *
     * 它若是对 ask_user 卡片的回答，卡片不会被卡在「已回答」：那个标记是在执行时
     * （`runTurn` 里）才落的，没轮到就删掉，卡片仍停在待回答，用户可以重新回答。
     */
    fun removeQueued(index: Int) {
        val session = activeSession
        if (index !in session.queue.indices) return
        session.queue.removeAt(index)
        // 暂停期间把队列删空：没有待跑的条目了，标记留着只会让下一次发送卡住。
        if (session.queue.isEmpty()) {
            session.pausedForAnswer = false
            session.queuePausedByStop = false
        }
        persistUiState(session)
    }

    // -----------------------------------------------------------------------
    // 历史提问浮层
    // -----------------------------------------------------------------------

    /** 跳到指定的历史提问：登记选中项并递增序号，消息列表据此滚动并短暂高亮。 */
    fun jumpToHistoryQuestion(question: UiItem.User) {
        selectedHistoryQuestion = question
        historyJumpTarget = question
        historyJumpTick++
    }

    /**
     * 编辑器右键菜单入口。
     *
     * 只把「要做什么」写进提问，代码由 turn_context 的 Selected Code 承载：
     * 气泡保持简短，模型仍能同时看到文件路径与行号。
     */
    fun submitSelection(snippet: CodeSelection, prompt: String?, editMode: Boolean) {
        // 先登记选区：用户随后点进输入框时编辑器选区会消失，这一轮仍要带上这段代码。
        // 同一文件同一区间重复添加时只保留最新一份（内容以本次采集为准）。
        pendingSelections.removeAll {
            it.absolutePath == snippet.absolutePath &&
                it.startLine == snippet.startLine &&
                it.endLine == snippet.endLine
        }
        if (pendingSelections.size >= TurnContextBuilder.MAX_SELECTIONS) {
            // 上限之后不再接收：每段代码都占上下文预算，静默丢弃反而让人以为已经带上。
            notify("本轮最多同时引用 ${TurnContextBuilder.MAX_SELECTIONS} 段代码，请先发送或删减引用")
            return
        }
        pendingSelections += snippet
        // 「改代码」只把只读模式拉回可写：Chat 是纯对话，带着一段代码进来却改不了，
        // 用户还得自己再切一次。Plan 保留原样——它本来就会改文件，只是先出计划，
        // 强行顶回 Craft 等于把用户选的编排流程丢掉。
        if (editMode && mode.equals("Chat", ignoreCase = true)) mode = "Craft"
        if (!prompt.isNullOrBlank()) {
            input = TextFieldValue(prompt, TextRange(prompt.length))
            send()
            return
        }
        // 展示路径可能带 Windows 反斜杠，先归一化，插入的文件块才取到正确的文件名。
        insertMention(
            path = snippet.displayPath.replace(File.separatorChar, '/'),
            startLine = snippet.startLine,
            endLine = snippet.endLine,
        )
        inputFocusTick++
    }

    /**
     * 本轮要注入的编辑器快照。
     *
     * 右键菜单带来的选区优先于实时采集：用户点进输入框后编辑器选区已经消失，
     * 只有点击菜单那一刻的快照还留着。单段时沿用旧行为（Active File 指向选区所在文件、
     * 格式不变），多段时 Active File 保持实时现场，每段代码自带文件路径。
     */
    internal fun editorSnapshotWith(live: TurnContextBuilder.EditorSnapshot?): TurnContextBuilder.EditorSnapshot? {
        if (pendingSelections.isEmpty()) return live
        if (pendingSelections.size == 1) return pendingSelections.first().toEditorSnapshot(live)
        return TurnContextBuilder.EditorSnapshot(
            activeFile = live?.activeFile,
            activeAbsolutePath = live?.activeAbsolutePath,
            cursorLine = live?.cursorLine,
            diagnostics = live?.diagnostics.orEmpty(),
            selections = pendingSelections
                .take(TurnContextBuilder.MAX_SELECTIONS)
                .map { it.toSelection() },
        )
    }

    /**
     * ask_user 卡片里点选项直接算一次回答。
     *
     * 输入框是空的就发出去：点选项本身就是「这就是我的答案」，
     * 不该再要求用户先去输入框敲一遍。输入框已有草稿时只回填，不发送——
     * 用户可能正在写别的补充，直接发出去会把草稿覆盖掉。
     *
     * @return true 表示选项已被采纳（已发出或已回填）；false 表示这次点击什么也没发生，
     *         卡片不应进入「已选择」状态。
     */
    fun answerQuestion(option: String): Boolean {
        if (inputText.isNotBlank()) {
            val text = input.text
            val prefix = if (text.isNotEmpty() && !text.last().isWhitespace()) " " else ""
            val merged = text + prefix + option
            input = TextFieldValue(merged, TextRange(merged.length))
            // 用户选了选项但想在主输入框里再补一句：发出去时仍算对卡片的回答
            // （判据只看「末尾还挂着待回答的卡片」，见 [awaitingAnswer]），只是气泡按回答样式显示。
            inputFocusTick++
            return true
        }
        return submitAnswer(option)
    }

    /**
     * 提问卡片输入框里自由写好的回答：直接发出去。
     *
     * 与点选项的区别是「用户已经明确这是一句要发的话」：不再走「有草稿就先回填」那层保护，
     * 否则主输入框里残留的半句话会把刚写好的答案挡在外面。
     */
    fun submitAnswer(text: String): Boolean {
        val answer = text.trim()
        if (answer.isEmpty()) return false
        // 与 send() 同一道门栏：缺 Key 时什么也没发生，卡片不能因此锁死。
        if (LlmSettings.getInstance().settings.getActiveModel().apiKey.isBlank()) {
            notify("请先在设置中配置模型 API Key")
            return false
        }
        // 要发出去的是卡片里那句回答，不是主输入框里的草稿：
        // 这里把草稿换下来、发完再放回去，写了一半的话（以及它的文件块、图片块）不会跟着被清掉。
        val draft = input
        val draftMentions = HashMap(mentionResolution)
        val draftImages = HashMap(imageChips)
        input = TextFieldValue(answer, TextRange(answer.length))
        // 这张卡片里写的就是对上一条 ask_user 的回答（由 [awaitingAnswer] 判定）：
        // 只影响卡片是否标为已回答与气泡样式；轮次上它和普通提问一样开新的一轮。
        send()
        if (inputText.isBlank() && draft.text.isNotBlank()) {
            input = draft
            mentionResolution.putAll(draftMentions)
            imageChips.putAll(draftImages)
        }
        return true
    }

    /**
     * 把上一条待回答的 ask_user 标记为已回答。
     *
     * 与历史恢复同一套匹配（见 `restoreAskUserAnswers`）：ask_user 结束本轮，
     * 用户接下来发的那句就是答案。只在内存里生效，落盘后重启时靠下一句回填。
     */
    internal fun settlePendingAskUser(session: UiSession, answer: String, answeredBy: UiItem.User) {
        val tool = session.items.lastOrNull {
            it is UiItem.Tool && it.name == "ask_user" && it.answer == null
        } as? UiItem.Tool ?: return
        tool.answer = askUserAnswerOf(tool, answer.trim())
        // 这句回答带着这一轮的现场快照：卡片要能展开它（答案不画气泡，别处没有入口）。
        tool.answerUser = answeredBy
        // 计划已经交到用户手里：那一轮贴出的静态计划卡收起来，进度改由输入框上方那张卡接着报。
        collapseRoundPlans(session.items, tool)
    }

    /**
     * 消息流末尾是否还挂着一张没回答的 ask_user 卡片。
     *
     * 只有这种情况才算「在答那张卡片」：ask_user 结束的是模型那一轮，用户接下来说的任何一句
     * 都是这张卡片的答案——从底部输入框打字也一样。与历史恢复同一口径
     * （见 `restoreAskUserAnswers`：「ask_user 之后的第一句」就是答案）。
     *
     * 它不决定轮次：一轮 = 用户发一次请求到模型给出最终回复，回答也是新的一轮的开头。
     */
    internal fun awaitingAnswer(session: UiSession): Boolean {
        val last = session.items.lastOrNull() as? UiItem.Tool ?: return false
        return last.name == "ask_user" && last.answer == null
    }

    /**
     * 危险命令卡片上的按钮：把决定送回正在挂起的 agent。
     *
     * 绝不经过输入框与消息队列——那会给这一轮凭空插入一条用户消息，而模型根本没有
     * 在等一句话，它等的是这一条命令的放行结果。决定只完成对应的 deferred，
     * 卡片本身记下结果供回看；真正的工具结果仍由 agent 的 ToolExecuted 事件写回。
     */
    fun decideCommandApproval(item: UiItem.Tool, decision: CommandDecision): Boolean {
        val approval = item.commandApproval ?: return false
        if (approval.decision != null) return false
        val session = activeSession
        val deferred = session.commandApprovals[approval.request.id] ?: return false
        if (!deferred.complete(decision)) return false
        approval.decision = decision
        // 决定必须落盘：重启后这张卡恢复成「已决、只读」，不会再挂一次。
        persistUiState(session)
        uiLater {
            if (session === activeSession && session.generating) {
                session.phase = AgentPhase.RunningTool
            }
        }
        return true
    }

    /**
     * 把一条提问加进消息流。
     *
     * 引用名单与真实路径都由调用方传入：[send] 会在入队后立刻清空输入框里的
     * `mentionResolution`，等真正轮到这一条时已经取不到；气泡又靠它们才能把
     * `@Foo.kt` 还原成文件块并跳到正确路径。
     */
    internal fun addRound(
        session: UiSession,
        text: String,
        images: List<String> = emptyList(),
        names: List<String> = mentionNames,
        paths: Map<String, String> = HashMap(mentionResolution),
        /** true = 这是 ask_user 的回答：只影响气泡样式，轮次上它和其他提问一样是新的一轮。 */
        answering: Boolean = false,
        /** 图片块的显示名，与 [images] 一一对应；气泡只列名字，点开才看原图。 */
        imageLabels: List<String> = emptyList(),
    ): RoundView {
        val user = UiItem.User(
            text = text,
            images = images,
            imageLabels = imageLabels,
            mentions = names,
            mentionPaths = paths,
            answering = answering,
        )
        session.items += user
        // 不再预置空的 Assistant 占位：条目按事件真实顺序追加，
        // 否则最终返回会固定出现在思考/工具之前。
        return RoundView(user, System.currentTimeMillis())
    }

    internal fun uiLater(block: () -> Unit) = SwingUtilities.invokeLater(block)

    fun notify(message: String) = notifyUser(project, message)
}
