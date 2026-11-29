package com.example.ide.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as GeometrySize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.agent.AgentStreamEvent
import com.example.core.llm.LlmConfig
import com.example.core.llm.OpenAiLlmClient
import com.example.core.tool.ToolIcons
import com.example.core.message.Message
import com.example.core.message.Role
import com.example.core.session.ChatSessionStore
import com.example.core.session.StoredMessage
import com.example.core.session.toMessage
import com.example.core.session.toStored
import com.example.ide.agent.AgentPoolService
import com.example.ide.context.PsiContextBuilder
import com.example.ide.context.TurnContextBuilder
import com.example.ide.session.ChatSessionStoreService
import com.example.ide.ui.SvgIcon
import com.example.ide.settings.LlmConfigurable
import com.example.ide.settings.LlmSettings
import com.intellij.icons.AllIcons
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ApplicationManager.getApplication
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.ui.JBColor
import com.intellij.util.ui.UIUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.jetbrains.jewel.bridge.JewelComposePanel
import org.jetbrains.jewel.intui.markdown.bridge.ProvideMarkdownStyling
import org.jetbrains.jewel.intui.markdown.bridge.styling.create
import org.jetbrains.jewel.markdown.rendering.MarkdownStyling
import org.jetbrains.jewel.markdown.Markdown
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.SwingUtilities

/**
 * Compose + Jewel 版本的对话面板。
 *
 * 与旧的 Swing 版（ChatPanel）共享同一套数据层：ChatSessionStore / AgentPoolService / LlmSettings，
 * 只把视图层换成 Compose，从而获得完整的排版能力（行距、行内代码胶囊、表格、代码块）。
 */
class ChatComposePanel(private val project: Project) {

    private val model = ChatModel(project)

    /**
     * 覆盖 Jewel 默认的 Markdown 样式：
     * - 标题字号收敛（默认 H2 太大，会把一行标题撑成两三行）；
     * - 块间距从默认值降到 8dp，长回复更紧凑；
     * - 代码块字号比正文小一档，并允许横向滚动，避免长行被裁掉。
     *
     * 注意：这个方法必须在首次渲染时调用（remember），不能在成员初始化阶段调用。
     * 它内部要走 skiko 的字体加载，而 toolwindow 注册时 skiko 的原生库还没初始化，
     * 提前调用会抛 ExceptionInInitializerError。
     */
    private fun buildMarkdownStyling(): MarkdownStyling = MarkdownStyling.create(
        baseTextStyle = TextStyle(fontSize = 13.sp, lineHeight = 21.sp),
        blockVerticalSpacing = 8.dp,
        heading = MarkdownStyling.Heading.create(
            h1 = MarkdownStyling.Heading.H1.create(
                baseTextStyle = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold),
            ),
            h2 = MarkdownStyling.Heading.H2.create(
                baseTextStyle = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold),
            ),
            h3 = MarkdownStyling.Heading.H3.create(
                baseTextStyle = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
            ),
            h4 = MarkdownStyling.Heading.H4.create(
                baseTextStyle = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
            ),
        ),
        code = MarkdownStyling.Code.create(
            fenced = MarkdownStyling.Code.Fenced.create(
                textStyle = TextStyle(fontSize = 12.sp, lineHeight = 18.sp),
                scrollsHorizontally = true,
            ),
        ),
    )

    val component: JComponent = JewelComposePanel {
        // Jewel 的 Markdown 组件要求上层提供 MarkdownStyling（桥接 IDE 主题），
        // 不提供会在首帧渲染时抛 "No MarkdownStyling defined"。
        val styling = remember { buildMarkdownStyling() }
        ProvideMarkdownStyling(project, styling) {
            ChatScreen(this@ChatComposePanel, model)
        }
    }

    fun newSession() = model.newSession()

    fun showHistory() {
        if (model.sessions.isEmpty()) return
        val labels = model.sessions.mapIndexed { index, session -> "${index + 1}. ${session.title}" }
        val popup = JBPopupFactory.getInstance()
            .createPopupChooserBuilder(labels)
            .setTitle("历史会话")
            .setItemChosenCallback { selected: String ->
                val index = labels.indexOf(selected)
                if (index >= 0) model.switchSession(index)
            }
            .createPopup()
        popup.showInFocusCenter()
    }

    fun openSettings() {
        ShowSettingsUtil.getInstance().showSettingsDialog(project, "Praxis")
    }

    /** 直接打开设置里的「模型设置」页，供输入区下拉框的「自定义模型」入口使用。 */
    fun openModelSettings() {
        ShowSettingsUtil.getInstance().showSettingsDialog(project, LlmConfigurable::class.java)
    }

}

/** 把界面的 Craft / Chat 映射成静态提示词 mode_policy 里的 craft / ask。 */
private fun turnContextMode(mode: String): String =
    if (mode.equals("Chat", ignoreCase = true)) "ask" else "craft"

/** 从用户消息里剥离 `<turn_context>`，只保留原始提问文本。 */
private fun stripTurnContext(text: String): String {
    val end = text.indexOf("</turn_context>")
    if (end < 0) return text
    return text.substring(end + "</turn_context>".length).trimStart()
}

/**
 * 匹配提问里的 `@path` 引用。
 *
 * 前面允许行首、空白以及中文/英文标点（如「看下这个，@src/Foo.kt」），
 * 但不允许紧跟在字母数字后面，避免把邮箱 `user@example.com` 这类文本当成引用。
 */
private val MENTION_PATTERN = Regex("(?:^|[^\\w./\\\\-])@([^\\s@]+)")

/**
 * 解析用户显式 @ 引用的文件/目录，返回相对 cwd 的路径。
 * 不存在的路径直接忽略，避免模型去拼一个不存在的目标。
 */
private fun mentionedPaths(project: Project, text: String): List<String> {
    val base = project.basePath ?: return emptyList()
    val basePath = File(base).toPath()
    return MENTION_PATTERN.findAll(text)
        .map { it.groupValues[1].trimEnd(',', ';', '。', '，', '）', ')', '、') }
        .filter { it.isNotBlank() }
        .mapNotNull { raw ->
            val file = File(raw).let { if (it.isAbsolute) it else File(base, raw) }
            if (!file.exists()) return@mapNotNull null
            runCatching { basePath.relativize(file.toPath()).toString() }.getOrNull()?.ifBlank { raw } ?: raw
        }
        .distinct()
        .take(8)
        .toList()
}

// ---------------------------------------------------------------------------
// 状态模型
// ---------------------------------------------------------------------------

/** 一条会话的 UI 态：只保存渲染需要的消息项，持久化仍走 StoredMessage。 */
private class UiSession(val id: String) {
    var title by mutableStateOf("")

    /** 视图条目，只影响渲染。 */
    val items = mutableStateListOf<UiItem>()

    /** 送给模型的完整对话历史（含工具消息），与 items 分开维护。 */
    val messages = mutableListOf<Message>()
}

/** 消息流里的一个可视条目。工具/思考条目自带折叠状态。 */
private sealed interface UiItem {
    class User(val text: String) : UiItem

    class Assistant(text: String) : UiItem {
        // 流式更新必须走 Compose 状态，否则文本变了界面不刷新。
        var text by mutableStateOf(text)
        var tokens by mutableStateOf(0)
        var seconds by mutableStateOf(0.0)
    }

    class Thinking(text: String) : UiItem {
        var text by mutableStateOf(text)
        var expanded by mutableStateOf(false)
    }

    class Tool(val name: String, val arguments: String) : UiItem {
        var result by mutableStateOf<String?>(null)
        var ok by mutableStateOf<Boolean?>(null)
        var expanded by mutableStateOf(false)
        val detail: String get() = ToolPresentation.detail(name, arguments)
    }
}

private class ChatModel(private val project: Project) {

    // 服务本身实现了 ChatSessionStore，直接当仓库用。
    private val store: ChatSessionStore = ChatSessionStoreService.getInstance(project)

    val sessions = mutableStateListOf<UiSession>()
    var activeIndex by mutableStateOf(0)
    var input by mutableStateOf("")
    var sending by mutableStateOf(false)

    /** 提示词润色请求进行中（按钮显示转圈、禁止重复触发）。 */
    var polishing by mutableStateOf(false)

    /** @ 引用选择器：是否展开、搜索词、当前高亮项。 */
    var mentionOpen by mutableStateOf(false)
    var mentionQuery by mutableStateOf("")
    var mentionSelected by mutableStateOf(0)

