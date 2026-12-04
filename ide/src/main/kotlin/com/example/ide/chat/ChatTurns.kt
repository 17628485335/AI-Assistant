@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.example.ide.chat

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.TextFieldValue
import com.example.core.agent.AgentStreamEvent
import com.example.core.agent.CommandApprovalHandler
import com.example.core.agent.CommandDecision
import com.example.core.agent.PlanApproval
import com.example.core.agent.TaskShapePolicy
import com.example.core.llm.LlmUsage
import com.example.core.message.HumanMessage
import com.example.core.message.Message
import com.example.core.message.Role
import com.example.core.session.SessionSummary
import com.example.core.session.StoredMessage
import com.example.core.session.StoredUsage
import com.example.core.session.TurnRecorder
import com.example.core.session.toStored
import com.example.ide.agent.AgentPoolService
import com.example.ide.agent.DispatchSignals
import com.example.core.context.ContextUsage
import com.example.core.context.HistorySummarizer
import com.example.core.context.InputGuard
import com.example.core.context.TokenCounter
import com.example.ide.context.ConversationContextBuilder
import com.example.ide.context.MemoryExtractor
import com.example.ide.context.TurnContextBuilder
import com.example.ide.tools.writableFiles
import com.example.ide.settings.LlmSettings
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ApplicationManager.getApplication
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.util.ProgressIndicatorBase
import com.intellij.openapi.progress.Task
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

// ---------------------------------------------------------------------------
// 发送管线：入队 → 起跑 → 流式消费一轮的全部事件
// ---------------------------------------------------------------------------

/**
 * 发送当前输入框里的提问。
 *
 * 不再等上一轮结束：提问先入本会话的队列，会话空闲时立刻开始，
 * 否则按顺序等前一轮收尾后自动接上（见 [startNextTurn]）。
 * 于是不同标签页可以同时跑，同一标签页也能连发多条。
 */
internal fun ChatModel.send() {
    val session = activeSession
    // 图片块只是输入框里的占位：发出去的是图片本身，正文里把 `@截图.png` 抹掉，
    // 否则模型会去找一个不存在的文件（也会被当成文件引用）。
    val text = textWithoutImageChips(inputText.trim())
    // 只贴图不写字也是合法提问（「这个界面哪里不对」）。
    // 名字与图片成对快照：气泡上不再摊缩略图，只列文件名，靠这份名字才认得哪张是哪张。
    val attached = imagesIn(inputText)
    val images = attached.map { it.second }
    val imageLabels = attached.map { it.first }
    if (text.isEmpty() && images.isEmpty()) return
    // 末尾还挂着一张没回答的提问卡片时，这句话就是它的答案：ask_user 结束的是模型那一轮，
    // 用户接下来说的任何一句都是在答它，从底部输入框打字也一样。这一判定只用来把卡片标成
    // 已回答、气泡按回答样式显示；不再拿「句子里含着回填的选项」当条件——
    // 那个限制会让手敲的答案既答不上卡片也看不出归属。
    val answers = awaitingAnswer(session)
    val settings = LlmSettings.getInstance().settings
    if (settings.getActiveModel().apiKey.isBlank()) {
        notify("请先在设置中配置模型 API Key")
        return
    }
    // 图片随本轮用户消息按多模态 parts 发出（见 BaseOpenAiCompatibleClient.messageToJson）。
    // 只记张数与体积，不记内容：排查「模型说看不到图」时先看这一行。
    if (images.isNotEmpty()) {
        REQUEST_LOG.info(
            "round request: images=${images.size} base64=${images.sumOf { it.length }} chars=${text.length}",
        )
    }

    // 输入框的现场全部先快照：入队后输入框立刻清空，轮到这一条时这些值早已不在。
    // 编辑器快照同样只在此刻可靠：用户点进输入框后编辑器选区就消失了。
    val liveSnapshot = TurnContextBuilder.captureEditor(
        project,
        TurnContextBuilder.Options(mode = ConversationContextBuilder.normalizeMode(mode)),
    )
    val turn = QueuedTurn(
        id = nextQueuedTurnId++,
        text = text,
        images = images,
        imageLabels = imageLabels,
        mode = mode,
        answersAskUser = answers,
        mentionResolution = HashMap(mentionResolution),
        mentionNames = mentionNames,
        editorSnapshot = editorSnapshotWith(liveSnapshot),
    )
    // 这条消息已经入队：输入框、候选、图片块、引用表全部消费掉。
    input = TextFieldValue("")
    // 上一轮的候选是给上一轮提问准备的，新一轮一开始就作废；在飞的预测也一并失效。
    suggestions = emptyList()
    suggestionGeneration++
    // 图片已随本轮消息发出：清空待发送列表（含图片块的数据），避免下一轮重复带上同一张图。
    imageChips.clear()
    mentionResolution.clear()
    pendingSelections.clear()
    session.queue += turn
    // 用户主动发的这一条就是那张卡片的答案（[answers] 已判过）：暂停到此为止，
    // 队列里更早的排队项若还在它前面，回答就排不到最前——见下面插到队首。
    if (answers && (session.pausedForAnswer || session.queuePausedByStop)) {
        session.pausedForAnswer = false
        session.queuePausedByStop = false
        if (session.queue.size > 1) {
            session.queue.remove(turn)
            session.queue.add(0, turn)
        }
    } else {
        // 停止后暂停的队列：新发一条即视为继续，解除暂停让它接队首跑。
        session.queuePausedByStop = false
    }
    persistUiState(session)
    // 发送后强制把列表滚到底部，保证刚发出的提问可见。
    scrollToBottomTick++
    startNextTurn(session)
}

/**
 * 取队首的一条开始执行；已经在跑或队列为空时什么也不做。
 *
 * 提问气泡在这里才加进消息流，而不是点击发送时：`orderedItems` 遇到新的提问
 * 就会把上一轮的过程/回答归到它前面，提前插入会让前一轮的回答看起来属于下一条提问。
 * 点击后的即时反馈由输入框上方的「N 条消息排队中」承担。
 *
 * 只在 EDT 上调用（发送、轮末收尾、取消都发生在 EDT），队列本身不必加锁。
 */
