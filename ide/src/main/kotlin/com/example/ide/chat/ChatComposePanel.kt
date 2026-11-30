@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
    androidx.compose.ui.text.ExperimentalTextApi::class,
)

package com.example.ide.chat

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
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
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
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
import com.example.core.llm.LlmUsage
import com.example.core.llm.OpenAiLlmClient
import com.example.core.message.HumanMessage
import com.example.core.message.Message
import com.example.core.message.Role
import com.example.core.tool.ToolIcons
import com.example.core.session.ChatSessionStore
import com.example.core.session.SessionSummary
import com.example.core.session.StoredFileChange
import com.example.core.session.StoredMessage
import com.example.core.session.toMessage
import com.example.core.session.toStored
import com.example.ide.agent.AgentPoolService
import com.example.core.context.ContextUsage
import com.example.core.context.HistorySummarizer
import com.example.core.context.InputGuard
import com.example.core.context.TokenCounter
import com.example.ide.context.ConversationContextBuilder
import com.example.ide.context.TurnContextBuilder
import com.example.ide.session.ChatSessionStoreService
import com.example.ide.tools.ImageSupport
import com.example.ide.tools.ToolPaths
import com.example.ide.tools.ToolText
import com.example.ide.ui.SvgIcon
import com.example.ide.settings.LlmConfigurable
import com.example.ide.settings.LlmSettings
import com.intellij.icons.AllIcons
import com.intellij.diff.DiffContentFactory
import com.intellij.diff.DiffManager
import com.intellij.diff.editor.DiffViewerVirtualFile
import com.intellij.diff.requests.SimpleDiffRequest
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.impl.EditorHistoryManager
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.application.ApplicationManager.getApplication
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.ui.JBColor
import com.intellij.util.ui.UIUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.jetbrains.jewel.bridge.JewelComposePanel
import org.jetbrains.jewel.intui.markdown.bridge.ProvideMarkdownStyling
import org.jetbrains.jewel.intui.markdown.bridge.create
import org.jetbrains.jewel.intui.markdown.bridge.styling.create
import org.jetbrains.jewel.markdown.InlineMarkdown
import org.jetbrains.jewel.markdown.Markdown
import org.jetbrains.jewel.markdown.rendering.DefaultInlineMarkdownRenderer
import org.jetbrains.jewel.markdown.rendering.InlinesStyling
import org.jetbrains.jewel.markdown.rendering.MarkdownBlockRenderer
import org.jetbrains.jewel.markdown.rendering.MarkdownStyling
import java.awt.Font
import java.awt.GraphicsEnvironment
import java.awt.RenderingHints
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.image.BufferedImage
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt
import javax.swing.JComponent
import javax.swing.JFileChooser
import javax.swing.JLabel
import javax.swing.SwingUtilities
import javax.swing.filechooser.FileNameExtensionFilter

/**
 * Compose + Jewel 渲染的对话面板。
 *
 * 数据层由 ChatSessionStore / AgentPoolService / LlmSettings 提供，
 * 视图层用 Compose，从而获得完整的排版能力（行距、行内代码胶囊、表格、代码块）。
 */
class ChatComposePanel(private val project: Project) {

    private val model = ChatModel(project)

    /**
     * 覆盖 Jewel 默认的 Markdown 样式，目标是「层级清晰 + 重点可见 + 长回复好读」：
     * - 标题：字号逐级收敛（H1 16 → H6 12）、字重区分，H3 与正文同字号时改用强调色建立层级；
     * - 正文：13sp / 21sp 行高，块间距 8dp，段与段之间留出呼吸；
     * - 列表：编号与圆点复用正文行高保证基线对齐，条目间距 4dp，圆点用强调色的浅一档；
     * - 强调：加粗用 Bold（中文字体通常只有 Regular/Bold 两档），行内代码用等宽 + 浅底胶囊；
     * - 引用：强调色竖条 + 弱化文字，模型用 `>` 写的结论/风险会被突出；
     * - 代码块：等宽字体 + 圆角浅底 + 描边，保留语言标识。
     *
     * 注意：这个方法必须在首次渲染时调用（remember），不能在成员初始化阶段调用。
     * 它内部要走 skiko 的字体加载，而 toolwindow 注册时 skiko 的原生库还没初始化，
     * 提前调用会抛 ExceptionInInitializerError。
     */
    private fun buildMarkdownStyling(): MarkdownStyling {
        // 正文/标题使用系统 UI 的中文字面（见 chatTextFontFamily）。
        // 不能直接用 FontFamily.Default：在 macOS 上它会落到 skiko 的系统回退字体，
        // 中文比浏览器/原生渲染更粗、字面更宽，和参考稿的 PingFang SC 观感对不上。
        val bodyFont = chatTextFontFamily
        // 行内样式：行内代码用等宽字体 + 浅底，链接去掉颜色改用下划线，斜体/加粗按中文可读性收敛。
        val inlines = InlinesStyling.create(
            // 与「过程说明」区共用同一份定义，两处的代码名词才会看起来是同一个东西。
            inlineCode = inlineCodeStyle,
            // 链接不用颜色区分：常驻下划线保证在单色正文里仍然认得出，悬停保持同样样式。
            link = SpanStyle(color = markdownLinkColor, textDecoration = TextDecoration.Underline),
            linkHovered = SpanStyle(color = markdownLinkColor, textDecoration = TextDecoration.Underline),
            emphasis = SpanStyle(fontStyle = FontStyle.Italic),
            // 加粗必须同时显式绑定中文字面：
            // 只写 fontWeight 时，字重是在「段落基础字体」上解析的；一旦段落用的是系统回退字体
            // （中文没有 Bold 字面），英文能用回退字体的 Bold、中文却静默降级成 Regular，
            // 于是出现「英文加粗、中文没加粗」。这里把 family 一起钉死到正文字体
            // （macOS 的 PingFang SC 在 weight 700 上能解析到真实粗体字面）。
            // 颜色不覆盖：加粗沿用正文色（主题前景色，浅色主题下即近黑），保持黑白灰的干净观感。
            strongEmphasis = SpanStyle(
                fontFamily = bodyFont,
                fontWeight = FontWeight.Bold,
            ),
        )
        val codeTextStyle = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            lineHeight = 19.sp,
        )
        // 行高对齐参考稿：13sp 正文配 21sp 行高（≈1.6 倍），比原来的 20sp 更松一档。
        // 列表的圆点/序号必须复用同一条 TextStyle：Jewel 的列表项是顶部对齐的 Row，
        // 只有字号与行高都和首行正文一致，标记才会落在同一条基线上。
        val bodyTextStyle = TextStyle(fontFamily = bodyFont, fontSize = 13.sp, lineHeight = 21.sp)
        return MarkdownStyling.create(
            baseTextStyle = bodyTextStyle,
            editorTextStyle = codeTextStyle,
            inlinesStyling = inlines,
            // 每块自带上下的 blockVerticalSpacing：8dp 让「标题-正文-列表」之间有清晰呼吸感，
            // 长回复不会读成一整片；相邻同类块（列表项内）仍由各自的 itemVerticalSpacing 控制。
            blockVerticalSpacing = 8.dp,
            paragraph = MarkdownStyling.Paragraph.create(inlinesStyling = inlines),
            // 标题层级：字号逐级收敛 + 字重区分；H3 与正文同字号，用强调色建立层级，
            // 这样 `### 已落地的改动` 这类小标题在长回复里能被一眼扫到。
            heading = MarkdownStyling.Heading.create(
                h1 = MarkdownStyling.Heading.H1.create(
                    baseTextStyle = bodyTextStyle.copy(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold),
                    padding = PaddingValues(top = 12.dp, bottom = 4.dp),
                ),
                h2 = MarkdownStyling.Heading.H2.create(
                    baseTextStyle = bodyTextStyle.copy(fontSize = 14.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold),
                    padding = PaddingValues(top = 10.dp, bottom = 3.dp),
                ),
                h3 = MarkdownStyling.Heading.H3.create(
                    baseTextStyle = bodyTextStyle.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = markdownHeadingAccentColor,
                    ),
                    padding = PaddingValues(top = 8.dp, bottom = 2.dp),
                ),
                h4 = MarkdownStyling.Heading.H4.create(
                    baseTextStyle = bodyTextStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                    padding = PaddingValues(top = 6.dp, bottom = 1.dp),
                ),
                h5 = MarkdownStyling.Heading.H5.create(
                    baseTextStyle = bodyTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                    padding = PaddingValues(top = 4.dp),
                ),
                h6 = MarkdownStyling.Heading.H6.create(
                    baseTextStyle = bodyTextStyle.copy(fontSize = 12.sp, color = textMuted),
                    padding = PaddingValues(top = 4.dp),
                ),
            ),
            blockQuote = MarkdownStyling.BlockQuote.create(
                padding = PaddingValues(start = 12.dp, top = 3.dp, bottom = 3.dp),
                lineWidth = 3.dp,
                // 竖条用正文色的半透明：`>` 写的结论/警告仍能靠竖条定位，但不引入蓝色。
                lineColor = textPrimary.copy(alpha = 0.45f),
                textColor = textMuted,
            ),
            // 分割线：上下各留 10dp，作为长回复里的"章节换气"，比纯空行更明确。
            thematicBreak = MarkdownStyling.ThematicBreak.create(
                padding = PaddingValues(vertical = 10.dp),
                lineWidth = 1.dp,
                lineColor = borderColor,
            ),
            code = MarkdownStyling.Code.create(
                fenced = MarkdownStyling.Code.Fenced.create(
                    textStyle = codeTextStyle,
                    padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    shape = RoundedCornerShape(8.dp),
                    background = codeBlockBackground,
                    borderWidth = 1.dp,
                    borderColor = codeBlockBorder,
                    fillWidth = true,
                    scrollsHorizontally = true,
                    // 语言标识贴左上角，像 IDE 内嵌代码块那样小字提示，而不是丢掉。
                    infoTextStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = textMuted,
                    ),
                    infoPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    infoPosition = MarkdownStyling.Code.Fenced.InfoPosition.TopStart,
                ),
                indented = MarkdownStyling.Code.Indented.create(
                    textStyle = codeTextStyle,
                    shape = RoundedCornerShape(8.dp),
                    background = codeBlockBackground,
                    borderWidth = 1.dp,
                    borderColor = codeBlockBorder,
                    fillWidth = true,
                    scrollsHorizontally = true,
                ),
            ),
            list = MarkdownStyling.List.create(
                // 列表项的正文样式必须显式指定：不传会落到桥接主题默认值（IDE UI 字体），
                // 和正文不是同一款字体，字重回退时也更难看出加粗。
                baseTextStyle = bodyTextStyle,
                ordered = MarkdownStyling.List.Ordered.create(
                    // 序号用正文色 + Medium，避免和正文一样灰、失去层级；字面与正文完全一致。
                    numberStyle = bodyTextStyle.copy(
                        fontWeight = FontWeight.Medium,
                        color = textPrimary,
                    ),
                    numberContentGap = 8.dp,
                    numberMinWidth = 20.dp,
                    // 条目间距放宽到 4dp：长列表（文件/改动/验证各一行）靠间距分组，读起来不粘连。
                    itemVerticalSpacing = 4.dp,
                    itemVerticalSpacingTight = 2.dp,
                    padding = PaddingValues(start = 4.dp),
                ),
                unordered = MarkdownStyling.List.Unordered.create(
                    // 用与正文同字号、同行高的 “•”：圆点自身的字面设计就在首行中线附近，
                    // 指标一致后才会和文字垂直居中对齐（之前 10sp + 20sp 行高会让圆点偏高）。
                    bullet = '•',
                    // 圆点用正文色的弱一档：列表仍有层级节奏，同时保持整篇单色。
                    bulletStyle = bodyTextStyle.copy(color = textPrimary.copy(alpha = 0.7f)),
                    bulletContentGap = 9.dp,
                    itemVerticalSpacing = 4.dp,
                    itemVerticalSpacingTight = 2.dp,
                    padding = PaddingValues(start = 4.dp),
                ),
            ),
        )
    }

    val component: JComponent = JewelComposePanel {
        // Jewel 的 Markdown 组件要求上层提供 MarkdownStyling（桥接 IDE 主题），
        // 不提供会在首帧渲染时抛 "No MarkdownStyling defined"。
        val styling = remember { buildMarkdownStyling() }
        // 只换行内渲染器：让行内代码带左右内边距，其余块级/行内行为保持默认。
        val blockRenderer = remember(styling) {
            MarkdownBlockRenderer.create(styling, emptyList(), InlineCodeChipRenderer())
        }
        ProvideMarkdownStyling(project, styling, markdownBlockRenderer = blockRenderer) {
            ChatScreen(this@ChatComposePanel, model)
        }
    }

    fun newSession() = model.newSession()

    /**
     * 编辑器右键菜单入口：把选中的代码交给当前会话。
     *
     * @param snippet 点击菜单瞬间抓到的选区快照；发送时优先于实时采集的编辑器选区。
     * @param prompt 非空时直接发送这条提问；为空时只把文件引用放进输入框，等用户补充问题。
     * @param editMode true 表示切到 Craft 模式（允许改代码）。
     */
    fun submitSelection(snippet: CodeSelection, prompt: String?, editMode: Boolean) =
        model.submitSelection(snippet, prompt, editMode)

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
 * 引用块尾部的行范围后缀，例如 `@A.kt#L12-L30`（单行 `#L12`）。
 *
 * 用 `#L` 不用 `:12`：冒号在 Windows 路径里合法，而行号只可能出现在末尾，
 * 剥掉后缀时不会误伤路径。
 */
private val MENTION_RANGE_SUFFIX = Regex("#L\\d+(?:-L\\d+)?")

/** 去掉引用尾部的行范围（`A.kt#L12-L30` → `A.kt`）；解析文件前必须剥掉，否则会被当成文件名。 */
private fun stripMentionRange(raw: String): String {
    val match = MENTION_RANGE_SUFFIX.find(raw) ?: return raw
    return if (match.range.last == raw.lastIndex) raw.removeRange(match.range) else raw
}

/** 行范围后缀：没有行号时不写；单行只写一个行号。 */
private fun lineRangeSuffix(startLine: Int, endLine: Int): String {
    if (startLine <= 0) return ""
    return if (endLine > startLine) "#L$startLine-L$endLine" else "#L$startLine"
}

/**
 * 解析用户显式 @ 引用的文件/目录，返回相对 cwd 的路径。
 *
 * 输入框里展示的是 `@文件名`（不带目录），所以解析顺序是：
 * 1. [resolved]：用户刚从列表里选中过的文件名 → 真实路径，同名文件时也精确；
 * 2. 按路径解析：兼容手输的 `@相对路径` / `@绝对路径`；
 * 3. 按文件名回退：同名候选里取最近使用、再按路径序的第一个。
 * 都解析不到就忽略，避免模型去拼一个不存在的目标。
 */