    /** 当前运行模式：Craft（可改代码）/ Chat（只对话），同时作为 turn_context 的 Mode 字段。 */
    var mode by mutableStateOf("Craft")

    private var indicator: ProgressIndicator? = null
    private var sendingSessionId: String? = null

    init {
        val metas = store.listSessions()
        metas.forEach { meta ->
            val session = UiSession(meta.id)
            session.title = meta.title
            restore(session, store.loadMessages(meta.id))
            sessions += session
        }
        if (sessions.isEmpty()) {
            val meta = store.createSession("Chat 1")
            sessions += UiSession(meta.id).also { it.title = meta.title }
        }
        val activeId = store.getActiveSessionId()
        activeIndex = sessions.indexOfFirst { it.id == activeId }.takeIf { it >= 0 } ?: 0
        store.setActiveSessionId(activeSession.id)
    }

    val activeSession: UiSession get() = sessions[activeIndex.coerceIn(sessions.indices)]

    private fun restore(session: UiSession, stored: List<StoredMessage>) {
        stored.forEach { item ->
            when (item.kind) {
                StoredMessage.KIND_THINKING ->
                    session.items += UiItem.Thinking(item.content.orEmpty()).also { it.expanded = false }
                StoredMessage.KIND_TOOL ->
                    session.items += UiItem.Tool(item.toolName.orEmpty(), item.toolArgs.orEmpty()).also {
                        it.result = item.content
                        it.ok = item.ok
                    }
                StoredMessage.KIND_PROCESS_TEXT ->
                    session.items += UiItem.Thinking(item.content.orEmpty())
                else -> when (item.role) {
                    Role.USER -> session.items += UiItem.User(item.content.orEmpty())
                    Role.ASSISTANT -> if (item.toolCalls.isEmpty() && !item.content.isNullOrBlank()) {
                        session.items += UiItem.Assistant(item.content.orEmpty())
                    }
                    else -> Unit
                }
            }
        }
        // 完整历史（含 assistant/tool 消息）单独维护，供下一轮请求使用。
        session.messages += stored
            .filter { it.kind == StoredMessage.KIND_MESSAGE }
            .map { it.toMessage() }
    }

    fun newSession() {
        val title = "Chat ${sessions.size + 1}"
        val meta = store.createSession(title)
        val session = UiSession(meta.id).also { it.title = meta.title }
        sessions += session
        switchSession(sessions.lastIndex)
    }

    fun switchSession(index: Int) {
        if (index !in sessions.indices) return
        activeIndex = index
        store.setActiveSessionId(sessions[index].id)
    }

    fun closeSession(index: Int) {
        val session = sessions.getOrNull(index) ?: return
        if (session.id == sendingSessionId) {
            notify("当前会话正在生成回复，请稍后再关闭")
            return
        }
        store.deleteSession(session.id)
        sessions.removeAt(index)
        if (sessions.isEmpty()) {
            val meta = store.createSession("Chat 1")
            sessions += UiSession(meta.id).also { it.title = meta.title }
        }
        activeIndex = activeIndex.coerceAtMost(sessions.lastIndex)
        store.setActiveSessionId(activeSession.id)
    }

    fun stop() {
        indicator?.cancel()
    }

    // -----------------------------------------------------------------------
    // @ 引用选择器
    // -----------------------------------------------------------------------

    fun openMentionPicker() {
        mentionQuery = ""
        mentionSelected = 0
        mentionOpen = true
    }

    fun closeMentionPicker() {
        mentionOpen = false
    }

    /** 在后台线程加载工程文件列表（相对 cwd），@ 选择器打开时调用一次。 */
    fun loadMentionFiles(): List<String> = MentionIndex.files(project)

    /** 把选中的文件以 `@相对路径` 追加到输入框末尾，供 turn_context 的 Mentioned Files 使用。 */
    fun insertMention(path: String) {
        val prefix = if (input.isNotEmpty() && !input.last().isWhitespace()) " " else ""
        input = input + prefix + "@" + path + " "
        mentionOpen = false
    }

    /**
     * 润色输入框里的提示词。
     *
     * 用当前模型做一次独立的、非流式请求：把草稿改写成更清晰、具体、可执行的提示词，
     * 结果直接回填输入框，用户可以在发送前继续修改。请求期间 [polishing] 为 true，
     * 按钮会显示转圈并禁止重复点击。
     */
    fun polishPrompt() {
        if (polishing) return
        if (sending) {
            notify("正在生成回复，请稍后再润色")
            return
        }
        val draft = input.trim()
        if (draft.isEmpty()) {
            notify("请先输入要润色的提示词")
            return
        }
        val settings = LlmSettings.getInstance().settings
        val profile = settings.getActiveModel()
        if (profile.apiKey.isBlank()) {
            notify("请先在设置中配置模型 API Key")
            return
        }

        polishing = true
        ProgressManager.getInstance().run(object : Task.Backgroundable(project, "润色提示词", true) {
            override fun run(indicator: ProgressIndicator) {
                try {
                    val client = OpenAiLlmClient(
                        LlmConfig(
                            baseUrl = profile.baseUrl,
                            apiKey = profile.apiKey,
                            model = profile.name,
                            temperature = POLISH_TEMPERATURE,
                        ),
                    )
                    val response = client.chat(
                        listOf(Message.system(POLISH_SYSTEM_PROMPT), Message.user(draft)),
                    )
                    val polished = cleanPolishedText(response.content)
                    uiLater {
                        polishing = false
                        when {
                            polished.isBlank() -> notify("润色失败：模型没有返回内容")
                            // 润色期间用户又改了草稿，就不覆盖，避免丢失正在编辑的内容。
                            input.trim() != draft -> notify("输入已修改，本次润色结果已丢弃")
                            else -> input = polished
                        }
                    }
                } catch (e: Exception) {
                    val canceled = e is com.intellij.openapi.progress.ProcessCanceledException ||
                        e is CancellationException
                    uiLater {
                        polishing = false
                        if (!canceled) notify("润色失败：${e.message ?: e.javaClass.simpleName}")
                    }
                }
            }

            override fun onCancel() {
                polishing = false
            }
        })
    }

