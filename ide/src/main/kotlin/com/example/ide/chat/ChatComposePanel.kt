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
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.runtime.snapshotFlow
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
import com.example.core.context.ContextPolicy
import com.example.core.context.InputGuard
import com.example.ide.context.ConversationContextBuilder
import com.example.ide.context.TurnContextBuilder
import com.example.ide.session.ChatSessionStoreService
import com.example.ide.tools.ToolPaths
import com.example.ide.tools.ToolText
import com.example.ide.ui.SvgIcon
import com.example.ide.settings.LlmConfigurable
import com.example.ide.settings.LlmSettings
import com.intellij.icons.AllIcons
import com.intellij.diff.DiffContentFactory
import com.intellij.diff.DiffManager
import com.intellij.diff.requests.SimpleDiffRequest
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileTypes.FileTypeManager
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
 * Compose + Jewel 渲染的对话面板。
 *
 * 数据层由 ChatSessionStore / AgentPoolService / LlmSettings 提供，
 * 视图层用 Compose，从而获得完整的排版能力（行距、行内代码胶囊、表格、代码块）。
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
    /** 所属 ReAct 轮次（1-based）；0 表示与具体轮次无关（用户提问、最终返回）。 */
    val round: Int get() = 0

    class User(val text: String) : UiItem {
        /** 本轮实际注入的 turn_context；历史会话恢复的消息没有该信息，因此可空。 */
        var context by mutableStateOf<String?>(null)

        /** 是否展开查看本轮上下文；仅影响渲染。 */
        var contextExpanded by mutableStateOf(false)
    }

    class Assistant(text: String, override val round: Int = 0) : UiItem {
        // 流式更新必须走 Compose 状态，否则文本变了界面不刷新。
        var text by mutableStateOf(text)
        var tokens by mutableStateOf(0)
        var seconds by mutableStateOf(0.0)

        /** true = 最终返回（正常 Markdown）；false = 工具调用前的过程说明（淡色小字）。 */
        var isFinal by mutableStateOf(true)
    }

    class Thinking(text: String, override val round: Int = 0) : UiItem {
        var text by mutableStateOf(text)
        var expanded by mutableStateOf(false)
    }

    class Tool(val name: String, val arguments: String, override val round: Int = 0) : UiItem {
        var result by mutableStateOf<String?>(null)
        var ok by mutableStateOf<Boolean?>(null)
        var expanded by mutableStateOf(false)
        val detail: String get() = ToolPresentation.detail(name, arguments)

        /** 写文件类工具的变更摘要（apply_patch 可能涉及多个文件）；执行完成后填充。 */
        var changes by mutableStateOf<List<FileChangeUi>>(emptyList())

        /** 执行前记录的「绝对路径 → 旧内容」，只在后台线程读写。 */
        var pendingFiles: Map<String, String?> = emptyMap()
    }
}

/** 写文件类工具的变更类型，用于卡片上的状态文字与配色。 */
private enum class FileChangeKind(val label: String) {
    CREATE("新增"),
    MODIFY("修改"),
    DELETE("删除"),
}

/** 写文件类工具的变更摘要：路径、类型、增删行数、逐行 diff，以及用于 IDE Diff 视图的前后全文。 */
private data class FileChangeUi(
    val path: String,
    val kind: FileChangeKind,
    val added: Int,
    val removed: Int,
    val diff: String,
    val oldText: String?,
    val newText: String?,
) {
    val fileName: String get() = path.substringAfterLast('/').ifBlank { path }
    val kindLabel: String get() = "（${kind.label}）"
}

private class ChatModel(val project: Project) {

    // 服务本身实现了 ChatSessionStore，直接当仓库用。
    private val store: ChatSessionStore = ChatSessionStoreService.getInstance(project)

    val sessions = mutableStateListOf<UiSession>()
    var activeIndex by mutableStateOf(0)
    var input by mutableStateOf("")
    var sending by mutableStateOf(false)

    /** 提示词润色请求进行中（按钮显示转圈、禁止重复触发）。 */
    var polishing by mutableStateOf(false)