private fun mentionedPaths(
    project: Project,
    text: String,
    resolved: Map<String, String> = emptyMap(),
): List<String> {
    val base = project.basePath ?: return emptyList()
    val basePath = File(base).toPath()
    return MENTION_PATTERN.findAll(text)
        .map { it.groupValues[1].trimEnd(',', ';', '。', '，', '）', ')', '、') }
        // 行范围只是展示用的后缀，解析文件前先剥掉。
        .map { stripMentionRange(it) }
        .filter { it.isNotBlank() }
        .mapNotNull { raw ->
            // 记录过路径的文件也要确认还在：删除/重命名后按「不存在」处理，避免发给模型一个空目标。
            resolved[raw]?.takeIf { File(base, it).exists() }?.let { return@mapNotNull it }
            val file = File(raw).let { if (it.isAbsolute) it else File(base, raw) }
            if (file.exists()) {
                return@mapNotNull runCatching { basePath.relativize(file.toPath()).toString() }
                    .getOrNull()?.ifBlank { raw } ?: raw
            }
            // 只写了文件名：在工程索引里找同名文件，最近使用优先。
            MentionIndex.resolveByName(project, raw)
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

    /**
     * 待确认的文件变更（输入框上方的汇总卡片），按绝对路径合并。
     * 保留/撤销后从这里移除，消息流里的工具条目不受影响。
     */
    val pendingChanges = mutableStateListOf<FileChangeUi>()
}

/** 消息流里的一个可视条目。工具/思考条目自带折叠状态。 */
private sealed interface UiItem {
    /** 所属 ReAct 轮次（1-based）；0 表示与具体轮次无关（用户提问、最终返回）。 */
    val round: Int get() = 0

    /**
     * 发送时快照下来的引用文件名（与输入框文件块同源）。
     *
     * 发送后 mentionResolution 会被清空（下一轮输入框不能再残留高亮），
     * 气泡只能靠这份快照把 `@Foo.kt#L12-L30` 还原成文件块；历史会话没有快照，按形状识别。
     */
    class User(
        val text: String,
        val images: List<String> = emptyList(),
        val mentions: List<String> = emptyList(),
    ) : UiItem {
        /** 本轮实际注入的 turn_context；历史会话恢复的消息没有该信息，因此可空。 */
        var context by mutableStateOf<String?>(null)

        /** 是否展开查看本轮上下文；仅影响渲染。 */
        var contextExpanded by mutableStateOf(false)

        /**
         * 本轮过程内容（思考 / 过程说明 / 工具调用）是否展开。
         *
         * 默认 false：一轮结束后过程内容整体收起，只留一行摘要。
         * 状态挂在提问上而不是折叠组件里——LazyColumn 会回收离屏条目，组件内状态会丢；
         * 历史会话恢复时新建 User，也天然回到收起状态。
         */
        var processExpanded by mutableStateOf(false)

        /** 从历史提问列表跳转过来时的短暂高亮，用于定位反馈。 */
        var highlighted by mutableStateOf(false)

        /**
         * 本轮归档的变更清单是否展开。
         *
         * 与 [processExpanded] 同理挂在提问上：LazyColumn 会回收离屏条目，
         * 组件内状态会丢，历史恢复时新建 User 也天然回到折叠态。
         */
        var roundChangesExpanded by mutableStateOf(false)
    }

    class Assistant(text: String, override val round: Int = 0) : UiItem {
        // 流式更新必须走 Compose 状态，否则文本变了界面不刷新。
        var text by mutableStateOf(text)
        /** 输出 token；服务端没返回 usage 时按字符数估算。 */
        var tokens by mutableStateOf(0)
        var seconds by mutableStateOf(0.0)

        /** 本轮的输入 token；服务端没有 usage 时是估算值。 */
        var promptTokens by mutableStateOf(0)
        /** 服务端返回的完整用量快照；null 表示网关没有返回 usage。 */
        var usage by mutableStateOf<LlmUsage?>(null)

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
    /** 产生该变更的工具名，用于汇总卡片上的图标。 */
    val toolName: String = "",
    /** 绝对路径：撤销时要落盘还原，不能依赖展示用的相对路径。 */
    val absolutePath: String = "",
) {
    val fileName: String get() = path.substringAfterLast('/').ifBlank { path }
    val kindLabel: String get() = "（${kind.label}）"

    /**
     * 是否有可用于左右对照的全文。
     *
     * 内存里的实时变更至少有一侧（删除只有旧内容）；从磁盘恢复的历史记录只存了 diff 文本，
     * 此时为 false，查看变更要退化为内嵌预览。
     */
    val hasFullText: Boolean get() = oldText != null || newText != null
}

/** 变更摘要 → 落盘结构：只带展示所需字段，前后全文不落盘（会话文件才不会成倍长大）。 */
private fun FileChangeUi.toStoredChange(): StoredFileChange = StoredFileChange(
    path = path,
    kind = kind.name,
    added = added,
    removed = removed,
    diff = diff,
    toolName = toolName,
    absolutePath = absolutePath,
)

/**
 * 落盘结构 → 变更摘要；早期写下的记录没有该字段（空列表），这里不会走到。
 * 前后全文一律为空，[FileChangeUi.hasFullText] 因此为 false，查看变更走内嵌预览。
 */
private fun StoredFileChange.toUi(): FileChangeUi? {
    if (path.isBlank()) return null
    // 历史会话里可能存着旧版本写下的探针记录：恢复时一并丢掉，不再出现在变更列表。
    if (isThrowawayProbe(absolutePath.ifBlank { path })) return null
    return FileChangeUi(
        path = path,
        // 枚举名对不上时当作「修改」，至少不丢路径与统计。
        kind = FileChangeKind.entries.firstOrNull { it.name == kind } ?: FileChangeKind.MODIFY,
        added = added,
        removed = removed,
        diff = diff,
        oldText = null,
        newText = null,
        toolName = toolName,
        absolutePath = absolutePath.ifBlank { path },
    )
}

/** 对话进行中的阶段；只用于底部状态提示的文案与显隐。 */
private enum class AgentPhase(val label: String) {
    WaitingModel("等待模型响应..."),
    RunningTool("工具执行中..."),
}

private class ChatModel(val project: Project) {

    // 服务本身实现了 ChatSessionStore，直接当仓库用。
    private val store: ChatSessionStore = ChatSessionStoreService.getInstance(project)

    val sessions = mutableStateListOf<UiSession>()
    var activeIndex by mutableStateOf(0)
    /** 输入框内容（含光标/选区）：删除文件块时要按光标位置判断是否整块移除。 */
    var input by mutableStateOf(TextFieldValue(""))
    /** 输入框的纯文本，供发送/润色/占位符判断使用。 */
    val inputText: String get() = input.text
    var sending by mutableStateOf(false)

    /**
     * 待发送的图片（data URL）。
     *
     * 只放内存：base64 落盘能把一个会话文件撑到几十 MB，
     * 且重启后旧截图对模型已无意义（需要时重新贴/重新 read_image）。
     */
    val attachedImages = mutableStateListOf<String>()

    fun attachImage(dataUrl: String) {
        if (attachedImages.size >= MAX_ATTACHED_IMAGES) {
            notify("一条消息最多附 $MAX_ATTACHED_IMAGES 张图片")
            return
        }
        if (dataUrl !in attachedImages) attachedImages += dataUrl
    }

    fun removeImage(dataUrl: String) {
        attachedImages.remove(dataUrl)
    }

    /** 文件选择器添加图片：缩放与编码统一走 [ImageSupport]，与 read_image 同一套规则。 */
    fun pickImages() {
        val chooser = JFileChooser().apply {
            isMultiSelectionEnabled = true
            dialogTitle = "选择图片"
            fileFilter = FileNameExtensionFilter("图片 (png, jpg, gif, webp)", "png", "jpg", "jpeg", "gif", "webp")
        }
        if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return
        chooser.selectedFiles.forEach { file ->
            val dataUrl = runCatching { ImageSupport.toDataUrl(file.readBytes()) }.getOrNull()
            if (dataUrl == null) notify("无法读取图片：${file.name}（格式不支持或已损坏）") else attachImage(dataUrl)
        }
    }

    /**
     * 粘贴：剪贴板里是图片（截图）时接管，返回 true。
     * 文字粘贴返回 false，交回输入框默认处理。
     */
    fun pasteImageFromClipboard(): Boolean {
        val image = runCatching {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            if (!clipboard.isDataFlavorAvailable(DataFlavor.imageFlavor)) return false
            clipboard.getData(DataFlavor.imageFlavor) as? java.awt.Image
        }.getOrNull() ?: return false
        val buffered = ImageSupport.fromAwtImage(image) ?: return false
        attachImage(ImageSupport.toDataUrl(buffered))
        return true
    }

    /**
     * 右键菜单带入、尚未消费的代码选区；随下一次发送全部写进 turn_context 后清空。
     * 连续点「添加到对话」会往这里累计（同一文件同一区间只保留一份）。
     */
    private val pendingSelections = ArrayList<CodeSelection>()

    /** 递增后由输入区把焦点交还输入框（右键菜单「添加到对话 / 编辑」用）。 */
    var inputFocusTick by mutableStateOf(0)
        private set

    /**
     * 当前对话走到哪一步：等待模型 / 执行工具。
     * null 表示没有进行中的对话，消息列表底部的状态提示随之隐藏。
     */
    var agentPhase by mutableStateOf<AgentPhase?>(null)
        private set

    /** 正在运行的会话 id；切换标签页后据此判断状态提示该不该显示。 */
    val runningSessionId: String? get() = sendingSessionId

    /** 提示词润色请求进行中（按钮显示转圈、禁止重复触发）。 */
    var polishing by mutableStateOf(false)

    /** 每次发送消息后自增，用于把消息列表强制滚到底部。 */
    var scrollToBottomTick by mutableStateOf(0)

    /**
     * 每个会话最近一次的上下文用量（key = 会话 id）。
     *
     * 按会话存而不是全局存一份：切换标签页后显示的是那个会话自己的量，
     * 不必为了看数字重建 system prompt 重算。只存在于内存，重启后等下一次发送才有值——
     * 历史消息的 system 开销没法凭空估出来。
     */
    private val usageBySession = mutableStateMapOf<String, ContextUsage>()

    /** 当前会话的上下文用量；本次进程还没发过请求时为 null（输入区不显示用量）。 */
    val contextUsage: ContextUsage? get() = usageBySession[activeSession.id]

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
     * 输入框里 `@文件名` → 真实相对路径。
     * 输入框只展示文件名，发送时需要靠这张表还原成路径；同名文件以最近一次插入的为准。
     */
    private val mentionResolution = HashMap<String, String>()

    /**
     * 已通过文件选择器插入的文件名，输入框据此把它们渲染成「文件块」。
     * 只认这些名字：用户手敲出来的普通文字永远不会被并进文件块。
     */
    val mentionNames: List<String> get() = mentionResolution.keys.toList()

    /** 当前运行模式：Craft（可改代码）/ Chat（只对话），同时作为 turn_context 的 Mode 字段。 */
    var mode by mutableStateOf("Craft")

    private var indicator: ProgressIndicator? = null
    /**
     * 正在生成的会话 id（null = 空闲）。
     *
     * 必须是 Compose 状态：消息列表据此判断「这一轮是否还在流式」，
     * 从而决定过程内容是保持展开还是收起。普通字段变化不触发重组，
     * 收起时机会被拖到下一次无关重绘，看起来就是「没有自动折叠」。
     */
    private var sendingSessionId by mutableStateOf<String?>(null)

    /** 已经请求过自动标题的会话 id：每个标签页最多自动生成一次，避免多轮重复请求。 */
    private val autoTitleRequested = HashSet<String>()

    private companion object {
        /** 一条消息最多附几张图：再多既贵又没必要，批量看多图请用 read_image。 */
        const val MAX_ATTACHED_IMAGES = 4
    }

    /** 正在进行中的标题请求（自动 + 手动共用），防止同一会话并发请求。 */
    private val titleRequestInFlight = HashSet<String>()

    init {
        val metas = store.listSessions()
        metas.forEach { meta ->
            val session = UiSession(meta.id)
            session.title = meta.title
            restore(session, store.loadMessages(meta.id))
            sessions += session
        }
        if (sessions.isEmpty()) {
            val meta = store.createSession(ChatSessionStore.DEFAULT_TITLE)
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
                        // 恢复落盘的变更摘要：历史轮次的折叠块与 Diff 都靠它重建。
                        it.changes = item.changes.mapNotNull { change -> change.toUi() }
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
        val meta = store.createSession(ChatSessionStore.DEFAULT_TITLE)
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
        // 用量数据跟着会话走：会话没了，数字也得一起清掉，否则重建同 id 会话会显示旧值。
        usageBySession.remove(session.id)
        sessions.removeAt(index)
        if (sessions.isEmpty()) {
            val meta = store.createSession(ChatSessionStore.DEFAULT_TITLE)
            sessions += UiSession(meta.id).also { it.title = meta.title }
        }
        activeIndex = activeIndex.coerceAtMost(sessions.lastIndex)
        store.setActiveSessionId(activeSession.id)
    }

    fun stop() {
        indicator?.cancel()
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

    // -----------------------------------------------------------------------
    // 文件变更汇总卡片（输入框上方）
    // -----------------------------------------------------------------------

    /**
     * 保留：文件维持改动后的状态，卡片收起，对应的 Diff 标签页一并关掉。
     *
     * 保留从不碰文件内容——这里只清列表、关标签页；写回旧内容只发生在 [applyRevert]。
     */
    fun keepAllChanges() {
        val changes = activeSession.pendingChanges.toList()
        activeSession.pendingChanges.clear()
        changes.forEach {
            closeFileDiff(project, it)
            syncEditorWithDisk(it)
        }
    }

    /**
     * 保留单个文件：文件保持改动后的内容，不再需要确认。
     *
     * 同时关闭「查看变更」打开的 Diff 标签页——保留意味着这处对比已经处理完，
     * 留在编辑器里既占位置，也容易让人误以为还有改动待确认。
     * 这里不写任何文件内容。
     */
    fun keepChange(change: FileChangeUi) {
        activeSession.pendingChanges.removeAll { it.absolutePath == change.absolutePath }
        closeFileDiff(project, change)
        syncEditorWithDisk(change)
    }

    /**
     * 让编辑器显示「保留的版本」。
     *
     * 文件内容本来就是工具写入后的新内容（在磁盘上），这里只刷新 VFS、并让未修改的文档重新加载，
     * 避免 Diff 标签页关掉后编辑器仍停留在改动前的旧副本，看起来像文件被还原了。
     * 有未保存修改的文档一律不动（那是用户自己的编辑）。
     */
    private fun syncEditorWithDisk(change: FileChangeUi) {
        val path = change.absolutePath.ifBlank { change.path }
        refreshVfs(path)
        val virtualFile = LocalFileSystem.getInstance()
            .findFileByPath(path.replace(File.separatorChar, '/')) ?: return
        val manager = FileDocumentManager.getInstance()
        val document = manager.getDocument(virtualFile) ?: return
        val diskText = runCatching { File(path).readText() }.getOrNull() ?: return
        if (document.text == diskText || manager.isDocumentUnsaved(document)) return
        runCatching { manager.reloadFromDisk(document) }
    }

    /** 撤销全部：把所有文件还原成本次会话改动前的内容，新建的文件直接删除。 */
    fun revertAllChanges() {
        val changes = activeSession.pendingChanges.toList()
        if (changes.isEmpty()) return
        val message = buildString {
            append("将 ${changes.size} 个文件还原到本次会话修改前的状态？")
            if (changes.any { it.oldText == null }) append("\n新建的文件会被删除。")
        }
        val confirmed = Messages.showYesNoDialog(project, message, "撤销文件变更", Messages.getWarningIcon()) == Messages.YES
        if (confirmed) applyRevert(changes)
    }

    /** 撤销单个文件。 */
    fun revertChange(change: FileChangeUi) {
        applyRevert(listOf(change))
    }

    /** 「查看变更」：逐个文件打开 IDE 原生的左右对照 Diff。 */
    fun showAllDiffs() {
        activeSession.pendingChanges.toList().forEach { openFileDiff(project, it) }
    }

    fun showDiff(change: FileChangeUi) = openFileDiff(project, change)

    /** 落盘还原；写文件包在 WriteCommandAction 里，IDE 的本地历史才能把它记成一次可再撤销的改动。 */
    private fun applyRevert(changes: List<FileChangeUi>) {
        var reverted = 0
        var failed = 0
        WriteCommandAction.runWriteCommandAction(project) {
            changes.forEach { change ->
                if (revertFile(change)) reverted++ else failed++
            }
        }
        val paths = changes.map { it.absolutePath }.toSet()
        activeSession.pendingChanges.removeAll { it.absolutePath in paths }
        // 撤销后这处对比已经失效（文件已回到改动前），连同「查看变更」打开的 Diff 标签页一起关掉。
        // 注意放在 WriteCommandAction 之外：关闭编辑器不需要（也不应该）在写动作里做。
        changes.forEach { closeFileDiff(project, it) }
        when {
            reverted == 0 && failed == 0 -> Unit
            failed > 0 -> notify("已撤销 $reverted 个文件，$failed 个失败")
            else -> notify("已撤销 $reverted 个文件")
        }
    }

    private fun revertFile(change: FileChangeUi): Boolean {
        val path = change.absolutePath.ifBlank { change.path }
        val file = File(path)
        val done = runCatching {
            val oldText = change.oldText
            if (oldText == null) {
                // 会话内新建的文件：撤销即删除。
                !file.exists() || file.delete()
            } else {
                file.parentFile?.mkdirs()
                file.writeText(oldText)
                true
            }
        }.getOrDefault(false)
        if (done) refreshVfs(path)
        return done
    }

    private fun refreshVfs(path: String) {
        val local = LocalFileSystem.getInstance()
        val portable = path.replace(File.separatorChar, '/')
        // 父目录一并刷新：新建/删除的文件要靠刷新父目录才能同步到 VFS。
        File(path).absoluteFile.parent?.let { local.refreshAndFindFileByPath(it.replace(File.separatorChar, '/')) }
        local.refreshAndFindFileByPath(portable)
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

    /**
     * 把选中的文件以 `@文件名` 追加到输入框末尾（只显示名字，不显示目录），
     * 真实路径记进 [mentionResolution]，发送时再还原成相对路径供 turn_context 使用。
     *
     * 带选区时把行范围拼在引用块尾部（`@A.kt#L12-L30`）：用户能一眼看出引用的是哪几行，
     * 模型侧仍然靠 turn_context 里的 Selected Code 拿到原文。
     */
    fun insertMention(path: String, startLine: Int = 0, endLine: Int = 0) {
        val text = input.text
        val prefix = if (text.isNotEmpty() && !text.last().isWhitespace()) " " else ""
        val fileName = path.substringAfterLast('/').ifBlank { path }
        mentionResolution[fileName] = path
        // 光标停在块尾的空格之后：接着输入的文字落在块外，不会继承文件块的样式。
        val inserted = text + prefix + "@" + fileName + lineRangeSuffix(startLine, endLine) + " "
        input = TextFieldValue(inserted, TextRange(inserted.length))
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
        val draft = inputText.trim()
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
                            inputText.trim() != draft -> notify("输入已修改，本次润色结果已丢弃")
                            else -> input = TextFieldValue(polished, TextRange(polished.length))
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

    /**
     * 首次提问后为当前标签页自动生成标题（不超过 15 字）。
     *
     * 只针对「标题仍是默认值 + 本会话只有一条用户消息」的情况，并且每个会话只请求一次。
     * 请求走独立后台线程、不占用 [sending]；失败或缺 API Key 时静默保留默认标题，
     * 不影响正在进行的对话。结果回来时若标题已被改动（用户手动切换会话等），不再覆盖。
     */
    private fun generateSessionTitle(session: UiSession, firstUserText: String) {
        requestSessionTitle(session, firstUserText, manual = false)
    }

    // -----------------------------------------------------------------------
    // 标签页标题：手动重命名 / 重新生成
    // -----------------------------------------------------------------------

    /** 双击标签页或右键菜单「重命名…」：弹输入框，确认后同时更新界面与持久化。 */
    fun promptRenameSession(index: Int) {
        val session = sessions.getOrNull(index) ?: return
        val input = Messages.showInputDialog(
            project,
            "标签页名称（留空或取消则不修改）",
            "重命名标签页",
            Messages.getInformationIcon(),
            session.title,
            null,
        )?.trim().orEmpty()
        if (input.isEmpty()) return
        renameSessionTitle(session, input)
    }

    /** 右键菜单「重新生成标题」：拿本会话的第一条提问再请求一次模型。 */
    fun regenerateSessionTitle(index: Int) {
        val session = sessions.getOrNull(index) ?: return
        val firstText = session.items.filterIsInstance<UiItem.User>().firstOrNull()?.text
        if (firstText.isNullOrBlank()) {
            notify("这个标签页还没有提问记录，先发一条消息再生成标题")
            return
        }
        requestSessionTitle(session, firstText, manual = true)
    }

    /** 标题写回：先更新界面（立即生效），再持久化；持久化失败时提示但不回滚界面。 */
    private fun renameSessionTitle(session: UiSession, title: String) {
        val newTitle = title.trim()
        if (newTitle.isEmpty() || newTitle == session.title) return
        session.title = newTitle
        runCatching { store.renameSession(session.id, newTitle) }
            .onFailure { notify("标题保存失败：${it.message ?: it.javaClass.simpleName}") }
    }

    /**
     * 请求模型生成标题。
     *
     * @param manual true = 用户主动触发（右键「重新生成标题」）：不做「必须是默认标题/首轮」的限制，
     *   失败时给出提示；false = 首轮自动触发：条件不满足或失败时静默返回。
     */
    private fun requestSessionTitle(session: UiSession, firstUserText: String, manual: Boolean) {
        if (!manual) {
            if (session.title != ChatSessionStore.DEFAULT_TITLE) return
            if (session.items.count { it is UiItem.User } != 1) return
            if (!autoTitleRequested.add(session.id)) return
        }
        // 同一会话同一时间只允许一个标题请求，避免连点/自动与手动撞车。
        if (!titleRequestInFlight.add(session.id)) return
        val profile = LlmSettings.getInstance().settings.getActiveModel()
        if (profile.apiKey.isBlank()) {
            titleRequestInFlight.remove(session.id)
            if (manual) notify("请先在设置中配置模型 API Key")
            return
        }
        ApplicationManager.getApplication().executeOnPooledThread {
            val title = runCatching {
                val client = OpenAiLlmClient(
                    LlmConfig(
                        baseUrl = profile.baseUrl,
                        apiKey = profile.apiKey,
                        model = profile.name,
                        temperature = TITLE_TEMPERATURE,
                    ),
                )
                cleanSessionTitle(
                    client.chat(
                        listOf(
                            Message.system(TITLE_SYSTEM_PROMPT),
                            Message.user(firstUserText.take(TITLE_INPUT_CHARS)),
                        ),
                    ).content,
                )
            }.getOrNull()
            uiLater {
                titleRequestInFlight.remove(session.id)
                val target = sessions.firstOrNull { it.id == session.id }
                when {
                    target == null -> Unit
                    title.isNullOrBlank() ->
                        if (manual) notify("标题生成失败：模型没有返回可用内容")
                    // 自动触发时，期间标题被改过（用户重命名）就放弃本次结果。
                    !manual && target.title != ChatSessionStore.DEFAULT_TITLE -> Unit
                    else -> renameSessionTitle(target, title)
                }
            }
        }
    }

    /**
     * 编辑器右键菜单入口。
     *
     * 只把「要做什么」写进提问，代码由 turn_context 的 Selected Code 承载：
     * 气泡保持简短，模型仍能同时看到文件路径与行号。
     */
    fun submitSelection(snippet: CodeSelection, prompt: String?, editMode: Boolean) {
        if (sending) {
            notify("正在生成回复，请稍后再试")
            return
        }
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
        if (editMode) mode = "Craft"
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
    private fun editorSnapshotWith(live: TurnContextBuilder.EditorSnapshot?): TurnContextBuilder.EditorSnapshot? {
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

    fun send() {
        val text = inputText.trim()
        // 只贴图不写字也是合法提问（「这个界面哪里不对」）。
        val images = attachedImages.toList()
        if ((text.isEmpty() && images.isEmpty()) || sending) return
        val settings = LlmSettings.getInstance().settings
        val profile = settings.getActiveModel()
        if (profile.apiKey.isBlank()) {
            notify("请先在设置中配置模型 API Key")
            return
        }

        val session = activeSession
        // 新一轮开始：上一轮留在输入框上方的变更卡片到此为止（该轮的变更已在消息流里
        // 归档成折叠块），清空待确认列表后重新累积本轮的变更。
        session.pendingChanges.clear()
        val view = addRound(session, text, images)
        input = TextFieldValue("")
        // 图片已随本轮消息发出：清空待发送列表，避免下一轮重复带上同一张图。
        attachedImages.clear()
        sending = true
        sendingSessionId = session.id
        // 刚发出请求，立刻进入「等待模型响应」；后续由事件流切换。
        agentPhase = AgentPhase.WaitingModel
        // 发送后强制把列表滚到底部，保证刚发出的提问与流式回答可见。
        scrollToBottomTick++
        // 首次提问后异步生成标签页标题；独立请求，不阻塞本轮回答。
        if (text.isNotBlank()) generateSessionTitle(session, text)

        val agent = AgentPoolService.getInstance(project)
            .agent(settings, readOnly = mode.equals("Chat", ignoreCase = true))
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
        // 这里只快照名字表，真正的解析放到下面 Task 的后台线程。
        val mentionResolutionSnapshot = HashMap(mentionResolution)
        // 输入框已清空，引用块随之消失；名字表同步清掉，避免下一次输入被误认成文件块。
        mentionResolution.clear()
        // 只用它的「当前文件 / 选区 / 诊断」：mentionedFiles 既不参与采集，也不进这份快照，
        // 不能为了填这个字段提前在 EDT 上解析引用。
        val liveSnapshot = TurnContextBuilder.captureEditor(
            project,
            TurnContextBuilder.Options(mode = ConversationContextBuilder.normalizeMode(mode)),
        )
        // 右键菜单带来的选区优先于实时采集：用户点进输入框后编辑器选区已经消失，
        // 只有点击菜单那一刻的快照还留着这段代码；多段引用会全部带上。
        val editorSnapshot = editorSnapshotWith(liveSnapshot)
        pendingSelections.clear()

        ProgressManager.getInstance().run(object : Task.Backgroundable(project, "Praxis", true) {
            override fun run(indicator: ProgressIndicator) {
                this@ChatModel.indicator = indicator
                // 后台解析 @ 引用：只有这里可以安全地遍历工程索引（EDT 上会报 SlowOperations）。
                val mentionPaths = mentionedPaths(project, text, mentionResolutionSnapshot)
                val processRecords = mutableListOf<StoredMessage>()
                val roundThinking = StringBuilder()
                val roundContent = StringBuilder()
                val pendingTools = mutableMapOf<String, Pair<String, String>>()
                var round = 1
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
                var finalMessages: List<Message> = emptyList()
                var finalSteps = 0
                var finalReason: String? = null
                try {
                    // 完整上下文：静态 system + 摘要 + 未摘要历史 + 本轮 user（头部带 turn_context）。
                    val assembled = ConversationContextBuilder.assemble(
                        project = project,
                        userInput = text,
                        history = history,
                        // 摘要单独存文件：每个会话一份、可覆写，重启后拼回同一份上下文。
                        summary = store.readSummary(session.id),
                        mode = mode,
                        mentionedFiles = mentionPaths,
                        editorSnapshot = editorSnapshot,
                        inputNote = inputNote,
                        images = images,
                    )
                    // 请求里用的是带快照的用户消息，历史与落库也用同一条，prefix 才能保持稳定。
                    session.messages += assembled.userMessage
                    runCatching { store.appendMessages(session.id, listOf(assembled.userMessage.toStored())) }
                    if (assembled.turnContext.isNotBlank()) {
                        uiLater { view.user.context = assembled.turnContext }
                    }
                    // 请求发出前先算一遍完整上下文：服务端用量要等响应才有，
                    // 而界面在等待期间就该显示「这一轮要发出去多少」。
                    val modelName = profile.name
                    val budgetTokens = (settings.contextLength - settings.reserveForAnswer).coerceAtLeast(1)
                    val encodingLabel = TokenCounter.encodingLabelFor(modelName)
                    // tools 声明每个请求都发：只算 messages 会低估几千 token，用量会显示偏小。
                    val toolSchemaTokens = agent.toolSchemaTokens()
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
                                    round = event.round
                                    roundThinking.setLength(0)
                                    roundContent.setLength(0)
                                    // 新一轮从空白开始：保证本轮内容追加在上一轮工具调用之后。
                                    view.thinking = null
                                    view.text = null
                                    uiLater { agentPhase = AgentPhase.WaitingModel }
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
                                            }
                                        }
                                    }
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

                                is AgentStreamEvent.HistorySummarized -> {
                                    // 摘要只留一份：整段覆写该会话的摘要文件。
                                    // 历史文件仍是只追加的，重启后靠 anchor 跳过已被摘要的前缀（见 cutIndex）。
                                    runCatching {
                                        store.writeSummary(
                                            session.id,
                                            SessionSummary(summary = event.summary, anchor = event.anchor),
                                        )
                                    }
                                }

                                is AgentStreamEvent.ToolCallStarted -> {
                                    uiLater { agentPhase = AgentPhase.RunningTool }
                                    val key = event.callId.ifBlank { "${event.name}#$round" }
                                    pendingTools[key] = event.name to event.arguments
                                    val tool = UiItem.Tool(event.name, event.arguments, round)
                                    // 写文件类工具：执行前先记下旧内容，执行后才能算 +/- 与 diff。
                                    tool.pendingFiles = writableFiles(project, event.name, event.arguments)
                                    uiTools[key] = tool
                                    uiLater { session.items += tool }
                                }

                                is AgentStreamEvent.ToolExecuted -> {
                                    // 工具跑完就回到等待模型：下一轮要么继续调工具，要么给最终回答。
                                    uiLater { agentPhase = AgentPhase.WaitingModel }
                                    // 键必须与 ToolCallStarted 写入时完全一致：callId 为空时用的是合成键，
                                    // 否则正常完成的工具会残留在 pendingTools 里，catch 分支再补一条「未执行完成」。
                                    pendingTools.remove(event.callId.ifBlank { "${event.name}#$round" })
                                    // 按 callId 取回对应的卡片：并行执行时事件顺序与创建顺序不同，
                                    // 不能用单个「最近一个工具」指针。
                                    val target = uiTools.remove(event.callId.ifBlank { "${event.name}#$round" })
                                    // 在后台算好 diff，避免 EDT 上读文件；结果同时挂在工具卡片和落库记录上，
                                    // 会话恢复后「本轮变更」折叠块才有内容可回看。
                                    val changes = if (target != null && event.ok) computeFileChanges(project, target) else emptyList()
                                    processRecords += StoredMessage.tool(
                                        name = event.name,
                                        arguments = event.arguments,
                                        result = event.content,
                                        ok = event.ok,
                                        callId = event.callId,
                                        round = round,
                                        changes = changes.map { it.toStoredChange() },
                                    )
                                    uiLater {
                                        target?.result = event.content
                                        target?.ok = event.ok
                                        if (changes.isNotEmpty()) {
                                            target?.changes = changes
                                            // 输入框上方的汇总卡片：同一次会话里的变更按文件合并。
                                            mergeChanges(session.pendingChanges, changes)
                                        }
                                    }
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
                            answerItem.tokens = if (usageSeen) {
                                usageCompletion
                            } else {
                                TokenCounter.count(finalAnswer, modelName)
                            }
                            // 网关不返回 usage 时退化为本地 tiktoken 估算，卡片会标注「估算值」。
                            answerItem.promptTokens = if (usageSeen) usagePrompt else requestEstimate
                            answerItem.usage = if (usageSeen) {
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
                            answerItem.seconds = (System.currentTimeMillis() - view.startAt) / 1000.0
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
                        }
                        // 用落定后的上下文刷新估算：它才反映「下一轮还剩多少空间」。
                        if (settledEstimate > 0) {
                            usageBySession[session.id]?.let { current ->
                                usageBySession[session.id] = current.copy(estimatedTokens = settledEstimate)
                            }
                        }
                    }
                    // agent 补出的图片说明不落盘：图片本身不存，留下文字会让恢复后的历史
                    // 出现「指向不存在图片」的用户消息（详见 HumanMessage.synthetic）。
                    // 本轮 user 消息在发送时已经单独写过一次，这里只补它之后的消息，
                    // 否则重启后会把同一句话读成两轮提问。
                    store.appendMessages(
                        session.id,
                        processRecords + newMessages
                            .filterNot { it === assembled.userMessage }
                            .filterNot { it is HumanMessage && it.synthetic }
                            .map { it.toStored() },
                    )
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
                        // 对话结束（成功/失败/取消）都要移除状态提示。
                        agentPhase = null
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

    private fun addRound(session: UiSession, text: String, images: List<String> = emptyList()): RoundView {
        // 快照引用名单：send() 里随后会清空 mentionResolution，气泡再想高亮就没有依据了。
        val user = UiItem.User(text, images, mentionNames)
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

// 上下文用量的阈值配色：超过 70% 转黄、超过 90% 转红，接近窗口上限时提前预警。
private val contextWarnColor: Color get() = Color(JBColor.namedColor("Chat.composer.contextWarn", JBColor(0xB26A00, 0xE0A458)).rgb)
private val contextDangerColor: Color get() = Color(JBColor.namedColor("Chat.composer.contextDanger", JBColor(0xB3261E, 0xF28B82)).rgb)

// 文件变更卡片配色：新增/修改状态与 diff 的增删行。
private val changeCreateColor: Color get() = Color(JBColor.namedColor("Chat.change.create", JBColor(0x2E7D32, 0x7BD88F)).rgb)
private val changeModifyColor: Color get() = Color(JBColor.namedColor("Chat.change.modify", JBColor(0xB26A00, 0xE0A458)).rgb)
private val diffAddColor: Color get() = Color(JBColor.namedColor("Chat.diff.add", JBColor(0x1B7F3B, 0x6FD08C)).rgb)
private val diffRemoveColor: Color get() = Color(JBColor.namedColor("Chat.diff.remove", JBColor(0xB3261E, 0xF28B82)).rgb)

// 正文 Markdown 配色：代码块/行内代码的底色与描边、链接与引用条。
private val codeBlockBackground: Color get() = Color(JBColor.namedColor("Chat.markdown.code.background", JBColor(0xF7F8FA, 0x2B2D30)).rgb)
private val codeBlockBorder: Color get() = Color(JBColor.namedColor("Chat.markdown.code.border", JBColor(0xE3E5E8, 0x43454A)).rgb)
// 行内代码的底色：比卡片背景深三档的灰。
// 这个色阶是拿来当「分隔」用的，不是当背景用的：12sp 的小字块单靠浅底
// 在白卡上会被读成字体边缘的脏影，深到这里才能一眼看出边界。
private val inlineCodeBackground: Color get() = Color(JBColor.namedColor("Chat.markdown.inlineCode.background", JBColor(0xD2D7DD, 0x4C5158)).rgb)
/** 链接沿用正文色：正文保持单色，靠常驻下划线区分可点击。 */
private val markdownLinkColor: Color get() = textPrimary

/** 行内代码与正文同色，靠深底 + 下边线区分，避免正文里出现第二套颜色。 */
private val markdownInlineCodeColor: Color get() = textPrimary

/**
 * 行内代码左右的内边距：Jewel 只给 SpanStyle，撑不出真正的 padding。
 *
 * 在内容两侧各插一个 quarter-em 空格：底色会跟着一起铺过去，
 * 字形就不会贴到色块边缘——这一点决定了它看起来像「代码块」还是「荧光笔划过」。
 */
private const val INLINE_CODE_PAD = "\u2005"

/**
 * 正文里代码名词（markdown 行内代码）的统一行内样式：等宽 + 字号降一档 + 深底 + 细下框。
 *
 * 最终回复（Jewel Markdown）与过程说明（[processAnnotated]）共用这一份定义：
 * 两处都是正文，代码名词必须长成同一个样子，否则读者会以为它们是两层含义。
 *
 * 为什么用「下划线」当边框：SpanStyle 没有 border，也没有圆角，
 * [TextDecoration.Underline] 是唯一能画出一条紧贴字块的下边线的能力。
 * 它和链接的下划线不冲突：链接没有底色，代码名词有深底。
 */
private val inlineCodeStyle: SpanStyle get() = SpanStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 12.sp,
    color = markdownInlineCodeColor,
    background = inlineCodeBackground,
    textDecoration = TextDecoration.Underline,
)

/**
 * 给 Jewel Markdown 的行内代码补上左右内边距。
 *
 * Jewel 的默认实现是「推入 inlineCode 样式后直接 append 内容」，
 * 底色宽度恰好等于字形宽度，看起来像荧光笔划过而不是代码块；
 * 这里在两侧各加一个 [INLINE_CODE_PAD]，底色跟着延伸，就得到有呼吸感的矩形胶囊。
 * 只改这一个方法：其余行内/块级渲染全部沿用 Jewel 默认实现。
 */
private class InlineCodeChipRenderer : DefaultInlineMarkdownRenderer(emptyList()) {
    override fun AnnotatedString.Builder.renderInlineCode(
        node: InlineMarkdown.Code,
        styling: InlinesStyling,
        enabled: Boolean,
        currentTextStyle: TextStyle,
    ) {
        // 先推父级样式、再推 inlineCode：与 Jewel 的 smartMerge 同序，内层覆盖外层。
        pushStyle(currentTextStyle.toSpanStyle())
        pushStyle(styling.inlineCode)
        append(INLINE_CODE_PAD)
        append(node.content)
        append(INLINE_CODE_PAD)
        pop()
        pop()
    }
}

/**
 * 过程说明的轻量行内渲染：只把反引号包住的代码名词套上 [inlineCodeStyle]。
 *
 * 为什么不用完整的 Markdown 渲染：过程说明是流式增长的中间文本，一旦开启块级渲染
 * （标题/列表/代码块），它的视觉重量就会压过最终回复；这里只做一件事——
 * 把行内代码的反引号去掉并换成胶囊，其余字符原样保留。
 * 三个反引号的代码围栏同样是反引号开头，先整段跳过，免得把代码块误当行内代码吃掉。
 */
private fun processAnnotated(text: String): AnnotatedString = buildAnnotatedString {
    var index = 0
    while (index < text.length) {
        val open = text.indexOf('`', index)
        if (open < 0) {
            append(text.substring(index))
            break
        }
        if (text.startsWith("```", open)) {
            append(text.substring(index, open + 3))
            index = open + 3
            continue
        }
        val close = text.indexOf('`', open + 1)
        if (close <= open + 1) {
            // 未闭合（或空的行内代码）：反引号原样留下，不做猜测。
            append(text.substring(index, open + 1))
            index = open + 1
            continue
        }
        append(text.substring(index, open))
        // 与最终回复共用同一样式，并同样留出左右内边距：两处的胶囊必须一样宽。
        withStyle(inlineCodeStyle) {
            append(INLINE_CODE_PAD)
            append(text.substring(open + 1, close))
            append(INLINE_CODE_PAD)
        }
        index = close + 1
    }
}

/** 小标题（H3）与正文同字号时靠字重建立层级，颜色与正文一致，整篇保持单色。 */
private val markdownHeadingAccentColor: Color get() = textPrimary


/**
 * 聊天正文的字体家族：显式绑定系统 UI 的中文字面。
 *
 * 为什么不能直接用 `FontFamily.Default`：在 macOS 上它由 skiko 解析到系统回退字体，
 * 中文的笔画比浏览器（`-apple-system` → PingFang SC）更粗、字面更宽，观感对不上参考稿。
 * 这里按平台取常见的中文 UI 字面并交给 Compose：
 * macOS → PingFang SC，Windows → 微软雅黑，Linux → Noto Sans CJK / Source Han Sans。
 * 都不可用时才退回 `FontFamily.Default`，保证不会因缺字体而空白。
 */
private val chatTextFontFamily: FontFamily by lazy {
    val available = runCatching {
        GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames.toSet()
    }.getOrDefault(emptySet())
    val preferred = listOf("PingFang SC", "Microsoft YaHei", "Noto Sans CJK SC", "Source Han Sans SC")
        .firstOrNull { it in available }
        ?: return@lazy FontFamily.Default
    runCatching { FontFamily(preferred) }.getOrDefault(FontFamily.Default)
}

// 文件变更汇总卡片：「撤销」按钮底色与行悬停底色。
private val revertButtonColor: Color get() = Color(JBColor.namedColor("Chat.change.revert", JBColor(0x4C4F55, 0x5A5D61)).rgb)
private val rowHoverColor: Color get() = Color(JBColor.namedColor("Chat.change.rowHover", JBColor(0xF2F3F5, 0x393B40)).rgb)

/** 对话内容区左右留白：消息列与底部状态行共用，保证左右边界严格对齐（12dp 卡片边距 + 8dp 内边距）。 */
private val chatContentPadding: Dp = 20.dp

/** 消息列的最大内容宽度：用户气泡、回答正文、工具/变更卡片共用同一列宽，宽屏下左右边界一致。 */
private val chatContentMaxWidth: Dp = 820.dp

@Composable
private fun ChatScreen(panel: ChatComposePanel, model: ChatModel) {
    Column(Modifier.fillMaxSize().background(panelBackground)) {
        SessionTabs(model)
        MessageList(model, Modifier.weight(1f))
        // 对话进行中的状态提示：贴在消息区底部，随阶段实时切换，对话结束即移除。
        // 只对「正在运行的那个会话」显示，切到别的标签页不会串状态。
        val phase = model.agentPhase?.takeIf { model.runningSessionId == model.activeSession.id }
        if (phase != null) {
            AgentStatusRow(phase)
        }
        // 工具调用改过文件时，在输入卡片上方汇总展示。
        FileChangeSummaryCard(model)
        Composer(panel, model)
    }
}

/**
 * 对话进行中的一行状态提示：一个呼吸圆点 + 当前阶段文案。
 * 圆点用弱化的文字色做透明度脉冲，避免整行文字闪烁影响阅读；灰阶脉冲不引入强调色。
 */
@Composable
private fun AgentStatusRow(phase: AgentPhase) {
    val transition = rememberInfiniteTransition(label = "agent-status")
    val alpha by transition.animateFloat(
        initialValue = 0.28f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 720, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "agent-status-alpha",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = chatContentPadding, end = chatContentPadding, top = 2.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(textMuted.copy(alpha = alpha)),
        )
        Spacer(Modifier.width(8.dp))
        BasicText(
            text = phase.label,
            style = TextStyle(fontSize = 11.sp, color = textMuted),
        )
    }
}

@Composable
private fun SessionTabs(model: ChatModel) {
    // 右键菜单指向的标签页下标；-1 表示没有打开。
    var menuIndex by remember { mutableStateOf(-1) }
    // 会话数量变化后下标可能失效，避免菜单挂在不存在的标签上（放在 effect 里，不在组合期写状态）。
    LaunchedEffect(model.sessions.size) {
        if (menuIndex >= model.sessions.size) menuIndex = -1
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 标签多时只让标签区横向滚动：「+」固定在右侧，不会被挤出面板可视区；
        // fill = false 让标签少时保持左对齐紧跟内容，而不是把「+」推到最右边。
        Row(
            Modifier
                .weight(1f, fill = false)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            model.sessions.forEachIndexed { index, session ->
                val selected = index == model.activeIndex
                Box {
                    Row(
                        Modifier
                            .padding(end = 4.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (selected) cardBackground else Color.Transparent)
                            // 右键先切到该标签页，再在标签下方弹出菜单（重命名 / 重新生成标题 / 关闭）。
                            .pointerInput(index, model.sessions.size) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                                            model.switchSession(index)
                                            menuIndex = index
                                            event.changes.forEach { it.consume() }
                                        }
                                    }
                                }
                            }
                            // 双击标签页 = 重命名：与右键菜单里的「重命名…」是同一个入口。
                            .combinedClickable(
                                onClick = {
                                    menuIndex = -1
                                    model.switchSession(index)
                                },
                                onDoubleClick = { model.promptRenameSession(index) },
                            )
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
                            // 标题来自模型自动生成（≤15 字）：单行显示，超长省略，不把标签撑变形。
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 160.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        BasicText(
                            text = "×",
                            style = TextStyle(fontSize = 12.sp, color = textMuted),
                            modifier = Modifier.clickable {
                                menuIndex = -1
                                model.closeSession(index)
                            },
                        )
                    }
                    if (menuIndex == index) {
                        SessionTabMenu(
                            onDismiss = { menuIndex = -1 },
                            onRename = {
                                menuIndex = -1
                                model.promptRenameSession(index)
                            },
                            onRegenerate = {
                                menuIndex = -1
                                model.regenerateSessionTitle(index)
                            },
                            onClose = {
                                menuIndex = -1
                                model.closeSession(index)
                            },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(4.dp))
        BasicText(
            text = "+",
            style = TextStyle(fontSize = 14.sp, color = textMuted),
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .clickable {
                    menuIndex = -1
                    model.newSession()
                }
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/** 标签页右键菜单：复用输入区弹层的视觉语言（12dp 圆角、1dp 边框、8dp 圆角的项）。 */
@Composable
private fun SessionTabMenu(
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onRegenerate: () -> Unit,
    onClose: () -> Unit,
) {
    ComposerPopup(
        anchorWidth = 0,
        minWidth = 160.dp,
        width = 168.dp,
        above = false,
        onDismissRequest = onDismiss,
    ) {
        PopupItem(text = "重命名…", onClick = onRename)
        PopupItem(text = "重新生成标题", onClick = onRegenerate)
        PopupDivider()
        PopupItem(text = "关闭标签页", onClick = onClose)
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
    // 没有任何文字输出的回答块直接不参与渲染：它仍会带出「过程说明」小标题和条目间距，
    // 视觉上就是一块空白；流式刚开始的空占位同理。
    val display = orderedItems(session.items)
        .filterNot { it is UiItem.Assistant && it.text.isBlank() }
    // 每个会话各自的滚动状态，初始就把首个可见项设成最后一条：
    // 打开会话时直接落在底部，不会先渲染顶部再跳下来（避免闪烁）。
    // 一轮结束后把过程内容（思考 / 过程说明 / 工具调用）收成一个折叠组，最终回复仍单独展示。
    // 正在流式的会话保持展开：生成过程中反复折叠既打断阅读，也会让新 token 看不见。
    val streaming = model.runningSessionId == session.id
    // 当前轮默认由输入框上方的卡片负责；卡片为空（本轮已全部保留/撤销，或会话刚从磁盘恢复）时，
    // 最后一轮的变更也要归档成折叠块，否则重启后就读不到这一轮改了什么。
    val archiveLast = !streaming && session.pendingChanges.isEmpty()
    val units = buildRenderUnits(display, streaming, archiveLast)
    val listState = remember(session.id) {
        // 参数依次是首个可见项下标与偏移；初始直接指向最后一条，打开即贴底。
        LazyListState((units.size - 1).coerceAtLeast(0), 0)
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
    val scope = rememberCoroutineScope()
    // 贴底：先对齐最后一项再向下滚一屏。最后一项可能高于视口，
    // 只做 scrollToItem 会停在它的顶部而不是对话真正的底部（越界距离会被列表夹住）。
    val scrollToBottom: suspend () -> Unit = {
        if (units.isNotEmpty()) {
            listState.scrollToItem(units.lastIndex)
            listState.scrollBy(SCROLL_TO_BOTTOM_OVERSCROLL)
        }
    }
    LaunchedEffect(session.id, model.scrollToBottomTick) {
        autoFollow = true
        scrollToBottom()
    }
    // 流式输出增长会改变内容高度，跟随贴底。
    LaunchedEffect(units.size, tailLength) {
        if (autoFollow) scrollToBottom()
    }
    // 历史提问跳转：平滑滚到目标提问，并短暂高亮做定位反馈。
    LaunchedEffect(model.historyJumpTick) {
        val target = model.historyJumpTarget ?: return@LaunchedEffect
        // 提问永远在折叠组之外，是独立的 Single 单元。
        val index = units.indexOfFirst { it is RenderUnit.Single && it.item === target }
        if (index < 0) return@LaunchedEffect
        // 跳转是「往回看」：先关掉自动跟随，避免之后的内容增长把人拽回底部。
        autoFollow = false
        listState.animateScrollToItem(index)
        target.highlighted = true
        delay(QUESTION_HIGHLIGHT_MILLIS)
        target.highlighted = false
        // 该轮的变更折叠块在回答之后：高亮结束再把它滚进视野，否则长轮次还得自己往下找。
        // 已经整块可见时不动，避免把刚定位到的提问又顶出屏幕。
        val changesIndex = units.indexOfFirst { it is RenderUnit.RoundChanges && it.owner === target }
        val changesVisible = changesIndex >= 0 && listState.layoutInfo.visibleItemsInfo.any {
            it.index == changesIndex && it.offset + it.size <= listState.layoutInfo.viewportEndOffset
        }
        if (changesIndex >= 0 && !changesVisible) listState.animateScrollToItem(changesIndex)
        // 高亮结束后若已停在底部，恢复自动跟随。
        autoFollow = !listState.canScrollForward
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = chatContentPadding, vertical = 8.dp),
        // 内容不足一屏时整体贴底，消除底部空白；超过一屏时退化为普通顶部对齐。
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
    ) {
        itemsIndexed(units) { index, unit ->
            // 折叠组之后的条目要接住组内最后一条的上下文，轮次标题与阶段分隔线才不会错位。
            val previous = units.getOrNull(index - 1)?.lastItem
            // 消息列统一收敛到 chatContentMaxWidth 并居中：提问气泡、回答正文、工具/变更卡片
            // 共用一条列宽，宽屏下不会出现「正文居中、气泡贴面板最右」的错位。
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = chatContentMaxWidth).fillMaxWidth()) {
                    when (unit) {
                        is RenderUnit.Single -> ItemContent(unit.item, previous, model.project)
                        is RenderUnit.Process -> ProcessGroupBlock(unit, previous, model.project) {
                            // 点击前先判断是否贴底：展开会让内容立刻变长，
                            // 之后的 canScrollForward 不能再用来代表点击时的状态。
                            val keepBottom = !listState.canScrollForward
                            unit.owner.processExpanded = !unit.owner.processExpanded
                            if (keepBottom) scope.launch { scrollToBottom() }
                        }
                        is RenderUnit.RoundChanges -> RoundChangeBlock(unit, model.project)
                    }
                }
            }
        }
    }
}

/**
 * 消息列表里的一个可渲染单元。
 *
 * 引入这层是为了「只影响展示」：session.items 的存储、顺序、数量都不变，
 * 折叠只是把若干条目在渲染时合并成一个单元，历史恢复/切换会话走的是同一条路径。
 */
private sealed interface RenderUnit {
    /** 该单元最后一条可视条目，供下一条计算轮次标题与阶段分隔线。 */
    val lastItem: UiItem

    class Single(val item: UiItem) : RenderUnit {
        override val lastItem: UiItem get() = item
    }

    /** 本轮的全部过程内容：思考、过程说明、工具调用，合并为一个折叠组。 */
    class Process(
        val items: List<UiItem>,
        val owner: UiItem.User,
        val summary: String,
    ) : RenderUnit {
        override val lastItem: UiItem get() = items.last()
    }

    /**
     * 一轮结束后归档的文件变更：默认折叠成一行，展开后逐文件查看 Diff。
     *
     * 只在已结束的轮次上出现：当前轮由输入框上方的汇总卡片负责。
     */
    class RoundChanges(
        val owner: UiItem.User,
        val changes: List<FileChangeUi>,
        private val anchor: UiItem,
    ) : RenderUnit {
        override val lastItem: UiItem get() = anchor
    }
}

/**
 * 把条目流切成「提问 / 过程折叠组 / 最终回复」三类单元。
 *
 * 判定边界：一条用户提问之后、下一条提问之前为一轮；轮内 isFinal 的助手正文是最终回复，
 * 保持可见，其余（思考、过程说明、工具调用、步骤提示）全部进同一个组，不拆成多块。
 * streaming 为 true 时最后一轮不折叠——生成过程中必须实时可见。
 */
private fun buildRenderUnits(
    items: List<UiItem>,
    streaming: Boolean,
    archiveLast: Boolean,
): List<RenderUnit> {
    if (items.isEmpty()) return emptyList()
    val result = ArrayList<RenderUnit>(items.size)
    val buffer = ArrayList<UiItem>()
    var owner: UiItem.User? = null

    fun flush(isLastSegment: Boolean) {
        if (buffer.isEmpty()) return
        if (streaming && isLastSegment) {
            buffer.forEach { result += RenderUnit.Single(it) }
            buffer.clear()
            return
        }
        // 失败/取消的轮次：提示本身就是 isFinal 的助手正文（默认值），
        // 因此走 finalAnswers 分支保持可见，不会被过程组吞掉。
        val finalAnswers = buffer.filter { it.isFinalAnswer() }
        val process = buffer.filterNot { it.isFinalAnswer() }
        val user = owner
        if (process.isNotEmpty()) {
            // 没有提问的残缺段落不折叠，避免出现没有归属的摘要行。
            if (user != null) {
                result += RenderUnit.Process(process, user, processSummary(process))
            } else {
                process.forEach { result += RenderUnit.Single(it) }
            }
        }
        finalAnswers.forEach { result += RenderUnit.Single(it) }
        // 已结束的轮次把变更归档成折叠块：只统计工具卡片记录的变更，
        // 保留/撤销不影响归档结果；最后一段（当前轮）不归档，交给输入框上方的卡片。
        if ((!isLastSegment || archiveLast) && user != null) {
            val archived = ArrayList<FileChangeUi>()
            buffer.filterIsInstance<UiItem.Tool>().forEach { mergeChanges(archived, it.changes) }
            if (archived.isNotEmpty()) {
                result += RenderUnit.RoundChanges(user, archived, buffer.last())
            }
        }
        buffer.clear()
    }

    items.forEach { item ->
        if (item is UiItem.User) {
            flush(isLastSegment = false)
            result += RenderUnit.Single(item)
            owner = item
        } else {
            buffer += item
        }
    }
    flush(isLastSegment = true)
    return result
}

private fun UiItem.isFinalAnswer(): Boolean = this is UiItem.Assistant && isFinal

/** 摘要文案：只报有内容的类别，例如「思考 + 3 次工具调用」。 */
private fun processSummary(items: List<UiItem>): String {
    val hasThinking = items.any { it is UiItem.Thinking }
    val notes = items.count { it is UiItem.Assistant }
    val tools = items.count { it is UiItem.Tool }
    val parts = ArrayList<String>(3)
    if (hasThinking) parts += "思考"
    if (notes > 0) parts += "过程说明"
    if (tools > 0) parts += "$tools 次工具调用"
    return if (parts.isEmpty()) "过程内容" else parts.joinToString(" + ")
}

/**
 * 单个消息条目的渲染（提问、最终回复、思考、工具、过程说明共用）。
 *
 * 从 MessageList 里抽出来，是为了让折叠组展开后复用同一套
 * 「轮次标题 + 阶段分隔线 + 阶段小标题」的排版，不出现两套样式。
 */
@Composable
private fun ItemContent(item: UiItem, previous: UiItem?, project: Project) {
    val previousStage = previous?.let { stageOf(it) }
    val previousRound = previous?.round ?: 0
    val stage = stageOf(item)
    val round = item.round
    val isFinalAnswer = item is UiItem.Assistant && item.isFinal
    // 每轮第一项前显示轮次标题；最终返回不参与分块，避免出现多余的轮次标题。
    val showRoundHeader = !isFinalAnswer && round > 0 && round != previousRound
    // 每个条目是一个独立的选区容器：正文、思考、工具入参/输出都能直接拖选复制，
    // 跨条目不做选区（LazyColumn 里的离屏条目会被回收，跨条目选区无法保持）。
    SelectionContainer {
        // 用一个 Column 包住「轮次标题 + 分隔线 + 阶段小标题 + 内容」，保证纵向堆叠可控。
        // 左侧补 8dp：折叠组摘要行是「边框 + 8dp 内边距」的卡片，正文如果从 0 开始，
        // 文字就会比同一轮里折叠行的文字左出一截，看起来像「正文没有缩进」。
        Column(Modifier.fillMaxWidth().padding(start = 8.dp)) {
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
                // 空的回答块已在 display 里过滤掉，这里直接渲染。
                is UiItem.Assistant -> AssistantBlock(item)
                is UiItem.Thinking -> ThinkingBlock(item)
                is UiItem.Tool -> ToolBlock(item, project)
            }
        }
    }
}

/**
 * 过程折叠块：默认只显示一行摘要，点击整行展开/收起。
 *
 * 展开后内部逐条走 ItemContent，因此轮次标题、阶段分隔线、工具卡片、
 * 复制按钮、diff 卡片全部保持原样，只是被收在同一个容器里。
 */
@Composable
private fun ProcessGroupBlock(
    unit: RenderUnit.Process,
    previous: UiItem?,
    project: Project,
    onToggle: () -> Unit,
) {
    val expanded = unit.owner.processExpanded
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(if (hovered) rowHoverColor else Color.Transparent)
                .border(1.dp, borderColor, RoundedCornerShape(6.dp))
                .hoverable(interaction)
                .clickable { onToggle() }
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                text = unit.summary,
                style = TextStyle(fontSize = 12.sp, color = textMuted),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))
            // 箭头固定在最右侧：与工具卡、思考块、文件变更卡同一个位置、同一枚图标。
            FoldChevron(expanded)
        }
        if (expanded) {
            Spacer(Modifier.height(4.dp))
            unit.items.forEachIndexed { index, item ->
                // 组内第一条要接住组外上一条，轮次标题才不会重复或缺失。
                ItemContent(item, if (index > 0) unit.items[index - 1] else previous, project)
            }
        }
    }
}

/**
 * 一轮结束后归档的变更清单：默认折叠成一行，点开逐文件查看 Diff。
 *
 * 与输入框上方的汇总卡片同源（都来自工具卡片记录的真实变更），区别是不提供保留/撤销：
 * 那时文件早已落盘，这里只用于回看。展开状态挂在提问上，离屏回收后依然能保持。
 */
@Composable
private fun RoundChangeBlock(unit: RenderUnit.RoundChanges, project: Project) {
    val expanded = unit.owner.roundChangesExpanded
    val shape = RoundedCornerShape(6.dp)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(if (hovered) rowHoverColor else Color.Transparent)
                .border(1.dp, borderColor, shape)
                .hoverable(interaction)
                .clickable { unit.owner.roundChangesExpanded = !expanded }
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                text = "本轮变更 · ${unit.changes.size} 个文件",
                style = TextStyle(fontSize = 12.sp, color = textMuted),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))
            FoldChevron(expanded)
        }
        if (expanded) {
            Spacer(Modifier.height(4.dp))
            // 文件多时限制高度并滚动，避免折叠块展开后把后面的对话挤下去。
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 200.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                unit.changes.forEach { change -> RoundChangeRow(change, project) }
            }
        }
    }
}

/**
 * 归档变更里的一行：点击查看该文件的差异。
 *
 * 实时轮次有前后全文，直接打开 IDE 的左右对照；从磁盘恢复的历史记录只存了 diff 文本，
 * 退化为把这份 diff 展开在行下方，不打开一对比空内容的 Diff 页。
 */
@Composable
private fun RoundChangeRow(change: FileChangeUi, project: Project) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // 没有全文 = 从磁盘恢复的历史记录：只能内嵌预览。
    val inlineOnly = !change.hasFullText
    var expanded by remember { mutableStateOf(false) }

    fun toggleDiff() {
        if (inlineOnly) expanded = !expanded else openFileDiff(project, change)
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(if (hovered) rowHoverColor else Color.Transparent)
                .hoverable(interaction)
                .clickable { toggleDiff() }
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolIcon(change.toolName)
            Spacer(Modifier.width(6.dp))
            BasicText(
                text = change.fileName,
                style = TextStyle(fontSize = 12.sp, color = textPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(6.dp))
            BasicText(
                text = change.path,
                style = TextStyle(fontSize = 11.sp, color = textMuted),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (change.added > 0) {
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
            Spacer(Modifier.width(6.dp))
            DiffGlyphButton { toggleDiff() }
        }
        if (expanded) {
            Box(Modifier.padding(start = 6.dp, end = 6.dp, bottom = 4.dp)) {
                DiffView(change.diff)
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
    // 从历史提问列表跳转过来时，气泡短暂加深做定位反馈；
    // 颜色用动画过渡，滚动到位后淡出，不会突兀地闪一下。
    val bubbleColor = animateColorAsState(
        targetValue = if (item.highlighted) {
            textPrimary.copy(alpha = 0.10f)
        } else {
            chipBackground
        },
        animationSpec = tween(durationMillis = 220),
    )
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        if (item.images.isNotEmpty()) {
            // 图片排在气泡上方：气泡宽度上限留给文字，图片统一缩到 96dp 等比显示。
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                item.images.forEach { url -> AttachedImageThumb(url, 96.dp) }
            }
            Spacer(Modifier.height(3.dp))
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CopyIconButton(item.text, size = 12.dp)
            Spacer(Modifier.width(4.dp))
            Box(
                Modifier
                    .widthIn(max = 340.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(bubbleColor.value)
                    .then(
                        if (item.highlighted) {
                            Modifier.border(1.dp, textPrimary.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                BasicText(
                    text = remember(item.text, item.mentions) {
                        userTextWithMentions(item.text, item.mentions)
                    },
                    style = TextStyle(fontSize = 13.sp, color = textPrimary),
                )
            }
        }
        // 本轮实际注入的现场快照：界面展示原文，模型看到的是原文 + 该快照，
        // 提供折叠入口便于排查"模型为什么知道这些信息"。
        val context = item.context
        if (!context.isNullOrBlank()) {
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 文字和箭头包在同一个可点区域里：箭头本身不是独立按钮，整块点击才符合其它折叠块。
                Row(
                    Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { item.contextExpanded = !item.contextExpanded }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        text = "本轮上下文",
                        style = TextStyle(fontSize = 10.sp, color = textMuted),
                    )
                    Spacer(Modifier.width(3.dp))
                    FoldChevron(item.contextExpanded, size = 10.dp)
                }
                // 上下文快照是排查问题的关键信息，单独提供一键复制。
                CopyIconButton(context, size = 11.dp)
            }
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

/**
 * 图片缩略图。
 *
 * data URL 解码只做一次（按 URL remember）：一张 1568px 的图解码是几十毫秒，
 * 放在重组里重复做会直接把输入区拖卡。解码失败（非常规格式）时不占位。
 */
@Composable
private fun AttachedImageThumb(dataUrl: String, edge: Dp) {
    val bitmap = remember(dataUrl) {
        runCatching {
            val base64 = dataUrl.substringAfter("base64,", "")
            org.jetbrains.skia.Image.makeFromEncoded(java.util.Base64.getDecoder().decode(base64))
                .toComposeImageBitmap()
        }.getOrNull()
    } ?: return
    Image(
        bitmap = bitmap,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .size(edge)
            .clip(RoundedCornerShape(6.dp)),
    )
}

/**
 * 输入框上方的文件变更汇总卡片（仅服务当前轮）。
 *
 * 当前轮的工具调用产生过写文件操作（write_file / apply_edit / apply_patch）时，
 * 就把本轮涉及的文件汇总到这里：可以整体保留、整体撤销，也可以逐个文件确认或还原。
 * 默认折叠成一行，不抢消息区的高度；新一轮发起时列表清空，本轮变更归档到消息流。
 * 没有待确认变更时整张卡片不渲染，不占位。
 */
@Composable
private fun FileChangeSummaryCard(model: ChatModel) {
    val session = model.activeSession
    val changes = session.pendingChanges
    if (changes.isEmpty()) return
    // 默认折叠：只占一行，展开状态按会话记忆（窗口拖窄时不遮挡输入区）。
    var expanded by remember(session.id) { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, bottom = 6.dp)
            .clip(shape)
            .background(fieldBackground)
            .border(1.dp, borderColor, shape),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    // 占满按钮以外的剩余宽度：窗口被拖窄时先压缩标签，保证右侧三个操作按钮完整可见。
                    .weight(1f)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    text = "本轮变更 · ${changes.size} 个文件",
                    style = TextStyle(fontSize = 12.sp, color = textPrimary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(4.dp))
                FoldChevron(expanded)
            }
            // 主操作用反白按钮：底色取正文色（浅色主题为黑），文字取卡片底色，两套主题都保持高对比。
            SummaryActionButton("保留", background = textPrimary, contentColor = fieldBackground) {
                model.keepAllChanges()
            }
            Spacer(Modifier.width(6.dp))
            SummaryActionButton("撤销", background = revertButtonColor, contentColor = Color.White) {
                model.revertAllChanges()
            }
            Spacer(Modifier.width(6.dp))
            SummaryActionButton("查看变更", background = null, contentColor = textPrimary) {
                model.showAllDiffs()
            }
        }
        if (expanded) {
            // 文件多时限制高度并滚动，避免卡片把消息区挤没了。
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 200.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 4.dp, end = 4.dp, bottom = 4.dp),
            ) {
                changes.forEach { change -> FileChangeSummaryRow(change, model) }
            }
        }
    }
}

/** 汇总卡片里的一行：工具图标 + 文件名 + 相对路径 + 增删行数（悬停换成确认/还原）+ 查看变更。 */
@Composable
private fun FileChangeSummaryRow(change: FileChangeUi, model: ChatModel) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (hovered) rowHoverColor else Color.Transparent)
            .hoverable(interaction)
            .clickable { model.showDiff(change) }
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolIcon(change.toolName)
        Spacer(Modifier.width(6.dp))
        BasicText(
            text = change.fileName,
            style = TextStyle(fontSize = 12.sp, color = textPrimary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(6.dp))
        BasicText(
            text = change.path,
            style = TextStyle(fontSize = 11.sp, color = textMuted),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        // 悬停时把增删行数换成「确认 / 还原」，避免两套按钮同时出现。
        if (hovered) {
            RowGlyph("✓", changeCreateColor) { model.keepChange(change) }
            Spacer(Modifier.width(2.dp))
            RowGlyph("✗", diffRemoveColor) { model.revertChange(change) }
        } else {
            if (change.added > 0) {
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
        }
        Spacer(Modifier.width(6.dp))
        DiffGlyphButton { model.showDiff(change) }
    }
}

/** 汇总卡片头部的按钮：有底色时是填充按钮，无底色时是描边按钮（对应参考图的「查看变更」）。 */
@Composable
private fun SummaryActionButton(
    label: String,
    background: Color?,
    contentColor: Color,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier
            .clip(shape)
            .then(if (background != null) Modifier.background(background) else Modifier.border(1.dp, borderColor, shape))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = label,
            style = TextStyle(fontSize = 12.sp, color = contentColor, fontWeight = FontWeight.Medium),
        )
    }
}

/** 行内的 ✓ / ✗ 小按钮。 */
@Composable
private fun RowGlyph(glyph: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 5.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text = glyph, style = TextStyle(fontSize = 12.sp, color = color))
    }
}