    fun send() {
        val text = input.trim()
        if (text.isEmpty() || sending) return
        val settings = LlmSettings.getInstance().settings
        val profile = settings.getActiveModel()
        if (profile.apiKey.isBlank()) {
            notify("请先在设置中配置模型 API Key")
            return
        }

        val session = activeSession
        val view = addRound(session, text)
        input = ""
        sending = true
        sendingSessionId = session.id

        val agent = AgentPoolService.getInstance(project).agent(settings)
        // 用完整历史（含 assistant / tool 消息），不能用视图条目拼。
        val history = session.messages.toList()
        session.messages += Message.user(text)

        ProgressManager.getInstance().run(object : Task.Backgroundable(project, "Praxis", true) {
            override fun run(indicator: ProgressIndicator) {
                this@ChatModel.indicator = indicator
                val processRecords = mutableListOf<StoredMessage>()
                val answer = StringBuilder()
                val roundThinking = StringBuilder()
                val roundContent = StringBuilder()
                val pendingTools = mutableMapOf<String, Pair<String, String>>()
                var round = 1
                var uiTool: UiItem.Tool? = null
                var finalMessages: List<Message> = emptyList()
                try {
                    val context = ApplicationManager.getApplication()
                        .runReadAction<List<Message>> { PsiContextBuilder.build(project) }
                    val snapshot = (context + history).toList()
                    // 与旧面板一致：这个前缀长度用于从结果里切出本轮新增的消息。
                    val prefixSize = snapshot.size + 1
                    // 每轮现场快照只附加在最新一条用户消息头部，SystemMessage 保持静态。
                    val turnContext = TurnContextBuilder.build(
                        project,
                        TurnContextBuilder.Options(
                            mode = turnContextMode(mode),
                            mentionedFiles = mentionedPaths(project, text),
                        ),
                    )
                    val requestText = if (turnContext.isBlank()) text else "$turnContext\n\n$text"
                    runBlocking {
                        agent.runStream(requestText, snapshot).collect { event ->
                            if (indicator.isCanceled) throw com.intellij.openapi.progress.ProcessCanceledException()
                            when (event) {
                                is AgentStreamEvent.LlmCallStarted -> {
                                    round = event.round
                                    roundThinking.setLength(0)
                                    roundContent.setLength(0)
                                }

                                is AgentStreamEvent.ThinkingToken -> {
                                    roundThinking.append(event.text)
                                    val target = view.thinking ?: UiItem.Thinking("").also {
                                        view.thinking = it
                                        uiLater { session.items += it }
                                    }
                                    uiLater { target.text = roundThinking.toString() }
                                }

                                is AgentStreamEvent.Token -> {
                                    answer.append(event.text)
                                    roundContent.append(event.text)
                                    uiLater { view.assistant.text = roundContent.toString() }
                                }

                                is AgentStreamEvent.LlmCallFinished -> {
                                    if (roundThinking.isNotBlank()) {
                                        processRecords += StoredMessage.thinking(roundThinking.toString(), round)
                                    }
                                    if (event.hasToolCalls && roundContent.isNotBlank()) {
                                        processRecords += StoredMessage.processText(roundContent.toString(), round)
                                    }
                                    roundThinking.setLength(0)
                                    if (event.hasToolCalls) roundContent.setLength(0)
                                }

                                is AgentStreamEvent.ToolCallStarted -> {
                                    pendingTools[event.callId.ifBlank { "${event.name}#$round" }] =
                                        event.name to event.arguments
                                    val tool = UiItem.Tool(event.name, event.arguments)
                                    uiTool = tool
                                    uiLater { session.items += tool }
                                }

                                is AgentStreamEvent.ToolExecuted -> {
                                    pendingTools.remove(event.callId)
                                    processRecords += StoredMessage.tool(
                                        name = event.name,
                                        arguments = event.arguments,
                                        result = event.content,
                                        ok = event.ok,
                                        callId = event.callId,
                                        round = round,
                                    )
                                    val target = uiTool
                                    uiLater {
                                        target?.result = event.content
                                        target?.ok = event.ok
                                    }
                                    uiTool = null
                                }

                                is AgentStreamEvent.Complete -> finalMessages = event.result.messages
                            }
                        }
                    }
                    val finalAnswer = answer.toString()
                    val newMessages = finalMessages.drop(prefixSize) + listOfNotNull(
                        finalAnswer.takeIf { it.isNotBlank() }?.let { Message.assistant(it) },
                    )
                    uiLater {
                        view.assistant.text = finalAnswer
                        view.assistant.tokens = finalAnswer.length / settings.charsPerToken.coerceAtLeast(1) + 1
                        view.assistant.seconds = (System.currentTimeMillis() - view.startAt) / 1000.0
                        if (finalMessages.isNotEmpty()) {
                            session.messages.clear()
                            session.messages.addAll(
                                finalMessages
                                    .filter { it.role != Role.SYSTEM }
                                    // 历史里剥离动态快照：只保留最新一轮的现场信息，
                                    // 否则每轮的诊断/选中代码会不断膨胀上下文。
                                    .map { message ->
                                        if (message.role == Role.USER) {
                                            Message.user(stripTurnContext(message.content.orEmpty()))
                                        } else {
                                            message
                                        }
                                    },
                            )
                        }
                    }
                    store.appendMessages(session.id, processRecords + newMessages.map { it.toStored() })
                } catch (e: Exception) {
                    val canceled = e is com.intellij.openapi.progress.ProcessCanceledException ||
                        e is CancellationException
                    if (roundThinking.isNotBlank()) {
                        processRecords += StoredMessage.thinking(roundThinking.toString(), round)
                    }
                    if (roundContent.isNotBlank()) {
                        processRecords += StoredMessage.processText(roundContent.toString(), round)
                    }
                    pendingTools.forEach { (callId, tool) ->
                        processRecords += StoredMessage.tool(
                            name = tool.first,
                            arguments = tool.second,
                            result = if (canceled) "已取消" else "未执行完成",
                            ok = false,
                            callId = callId,
                            round = round,
                        )
                    }
                    if (processRecords.isNotEmpty()) {
                        runCatching { store.appendMessages(session.id, processRecords) }
                    }
                    uiLater {
                        if (view.assistant.text.isBlank()) {
                            view.assistant.text = if (canceled) "已取消" else "调用失败: ${e.message ?: e.javaClass.simpleName}"
                        }
                    }
                } finally {
                    uiLater {
                        sending = false
                        sendingSessionId = null
                        this@ChatModel.indicator = null
                    }
                }
            }
        })
    }

    
    /** 每条 AI 回复的引用，流式事件直接写它。 */
    private class RoundView(val assistant: UiItem.Assistant, val startAt: Long) {
        var thinking: UiItem.Thinking? = null
    }

    private fun addRound(session: UiSession, text: String): RoundView {
        session.items += UiItem.User(text)
        val assistant = UiItem.Assistant("")
        session.items += assistant
        return RoundView(assistant, System.currentTimeMillis())
    }

    private fun uiLater(block: () -> Unit) = SwingUtilities.invokeLater(block)

    fun notify(message: String) {
        ApplicationManager.getApplication().invokeLater {
            NotificationGroupManager.getInstance()
                .getNotificationGroup("Praxis")
                .createNotification(message, NotificationType.INFORMATION)
                .notify(project)
        }
    }
}

// ---------------------------------------------------------------------------
// Compose 视图
// ---------------------------------------------------------------------------

private val panelBackground: Color get() = Color(JBColor.PanelBackground.rgb)
private val cardBackground: Color get() = Color(JBColor.background().rgb)
private val textPrimary: Color get() = Color(JBColor.foreground().rgb)
private val textMuted: Color get() = Color(UIUtil.getInactiveTextColor().rgb)
private val borderColor: Color get() = Color(JBColor.border().rgb)

// 输入区配色：外层浅灰容器 + 纯白输入卡片 + 灰底 chip，深浅色主题各一套。
private val composerShell: Color get() = Color(JBColor.namedColor("Chat.composer.shell", JBColor(0xF2F3F5, 0x2B2D30)).rgb)
private val fieldBackground: Color get() = Color(JBColor.namedColor("Chat.composer.field", JBColor(0xFFFFFF, 0x3A3D41)).rgb)
private val chipBackground: Color get() = Color(JBColor.namedColor("Chat.composer.chip", JBColor(0xEDEFF2, 0x474A4E)).rgb)
private val accentColor: Color get() = Color(JBColor.namedColor("Chat.composer.accent", JBColor(0x2F6FED, 0x5B8CFF)).rgb)
private val ringColor: Color get() = Color(JBColor.namedColor("Chat.composer.ring", JBColor(0xD7D9DE, 0x5A5D61)).rgb)

@Composable
private fun ChatScreen(panel: ChatComposePanel, model: ChatModel) {
    Column(Modifier.fillMaxSize().background(panelBackground)) {
        SessionTabs(model)
        MessageList(model, Modifier.weight(1f))
        Composer(panel, model)
    }
}

@Composable
private fun SessionTabs(model: ChatModel) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        model.sessions.forEachIndexed { index, session ->
            val selected = index == model.activeIndex
            Row(
                Modifier
                    .padding(end = 4.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (selected) cardBackground else Color.Transparent)
                    .clickable { model.switchSession(index) }
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    text = session.title,
                    style = TextStyle(
                        fontSize = 12.sp,
                        color = textPrimary,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                )
                Spacer(Modifier.width(4.dp))
                BasicText(
                    text = "×",
                    style = TextStyle(fontSize = 12.sp, color = textMuted),
                    modifier = Modifier.clickable { model.closeSession(index) },
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        BasicText(
            text = "+",
            style = TextStyle(fontSize = 14.sp, color = textMuted),
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .clickable { model.newSession() }
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun MessageList(model: ChatModel, modifier: Modifier) {
    val session = model.activeSession
    if (session.items.isEmpty()) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            BasicText(
                text = "开始新的对话：描述问题，或让我读取/修改代码",
                style = TextStyle(fontSize = 12.sp, color = textMuted),
            )
        }
        return
    }
    val listState = rememberLazyListState()
    // 尾条是流式回复时，文本长度变化也要跟随滚动，否则新 token 会跑到视口外。
    val tailLength = (session.items.lastOrNull() as? UiItem.Assistant)?.text?.length ?: 0
    LaunchedEffect(session.id, session.items.size, tailLength) {
        if (session.items.isNotEmpty()) listState.scrollToItem(session.items.lastIndex)
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(session.items) { item ->
            when (item) {
                is UiItem.User -> UserBubble(item)
                is UiItem.Assistant -> AssistantBlock(item)
                is UiItem.Thinking -> ThinkingBlock(item)
                is UiItem.Tool -> ToolBlock(item)
            }
        }
    }
}

@Composable
private fun UserBubble(item: UiItem.User) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Box(
            Modifier
                .widthIn(max = 340.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(JBColor.namedColor("Chat.userBubble", 0xE8F0FE).rgb))
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            BasicText(
                text = item.text,
                style = TextStyle(fontSize = 13.sp, color = textPrimary),
            )
        }
    }
}