internal fun ChatModel.startNextTurn(session: UiSession) {
    if (session.generating) return
    // 暂停中只有「用户回答 / 再发一句 / 显式插队」能放行（见 send / promoteQueued）：
    // 这些路径会在调用前清掉标记，走到这里还挂着说明是轮末自动接队，必须忍住。
    if (session.pausedForAnswer || session.queuePausedByStop) return
    val turn = session.queue.removeFirstOrNull() ?: return
    persistUiState(session)
    session.generating = true
    session.stopRequested = false
    session.phase = AgentPhase.WaitingModel
    // 回答也是一次新发送：不沿用上一段的步号，本次请求内从第 1 轮重新数。
    // 带着前一条的回答重新取一次历史，与逐条手动发送完全一致。
    val view = addRound(
        session, turn.text, turn.images, turn.mentionNames, turn.mentionResolution,
        answering = turn.answersAskUser,
        imageLabels = turn.imageLabels,
    )
    scrollToBottomTick++
    // 首次提问后异步生成标签页标题；独立请求，不阻塞本轮回答。
    if (turn.text.isNotBlank()) generateSessionTitle(session, turn.text)
    runTurn(session, turn, view)
}

/**
 * 执行一条已经入队的提问。
 *
 * 历史在这里才读：排在前面的那条回答已经写回 session.messages，
 * 语义与逐条手动发送完全一致。模型配置同样现取：排队期间用户可能换了模型。
 */