/** 行尾的「+」小方框按钮：打开该文件的左右对照 Diff。 */
@Composable
private fun DiffGlyphButton(onClick: () -> Unit) {
    val shape = RoundedCornerShape(3.dp)
    Box(
        Modifier
            .size(16.dp)
            .clip(shape)
            .border(1.dp, borderColor, shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text = "+", style = TextStyle(fontSize = 10.sp, color = textMuted))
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
            // 复制「路径 + 增删统计 + diff」；整行点击仍是展开内嵌预览，两者互不影响。
            CopyIconButton(changeCopyText(change), size = 12.dp)
            Spacer(Modifier.width(6.dp))
            // 「查看变更」优先打开 IDE 原生的左右对照 Diff；整行点击仍是展开内嵌预览。
            // 从磁盘恢复的历史记录只有 diff 文本，此时直接展开内嵌预览，不开空白对比页。
            BasicText(
                text = if (expanded) "收起变更" else "查看变更",
                style = TextStyle(fontSize = 12.sp, color = textPrimary, textDecoration = TextDecoration.Underline),
                modifier = Modifier.clickable {
                    if (change.hasFullText) openFileDiff(project, change) else expanded = true
                },
            )
            Spacer(Modifier.width(4.dp))
            FoldChevron(expanded)
        }
        if (expanded) {
            DiffView(change.diff)
        }
    }
}