@Composable
private fun AssistantBlock(item: UiItem.Assistant) {
    Column(Modifier.fillMaxWidth()) {
        Markdown(
            markdown = item.text.ifBlank { " " },
            modifier = Modifier.fillMaxWidth(),
        )
        if (item.tokens > 0) {
            Spacer(Modifier.height(4.dp))
            BasicText(
                text = "▤ ${item.tokens} tokens   ◷ ${"%.1f".format(item.seconds)}s",
                style = TextStyle(fontSize = 10.sp, color = textMuted),
            )
        }
    }
}

@Composable
private fun ThinkingBlock(item: UiItem.Thinking) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .border(1.dp, borderColor, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable { item.expanded = !item.expanded },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                text = if (item.expanded) "深度思考 ⌄" else "深度思考 ›",
                style = TextStyle(fontSize = 11.sp, color = textMuted),
            )
        }
        if (item.expanded) {
            Spacer(Modifier.height(6.dp))
            BasicText(
                text = item.text,
                style = TextStyle(
                    fontSize = 11.sp,
                    color = textMuted,
                    fontFamily = FontFamily.Default,
                    lineHeight = 17.sp,
                ),
            )
        }
    }
}

/**
 * 工具图标：用 SvgIcon 把 ToolIcons 里的 SVG 渲染成 2x 位图，再交给 Compose 显示。
 * Compose 没有内置 SVG 支持，这样做既能复用现有的矢量图标，又能在高 DPI 下保持清晰。
 */
@Composable
private fun ToolIcon(name: String, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val px = with(density) { 14.dp.roundToPx() }.coerceAtLeast(14)
    val bitmap = remember(name, px) {
        val svg = ToolPresentation.svg(name)
        if (svg.isBlank()) return@remember null
        val renderSize = px * 2
        val icon = SvgIcon.of(svg, renderSize)
        val image = BufferedImage(renderSize, renderSize, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        // SvgIcon 的 currentColor 取组件前景色，这里用一个临时 JLabel 注入主题色。
        icon.paintIcon(JLabel().apply { foreground = JBColor.foreground() }, g, 0, 0)
        g.dispose()
        image.toComposeImageBitmap()
    }
    if (bitmap != null) {
        Image(bitmap = bitmap, contentDescription = null, modifier = modifier.size(14.dp))
    } else {
        BasicText("•", style = TextStyle(fontSize = 12.sp, color = textMuted))
    }
}

@Composable
private fun ToolBlock(item: UiItem.Tool) {
    val clipboard = LocalClipboardManager.current
    val title = ToolPresentation.action(item.name)
    val detail = item.detail
    val state = when (item.ok) {
        null -> "运行中"
        true -> "完成"
        false -> "失败"
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .border(1.dp, borderColor, RoundedCornerShape(6.dp))
                .clickable { item.expanded = !item.expanded }
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolIcon(item.name)
            Spacer(Modifier.width(6.dp))
            BasicText(
                text = title,
                style = TextStyle(fontSize = 12.sp, color = textPrimary),
            )
            Spacer(Modifier.width(6.dp))
            BasicText(
                text = detail,
                style = TextStyle(fontSize = 12.sp, color = textMuted),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (item.name == "run_command") {
                Spacer(Modifier.width(4.dp))
                BasicText(
                    text = "⧉",
                    style = TextStyle(fontSize = 12.sp, color = textMuted),
                    modifier = Modifier
                        .clickable { clipboard.setText(AnnotatedString(item.arguments)) }
                        .padding(2.dp),
                )
            }
            Spacer(Modifier.width(4.dp))
            BasicText(
                text = if (item.expanded) "⌄" else "›",
                style = TextStyle(fontSize = 12.sp, color = textMuted),
            )
        }
        if (item.expanded) {
            Spacer(Modifier.height(4.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(cardBackground)
                    .padding(8.dp),
            ) {
                if (item.name == "run_command") {
                    BasicText(
                        text = item.arguments,
                        style = TextStyle(
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = textPrimary,
                            lineHeight = 16.sp,
                        ),
                    )
                    Spacer(Modifier.height(6.dp))
                }
                BasicText(
                    text = item.result?.ifBlank { "(无输出)" } ?: state,
                    style = TextStyle(
                        fontSize = 11.sp,
                        fontFamily = if (item.name == "run_command") FontFamily.Monospace else FontFamily.Default,
                        color = textMuted,
                        lineHeight = 16.sp,
                    ),
                )
            }
        }
    }
}

@Composable
private fun Composer(panel: ChatComposePanel, model: ChatModel) {
    var modeMenuOpen by remember { mutableStateOf(false) }
    // 选择框宽度与模式按钮严格对齐，用实测像素宽度而不是估算值。
    var modeAnchorWidth by remember { mutableStateOf(0) }
    // 引用插入后把焦点还给输入框，方便继续输入。
    val inputFocus = remember { FocusRequester() }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, top = 2.dp, bottom = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(composerShell)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        // 顶部工具行：引用 / 图片 / 历史会话 / 技能。
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box {
                ComposerToolButton(ComposerIcons.AT) {
                    if (model.mentionOpen) model.closeMentionPicker() else model.openMentionPicker()
                }
                if (model.mentionOpen) {
                    MentionPicker(
                        model = model,
                        onDismiss = {
                            model.closeMentionPicker()
                            // 面板可能在关闭/销毁过程中，焦点请求失败不影响功能。
                            runCatching { inputFocus.requestFocus() }
                        },
                        onInserted = { runCatching { inputFocus.requestFocus() } },
                    )
                }
            }
            ComposerToolButton(ComposerIcons.IMAGE) { model.notify("暂不支持图片输入") }
            ComposerToolButton(ComposerIcons.BOOK) { panel.showHistory() }
            ComposerToolButton(ComposerIcons.SCISSORS) { model.notify("暂无可用技能") }
        }
        Spacer(Modifier.height(6.dp))
        // 输入卡片：输入区 + 底部 chip 行。
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(fieldBackground)
                .padding(start = 12.dp, end = 10.dp, top = 10.dp, bottom = 6.dp),
        ) {
            Box(Modifier.fillMaxWidth().heightIn(min = 26.dp)) {
                if (model.input.isEmpty()) {
                    BasicText(
                        text = "提问或输入\"/\"快捷命令",
                        style = TextStyle(fontSize = 13.sp, color = textMuted),
                    )
                }
                BasicTextField(
                    value = model.input,
                    onValueChange = { model.input = it },
                    textStyle = TextStyle(fontSize = 13.sp, color = textPrimary),
                    cursorBrush = SolidColor(textPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 22.dp, max = 120.dp)
                        .focusRequester(inputFocus)
                        // Enter 发送，Shift+Enter 换行。
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown &&
                                (event.key == Key.Enter || event.key == Key.NumPadEnter) &&
                                !event.isShiftPressed
                            ) {
                                model.send()
                                true
                            } else {
                                false
                            }
                        },
                    maxLines = 6,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.onGloballyPositioned { modeAnchorWidth = it.size.width }) {
                    ComposerChip(onClick = { modeMenuOpen = !modeMenuOpen }) {
                        SvgGlyph(ComposerIcons.TERMINAL, 14.dp, textPrimary)
                        Spacer(Modifier.width(5.dp))
                        BasicText(model.mode, style = TextStyle(fontSize = 12.sp, color = textPrimary))
                        Spacer(Modifier.width(2.dp))
                        SvgGlyph(ComposerIcons.CHEVRON_DOWN, 12.dp, textMuted)
                    }
                    if (modeMenuOpen) {
                        ComposerPopup(
                            anchorWidth = modeAnchorWidth,
                            onDismissRequest = { modeMenuOpen = false },
                        ) {
                            listOf("Craft", "Chat").forEach { option ->
                                PopupItem(option, selected = option == model.mode) {
                                    model.mode = option
                                    modeMenuOpen = false
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.width(2.dp))
                ModelChip(onOpenModelSettings = { panel.openModelSettings() })
                Spacer(Modifier.weight(1f))
                SvgGlyph(ComposerIcons.RING, 16.dp, ringColor)
                Spacer(Modifier.width(6.dp))
                // 润色提示词：请求期间显示转圈并禁止重复点击。
                ComposerSquareSlot(
                    background = chipBackground,
                    enabled = !model.polishing,
                    onClick = { model.polishPrompt() },
                ) {
                    if (model.polishing) {
                        PolishingSpinner(textPrimary, 15.dp)
                    } else {
                        SvgGlyph(ComposerIcons.SPARKLES, 15.dp, textMuted)
                    }
                }
                Spacer(Modifier.width(6.dp))
                val active = model.input.isNotBlank() || model.sending
                ComposerSquareButton(
                    svg = if (model.sending) ComposerIcons.STOP else ComposerIcons.SEND,
                    tint = if (active) Color.White else textPrimary,
                    background = if (active) accentColor else chipBackground,
                    onClick = { if (model.sending) model.stop() else model.send() },
                )
            }
        }
    }
}

/** 顶部工具行的一个图标按钮。 */
@Composable
private fun ComposerToolButton(svg: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 5.dp, vertical = 4.dp),
    ) {
        SvgGlyph(svg, 16.dp, textPrimary)
    }
}