    /** 每次发送消息后自增，用于把消息列表强制滚到底部。 */
    var scrollToBottomTick by mutableStateOf(0)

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
                    session.items += UiItem.Thinking(item.content.orEmpty(), item.round).also { it.expanded = false }
                StoredMessage.KIND_TOOL ->
                    session.items += UiItem.Tool(item.toolName.orEmpty(), item.toolArgs.orEmpty(), item.round).also {
                        it.result = item.content
                        it.ok = item.ok
                    }
                StoredMessage.KIND_PROCESS_TEXT ->
                    session.items += UiItem.Assistant(item.content.orEmpty(), item.round).also { it.isFinal = false }
                else -> when (item.role) {
                    // 历史里的用户消息头部带着当轮的 turn_context：
                    // 气泡只显示原始提问，快照仍可通过「本轮上下文」展开查看。
                    Role.USER -> {
                        val content = item.content.orEmpty()
                        session.items += UiItem.User(
                            ConversationContextBuilder.stripTurnContext(content),
                        ).also {
                            it.context = ConversationContextBuilder.extractTurnContext(content).ifBlank { null }
                        }
                    }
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
        // 发送后强制把列表滚到底部，保证刚发出的提问和流式回答可见。
        scrollToBottomTick++

        val agent = AgentPoolService.getInstance(project).agent(settings)
        // 用完整历史（含 assistant / tool 消息），不能用视图条目拼。
        // 注意：本轮用户消息要等 turn_context 渲染完再写入，保证「写进历史的内容 === 请求里的内容」，
        // 这样历史只追加不重写，前缀缓存才能逐轮命中。
        val history = session.messages.toList()
        // 极短、字面上不构成请求的输入（如 "1)"、"继续"）往往只是在指代模型上一轮自拟的编号，
        // 语义完全来自模型的自我指涉。这里挂一段一次性提示，强制它先声明理解再动手；
        // 提示随本轮消息写入历史（只追加、不重写），界面展示时由 stripTurnContext 去掉。
        val inputNote = InputGuard.noteIfAmbiguous(text)
        // 编辑器现场在 EDT 采集，确保与点击发送的瞬间一致；git 信息留给后台补，避免阻塞 UI。
        val mentionPaths = mentionedPaths(project, text)
        val editorSnapshot = TurnContextBuilder.captureEditor(
            project,
            TurnContextBuilder.Options(
                mode = ConversationContextBuilder.normalizeMode(mode),
                mentionedFiles = mentionPaths,
            ),
        )

        ProgressManager.getInstance().run(object : Task.Backgroundable(project, "Praxis", true) {
            override fun run(indicator: ProgressIndicator) {
                this@ChatModel.indicator = indicator
                val processRecords = mutableListOf<StoredMessage>()
                val roundThinking = StringBuilder()
                val roundContent = StringBuilder()
                val pendingTools = mutableMapOf<String, Pair<String, String>>()
                var round = 1
                var uiTool: UiItem.Tool? = null
                var finalMessages: List<Message> = emptyList()
                var finalSteps = 0
                var finalReason: String? = null
                try {
                    // 完整上下文：静态 system + 历史 + 本轮 user（头部带 turn_context）。
                    val assembled = ConversationContextBuilder.assemble(
                        project = project,
                        userInput = text,
                        history = history,
                        mode = mode,
                        mentionedFiles = mentionPaths,
                        editorSnapshot = editorSnapshot,
                        inputNote = inputNote,
                    )
                    // 请求里用的是带快照的用户消息，历史与落库也用同一条，prefix 才能保持稳定。
                    session.messages += assembled.userMessage
                    runCatching { store.appendMessages(session.id, listOf(assembled.userMessage.toStored())) }
                    if (assembled.turnContext.isNotBlank()) {
                        uiLater { view.user.context = assembled.turnContext }
                    }
                    // 与旧面板一致：这个前缀长度用于从结果里切出本轮新增的消息。
                    val prefixSize = assembled.prefixSize
                    runBlocking {
                        agent.runStream(assembled.messages).collect { event ->
                            if (indicator.isCanceled) throw com.intellij.openapi.progress.ProcessCanceledException()
                            when (event) {
                                is AgentStreamEvent.LlmCallStarted -> {
                                    round = event.round
                                    roundThinking.setLength(0)
                                    roundContent.setLength(0)
                                    // 新一轮从空白开始：保证本轮内容追加在上一轮工具调用之后。
                                    view.thinking = null
                                    view.text = null
                                }

                                is AgentStreamEvent.ThinkingToken -> {
                                    roundThinking.append(event.text)
                                    val target = view.thinking ?: UiItem.Thinking("", round).also {
                                        view.thinking = it
                                        uiLater { session.items += it }
                                    }
                                    val snapshot = roundThinking.toString()
                                    uiLater { target.text = snapshot }
                                }

                                is AgentStreamEvent.Token -> {
                                    roundContent.append(event.text)
                                    val target = view.text ?: UiItem.Assistant("", round).also {
                                        it.isFinal = false
                                        view.text = it
                                        uiLater { session.items += it }
                                    }
                                    val snapshot = roundContent.toString()
                                    uiLater { target.text = snapshot }
                                }

                                is AgentStreamEvent.LlmCallFinished -> {
                                    if (roundThinking.isNotBlank()) {
                                        processRecords += StoredMessage.thinking(roundThinking.toString(), round)
                                    }
                                    if (event.hasToolCalls) {
                                        // 有工具调用：本轮文本只是过程说明，不能当成最终返回。
                                        view.text?.let { item -> uiLater { item.isFinal = false } }
                                        if (roundContent.isNotBlank()) {
                                            processRecords += StoredMessage.processText(roundContent.toString(), round)
                                        }
                                        roundContent.setLength(0)
                                    } else {
                                        // 没有工具调用：本轮文本就是最终返回。
                                        view.text?.let { item -> uiLater { item.isFinal = true } }
                                    }
                                    roundThinking.setLength(0)
                                }

                                is AgentStreamEvent.ToolCallStarted -> {
                                    pendingTools[event.callId.ifBlank { "${event.name}#$round" }] =
                                        event.name to event.arguments
                                    val tool = UiItem.Tool(event.name, event.arguments, round)
                                    // 写文件类工具：执行前先记下旧内容，执行后才能算 +/- 与 diff。
                                    tool.pendingFiles = writableFiles(project, event.name, event.arguments)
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
                                    // 在后台算好 diff，避免 EDT 上读文件。
                                    val changes = if (target != null && event.ok) computeFileChanges(project, target) else emptyList()
                                    uiLater {
                                        target?.result = event.content
                                        target?.ok = event.ok
                                        if (changes.isNotEmpty()) target?.changes = changes
                                    }
                                    uiTool = null
                                }

                                is AgentStreamEvent.Complete -> {
                                    finalMessages = event.result.messages
                                    finalSteps = event.result.steps
                                    finalReason = event.result.finishReason
                                }
                            }
                        }
                    }
                    // 最后一轮（无工具调用）的输出才是最终返回；中间轮文本已标记为过程说明。
                    val finalAnswer = roundContent.toString()
                    // 本轮新增消息：agent 已经会把最终的 AIMessage 放进结果，
                    // 只有在它缺失时（内容为空、或因步数上限没走到最后一轮）才补一条，避免历史里出现重复回答。
                    val delta = finalMessages.drop(prefixSize).filter { it.role != Role.SYSTEM }
                    val newMessages = if (delta.lastOrNull()?.role == Role.ASSISTANT) {
                        delta
                    } else {
                        delta + listOfNotNull(
                            finalAnswer.takeIf { it.isNotBlank() }?.let { Message.assistant(it) },
                        )
                    }
                    uiLater {
                        val answerItem = view.text
                        if (finalAnswer.isBlank()) {
                            // 模型没有产出正文：输出被思考占满、finish_reason=length，
                            // 或最后一轮只要求了工具。给出可操作提示，避免页面看起来"卡住"。
                            val reason = finalReason?.takeIf { it.isNotBlank() } ?: "stop"
                            val notice = UiItem.Assistant(
                                "模型在第 $finalSteps 轮后没有返回最终回复（finish_reason: $reason）。\n\n" +
                                    "常见原因：输出被思考内容占满、触发了服务端输出上限，或最后一轮只请求了工具。" +
                                    "可以发送「继续」，让它基于已有结果给出总结。",
                            )
                            session.items += notice
                            view.text = notice
                        } else if (answerItem != null && answerItem.isFinal) {
                            answerItem.tokens =
                                finalAnswer.length / settings.charsPerToken.coerceAtLeast(1) + 1
                            answerItem.seconds = (System.currentTimeMillis() - view.startAt) / 1000.0
                        }
                        if (finalMessages.isNotEmpty()) {
                            session.messages.clear()
                            // 历史与上一轮实际发送的内容逐字一致（含每轮的 turn_context），
                            // 前缀缓存才能从 system 一路命中到上一轮结尾。
                            session.messages.addAll(finalMessages.filter { it.role != Role.SYSTEM })
                            // 只在超出预算时做一次整轮折叠；折叠后前缀重新稳定，不会逐轮抖动。
                            val budget = ContextPolicy.Budget(
                                maxTokens = settings.contextLength,
                                reserveForAnswer = settings.reserveForAnswer,
                                charsPerToken = settings.charsPerToken,
                            )
                            val compacted = ContextPolicy.compact(session.messages.toList(), budget)
                            if (compacted.size != session.messages.size) {
                                session.messages.clear()
                                session.messages.addAll(compacted)
                            }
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
                        val current = view.text
                        if (current == null || current.text.isBlank()) {
                            val message = if (canceled) "已取消" else "调用失败: ${e.message ?: e.javaClass.simpleName}"
                            val item = UiItem.Assistant(message)
                            session.items += item
                            view.text = item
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

    
    /**
     * 一轮提问的展示引用。
     *
     * 每个 ReAct 轮次（LlmCallStarted）都会重置 [thinking] / [text]，
     * 使新一轮的思考与文本追加到上一轮工具调用之后，严格保持
     * 「深度思考 → 工具调用 → 最终返回」的先后顺序。
     */
    private class RoundView(
        val user: UiItem.User,
        val startAt: Long,
    ) {
        /** 当前轮次的思考块；每轮独立，不跨轮合并。 */
        var thinking: UiItem.Thinking? = null

        /** 当前轮次的文本块：有工具调用时是过程说明，最后一轮是最终返回。 */
        var text: UiItem.Assistant? = null
    }

    private fun addRound(session: UiSession, text: String): RoundView {
        val user = UiItem.User(text)
        session.items += user
        // 不再预置空的 Assistant 占位：条目按事件真实顺序追加，
        // 否则最终返回会固定出现在思考/工具之前。
        return RoundView(user, System.currentTimeMillis())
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

// 文件变更卡片配色：新增/修改状态与 diff 的增删行。
private val changeCreateColor: Color get() = Color(JBColor.namedColor("Chat.change.create", JBColor(0x2E7D32, 0x7BD88F)).rgb)
private val changeModifyColor: Color get() = Color(JBColor.namedColor("Chat.change.modify", JBColor(0xB26A00, 0xE0A458)).rgb)
private val diffAddColor: Color get() = Color(JBColor.namedColor("Chat.diff.add", JBColor(0x1B7F3B, 0x6FD08C)).rgb)
private val diffRemoveColor: Color get() = Color(JBColor.namedColor("Chat.diff.remove", JBColor(0xB3261E, 0xF28B82)).rgb)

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
    // 渲染前按「轮次分块」重排：每轮内部 深度思考 → 过程说明 → 工具调用，
    // 最终返回统一收在整段回答末尾；多轮事件交叉到达、历史恢复顺序不一致都会被纠正。
    val display = orderedItems(session.items)
    // 每个会话各自的滚动状态，初始就把首个可见项设成最后一条：
    // 打开会话时直接落在底部，不会先渲染顶部再跳下来（避免闪烁）。
    val listState = remember(session.id) {
        // 参数依次是首个可见项下标与偏移；初始直接指向最后一条，打开即贴底。
        LazyListState((display.size - 1).coerceAtLeast(0), 0)
    }
    // 尾条是流式回复时，文本长度变化也要跟随滚动，否则新 token 会跑到视口外。
    val tailLength = (session.items.lastOrNull { it is UiItem.Assistant } as? UiItem.Assistant)?.text?.length ?: 0
    // 是否自动跟随到底部：只有用户停留在底部时才跟随。
    // 不能用 canScrollForward 直接判断——内容一增长它立刻变 true，会误判成「用户上翻了」。
    var autoFollow by remember(listState) { mutableStateOf(true) }
    LaunchedEffect(listState) {
        // 滚动结束时再判定是否贴底：滚动过程中 canScrollForward 还在变化，容易误判。
        // 程序化滚到底部结束时 canScrollForward=false，不会误关跟随。
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) autoFollow = !listState.canScrollForward
        }
    }
    // 发送新消息后强制回到底部，保证自己刚发出的提问和流式回答可见。
    LaunchedEffect(session.id, model.scrollToBottomTick) {
        autoFollow = true
        if (display.isNotEmpty()) listState.scrollToItem(display.lastIndex)
    }
    LaunchedEffect(display.size, tailLength) {
        if (autoFollow && display.isNotEmpty()) listState.scrollToItem(display.lastIndex)
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        // 内容不足一屏时整体贴底，消除底部空白；超过一屏时退化为普通顶部对齐。
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
    ) {
        itemsIndexed(display) { index, item ->
            val previous = if (index > 0) display[index - 1] else null
            val previousStage = previous?.let { stageOf(it) }
            val previousRound = previous?.round ?: 0
            val stage = stageOf(item)
            val round = item.round
            val isFinalAnswer = item is UiItem.Assistant && item.isFinal
            // 每轮第一项前显示轮次标题；最终返回不参与分块，避免出现多余的轮次标题。
            val showRoundHeader = !isFinalAnswer && round > 0 && round != previousRound
            // 用一个 Column 包住「轮次标题 + 分隔线 + 阶段小标题 + 内容」，保证纵向堆叠可控。
            Column(Modifier.fillMaxWidth()) {
                if (showRoundHeader) {
                    BasicText(
                        text = "第 $round 轮",
                        style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = textMuted),
                    )
                    Spacer(Modifier.height(4.dp))
                }
                // 同一轮内阶段之间补细分隔线；跨轮由轮次标题承担边界。
                if (!showRoundHeader && previous != null && previousRound == round &&
                    previousStage != null && stage != null && previousStage != stage
                ) {
                    StageDivider()
                    Spacer(Modifier.height(6.dp))
                }
                // 「深度思考」和回答块本身自带视觉样式，其余阶段补小标题便于识别边界。
                when {
                    stage == ReplyStage.Process && previousStage != ReplyStage.Process -> {
                        BasicText(
                            text = "过程说明",
                            style = TextStyle(fontSize = 10.sp, color = textMuted),
                        )
                        Spacer(Modifier.height(3.dp))
                    }

                    stage == ReplyStage.Tool && previousStage != ReplyStage.Tool -> {
                        BasicText(
                            text = "工具调用",
                            style = TextStyle(fontSize = 10.sp, color = textMuted),
                        )
                        Spacer(Modifier.height(3.dp))
                    }
                }
                when (item) {
                    is UiItem.User -> UserBubble(item)
                    // 空的回答占位（刚开始流式、还没有 token）不渲染，避免顶部出现空白块。
                    is UiItem.Assistant -> if (item.text.isNotBlank()) AssistantBlock(item)
                    is UiItem.Thinking -> ThinkingBlock(item)
                    is UiItem.Tool -> ToolBlock(item, model.project)
                }
            }
        }
    }
}

/**
 * 一条回答内部的三个阶段，枚举顺序即展示顺序：
 * 深度思考 → 过程说明（工具调用前的中间文本）→ 工具调用 → 最终返回。
 */
private enum class ReplyStage { Thinking, Process, Tool, Answer }

private fun stageOf(item: UiItem): ReplyStage? = when (item) {
    is UiItem.Thinking -> ReplyStage.Thinking
    is UiItem.Assistant -> if (item.isFinal) ReplyStage.Answer else ReplyStage.Process
    is UiItem.Tool -> ReplyStage.Tool
    is UiItem.User -> null
}

/**
 * 把一轮回答里的条目重排为「按轮分块」：
 * 每个 ReAct 轮次自成一块，块内严格保持 深度思考 → 过程说明 → 工具调用；
 * 最终返回（`isFinal`）统一排在整段回答的最后，不属于任何轮次块。
 *
 * 以用户提问为分段边界；块内同阶段保持原有先后顺序（多个工具调用的相对次序不变）。
 */
private fun orderedItems(items: List<UiItem>): List<UiItem> {
    val result = ArrayList<UiItem>(items.size)
    val segment = ArrayList<UiItem>()

    fun isFinalAnswer(item: UiItem): Boolean = item is UiItem.Assistant && item.isFinal

    fun flush() {
        if (segment.isEmpty()) return
        segment.filterNot(::isFinalAnswer)
            .groupBy { it.round }
            .toSortedMap()
            .forEach { (_, roundItems) ->
                ReplyStage.entries.forEach { stage ->
                    roundItems.forEach { item -> if (stageOf(item) == stage) result += item }
                }
            }
        segment.filter(::isFinalAnswer).forEach { result += it }
        segment.clear()
    }

    items.forEach { item ->
        if (item is UiItem.User) {
            flush()
            result += item
        } else {
            segment += item
        }
    }
    flush()
    return result
}

/** 阶段之间的细分隔线：比普通间距更明确，又不抢内容。 */
@Composable
private fun StageDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(borderColor.copy(alpha = 0.55f)),
    )
}

@Composable
private fun UserBubble(item: UiItem.User) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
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
        // 本轮实际注入的现场快照：界面展示原文，模型看到的是原文 + 该快照，
        // 提供折叠入口便于排查"模型为什么知道这些信息"。
        val context = item.context
        if (!context.isNullOrBlank()) {
            Spacer(Modifier.height(3.dp))
            BasicText(
                text = if (item.contextExpanded) "本轮上下文 ⌄" else "本轮上下文 ›",
                style = TextStyle(fontSize = 10.sp, color = textMuted),
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { item.contextExpanded = !item.contextExpanded }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
            if (item.contextExpanded) {
                Spacer(Modifier.height(3.dp))
                Box(
                    Modifier
                        .widthIn(max = 520.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(composerShell)
                        .border(1.dp, borderColor, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    BasicText(
                        text = context,
                        style = TextStyle(
                            fontSize = 10.sp,
                            lineHeight = 15.sp,
                            fontFamily = FontFamily.Monospace,
                            color = textMuted,
                        ),
                    )
                }
            }
        }
    }
}

/** 文件变更卡片：文件名 + 状态 + 增删行数；「查看变更」打开 IDE 的左右对照 Diff。 */
@Composable
private fun FileChangeCard(change: FileChangeUi, project: Project) {
    var expanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(6.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, borderColor, shape),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FileTypeBadge(change.path)
            Spacer(Modifier.width(8.dp))
            BasicText(
                text = change.fileName,
                style = TextStyle(fontSize = 12.sp, color = textPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(6.dp))
            BasicText(
                text = change.kindLabel,
                style = TextStyle(fontSize = 12.sp, color = changeKindColor(change.kind)),
            )
            if (change.added > 0) {
                Spacer(Modifier.width(6.dp))
                BasicText(
                    text = "+${change.added}",
                    style = TextStyle(fontSize = 12.sp, color = diffAddColor),
                )
            }
            if (change.removed > 0) {
                Spacer(Modifier.width(4.dp))
                BasicText(
                    text = "-${change.removed}",
                    style = TextStyle(fontSize = 12.sp, color = diffRemoveColor),
                )
            }
            Spacer(Modifier.weight(1f))
            // 「查看变更」打开 IDE 原生的左右对照 Diff；与整行点击（展开内嵌预览）互不影响。
            BasicText(
                text = if (expanded) "收起变更" else "查看变更",
                style = TextStyle(fontSize = 12.sp, color = accentColor),
                modifier = Modifier.clickable { openFileDiff(project, change) },
            )
            Spacer(Modifier.width(3.dp))
            BasicText(
                text = if (expanded) "⌄" else "⇅",
                style = TextStyle(fontSize = 11.sp, color = textMuted),
            )
        }
        if (expanded) {
            DiffView(change.diff)
        }
    }
}

/** 用 IDE 原生的左右对照 Diff 展示变更（与「查看变更」按钮一致）。 */
private fun openFileDiff(project: Project, change: FileChangeUi) {
    val fileType = FileTypeManager.getInstance().getFileTypeByFileName(change.fileName)
    val factory = DiffContentFactory.getInstance()
    val request = SimpleDiffRequest(
        "${change.fileName}${change.kindLabel}　+${change.added} -${change.removed}",
        factory.create(project, change.oldText.orEmpty(), fileType),
        factory.create(project, change.newText.orEmpty(), fileType),
        "修改前",
        "修改后",
    )
    DiffManager.getInstance().showDiff(project, request)
}

/** 文件扩展名小徽标，替代 Swing 的文件类型图标。 */
@Composable
private fun FileTypeBadge(path: String) {    val ext = path.substringAfterLast('.', "").lowercase().ifBlank { "file" }.take(4)
    Box(
        Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(JBColor.namedColor("Chat.fileBadge", JBColor(0xE8F0FE, 0x2E436E)).rgb))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        BasicText(
            text = ext,
            style = TextStyle(fontSize = 9.sp, color = accentColor),
        )
    }
}

/** 逐行 diff：`+` 绿、`-` 红，其余灰。 */
@Composable
private fun DiffView(diff: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(cardBackground)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        if (diff.isBlank()) {
            BasicText(
                text = "没有可展示的行级差异",
                style = TextStyle(fontSize = 11.sp, color = textMuted),
            )
            return@Column
        }
        diff.lines().forEach { line ->
            val color = when {
                line.startsWith("+") -> diffAddColor
                line.startsWith("-") -> diffRemoveColor
                else -> textMuted
            }
            BasicText(
                text = line.ifEmpty { " " },
                style = TextStyle(
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    fontFamily = FontFamily.Monospace,
                    color = color,
                ),
            )
        }
    }
}

@Composable
private fun changeKindColor(kind: FileChangeKind): Color = when (kind) {
    FileChangeKind.CREATE -> changeCreateColor
    FileChangeKind.MODIFY -> changeModifyColor
    FileChangeKind.DELETE -> diffRemoveColor
}

@Composable
private fun AssistantBlock(item: UiItem.Assistant) {
    // 工具调用前的中间文本：淡色小字，绝不与最终返回混在一起。
    if (!item.isFinal) {
        Column(Modifier.fillMaxWidth()) {
            BasicText(
                text = item.text,
                style = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, color = textMuted),
            )
        }
        return
    }
    Column(Modifier.fillMaxWidth()) {
        // 渲染器不支持 GFM 表格：先把表格降级成列表，避免整段竖线糊成一片。
        // 以文本为 key 缓存结果，流式刷新时不会每帧重新解析。
        val rendered = remember(item.text) { MarkdownTableReducer.reduce(item.text) }
        Markdown(
            markdown = rendered.ifBlank { " " },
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
private fun ToolBlock(item: UiItem.Tool, project: Project) {
    // 写文件类工具：渲染成「文件名 + 状态 + 增删行数 + 查看变更」的卡片。
    // apply_patch 可能涉及多个文件，逐个堆叠。
    val changes = item.changes
    if (changes.isNotEmpty()) {
        Column(Modifier.fillMaxWidth()) {
            changes.forEachIndexed { index, change ->
                if (index > 0) Spacer(Modifier.height(4.dp))
                FileChangeCard(change, project)
            }
        }
        return
    }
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
// 文件变更卡片：路径解析与 diff 计算
// ---------------------------------------------------------------------------

private val WRITE_FILE_TOOLS = setOf("write_file", "apply_edit", "apply_patch")

/** `*** Update File: path` 形式的补丁路径。 */
private val PATCH_FILE_PATTERN = Regex("""(?m)^\*\*\* (?:Update|Add|Delete) File:\s*(.+?)\s*$""")

/** `--- a/path` 形式的补丁路径（`/dev/null` 与非路径行会被排除）。 */
private val DIFF_FILE_PATTERN = Regex("""(?m)^--- (?:a/)?([^/\s][^\s]*)\s*$""")

/**
 * 执行前记录写文件类工具会触碰的文件及其旧内容：
 * - `write_file` / `apply_edit` 只有单个 `path`；
 * - `apply_patch` 从补丁文本里解析出全部目标文件。
 */
private fun writableFiles(project: Project, name: String, arguments: String): Map<String, String?> {
    if (name !in WRITE_FILE_TOOLS || arguments.isBlank()) return emptyMap()
    val obj = runCatching {
        com.google.gson.JsonParser.parseString(arguments).asJsonObject
    }.getOrNull() ?: return emptyMap()
    val cwd = obj.get("cwd")?.takeIf { it.isJsonPrimitive }?.asString
    val rawPaths = if (name == "apply_patch") {
        patchPaths(obj.get("patch")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty())
    } else {
        listOfNotNull(obj.get("path")?.takeIf { it.isJsonPrimitive }?.asString)
    }
    return rawPaths.mapNotNull { raw ->
        val absolute = runCatching { ToolPaths.resolveTarget(project, cwd, raw).toString() }.getOrNull()
            ?: return@mapNotNull null
        absolute to readFileText(absolute)
    }.toMap()
}

private fun patchPaths(patch: String): List<String> {
    if (patch.isBlank()) return emptyList()
    val result = LinkedHashSet<String>()
    PATCH_FILE_PATTERN.findAll(patch).forEach { result += it.groupValues[1] }
    DIFF_FILE_PATTERN.findAll(patch).forEach { match ->
        val path = match.groupValues[1].trim()
        if (path.isNotEmpty() && path != "/dev/null") result += path
    }
    return result.toList()
}

/**
 * 读取文件文本；不存在、超过 [ToolText.MAX_FILE_BYTES] 或读失败时返回 null。
 *
 * 超限不读的原因：
 * 1. 旧内容在工具执行期间要常驻内存（`pendingFiles`），执行后还要再读一份新内容做 diff，
 *    两个 2MB+ 的字符串会同时占堆，多文件 patch 时叠加更明显；
 * 2. 行级切分与 diff 拼接在大文件上会阻塞工具调用线程；
 * 3. IDE Diff 打开超大纯文本内容会让 UI 卡顿，反而失去「查看变更」的意义。
 * 与 `ToolText.MAX_FILE_BYTES`（read_file / readLines 的既有上限）保持一致。
 */
private fun readFileText(path: String): String? {
    return try {
        val file = File(path)
        if (!file.isFile || file.length() > ToolText.MAX_FILE_BYTES) null else file.readText()
    } catch (_: Exception) {
        null
    }
}

/** 用执行前后的内容逐个文件算变更摘要；没有实际变化的不展示。 */
private fun computeFileChanges(project: Project, tool: UiItem.Tool): List<FileChangeUi> {
    if (tool.pendingFiles.isEmpty()) return emptyList()
    return tool.pendingFiles.mapNotNull { (path, oldText) ->
        val newText = readFileText(path)
        val relative = displayRelativePath(project, path)
        when {
            // 文件被删除。
            oldText != null && newText == null -> {
                val diff = LineDiff.compute(oldText, "")
                FileChangeUi(relative, FileChangeKind.DELETE, 0, diff.removed, diff.diff, oldText, null)
            }
            // 新建或修改。
            newText != null -> {
                val diff = LineDiff.compute(oldText.orEmpty(), newText)
                val unchanged = oldText != null && diff.added == 0 && diff.removed == 0
                if (unchanged) {
                    null
                } else {
                    FileChangeUi(
                        path = relative,
                        kind = if (oldText == null) FileChangeKind.CREATE else FileChangeKind.MODIFY,
                        added = diff.added,
                        removed = diff.removed,
                        diff = diff.diff,
                        oldText = oldText,
                        newText = newText,
                    )
                }
            }
            else -> null
        }
    }
}

private fun displayRelativePath(project: Project, path: String): String {
    val base = project.basePath ?: return path
    return runCatching {
        File(base).toPath().relativize(File(path).toPath()).toString().replace(File.separatorChar, '/')
    }.getOrNull()?.ifBlank { path } ?: path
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