/**
 * Diff 标签页的标题：`文件名（类型）　+N -M`。
 *
 * 只用于展示与旧标签页的兜底匹配。关闭优先使用打开时登记的 [DiffViewerVirtualFile] 句柄：
 * IDE 的标签栏会经 TitleProvider 改写，按可见标题反查并不可靠。
 */
private fun diffTitle(change: FileChangeUi): String =
    "${change.fileName}${change.kindLabel}　+${change.added} -${change.removed}"

/** 按项目保存「变更路径 -> 已打开的 Diff 标签页」，关闭时直接按句柄关，不再猜标题。 */
private val OPEN_DIFF_TABS: com.intellij.openapi.util.Key<MutableMap<String, MutableSet<DiffViewerVirtualFile>>> =
    com.intellij.openapi.util.Key.create("chat.compose.open.diff.tabs")

private fun openDiffTabs(project: Project): MutableMap<String, MutableSet<DiffViewerVirtualFile>> =
    project.getUserData(OPEN_DIFF_TABS) ?: mutableMapOf<String, MutableSet<DiffViewerVirtualFile>>()
        .also { project.putUserData(OPEN_DIFF_TABS, it) }

private fun changeKey(change: FileChangeUi): String = change.absolutePath.ifBlank { change.path }

/** 用 IDE 原生的左右对照 Diff 展示变更（与「查看变更」按钮一致）。 */
private fun openFileDiff(project: Project, change: FileChangeUi) {
    // 历史会话只落盘了 diff 文本：没有前后全文时打开只会看到两边空白，
    // 统一交给调用方退化为内嵌 diff 预览。
    if (!change.hasFullText) return
    val fileType = FileTypeManager.getInstance().getFileTypeByFileName(change.fileName)
    val factory = DiffContentFactory.getInstance()
    val request = SimpleDiffRequest(
        diffTitle(change),
        factory.create(project, change.oldText.orEmpty(), fileType),
        factory.create(project, change.newText.orEmpty(), fileType),
        "修改前",
        "修改后",
    )
    val manager = FileEditorManager.getInstance(project)
    val before = manager.openFiles.filterIsInstance<DiffViewerVirtualFile>().toSet()
    DiffManager.getInstance().showDiff(project, request)
    val after = manager.openFiles.filterIsInstance<DiffViewerVirtualFile>().toSet()
    // 优先取本次新增的页；IDE 复用已有页时退化到当前选中的 Diff 页。
    val opened = (after - before).ifEmpty {
        manager.selectedFiles.filterIsInstance<DiffViewerVirtualFile>().toSet()
    }
    if (opened.isNotEmpty()) {
        openDiffTabs(project).getOrPut(changeKey(change)) { linkedSetOf() }.addAll(opened)
    }
}