/** 灰底圆角 chip，用于模式 / 模型 / 技能这类带文字的按钮。 */
@Composable
private fun ComposerChip(
    onClick: () -> Unit,
    background: Color = chipBackground,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(background)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** 28×28 的方形插槽：内容由调用方决定，[enabled] 为 false 时不响应点击。 */
@Composable
private fun ComposerSquareSlot(
    background: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(background)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/** 润色请求进行中的转圈指示器：用 Compose 基础绘制实现，不额外引入依赖。 */
@Composable
private fun PolishingSpinner(color: Color, diameter: Dp) {
    val transition = rememberInfiniteTransition(label = "polishing")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(animation = tween(durationMillis = 900, easing = LinearEasing)),
        label = "polishing-angle",
    )
    Canvas(Modifier.size(diameter)) {
        val stroke = 1.6.dp.toPx()
        val inset = stroke / 2f
        val arcSize = GeometrySize(size.width - stroke, size.height - stroke)
        drawArc(
            color = color.copy(alpha = 0.2f),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke),
        )
        drawArc(
            color = color,
            startAngle = angle,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
    }
}

/** 润色用的低温度：稳定地改写提示词，而不是自由发挥。 */
private const val POLISH_TEMPERATURE = 0.3

private const val POLISH_SYSTEM_PROMPT = """你是提示词润色助手。把用户给出的草稿改写为清晰、具体、可执行的提示词。
规则：
1. 保留原意、技术细节、文件路径、报错信息与约束条件，不要臆造不存在的事实。
2. 补齐必要的上下文与验收标准，用短段落或分点组织，便于阅读。
3. 使用简体中文，专业术语保留英文原文。
4. 只输出润色后的提示词正文：不要解释、不要写"以下是"之类的引导语、不要加代码块围栏。"""

/** 去掉模型偶尔包上的代码块围栏和多余首尾空白。 */
private fun cleanPolishedText(raw: String): String {
    var text = raw.trim()
    if (text.startsWith("```")) {
        val firstLineEnd = text.indexOf('\n')
        if (firstLineEnd >= 0) text = text.substring(firstLineEnd + 1)
        if (text.endsWith("```")) text = text.dropLast(3)
    }
    return text.trim()
}

/** 28×28 的方形图标按钮，用于发送 / 停止。 */
@Composable
private fun ComposerSquareButton(
    svg: String,
    tint: Color,
    background: Color,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(background)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        SvgGlyph(svg, 15.dp, tint)
    }
}

/**
 * 模型图标：已知厂商用品牌标识，其余模型用首字母色块。
 * 这样任何模型都有可辨识的图标，也不会把未知模型都画成同一个占位图形。
 */
@Composable
private fun ModelBadge(name: String, baseUrl: String, size: Dp = 15.dp) {
    val svg = remember(name, baseUrl) { ModelBranding.svgOf(name, baseUrl) }
    if (svg != null) {
        SvgGlyph(svg, size, textPrimary)
        return
    }
    val key = name.ifBlank { baseUrl }.ifBlank { "model" }
    val color = remember(key) { ModelBranding.avatarColor(key) }
    val letter = remember(key) { ModelBranding.avatarLetter(key) }
    val fontSize = with(LocalDensity.current) { (size * 0.62f).toSp() }
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.28f))
            .background(color),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = letter,
            style = TextStyle(fontSize = fontSize, color = Color.White, fontWeight = FontWeight.SemiBold),
        )
    }
}

/** 按模型名称 / Base URL 识别厂商，并提供未知模型的色块配色。 */
private object ModelBranding {

    fun svgOf(name: String, baseUrl: String): String? {
        val key = "$name $baseUrl".lowercase()
        return when {
            "deepseek" in key -> ComposerIcons.DEEPSEEK
            "claude" in key || "anthropic" in key -> ComposerIcons.CLAUDE
            "gemini" in key || "palm" in key || "generativelanguage" in key -> ComposerIcons.GEMINI
            "openai" in key || "chatgpt" in key || "gpt" in key -> ComposerIcons.OPENAI
            else -> null
        }
    }

    fun avatarLetter(name: String): String =
        name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "M"

    fun avatarColor(name: String): Color {
        val key = name.lowercase()
        BRAND_COLORS.firstOrNull { (keyword, _) -> keyword in key }?.let { return Color(it.second) }
        return Color(FALLBACK_COLORS[abs(name.hashCode()) % FALLBACK_COLORS.size])
    }

    /** 常见国产/开源模型的品牌色，未知模型走下面的调色板。 */
    private val BRAND_COLORS = listOf(
        "qwen" to 0xFF615CED,
        "通义" to 0xFF615CED,
        "kimi" to 0xFF4B5BFF,
        "moonshot" to 0xFF4B5BFF,
        "glm" to 0xFF3B5BFD,
        "zhipu" to 0xFF3B5BFD,
        "智谱" to 0xFF3B5BFD,
        "doubao" to 0xFF2E6BE6,
        "豆包" to 0xFF2E6BE6,
        "llama" to 0xFF0866FF,
        "mistral" to 0xFFFF7000,
        "grok" to 0xFF2F3437,
    )

    private val FALLBACK_COLORS = listOf(
        0xFF6B7280,
        0xFF0EA5E9,
        0xFF10B981,
        0xFFF59E0B,
        0xFFEF4444,
        0xFF8B5CF6,
        0xFFEC4899,
        0xFF14B8A6,
    )
}

/**
 * 模型 chip：品牌图标 + 名称 + 上下文长度 + 下拉箭头，点击切换模型。
 *
 * 下拉内容分两段：
 * 1. 已配置的模型列表（可选中，选中项带圆点）；
 * 2. 分隔线之后的「自定义模型」动作项——它不是一个可选模型，
 *    点击后跳转到设置里的模型设置页，因此用虚线边框 + 强调色底 + 加号图标做区分。
 */
@Composable
private fun ModelChip(onOpenModelSettings: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    // settings 不是 Compose 状态，切换模型后靠这个版本号触发重算。
    var revision by remember { mutableStateOf(0) }
    val settings = LlmSettings.getInstance().settings
    val current = remember(revision) { settings.getActiveModel() }
    val name = remember(revision) { current.displayName.ifBlank { current.name }.ifBlank { "选择模型" } }
    val badge = remember(revision) { formatContextLength(settings.contextLength) }
    // 选择框宽度跟随模型按钮实测宽度，名称或上下文标签变化时自动同步。
    var anchorWidth by remember { mutableStateOf(0) }

    Box(Modifier.onGloballyPositioned { anchorWidth = it.size.width }) {
        ComposerChip(onClick = {
            // 打开下拉时刷新一次：用户可能在设置页里新增/改名了模型。
            if (!expanded) revision++
            expanded = !expanded
        }, background = Color.Transparent) {
            ModelBadge(name, current.baseUrl, 15.dp)
            Spacer(Modifier.width(5.dp))
            BasicText(
                text = name,
                style = TextStyle(fontSize = 12.sp, color = textPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 118.dp),
            )
            Spacer(Modifier.width(4.dp))
            BasicText(badge, style = TextStyle(fontSize = 11.sp, color = textMuted))
            Spacer(Modifier.width(2.dp))
            SvgGlyph(ComposerIcons.CHEVRON_DOWN, 12.dp, textMuted)
        }
        if (expanded) {
            // 比 chip 略宽一点：底部「自定义模型」动作项需要放下图标 + 文案 + 箭头。
            ComposerPopup(anchorWidth = anchorWidth, minWidth = 208.dp, onDismissRequest = { expanded = false }) {
                settings.models.ifEmpty { listOf(current) }.forEach { profile ->
                    val label = profile.displayName.ifBlank { profile.name }
                    PopupItem(
                        text = label,
                        selected = label == name,
                        leading = { ModelBadge(label, profile.baseUrl, 14.dp) },
                    ) {
                        settings.activeModelName = label
                        revision++
                        expanded = false
                    }
                }
                PopupDivider()
                PopupActionItem(
                    text = "自定义模型",
                    hint = "模型设置",
                    onClick = {
                        expanded = false
                        onOpenModelSettings()
                        // 设置里可能新增了模型，回来后刷新 chip 与列表。
                        revision++
                    },
                )
            }
        }
    }
}