internal fun ChatModel.runTurn(session: UiSession, turn: QueuedTurn, view: RoundView) {
    val text = turn.text
    val images = turn.images
    val settings = LlmSettings.getInstance().settings
    val profile = settings.getActiveModel()
    // 这一句就是上一条 ask_user 的答案（点选项、卡片里自由回答，或直接在底部输入框里说）：
    // 不标记的话，卡片会一直停在「等你回答」，选项还能再点一次。
    // 放在执行时而不是点击时判断：排队期间前面那轮可能才刚产出 ask_user 卡片。
    if (turn.answersAskUser) settlePendingAskUser(session, text, view.user)
    // 新一轮开始：上一轮留在输入框上方的计划/变更卡片到此为止（上一轮成为「非最后一段」，
    // 它的变更会在本轮落盘时归档成消息流里的折叠块），清空待确认列表与本轮处理结果后重新累积。
    // 回答卡片的那一句同样是新的一轮，不例外。
    session.pendingChanges.clear()
    session.settledChanges.clear()
    // 审批状态只反映当前这一轮：上一轮留下的 PENDING 若不清掉，新的一轮在模型写出计划之前
    // 就会顶着「计划待确认」。清空后先走旧判据（扫本轮 ask_user 卡片），
    // 本轮第一条 PlanStateChanged 到达即接管。
    session.planApproval = null
    // 计划正文同样只属于当前轮：plan 模式会在本轮重新下发（见 PlanUpdated），
    // 切到 Craft 时不会，留着会显示上一轮的计划。
    session.planItems = ""
    val agent = AgentPoolService.getInstance(project)
        .agent(
            settings,
            readOnly = turn.mode.equals("Chat", ignoreCase = true),
            owner = session.id,
            plan = turn.mode.equals("Plan", ignoreCase = true),
        )
    // 新一轮从挂停止句柄这一刻起才算真正开始：先清掉上一轮的取消状态，
    // 之后（哪怕后台还没启动）点停止都会被这一轮接住，不会被 runStream 的初始化冲掉。
    agent.beginTurn()
    // 停止按钮的句柄：从这一轮开始就能断流，而不只是等下一个事件。
    // 如果正挂在危险命令审批上，cancel() 只会置位、不会自动给决定，
    // 必须在这里补一个 CANCEL，否则这一轮会永远停在 deferred.await()。
    session.cancelTurn = {
        agent.cancel()
        session.commandApprovals.values.forEach { it.complete(CommandDecision.CANCEL) }
    }
    session.canceling = false
    // 模型请求失败重试的进度：客户端在每次退避开始前回调，这里切回 EDT 写状态行。
    // 通知器挂在被缓存的 agent（以及共享的 client）上，本轮结束时必须摘掉，
    // 否则这份 lambda 会把 session 一直留住。
    agent.setRetryListener { notice ->
        uiLater {
            // 已经点过停止就不再提示：这一轮马上以「已取消」收尾，
            // 再显示「N 秒后重试」会自相矛盾（退避期间的取消收不到中断，只能挡住文案）。
            val canceled = session.stopRequested || session.indicator?.isCanceled == true
            if (!canceled) session.retryNotice = notice
        }
    }
    // 用完整历史（含 assistant / tool 消息），不能用视图条目拼。
    // 注意：本轮用户消息要等 turn_context 渲染完再写入，保证「写进历史的内容 === 请求里的内容」，
    // 这样历史只追加不重写，前缀缓存才能逐轮命中。
    val history = session.messages.toList()
    // 极短、字面上不构成请求的输入（如 "1)"、"继续"）往往只是在指代模型上一轮自拟的编号，
    // 语义完全来自模型的自我指涉。这里挂一段一次性提示，强制它先声明理解再动手；
    // 提示随本轮消息写入历史（只追加、不重写），界面展示时由 stripTurnContext 去掉。
    val inputNote = InputGuard.noteIfAmbiguous(text)
    // 引用解析不能在 EDT 上做：只写文件名时要在工程索引里找同名文件，
    // 而 ProjectFileIndex.iterateContent 会触发 SlowOperations 报错（一次发送能刷一屏 SEVERE）。
    // 这里只取点击发送那一刻的快照，真正的解析放到下面 Task 的后台线程。
    val mentionResolutionSnapshot = turn.mentionResolution
    // 只用它的「当前文件 / 选区 / 诊断」：mentionedFiles 既不参与采集，也不进这份快照。
    val editorSnapshot = turn.editorSnapshot

    // 自建 indicator + 池线程执行，而不是注册成平台的 Task：
    // 状态栏那条「Praxis / Stopping - Praxis」就是平台为 Task 画的，这里不进那条队列，
    // 进度提示完全由消息区底部的状态行承担（见 AgentStatusRow）。
    // 仍然走 runProcess：平台内部的 checkCanceled 读到的就是这份 indicator，
    // 停止按钮的 indicator.cancel() 语义与之前完全一致。
    val indicator = ProgressIndicatorBase()
    ApplicationManager.getApplication().executeOnPooledThread {
        ProgressManager.getInstance().runProcess({
            // 取消句柄挂在会话上：切到别的标签页也能停掉自己那一轮。
            // 停止可能比任务启动更早，那时只能先记下意图，这里补一次取消。
            uiLater {
                session.indicator = indicator
                if (session.stopRequested) {
                    session.stopRequested = false
                    indicator.cancel()
                }
            }
            // 后台解析 @ 引用：只有这里可以安全地遍历工程索引（EDT 上会报 SlowOperations）。
            val mentionPaths = mentionedPaths(project, text, mentionResolutionSnapshot)
            // 「这一轮该不该派子代理」由框架按发送现场判定，不交给模型自行解释：
            // agent 实例按配置缓存复用（见 AgentPoolService），策略只能每请求设置一次，
            // 注意：这里只决定「本轮允不允许派发」（执行层据此拦截），不再改工具声明——
            // 工具表恒为整表，声明一变前缀缓存就整段作废（见 ReActAgent.requestTools）。
            agent.setDispatchPolicy(
                TaskShapePolicy.decide(
                    DispatchSignals.shape(text, mentionPaths, editorSnapshot, project.basePath),
                ),
            )
            // 过程卡片在事件到达时就落盘：点「停止」后进程可能立刻退出，不能等轮末批量写。
            // 写失败留待下次 flush 重试，同时记日志——不再静默吞掉 IO 异常。
            val recorder = TurnRecorder(session.id, store) { e ->
                REQUEST_LOG.warn("persist process records failed: session=${session.id}", e)
            }
            session.turnRecorder = recorder
            val roundThinking = StringBuilder()
            val roundContent = StringBuilder()
            val pendingTools = mutableMapOf<String, Pair<String, String>>()
            // 还在飞的派发调用数：>0 时状态行显示「子代理执行中」（见 AgentPhase.RunningSubAgent）。
            var dispatchesRunning = 0
            var round = 1
            // 本次模型调用的起始时刻：日志里的耗时靠它对账（命中缓存与全量 prefill 只差在这一项）。
            var callStartedAtNanos = 0L
            // 整轮（含工具调用的每一步）的 token 用量累计，最后一并挂到最终回复上。
            var usagePrompt = 0
            var usageCompletion = 0
            var usageCached = 0
            var usageCacheMiss = 0
            var usageCacheWrite = 0
            var usageReasoning = 0
            var usageSeen = false
            // 并行工具调用时多个 ToolCallStarted 会连续到达，必须按 callId 一一配对；
            // 只记「最后一个」会让结果落到别人的卡片上（甚至丢失）。
            val uiTools = HashMap<String, UiItem.Tool>()
            // 危险命令的审批通道每轮重装：agent 实例跨轮复用，上一轮那张卡的 continuation
            // 绝不能留到这一轮再被点一次。卡片只 complete 这个 deferred，不走消息队列。
            agent.setCommandApprovalHandler(CommandApprovalHandler { request ->
                val deferred = CompletableDeferred<CommandDecision>()
                session.commandApprovals[request.id] = deferred
                try {
                    deferred.await()
                } finally {
                    session.commandApprovals.remove(request.id)
                }
            })
            var finalMessages: List<Message> = emptyList()
            var finalSteps = 0
            var finalReason: String? = null
            // 框架强制收尾的原因（判定绕圈 / 达到步数上限）：与 finalReason 分开，
            // 后者是模型这次调用的 finish_reason，回答不了「工具是谁关的」。
            var finalStopReason: String? = null
            // 本轮由 ask_user 这类工具主动结束：没有「最终回答」是正常的。
            var finalAwaitingInput = false
            // 流式正文的上屏合并：每个 token 都投一次 invokeLater，输出快时 EDT 队列里会压着
            // 上百个「把整段正文再写一遍」的过期快照，连点击（包括停止）都要排在它们后面。
            // 这里保证同一时刻最多一个在飞，它写的是执行时刻的最新全文。
            val latestThinking = java.util.concurrent.atomic.AtomicReference("")
            val latestText = java.util.concurrent.atomic.AtomicReference("")
            val thinkingFlushInFlight = java.util.concurrent.atomic.AtomicBoolean(false)
            val textFlushInFlight = java.util.concurrent.atomic.AtomicBoolean(false)
            // agent 手里那份 answer：流式正文被清空（工具调用轮）时用它兜底。
            var finalAnswerFallback = ""
            // 最后一轮产出的正文。末轮带工具调用（ask_user）时 roundContent 会被清空，
            // 而那段文字才是用户看到的那份回答——用量与「最终回答」标记都靠它。
            var lastRoundText = ""
            try {
                // 完整上下文：静态 system + 摘要 + 未摘要历史 + 本轮 user（头部带 turn_context）。
                val assembled = ConversationContextBuilder.assemble(
                    project = project,
                    userInput = text,
                    history = history,
                    // 摘要单独存文件：每个会话一份、可覆写，重启后拼回同一份上下文。
                    summary = store.readSummary(session.id),
                    mode = turn.mode,
                    mentionedFiles = mentionPaths,
                    editorSnapshot = editorSnapshot,
                    inputNote = inputNote,
                    images = images,
                )
                // 图片字节先落盘，jsonl 里只留文件名：base64 进会话文件会把整份历史撑大几倍，
                // 而启动时每个会话文件都要整体解析一遍。写不进去时得到空串，等同没图。
                val imageNames = if (images.isEmpty()) {
                    emptyList()
                } else {
                    store.saveImages(session.id, images)
                }
                // 请求里用的是带快照的用户消息，历史与落库也用同一条，prefix 才能保持稳定。
                session.messages += assembled.userMessage
                try {
                    store.appendMessages(
                        session.id,
                        listOf(
                            assembled.userMessage.toStored(
                                imageNames = imageNames,
                                imageLabels = turn.imageLabels,
                            ),
                        ),
                    )
                } catch (e: Exception) {
                    REQUEST_LOG.warn("persist user message failed: session=${session.id}", e)
                }
                if (assembled.turnContext.isNotBlank()) {
                    uiLater { view.user.context = assembled.turnContext }
                }
                // 请求发出前先算一遍完整上下文：服务端用量要等响应才有，
                // 而界面在等待期间就该显示「这一轮要发出去多少」。
                val profile = settings.getActiveModel()
                val modelName = profile.name
                val budgetTokens = settings.contextLengthOf(profile).coerceAtLeast(1)
                val encodingLabel = TokenCounter.encodingLabelFor(modelName)
                // tools 声明每个请求都发：只算 messages 会低估几千 token，用量会显示偏小。
                val toolSchemaTokens = agent.toolSchemaTokens()
                // 旁路预测请求要和主请求共用同一段缓存前缀，tools 必须取同一份：
                // 自己再拼一遍很容易在描述或顺序上漂移，而缓存只认逐字节相同。
                val requestTools = agent.toolSpecs()
                val requestEstimate =
                    TokenCounter.estimate(assembled.messages, modelName) + toolSchemaTokens
                uiLater {
                    usageBySession[session.id] = ContextUsage(
                        estimatedTokens = requestEstimate,
                        budgetTokens = budgetTokens,
                        encoding = encodingLabel,
                    )
                }
                runBlocking {
                    agent.runStream(assembled.messages).collect { event ->
                        if (indicator.isCanceled) throw com.intellij.openapi.progress.ProcessCanceledException()
                        when (event) {
                            is AgentStreamEvent.LlmCallStarted -> {
                                // 步号就是本次请求内的模型调用序号：每轮从第 1 轮开始数。
                                round = event.round
                                callStartedAtNanos = System.nanoTime()
                                roundThinking.setLength(0)
                                roundContent.setLength(0)
                                // 新一轮从空白开始：保证本轮内容追加在上一轮工具调用之后。
                                view.thinking = null
                                view.text = null
                                uiLater { session.phase = AgentPhase.WaitingModel }
                            }

                            is AgentStreamEvent.ThinkingToken -> {
                                roundThinking.append(event.text)
                                val target = view.thinking ?: UiItem.Thinking("", round).also {
                                    view.thinking = it
                                    uiLater { session.items += it }
                                }
                                latestThinking.set(roundThinking.toString())
                                if (thinkingFlushInFlight.compareAndSet(false, true)) {
                                    uiLater {
                                        target.text = latestThinking.get()
                                        thinkingFlushInFlight.set(false)
                                    }
                                }
                            }

                            is AgentStreamEvent.Token -> {
                                roundContent.append(event.text)
                                val target = view.text ?: UiItem.Assistant("", round).also {
                                    it.isFinal = false
                                    view.text = it
                                    uiLater { session.items += it }
                                }
                                latestText.set(roundContent.toString())
                                if (textFlushInFlight.compareAndSet(false, true)) {
                                    uiLater {
                                        target.text = latestText.get()
                                        textFlushInFlight.set(false)
                                    }
                                }
                            }

                            is AgentStreamEvent.LlmCallFinished -> {
                                logCallUsage(session.id, event.usage, round, callStartedAtNanos)
                                event.usage?.let { used ->
                                    usageSeen = true
                                    usagePrompt += used.promptTokens
                                    usageCompletion += used.completionTokens
                                    usageCached += used.cachedTokens
                                    usageCacheMiss += used.resolvedCacheMissTokens
                                    usageCacheWrite += used.cacheWriteTokens
                                    usageReasoning += used.reasoningTokens
                                    // 实测值到达：同一轮里多次调用时以最后一次为准（它含全部工具结果，最大）。
                                    // 输入 + 输出才是「本轮结束后的上下文」：输出会原样进入历史，
                                    // 只记输入会稳定低估一个回答的量。
                                    // 偏差基准只在首次记录，避免多轮反复覆盖成不具可比性的数字。
                                    if (used.promptTokens > 0) {
                                        uiLater {
                                            usageBySession[session.id]?.let { current ->
                                                usageBySession[session.id] = current.copy(
                                                    measuredTokens = used.promptTokens,
                                                    measuredCompletionTokens = used.completionTokens,
                                                    measuredAgainstEstimate = current.measuredAgainstEstimate
                                                        .takeIf { it > 0 } ?: requestEstimate,
                                                )
                                            }
                                            // 实测值不需要重算，落盘后重启也是同一个数字。
                                            persistUsage(session.id)
                                        }
                                    }
                                }
                                if (roundThinking.isNotBlank()) {
                                    recorder.add(StoredMessage.thinking(roundThinking.toString(), round))
                                }
                                // 合并上屏可能还剩最后一小段没投出去：收尾时补一次精确值。
                                val finishedThinking = roundThinking.toString()
                                if (finishedThinking.isNotEmpty()) {
                                    view.thinking?.let { item -> uiLater { item.text = finishedThinking } }
                                }
                                val finishedContent = roundContent.toString()
                                // 末轮带工具调用时下面会把 roundContent 清空，先把这一轮的正文留下来。
                                lastRoundText = finishedContent
                                if (event.hasToolCalls) {
                                    // 有工具调用：本轮文本只是过程说明，不能当成最终返回。
                                    view.text?.let { item ->
                                        uiLater {
                                            item.text = finishedContent
                                            item.isFinal = false
                                        }
                                    }
                                    if (roundContent.isNotBlank()) {
                                        recorder.add(StoredMessage.processText(roundContent.toString(), round))
                                    }
                                    roundContent.setLength(0)
                                } else {
                                    // 没有工具调用：本轮文本就是最终返回。
                                    view.text?.let { item ->
                                        uiLater {
                                            item.text = finishedContent
                                            item.isFinal = true
                                        }
                                    }
                                }
                                roundThinking.setLength(0)
                            }

                            is AgentStreamEvent.HistorySummarized -> {
                                // 摘要只留一份：整段覆写该会话的摘要文件。
                                // 历史文件仍是只追加的，重启后靠 anchor 跳过已被摘要的前缀（见 cutIndex）。
                                runCatching {
                                    store.writeSummary(
                                        session.id,
                                        SessionSummary(summary = event.summary, anchor = event.anchor),
                                    )
                                }
                                // 较早轮次刚刚永久离开上下文：顺手把摘要里的结论沉淀成长期记忆。
                                // 异步小请求，失败静默，不影响本轮回答与后续工具步骤。
                                MemoryExtractor.extractAsync(project.basePath, event.summary)
                            }

                            is AgentStreamEvent.PlanStateChanged -> {
                                // 闸门的真实状态：计划一写出就是 PENDING，界面据此立刻把卡片
                                // 切成「计划待确认」，不必等模型下一步真去调 ask_user。
                                uiLater {
                                    session.planApproval = event.approval
                                    // plan 模式没有 ask_user 卡片可答：「用户开口」就是确认。
                                    // 与 Craft 里回答 ask_user 之后同一口径，把那轮贴出的
                                    // 计划卡收成一行，实时进度交给输入框上方那张。
                                    if (event.approval == PlanApproval.APPROVED) {
                                        collapseApprovedPlans(session.items)
                                    }
                                }
                            }

                            is AgentStreamEvent.PlanUpdated -> {
                                // plan 模式的计划正文：消息流里没有那次 todo_write 调用，
                                // 这里补一条同名条目，让两种模式共用同一套计划卡生成与取舍。
                                val planCard = planCardOf(event.items, round)
                                uiLater {
                                    session.planItems = event.items
                                    // 就地更新本轮那张计划卡：每步进度都会重发整份清单，
                                    // 追加新卡只会被 keepPlanCards 过滤掉，界面上就停在第一版。
                                    updatePlanCard(session, round, event.items)
                                }
                                // 落盘同样补一条：重开会话时计划卡与 Craft 一样能贴回来。
                                // 不带 callId，历史重建只按它查工具结果，不会多出一条工具消息。
                                if (planCard != null) {
                                    recorder.add(
                                        StoredMessage.tool(
                                            name = TODO_WRITE_TOOL,
                                            arguments = planCard.arguments,
                                            result = event.items,
                                            ok = true,
                                            round = round,
                                        ),
                                    )
                                }
                            }

                            is AgentStreamEvent.CommandApprovalRequested -> {
                                // 这条事件到达时进程还没启动：把同一条 run_command 工具卡
                                // 换成专用审批卡，并把状态行切成「等待命令确认」。
                                val request = event.request
                                val tool = uiTools[request.callId]
                                    ?: uiTools.values.firstOrNull { it.name == "run_command" && it.callId == request.callId }
                                uiLater {
                                    if (tool == null) {
                                        // 兜底：正常路径一定有 ToolCallStarted；这里只防核心事件顺序被改。
                                        val fallback = UiItem.Tool(
                                            "run_command",
                                            """{"command":${com.google.gson.JsonPrimitive(request.command)}}""",
                                            round,
                                            request.callId,
                                        )
                                        uiTools[request.callId] = fallback
                                        session.items += fallback
                                        fallback.commandApproval = CommandApprovalUi(request)
                                    } else {
                                        tool.commandApproval = CommandApprovalUi(request)
                                    }
                                    session.phase = AgentPhase.AwaitingCommandApproval
                                    scrollToBottomTick++
                                }
                            }

                            is AgentStreamEvent.ToolCallStarted -> {
                                if (event.name == SUBAGENT_TOOL) dispatchesRunning++
                                // 子代理一跑就是十几轮模型调用：这段时间状态行停在「子代理执行中」，
                                // 交回结论后才回到普通工具阶段。
                                val phase = if (dispatchesRunning > 0) {
                                    AgentPhase.RunningSubAgent
                                } else {
                                    AgentPhase.RunningTool
                                }
                                uiLater { session.phase = phase }
                                // 派发一开始就把子代理窗口在编辑区开出来：它跑在另一条上下文里，
                                // 不开窗就只能看着胶囊转圈猜进度。并行派发各自一个标签页。
                                if (event.name == SUBAGENT_TOOL) {
                                    val type = subAgentTypeOf(event.arguments)
                                    uiLater { SubAgentTranscriptOpener.open(project, event.callId, type) }
                                }
                                val key = event.callId.ifBlank { "${event.name}#$round" }
                                pendingTools[key] = event.name to event.arguments
                                val tool = UiItem.Tool(event.name, event.arguments, round, event.callId)
                                // 写文件类工具：执行前先记下旧内容，执行后才能算 +/- 与 diff。
                                tool.pendingFiles = writableFiles(project, event.name, event.arguments)
                                uiTools[key] = tool
                                uiLater { session.items += tool }
                                // Craft 模式每完成一步都会重发整份 todo_write 清单：
                                // 把进度写到保留下来的那张计划卡上，而不是只更新新卡的入参快照。
                                if (event.name == TODO_WRITE_TOOL) {
                                    planItemsArgument(event.arguments)?.let { items ->
                                        uiLater { updatePlanCard(session, round, items) }
                                    }
                                }
                            }

                            is AgentStreamEvent.ToolExecuted -> {
                                // 子代理交回结论时这次派发才算结束，也才该离开「子代理执行中」。
                                if (event.name == SUBAGENT_TOOL) {
                                    dispatchesRunning = (dispatchesRunning - 1).coerceAtLeast(0)
                                }
                                // 工具跑完就回到等待模型：下一轮要么继续调工具，要么给最终回答。
                                val phase = if (dispatchesRunning > 0) {
                                    AgentPhase.RunningSubAgent
                                } else {
                                    AgentPhase.WaitingModel
                                }
                                uiLater { session.phase = phase }
                                // 键必须与 ToolCallStarted 写入时完全一致：callId 为空时用的是合成键，
                                // 否则正常完成的工具会残留在 pendingTools 里，catch 分支再补一条「未执行完成」。
                                pendingTools.remove(event.callId.ifBlank { "${event.name}#$round" })
                                // 按 callId 取回对应的卡片：并行执行时事件顺序与创建顺序不同，
                                // 不能用单个「最近一个工具」指针。
                                val target = uiTools.remove(event.callId.ifBlank { "${event.name}#$round" })
                                // 在后台算好 diff，避免 EDT 上读文件；结果同时挂在工具卡片和落库记录上，
                                // 会话恢复后「本轮变更」折叠块才有内容可回看。
                                // 子代理的写操作发生在它自己的上下文里，主对话没有「执行前」的副本：
                                // 这部分改动只能用它带回来的前后内容算（见 watchFileChanges）。
                                val changes = when {
                                    event.changes.isNotEmpty() -> subAgentChanges(project, event.name, event.changes)
                                    target != null && event.ok -> computeFileChanges(project, target)
                                    else -> emptyList()
                                }
                                recorder.add(
                                    StoredMessage.tool(
                                        name = event.name,
                                        arguments = event.arguments,
                                        result = event.content,
                                        ok = event.ok,
                                        callId = event.callId,
                                        round = round,
                                        changes = changes.map { it.toStoredChange() },
                                    ),
                                    // 末尾那张还没回答的 ask_user 卡要排在最终回答之后；
                                    // 先写就排不回去了，留到轮末与回答一起写。
                                    defer = event.name == "ask_user",
                                )
                                uiLater {
                                    target?.result = event.content
                                    target?.ok = event.ok
                                    if (changes.isNotEmpty()) {
                                        target?.changes = changes
                                        // 子代理带回来的改动只留在它自己的卡片上：那是独立上下文里改的，
                                        // 主对话没有它的执行前快照，「保留/撤销」也无从判断。
                                        // 主对话自己的写工具没有 changes（走 pendingFiles 那条路），
                                        // 所以 event.changes 非空就等于「这批改动来自子代理」。
                                        if (event.changes.isEmpty()) {
                                            // 输入框上方的汇总卡片：同一次会话里的变更按文件合并。
                                            mergeChanges(session.pendingChanges, changes)
                                        }
                                    }
                                }
                            }

                            is AgentStreamEvent.Complete -> {
                                finalMessages = event.result.messages
                                finalSteps = event.result.steps
                                finalReason = event.result.finishReason
                                finalStopReason = event.result.stopReason
                                finalAwaitingInput = event.result.awaitingUserInput
                                finalAnswerFallback = event.result.answer
                                // 派错率埋点：派完之后又把子代理报过的文件重读一遍，
                                // 说明这次派发没省下上下文（一份文件付了两遍 token）。
                                // 不拦（结果已经产生），只记日志，便于回看策略判据该往哪边调。
                                if (event.result.dispatchRereads > 0) {
                                    REQUEST_LOG.warn(
                                        "subagent misdispatch: dispatches=${event.result.dispatches}, " +
                                            "rereads=${event.result.dispatchRereads}, session=${session.id}",
                                    )
                                }
                            }
                        }
                    }
                }
                // 最后一轮（无工具调用）的输出才是最终返回；中间轮文本已标记为过程说明。
                // 正文被清空只剩两种情形：工具调用轮（文本已归入过程说明）或中途收尾，
                // 此时用 agent 的 answer 兜底；ask_user 除外——问题在工具卡片里，再拼一遍会重复。
                val finalAnswer = roundContent.toString()
                    .ifBlank { if (finalAwaitingInput) "" else finalAnswerFallback }
                // 本轮新增消息：agent 已经会把最终的 AIMessage 放进结果，
                // 只有在它缺失时（内容为空、或因步数上限没走到最后一轮）才补一条，避免历史里出现重复回答。
                // 本轮起点按「同一条消息对象」定位：摘要把更早的轮次换成了摘要，
                // 发送前的前缀长度会错位，用它切会把本轮的工具消息漏掉。
                // 找不到就只保留「本轮提问 + 最终回答」：不猜下标，猜错会把工具消息记到别的轮次上。
                val roundStart = finalMessages.indexOfFirst { it === assembled.userMessage }
                val newMessages = if (roundStart >= 0) {
                    val delta = finalMessages.drop(roundStart).filter { it.role != Role.SYSTEM }
                    if (delta.lastOrNull()?.role == Role.ASSISTANT) {
                        delta
                    } else {
                        delta + listOfNotNull(
                            finalAnswer.takeIf { it.isNotBlank() }?.let { Message.assistant(it) },
                        )
                    }
                } else {
                    listOfNotNull(
                        assembled.userMessage,
                        finalAnswer.takeIf { it.isNotBlank() }?.let { Message.assistant(it) },
                    )
                }
                // 「本轮文本就是最终回答」的那条才带 chip，落盘也只存两份号码中的这一份。
                // 末轮带工具调用（ask_user）时正文被归成了过程说明，但它同样是用户看到的那段回答：
                // 不把它算进来，这一轮的用量就没人挂，重启后这段报告还会被折进过程组。
                // 只有 ask_user 收尾才把末轮正文当最终回答：其余清空（步数耗尽等）仍留给兜底提示。
                val visibleAnswerText = roundContent.toString().ifBlank { if (finalAwaitingInput) lastRoundText else "" }
                val answerIsFinal = visibleAnswerText.isNotBlank() && view.text != null
                // 最终回答的用量：回复底部 chip 与落盘共用这一份数字，重启前后才对得上同一组数。
                // 必须在 uiLater 之外算——落库紧接着就发生，写在 uiLater 里会变成「先写盘、后赋值」。
                // 估算也按「用户实际看到的那段正文」算：ask_user 收尾时 finalAnswer 是空串，
                // 按它估会把这一轮的补全 token 记成 0。
                val answerTokens = if (usageSeen) usageCompletion else TokenCounter.count(visibleAnswerText, modelName)
                // 网关不返回 usage 时退化为本地 tiktoken 估算，明细卡片会标注「估算值」。
                val answerPromptTokens = if (usageSeen) usagePrompt else requestEstimate
                val answerLlmUsage = if (usageSeen) {
                    LlmUsage(
                        promptTokens = usagePrompt,
                        completionTokens = usageCompletion,
                        cachedTokens = usageCached,
                        cacheMissTokens = usageCacheMiss,
                        cacheWriteTokens = usageCacheWrite,
                        reasoningTokens = usageReasoning,
                    )
                } else {
                    null
                }
                val answerSeconds = (System.currentTimeMillis() - view.startAt) / 1000.0
                val answerStoredUsage = if (answerIsFinal) {
                    StoredUsage(
                        promptTokens = answerPromptTokens,
                        completionTokens = answerTokens,
                        cachedTokens = usageCached,
                        cacheMissTokens = usageCacheMiss,
                        cacheWriteTokens = usageCacheWrite,
                        reasoningTokens = usageReasoning,
                        seconds = answerSeconds,
                        measured = usageSeen,
                    )
                } else {
                    null
                }
                // 本轮结束后的上下文：finalMessages 含 system 与全部工具消息，
                // 是下一次请求的完整前缀，比发送前的估算更接近「现在还剩多少空间」。
                // 在后台线程算好再交给 EDT，避免大上下文编码阻塞界面。
                val settledEstimate = if (finalMessages.isNotEmpty()) {
                    TokenCounter.estimate(finalMessages, modelName) + toolSchemaTokens
                } else {
                    0
                }
                uiLater {
                    val answerItem = view.text
                    // 末轮带工具调用（ask_user）时正文被归成了过程说明，但它同样是用户看到的那段回答：
                    // 与落盘那一份对齐，标回最终回答并挂上 chip，不折进过程组。
                    val promoteAnswer = answerIsFinal && answerItem != null
                    if (finalAnswer.isBlank() && !promoteAnswer) {
                        if (!finalAwaitingInput) {
                            // 模型没有产出正文：输出被思考占满、finish_reason=length，
                            // 或最后一轮只要求了工具。给出可操作提示，避免页面看起来"卡住"。
                            val reason = finalReason?.takeIf { it.isNotBlank() } ?: "stop"
                            // 框架关掉工具时把原因写进同一段：只说「没有返回最终回复」，
                            // 用户会以为模型自己罢工，而实际是框架判定绕圈后只允许写结论。
                            val cause = finalStopReason?.let { "\n\n本轮工具已关闭：$it。" }.orEmpty()
                            val notice = UiItem.Assistant(
                                "模型在第 $finalSteps 轮后没有返回最终回复（finish_reason: $reason）。$cause\n\n" +
                                    "常见原因：输出被思考内容占满、触发了服务端输出上限，或最后一轮只请求了工具。" +
                                    "可以发送「继续」，让它基于已有结果给出总结。",
                            )
                            session.items += notice
                            view.text = notice
                        }
                        // ask_user 主动收尾：问题已经作为工具卡片显示，正在等用户回答，不补提示。
                    } else if (answerItem != null && (promoteAnswer || answerItem.isFinal)) {
                        if (promoteAnswer) answerItem.isFinal = true
                        // 数字在上面已经算好：与落盘的是同一份，重启前后不会对不上。
                        answerItem.tokens = answerTokens
                        answerItem.promptTokens = answerPromptTokens
                        answerItem.usage = answerLlmUsage
                        answerItem.seconds = answerSeconds
                    }
                    // 有正文、但工具是被框架关掉的：正文照常显示，另起一条说明原因。
                    // 不拼进正文——正文要逐字落盘并进入下一轮的请求前缀，追加一句话会让
                    // 界面看到的历史与磁盘上的历史不再一致（前缀缓存随之失效）。
                    if (finalStopReason != null && !finalAwaitingInput && finalAnswer.isNotBlank()) {
                        session.items += UiItem.Assistant(
                            "本轮工具已关闭：$finalStopReason。\n\n" +
                                "需要继续时发送「继续」，或把范围缩小后再发起。",
                        )
                    }
                    if (finalMessages.isNotEmpty()) {
                        session.messages.clear()
                        // 历史与上一轮实际发送的内容逐字一致（含每轮的 turn_context），
                        // 前缀缓存才能从 system 一路命中到上一轮结尾。
                        // system 每轮重建、摘要单独存文件，两者都不进历史；
                        // finalMessages 只含摘要后的窗口，不能整段替换：
                        // 已摘要的更早轮次仍留在历史里，重启与回溯都要用（拼接时再按 anchor 跳过）。
                        session.messages.addAll(
                            history + newMessages.filterNot {
                                it.role == Role.SYSTEM || HistorySummarizer.isSummary(it)
                            },
                        )
                        // 轮末预测：此刻 session.messages 就是下一轮请求的前缀，
                        // 立刻发一次，服务端缓存正处于热态；整轮只发这一次。
                        requestSuggestions(
                            session,
                            profile,
                            requestTools,
                            assembled.messages,
                            assembled.userMessage,
                        )
                    }
                    // 用落定后的上下文刷新估算：它才反映「下一轮还剩多少空间」。
                    if (settledEstimate > 0) {
                        usageBySession[session.id]?.let { current ->
                            usageBySession[session.id] = current.copy(estimatedTokens = settledEstimate)
                        }
                        // 轮末是最终值：这里落盘的估算才对得上重启后恢复的那份历史。
                        persistUsage(session.id)
                    }
                }
                // agent 补出的图片说明不落盘：工具读进来的图不存字节，留下文字会让恢复后的历史
                // 出现「指向不存在图片」的用户消息（详见 HumanMessage.synthetic）。
                // 本轮 user 消息在发送时已经单独写过一次，这里只补它之后的消息，
                // 否则重启后会把同一句话读成两轮提问。
                val roundRecords = newMessages
                    .filterNot { it === assembled.userMessage }
                    .filterNot { it is HumanMessage && it.synthetic }
                    // 工具结果已由增量落盘的过程记录里的 kind=tool 条目保存（内容逐字节相同），
                    // 这里再写一份会让每条工具结果存两遍；恢复时按 toolCallId 从那份记录展开。
                    .filterNot { it.role == Role.TOOL }
                // 最终回答挂上用量快照：回复底部的 token / 耗时 chip 重启后靠它还原。
                // 其余消息（提问、工具、过程说明）没有 chip，不必多存一份。
                val answerRecordIndex = roundRecords.indexOfLast { it.role == Role.ASSISTANT }
                val historyRecords = roundRecords.mapIndexed { index, message ->
                    // 轮次只挂在最终回答上：恢复后的「第 N 轮」标题与摘要里的
                    // 「N 次模型调用」都靠它；其余消息的轮次已由 thinking / tool 投影记录，
                    // 两条投影各记一次会让同一个轮次被算两次。
                    val isAnswer = index == answerRecordIndex
                    message.toStored(round = if (isAnswer) round else 0).also { stored ->
                        if (isAnswer) stored.usage = answerStoredUsage
                    }
                }
                // 末尾那张还没回答的提问卡片要排在最终回答之后，与显示顺序一致：
                // 计划待确认的兜底卡片是模型给完结论才补上来的（见 ReActAgent 的 autoAsked），
                // 按「过程记录在前」写盘会让重开的会话把它排回结论上面，
                // 而且消息流末尾就查不到这张待回答的卡片（见 awaitingAnswer），打字又被当成新一轮。
                val tailPrompt = recorder.lastOrNull()?.takeIf {
                    it.kind == StoredMessage.KIND_TOOL && it.toolName == "ask_user"
                }
                // 过程卡片已在事件到达时逐条落盘；这里只补写写失败重试的，以及
                // 刻意延后的末尾提问卡。尾卡排在回答之后，顺序与界面一致。
                val deferredTail = recorder.flushPending(skip = tailPrompt)
                store.appendMessages(session.id, historyRecords + deferredTail)
            } catch (e: Exception) {
                val canceled = e is com.intellij.openapi.progress.ProcessCanceledException ||
                    e is CancellationException
                if (roundThinking.isNotBlank()) {
                    recorder.add(StoredMessage.thinking(roundThinking.toString(), round))
                }
                if (roundContent.isNotBlank()) {
                    recorder.add(StoredMessage.processText(roundContent.toString(), round))
                }
                pendingTools.forEach { (callId, tool) ->
                    recorder.add(
                        StoredMessage.tool(
                            name = tool.first,
                            arguments = tool.second,
                            result = if (canceled) "已取消" else "未执行完成",
                            ok = false,
                            callId = callId,
                            round = round,
                        ),
                    )
                }
                // 界面会补一条「已取消 / 调用失败」的气泡，历史里也必须落同一条：
                // 用户消息在发送时就已单独落盘，这里不补，重启后这一轮只剩提问没有回答，
                // 下一轮请求也会出现两条连续的 user 消息（且界面与磁盘两份历史对不上）。
                // 部分正文已经落成过程说明时，历史里仍然需要这一条：过程说明不进历史。
                val notice = if (canceled) "已取消" else "调用失败: ${e.message ?: e.javaClass.simpleName}"
                val noticeInHistory = Message.assistant(notice)
                recorder.add(noticeInHistory.toStored(round = round))
                // 已到位的记录此前已逐条落盘；这里补写延后的尾卡与写失败重试。
                recorder.flushPending()
                uiLater { session.messages += noticeInHistory }
                uiLater {
                    val current = view.text
                    if (current == null || current.text.isBlank()) {
                        val item = UiItem.Assistant(notice)
                        session.items += item
                        view.text = item
                    }
                    // 本轮没有实测值，但发送前的估算仍然有效：落盘后重启至少不会退回空白环。
                    persistUsage(session.id)
                }
            } finally {
                // 必须先摘通知器：下一轮在 startNextTurn 里会重新注册，
                // 放到下面的 uiLater 里才清就会把新一轮的通知也一并抹掉。
                agent.setRetryListener(null)
                // 停止 / 异常收尾时不能让 agent 永远挂在审批上：补一个取消决定，
                // 再由它按正常路径给那条 tool_call 落一条回执，历史才不会缺一半。
                session.commandApprovals.values.forEach { it.complete(CommandDecision.CANCEL) }
                session.commandApprovals.clear()
                agent.setCommandApprovalHandler(null)
                // 必须在 uiLater 启动下一轮之前摘掉：新一轮会挂上自己的写入器。
                session.turnRecorder = null
                uiLater {
                    session.items.forEach { item ->
                        if (item is UiItem.Tool && item.commandApproval?.decision == null) {
                            item.commandApproval?.decision = CommandDecision.CANCEL
                        }
                    }
                    session.cancelTurn = null
                    session.canceling = false
                    session.generating = false
                    session.phase = null
                    session.retryNotice = null
                    session.indicator = null
                    session.stopRequested = false
                    // 本轮以 ask_user 收尾：队列里那些是用户在提问出现之前就写好的，
                    // 直接放行会被当成那张卡片的答案发出去（判据见 awaitingAnswer），
                    // 而用户根本没回答过。这里暂停并原样保留队列，等用户真的回答，
                    // 或点「插队」要求先跑某一条。
                    if (finalAwaitingInput && session.queue.isNotEmpty()) {
                        session.pausedForAnswer = true
                        persistUiState(session)
                    } else {
                        // 队列里还有就接着跑下一条：同会话的多条提问按顺序执行，
                        // 历史在轮到它时才读，前一条的回答已经进入上下文。
                        startNextTurn(session)
                    }
                    // 整条队列都跑完了才算「完成」：还有下一条在跑时标签上该是进行中，
                    // 中途亮一下绿点再灭掉只会闪。
                    // 用户正看着这一页时不亮：结果就在眼前，不需要「未读」提示。
                    if (!session.busy && sessions.getOrNull(activeIndex) !== session) {
                        session.unseenCompletion = true
                    }
                }
            }
        }, indicator)
    }
}