/**
 * 关闭某个变更对应的 Diff 标签页（「保留 / 撤销 / ✅ / ❌」后调用）。
 *
 * 关闭当前选中页时 IDE 会自动激活相邻标签，因此选中状态与剩余标签页保持连续。
 */
private fun closeFileDiff(project: Project, change: FileChangeUi) {
    val manager = FileEditorManager.getInstance(project)
    val open = manager.openFiles.toSet()
    val registered = openDiffTabs(project).remove(changeKey(change)).orEmpty()
    val targets = registered.filter { it in open }.ifEmpty {
        // 兜底：没有登记信息时（例如旧会话打开的页），按标题扫描所有窗口中的 Diff 页。
        // 比较时忽略空白：标签标题里的分隔空格可能是半角/全角。
        val exact = diffTitle(change).filterNot { it.isWhitespace() }
        val prefix = (change.fileName + change.kindLabel).filterNot { it.isWhitespace() }
        manager.openFiles.filterIsInstance<DiffViewerVirtualFile>().filter { file ->
            val name = file.name.filterNot { it.isWhitespace() }
            name == exact || name.startsWith(prefix)
        }
    }
    targets.forEach { file -> runCatching { manager.closeFile(file) } }
}

/** 文件扩展名小徽标，替代 Swing 的文件类型图标。 */
@Composable
private fun FileTypeBadge(path: String) {
    val ext = path.substringAfterLast('.', "").lowercase().ifBlank { "file" }.take(4)
    Box(
        Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(chipBackground)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        BasicText(
            text = ext,
            style = TextStyle(fontSize = 9.sp, color = textMuted),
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
    // 工具调用前的中间文本：排版与正文一致，但不进入最终回答的 Markdown 渲染。
    if (!item.isFinal) {
        // 过程说明：正文级字号/行高/颜色（阶段小标题仍保持小字灰色）。
        // 文本先 trim：模型常在段末带若干空行，BasicText 会照实渲染成一大片留白，
        // 去掉首尾空白后块高就只由实际文字决定。
        val process = item.text.trim()
        // 代码名词（`xxx`）套上正文同款浅底胶囊；文本未变时不重复解析。
        val processText = remember(process) { processAnnotated(process) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            BasicText(
                text = processText,
                style = TextStyle(fontSize = 13.sp, lineHeight = 21.sp, color = textPrimary),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(4.dp))
            CopyIconButton(process, size = 12.dp, modifier = Modifier.padding(top = 2.dp))
        }
        return
    }
    // 内容宽度由 MessageList 统一收敛（chatContentMaxWidth），这里只负责内部排版。
    Column(Modifier.fillMaxWidth()) {
        // 渲染器不支持 GFM 表格：先把表格降级成列表，避免整段竖线糊成一片。
        // 再把「文件：/改动：」这类行首标签加粗，模型不写 ** ** 时也能有层级。
        // 以文本为 key 缓存结果，流式刷新时不会每帧重新解析。
        val rendered = remember(item.text) {
            MarkdownLabelBolder.reduce(MarkdownTableReducer.reduce(item.text))
        }
        Markdown(
            markdown = rendered.ifBlank { " " },
            modifier = Modifier.fillMaxWidth(),
        )
        // 底部一行：复制整段回答（Markdown 原文）+ 可选的用量/耗时信息。
        Spacer(Modifier.height(6.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CopyIconButton(item.text)
            if (item.tokens > 0 || item.seconds > 0) {
                TokenUsageChip(
                    promptTokens = item.promptTokens,
                    completionTokens = item.tokens,
                    usage = item.usage,
                )
                if (item.seconds > 0) {
                    MetaChip(icon = MetaIcons.CLOCK, label = formatDuration(item.seconds))
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 回复底部的元信息 chip：token 用量（悬停/点击展开明细卡片）与耗时
// ---------------------------------------------------------------------------

@Composable
private fun TokenUsageChip(
    promptTokens: Int,
    completionTokens: Int,
    usage: LlmUsage?,
) {
    var chipHovered by remember { mutableStateOf(false) }
    var cardHovered by remember { mutableStateOf(false) }
    var pinned by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }

    // 鼠标从 chip 移到卡片上时，chip 会瞬间失去 hover；留一小段宽限期避免卡片闪断。
    LaunchedEffect(chipHovered, cardHovered, pinned) {
        if (pinned || chipHovered || cardHovered) {
            expanded = true
        } else {
            delay(140)
            expanded = false
        }
    }

    Box {
        MetaChip(
            icon = MetaIcons.DATABASE,
            label = formatCount(usage?.totalTokens ?: (promptTokens + completionTokens)),
            active = expanded,
            onHoverChange = { chipHovered = it },
            onClick = { pinned = !pinned },
        )
        if (expanded) {
            TokenUsageCard(
                promptTokens = promptTokens,
                completionTokens = completionTokens,
                usage = usage,
                onHoverChange = { cardHovered = it },
                onDismiss = {
                    pinned = false
                    chipHovered = false
                    cardHovered = false
                },
            )
        }
    }
}

/**
 * 胶囊 chip：默认浅灰底 + 细描边；悬停/展开时换成卡片底色并加深文字。
 * 点击不做业务动作，只用于把明细卡片「钉住」，方便慢慢看数值。
 */
@Composable
private fun MetaChip(
    icon: String,
    label: String,
    active: Boolean = false,
    onHoverChange: (Boolean) -> Unit = {},
    onClick: () -> Unit = {},
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    LaunchedEffect(hovered) { onHoverChange(hovered) }
    val shape = RoundedCornerShape(percent = 50)
    // 三态：默认浅灰底 → 悬停/展开换成卡片底色并加深描边 → 按下再压暗一档。
    val background = when {
        pressed -> composerShell
        active -> fieldBackground
        else -> chipBackground
    }
    Row(
        Modifier
            .clip(shape)
            .background(background)
            .border(1.dp, if (active) ringColor else borderColor, shape)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SvgGlyph(icon, 12.dp, if (active) textPrimary else textMuted)
        Spacer(Modifier.width(6.dp))
        BasicText(
            text = label,
            style = TextStyle(
                fontSize = 11.sp,
                color = if (active) textPrimary else textMuted,
                // tnum：数字等宽，刷新时数值不会左右跳动。
                fontFeatureSettings = "tnum",
            ),
        )
    }
}

/**
 * 与消息列表选区隔离的 Popup。
 *
 * Popup 拥有独立的 layout 层级，但 CompositionLocal 会继承外层 SelectionContainer
 * 的 registrar。若沿用，卡片文本会注册到外层选区，拖选消息时 SelectionManager
 * 跨层级对 selectable 排序会抛 "layouts are not part of the same hierarchy"。
 * 这里用一个独立的 SelectionContainer 为子树提供专属 registrar，
 * 使卡片内容不进入外层消息的选区。
 */
@Composable
private fun SelectionIsolatedPopup(
    popupPositionProvider: PopupPositionProvider,
    onDismissRequest: () -> Unit,
    content: @Composable () -> Unit,
) {
    Popup(popupPositionProvider = popupPositionProvider, onDismissRequest = onDismissRequest) {
        SelectionContainer { content() }
    }
}

@Composable
private fun TokenUsageCard(
    promptTokens: Int,
    completionTokens: Int,
    usage: LlmUsage?,
    onHoverChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    val gapPx = with(density) { 8.dp.roundToPx() }
    val positionProvider = remember(gapPx) { HoverCardPositionProvider(gapPx) }

    val total = usage?.totalTokens ?: (promptTokens + completionTokens)
    val input = usage?.promptTokens ?: promptTokens
    val output = usage?.completionTokens ?: completionTokens
    // 网关没返回 usage 时，缓存明细和思考/回复的拆分无从得知，统一显示占位符而不是 0。
    val cacheHit = usage?.cachedTokens ?: -1
    val cacheMiss = usage?.resolvedCacheMissTokens ?: -1
    val cacheWrite = usage?.cacheWriteTokens ?: -1
    val reasoning = usage?.reasoningTokens ?: -1
    val reply = usage?.replyTokens ?: -1
    // 命中率是派生指标：估算值（没有 usage）或没有输入 token 时无从计算，
    // 保持 null 交给 formatPercent 显示占位符，避免把「未知」画成 0%。
    val cacheHitRate = usage?.takeIf { it.promptTokens > 0 }?.cacheHitRate

    SelectionIsolatedPopup(popupPositionProvider = positionProvider, onDismissRequest = onDismiss) {
        val interaction = remember { MutableInteractionSource() }
        val hovered by interaction.collectIsHoveredAsState()
        LaunchedEffect(hovered) { onHoverChange(hovered) }

        val shape = RoundedCornerShape(10.dp)
        Column(
            Modifier
                .widthIn(min = 214.dp, max = 268.dp)
                .shadow(8.dp, shape)
                .clip(shape)
                .background(fieldBackground)
                .border(1.dp, borderColor, shape)
                .hoverable(interaction)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            BasicText(
                text = "Token 消耗明细",
                style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = textMuted),
            )
            Spacer(Modifier.height(8.dp))
            UsageRow("总计", formatCount(total), emphasis = true)
            Spacer(Modifier.height(7.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(borderColor))
            Spacer(Modifier.height(7.dp))
            // 输入 → 缓存三项（缩进一层，表示是输入的拆分）→ 输出 → 思考/回复（输出的拆分）。
            UsageRow("输入", formatCount(input))
            Spacer(Modifier.height(4.dp))
            UsageRow("缓存命中", formatCount(cacheHit), indent = 10.dp, secondary = true)
            Spacer(Modifier.height(4.dp))
            UsageRow("缓存未命中", formatCount(cacheMiss), indent = 10.dp, secondary = true)
            Spacer(Modifier.height(4.dp))
            UsageRow("缓存写入", formatCount(cacheWrite), indent = 10.dp, secondary = true)
            Spacer(Modifier.height(4.dp))
            // 命中率 = 缓存命中 / 输入：直接给百分比，省得在两个数字之间自己除。
            UsageRow("缓存命中率", formatPercent(cacheHitRate), indent = 10.dp, secondary = true)
            Spacer(Modifier.height(4.dp))
            UsageRow("输出", formatCount(output))
            Spacer(Modifier.height(4.dp))
            UsageRow("思考过程", formatCount(reasoning), indent = 10.dp, secondary = true)
            Spacer(Modifier.height(4.dp))
            UsageRow("回复内容", formatCount(reply), indent = 10.dp, secondary = true)
            if (usage == null) {
                Spacer(Modifier.height(8.dp))
                BasicText(
                    text = "估算值：服务端未返回 usage",
                    style = TextStyle(fontSize = 9.sp, color = textMuted),
                )
            }
        }
    }
}

@Composable
private fun UsageRow(
    label: String,
    value: String,
    indent: Dp = 0.dp,
    emphasis: Boolean = false,
    secondary: Boolean = false,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = indent),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = label,
            style = TextStyle(
                fontSize = if (emphasis) 11.5.sp else if (secondary) 10.5.sp else 11.sp,
                color = textMuted,
                fontWeight = if (emphasis) FontWeight.Medium else FontWeight.Normal,
            ),
            modifier = Modifier.weight(1f),
        )
        BasicText(
            text = value,
            style = TextStyle(
                fontSize = if (emphasis) 12.sp else if (secondary) 10.5.sp else 11.sp,
                color = if (secondary) textMuted else textPrimary,
                fontWeight = if (emphasis) FontWeight.SemiBold else FontWeight.Normal,
                fontFeatureSettings = "tnum",
            ),
        )
    }
}

/** 悬停卡片定位：优先贴在 chip 正上方并水平居中，上方放不下时翻到下方，左右留安全边距。 */
private class HoverCardPositionProvider(private val gapPx: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val maxX = maxOf(gapPx, windowSize.width - popupContentSize.width - gapPx)
        val x = (anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2)
            .coerceIn(gapPx, maxX)
        val above = anchorBounds.top - popupContentSize.height - gapPx
        val y = if (above >= gapPx) {
            above
        } else {
            (anchorBounds.bottom + gapPx)
                .coerceAtMost(maxOf(gapPx, windowSize.height - popupContentSize.height - gapPx))
        }
        return IntOffset(x, y)
    }
}

/** 千分位格式化；负值（未知）显示占位符，避免出现 0 这种误导性数字。 */
private fun formatCount(value: Int): String =
    if (value < 0) "—" else "%,d".format(Locale.ROOT, value)

/**
 * 缓存命中率格式化：
 * - 未知（没有 usage，或输入 token 为 0）显示 `—`；
 * - 命中但不足 1% 显示 `<1%`，否则四舍五入后会变成 0%，看起来像完全没命中；
 * - 其余取整到百分比，并夹在 0..100（个别网关会给出命中数略大于输入数的脏数据）。
 */
private fun formatPercent(rate: Double?): String {
    if (rate == null || rate.isNaN()) return "—"
    val percent = (rate * 100).coerceIn(0.0, 100.0)
    return when {
        percent <= 0.0 -> "0%"
        percent < 1.0 -> "<1%"
        else -> "${percent.roundToInt()}%"
    }
}

/** 时长写法与参考图一致：不足一分钟保留一位小数，超过一分钟用 `1m 13s`。 */
private fun formatDuration(seconds: Double): String {
    if (seconds <= 0) return "—"
    val total = seconds.roundToInt()
    if (total < 60) return "${"%.1f".format(Locale.ROOT, seconds)}s"
    return "${total / 60}m ${total % 60}s"
}

/** 回复底部 chip 用的 24×24 线性图标，currentColor 描边以便跟随主题染色。 */
private object MetaIcons {
    private const val STROKE = """fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round""""

    const val DATABASE = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><ellipse cx="12" cy="5.5" rx="7.5" ry="3"/><path d="M4.5 5.5v13c0 1.66 3.36 3 7.5 3s7.5-1.34 7.5-3v-13"/><path d="M4.5 12c0 1.66 3.36 3 7.5 3s7.5-1.34 7.5-3"/></svg>"""

    const val CLOCK = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><circle cx="12" cy="12" r="8.5"/><path d="M12 7.5V12l3.2 2"/></svg>"""
}

/** 消息区通用操作图标：复制，以及复制成功后的对勾。 */
private object ActionIcons {
    private const val STROKE = """fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round""""

    const val COPY = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><rect x="8.5" y="8.5" width="12" height="12" rx="2.5"/><path d="M15.5 5.5v-.6a2 2 0 0 0-2-1.9H6a2 2 0 0 0-2 2V12a2 2 0 0 0 2 2h.6"/></svg>"""

    const val CHECK = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="m5 12.5 4.7 4.7L19 7.6"/></svg>"""
}

/** 复制成功后的对勾停留时长；短到不干扰阅读，又足够让人看到反馈。 */
private const val COPY_FEEDBACK_MILLIS = 1200L

/**
 * 通用「复制」按钮：把整块原文放进剪贴板，点击后短暂变成对勾。
 *
 * 拖选复制只适合截取片段；正文、工具入参与输出这类整块内容用这个按钮一键带走，
 * 复制的是原始文本（Markdown 源码、JSON 入参、命令输出），不是界面上的渲染结果。
 */
@Composable
private fun CopyIconButton(
    text: String,
    modifier: Modifier = Modifier,
    size: Dp = 13.dp,
) {
    val clipboard = LocalClipboardManager.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(COPY_FEEDBACK_MILLIS)
            copied = false
        }
    }
    Box(
        modifier
            .clip(RoundedCornerShape(4.dp))
            .background(if (hovered) chipBackground else Color.Transparent)
            .hoverable(interaction)
            .clickable {
                clipboard.setText(AnnotatedString(text))
                copied = true
            }
            .padding(3.dp),
    ) {
        SvgGlyph(
            svg = if (copied) ActionIcons.CHECK else ActionIcons.COPY,
            size = size,
            tint = if (copied) textPrimary else textMuted,
        )
    }
}

/** 工具调用复制成文本：工具名、状态、入参与输出按行拼好，方便直接贴到别处排查。 */
private fun toolCopyText(item: UiItem.Tool): String {
    val state = when (item.ok) {
        null -> "运行中"
        true -> "完成"
        false -> "失败"
    }
    return buildString {
        append(ToolPresentation.action(item.name)).append("（").append(item.name).append("）· ").append(state)
        if (item.detail.isNotBlank()) append('\n').append(item.detail)
        if (item.arguments.isNotBlank()) append("\n\n参数：\n").append(item.arguments)
        item.result?.let { append("\n\n输出：\n").append(it.ifBlank { "(无输出)" }) }
    }
}

/** 文件变更复制成文本：路径 + 增删统计 + 逐行 diff。 */
private fun changeCopyText(change: FileChangeUi): String = buildString {
    append(change.path).append(change.kindLabel).append(" +").append(change.added).append(" -")
        .append(change.removed)
    if (change.diff.isNotBlank()) append('\n').append(change.diff)
}

@Composable
private fun ThinkingBlock(item: UiItem.Thinking) {
    // 标题行的几何必须和工具卡逐项对齐：12sp 文字 + 8/5 内边距 + 6dp 圆角。
    // hover 只能染标题行、不能染正文：之前挂在外层 Column 上，展开后整块发灰，
    // 而工具卡只有首行亮，同一屏里两张卡的高亮条高度和范围都对不上。
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .border(1.dp, borderColor, RoundedCornerShape(6.dp)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(if (hovered) rowHoverColor else Color.Transparent)
                .hoverable(interaction)
                .clickable { item.expanded = !item.expanded }
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                text = "深度思考",
                style = TextStyle(fontSize = 12.sp, color = textMuted),
                modifier = Modifier.weight(1f),
            )
            CopyIconButton(item.text, size = 12.dp)
            Spacer(Modifier.width(4.dp))
            FoldChevron(item.expanded)
        }
        if (item.expanded) {
            Spacer(Modifier.height(6.dp))
            BasicText(
                text = item.text,
                style = TextStyle(
                    fontSize = 11.sp,
                    color = textMuted,
                    // 与正文共用同一中文字面：默认回退字体在 macOS 上中文更粗，和正文观感对不上。
                    fontFamily = chatTextFontFamily,
                    lineHeight = 17.sp,
                ),
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 6.dp),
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
    // 悬停高亮与思考块同源（rowHoverColor + 6dp 圆角），两处不再一个亮一个不亮。
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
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
                .background(if (hovered) rowHoverColor else Color.Transparent)
                .border(1.dp, borderColor, RoundedCornerShape(6.dp))
                .hoverable(interaction)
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
            Spacer(Modifier.width(4.dp))
            // 复制整条工具调用（入参 + 输出）；展开后的面板里也能直接拖选片段。
            CopyIconButton(toolCopyText(item), size = 12.dp)
            Spacer(Modifier.width(4.dp))
            FoldChevron(item.expanded)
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

/**
 * 输入框里的文件块：文件选择器插入的 `@文件名`，区间为 `[start, end)`。
 *
 * 位置按「文本里出现的已知文件名」推导，而不是用正则吃掉一整段非空白字符：
 * 块后面紧接着敲的字不算块的一部分，也就不会继承文件块的样式。
 */
private data class MentionBlock(val start: Int, val end: Int)

/** `@` 前面出现这些字符时不算引用（邮箱、`a@b`、路径片段里的 @ 都不算）。 */
private fun isMentionBoundaryChar(c: Char): Boolean =
    c.isLetterOrDigit() || c == '_' || c == '.' || c == '/' || c == '\\' || c == '-'

private fun mentionBlocks(text: String, names: Collection<String>): List<MentionBlock> {
    if (text.isEmpty() || names.isEmpty()) return emptyList()
    // 长名字优先：`A.kt` 与 `A` 同时存在时先认更长的那个，避免被短名字截断。
    val ordered = names.filter { it.isNotBlank() }.sortedByDescending { it.length }
    val blocks = ArrayList<MentionBlock>()
    var from = 0
    while (from < text.length) {
        val at = text.indexOf('@', from)
        if (at < 0) break
        from = at + 1
        if (at > 0 && isMentionBoundaryChar(text[at - 1])) continue
        val name = ordered.firstOrNull { text.startsWith(it, at + 1) } ?: continue
        val nameEnd = at + 1 + name.length
        // 行范围后缀跟着文件块一起高亮、一起删除：`@A.kt#L12-L30` 整体是一个块。
        val end = nameEnd + (MENTION_RANGE_SUFFIX.matchAt(text, nameEnd)?.value?.length ?: 0)
        blocks += MentionBlock(at, end)
        from = end
    }
    return blocks
}

/**
 * 文件块的视觉样式：输入框和已发送的提问气泡共用同一份，
 * 发出去的文件引用与编辑时看到的完全是同一个块。
 */
private fun mentionSpanStyle(): SpanStyle = SpanStyle(
    color = accentColor,
    background = accentColor.copy(alpha = 0.12f),
    fontWeight = FontWeight.Medium,
)

/**
 * 已发送提问里的文件引用形状：`@Foo.kt`、`@src/Foo.kt#L12-L30`。
 *
 * 发送后 mentionResolution 已清空，历史会话也没有引用名单，只能按形状兜底。
 * 要求「带扩展名」且 `@` 前不是标识符字符，`@Override`、邮箱、`a@b` 都不会被误判。
 */
private val BUBBLE_MENTION = Regex(
    """@[A-Za-z0-9_\u4e00-\u9fa5][\w\u4e00-\u9fa5./\\-]*\.[A-Za-z0-9]{1,8}(?:#L\d+(?:-L\d+)?)?""",
)

private fun bubbleMentionBlocks(text: String): List<MentionBlock> {
    if (text.isEmpty() || '@' !in text) return emptyList()
    val blocks = ArrayList<MentionBlock>()
    var from = 0
    while (from < text.length) {
        val match = BUBBLE_MENTION.find(text, from) ?: break
        from = match.range.last + 1
        val at = match.range.first
        if (at > 0 && isMentionBoundaryChar(text[at - 1])) continue
        blocks += MentionBlock(at, from)
    }
    return blocks
}

/**
 * 已发送的提问正文。
 *
 * 优先用发送时快照的名字精确匹配（带空格的文件名也能认出来），
 * 历史会话没有快照时退化为按形状识别。
 */
private fun userTextWithMentions(raw: String, mentions: List<String>): AnnotatedString {
    if (raw.isEmpty() || '@' !in raw) return AnnotatedString(raw)
    val blocks = mentionBlocks(raw, mentions).ifEmpty { bubbleMentionBlocks(raw) }
    if (blocks.isEmpty()) return AnnotatedString(raw)
    val builder = AnnotatedString.Builder(raw)
    blocks.forEach { builder.addStyle(mentionSpanStyle(), it.start, it.end) }
    return builder.toAnnotatedString()
}

/**
 * 输入框内的文件块高亮。
 *
 * 只给块的区间加 SpanStyle、不改文本长度，因此 OffsetMapping 用恒等映射：
 * 光标、选区、拖选、IME 输入行为与普通文本完全一致，不会出现「光标跳到别处」。
 */
private class MentionHighlightTransformation(
    private val style: SpanStyle,
    private val names: List<String>,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        if (text.isEmpty() || names.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val builder = AnnotatedString.Builder(text)
        mentionBlocks(text.text, names).forEach { builder.addStyle(style, it.start, it.end) }
        return TransformedText(builder.toAnnotatedString(), OffsetMapping.Identity)
    }
}

/**
 * 退格删除文件块：命中块时返回删除后的输入状态，未命中返回 null 交回输入框默认处理。
 *
 * 光标在块内或紧贴块尾时，按一次退格删掉整块（含块后的分隔空格），不会退化成 `@Fo` 这种残缺引用。
 */
private fun backspaceMentionBlock(value: TextFieldValue, names: List<String>): TextFieldValue? {
    val text = value.text
    if (!value.selection.collapsed) return deleteSelectedMentionBlocks(value, names)
    val caret = value.selection.start
    val block = mentionBlocks(text, names).firstOrNull { b ->
        caret in (b.start + 1)..b.end ||
            (caret == b.end + 1 && text.getOrNull(b.end)?.isWhitespace() == true)
    } ?: return null
    val end = if (caret == block.end + 1) caret else block.end
    return TextFieldValue(text.removeRange(block.start, end), TextRange(block.start))
}

/** 向前删除文件块：光标在块内或块首时整块移除。 */
private fun deleteMentionBlock(value: TextFieldValue, names: List<String>): TextFieldValue? {
    val text = value.text
    if (!value.selection.collapsed) return deleteSelectedMentionBlocks(value, names)
    val caret = value.selection.start
    val block = mentionBlocks(text, names).firstOrNull { caret in it.start until it.end } ?: return null
    val end = if (text.getOrNull(block.end)?.isWhitespace() == true) block.end + 1 else block.end
    return TextFieldValue(text.removeRange(block.start, end), TextRange(block.start))
}

/** 选区只要碰到文件块，就把边界扩到整块，避免删出半截引用。 */
private fun deleteSelectedMentionBlocks(value: TextFieldValue, names: List<String>): TextFieldValue? {
    var start = value.selection.min
    var end = value.selection.max
    var expanded = false
    var changed = true
    while (changed) {
        changed = false
        mentionBlocks(value.text, names).forEach { block ->
            if (block.start < end && block.end > start) {
                if (block.start < start) {
                    start = block.start
                    changed = true
                    expanded = true
                }
                if (block.end > end) {
                    end = block.end
                    changed = true
                    expanded = true
                }
            }
        }
    }
    if (!expanded) return null
    return TextFieldValue(value.text.removeRange(start, end), TextRange(start))
}

@Composable
private fun Composer(panel: ChatComposePanel, model: ChatModel) {
    var modeMenuOpen by remember { mutableStateOf(false) }
    // 历史提问浮层是否展开；与引用选择器互斥，同一时刻只留一个浮层。
    var historyOpen by remember { mutableStateOf(false) }
    // 选择框宽度与模式按钮严格对齐，用实测像素宽度而不是估算值。
    var modeAnchorWidth by remember { mutableStateOf(0) }
    // 引用插入后把焦点还给输入框，方便继续输入。
    val inputFocus = remember { FocusRequester() }

    // 右键菜单「添加到对话 / 编辑」插入文件引用后，把焦点交给输入框，用户可以立刻接着写问题。
    LaunchedEffect(model.inputFocusTick) {
        if (model.inputFocusTick > 0) runCatching { inputFocus.requestFocus() }
    }
    // @文件名 文件块样式：强调色文字 + 12% 强调色浅底（与 chip / 列表选中态的用量一致）。
    // 只有从选择器插入过的文件名才会被渲染成块，主题或插入列表变化时重建。
    val mentionNames = model.mentionNames
    val mentionHighlight = remember(accentColor, mentionNames) {
        MentionHighlightTransformation(mentionSpanStyle(), mentionNames)
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(composerShell)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        // 顶部工具行（左对齐、图标等高、间距由按钮内边距统一）：
        // 引用 / 图片 / 历史提问 / 技能，右侧放上下文进度环。
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box {
                ComposerToolButton(ComposerIcons.AT) {
                    historyOpen = false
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
            ComposerToolButton(ComposerIcons.IMAGE) { model.pickImages() }
            // 第三个按钮：本会话的历史提问浮层。展开时按钮进入选中态。
            Box {
                ComposerToolButton(ComposerIcons.QUESTIONS, selected = historyOpen) {
                    historyOpen = !historyOpen
                    if (historyOpen) model.closeMentionPicker()
                }
                if (historyOpen) {
                    HistoryQuestionPopup(
                        // 与消息列表同一套排序规则，序号即显示顺序。
                        questions = orderedItems(model.activeSession.items).filterIsInstance<UiItem.User>(),
                        selected = model.selectedHistoryQuestion,
                        onDismiss = { historyOpen = false },
                        onPick = { question ->
                            historyOpen = false
                            model.jumpToHistoryQuestion(question)
                        },
                    )
                }
            }
            ComposerToolButton(ComposerIcons.SCISSORS) { model.notify("暂无可用技能") }
            Spacer(Modifier.weight(1f))
            // 上下文进度环：常驻在输入卡片右上方，悬停展开明细。
            // 放在工具行右侧而不是底部按钮行：那里空间恒定，不会把发送按钮挤出去。
            ContextProgressRing(model.contextUsage)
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
            // 待发送的截图：贴在输入区顶部，带角标删除；发送后随本轮消息一起清空。
            if (model.attachedImages.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    model.attachedImages.forEach { url ->
                        Box {
                            AttachedImageThumb(url, 44.dp)
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(1.dp)
                                    .size(14.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(textPrimary.copy(alpha = 0.55f))
                                    .clickable { model.removeImage(url) },
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText("×", style = TextStyle(fontSize = 10.sp, color = fieldBackground))
                            }
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 26.dp)) {
                if (model.inputText.isEmpty()) {
                    BasicText(
                        text = "提问或输入\"/\"快捷命令",
                        style = TextStyle(fontSize = 13.sp, color = textMuted),
                    )
                }
                BasicTextField(
                    value = model.input,
                    onValueChange = { model.input = it },
                    textStyle = TextStyle(fontSize = 13.sp, color = textPrimary),
                    // 文件块在输入框内以强调色标签呈现，与页面里 chip 的强调色用法一致。
                    visualTransformation = mentionHighlight,
                    cursorBrush = SolidColor(textPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 22.dp, max = 120.dp)
                        .focusRequester(inputFocus)
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown) {
                                // 退格/删除命中文件块时整块移除，不逐字拆开。
                                val deleted = when (event.key) {
                                    Key.Backspace -> backspaceMentionBlock(model.input, mentionNames)
                                    Key.Delete -> deleteMentionBlock(model.input, mentionNames)
                                    else -> null
                                }
                                if (deleted != null) {
                                    model.input = deleted
                                    return@onPreviewKeyEvent true
                                }
                                // 剪贴板里是截图时接管粘贴：文字粘贴返回 false，仍走输入框默认行为。
                                if ((event.isMetaPressed || event.isCtrlPressed) && event.key == Key.V &&
                                    model.pasteImageFromClipboard()
                                ) {
                                    return@onPreviewKeyEvent true
                                }
                                // Enter 发送，Shift+Enter 换行。
                                if ((event.key == Key.Enter || event.key == Key.NumPadEnter) &&
                                    !event.isShiftPressed
                                ) {
                                    model.send()
                                    return@onPreviewKeyEvent true
                                }
                            }
                            false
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
                val active = model.inputText.isNotBlank() || model.attachedImages.isNotEmpty() || model.sending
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

/**
 * 输入卡片右上方常驻的上下文额度环：一圈轨道 + 一段「剩余」弧，悬停展开明细。
 *
 * 弧长表示**还剩多少空间**：初始满环，随上下文占用逐渐减少，用尽时归零。
 * 与「用了多少」的增量式进度条相比，满环→空环更像燃料表，
 * 不用做心算就知道还能撑多久；精确数字交给悬停卡片。
 * 没有用量数据时仍然是满环（等同于「还没开始用」），位置固定，输入区不会因为第一次提问而跳动。
 */
@Composable
private fun ContextProgressRing(usage: ContextUsage?) {
    var ringHovered by remember { mutableStateOf(false) }
    var cardHovered by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }

    // 鼠标从环移到卡片上时会瞬间失去 hover；留一小段宽限期，卡片不会闪断。
    LaunchedEffect(ringHovered, cardHovered) {
        if (ringHovered || cardHovered) {
            expanded = true
        } else {
            delay(140)
            expanded = false
        }
    }

    // 已用比例决定颜色，剩余比例决定弧长：两条信息各取一个有语义的量。
    val used = (usage?.ratio ?: 0.0).coerceIn(0.0, 1.0).toFloat()
    val remaining = 1f - used
    val progressColor = when {
        used >= 0.9f -> contextDangerColor
        used >= 0.7f -> contextWarnColor
        ringHovered -> textPrimary.copy(alpha = 0.85f)
        else -> textMuted
    }

    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    LaunchedEffect(hovered) { ringHovered = hovered }

    Box(
        Modifier
            .size(24.dp)
            .clip(RoundedCornerShape(percent = 50))
            .hoverable(interaction),
        contentAlignment = Alignment.Center,
    ) {
        // 16dp 的环配 2dp 描边：再小就看不出弧长差异，再大就会把工具行撑高。
        Canvas(Modifier.size(16.dp)) {
            val stroke = 2.dp.toPx()
            val inset = stroke / 2
            val arcSize = GeometrySize(size.width - stroke, size.height - stroke)
            drawArc(
                color = ringColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke),
            )
            if (remaining > 0f) {
                // 从 12 点方向顺时针画出剩余额度：满环起，用一点少一点。
                drawArc(
                    color = progressColor,
                    startAngle = -90f,
                    sweepAngle = 360f * remaining,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
        if (expanded) {
            ContextUsageCard(
                usage = usage,
                onHoverChange = { cardHovered = it },
                onDismiss = {
                    ringHovered = false
                    cardHovered = false
                },
            )
        }
    }
}

/**
 * 悬停在进度环上展开的上下文明细。
 *
 * 内容沿用原来的说明（预算 / 实测 / 估算 / 偏差），但改成结构化列表：
 * 悬停卡片是「顺便看一眼」的场景，逐行对齐比一段散文好扫。
 */
@Composable
private fun ContextUsageCard(
    usage: ContextUsage?,
    onHoverChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    val gapPx = with(density) { 6.dp.roundToPx() }
    val positionProvider = remember(gapPx) { HoverCardPositionProvider(gapPx) }

    SelectionIsolatedPopup(popupPositionProvider = positionProvider, onDismissRequest = onDismiss) {
        val interaction = remember { MutableInteractionSource() }
        val hovered by interaction.collectIsHoveredAsState()
        LaunchedEffect(hovered) { onHoverChange(hovered) }

        val shape = RoundedCornerShape(10.dp)
        Column(
            Modifier
                .widthIn(min = 208.dp, max = 260.dp)
                .shadow(8.dp, shape)
                .clip(shape)
                .background(fieldBackground)
                .border(1.dp, borderColor, shape)
                .hoverable(interaction)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            BasicText(
                text = "上下文用量",
                style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = textMuted),
            )
            Spacer(Modifier.height(8.dp))
            if (usage == null) {
                BasicText(
                    text = "本轮还没有发出请求，暂无用量数据",
                    style = TextStyle(fontSize = 11.sp, color = textPrimary),
                )
            } else {
                // 先按显示精度四舍五入，再用它算剩余：两行相加恒为 100.0%，不会出现 99.9%。
                val usedText = "%.1f".format(Locale.ROOT, usage.ratio * 100)
                val remainingText = "%.1f".format(Locale.ROOT, (100 - usedText.toDouble()).coerceAtLeast(0.0))
                // 标签写「已用占比」而不是「占比」：环表示的是剩余，防止两边读成同一个量。
                UsageRow(
                    label = "已用 / 预算",
                    value = "${formatTokens(usage.tokens)} / ${formatTokens(usage.budgetTokens)}",
                    emphasis = true,
                )
                Spacer(Modifier.height(4.dp))
                UsageRow("已用占比", "$usedText%")
                Spacer(Modifier.height(4.dp))
                // 与圆环弧长同源（1 - 已用）：看了环不用再自己减。
                UsageRow("剩余额度", "$remainingText%")
                Spacer(Modifier.height(4.dp))
                UsageRow("分词器", usage.encoding)
                if (usage.hasMeasurement) {
                    // 拆开写「输入 + 输出」：它解释了「已用」为什么比那一轮的 prompt 大，
                    // 也告诉用户实测口径是整轮往返，而不是只看请求输入。
                    Spacer(Modifier.height(4.dp))
                    UsageRow(
                        label = "实测构成",
                        value = "输入 ${formatTokens(usage.measuredTokens)} + " +
                            "输出 ${formatTokens(usage.measuredCompletionTokens)}",
                    )
                } else {
                    Spacer(Modifier.height(4.dp))
                    UsageRow("数据来源", "本地估算")
                }
                usage.driftRatio?.let { drift ->
                    // 偏差 = 实测 / 同一请求的估算：只有实测值存在时才有意义。
                    val driftPercent = (drift - 1.0) * 100
                    Spacer(Modifier.height(4.dp))
                    UsageRow(
                        label = "估算偏差（输入）",
                        value = (if (driftPercent >= 0) "+" else "") +
                            "%.1f%%".format(Locale.ROOT, driftPercent),
                        secondary = true,
                    )
                }
                Spacer(Modifier.height(7.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(borderColor))
                Spacer(Modifier.height(7.dp))
                BasicText(
                    text = buildString {
                        append("预算 = 模型窗口减去预留回复；超过后自动折叠最早的轮次。")
                        if (usage.hasMeasurement) {
                            append("当前上下文估算 ")
                            append(formatTokens(usage.estimatedTokens))
                            append(" tokens（含本轮新增内容）。")
                        }
                    },
                    style = TextStyle(fontSize = 10.sp, lineHeight = 15.sp, color = textMuted),
                )
            }
        }
    }
}

/** 用量数字：过千后保留一位小数，避免 chip 宽度随位数跳动。 */
private fun formatTokens(tokens: Int): String = when {
    tokens >= 1_000_000 -> "%.1fM".format(Locale.ROOT, tokens / 1_000_000.0)
    tokens >= 1_000 -> "%.1fk".format(Locale.ROOT, tokens / 1_000.0)
    else -> tokens.toString()
}

/** 顶部工具行的一个图标按钮。 */
@Composable
private fun ComposerToolButton(svg: String, selected: Boolean = false, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(6.dp)
    // 悬停用 chip 底色、选中用强调色浅底 + 描边，和模式 chip / 列表项保持同一套状态语言。
    Box(
        Modifier
            .clip(shape)
            .background(
                when {
                    selected -> accentColor.copy(alpha = 0.14f)
                    hovered -> chipBackground
                    else -> Color.Transparent
                },
            )
            .then(if (selected) Modifier.border(1.dp, accentColor.copy(alpha = 0.45f), shape) else Modifier)
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .padding(horizontal = 5.dp, vertical = 4.dp),
    ) {
        SvgGlyph(svg, 16.dp, if (selected) accentColor else textPrimary)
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

/** 历史提问跳转后的高亮时长：足够看清定位，又不会长时间干扰阅读。 */
private const val QUESTION_HIGHLIGHT_MILLIS = 1500L

/** 贴底时额外下滚的距离：越界会被 LazyList 夹住，用于让高于视口的最后一项真正露到底部。 */
private const val SCROLL_TO_BOTTOM_OVERSCROLL = 100_000f

/** 标题生成用的低温度：同一个问题每次都收敛到相近的概括，而不是随机发挥。 */
private const val TITLE_TEMPERATURE = 0.2

/** 标签页标题的字符上限（按字符数，不是字节）。 */
private const val TITLE_MAX_CHARS = 15

/** 送给标题模型的最大输入长度：标题只需要开头这句诉求。 */
private const val TITLE_INPUT_CHARS = 600

private const val TITLE_SYSTEM_PROMPT = """你是对话标签页的标题生成器。
规则：
1. 根据用户的第一条提问，概括这段对话要解决的问题或要做的事。
2. 不超过 $TITLE_MAX_CHARS 个字符（中文按字计），不要句号、引号、序号，也不要"标题："这类前缀。
3. 使用简体中文；涉及文件名、类名等技术名词时保留英文原文。
4. 只输出标题本身：不要解释、不要换行、不要代码块。"""

/**
 * 清洗模型返回的标题：取第一行、去掉引号/常见前缀/句末标点，并压到 [TITLE_MAX_CHARS] 以内。
 * 模型偶尔会返回整句或带引号的短语，这里统一收敛成可直接显示在标签页上的短标题。
 */
private fun cleanSessionTitle(raw: String): String {
    val line = raw.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
    return line
        .trim('"', '\'', '“', '”', '‘', '’', '「', '」', '『', '』', '`', '#', '*', '《', '》')
        .removePrefix("标题：")
        .removePrefix("标题:")
        .removePrefix("Title:")
        .removePrefix("title:")
        .trim()
        .trimEnd('。', '，', '、', '！', '？', '.', ',', '!', '?')
        .trim()
        .take(TITLE_MAX_CHARS)
        .trim()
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

/** 向下展开的锚点定位：标签页右键菜单从标签下方弹出。 */
private class BelowAnchorPositionProvider(private val gapPx: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = anchorBounds.left.coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))
        val y = (anchorBounds.bottom + gapPx)
            .coerceAtMost(maxOf(gapPx, windowSize.height - popupContentSize.height - gapPx))
        return IntOffset(x, y)
    }
}

/**
 * 输入区用的下拉选择框，带淡入 + 轻微缩放位移动画，
 * 圆角、边框、阴影与输入卡片的视觉语言保持一致。
 *
 * [above] = true 时向上展开（输入区下拉）；false 时向下展开（标签页菜单）。
 */
@Composable
private fun ComposerPopup(
    anchorWidth: Int,
    minWidth: Dp = 168.dp,
    width: Dp? = null,
    above: Boolean = true,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val gapPx = with(density) { 6.dp.roundToPx() }
    val positionProvider = remember(gapPx, above) {
        if (above) AboveAnchorPositionProvider(gapPx) else BelowAnchorPositionProvider(gapPx)
    }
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
        // 圆角取 10dp：比输入卡片（14dp）紧一档，与对话页面的 6dp 卡片形成层级，
        // 但不至于像 12dp 那样圆得脱离页面；阴影同步降到 8dp，弱化「独立窗口」的观感。
        val shape = RoundedCornerShape(10.dp)
        Column(
            Modifier
                .graphicsLayer {
                    alpha = progress.value
                    val scale = 0.94f + 0.06f * progress.value
                    scaleX = scale
                    scaleY = scale
                    translationY = (1f - progress.value) * 6.dp.toPx()
                }
                .shadow(elevation = 8.dp, shape = shape, clip = false)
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
    // 几何参数（圆角 6dp、内边距 8/6）与上面的模型项完全一致，
    // 只靠底色、虚线描边、图标与右侧提示来区分语义。
    val shape = RoundedCornerShape(6.dp)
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
 * 历史提问浮层。
 *
 * 结构：标题行（图标 + 条数）→ 分隔线 → 提问列表（可滚动）→ 底部操作提示；
 * 视觉沿用输入区弹层的语言（10dp 圆角、1dp 主题边框、8dp 阴影），
 * 列表项与模型下拉/@ 引用一致（6dp 圆角、8×6 内边距、悬停 rowHoverColor、选中强调色底 + 边框），
 * 保证三种浮层看起来是同一套控件。
 */
@Composable
private fun HistoryQuestionPopup(
    questions: List<UiItem.User>,
    selected: UiItem.User?,
    onDismiss: () -> Unit,
    onPick: (UiItem.User) -> Unit,
) {
    ComposerPopup(anchorWidth = 0, minWidth = 260.dp, width = 300.dp, onDismissRequest = onDismiss) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SvgGlyph(ComposerIcons.QUESTIONS, 13.dp, textMuted)
            Spacer(Modifier.width(6.dp))
            BasicText("历史提问", style = TextStyle(fontSize = 11.sp, color = textMuted))
            Spacer(Modifier.weight(1f))
            if (questions.isNotEmpty()) {
                BasicText("${questions.size} 条", style = TextStyle(fontSize = 10.sp, color = textMuted))
            }
        }
        PopupDivider()
        if (questions.isEmpty()) {
            // 空状态：新会话/清空后的会话还没有任何提问。
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp)) {
                BasicText("本会话还没有提问记录", style = TextStyle(fontSize = 12.sp, color = textPrimary))
                Spacer(Modifier.height(3.dp))
                BasicText(
                    text = "发送第一条提问后，就能从这里快速跳回任意一条。",
                    style = TextStyle(fontSize = 10.sp, lineHeight = 14.sp, color = textMuted),
                )
            }
            return@ComposerPopup
        }
        val listState = rememberLazyListState()
        // 展开时把当前选中项滚进视口：列表很长时也能立刻看到「我在哪」。
        LaunchedEffect(questions.size) {
            val index = questions.indexOfFirst { it === selected }
            if (index >= 0) listState.scrollToItem(index)
        }
        LazyColumn(state = listState, modifier = Modifier.heightIn(max = 260.dp)) {
            itemsIndexed(questions) { index, question ->
                HistoryQuestionRow(
                    index = index,
                    text = question.text,
                    selected = question === selected,
                    onClick = { onPick(question) },
                )
            }
        }
        BasicText(
            text = "点击跳转到该提问",
            style = TextStyle(fontSize = 10.sp, color = textMuted),
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 2.dp),
        )
    }
}

/** 历史提问列表的一行：序号 + 提问摘要 + 右侧箭头，选中项用强调色。 */
@Composable
private fun HistoryQuestionRow(
    index: Int,
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .clip(shape)
            .background(
                when {
                    selected -> accentColor.copy(alpha = 0.10f)
                    hovered -> rowHoverColor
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
            text = "${index + 1}",
            style = TextStyle(
                fontSize = 11.sp,
                color = if (selected) accentColor else textMuted,
                fontFamily = FontFamily.Monospace,
            ),
            modifier = Modifier.widthIn(min = 16.dp),
        )
        Spacer(Modifier.width(6.dp))
        BasicText(
            // 提问可能是多行：列表里压成一行摘要，完整内容在跳转后的气泡里看。
            text = questionSummary(text),
            style = TextStyle(
                fontSize = 12.sp,
                color = if (selected) accentColor else textPrimary,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(4.dp))
        SvgGlyph(ComposerIcons.CHEVRON_RIGHT, 12.dp, if (selected) accentColor else textMuted)
    }
}

/** 把多行提问压成一行摘要：折叠换行与连续空白，空白提问给占位文案。 */
private fun questionSummary(text: String): String =
    text.replace(Regex("\\s+"), " ").trim().ifBlank { "（空提问）" }

/**
 * @ 引用选择器。
 *
 * 结构：顶部搜索框 → 分隔线 → 文件列表（可滚动）→ 底部快捷键提示；
 * 与参考图相比把搜索框从底部移到了顶部，与 IDE 的 Search Everywhere / 文件选择器一致，
 * 视线先落到搜索框、再往下看结果，列表高度也不会随搜索框位置抖动。
 *
 * 视觉复用输入区弹层的语言（10dp 圆角、1dp 主题边框、8dp 阴影），
 * 列表项与模型下拉一致（6dp 圆角、8×6 内边距、悬停 rowHoverColor、选中强调色底 + 边框）。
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
    // 每次（重新）打开浮层都会重新走一次过滤：最近使用顺序因此总是最新的。
    val candidates = remember(allFiles, model.mentionQuery) {
        allFiles?.let { MentionIndex.filter(model.project, it, model.mentionQuery) }.orEmpty()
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

    /**
     * 过滤 + 排序。
     *
     * 排序规则（整张列表，不限有无关键词）：
     * 1. 主排序：最近使用时间降序 —— 取 IDE 编辑器导航历史（MRU）里的相对路径名次，
     *    名次越小越靠前；没有任何打开记录的文件统一排在已打开文件之后。
     * 2. 次排序：文件名升序（忽略大小写）。
     * 3. 兜底：完整路径升序，保证同名文件之间的顺序也确定、不随扫描顺序抖动。
     *
     * 选「文件名升序」而不是「修改时间降序」作次级依据的理由：
     * - 无打开记录的场景（刚 clone、刚重启、新建文件）本来就没有时间信号，
     *   而 mtime 会被 checkout / 构建 / 格式化整体刷新，导致列表顺序无意义地跳动；
     * - mtime 需要对每个候选文件额外 stat（上限 4000 个），跨平台精度也不一致；
     * - 用户找文件的第一心智是「我记得文件名」，词典序还与 IDE 其他列表（Search Everywhere）一致。
     *
     * 关键词非空时先按匹配度（文件名前缀 > 文件包含 > 路径包含）分档，
     * 同档内仍然按上面的规则排序，保证「搜索结果里的相对顺序」和「无关键词时的顺序」同源。
     *
     * 名次每次调用都重新读取，所以重新打开、切换会话、刷新列表都能立刻反映最新打开顺序；
     * 这里只调整顺序，不改变候选集合，选择/搜索逻辑不受影响。
     */
    fun filter(project: Project, files: List<String>, query: String, limit: Int = 80): List<String> {
        if (files.isEmpty()) return emptyList()
        val keyword = query.trim().lowercase()
        val recent = recentRank(project)
        if (keyword.isEmpty()) {
            return files.sortedWith(recentFirst(recent)).take(limit)
        }
        return files.asSequence()
            .mapNotNull { path ->
                val name = path.substringAfterLast('/').lowercase()
                val matchRank = when {
                    name.startsWith(keyword) -> 0
                    name.contains(keyword) -> 1
                    path.lowercase().contains(keyword) -> 2
                    else -> return@mapNotNull null
                }
                matchRank to path
            }
            .sortedWith(
                compareBy(
                    { it.first },
                    { recent[it.second] ?: Int.MAX_VALUE },
                    { it.second.substringAfterLast('/').lowercase() },
                    { it.second },
                ),
            )
            .map { it.second }
            .take(limit)
            .toList()
    }

    /** 最近使用在前 + 文件名升序 + 完整路径兜底，见 [filter] 的规则说明。 */
    private fun recentFirst(recent: Map<String, Int>): Comparator<String> = compareBy(
        { recent[it] ?: Int.MAX_VALUE },
        { it.substringAfterLast('/').lowercase() },
        { it },
    )

    /**
     * 最近使用名次：相对路径 → 序号（0 = 最近打开）。
     *
     * 数据来自 IDE 的编辑器导航历史，本身就是 MRU 顺序（最近打开在最前），
     * 且由 IDE 持久化，重启后仍然有效。工程外的文件（relativize 出 `..`）不参与排序。
     */
    private fun recentRank(project: Project): Map<String, Int> {
        val base = project.basePath ?: return emptyMap()
        return try {
            ApplicationManager.getApplication().runReadAction<Map<String, Int>> {
                val basePath = File(base).toPath()
                val result = HashMap<String, Int>()
                var index = 0
                EditorHistoryManager.getInstance(project).fileList.forEach { file ->
                    if (!file.isInLocalFileSystem) return@forEach
                    val relative = runCatching { basePath.relativize(File(file.path).toPath()).toString() }
                        .getOrNull()
                        ?.replace('\\', '/')
                        ?: return@forEach
                    if (relative.startsWith("..")) return@forEach
                    // 同一个文件可能在历史里出现多次，只认第一次（即最近一次）出现的位置。
                    result.putIfAbsent(relative, index++)
                }
                result
            }
        } catch (_: Exception) {
            emptyMap()
        }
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
                // 扫描结果只保证「内容完整且顺序确定」，展示用的排序（最近使用优先）
                // 交给 filter 每次展示时重算，打开顺序变了也不需要等缓存过期。
                out.sort()
                out
            }
        } catch (_: Exception) {
            emptyList()
        }
        cache[base] = Snapshot(now, files)
        return files
    }

    /**
     * 输入框里只写了 `@文件名` 时还原真实相对路径：
     * 同名候选优先取最近使用（与列表排序同源），再按路径序，结果确定。
     */
    fun resolveByName(project: Project, fileName: String): String? {
        val candidates = files(project).filter { it.substringAfterLast('/') == fileName }
        if (candidates.isEmpty()) return null
        return candidates.minWithOrNull(recentFirst(recentRank(project)))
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
    // 与消息区卡片同一套语言：圆角 6dp、悬停用 rowHoverColor。
    val shape = RoundedCornerShape(6.dp)
    val background = when {
        selected -> accentColor.copy(alpha = 0.10f)
        hovered -> rowHoverColor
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

/**
 * 对话区唯一的折叠指示器：折叠时朝右、展开后朝下，切换时带一段短旋转。
 *
 * 之前各处直接排字：“⌄”“›”“⇅” 的字形、基线、字号都跟着字体走，
 * 同一屏里会出现大小不一、方向还说不通（⇅ 表示上下）的箭头。
 * 统一成一枚 SVG：尺寸与颜色由调用方给，旋转负责表达状态。
 */
@Composable
private fun FoldChevron(expanded: Boolean, size: Dp = 12.dp, tint: Color = textMuted) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = tween(durationMillis = 120),
        label = "fold-chevron",
    )
    Box(
        Modifier.size(size).graphicsLayer { rotationZ = rotation },
        contentAlignment = Alignment.Center,
    ) {
        SvgGlyph(ComposerIcons.CHEVRON_RIGHT, size, tint)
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
internal object ComposerIcons {

    private const val STROKE = """fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round""""

    // 大圆弧（large-arc）在当前 SVG 解析器里会画歪，这里用圆 + 三次曲线拼出 @ 的外圈。
    const val AT = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><circle cx="12" cy="12" r="8.6"/><circle cx="12" cy="12" r="3.4"/><path d="M15.4 12v2.4c0 1.5 1 2.5 2.3 2.5s2.2-1 2.2-2.5V12"/></svg>"""

    const val IMAGE = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><rect x="3" y="3" width="18" height="18" rx="3"/><circle cx="8.9" cy="8.9" r="1.6"/><path d="M21 15.5 16 10.5 5.5 21"/></svg>"""

    const val BOOK = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="M2.5 4h5.5a4 4 0 0 1 4 4v13a3 3 0 0 0-3-3H2.5z"/><path d="M21.5 4H16a4 4 0 0 0-4 4v13a3 3 0 0 1 3-3h6.5z"/></svg>"""

    /** 历史提问：气泡 + 文本行，与「历史会话」（书）区分开，避免两个时钟/书本图标混淆。 */
    const val QUESTIONS = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="M20.5 14.5a2.5 2.5 0 0 1-2.5 2.5H8.5L4.5 20.5V6a2.5 2.5 0 0 1 2.5-2.5h11A2.5 2.5 0 0 1 20.5 6z"/><path d="M8 8h8"/><path d="M8 11.5h5"/></svg>"""

    const val TERMINAL = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><rect x="3" y="4" width="18" height="16" rx="4"/><path d="m7.5 10 3 2.5-3 2.5"/><path d="M12.8 15h3.7"/></svg>"""

    const val SCISSORS = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><circle cx="6" cy="6" r="2.6"/><circle cx="6" cy="18" r="2.6"/><path d="M20 4 8.3 15.7"/><path d="m14.6 14.6 5.4 5.4"/><path d="M8.3 8.3 12 12"/></svg>"""

    const val CHEVRON_DOWN = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="m6 9.5 6 6 6-6"/></svg>"""

    const val CHEVRON_RIGHT = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="m9.5 6 6 6-6 6"/></svg>"""

    /** 加号：用在「自定义模型」这类动作项上（描边更粗，缩小后依然清晰）。 */
    const val PLUS = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round"><path d="M12 5.5v13"/><path d="M5.5 12h13"/></svg>"""

    const val SEARCH = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><circle cx="10.6" cy="10.6" r="6.1"/><path d="m15.2 15.2 4.3 4.3"/></svg>"""

    /** 回车符（↵）：用在引用列表选中行的「点击后添加」提示上。 */
    const val RETURN = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="M18.5 5.5v6.5q0 3-3 3H6"/><path d="m9 11.5-3.5 3.5 3.5 3.5"/></svg>"""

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

/** 无描述性的临时文件名：单独一个词就是探针/草稿。 */
private val THROWAWAY_PROBE_NAMES = setOf("scratch", "repro", "temp", "tmp")

/**
 * 临时探针不计入变更列表。
 *
 * 模型验证一个假设时常新建 `Probe*.java`、`Scratch.kt` 或 `target/probe/` 下的复现文件，
 * 这些不是需求产物：放进工具卡与「本轮变更」后，保留/撤销会指向不该确认的东西，
 * 归档后「本轮变更 · N 个文件」也会长期偏大。只看路径与文件名，不读内容。
 */
private fun isThrowawayProbe(path: String): Boolean {
    val file = File(path)
    val absolute = runCatching { file.absolutePath }.getOrDefault(path)
    // 系统临时目录里的复现脚本本来就不属于工程。
    val tmp = System.getProperty("java.io.tmpdir")?.trimEnd(File.separatorChar).orEmpty()
    if (tmp.isNotEmpty() && absolute.startsWith(tmp + File.separator)) return true
    // 目录名就是 probe / scratch 的（如 target/probe/），整棵子树都算临时的。
    if (absolute.split(File.separatorChar).any { it.lowercase() in PROBE_DIR_SEGMENTS }) return true
    val base = file.name.substringBeforeLast('.', file.name)
    // Probe、Probe2、ProbeValidationBodyTest 都算；ProblemSolver 这类正常类名不受影响。
    if (base.startsWith("probe", ignoreCase = true)) return true
    return base.lowercase() in THROWAWAY_PROBE_NAMES
}

private val PROBE_DIR_SEGMENTS = setOf("probe", ".probe", "scratch")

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
        // 源头过滤：探针不读旧内容、不算 diff，也就不进工具卡片与待确认列表。
        if (isThrowawayProbe(absolute)) return@mapNotNull null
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
                FileChangeUi(
                    path = relative,
                    kind = FileChangeKind.DELETE,
                    added = 0,
                    removed = diff.removed,
                    diff = diff.diff,
                    oldText = oldText,
                    newText = null,
                    toolName = tool.name,
                    absolutePath = path,
                )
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
                        toolName = tool.name,
                        absolutePath = path,
                    )
                }
            }
            else -> null
        }
    }
}

/**
 * 把一次工具调用产生的变更并入汇总列表，同一个文件只保留一行：
 * 旧内容沿用最早一次的值（撤销要还原到会话开始前的状态），增删行数累加，
 * 新建后又删除的文件仍然按「新建」处理，撤销时才会把残留文件删掉。
 */
private fun mergeChanges(target: MutableList<FileChangeUi>, incoming: List<FileChangeUi>) {
    incoming.forEach { change ->
        val index = target.indexOfFirst { it.absolutePath == change.absolutePath }
        if (index < 0) {
            target += change
        } else {
            val old = target[index]
            target[index] = old.copy(
                kind = if (old.kind == FileChangeKind.CREATE) FileChangeKind.CREATE else change.kind,
                added = old.added + change.added,
                removed = old.removed + change.removed,
                diff = change.diff,
                newText = change.newText,
                toolName = change.toolName.ifBlank { old.toolName },
            )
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
        "start_process" -> "启动"
        "read_log" -> "日志"
        "stop_process" -> "停止"
        "write_file" -> "写入"
        "apply_edit" -> "编辑"
        "apply_patch" -> "编辑"
        "read_file" -> "读取"
        "list_directory" -> "目录"
        "web_search" -> "搜索"
        "search_code" -> "搜索"
        "glob_files" -> "查找"
        "find_symbol" -> "符号"
        "file_outline" -> "结构"
        "find_references" -> "引用"
        "read_diagnostics" -> "诊断"
        "run_tests" -> "测试"
        "git_info" -> "Git"
        "fetch_url" -> "抓取"
        "rename_symbol" -> "重命名"
        "library_api" -> "库 API"
        else -> name
    }

    /** 工具自带的 SVG 源码，和 Swing 版使用的是同一套 ToolIcons。 */
    fun svg(name: String): String = when (name) {
        "start_process" -> ToolIcons.START_PROCESS
        "read_log" -> ToolIcons.PROCESS_LOG
        "stop_process" -> ToolIcons.STOP_PROCESS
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
        "file_outline" -> ToolIcons.FILE_OUTLINE
        "find_references" -> ToolIcons.FIND_REFERENCES
        "read_diagnostics" -> ToolIcons.READ_DIAGNOSTICS
        "run_tests" -> ToolIcons.RUN_TESTS
        "git_info" -> ToolIcons.GIT
        "fetch_url" -> ToolIcons.FETCH_URL
        "rename_symbol" -> ToolIcons.RENAME
        "library_api" -> ToolIcons.LIBRARY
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
            // 后台进程：启动显示命令，读日志/停止显示进程 id。
            "start_process" -> str("command").replace('\n', ' ')
            "read_log", "stop_process" -> str("id")
            "web_search", "search_code" -> str("query")
            "glob_files" -> str("pattern")
            "find_symbol", "find_references" -> str("symbol")
            "file_outline" -> path.substringAfterLast('/').substringAfterLast('\\')
            "read_diagnostics" -> path.substringAfterLast('/').substringAfterLast('\\').ifBlank { "全部文件" }
            "run_tests" -> str("target").ifBlank { "全量" }
            "git_info" -> listOf(str("action").ifBlank { "status" }, path).filter { it.isNotBlank() }.joinToString(" ")
            "fetch_url" -> str("url").removePrefix("https://").removePrefix("http://").take(60)
            "rename_symbol" -> "${str("symbol")} → ${str("new_name")}"
            "library_api" -> listOf(
                str("jar").substringAfterLast('/'),
                str("class").ifBlank { str("filter") },
            ).filter { it.isNotBlank() }.joinToString(" · ").take(70)
            else -> path.ifBlank { arguments.replace(Regex("\\s+"), " ").take(80) }
        }
    }
}