/**
 * 下拉选择框的定位：底边贴在触发按钮的上方，并与窗口左右边界保持安全距离。
 * 用 [PopupPositionProvider] 而不是固定 offset，避免依赖弹窗高度的估算。
 */
private class AboveAnchorPositionProvider(private val gapPx: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = anchorBounds.left.coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))
        val y = (anchorBounds.top - popupContentSize.height - gapPx).coerceAtLeast(gapPx)
        return IntOffset(x, y)
    }
}

/**
 * 输入区用的下拉选择框：向上展开，带淡入 + 轻微缩放位移动画，
 * 圆角、边框、阴影与输入卡片的视觉语言保持一致。
 */
@Composable
private fun ComposerPopup(
    anchorWidth: Int,
    minWidth: Dp = 168.dp,
    width: Dp? = null,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val gapPx = with(density) { 6.dp.roundToPx() }
    val positionProvider = remember(gapPx) { AboveAnchorPositionProvider(gapPx) }
    // 宽度优先级：显式 width > 触发按钮实测宽度 > minWidth 兜底。
    val widthModifier = when {
        width != null -> Modifier.width(width)
        anchorWidth > 0 -> Modifier.width(maxOf(minWidth, with(density) { anchorWidth.toDp() }))
        else -> Modifier.widthIn(min = minWidth)
    }
    Popup(popupPositionProvider = positionProvider, onDismissRequest = onDismissRequest) {
        val progress = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            progress.animateTo(1f, tween(durationMillis = 120, easing = FastOutSlowInEasing))
        }
        // 圆角取 12dp：比输入卡片（14dp）略紧一档，又比 chip（8dp）更“浮起”，
        // 与页面里「卡片 > 弹层 > chip」的圆角层级保持一致。
        val shape = RoundedCornerShape(12.dp)
        Column(
            Modifier
                .graphicsLayer {
                    alpha = progress.value
                    val scale = 0.94f + 0.06f * progress.value
                    scaleX = scale
                    scaleY = scale
                    translationY = (1f - progress.value) * 6.dp.toPx()
                }
                .shadow(elevation = 12.dp, shape = shape, clip = false)
                .then(widthModifier)
                .clip(shape)
                .background(fieldBackground)
                .border(1.dp, borderColor, shape)
                .padding(vertical = 6.dp),
            content = content,
        )
    }
}

/** 下拉框里的分隔线，用来把「可选模型」与「动作项」分开。 */
@Composable
private fun PopupDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .height(1.dp)
            .background(borderColor),
    )
}

/**
 * 下拉框里的「动作项」：刻意与可选模型区分开。
 *
 * - 虚线边框 + 强调色浅底：模型项是透明底 / 悬停灰底，不会被误认为同一类条目；
 * - 实心强调色方块里的加号：模型项这里放的是品牌图标或首字母块；
 * - 右侧「前往模型设置 ›」：明确这是跳转，而不是选中后立即生效；
 * - 没有选中圆点、也没有 selected 态，只有 hover 的高亮加深。
 */
@Composable
private fun PopupActionItem(text: String, hint: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // 几何参数（圆角 8dp、内边距 8/6）与上面的模型项完全一致，
    // 只靠底色、虚线描边、图标与右侧提示来区分语义。
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .clip(shape)
            .background(accentColor.copy(alpha = if (hovered) 0.20f else 0.10f))
            .drawBehind {
                drawRoundRect(
                    color = accentColor.copy(alpha = 0.6f),
                    cornerRadius = CornerRadius(8.dp.toPx()),
                    style = Stroke(
                        width = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())),
                    ),
                )
            }
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(14.dp).clip(RoundedCornerShape(4.dp)).background(accentColor),
            contentAlignment = Alignment.Center,
        ) {
            SvgGlyph(ComposerIcons.PLUS, 10.dp, Color.White)
        }
        Spacer(Modifier.width(7.dp))
        BasicText(
            text = text,
            style = TextStyle(fontSize = 12.sp, color = accentColor, fontWeight = FontWeight.Medium),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        BasicText(
            text = hint,
            style = TextStyle(fontSize = 10.sp, color = accentColor.copy(alpha = 0.8f)),
            maxLines = 1,
        )
        Spacer(Modifier.width(2.dp))
        SvgGlyph(ComposerIcons.CHEVRON_RIGHT, 12.dp, accentColor)
    }
}

/**
 * @ 引用选择器。
 *
 * 结构：顶部搜索框 → 分隔线 → 文件列表（可滚动）→ 底部快捷键提示；
 * 与参考图相比把搜索框从底部移到了顶部，与 IDE 的 Search Everywhere / 文件选择器一致，
 * 视线先落到搜索框、再往下看结果，列表高度也不会随搜索框位置抖动。
 *
 * 视觉复用输入区弹层的语言（12dp 圆角、1dp 主题边框、12dp 阴影），
 * 列表项与模型下拉一致（8dp 圆角、8×6 内边距、悬停 chip 底色、选中强调色底 + 边框）。
 */
@Composable
private fun MentionPicker(
    model: ChatModel,
    onDismiss: () -> Unit,
    onInserted: () -> Unit,
) {
    // 工程文件在后台线程扫描一次，避免首次展开时卡住 UI；null 表示还在索引。
    var allFiles by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(Unit) {
        allFiles = withContext(Dispatchers.IO) { model.loadMentionFiles() }
    }
    val candidates = remember(allFiles, model.mentionQuery) {
        allFiles?.let { MentionIndex.filter(it, model.mentionQuery) }.orEmpty()
    }
    val selected = model.mentionSelected.coerceIn(0, (candidates.size - 1).coerceAtLeast(0))
    val listState = rememberLazyListState()
    val searchFocus = remember { FocusRequester() }

    // 键盘上下移动时把高亮项滚进视口。
    LaunchedEffect(candidates.size, selected) {
        if (candidates.isNotEmpty()) {
            listState.animateScrollToItem(selected.coerceIn(0, candidates.lastIndex))
        }
    }

    fun insert(index: Int) {
        val path = candidates.getOrNull(index) ?: return
        model.insertMention(path)
        onInserted()
    }

    fun move(step: Int) {
        if (candidates.isEmpty()) return
        model.mentionSelected = (selected + step + candidates.size) % candidates.size
    }

    ComposerPopup(
        anchorWidth = 0,
        minWidth = 300.dp,
        width = 320.dp,
        onDismissRequest = onDismiss,
    ) {
        // 搜索框放在顶部：与 IDE 的 Search Everywhere / 文件选择器一致，
        // 视线从触发点先落到搜索框，再往下看结果，列表余量也更稳定。
        MentionSearchField(
            model = model,
            focusRequester = searchFocus,
            onKeyEvent = { event ->
                when {
                    event.type != KeyEventType.KeyDown -> false
                    event.key == Key.DirectionUp -> { move(-1); true }
                    event.key == Key.DirectionDown -> { move(1); true }
                    event.key == Key.Enter || event.key == Key.NumPadEnter -> { insert(selected); true }
                    event.key == Key.Escape -> { onDismiss(); true }
                    else -> false
                }
            },
        )
        PopupDivider()
        if (candidates.isEmpty()) {
            val hint = when {
                allFiles == null -> "正在索引工程文件…"
                model.mentionQuery.isBlank() -> "没有可引用的文件"
                else -> "没有匹配「${model.mentionQuery}」的文件"
            }
            BasicText(
                text = hint,
                style = TextStyle(fontSize = 12.sp, color = textMuted),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            )
        } else {
            LazyColumn(state = listState, modifier = Modifier.heightIn(max = 264.dp)) {
                itemsIndexed(candidates) { index, path ->
                    MentionRow(
                        path = path,
                        selected = index == selected,
                        onClick = { insert(index) },
                    )
                }
            }
            // 底部一行快捷键提示，避免用户不知道可以用键盘操作。
            BasicText(
                text = "↑↓ 选择 · ↵ 插入 · Esc 关闭",
                style = TextStyle(fontSize = 10.sp, color = textMuted),
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 2.dp),
            )
        }
    }
}

/** 引用列表的一行：文件名 + 灰色目录，选中时右侧显示「↵ 点击后添加」。 */
@Composable
private fun MentionRow(path: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(8.dp)
    val fileName = path.substringAfterLast('/')
    val folder = path.substringBeforeLast('/', "")

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .clip(shape)
            .background(
                when {
                    selected -> accentColor.copy(alpha = 0.10f)
                    hovered -> chipBackground
                    else -> Color.Transparent
                },
            )
            .then(if (selected) Modifier.border(1.dp, accentColor.copy(alpha = 0.45f), shape) else Modifier)
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = fileName,
            style = TextStyle(
                fontSize = 12.sp,
                color = if (selected) accentColor else textPrimary,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(6.dp))
        BasicText(
            text = folder,
            style = TextStyle(fontSize = 11.sp, color = textMuted),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            SvgGlyph(ComposerIcons.RETURN, 12.dp, accentColor)
            Spacer(Modifier.width(4.dp))
            BasicText("点击后添加", style = TextStyle(fontSize = 10.sp, color = accentColor))
        } else {
            SvgGlyph(ComposerIcons.CHEVRON_RIGHT, 12.dp, textMuted)
        }
    }
}

/** 选择器顶部的搜索框：图标 + 输入框，焦点态用强调色描边。 */
@Composable
private fun MentionSearchField(
    model: ChatModel,
    focusRequester: FocusRequester,
    onKeyEvent: (KeyEvent) -> Boolean,
) {
    var focused by remember { mutableStateOf(false) }
    // Popup 内容在独立组合里挂载，父组合的 LaunchedEffect 执行时焦点节点还没 attach，
    // 直接 requestFocus 会抛 "FocusRequester is not initialized"。这里在搜索框自身
    // 组合完成后逐帧重试（最多 3 帧），直到焦点成功拿到。
    LaunchedEffect(Unit) {
        repeat(3) {
            withFrameNanos { }
            if (runCatching { focusRequester.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .heightIn(min = 28.dp)
            .clip(shape)
            .background(fieldBackground)
            .border(1.dp, if (focused) accentColor else borderColor, shape)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SvgGlyph(ComposerIcons.SEARCH, 14.dp, textMuted)
        Spacer(Modifier.width(6.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (model.mentionQuery.isEmpty()) {
                BasicText("搜索文件…", style = TextStyle(fontSize = 12.sp, color = textMuted))
            }
            BasicTextField(
                value = model.mentionQuery,
                onValueChange = {
                    model.mentionQuery = it
                    model.mentionSelected = 0
                },
                singleLine = true,
                textStyle = TextStyle(fontSize = 12.sp, color = textPrimary),
                cursorBrush = SolidColor(accentColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onFocusChanged { focused = it.isFocused }
                    .onPreviewKeyEvent(onKeyEvent),
            )
        }
    }
}

/**
 * @ 选择器的工程文件索引。
 *
 * 遍历 [ProjectFileIndex] 收集相对 cwd 的文件路径，结果按 15 秒缓存，
 * 避免每敲一个字符都重新遍历工程。
 *
 * 过滤规则：带空格的文件名无法用 `@path` 表达，跳过；
 * 编译产物（.class/.jar/.pyc 等）与构建目录（build、out、target …）不作为引用候选，
 * 这些内容对模型没有参考价值，还会把列表刷满。
 */
private object MentionIndex {

    private const val MAX_FILES = 4_000
    private const val CACHE_TTL_MS = 15_000L

    /** 构建输出 / 依赖 / 版本控制目录：出现在任意层级都跳过。 */
    private val IGNORED_DIRS = setOf(
        "build", "out", "target", "bin", "obj", "dist", "node_modules",
        "__pycache__", ".gradle", ".idea", ".git", ".svn",
    )

    /** 编译产物与二进制文件扩展名。 */
    private val IGNORED_EXTENSIONS = setOf(
        "class", "jar", "war", "ear", "pyc", "pyo", "obj", "o", "a", "lib",
        "dll", "so", "dylib", "exe", "dex", "apk", "aar", "kotlin_module",
    )

    private class Snapshot(val at: Long, val files: List<String>)

    private val cache = ConcurrentHashMap<String, Snapshot>()

    fun filter(files: List<String>, query: String, limit: Int = 80): List<String> {
        if (files.isEmpty()) return emptyList()
        val keyword = query.trim().lowercase()
        if (keyword.isEmpty()) return files.take(limit)
        return files.asSequence()
            .mapNotNull { path ->
                val name = path.substringAfterLast('/').lowercase()
                val rank = when {
                    name.startsWith(keyword) -> 0
                    name.contains(keyword) -> 1
                    path.lowercase().contains(keyword) -> 2
                    else -> return@mapNotNull null
                }
                rank to path
            }
            .sortedWith(compareBy({ it.first }, { it.second }))
            .map { it.second }
            .take(limit)
            .toList()
    }

    fun files(project: Project): List<String> {
        val base = project.basePath ?: return emptyList()
        val now = System.currentTimeMillis()
        cache[base]?.let { if (now - it.at < CACHE_TTL_MS) return it.files }
        val files = try {
            ApplicationManager.getApplication().runReadAction<List<String>> {
                val basePath = File(base).toPath()
                val out = ArrayList<String>(512)
                ProjectFileIndex.getInstance(project).iterateContent { file ->
                    if (out.size >= MAX_FILES) return@iterateContent false
                    if (!file.isDirectory && !file.name.contains(' ')) {
                        val relative = runCatching { basePath.relativize(File(file.path).toPath()).toString() }
                            .getOrNull()
                            ?.replace('\\', '/')
                            ?.takeIf { it.isNotBlank() }
                        if (relative != null && isMentionable(relative)) out += relative
                    }
                    true
                }
                // 按路径排序，未输入关键词时列表顺序稳定（按目录聚合）。
                out.sort()
                out
            }
        } catch (_: Exception) {
            emptyList()
        }
        cache[base] = Snapshot(now, files)
        return files
    }

    /** 编译产物 / 构建目录里的文件不进候选：路径里出现构建目录名，或扩展名属于字节码/二进制。 */
    private fun isMentionable(relativePath: String): Boolean {
        val segments = relativePath.split('/')
        if (segments.size > 1 && segments.dropLast(1).any { it in IGNORED_DIRS }) return false
        val extension = relativePath.substringAfterLast('/').substringAfterLast('.', "").lowercase()
        return extension.isEmpty() || extension !in IGNORED_EXTENSIONS
    }
}

/** 选择框内的一项：可选前置图标，悬停高亮，选中项用强调色 + 圆点标识。 */
@Composable
private fun PopupItem(
    text: String,
    selected: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // 与输入卡片里的 chip 同一套语言：圆角 8dp、内边距 8/6、悬停用 chip 底色。
    val shape = RoundedCornerShape(8.dp)
    val background = when {
        selected -> accentColor.copy(alpha = 0.10f)
        hovered -> chipBackground
        else -> Color.Transparent
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .clip(shape)
            .background(background)
            .then(if (selected) Modifier.border(1.dp, accentColor.copy(alpha = 0.45f), shape) else Modifier)
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(7.dp))
        }
        BasicText(
            text = text,
            style = TextStyle(
                fontSize = 12.sp,
                color = if (selected) accentColor else textPrimary,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .size(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(accentColor),
            )
        }
    }
}

/** 把 SVG 渲染成位图交给 Compose，按 2x 分辨率绘制以保证高 DPI 下清晰。 */
@Composable
private fun SvgGlyph(svg: String, size: Dp, tint: Color) {
    val density = LocalDensity.current
    val px = with(density) { size.roundToPx() }.coerceAtLeast(1)
    val argb = tint.toArgb()
    val bitmap = remember(svg, px, argb) { renderSvg(svg, px * 2, argb) }
    if (bitmap != null) {
        Image(bitmap = bitmap, contentDescription = null, modifier = Modifier.size(size))
    }
}

private fun renderSvg(svg: String, px: Int, argb: Int): ImageBitmap? {
    if (svg.isBlank()) return null
    val icon = SvgIcon.of(svg, px)
    val image = BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB)
    val g = image.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    // SvgIcon 的 currentColor 取组件前景色，这里用临时 JLabel 注入目标颜色。
    icon.paintIcon(JLabel().apply { foreground = java.awt.Color(argb, true) }, g, 0, 0)
    g.dispose()
    return image.toComposeImageBitmap()
}

private fun formatContextLength(length: Int): String = when {
    length >= 1_000_000 -> "${(length + 500_000) / 1_000_000}M"
    length >= 1000 -> "${(length + 500) / 1000}K"
    else -> length.toString()
}

/** 输入区用到的 24×24 线性图标，统一用 currentColor 描边以便跟随主题染色。 */
private object ComposerIcons {

    private const val STROKE = """fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round""""

    // 大圆弧（large-arc）在当前 SVG 解析器里会画歪，这里用圆 + 三次曲线拼出 @ 的外圈。
    const val AT = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><circle cx="12" cy="12" r="8.6"/><circle cx="12" cy="12" r="3.4"/><path d="M15.4 12v2.4c0 1.5 1 2.5 2.3 2.5s2.2-1 2.2-2.5V12"/></svg>"""

    const val IMAGE = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><rect x="3" y="3" width="18" height="18" rx="3"/><circle cx="8.9" cy="8.9" r="1.6"/><path d="M21 15.5 16 10.5 5.5 21"/></svg>"""

    const val BOOK = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="M2.5 4h5.5a4 4 0 0 1 4 4v13a3 3 0 0 0-3-3H2.5z"/><path d="M21.5 4H16a4 4 0 0 0-4 4v13a3 3 0 0 1 3-3h6.5z"/></svg>"""

    const val TERMINAL = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><rect x="3" y="4" width="18" height="16" rx="4"/><path d="m7.5 10 3 2.5-3 2.5"/><path d="M12.8 15h3.7"/></svg>"""

    const val SCISSORS = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><circle cx="6" cy="6" r="2.6"/><circle cx="6" cy="18" r="2.6"/><path d="M20 4 8.3 15.7"/><path d="m14.6 14.6 5.4 5.4"/><path d="M8.3 8.3 12 12"/></svg>"""

    const val CHEVRON_DOWN = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="m6 9.5 6 6 6-6"/></svg>"""

    const val CHEVRON_RIGHT = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="m9.5 6 6 6-6 6"/></svg>"""

    /** 加号：用在「自定义模型」这类动作项上（描边更粗，缩小后依然清晰）。 */
    const val PLUS = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round"><path d="M12 5.5v13"/><path d="M5.5 12h13"/></svg>"""

    const val SEARCH = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><circle cx="10.6" cy="10.6" r="6.1"/><path d="m15.2 15.2 4.3 4.3"/></svg>"""

    /** 回车符（↵）：用在引用列表选中行的「点击后添加」提示上。 */
    const val RETURN = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="M18.5 5.5v6.5q0 3-3 3H6"/><path d="m9 11.5-3.5 3.5 3.5 3.5"/></svg>"""

    const val RING = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><circle cx="12" cy="12" r="8"/></svg>"""

    const val SPARKLES = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="M11 3.5 13 9l5.5 2-5.5 2-2 5.5-2-5.5L3.5 11 9 9z"/><path d="M18.5 15.5l.9 2.4 2.4.9-2.4.9-.9 2.4-.9-2.4-2.4-.9 2.4-.9z"/></svg>"""

    const val SEND = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="M12 3.6 20.4 20 12 16.2 3.6 20z"/></svg>"""

    const val STOP = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="currentColor"><rect x="7" y="7" width="10" height="10" rx="2.5"/></svg>"""

    /** OpenAI 标识的近似画法：三段椭圆旋转交织成结。 */
    const val OPENAI = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.3"><ellipse cx="12" cy="12" rx="8.8" ry="3.9"/><ellipse cx="12" cy="12" rx="8.8" ry="3.9" transform="matrix(0.5,0.866,-0.866,0.5,16.392,-4.392)"/><ellipse cx="12" cy="12" rx="8.8" ry="3.9" transform="matrix(-0.5,0.866,-0.866,-0.5,28.392,7.608)"/></svg>"""

    /** Anthropic Claude 标识的近似画法：橙色放射状星芒。 */
    const val CLAUDE = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="#D97757" stroke-width="1.9" stroke-linecap="round"><path d="M12 2.8v5.6"/><path d="M12 15.6v5.6"/><path d="M2.8 12h5.6"/><path d="M15.6 12h5.6"/><path d="m5.5 5.5 3.9 3.9"/><path d="m14.6 14.6 3.9 3.9"/><path d="m18.5 5.5-3.9 3.9"/><path d="m9.4 14.6-3.9 3.9"/></svg>"""

    /** Google Gemini 标识：四角星。 */
    const val GEMINI = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="#4C8DF6"><path d="M12 2.4c.9 4.7 4 7.8 8.7 8.7-4.7.9-7.8 4-8.7 8.7-.9-4.7-4-7.8-8.7-8.7 4.7-.9 7.8-4 8.7-8.7z"/></svg>"""

    /** DeepSeek 品牌标识的近似画法：蓝色圆底 + 白色鲸鱼形弧线。 */
    const val DEEPSEEK = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><circle cx="12" cy="12" r="11" fill="#4D6BFE"/><path d="M5.8 14.3c2.6-4.5 6.9-6.6 10.5-5.3 1.8.6 3 2.1 3.3 3.9-1.7-.9-3.4-.7-4.8.5" fill="none" stroke="#FFFFFF" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/><path d="M8.6 17.6c1.9.9 4 .8 5.8-.3" fill="none" stroke="#FFFFFF" stroke-width="1.6" stroke-linecap="round"/></svg>"""
}

// ---------------------------------------------------------------------------
// 工具展示文案（与旧 Swing 面板保持一致的规则）
// ---------------------------------------------------------------------------

private object ToolPresentation {

    fun action(name: String): String = when (name) {
        "run_command" -> "运行"
        "write_file" -> "写入"
        "apply_edit" -> "编辑"
        "apply_patch" -> "编辑"
        "read_file" -> "读取"
        "list_directory" -> "目录"
        "web_search" -> "搜索"
        "search_code" -> "搜索"
        "glob_files" -> "查找"
        "find_symbol" -> "符号"
        else -> name
    }

    /** 工具自带的 SVG 源码，和 Swing 版使用的是同一套 ToolIcons。 */
    fun svg(name: String): String = when (name) {
        "web_search" -> ToolIcons.WEB_SEARCH
        "search_code" -> ToolIcons.SEARCH_CODE
        "read_file" -> ToolIcons.READ_FILE
        "write_file" -> ToolIcons.WRITE_FILE
        "apply_edit" -> ToolIcons.APPLY_EDIT
        "apply_patch" -> ToolIcons.APPLY_PATCH
        "list_directory" -> ToolIcons.LIST_DIRECTORY
        "glob_files" -> ToolIcons.GLOB_FILES
        "find_symbol" -> ToolIcons.FIND_SYMBOL
        "run_command" -> ToolIcons.RUN_COMMAND
        else -> ""
    }

    fun detail(name: String, arguments: String): String {
        if (arguments.isBlank()) return ""
        val text = runCatching {
            com.google.gson.JsonParser.parseString(arguments).asJsonObject
        }.getOrNull() ?: return arguments.replace(Regex("\\s+"), " ").take(80)

        fun str(key: String): String =
            text.get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

        val path = str("path")
        val range = str("range")
        return when (name) {
            "read_file" -> {
                val file = path.substringAfterLast('/').substringAfterLast('\\')
                if (file.isBlank()) "" else "$file " + if (range.isBlank()) "L1-End" else "L$range"
            }
            "list_directory" -> path.trimEnd('/', '\\').substringAfterLast('/').ifBlank { path }
            "run_command" -> str("command").replace('\n', ' ')
            "web_search", "search_code" -> str("query")
            "glob_files" -> str("pattern")
            "find_symbol" -> str("symbol")
            else -> path.ifBlank { arguments.replace(Regex("\\s+"), " ").take(80) }
        }
    }
}
