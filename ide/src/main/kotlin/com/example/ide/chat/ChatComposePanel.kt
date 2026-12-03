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
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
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
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.agent.AgentStreamEvent
import com.example.core.agent.PlanApproval
import com.example.core.agent.TaskShapePolicy
import com.example.core.agent.subagent.SubAgentRequest
import com.example.core.agent.subagent.SubAgentType
import com.example.core.llm.LlmClients
import com.example.core.llm.LlmConfig
import com.example.core.llm.LlmRetryNotice
import com.example.core.llm.LlmUsage
import com.example.core.llm.LlmProtocol
import com.example.core.message.HumanMessage
import com.example.core.message.Message
import com.example.core.message.Role
import com.example.core.tool.ToolFileChange
import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolSpec
import com.example.core.session.ChatSessionStore
import com.example.core.session.SessionChangeState
import com.example.core.session.SessionMeta
import com.example.core.session.SessionSummary
import com.example.core.session.SessionUsage
import com.example.core.session.StoredFileChange
import com.example.core.session.StoredMessage
import com.example.core.session.StoredUsage
import com.example.core.session.toMessage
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
import com.example.ide.session.ChatSessionStoreService
import com.example.ide.tools.AskUserTool
import com.example.ide.tools.ImageSupport
import com.example.ide.tools.TodoWriteTool
import com.example.ide.tools.isThrowawayProbe
import com.example.ide.tools.readFileText
import com.example.ide.tools.writableFiles
import com.example.ide.ui.SvgIcon
import com.example.ide.ui.themeColor
import com.example.ide.settings.FavoriteItem
import com.example.ide.settings.FavoriteStore
import com.example.ide.settings.GeneralSettings
import com.example.ide.settings.LlmConfigurable
import com.example.ide.settings.LlmSettings
import com.intellij.icons.AllIcons
import com.intellij.diff.DiffContentFactory
import com.intellij.diff.DiffManager
import com.intellij.diff.editor.DiffViewerVirtualFile
import com.intellij.diff.requests.SimpleDiffRequest
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.runReadAction
import com.intellij.openapi.editor.Document
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.impl.EditorHistoryManager
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.application.ApplicationManager.getApplication
import com.intellij.openapi.application.PathManager
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.util.ProgressIndicatorBase
import com.intellij.openapi.progress.Task
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.JBColor
import com.intellij.util.ui.UIUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.jewel.bridge.JewelComposePanel
import org.jetbrains.jewel.intui.markdown.bridge.ProvideMarkdownStyling
import org.jetbrains.jewel.intui.markdown.bridge.create
import org.jetbrains.jewel.intui.markdown.bridge.styling.create
import org.jetbrains.jewel.markdown.InlineMarkdown
import org.jetbrains.jewel.markdown.Markdown
import org.jetbrains.jewel.markdown.MarkdownBlock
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
import java.nio.file.Files
import java.nio.file.Paths
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64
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
     * 子代理会话窗口（编辑器页）没有面板实例，却必须和主对话共用同一份 Markdown 排版，
     * 所以把工厂放进伴生对象：两处的正文、工具卡、代码块才会是同一套字号与配色。
     */
    internal companion object {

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
    internal fun buildMarkdownStyling(): MarkdownStyling {
        // 正文/标题使用系统 UI 的中文字面（见 chatTextFontFamily）。
        // 不能直接用 FontFamily.Default：在 macOS 上它会落到 skiko 的系统回退字体，
        // 中文比浏览器/原生渲染更粗、字面更宽，和参考稿的 PingFang SC 观感对不上。
        val bodyFont = chatTextFontFamily
        // 行距对齐参考稿：13sp 正文配 21sp 行高（≈1.6 倍），比原来的 20sp 更松一档。
        // 列表的圆点/序号必须复用同一条 TextStyle：Jewel 的列表项是顶部对齐的 Row，
        // 只有字号与行高都和首行正文一致，标记才会落在同一条基线上。
        val bodyTextStyle = TextStyle(
            fontFamily = bodyFont,
            fontSize = CHAT_BODY_FONT_SIZE.sp,
            lineHeight = CHAT_BODY_LINE_HEIGHT.sp,
        )
        // 行内样式统一入口：标题的字号/字重只能靠「换掉 textStyle 的 inlines」来表达
        // （原因见下方 heading 处的注释），所以把构建过程抽成函数，正文与各级标题共用一份定义。
        fun inlinesWith(textStyle: TextStyle): InlinesStyling = InlinesStyling.create(
            textStyle = textStyle,
            // 与「过程说明」区共用同一份定义，两处的代码名词才会看起来是同一个东西。
            inlineCode = inlineCodeStyle,
            // 链接样式本身就是 chip，而不是「先画链接、再由渲染器换皮」：
            // Compose 渲染链接时会把整段链接的 SpanStyle 换成 LinkAnnotation 里那套
            // （TextAnnotatorScope.replaceStyle），所以这一层才是最终生效的样式。
            // 它同时兜住另一种链接——模型自己写出来的 `[xxx](url)`：
            // 那些链接不会被 [FilePathLinks] 改写（避免嵌套），但仍必须长得一样、不带下划线。
            link = referenceChipStyle,
            linkHovered = referenceChipHoveredStyle,
            linkPressed = referenceChipPressedStyle,
            linkFocused = referenceChipStyle,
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
        // 正文段落、列表项、标题都从这一份派生：字号/行高只有一个出处。
        val inlines = inlinesWith(bodyTextStyle)
        val codeTextStyle = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            lineHeight = 19.sp,
        )
        return MarkdownStyling.create(
            baseTextStyle = bodyTextStyle,
            editorTextStyle = codeTextStyle,
            inlinesStyling = inlines,
            // 块间距 12dp：正文里唯一的「大间隔」，段落↔段落、段落↔列表、列表↔收尾段都靠它换气。
            // 列表内部另有 itemVerticalSpacing（8dp），三档间距（行距 21sp : 条间 8dp : 块间 12dp）
            // 拉开之后，「换行 / 换条 / 换小节」才是三种可辨认的节奏。
            blockVerticalSpacing = 12.dp,
            paragraph = MarkdownStyling.Paragraph.create(inlinesStyling = inlines),
            // 标题层级：字号逐级收敛 + 字重区分；H3 与正文同字号，靠字重建立层级，
            // 这样 `### 已落地的改动` 这类小标题在长回复里能被一眼扫到。
            //
            // 字重只能经 inlinesStyling 传：bridge 的 `H1..H6.create(baseTextStyle = …)` 收下参数后
            // 直接丢弃（字节码里只有 null 检查，随后就是 `new H3(inlinesStyling, …)`，baseTextStyle
            // 一次都没读），而 H1..H6 类本身也只有 inlinesStyling 一个样式字段。继续传 baseTextStyle
            // 写 Bold 会静默失效——现象就是「标题字号对、字重却还是常规」，正文 `**小节名**`
            // 升级来的 ### 看起来和正文一样。
            heading = MarkdownStyling.Heading.create(
                h1 = MarkdownStyling.Heading.H1.create(
                    // 标题里的行内代码也要用同一套橙色：不显式传时 Jewel 会用主题默认的
                    // 等宽样式（正文色），同一个代码名词在标题里就变回灰的了。
                    inlinesStyling = inlinesWith(
                        bodyTextStyle.copy(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold),
                    ),
                    padding = PaddingValues(top = 12.dp, bottom = 4.dp),
                ),
                h2 = MarkdownStyling.Heading.H2.create(
                    inlinesStyling = inlinesWith(
                        bodyTextStyle.copy(fontSize = 14.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold),
                    ),
                    padding = PaddingValues(top = 10.dp, bottom = 3.dp),
                ),
                h3 = MarkdownStyling.Heading.H3.create(
                    inlinesStyling = inlinesWith(
                        bodyTextStyle.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = markdownHeadingAccentColor,
                        ),
                    ),
                    padding = PaddingValues(top = 8.dp, bottom = 2.dp),
                ),
                h4 = MarkdownStyling.Heading.H4.create(
                    inlinesStyling = inlinesWith(
                        bodyTextStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                    ),
                    padding = PaddingValues(top = 6.dp, bottom = 1.dp),
                ),
                h5 = MarkdownStyling.Heading.H5.create(
                    inlinesStyling = inlinesWith(
                        bodyTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                    ),
                    padding = PaddingValues(top = 4.dp),
                ),
                h6 = MarkdownStyling.Heading.H6.create(
                    inlinesStyling = inlinesWith(
                        bodyTextStyle.copy(fontSize = 12.sp, color = textMuted),
                    ),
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
                    // 条目间距 8dp：单条在窄面板里常折成 2~4 行，条间距必须明显大于行内留白，
                    // 否则「换条」和「换行」看起来一样，整段会粘连成一整片（4dp 时就是这个效果）。
                    itemVerticalSpacing = 8.dp,
                    itemVerticalSpacingTight = 4.dp,
                    padding = PaddingValues(start = 4.dp),
                ),
                unordered = MarkdownStyling.List.Unordered.create(
                    // 用与正文同字号、同行高的 “•”：圆点自身的字面设计就在首行中线附近，
                    // 指标一致后才会和文字垂直居中对齐（之前 10sp + 20sp 行高会让圆点偏高）。
                    bullet = '•',
                    // 圆点用正文色的弱一档：列表仍有层级节奏，同时保持整篇单色。
                    bulletStyle = bodyTextStyle.copy(color = textPrimary.copy(alpha = 0.7f)),
                    bulletContentGap = 9.dp,
                    // 与有序列表同一口径，见上方 itemVerticalSpacing 的说明。
                    itemVerticalSpacing = 8.dp,
                    itemVerticalSpacingTight = 4.dp,
                    padding = PaddingValues(start = 4.dp),
                ),
            ),
        )
    }
    }

    val component: JComponent = JewelComposePanel {
        // Jewel 的 Markdown 组件要求上层提供 MarkdownStyling（桥接 IDE 主题），
        // 不提供会在首帧渲染时抛 "No MarkdownStyling defined"。
        val styling = remember { buildMarkdownStyling() }
        // 只换行内渲染器：让行内代码带左右内边距，其余块级/行内行为保持默认。
        // 外面再套一层「加入输入框」：最终回答里的每一段都能整段搬进输入框继续追问。
        val blockRenderer = remember(styling) {
            AddableBlockRenderer(
                delegate = MarkdownBlockRenderer.create(styling, emptyList(), InlineCodeChipRenderer()),
                onAdd = model::addAnswerText,
            )
        }
        ProvideMarkdownStyling(project, styling, markdownBlockRenderer = blockRenderer) {
            // 对话页面整体字号（设置 → 通用）：只放大 sp 的缩放系数，density 原样不动，
            // 所以间距、卡片宽度、图标这些 dp 尺寸不受影响，布局不会跟着走形。
            // 包在最外层：正文、输入框、工具卡片、计划列表、历史浮层一起缩放。
            val baseDensity = LocalDensity.current
            val fontScale = GeneralSettings.getInstance().chatFontScale
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, baseDensity.fontScale * fontScale),
            ) {
                ChatScreen(this@ChatComposePanel, model, styling, blockRenderer)
            }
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

    /**
     * 工具窗「历史会话」入口：展开面板内的历史浮层。
     *
     * 不用 JBPopup：那里只能放一排纯文本标签，看不到会话时间与规模，也没法就地删除。
     */
    fun showHistory() = model.openHistory()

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

    /**
     * 本轮已经处理完的文件：绝对路径 → 是否保留（false 表示已撤销）。
     *
     * 汇总卡片要常驻整轮（与任务进度同一口径），处理过的文件不能再给「保留 / 撤销」，
     * 只留一行结论，所以除了待确认列表还要记住每处改动的处理结果。
     */
    val settledChanges = mutableStateMapOf<String, Boolean>()

    // -----------------------------------------------------------------------
    // 运行状态：每个会话各持一份
    // -----------------------------------------------------------------------
    // 以前这些是 ChatModel 上的全局字段（sending / sendingSessionId / agentPhase），
    // 一次只允许一个会话跑。要支持并发后必须按会话分开：否则切到别的标签页
    // 既看不见自己那轮的状态，也会把自己的状态写到别人的页面上。

    /** 本会话是否有一轮正在执行（流式输出中）。 */
    var generating by mutableStateOf(false)

    /** 排队等待执行的提问：同一会话可以连续发多条，前一轮结束后自动接上下一条。 */
    val queue = mutableStateListOf<QueuedTurn>()

    /**
     * 队列因「模型正等着用户回答」而暂停。
     *
     * 一轮以 ask_user 收尾时，队列里那些是用户在提问出现之前就写好的：直接放行会让它们
     * 被当成那张卡片的答案发出去（判据见 `awaitingAnswer`），而用户根本没回答过。
     * 暂停后队列原样保留，等用户真的回答、或点「插队」要求先跑某一条，才继续。
     */
    var pausedForAnswer by mutableStateOf(false)

    /** 当前所处阶段（仅生成中有值）；消息列表底部与状态行据此显示进度。 */
    var phase by mutableStateOf<AgentPhase?>(null)

    /**
     * agent 报上来的计划审批状态（见 [com.example.core.agent.AgentStreamEvent.PlanStateChanged]）。
     *
     * null = 这一轮还没收到过状态事件。历史会话恢复时不会有事件，此时退回
     * [awaitingApproval] 的旧判据（扫本轮的 ask_user 卡片），标题才不会错。
     * 非 null 时以它为准：它直接来自闸门，比「提问卡片到了没有」更早、更准。
     */
    var planApproval by mutableStateOf<PlanApproval?>(null)

    /**
     * plan 模式编排器当前那份计划（每行一项，带 `[ ] / [~] / [x] / [-]` 标记）。
     *
     * 为什么单独存：plan 模式的计划写在 `PlanAndExecuteState` 里，子代理拿不到
     * `todo_write`，消息流里没有那张工具卡；计划卡只能靠 [AgentStreamEvent.PlanUpdated] 喂。
     * 空串 = 本会话还没收到过编排器计划，此时计划卡退回 `todo_write` 口径（Craft 模式）。
     */
    var planItems by mutableStateOf("")

    /**
     * 请求失败、正在等待重试时的提示（null = 正常）。
     *
     * 只活到这次等待结束：文案是「N 秒后重试」，等完了就不再成立（见状态行的倒计时）。
     * 重试仍然失败时不靠它报错——那是错误气泡的事。
     */
    var retryNotice by mutableStateOf<LlmRetryNotice?>(null)

    /** 正在执行那一轮的取消句柄；null 表示当前还没有可取消的请求。 */
    var indicator: ProgressIndicator? = null

    /**
     * 掐断在飞请求的句柄（agent.cancel）：会关掉正在读的响应流。
     *
     * 与 [indicator] 两套各管一头：indicator 只在「下一个事件到达时」被检查，
     * 而等首个 token、工具执行、退避重试期间一个事件都没有，只能靠它立刻断掉。
     */
    var cancelTurn: (() -> Unit)? = null

    /** 已经点过停止、但这一轮还没收尾：状态行据此显示「正在取消」，给出即时反馈。 */
    var canceling by mutableStateOf(false)

    /**
     * 用户已经点了停止，但那一轮的任务还没拿到 indicator（启动初期或还在排队）。
     *
     * 不记下来的话，发送后立刻点停止会让取消落空，请求照跑不误。
     */
    var stopRequested: Boolean = false

    /**
     * 是否还有活：生成中或还有待跑的排队提问。发送按钮、关闭/删除拦截都看这个。
     *
     * 等用户回答而暂停的队列不算活：那时没有任何请求在跑，队列只是冻结着等回答。
     * 算进去会让界面挂着一个「停止」的语义却点不到，也会连带禁掉关闭标签。
     */
    val busy: Boolean get() = generating || (queue.isNotEmpty() && !pausedForAnswer)

    /**
     * 跑完了一轮、但用户还没切过来看：标签上亮一个绿点。
     *
     * 只记内存：这是「刚才那一下」的提示，重启后既没有「刚才」也没有「未读」，
     * 落盘反而会让所有历史会话一开就亮。
     * 切到该标签页即清除（见 [ChatModel.switchSession]），正在看的那页跑完不亮。
     */
    var unseenCompletion by mutableStateOf(false)
}

/**
 * 一条待发送的提问。
 *
 * 点击发送那一刻就把「输入框里的现场」全部快照下来（模式、引用路径、编辑器选区、图片），
 * 而对话历史要等到真正轮到时才读（见 `startNextTurn`）：排在前面的那条回答会进入上下文，
 * 语义与逐条手动发送完全一致。
 */
private class QueuedTurn(
    /**
     * 队列内稳定标识。
     *
     * 排队卡片按行给「插队 / 停止并插队 / 删除」：插队会重排、删除会让后面的行前移，
     * 若用下标当 key，Compose 会把重排后的行当成同一行复用，按钮的点击目标就错位了。
     */
    val id: Long,
    val text: String,
    val images: List<String>,
    /** 图片块的显示名，与 [images] 一一对应：气泡上只列名字，点开才看原图。 */
    val imageLabels: List<String>,
    val mode: String,
    /**
     * 这句是对提问卡片（ask_user）的回答。
     *
     * 只影响两件事：把那张卡片标成「已回答」，以及气泡按「回答」的样式显示（缩进 + 连接线）。
     * 轮次不受影响：一轮 = 用户发一次请求到模型给出最终回复，回答与普通提问一样是新的一轮。
     */
    val answersAskUser: Boolean = false,
    /** 引用名 → 真实路径（发送时快照）：输入框随后会被清空，解析只能靠这份副本。 */
    val mentionResolution: Map<String, String>,
    /** 输入框里还留着的文件块名字（气泡高亮用），与 [mentionResolution] 同一时刻快照。 */
    val mentionNames: List<String>,
    /** 编辑器现场（当前文件 / 选区 / 诊断），同样只在点击那一刻可靠。 */
    val editorSnapshot: TurnContextBuilder.EditorSnapshot?,
)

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

/** 消息流里的一个可视条目。工具/思考条目自带折叠状态。 */
internal sealed interface UiItem {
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
        /**
         * 图片块的显示名，与 [images] 按下标一一对应。
         *
         * 气泡不再逐张摊缩略图，只列一行文件名（见 `UserImageChips`）；缺名字的旧会话按序号兜底。
         */
        val imageLabels: List<String> = emptyList(),
        val mentions: List<String> = emptyList(),
        /**
         * 引用名 → 真实路径（发送时的快照，项目相对或绝对均可）。
         *
         * 气泡里的 `@Foo.kt` 只有文件名，工程里存在同名文件时会跳到错的地方；
         * 有这份快照就能直接按路径定位。历史会话恢复的提问没有该信息，回退按文件名查找。
         */
        val mentionPaths: Map<String, String> = emptyMap(),
        /**
         * 这句是对上一条 ask_user 的回答（点选项、卡片里自由回答、直接在底部输入框说都算）。
         *
         * 只决定显示：答案已经写在提问卡片的折叠行里（见 [AskUserCard]），
         * 所以这类消息不再画一面气泡，它带来的现场快照也改从卡片上展开（见 [UserContextButton]），
         * 避免同一句话在一屏里出现两遍。轮次不因此改变——
         * 一轮 = 用户发一次请求到模型给出最终回复，回答是这一轮的开头，不是上一轮的尾巴
         * （判据见 `awaitingAnswer`，历史恢复见 restoreAskUserAnswers）。
         */
        var answering: Boolean = false,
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
         * 本轮任务进度卡片的展开态；null 表示跟随默认：折叠。
         *
         * 与 [processExpanded] 同理挂在提问上：LazyColumn 会回收离屏条目，
         * 组件内状态会丢，历史恢复时新建 User 也天然回到默认态。
         */
        var todosExpanded: Boolean? by mutableStateOf(null)

        /**
         * 本轮变更卡片的展开态；null 表示跟随默认：折叠。
         *
         * 与 [todosExpanded] 同理挂在提问上：切会话回来、消息流回收重建都不会把用户的折叠弄丢。
         */
        var changesExpanded: Boolean? by mutableStateOf(null)

        /**
         * 本轮归档的变更清单是否展开。
         *
         * 与 [processExpanded] 同理挂在提问上：LazyColumn 会回收离屏条目，
         * 组件内状态会丢，历史恢复时新建 User 也天然回到折叠态。
         */
        var roundChangesExpanded by mutableStateOf(false)

        /**
         * 输入框上方「子代理」卡片的展开态；默认展开。
         *
         * 与 [todosExpanded] 同理挂在提问上：胶囊通常只有一两行，收起后反而要多点一次，
         * 但用户手动收起的选择要能扛住离屏回收与切会话。
         */
        var subAgentsExpanded by mutableStateOf(true)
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

    class Tool(
        val name: String,
        val arguments: String,
        override val round: Int = 0,
        /**
         * 工具调用的 id：子代理会话直接复用它当会话 id，界面卡片与落盘文件靠它对上。
         * 历史记录里也是同一条 id（见 `StoredMessage.toolCallId`）。
         */
        val callId: String = "",
    ) : UiItem {
        var result by mutableStateOf<String?>(null)
        var ok by mutableStateOf<Boolean?>(null)
        var expanded by mutableStateOf(false)

        /**
         * 用户对这个提问的回答（选项文本，或自由输入的原文）。
         *
         * 实时点击选项时写入；重新打开会话时从历史里回填（见 `restoreAskUserAnswers`）——
         * 存储里没有「点了哪个选项」这个字段，但 ask_user 结束本轮，
         * 用户的下一条消息就是答案。非空表示已回复：选项高亮、其余置灰。
         */
        var answer by mutableStateOf<String?>(null)

        /**
         * 回答这张卡片的那条用户消息；null = 还没回答。
         *
         * 实时回答与历史恢复都会挂上（见 `settlePendingAskUser` / `restoreAskUserAnswers`）。
         * 挂在这里是为了把那一轮的现场快照搬进卡片：答案不画气泡（见 [UiItem.User.answering]），
         * 快照在消息流里就没有别处可展开，只能跟着卡片走。
         */
        var answerUser by mutableStateOf<UiItem.User?>(null)

        /**
         * 提问卡片是否展开；null = 跟随默认（还没回答时摊开，回答后收成一行摘要）。
         *
         * 与 [expanded] 分开：工具卡的展开是「看入参和输出」，提问卡的展开是「回看问题与选项」，
         * 共用一个字段会让用户在别处的折叠选择串到这张卡上。
         */
        var askUserExpanded: Boolean? by mutableStateOf(null)

        val detail: String get() = ToolPresentation.detail(name, arguments)

        /** 写文件类工具的变更摘要（apply_patch 可能涉及多个文件）；执行完成后填充。 */
        var changes by mutableStateOf<List<FileChangeUi>>(emptyList())

        /**
         * 子代理改动清单的展开态；默认展开。
         *
         * 挂在工具卡上而不是组件内：LazyColumn 会回收离屏条目，
         * 组件内状态会丢，用户刚点开的清单重建后又收起了。
         */
        var changesExpanded by mutableStateOf(true)

        /** 执行前记录的「绝对路径 → 旧内容」，只在后台线程读写。 */
        var pendingFiles: Map<String, String?> = emptyMap()
    }
}

/** 写文件类工具的变更类型，用于卡片上的状态文字与配色。 */
internal enum class FileChangeKind(val label: String) {
    CREATE("新增"),
    MODIFY("修改"),
    DELETE("删除"),
}

/** 写文件类工具的变更摘要：路径、类型、增删行数、逐行 diff，以及用于 IDE Diff 视图的前后全文。 */
internal data class FileChangeUi(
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

/**
 * 落盘用量 → 展示用明细；网关没返回过 usage 时保持 null。
 *
 * 不能把全零的明细直接抛上去：明细卡片用 null 判定「无服务端数据」，
 * 才能把缓存那几行显示成「—」而不是「0」，并且总计算得回「估算值」。
 */
private fun StoredUsage.toLlmUsageOrNull(): LlmUsage? = if (!measured) null else LlmUsage(
    promptTokens = promptTokens,
    completionTokens = completionTokens,
    cachedTokens = cachedTokens,
    cacheMissTokens = cacheMissTokens,
    cacheWriteTokens = cacheWriteTokens,
    reasoningTokens = reasoningTokens,
)

/** 对话进行中的阶段；只用于底部状态提示的文案与显隐。 */
private enum class AgentPhase(val label: String) {
    WaitingModel("等待模型响应..."),
    RunningTool("工具执行中..."),

    /**
     * 派发子代理期间单独一档。
     *
     * 一个 explorer 要跑十几轮模型调用、几十次工具，整段时间都说「工具执行中」会让人
     * 以为卡住了，也不知道到底在等谁；这期间说清是子代理在跑，主对话并没有停。
     */
    RunningSubAgent("子代理执行中..."),
}

/**
 * 「N 秒后重试」在等待结束后再留一小会儿。
 *
 * 退避结束时更新状态本身是准的，但两行文字紧挨着切换会闪；多留 400ms 让用户看清楚
 * 「已经在重试了」，而不是以为提示只是跳了一下。
 */
private const val RETRY_NOTICE_LINGER_MILLIS = 400L

private class ChatModel(val project: Project) {

    // 服务本身实现了 ChatSessionStore，直接当仓库用。
    private val store: ChatSessionStore = ChatSessionStoreService.getInstance(project)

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
    private val imageChips = mutableStateMapOf<String, String>()

    /** 图片块名字；与文件块一起交给输入框做高亮与整块删除。 */
    val imageChipNames: List<String> get() = imageChips.keys.toList()

    /** 是否已经贴了图片（发送按钮的可用态据此判断）。 */
    val hasImages: Boolean get() = imageChips.isNotEmpty()

    /**
     * 加一张待发送的图片：在光标处插入 `@名字` 块，图片数据记进 [imageChips]。
     *
     * @param preferredName 选择文件时传真实文件名；粘贴截图时留空，自动编号成 `截图.png`。
     */
    fun attachImage(dataUrl: String, preferredName: String? = null) {
        if (imageChips.size >= MAX_ATTACHED_IMAGES) {
            notify("一条消息最多附 $MAX_ATTACHED_IMAGES 张图片")
            return
        }
        // 同一张图贴两次没有意义：块已经在草稿里了，直接忽略。
        if (dataUrl in imageChips.values) return
        val name = nextImageChipName(preferredName)
        imageChips[name] = dataUrl
        insertImageChip(name)
    }

    /**
     * 图片块在输入框里的显示名：优先用真实文件名，重名时追序号。
     *
     * 名字只是给人看的（发送前会从正文里摘掉），但必须唯一：
     * 块按名字定位、按名字删除，两张同名图会互相覆盖。
     */
    private fun nextImageChipName(preferred: String?): String {
        val fileName = preferred
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.takeIf { it.isNotBlank() }
            ?: "截图.png"
        val dot = fileName.lastIndexOf('.')
        val stem = (if (dot > 0) fileName.substring(0, dot) else fileName).ifBlank { "截图" }
        val ext = if (dot > 0) fileName.substring(dot) else ".png"
        var candidate = "$stem$ext"
        var index = 2
        while (candidate in imageChips) {
            candidate = "$stem-$index$ext"
            index++
        }
        return candidate
    }

    /**
     * 把图片块插到光标处（替换选区）。
     *
     * 与粘贴的落点一致：用户在哪里按的 Cmd+V，块就出现在哪里；
     * 前后补空格，块不会粘在上一句的字上，光标也有地方接着写。
     */
    private fun insertImageChip(name: String) {
        val value = input
        val text = value.text
        val start = value.selection.min.coerceIn(0, text.length)
        val end = value.selection.max.coerceIn(0, text.length)
        val prefix = if (start > 0 && !text[start - 1].isWhitespace()) " " else ""
        val suffix = if (end < text.length && text[end].isWhitespace()) "" else " "
        val block = "$prefix@$name$suffix"
        val inserted = text.substring(0, start) + block + text.substring(end)
        input = TextFieldValue(inserted, TextRange(start + block.length))
    }

    /**
     * 正文里已经没有对应块的图片数据一并丢掉。
     *
     * 块被删掉却还把图片发出去，模型会收到一张正文里毫无交代的图；
     * 名额（[MAX_ATTACHED_IMAGES]）也会被看不见的图片占住。
     */
    fun pruneImageChips() {
        if (imageChips.isEmpty()) return
        val text = input.text
        imageChips.keys.toList().forEach { name ->
            if (!text.contains("@$name")) imageChips.remove(name)
        }
    }

    /** 待发送的图片：(显示名, data URL)，只取正文里仍然留着块的那些。 */
    private fun imagesIn(text: String): List<Pair<String, String>> =
        imageChips.entries.filter { (name, _) -> text.contains("@$name") }
            .map { it.key to it.value }

    /**
     * 从正文里摘掉图片块。
     *
     * `@截图.png` 只是输入框里的占位，模型拿到的是图片本身；
     * 留着这行字会诱导它去 read_file 一个不存在的文件。
     * 插入时补的分隔空格跟着块一起走，正文里不会留下两个连续空格。
     */
    private fun textWithoutImageChips(text: String): String {
        if (imageChips.isEmpty() || text.isEmpty()) return text
        var out = text
        imageChips.keys.forEach { name ->
            val token = "@$name"
            val at = out.indexOf(token)
            if (at < 0) return@forEach
            var from = at
            var to = at + token.length
            if (out.getOrNull(to)?.isWhitespace() == true) {
                to++
            } else if (from > 0 && out[from - 1].isWhitespace()) {
                from--
            }
            out = out.removeRange(from, to)
        }
        return out.trim()
    }

    /**
     * 润色后把图片块补回新文本：润色只改文字，草稿里的图片不该跟着消失。
     */
    private fun appendImageChips(text: String): String {
        if (imageChips.isEmpty()) return text
        val missing = imageChips.keys.filterNot { text.contains("@$it") }
        if (missing.isEmpty()) return text
        return (text.trimEnd() + " " + missing.joinToString(" ") { "@$it" }).trim()
    }

    /** 文件选择器添加图片：缩放与编码统一走 [ImageSupport]，与 read_image 同一套规则。 */
    fun pickImages() {
        val chooser = JFileChooser().apply {
            isMultiSelectionEnabled = true
            dialogTitle = "选择图片"
            fileFilter = FileNameExtensionFilter(
                "图片 (${IMAGE_EXTENSIONS.joinToString(", ")})",
                *IMAGE_EXTENSIONS.toTypedArray(),
            )
        }
        if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return
        chooser.selectedFiles.forEach { file ->
            val dataUrl = runCatching { ImageSupport.toDataUrl(file.readBytes()) }.getOrNull()
            if (dataUrl == null) {
                notify("无法读取图片：${file.name}（格式不支持或已损坏）")
            } else {
                attachImage(dataUrl, file.name)
            }
        }
    }

    /**
     * 粘贴：剪贴板里有图片就接管，返回 true；纯文字粘贴返回 false，交回输入框默认处理。
     *
     * 一次粘贴可以带多张（在 Finder 里多选复制）。
     */
    fun pasteImageFromClipboard(): Boolean {
        val images = clipboardImages()
        if (images.isEmpty()) return false
        images.forEach { (dataUrl, name) -> attachImage(dataUrl, name) }
        return true
    }

    /**
     * 从剪贴板取图片：(data URL, 建议名字)。
     *
     * macOS 上图片的载体不止一种：系统截图放 TIFF（Java 映射成 [DataFlavor.imageFlavor]），
     * 而 CleanShot、微信、浏览器里复制往往只放 PNG / JPEG 的字节流。
     * 只认 imageFlavor 就会出现「明明复制了图，粘贴却什么也没发生」，所以三种依次试：
     * 位图 → PNG/JPEG 字节流 → 文件列表（Finder 里复制的图片文件，与文件选择器同一套编码）。
     */
    private fun clipboardImages(): List<Pair<String, String?>> {
        val clipboard = runCatching { Toolkit.getDefaultToolkit().systemClipboard }.getOrNull()
            ?: return emptyList()
        // 1) 位图：系统截图、预览里复制的主路径。
        try {
            if (clipboard.isDataFlavorAvailable(DataFlavor.imageFlavor)) {
                val image = clipboard.getData(DataFlavor.imageFlavor) as? java.awt.Image
                val buffered = image?.let { ImageSupport.fromAwtImage(it) }
                val dataUrl = buffered?.let { ImageSupport.toDataUrl(it) }
                if (dataUrl != null) return listOf(Pair(dataUrl, null as String?))
            }
        } catch (_: Exception) {
            // 单个格式读失败不影响后面几种，继续试。
        }
        // 2) 只放了图片字节流的应用：自己解码再走同一套缩放/编码。
        for (mime in IMAGE_CLIPBOARD_MIMES) {
            val flavor = runCatching { DataFlavor(mime) }.getOrNull() ?: continue
            try {
                if (!clipboard.isDataFlavorAvailable(flavor)) continue
                val bytes = when (val data = clipboard.getData(flavor)) {
                    is ByteArray -> data
                    is java.io.InputStream -> data.use { input -> input.readBytes() }
                    else -> null
                } ?: continue
                val dataUrl = ImageSupport.toDataUrl(bytes)
                if (dataUrl != null) return listOf(Pair(dataUrl, null as String?))
            } catch (_: Exception) {
                // 同上：换下一个 MIME。
            }
        }
        // 3) Finder 里复制的图片文件。
        val files = runCatching {
            if (!clipboard.isDataFlavorAvailable(DataFlavor.javaFileListFlavor)) {
                emptyList()
            } else {
                (clipboard.getData(DataFlavor.javaFileListFlavor) as? List<*>)
                    ?.filterIsInstance<File>()
                    .orEmpty()
            }
        }.getOrNull().orEmpty()
        val images = files.filter { it.isFile && it.extension.lowercase(Locale.ROOT) in IMAGE_EXTENSIONS }
        // 混着别的文件时不接管：用户多半是想粘贴那几个文件的路径。
        if (images.isEmpty() || images.size != files.size) return emptyList()
        return images.mapNotNull { file ->
            val dataUrl = runCatching { ImageSupport.toDataUrl(file.readBytes()) }.getOrNull()
            if (dataUrl == null) {
                notify("无法读取图片：${file.name}（格式不支持或已损坏）")
                null
            } else {
                dataUrl to file.name
            }
        }
    }

    /**
     * 右键菜单带入、尚未消费的代码选区；随下一次发送全部写进 turn_context 后清空。
     * 连续点「添加到对话」会往这里累计（同一文件同一区间只保留一份）。
     */
    private val pendingSelections = ArrayList<CodeSelection>()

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
        private set

    /** 候选归属的会话：切标签页后旧结果不能盖到新会话的输入框上。 */
    private var suggestionSessionId: String? = null

    /** 预测请求代次：新一轮发出后自增，旧请求回来的结果一律丢弃。 */
    private var suggestionGeneration = 0

    /**
     * 排队提问的自增 id。
     *
     * 只在本进程内唯一：排队卡片按它做行 key，插队重排后按钮不会错位。
     * 队列本身不落盘，重启后从 0 重新数也没有冲突。
     */
    private var nextQueuedTurnId = 0L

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
    private val usageBySession = mutableStateMapOf<String, ContextUsage>()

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
    private fun applyRestoredUsage(sessionId: String, saved: SessionUsage?) {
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
    private fun persistUsage(sessionId: String) {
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
    private val mentionResolution = HashMap<String, String>()

    /**
     * 已通过文件选择器插入的文件名，输入框据此把它们渲染成「文件块」。
     * 只认这些名字：用户手敲出来的普通文字永远不会被并进文件块。
     */
    val mentionNames: List<String> get() = mentionResolution.keys.toList()

    /** 当前运行模式：Craft（可改代码）/ Chat（只对话），同时作为 turn_context 的 Mode 字段。 */
    var mode by mutableStateOf("Craft")

    /** 已经请求过自动标题的会话 id：每个标签页最多自动生成一次，避免多轮重复请求。 */
    private val autoTitleRequested = HashSet<String>()

    private companion object {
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
    private val titleRequestInFlight = HashSet<String>()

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
    private fun applyRestoredChangeState(session: UiSession, state: SessionChangeState?) {
        if (state == null) return
        if (state.round != roundIndexOf(session)) return
        session.settledChanges.putAll(state.settled)
    }

    /** 把当前轮的结论落盘：每次保留/撤销都整份覆写，只留最近一轮。 */
    private fun persistChangeState(session: UiSession) {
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

    private fun restore(session: UiSession, stored: List<StoredMessage>) {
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
        // 完整历史（含 assistant/tool 消息）单独维护，供下一轮请求使用。
        session.messages += rebuildHistory(stored, imageUrls)
    }

    fun newSession() {
        val meta = store.createSession(ChatSessionStore.DEFAULT_TITLE)
        val session = UiSession(meta.id).also { it.title = meta.title }
        sessions += session
        switchSession(sessions.lastIndex)
        persistOpenSessions()
    }

    fun switchSession(index: Int) {
        if (index !in sessions.indices) return
        activeIndex = index
        // 切过来就算看过了：绿点表示「有结果你还没看」，不是「这个会话完成过」。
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
    fun closeSession(index: Int) {
        val session = sessions.getOrNull(index) ?: return
        if (session.busy) {
            notify("该会话正在生成回复或还有排队消息，请先停止再关闭")
            return
        }
        parkOrDelete(session)
        dropSessionTab(index)
    }

    /** 右键菜单「关闭左侧会话」：只收起当前标签左边的那些。 */
    fun closeSessionsLeftOf(index: Int) = closeSessionsMatching { it < index }

    /** 右键菜单「关闭右侧会话」。 */
    fun closeSessionsRightOf(index: Int) = closeSessionsMatching { it > index }

    /** 右键菜单「关闭所有会话」：全部收起后 [dropSessionTab] 会补一个新的空会话。 */
    fun closeAllSessions() = closeSessionsMatching { true }

    /**
     * 批量收起。
     *
     * 不逐个调 [closeSession]：那样每个「正在生成」的会话都会各弹一次提示，
     * 这里先挑出能关的，跳过的合并成一条。从后往前删，前面待删的下标不会因为
     * 后面的删除而失效。
     */
    private fun closeSessionsMatching(shouldClose: (Int) -> Boolean) {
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
    private fun parkOrDelete(session: UiSession) {
        val untouched = session.items.isEmpty() && session.messages.isEmpty() &&
            session.title == ChatSessionStore.DEFAULT_TITLE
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
    private fun dropSessionTab(index: Int) {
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
    private fun persistOpenSessions() {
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

    /** 最近一次要落盘的打开清单；后台线程取走后清空。 */
    @Volatile
    private var pendingOpenSessionIds: List<String>? = null

    /** 是否已经有一次写盘在排队：连续调用只排一次，避免同一份索引被反复重写。 */
    @Volatile
    private var openSessionFlushScheduled = false

    /**
     * 收起但仍在内存里的会话（key = 会话 id）。
     *
     * 为什么留着：从历史里重新打开时要原样恢复界面、图片缓存与「改动前全文」（撤销靠它），
     * 按磁盘内容重建会把这些丢掉。代价只是一个 UiSession 对象，与它原本在标签栏里占的一样。
     */
    private val parkedSessions = HashMap<String, UiSession>()

    /** 删除会话的全部落盘内容，并清掉按会话 id 记账的内存缓存。 */
    private fun deleteSessionFiles(sessionId: String) {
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
        private set

    fun openHistory() {
        refreshHistory()
        historyOpen = true
    }

    fun closeHistory() {
        historyOpen = false
    }

    private fun refreshHistory() {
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
    fun openHistorySession(sessionId: String) {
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
    fun deleteHistorySession(sessionId: String) {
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
    fun deleteAllHistorySessions() {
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

    /**
     * 停止当前会话的生成。
     *
     * 停止也意味着「排队的也不要了」：只取消当前一轮、把队列留着的话，
     * 取消后立刻又发下一条，看起来就是停不住。排队中的提问还没上屏
     * （见 [startNextTurn]），丢掉它们不会在消息流里留下无人回答的气泡。
     */
    fun stop() {
        val session = activeSession
        if (!session.busy) return
        cancelCurrentTurn(session)
        val dropped = session.queue.size
        session.queue.clear()
        // 队列清空后暂停也就没有意义了：下次发送必须能正常开跑。
        session.pausedForAnswer = false
        // 取消意味着不再重试：那句「N 秒后重试」立刻收回，不跟下一轮混淆。
        session.retryNotice = null
        if (dropped > 0) notify("已取消当前轮次，并清掉 $dropped 条排队消息")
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
        // 队首本来就是下一条，除非正在等回答：那时点它等于「不回答这张卡片，先跑这条」。
        if (index == 0 && !session.pausedForAnswer) return
        if (index != 0) {
            session.queue.removeAt(index)
            session.queue.add(0, turn)
        }
        // 用户明确要求先跑这一条：暂停到此为止，否则它会一直卡在队首等回答。
        session.pausedForAnswer = false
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
        if (session.generating) {
            cancelCurrentTurn(session)
        } else {
            // 没有在跑的一轮：插队本身就等于「立刻执行」，不必再取消什么。
            // 暂停中同理——用户点这一下就是要它先跑。
            session.pausedForAnswer = false
            startNextTurn(session)
        }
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
        if (session.queue.isEmpty()) session.pausedForAnswer = false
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
            activeSession.settledChanges[it.absolutePath] = true
            closeFileDiff(project, it)
            syncEditorWithDisk(it)
        }
        persistChangeState(activeSession)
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
        activeSession.settledChanges[change.absolutePath] = true
        persistChangeState(activeSession)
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

    fun showDiff(change: FileChangeUi) = openFileDiff(project, change)

    /** 落盘还原；写文件包在 WriteCommandAction 里，IDE 的本地历史才能把它记成一次可再撤销的改动。 */
    private fun applyRevert(changes: List<FileChangeUi>) {
        var reverted = 0
        var failed = 0
        val revertedPaths = HashSet<String>()
        WriteCommandAction.runWriteCommandAction(project) {
            changes.forEach { change ->
                if (revertFile(change)) {
                    reverted++
                    revertedPaths += change.absolutePath
                } else {
                    failed++
                }
            }
        }
        // 只把真正还原成功的算作已处理：失败的那几处继续留在待确认列表，用户还能再点一次。
        revertedPaths.forEach { activeSession.settledChanges[it] = false }
        activeSession.pendingChanges.removeAll { it.absolutePath in revertedPaths }
        if (revertedPaths.isNotEmpty()) persistChangeState(activeSession)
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
     * 行号模式下的粘贴：剪贴板里的代码在打开的编辑器里找到出处时，
     * 换成 `@文件名#L起-L止` 引用块插进输入框，返回 true。
     *
     * 找不到出处（从浏览器、终端里复制的文字）就提示一句并返回 false，
     * 由调用方交回输入框的默认纯文本粘贴：宁可按原样贴，也不要让 cmd+V 静默失效。
     */
    fun pasteReferenceFromClipboard(): Boolean {
        val text = clipboardText()?.trimEnd() ?: return false
        if (text.isBlank()) return false
        val source = locateClipboardSource(text)
        if (source == null) {
            notify("没能在打开的编辑器里找到剪贴板内容的出处，已按纯文本粘贴")
            return false
        }
        insertMention(source.path, source.startLine, source.endLine)
        return true
    }

    /**
     * 剪贴板里那段文字出自哪个文件的哪几行。
     *
     * 只看「当前编辑器 + 已打开的文件」：全工程搜文本要走索引，为一次粘贴付这个代价不划算，
     * 找不到就退回纯文本。文档内容都在内存里，直接在 EDT 上读即可，不必开后台线程。
     */
    private fun locateClipboardSource(text: String): ClipboardSource? {
        // 复制整行时末尾会多一个换行，而文件末尾那一行没有：去掉才能匹配上。
        val target = text.replace("\r\n", "\n").trimEnd('\n')
        if (target.isBlank()) return null
        val manager = FileEditorManager.getInstance(project)
        val documents = ArrayList<Pair<Document, VirtualFile>>()
        manager.selectedTextEditor?.let { editor ->
            editor.virtualFile?.let { documents += editor.document to it }
        }
        val documentManager = FileDocumentManager.getInstance()
        manager.openFiles.forEach { file ->
            if (documents.none { it.second == file }) {
                // 只读已经加载过的文档：为一次粘贴去加载大文件不划算。
                documentManager.getCachedDocument(file)?.let { documents += it to file }
            }
        }
        return runReadAction {
            for ((document, file) in documents) {
                val offset = document.text.indexOf(target)
                if (offset < 0) continue
                return@runReadAction ClipboardSource(
                    path = file.path,
                    startLine = document.getLineNumber(offset) + 1,
                    endLine = document.getLineNumber(offset + target.length - 1) + 1,
                )
            }
            null
        }
    }

    /** 剪贴板里的纯文字；只有图片没有文字时返回 null。 */
    private fun clipboardText(): String? = runCatching {
        val clipboard = Toolkit.getDefaultToolkit().systemClipboard
        if (clipboard.isDataFlavorAvailable(DataFlavor.stringFlavor)) {
            clipboard.getData(DataFlavor.stringFlavor) as? String
        } else {
            null
        }
    }.getOrNull()

    /**
     * 润色输入框里的提示词。
     *
     * 用当前模型做一次独立的、非流式请求：把草稿改写成更清晰、具体、可执行的提示词，
     * 结果直接回填输入框，用户可以在发送前继续修改。请求期间 [polishing] 为 true，
     * 按钮会显示转圈并禁止重复点击。
     */
    fun polishPrompt() {
        if (polishing) return
        // 只拦当前会话：别的标签页正在生成不影响这里润色草稿，
        // 否则开着一个长任务就永远没法改下一句。
        if (activeSession.generating) {
            notify("当前会话正在生成回复，请稍后再润色")
            return
        }
        val draft = inputText.trim()
        // 图片块不进润色请求：它是占位而不是文字，模型改写它只会把块拆坏。
        val draftText = textWithoutImageChips(draft)
        if (draftText.isEmpty()) {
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
                    val client = LlmClients.create(
                        LlmConfig(
                            baseUrl = profile.baseUrl,
                            apiKey = profile.apiKey,
                            model = profile.name,
                            temperature = POLISH_TEMPERATURE,
                            protocol = LlmProtocol.fromId(profile.protocol),
                        ),
                    )
                    val response = client.chat(
                        listOf(Message.system(POLISH_SYSTEM_PROMPT), Message.user(draftText)),
                    )
                    val polished = cleanPolishedText(response.content)
                    uiLater {
                        polishing = false
                        when {
                            polished.isBlank() -> notify("润色失败：模型没有返回内容")
                            // 润色期间用户又改了草稿，就不覆盖，避免丢失正在编辑的内容。
                            inputText.trim() != draft -> notify("输入已修改，本次润色结果已丢弃")
                            // 润色只改文字：草稿里的图片块要跟着回到新文本里，否则图片会被悄悄丢掉。
                            else -> {
                                val text = appendImageChips(polished)
                                input = TextFieldValue(text, TextRange(text.length))
                            }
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
     * 记一次模型调用的用量，一行一次。
     *
     * 只在这里看得出「这一次」命中多少：最终回答上的明细是整轮累加，而轮次被取消时连累加值都不会落盘。
     *
     * 带会话短 id：多个标签页可以同时跑，只靠 `round` 归不到会话。
     * 网关没给 usage 时追加 `usage=none`：Anthropic 客户端的 usage 总是构造出来（缺字段为 0），
     * 不标一下的话 `prompt=0` 会被当成「这次请求零 token」。
     *
     * @param startedAtNanos 本次调用发出的时刻（[System.nanoTime]）；0 表示没收到开始事件。
     */
    private fun logCallUsage(sessionId: String, usage: LlmUsage?, round: Int, startedAtNanos: Long) {
        // 量耗时用单调时钟：墙钟会被校时拉一下，算出负数或跳变。
        val elapsedMs = if (startedAtNanos > 0) (System.nanoTime() - startedAtNanos) / 1_000_000 else -1L
        val unknown = usage == null || usage.promptTokens <= 0
        REQUEST_LOG.info(
            "llm call: session=${sessionId.take(8)} round=$round prompt=${usage?.promptTokens ?: 0} " +
                "cached=${usage?.cachedTokens ?: 0} miss=${usage?.resolvedCacheMissTokens ?: 0} " +
                "write=${usage?.cacheWriteTokens ?: 0} completion=${usage?.completionTokens ?: 0} " +
                "reasoning=${usage?.reasoningTokens ?: 0} ms=$elapsedMs" +
                (if (unknown) " usage=none" else ""),
        )
    }

    /**
     * 轮末预测用户下一句可能输入什么。
     *
     * 这是旁路请求：不写 session.messages、不写 usageBySession、不碰 agent 的切点，
     * 唯一目的是在缓存最热的时候（主请求刚结束）多打一次前缀，把候选留给输入框。
     *
     * 请求的 messages 直接以主请求那一份（[mainMessages]，同一个 List 对象）为底，
     * 尾部只追加本轮新增的工具/助手消息和一条常量指令：前面的字节一个都不重建，
     * 所以前缀与主请求必然一致，服务端缓存首次就能命中。
     */
    private fun requestSuggestions(
        session: UiSession,
        profile: LlmSettings.ModelProfile,
        tools: List<ToolSpec>,
        mainMessages: List<Message>,
        userMessage: Message,
    ) {
        // 临时关掉：开发期排查主请求的缓存命中时，少一条每轮必发的旁路请求。
        if (!SUGGESTIONS_ENABLED) return
        // 用户已经在写自己的下一句了，再猜一遍既无用也打扰。
        if (inputText.isNotBlank()) return
        // 队列里还有下一条：用户已经决定了下一句是什么，不必猜。
        if (session.queue.isNotEmpty()) return
        // 已经切到别的会话：这次结果注定会被丢弃，不必为没人看的对话付钱。
        if (session.id != activeSession.id) return
        val generation = ++suggestionGeneration
        // 本轮新增：主请求发出时它们还不存在，预测必须看到，否则是在半个对话上猜「下一句」。
        // 本轮起点按对象身份定位，不用下标：摘要/系统消息的过滤会让下标漂移，
        // 而这里要的恰好是「本轮 user 之后恰好追加了什么」。
        val roundStart = session.messages.indexOfFirst { it === userMessage }
        val tail = if (roundStart >= 0) session.messages.drop(roundStart + 1) else emptyList()
        ApplicationManager.getApplication().executeOnPooledThread {
            val messages = mainMessages + tail + Message.system(SUGGEST_SYSTEM_PROMPT)
            PREDICT_LOG.info(
                "predict request: main=${mainMessages.size} msgs, tail=${tail.size} msgs, " +
                    "tokens=${TokenCounter.estimate(messages, profile.name)}, " +
                    "tools=${TokenCounter.estimateTools(tools, profile.name)}",
            )
            val response = runCatching {
                LlmClients.create(
                    LlmConfig(
                        baseUrl = profile.baseUrl,
                        apiKey = profile.apiKey,
                        model = profile.name,
                        temperature = SUGGEST_TEMPERATURE,
                        timeoutSeconds = SUGGEST_TIMEOUT_SECONDS,
                        maxTokens = SUGGEST_MAX_TOKENS,
                        protocol = LlmProtocol.fromId(profile.protocol),
                    ),
                ).chat(messages, tools)
            }.getOrNull()
            val candidates = parseSuggestions(response?.content.orEmpty())
            // 候选原文只在这里可见：准确率的事后评估全靠这一行，网关不返回 usage 时也要打。
            PREDICT_LOG.info("predict candidates: $candidates")
            response?.usage?.let { usage ->
                // 缓存命中率只看这两行：cached 接近 prompt 就说明前缀真的吃到了。
                PREDICT_LOG.info(
                    "predict result: prompt=${usage.promptTokens} cached=${usage.cachedTokens} " +
                        "completion=${usage.completionTokens} candidates=${candidates.size}",
                )
            }
            uiLater {
                if (generation != suggestionGeneration) return@uiLater
                if (session.id != activeSession.id) return@uiLater
                if (inputText.isNotBlank()) return@uiLater
                suggestions = candidates
                suggestionSessionId = session.id
            }
        }
    }

    /**
     * 首次提问后为当前标签页自动生成标题（不超过 15 字）。
     *
     * 只针对「标题仍是默认值 + 本会话只有一条用户消息」的情况，并且每个会话只请求一次。
     * 请求走独立后台线程、不占用 [UiSession.generating]；失败或缺 API Key 时静默保留默认标题，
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
            // 只在「第一条提问」时自动起名：回答也是一次发送，同样计入。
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
                val client = LlmClients.create(
                    LlmConfig(
                        baseUrl = profile.baseUrl,
                        apiKey = profile.apiKey,
                        model = profile.name,
                        temperature = TITLE_TEMPERATURE,
                        protocol = LlmProtocol.fromId(profile.protocol),
                    ),
                )
                cleanSessionTitle(
                    client.chat(
                        listOf(
                            Message.system(TITLE_SYSTEM_PROMPT),
                            // 引用块是上一轮的原文：标题要概括的是用户问的什么，别把标签带进去。
                            Message.user(
                                splitQuotedAnswers(firstUserText).first.take(TITLE_INPUT_CHARS)
                                    .ifBlank { firstUserText.take(TITLE_INPUT_CHARS) },
                            ),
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
    private fun settlePendingAskUser(session: UiSession, answer: String, answeredBy: UiItem.User) {
        val tool = session.items.lastOrNull {
            it is UiItem.Tool && it.name == "ask_user" && it.answer == null
        } as? UiItem.Tool ?: return
        tool.answer = askUserAnswerOf(tool, answer.trim())
        // 这句回答带着这一轮的现场快照：卡片要能展开它（答案不画气泡，别处没有入口）。
        tool.answerUser = answeredBy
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
    private fun awaitingAnswer(session: UiSession): Boolean {
        val last = session.items.lastOrNull() as? UiItem.Tool ?: return false
        return last.name == "ask_user" && last.answer == null
    }

    /**
     * 发送当前输入框里的提问。
     *
     * 不再等上一轮结束：提问先入本会话的队列，会话空闲时立刻开始，
     * 否则按顺序等前一轮收尾后自动接上（见 [startNextTurn]）。
     * 于是不同标签页可以同时跑，同一标签页也能连发多条。
     */
    fun send() {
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
        if (answers && session.pausedForAnswer) {
            session.pausedForAnswer = false
            if (session.queue.size > 1) {
                session.queue.remove(turn)
                session.queue.add(0, turn)
            }
        }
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
    private fun startNextTurn(session: UiSession) {
        if (session.generating) return
        // 暂停中只有「用户回答」或显式插队能放行（见 send / promoteQueued）：
        // 这两处会在调用前清掉标记，走到这里还挂着说明是轮末自动接队，必须忍住。
        if (session.pausedForAnswer) return
        val turn = session.queue.removeFirstOrNull() ?: return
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
    private fun runTurn(session: UiSession, turn: QueuedTurn, view: RoundView) {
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
        // 停止按钮的句柄：从这一轮开始就能断流，而不只是等下一个事件。
        session.cancelTurn = { agent.cancel() }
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
                val processRecords = mutableListOf<StoredMessage>()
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
                    runCatching {
                        store.appendMessages(
                            session.id,
                            listOf(
                                assembled.userMessage.toStored(
                                    imageNames = imageNames,
                                    imageLabels = turn.imageLabels,
                                ),
                            ),
                        )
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
                                        processRecords += StoredMessage.thinking(roundThinking.toString(), round)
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
                                            processRecords += StoredMessage.processText(roundContent.toString(), round)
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
                                    uiLater { session.planApproval = event.approval }
                                }

                                is AgentStreamEvent.PlanUpdated -> {
                                    // plan 模式的计划正文：消息流里没有 todo_write 卡，
                                    // 计划卡（输入框上方）只认这一份。
                                    uiLater { session.planItems = event.items }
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
                        // 工具结果已由 processRecords 里的 kind=tool 记录落盘（内容逐字节相同），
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
                    val tailPrompt = processRecords.lastOrNull()?.takeIf {
                        it.kind == StoredMessage.KIND_TOOL && it.toolName == "ask_user"
                    }
                    store.appendMessages(
                        session.id,
                        if (tailPrompt == null) {
                            processRecords + historyRecords
                        } else {
                            processRecords.dropLast(1) + historyRecords + tailPrompt
                        },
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
                    // 界面会补一条「已取消 / 调用失败」的气泡，历史里也必须落同一条：
                    // 用户消息在发送时就已单独落盘，这里不补，重启后这一轮只剩提问没有回答，
                    // 下一轮请求也会出现两条连续的 user 消息（且界面与磁盘两份历史对不上）。
                    // 部分正文已经落成过程说明时，历史里仍然需要这一条：过程说明不进历史。
                    val notice = if (canceled) "已取消" else "调用失败: ${e.message ?: e.javaClass.simpleName}"
                    val noticeInHistory = Message.assistant(notice)
                    processRecords += noticeInHistory.toStored(round = round)
                    if (processRecords.isNotEmpty()) {
                        runCatching { store.appendMessages(session.id, processRecords) }
                    }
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
                    uiLater {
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

    
    /**
     * 把一条提问加进消息流。
     *
     * 引用名单与真实路径都由调用方传入：[send] 会在入队后立刻清空输入框里的
     * `mentionResolution`，等真正轮到这一条时已经取不到；气泡又靠它们才能把
     * `@Foo.kt` 还原成文件块并跳到正确路径。
     */
    private fun addRound(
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

    private fun uiLater(block: () -> Unit) = SwingUtilities.invokeLater(block)

    fun notify(message: String) = notifyUser(project, message)
}

/** 顶部气泡通知：与各处的提示同一套入口，不依赖 ChatModel。 */
private fun notifyUser(project: Project, message: String) {
    ApplicationManager.getApplication().invokeLater {
        NotificationGroupManager.getInstance()
            .getNotificationGroup("Praxis")
            .createNotification(message, NotificationType.INFORMATION)
            .notify(project)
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
private val composerShell: Color get() = themeColor(0xFFF2F3F5, 0xFF2B2D30)
private val fieldBackground: Color get() = themeColor(0xFFFFFFFF, 0xFF3A3D41)
private val chipBackground: Color get() = themeColor(0xFFEDEFF2, 0xFF474A4E)
private val accentColor: Color get() = themeColor(0xFF2F6FED, 0xFF5B8CFF)
private val ringColor: Color get() = themeColor(0xFFD7D9DE, 0xFF5A5D61)

// 上下文用量的阈值配色：超过 70% 转黄、超过 90% 转红，接近窗口上限时提前预警。
private val contextWarnColor: Color get() = themeColor(0xFFB26A00, 0xFFE0A458)
private val contextDangerColor: Color get() = themeColor(0xFFB3261E, 0xFFF28B82)

// 文件变更卡片配色：新增/修改状态与 diff 的增删行。
private val changeCreateColor: Color get() = themeColor(0xFF2E7D32, 0xFF7BD88F)

/** 标签上「已完成、还没看」的绿点：与新增文件的绿同一色系，深色主题用亮绿才压得住深底。 */
private val doneDotColor: Color get() = themeColor(0xFF2E7D32, 0xFF7BD88F)
private val changeModifyColor: Color get() = themeColor(0xFFB26A00, 0xFFE0A458)
private val diffAddColor: Color get() = themeColor(0xFF1B7F3B, 0xFF6FD08C)
private val diffRemoveColor: Color get() = themeColor(0xFFB3261E, 0xFFF28B82)

// 正文 Markdown 配色：代码块/行内代码的底色与描边、链接与引用条。
private val codeBlockBackground: Color get() = themeColor(0xFFF7F8FA, 0xFF2B2D30)
private val codeBlockBorder: Color get() = themeColor(0xFFE3E5E8, 0xFF43454A)
// 行内代码的配色：沿用代码语法的橙色，不另造一套颜色。
// 正文里只有两类高亮——蓝色的文件引用（能点）与橙色的代码名词（不能点），
// 颜色本身就是「能不能点」的信号，比底色更不容易漏看。
private val inlineCodeColor: Color get() = themeColor(0xFFB66900, 0xFFCC7832)

/**
 * 正文里代码名词（markdown 行内代码）的统一行内样式：等宽 + 字号降一档 + 橙色。
 *
 * 最终回复（Jewel Markdown）与过程说明（[processAnnotated]）共用这一份定义：
 * 两处都是正文，代码名词必须长成同一个样子，否则读者会以为它们是两层含义。
 *
 * 不铺底色：橙色 + 等宽已经够它从正文里跳出来，再加一层底会把行内文字拆成
 * 一个个方块，读长句时反而碎；底色留给真正需要「块感」的引用 chip。
 */
private val inlineCodeStyle: SpanStyle get() = SpanStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 12.sp,
    color = inlineCodeColor,
)

/**
 * 文件/符号引用的 chip：直接用输入框里文件块（`@Foo.kt`）那一套视觉——
 * 强调色文字 + 12% 强调色底 + Medium。同一个「文件引用」概念在两处长得一样，
 * 用户不必再分辨「哪种蓝色能点」。
 *
 * 不设字族与字号：chip 跟着正文走（与输入框里的文件块同理），
 * 不会比周围的代码名词更高或更宽。
 */
private val referenceChipStyle: SpanStyle get() =
    // 引用 chip 常常包在链接里（见 [FilePathLinks]）；
    // 显式关掉下划线，否则会变成「带下划线的文件名」。
    mentionSpanStyle().copy(textDecoration = TextDecoration.None)

/**
 * 引用 chip 的三个状态：默认 / 悬停 / 按下只差底色深浅，颜色与字重始终不变。
 *
 * 这套样式同时供两处使用：
 * - [InlineCodeChipRenderer] 把自家 scheme 的链接渲染成 chip；
 * - `buildMarkdownStyling()` 直接把它填进 InlinesStyling 的链接样式。
 * 后者是必须的：Compose 渲染链接时会把整段链接的 SpanStyle 换成 LinkAnnotation 里那套
 * （`TextAnnotatorScope.replaceStyle`），所以链接样式本身才是最终生效的那一层；
 * 只改渲染器里 push 的 SpanStyle，遇到模型自己写的 `[xxx](url)` 仍会是下划线。
 */
private val referenceChipHoveredStyle: SpanStyle get() =
    referenceChipStyle.copy(background = accentColor.copy(alpha = 0.20f))

private val referenceChipPressedStyle: SpanStyle get() =
    referenceChipStyle.copy(background = accentColor.copy(alpha = 0.26f))

private val referenceChipLinkStyles: TextLinkStyles get() = TextLinkStyles(
    style = referenceChipStyle,
    focusedStyle = referenceChipStyle,
    hoveredStyle = referenceChipHoveredStyle,
    pressedStyle = referenceChipPressedStyle,
)

/**
 * 行内渲染：文件/符号引用换成可点的文件 chip，其余行内/块级全部沿用 Jewel 默认实现。
 *
 * 只接管链接：代码名词已经是橙色等宽（见 [inlineCodeStyle]），不需要再有任何包装。
 */
private class InlineCodeChipRenderer : DefaultInlineMarkdownRenderer(emptyList()) {

    /**
     * 行内代码：显式把 [inlineCodeStyle] 压在父级样式之上，不依赖 [InlinesStyling.inlineCode]。
     *
     * Jewel 的默认实现走 `smartMerge(currentTextStyle, inlineCode)`，最终颜色受合并方向影响；
     * 后 push 一份自己的 SpanStyle，就与合并方向无关了。
     */
    override fun AnnotatedString.Builder.renderInlineCode(
        node: InlineMarkdown.Code,
        styling: InlinesStyling,
        enabled: Boolean,
        currentTextStyle: TextStyle,
    ) {
        pushStyle(currentTextStyle.toSpanStyle())
        pushStyle(inlineCodeStyle)
        append(node.content)
        pop()
        pop()
    }

    /**
     * 链接：自家 scheme（见 [FilePathLinks]）渲染成解码后的引用文字，其余链接保留自身内容。
     * 两者都挂 [referenceChipLinkStyles]，外观与输入框里的文件块一致。
     *
     * 不能调 `super.renderLink(...)`——Kotlin 不允许对「成员扩展函数」做 super 调用，
     * 所以非自家链接按 Jewel 的默认实现重走一遍：推 LinkAnnotation + 递归渲染内容。
     */
    override fun AnnotatedString.Builder.renderLink(
        node: InlineMarkdown.Link,
        styling: InlinesStyling,
        enabled: Boolean,
        onUrlClicked: ((String) -> Unit)?,
        currentTextStyle: TextStyle,
    ) {
        val listener = if (enabled && onUrlClicked != null) {
            LinkInteractionListener { onUrlClicked(node.destination) }
        } else {
            null
        }
        val label = FilePathLinks.labelOf(node.destination)
        if (label == null) {
            pushLink(LinkAnnotation.Clickable(node.destination, styling.textLinkStyles, listener))
            pushStyle(currentTextStyle.toSpanStyle())
            append(renderAsAnnotatedString(node.inlineContent, styling, enabled, onUrlClicked ?: {}))
            pop()
            pop()
            return
        }
        // 引用 chip：文字直接写解码后的引用，不走行内代码渲染——
        // 否则橙色等宽字会跟着进到链接里，与两侧文件块对不上。
        // 显示名只要文件名（带行号），完整路径在 destination 里，不会丢。
        pushLink(LinkAnnotation.Clickable(node.destination, referenceChipLinkStyles, listener))
        pushStyle(currentTextStyle.toSpanStyle())
        pushStyle(referenceChipStyle)
        append(FilePathLinks.displayOf(label))
        pop()
        pop()
        pop()
    }
}

/**
 * 引用块标签：从回答里搬进输入框的正文包在里面。
 *
 * 为什么需要它：`<user_input>` 里只有一层纯文本时，「这段是模型自己上轮说的」
 * 与「用户本人的要求」在字面上无从区分，模型容易把转载的内容当成用户的指示。
 * 标签只加在插入一侧，用户手打的文字不受影响。
 */
private const val QUOTED_ANSWER_OPEN = "<quoted_answer>"
private const val QUOTED_ANSWER_CLOSE = "</quoted_answer>"

/** 包一层引用块；换行放在标签内侧，正文与标签不会粘在同一行。 */
private fun quotedAnswerBlock(snippet: String): String =
    "$QUOTED_ANSWER_OPEN\n$snippet\n$QUOTED_ANSWER_CLOSE"

/**
 * 最终回答里「把这一段加入输入框」的开关。
 *
 * 默认关：同一个渲染器还服务设置页、帮助卡片等其它 Markdown 场景，那里不该长出按钮。
 * 只有最终回答的 Markdown 会把这块打开。
 */
private val LocalComposerAppendable = compositionLocalOf { false }

/** 段落右侧给「加入输入框」按钮留的宽度：常驻占位，悬停显隐时不挤动文字。 */
private val appendGutter: Dp = 22.dp

/**
 * 给最终回答的每个顶层块套一个「加入输入框」入口。
 *
 * 只覆盖顶层 `render(block, …)`：列表项、引用块内部的段落仍交给 Jewel 自己递归渲染，
 * 按钮的粒度和人的阅读单位对齐——一段话、一个代码块、一整个列表。
 */
private class AddableBlockRenderer(
    private val delegate: MarkdownBlockRenderer,
    private val onAdd: (String, Boolean) -> Unit,
) : MarkdownBlockRenderer by delegate {

    @Composable
    override fun render(
        block: MarkdownBlock,
        tight: Boolean,
        onUrlClick: (String) -> Unit,
        onTextClick: () -> Unit,
        modifier: Modifier,
    ) {
        // 只有最终回答里的块才值得单独搬走；别处的 Markdown 保持原样。
        val appendable = LocalComposerAppendable.current
        val text = remember(block, appendable) {
            if (appendable) blockToComposerText(block) else null
        }
        if (text.isNullOrBlank()) {
            delegate.render(block, tight, onUrlClick, onTextClick, modifier)
            return
        }
        val interaction = remember { MutableInteractionSource() }
        val hovered by interaction.collectIsHoveredAsState()
        Box(Modifier.fillMaxWidth().hoverable(interaction)) {
            // 原 modifier 交给内容而不是外层 Box：块间距、列表缩进都挂在它上面，
            // 换到外层会让每次包裹都多走一遍 padding。
            delegate.render(
                block,
                tight,
                onUrlClick,
                onTextClick,
                modifier.fillMaxWidth().padding(end = appendGutter),
            )
            // 按钮叠在块右上角：位置固定、不随段落高度变化，也不会在悬停时把文字挤走。
            AppendToComposerButton(
                text = text,
                onAdd = onAdd,
                visible = hovered,
                modifier = Modifier.align(Alignment.TopEnd),
            )
        }
    }
}

/**
 * 把一个渲染块还原成能贴进输入框的文本。
 *
 * 拿到的是解析后的模型而不是源码：`**`、`>` 这类标记已经并进节点，
 * 这里按节点重新拼一份「读起来等价」的文本；代码块取原样内容，不带围栏。
 * 返回 null 的块（分割线等）不值得单独搬走，也就不挂按钮。
 */
private fun blockToComposerText(block: MarkdownBlock): String? = when (block) {
    is MarkdownBlock.Paragraph -> inlineToComposerText(block.inlineContent)
    is MarkdownBlock.Heading -> inlineToComposerText(block.inlineContent)
    is MarkdownBlock.CodeBlock -> block.content.trimEnd()
    is MarkdownBlock.ListBlock -> block.children
        .mapNotNull { listItemToComposerText(it) }
        .joinToString("\n\n")
    is MarkdownBlock.BlockQuote -> block.children
        .mapNotNull { blockToComposerText(it) }
        .joinToString("\n\n")
    else -> null
}?.takeIf { it.isNotBlank() }

/** 列表项：内部是一串块，拼回一条（多条子块之间保留换行，不丢层级）。 */
private fun listItemToComposerText(item: MarkdownBlock.ListItem): String? = item.children
    .mapNotNull { blockToComposerText(it) }
    .takeIf { it.isNotEmpty() }
    ?.joinToString("\n")

/** 行内节点回拼：代码名词保留反引号，强调标记丢掉，链接只要文字。 */
private fun inlineToComposerText(nodes: List<InlineMarkdown>): String = buildString {
    nodes.forEach { node ->
        when (node) {
            is InlineMarkdown.Text -> append(node.content)
            is InlineMarkdown.Code -> append('`').append(node.content).append('`')
            is InlineMarkdown.Link -> append(inlineToComposerText(node.inlineContent))
            is InlineMarkdown.Emphasis -> append(inlineToComposerText(node.inlineContent))
            is InlineMarkdown.StrongEmphasis -> append(inlineToComposerText(node.inlineContent))
            is InlineMarkdown.SoftLineBreak -> append('\n')
            is InlineMarkdown.HardLineBreak -> append('\n')
            else -> Unit
        }
    }
}

/**
 * 段落右上角的「加入输入框」按钮：点开后再选去向。
 *
 * 与复制按钮同款：只在悬停时显形，隐藏时仍然占位，悬停前后段落不会跳一下。
 */
@Composable
private fun AppendToComposerButton(
    text: String,
    onAdd: (String, Boolean) -> Unit,
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var menuOpen by remember { mutableStateOf(false) }
    // 菜单开着的时候按钮必须一直可见：否则鼠标一进菜单，按钮就淡掉、菜单也跟着没了。
    val shown = visible || menuOpen
    Box(modifier) {
        TooltipBox("加入输入框", enabled = shown) {
            Box(
                Modifier
                    .alpha(if (shown) 1f else 0f)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (hovered || menuOpen) chipBackground else Color.Transparent)
                    .then(if (shown) Modifier.hoverable(interaction) else Modifier)
                    .then(
                        if (shown) Modifier.clickable { menuOpen = !menuOpen } else Modifier,
                    )
                    .padding(3.dp),
            ) {
                SvgGlyph(
                    svg = ActionIcons.APPEND,
                    size = 12.dp,
                    tint = if (menuOpen) textPrimary else textMuted,
                )
            }
        }
        if (menuOpen) {
            AppendTargetMenu(
                onDismiss = { menuOpen = false },
                onPick = { asNewSession ->
                    menuOpen = false
                    onAdd(text, asNewSession)
                },
            )
        }
    }
}

/** 两个去向：接在当前草稿后面，或者新开一个会话。 */
@Composable
private fun AppendTargetMenu(onDismiss: () -> Unit, onPick: (Boolean) -> Unit) {
    // 从按钮下方展开，视觉与输入区、标签页的弹层同一套（10dp 圆角 + 1dp 边框 + 8dp 阴影）。
    ComposerPopup(
        anchorWidth = 0,
        minWidth = 136.dp,
        width = 156.dp,
        above = false,
        onDismissRequest = onDismiss,
    ) {
        // 弹层得有自己的选区层级：Popup 会继承外层消息的 registrar，
        // 卡片文字一旦被拖进外层选区，SelectionManager 跨层级对 selectable 排序会抛
        // "layouts are not part of the same hierarchy"。
        SelectionContainer {
            Column(Modifier.fillMaxWidth()) {
                PopupItem(text = "添加到当前对话", onClick = { onPick(false) })
                PopupItem(text = "添加到新对话", onClick = { onPick(true) })
            }
        }
    }
}

/**
 * 过程说明的行内渲染：标记怎么认、怎么剥全部交给 [ChatInline]。
 *
 * 为什么不用完整的 Markdown 渲染：过程说明是流式增长的中间文本，一旦开启块级渲染
 * （标题/列表/代码块），它的视觉重量就会压过最终回复。这里只提供行内样式表，
 * 扫描逻辑不再本地重写：新增一种行内语法只需在 [processInlineStyles] 加一行。
 */
private fun processAnnotated(text: String): AnnotatedString =
    ChatInline.annotate(text, processInlineStyles())

/**
 * 过程说明认识的语法 → 样式；没列在这里的标记由 [ChatInline] 原样保留。
 *
 * 不能做成常量缓存：[inlineCodeStyle] 依赖当前主题色，缓存住会在切主题后不更新。
 */
private fun processInlineStyles(): Map<ChatInline.Kind, SpanStyle> = mapOf(
    ChatInline.Kind.CODE to inlineCodeStyle,
    ChatInline.Kind.BOLD to processBoldStyle,
)

/**
 * 过程说明的加粗：与最终回复的 strongEmphasis 同一口径。
 *
 * 必须显式绑定中文字面：只给 fontWeight 时字重是在段落基础字体上解析的，
 * 中文没有可用 Bold 时会静默降级成常规（英文却变粗），看上去像只加粗了英文。
 */
private val processBoldStyle: SpanStyle by lazy {
    SpanStyle(fontFamily = chatTextFontFamily, fontWeight = FontWeight.Bold)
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
private val revertButtonColor: Color get() = themeColor(0xFF4C4F55, 0xFF5A5D61)
private val rowHoverColor: Color get() = themeColor(0xFFF2F3F5, 0xFF393B40)

/** 对话内容区左右留白：消息列与底部状态行共用，保证左右边界严格对齐（12dp 卡片边距 + 8dp 内边距）。 */
private val chatContentPadding: Dp = 20.dp

/** 消息列的最大内容宽度：用户气泡、回答正文、工具/变更卡片共用同一列宽，宽屏下左右边界一致。 */
private val chatContentMaxWidth: Dp = 820.dp

/**
 * 子代理窗口顶部任务区的最大高度。
 *
 * 编排器下发的任务原文可能很长（任务 + 计划位置 + 已确认结论 + 相关文件 + 验证要求），
 * 全摊开会把下方过程区挤到看不见；卡片内滚动既能读完整，又不吃掉消息列的高度。
 */
private val subAgentBriefMaxHeight: Dp = 220.dp

/**
 * 折叠态露出的行数：默认只看开头三行，点「展开任务」才铺开全文。
 *
 * 之前「收起」是限高 220dp + 卡片内滚动，仍然是一整块灰色文本顶在上方，
 * 长任务一进窗口就被它的中途截断版占住。折叠到三行才是真正的收起：
 * 先看到「它在做什么」，要细节再展开。
 */
private const val SUB_AGENT_BRIEF_COLLAPSED_LINES = 3

/**
 * 一段没有换行的长任务同样算「看不全」：三行等宽 11sp 约 150 个字符，
 * 超过这个字数也要给展开入口，否则被截断的部分在折叠态永远读不到。
 */
private const val SUB_AGENT_BRIEF_FOLD_CHARS = 150

/**
 * 折叠成一行的小卡片（总览、提问、工具、思考）共用的最小行高。
 *
 * 行里既有 12sp 文字，也有 14dp 图标和带 3dp 内边距的复制按钮（18dp）；
 * 各自按内容撑高会差出 2dp，一列卡片排下来高低不齐，这里统一到一个基准。
 */
private val summaryRowHeight: Dp = 28.dp

/**
 * 对话正文的字号与行高（sp）。
 *
 * 设置页的字号预览直接引用这两个值：预览与真实渲染共用一套基准，
 * 以后调正文排版时预览不会悄悄跑偏。
 */
internal const val CHAT_BODY_FONT_SIZE = 13f
internal const val CHAT_BODY_LINE_HEIGHT = 21f

/** 次要信息（工具卡片、计划行、状态行）的字号，同样给设置页的预览引用。 */
internal const val CHAT_META_FONT_SIZE = 12f

@Composable
private fun ChatScreen(
    panel: ChatComposePanel,
    model: ChatModel,
    styling: MarkdownStyling,
    renderer: MarkdownBlockRenderer,
) {
    // 渲染前按「轮次分块」重排：每轮内部 深度思考 → 过程说明 → 工具调用，
    // 最终返回统一收在整段回答末尾；多轮事件交叉到达、历史恢复顺序不一致都会被纠正。
    // 没有任何文字输出的回答块直接不参与渲染：它仍会带出「过程说明」小标题和条目间距，
    // 视觉上就是一块空白；流式刚开始的空占位同理。
    val session = model.activeSession
    // 这两个变换按消息总数 O(n) 走，而原先直接写在组合体内：切标签、改折叠态、
    // 甚至输入框敲一个字都会重跑一遍。用 derivedStateOf 缓存结果——
    // 它只订阅 lambda 里真正读到的 state（items 的结构、以及 filterNot 读到的 text），
    // 结果没变就不会让下游重组，也不会重复分配这几个 ArrayList。
    val display by remember(session.id) {
        derivedStateOf {
            dropPlanCards(
                orderedItems(session.items)
                    .filterNot { it is UiItem.Assistant && it.text.isBlank() },
            )
        }
    }
    // 一轮结束后把过程内容（思考 / 过程说明 / 工具调用）收成一个折叠组，最终回复仍单独展示。
    // 正在流式的会话保持展开：生成过程中反复折叠既打断阅读，也会让新 token 看不见。
    // 计划与变更不再另归档块：两者都由输入框上方的卡片负责（见 [TodoProgressCard]），
    // 消息流里再留一份就是同一份东西在一屏里出现两次。
    val units by remember(session.id) {
        derivedStateOf { buildRenderUnits(display, session.generating) }
    }
    // 每个会话各自的滚动状态，初始就把首个可见项设成最后一条：打开会话时直接落在底部，
    // 不会先渲染顶部再跳下来（避免闪烁）。
    // 翻页按钮搬进输入卡片的工具行后与消息列分处两棵子树，滚动状态只能在这里持有、两边共用。
    val listState = remember(session.id) {
        // 参数依次是首个可见项下标与偏移；初始直接指向最后一条，打开即贴底。
        LazyListState((units.size - 1).coerceAtLeast(0), 0)
    }
    Box(Modifier.fillMaxSize().background(panelBackground)) {
        Column(Modifier.fillMaxSize()) {
            SessionTabs(model)
            MessageList(model, units, listState, Modifier.weight(1f), styling, renderer)
            // 对话进行中的状态提示：贴在消息区底部，随阶段实时切换，对话结束即移除。
            // 阶段与队列都存在会话上：切到别的标签页看到的永远是那一页自己的进度。
            val active = model.activeSession
            val phase = active.phase
            val retry = active.retryNotice
            // 排队数量不再拼进状态行：输入框上方的 QueuedMessageCard 是队列的唯一展示处，
            // 两处同时报数只会让同一件事在一屏里出现两次。
            val statusLabel = when {
                // 正在取消：优先于阶段显示。点击到收尾之间可能还有几秒（工具无法中断，只能等它返回），
                // 不给这句反馈，用户会以为按钮没生效而反复点。
                active.canceling -> "正在取消..."
                retry != null -> retry.describe()
                phase != null -> phase.label
                else -> null
            }
            if (statusLabel != null) {
                AgentStatusRow(statusLabel)
            }
            // 汇总卡片与消息列同宽（左右内缩 chatContentPadding），宽屏下不会比正文宽出一大截。
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = chatContentPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // 本轮派发的子代理：谁在跑、谁已经交回结论。
                SubAgentSummaryCard(model)
                // 工具调用改过文件时，汇总本轮改动（带保留/撤销）。
                FileChangeSummaryCard(model)
                // 本轮的任务进度：紧贴输入框常驻，做到哪一步不用往下翻。
                TodoProgressCard(model)
                // 排队中的提问：有就常驻在输入框正上方，没有整张卡片消失。
                QueuedMessageCard(model)
            }
            Composer(panel, model, listState)
        }
        // 历史会话浮层盖在整个对话页之上：展开时输入区与消息列表都不再接收点击。
        if (model.historyOpen) {
            SessionHistoryOverlay(model)
        }
    }
}

/**
 * 历史会话浮层。
 *
 * 结构：遮罩 → 卡片（标题行 + 搜索框 + 会话列表 + 底部提示）。
 * 视觉沿用输入区弹层：卡片 14dp 圆角 + 1dp 主题边框，列表项 6dp 圆角、悬停 rowHoverColor，
 * 当前会话用强调色标题，与标签栏的选中态一致。
 * 删除是行尾的一次点击，不做二次确认：会话都还在本地，误删的代价比多点一次低。
 */
@Composable
private fun SessionHistoryOverlay(model: ChatModel) {
    var query by remember { mutableStateOf("") }
    // 标题行的「全部删除」二次确认态：点一次换成「删除全部 / 取消」。
    // 单个会话不确认（误删代价小），一次性清空则值得多问一句。
    var confirmingAll by remember { mutableStateOf(false) }
    val keyword = query.trim()
    val listed = model.historySessions
        .filter { keyword.isEmpty() || it.title.contains(keyword, ignoreCase = true) }
    val activeId = model.activeSession.id
    // 展开即把焦点交给搜索框：输几个字就能把长列表收窄，不用先点一下输入框。
    // 等一帧再请求：焦点节点要等布局完成才绑定，过早请求会把按键留给下面的输入框。
    val searchFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { searchFocus.requestFocus() }
    }
    // 遮罩与卡片各持一份 interactionSource：卡片必须自己消费掉点击，
    // 否则点列表空白处会穿到遮罩上，把浮层关掉。
    val scrimInteraction = remember { MutableInteractionSource() }
    val cardInteraction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.22f))
            // 点遮罩关闭：与其它浮层同一套习惯，标题行右侧还留了一个「×」。
            .clickable(
                interactionSource = scrimInteraction,
                indication = null,
                onClick = model::closeHistory,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .padding(24.dp)
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .heightIn(max = 620.dp)
                .clip(RoundedCornerShape(14.dp))
                .shadow(12.dp, RoundedCornerShape(14.dp))
                .background(fieldBackground)
                .border(1.dp, borderColor, RoundedCornerShape(14.dp))
                .clickable(
                    interactionSource = cardInteraction,
                    indication = null,
                    onClick = {},
                )
                // Esc 关闭：与输入区其它浮层一致；焦点在搜索框时事件沿焦点链冒到这里。
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                        model.closeHistory()
                        true
                    } else {
                        false
                    }
                }
                .padding(top = 12.dp, bottom = 8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    "历史会话",
                    style = TextStyle(fontSize = 13.sp, color = textPrimary, fontWeight = FontWeight.SemiBold),
                )
                Spacer(Modifier.width(8.dp))
                BasicText(
                    "${model.historySessions.size} 个",
                    style = TextStyle(fontSize = 11.sp, color = textMuted),
                )
                Spacer(Modifier.weight(1f))
                // 「全部删除」只在有历史时出现：列表为空时这个按钮没有任何意义。
                if (model.historySessions.isNotEmpty()) {
                    if (confirmingAll) {
                        BasicText(
                            text = "删除全部？",
                            style = TextStyle(fontSize = 11.sp, color = contextDangerColor),
                        )
                        TooltipBox("删除全部历史会话") {
                            BasicText(
                                text = "删除",
                                style = TextStyle(
                                    fontSize = 11.sp,
                                    color = contextDangerColor,
                                    fontWeight = FontWeight.Medium,
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable {
                                        confirmingAll = false
                                        model.deleteAllHistorySessions()
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        TooltipBox("取消删除") {
                            BasicText(
                                text = "取消",
                                style = TextStyle(fontSize = 11.sp, color = textMuted),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable { confirmingAll = false }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    } else {
                        TooltipBox("删除全部历史会话") {
                            BasicText(
                                text = "全部删除",
                                style = TextStyle(fontSize = 11.sp, color = textMuted),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable { confirmingAll = true }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(2.dp))
                }
                TooltipBox("关闭历史提问") {
                    BasicText(
                        text = "×",
                        style = TextStyle(fontSize = 14.sp, color = textMuted),
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { model.closeHistory() }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(chipBackground)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                if (query.isEmpty()) {
                    BasicText("按标题搜索", style = TextStyle(fontSize = 12.sp, color = textMuted))
                }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 12.sp, color = textPrimary),
                    cursorBrush = SolidColor(textPrimary),
                    modifier = Modifier.fillMaxWidth().focusRequester(searchFocus),
                )
            }
            Spacer(Modifier.height(8.dp))
            if (listed.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 16.dp)) {
                    BasicText(
                        text = if (model.historySessions.isEmpty()) {
                            "还没有历史会话"
                        } else {
                            "没有匹配「$keyword」的会话"
                        },
                        style = TextStyle(fontSize = 12.sp, color = textPrimary),
                    )
                    Spacer(Modifier.height(3.dp))
                    BasicText(
                        text = "每次提问都按会话存在本地，重启后仍能从这里打开。",
                        style = TextStyle(fontSize = 10.sp, lineHeight = 14.sp, color = textMuted),
                    )
                }
            } else {
                // fill = false：列表短时卡片只占内容高度，不把浮层掉成满屏空白。
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    itemsIndexed(listed, key = { _, meta -> meta.id }) { _, meta ->
                        SessionHistoryRow(
                            title = meta.title.ifBlank { ChatSessionStore.DEFAULT_TITLE },
                            detail = sessionMetaDetail(meta),
                            active = meta.id == activeId,
                            onOpen = { model.openHistorySession(meta.id) },
                            onDelete = { model.deleteHistorySession(meta.id) },
                        )
                    }
                }
            }
            BasicText(
                text = "点击切换会话，右侧可删除",
                style = TextStyle(fontSize = 10.sp, color = textMuted),
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp),
            )
        }
    }
}

/**
 * 历史会话列表的一行：标题 + 时间/规模 + 行尾删除。
 *
 * [active] 为真时整行描边强调色。
 * 删除按钮平时用弱化文字色，悬停才转危险色——一屏几十行全是红字会让人以为每一行都有问题。
 */
@Composable
private fun SessionHistoryRow(
    title: String,
    detail: String,
    active: Boolean,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 1.dp)
            .clip(shape)
            .background(if (hovered) rowHoverColor else Color.Transparent)
            .then(if (active) Modifier.border(1.dp, accentColor.copy(alpha = 0.45f), shape) else Modifier)
            .hoverable(interaction)
            .clickable(onClick = onOpen)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(
                text = title,
                style = TextStyle(
                    fontSize = 12.sp,
                    color = if (active) accentColor else textPrimary,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                BasicText(
                    text = detail,
                    style = TextStyle(fontSize = 10.sp, color = textMuted),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
TooltipBox("删除这条历史会话") {
            BasicText(
                text = "删除",
                style = TextStyle(
                    fontSize = 11.sp,
                    color = if (hovered) contextDangerColor else textMuted,
                ),
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(onClick = onDelete)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

/** 历史行的第二行：「14:32 · 12 条记录」；两段都为空时整行不渲染。 */
private fun sessionMetaDetail(meta: SessionMeta): String = listOf(
    sessionTimeLabel(meta.updatedAt),
    if (meta.messageCount > 0) "${meta.messageCount} 条记录" else "",
).filter { it.isNotEmpty() }.joinToString(" · ")

/**
 * 会话时间标签：今天只给时刻，昨天带「昨天」，同年给月日，跨年补年份。
 *
 * 列表按最近更新倒序，扫一眼就能分出「刚才那轮」与「上季度那条」，
 * 不必每行都铺一遍完整日期。
 */
private fun sessionTimeLabel(millis: Long): String {
    if (millis <= 0L) return ""
    val zone = ZoneId.systemDefault()
    val time = Instant.ofEpochMilli(millis).atZone(zone)
    val today = LocalDate.now(zone)
    val date = time.toLocalDate()
    val clock = "%02d:%02d".format(time.hour, time.minute)
    return when {
        date == today -> clock
        date == today.minusDays(1) -> "昨天 $clock"
        date.year == today.year -> "${date.monthValue}月${date.dayOfMonth}日"
        else -> "${date.year}年${date.monthValue}月${date.dayOfMonth}日"
    }
}

/**
 * 对话进行中的一行状态提示：一个呼吸圆点 + 当前阶段文案。
 * 圆点用弱化的文字色做透明度脉冲，避免整行文字闪烁影响阅读；灰阶脉冲不引入强调色。
 */
@Composable
private fun AgentStatusRow(label: String) {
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
            text = label,
            style = TextStyle(fontSize = 11.sp, color = textMuted),
        )
    }
}

/**
 * 标签页行首的状态位：进行中转圈、有未查看结果时亮绿点，都没有就整格不画。
 *
 * 两者互斥：还在跑的时候没有「结果」，跑完了才谈得上「没看」。
 */
@Composable
private fun SessionTabStatusSlot(busy: Boolean, unseen: Boolean) {
    when {
        busy -> {
            // 与状态行的呼吸圆点同一套语言：灰阶、不引入强调色，避免一排标签都在抢注意力。
            val transition = rememberInfiniteTransition(label = "tab-busy")
            val angle by transition.animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 900, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "tab-busy-angle",
            )
            Canvas(Modifier.size(9.dp)) {
                val stroke = 1.5.dp.toPx()
                val inset = stroke / 2
                // 只画四分之三圈：开口那段就是「在转」的视觉线索，整圈看不出方向。
                drawArc(
                    color = textMuted,
                    startAngle = angle,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = GeometrySize(size.width - stroke, size.height - stroke),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
            Spacer(Modifier.width(4.dp))
        }
        unseen -> {
            // 实心点比转圈小一圈（6dp）：静止的图标不需要描边撑出可辨识的轮廓，
            // 与文字同高时看起来才不笨重。
            Box(
                Modifier
                    .size(6.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(doneDotColor),
            )
            Spacer(Modifier.width(5.dp))
        }
    }
}

/** 会话标签标题最多显示的字符数，超出部分用省略号收尾。 */
private const val TAB_TITLE_MAX_CHARS = 8

/**
 * 标签页标题按字符数截断。
 *
 * 只靠行宽 + [TextOverflow.Ellipsis] 截断时，实际显示几个字取决于字体与状态位宽度，
 * 同样都是中文标题有的能放下 12 个、有的只能放 7 个，一排标签参差不齐。
 * 这里先按字符数截齐，再交给文本组件做兜底省略。
 * 按 code point 计数：emoji 之类的代理对不能从中间切开。
 */
private fun tabTitle(title: String, maxChars: Int = TAB_TITLE_MAX_CHARS): String {
    if (title.codePointCount(0, title.length) <= maxChars) return title
    return title.substring(0, title.offsetByCodePoints(0, maxChars)) + "…"
}

@Composable
private fun SessionTabs(model: ChatModel) {
    // 右键菜单指向的标签页下标；-1 表示没有打开。
    var menuIndex by remember { mutableStateOf(-1) }
    // 上一次单击的标签与时刻：双击靠这两个值自己判定（理由见下面的 clickable）。
    var lastTapIndex by remember { mutableStateOf(-1) }
    var lastTapAt by remember { mutableStateOf(0L) }
    // 会话数量变化后下标可能失效，避免菜单挂在不存在的标签上（放在 effect 里，不在组合期写状态）。
    LaunchedEffect(model.sessions.size) {
        if (menuIndex >= model.sessions.size) menuIndex = -1
    }
    // 标签行自己的滚动状态：既用来把选中的会话滚进视野，也用来判断「有没有标签被挡住」。
    val tabsState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // 溢出下拉的展开态；指向箭头按钮自身，弹层贴着它右边缘展开。
    var overflowOpen by remember { mutableStateOf(false) }
    // 被横向挡住的会话下标（升序）。空 = 没有溢出，箭头不出现。
    // 用 derivedStateOf 而不是直接读 layoutInfo：滚动时 layoutInfo 每帧都变，
    // 而这里只关心「哪些下标不在可见范围内」，结果不变就不该触发重组。
    val hiddenIndices by remember(model.sessions.size) {
        derivedStateOf {
            val visible = tabsState.layoutInfo.visibleItemsInfo
            if (visible.isEmpty()) {
                emptyList()
            } else {
                val shown = visible.mapTo(HashSet()) { it.index }
                model.sessions.indices.filter { it !in shown }
            }
        }
    }
    // 会话被关掉后下标可能越界：下拉里残留的项要随会话列表一起消失。
    LaunchedEffect(model.sessions.size) {
        if (hiddenIndices.isEmpty()) overflowOpen = false
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 标签多时只让标签区横向滚动，且保持左对齐紧跟内容（fill = false），
        // 标签少时不会把整行撑成两端分布。
        // 用 LazyRow 而不是 Row + horizontalScroll：会话开得多时后者会把所有标签
        // 全部组合一遍，每次切换（activeIndex 变化）整排标签都要重组。
        LazyRow(
            state = tabsState,
            modifier = Modifier.weight(1f, fill = false),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            itemsIndexed(model.sessions, key = { _, session -> session.id }) { index, session ->
                val selected = index == model.activeIndex
                // 悬停状态提到整行：× 只在鼠标落在标签上时出现，标签平时就能少占一格宽度。
                val rowInteraction = remember { MutableInteractionSource() }
                val rowHovered by rowInteraction.collectIsHoveredAsState()
                Box {
                    Row(
                        Modifier
                            .padding(end = 3.dp)
                            .height(20.dp)
                            // 宽度上限放在整行上：文本作为普通子项只占自身宽度，
                            // 短标题时 × 紧跟标题，长标题才在剩余空间里省略。
                            // 标题已按 8 个字符截断，这里只留出「8 个中文 + 省略号 + 悬停时的 ×」的余量，
                            // 免得像素级省略在字符截断之后又咬掉一格。
                            .widthIn(max = 150.dp)
                            .clip(RoundedCornerShape(6.dp))
                            // 选中态不能只靠字重：12sp 的 SemiBold 在深色主题下几乎看不出差别，
                            // 而 cardBackground 与 panelBackground 只差一点灰，整排标签看起来一样重。
                            // 同时给三样东西——淡淡的强调色底、一圈强调色描边、强调色文字，
                            // 任何主题下都能一眼分出当前页；未选中项用次要文字色退到背景里。
                            .background(
                                if (selected) accentColor.copy(alpha = 0.14f) else Color.Transparent,
                            )
                            .then(
                                if (selected) {
                                    Modifier.border(
                                        width = 1.dp,
                                        color = accentColor.copy(alpha = 0.55f),
                                        shape = RoundedCornerShape(6.dp),
                                    )
                                } else {
                                    Modifier
                                },
                            )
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
                            // 双击必须自己判，不能用 combinedClickable 的 onDoubleClick：
                            // 只要给了 onDoubleClick，单击的 onClick 就要等双击超时（300ms）
                            // 确认没有第二次点击才回调——切会话于是平白多等 0.3 秒。
                            // clickable 的单次回调是即时的，因此切会话先落实，再回头判断是不是双击。
                            .clickable {
                                menuIndex = -1
                                val now = System.currentTimeMillis()
                                val doubleTap = index == lastTapIndex &&
                                    now - lastTapAt <= TAB_DOUBLE_TAP_MILLIS
                                lastTapIndex = if (doubleTap) -1 else index
                                lastTapAt = now
                                if (doubleTap) {
                                    model.promptRenameSession(index)
                                } else {
                                    model.switchSession(index)
                                }
                            }
                            .hoverable(rowInteraction)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // 行首状态位：进行中转圈 / 有未查看结果时绿点，都没有则不占位。
                        SessionTabStatusSlot(busy = session.busy, unseen = session.unseenCompletion)
                        BasicText(
                            text = tabTitle(session.title),
                            style = TextStyle(
                                fontSize = 12.sp,
                                // 选中态已经由强调色底 + 描边表达，标题再用强调色会和底色糊在一起：
                                // 浅色主题下蓝字压蓝底、深色主题下更明显。
                                // 这里让选中项用正文色加粗、未选中项退到次要色，
                                // 「深底亮字」的对比比「同色系叠同色系」更清楚，也和 IDE 自己的标签页一致。
                                color = if (selected) textPrimary else textMuted,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            ),
                            // 标题来自模型自动生成（≤15 字）：单行显示，超长省略，不把标签撑变形。
                            // 不再给固定宽度上限：由整行限制总宽，短标题时 × 就能紧跟标题。
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        // × 只在该行被悬停时出现：平时连占位都不留，标签因此能贴得更紧；
                        // 悬停时才补上左侧间距，避免图标与标题粘在一起。
                        if (rowHovered) {
                            Spacer(Modifier.width(2.dp))
                            SessionTabCloseButton {
                                menuIndex = -1
                                model.closeSession(index)
                            }
                        }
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
                            onCloseLeft = {
                                menuIndex = -1
                                model.closeSessionsLeftOf(index)
                            },
                            onCloseRight = {
                                menuIndex = -1
                                model.closeSessionsRightOf(index)
                            },
                            onCloseAll = {
                                menuIndex = -1
                                model.closeAllSessions()
                            },
                        )
                    }
                }
            }
        }
        // 标签被挡住时才出现：一个向下的箭头，点开列出没显示出来的会话。
        // 放在 LazyRow 之外、行尾：滚动区不把按钮一起带走，它永远贴在右端。
        if (hiddenIndices.isNotEmpty()) {
            Spacer(Modifier.width(4.dp))
            Box {
                ScrollNavButton(
                    svg = ComposerIcons.CHEVRON_DOWN,
                    hint = "还有 ${hiddenIndices.size} 个会话未显示",
                    enabled = true,
                    onClick = { overflowOpen = !overflowOpen },
                )
                if (overflowOpen) {
                    // 弹层右对齐箭头：箭头本来就在右端，左对齐会让弹层被窗口右缘夹回去。
                    SessionOverflowMenu(
                        count = hiddenIndices.size,
                        onDismiss = { overflowOpen = false },
                        items = hiddenIndices.mapNotNull { index ->
                            model.sessions.getOrNull(index)?.let { index to it.title }
                        },
                        activeIndex = model.activeIndex,
                        onPick = { index ->
                            overflowOpen = false
                            model.switchSession(index)
                            // 切过去之后把它滚进视野：否则选中的标签仍在屏幕外，
                            // 用户会以为点击没生效（标题栏、消息区都变了，却找不到那个标签）。
                            scope.launch { tabsState.animateScrollToItem(index) }
                        },
                    )
                }
            }
        }
    }
}

/**
 * 「还有 N 个会话」的下拉。
 *
 * 只列当前被横向挡住的那些：全部会话都摆出来，等于把标签栏重画一遍，
 * 而这里要回答的恰恰是「我看不见的那几个是哪些」。
 */
@Composable
private fun SessionOverflowMenu(
    count: Int,
    items: List<Pair<Int, String>>,
    activeIndex: Int,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
) {
    ComposerPopup(
        anchorWidth = 0,
        minWidth = 168.dp,
        width = 200.dp,
        above = false,
        onDismissRequest = onDismiss,
        positionProvider = RightAlignedBelowAnchorPositionProvider(),
    ) {
        BasicText(
            text = "还有 $count 个会话",
            style = TextStyle(fontSize = 11.sp, color = textMuted),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
        items.forEach { (index, title) ->
            PopupItem(
                text = title,
                selected = index == activeIndex,
                onClick = { onPick(index) },
            )
        }
    }
}

/**
 * 标签上的关闭按钮。
 *
 * 原来是一个 12sp 的「×」字形，热区只有字形本身（约 8×14dp），鼠标稍偏就点不中。
 * 这里改成固定 16dp 的方框：热区是方框整块，图标仍按 10dp 绘制，
 * 视觉大小与原来的「×」基本一致，不会让标签看起来变重。
 * 只在鼠标移到标签上时才出现（由调用方按整行悬停决定是否组合），
 * 出现时给浅底并把图标提亮，与收藏行、复制按钮同一套反馈。
 */
@Composable
private fun SessionTabCloseButton(onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    TooltipBox("关闭会话") {
        Box(
            Modifier
                .size(16.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(if (hovered) chipBackground else Color.Transparent)
                .hoverable(interaction)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            SvgGlyph(
                svg = ActionIcons.CLOSE,
                size = 11.dp,
                tint = if (hovered) textPrimary else textMuted,
            )
        }
    }
}

/** 标签页右键菜单：复用输入区弹层的视觉语言（12dp 圆角、1dp 边框、8dp 圆角的项）。 */
@Composable
private fun SessionTabMenu(
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onRegenerate: () -> Unit,
    onClose: () -> Unit,
    onCloseLeft: () -> Unit,
    onCloseRight: () -> Unit,
    onCloseAll: () -> Unit,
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
        // 标题写「关闭」而不是「删除」：这里只收起标签，会话仍在「历史会话」里，删不删由那边决定。
        PopupItem(text = "关闭会话", onClick = onClose)
        PopupItem(text = "关闭左侧会话", onClick = onCloseLeft)
        PopupItem(text = "关闭右侧会话", onClick = onCloseRight)
        PopupItem(text = "关闭所有会话", onClick = onCloseAll)
    }
}

/**
 * 把列表贴到真正的底部（主消息列与子代理对话共用）。
 *
 * 为什么不能只做 `scrollToItem(lastIndex)`：最后一项可能比视口高，那只会停在它的**顶部**。
 * 为什么不能 `scrollToItem` 后紧接一次 `scrollBy`：这一帧里末项还没被测量，越界距离会被
 * 夹成 0，`canScrollForward` 也仍是 false——旧实现据此第一轮就退出，长回复看起来就是
 * 「切过去没到底」。
 *
 * 这里的判据是「位置是否还在推进」：先等一帧让末项测出来，再反复补滚，直到某一轮位置
 * 不再变化且已经不能继续前滚。上限 [SCROLL_TO_BOTTOM_MAX_PASSES] 防止恰好停在中途时打转。
 */
private suspend fun LazyListState.scrollToTrueBottom(lastIndex: Int) {
    if (lastIndex < 0) return
    scrollToItem(lastIndex)
    var previous = -1 to -1
    var stable = 0
    for (pass in 0 until SCROLL_TO_BOTTOM_MAX_PASSES) {
        // 末项没被测量时 scrollBy 会被夹成 0，看上去就像「已经到底」：等它真正量出来再滚。
        // 加超时兜底，避免某项始终不进视口时把贴底流程挂住。
        withTimeoutOrNull(BOTTOM_MEASURE_TIMEOUT_MILLIS) {
            snapshotFlow {
                layoutInfo.visibleItemsInfo.firstOrNull { it.index == lastIndex }?.size ?: 0
            }.first { it > 0 }
        }
        scrollBy(SCROLL_TO_BOTTOM_OVERSCROLL)
        val position = firstVisibleItemIndex to firstVisibleItemScrollOffset
        // 位置连续不变且已经不能继续前滚，才认定到了真正的底部。
        stable = if (position == previous) stable + 1 else 0
        previous = position
        if (stable >= 2 && !canScrollForward) return
        withFrameNanos { }
    }
}

@Composable
private fun MessageList(
    model: ChatModel,
    units: List<RenderUnit>,
    listState: LazyListState,
    modifier: Modifier,
    styling: MarkdownStyling,
    renderer: MarkdownBlockRenderer,
) {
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
    // 贴底的目标下标要跟着内容增长：长生命周期的效果不能捕获一轮之前的 units。
    val lastUnitIndex by rememberUpdatedState(units.lastIndex)
    /**
     * 是否已经完成首次贴底。
     *
     * 首帧布局完成前不知道视口高度，先画再滚会看到「停在半空 → 跳到底」；
     * 所以在贴底前先把消息列隐藏（仍然参与布局与测量），贴好再放出来。
     * 打开会话、重启恢复、从历史里重新打开，看到的都是「一打开就在底部」。
     */
    var pinnedToBottom by remember(listState) { mutableStateOf(false) }
    // 尾条是流式回复时，文本长度变化也要跟随滚动，否则新 token 会跑到视口外。
    val tailLength = (session.items.lastOrNull { it is UiItem.Assistant } as? UiItem.Assistant)?.text?.length ?: 0
    // 是否自动跟随到底部：只有用户停留在底部时才跟随。
    // 不能用 canScrollForward 直接判断——内容一增长它立刻变 true，会误判成「用户上翻了」。
    var autoFollow by remember(listState) { mutableStateOf(true) }
    LaunchedEffect(listState) {
        // 滚动结束时再判定是否贴底：滚动过程中 canScrollForward 还在变化，容易误判。
        // 程序化滚到底部结束时 canScrollForward=false，不会误关跟随。
        //
        // 只认「滚动过又停下」这一种结束：切换会话时新列表会先报一次「不在滚动」，
        // 那时它刚按最后一项定位、canScrollForward 仍为 true，拿它判定会把新会话
        // 误标成「用户上翻了」，后半程就不再贴底——看起来就是切过去没跳到底部。
        var wasScrolling = false
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (scrolling) {
                wasScrolling = true
            } else if (wasScrolling) {
                wasScrolling = false
                autoFollow = !listState.canScrollForward
            }
        }
    }
    // 发送新消息后强制回到底部，保证自己刚发出的提问和流式回答可见。
    val scope = rememberCoroutineScope()
    // 提问卡片的两种回答入口（点选项 / 卡片里自由输入）共用一份实例：
    // 每次重组都新建会让卡片无条件重组，正在写的回答会被打断。
    val askUser = remember(model) { AskUserActions(model::answerQuestion, model::submitAnswer) }
    val scrollToBottom: suspend () -> Unit = { listState.scrollToTrueBottom(lastUnitIndex) }
    // 布局就绪的信号：既要有内容，也要有量出来的视口高度。
    // 切会话时视口高度往往与上一个会话相同，snapshotFlow 不会发射新值，
    // 只靠「高度变化」触发会让新会话整段没人贴底。
    val awaitLayout: suspend () -> Unit = {
        snapshotFlow { lastUnitIndex to listState.layoutInfo.viewportSize.height }
            .first { (last, height) -> last >= 0 && height > 0 }
        // 就绪的那一帧只完成了「最后一项」的测量，补一帧再滚才是完整高度。
        withFrameNanos { }
    }
    // 首次贴底是否已经做完。切会话时三条 effect 都会醒来，而每次 scrollToBottom 最多要
    // 8 帧「测量 + 补滚」；三条一起跑就是三倍的帧等待，实测凑出 300ms 的「点了没反应」。
    // 只让视口那条负责首次贴底，其余两条在它完成之前直接返回。
    var pinnedOnce by remember(listState) { mutableStateOf(false) }
    // 视口高度是第一帧布局之后才有的值：过早调用 scrollBy 会被当时的测量结果夹成 0，
    // 于是停在「最后一条的顶部」——最后一条越长，看起来越像「没到底」。
    // 这里把「视口高度变成非零」当作布局就绪的信号，每次变化（含首次）都重新贴底，
    // 拖大拖小工具窗时也能继续跟着底部。
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo.viewportSize.height }.collect { height ->
            if (height <= 0) return@collect
            // 布局就绪的第一次无条件贴底：切会话时 autoFollow 可能刚被上一段的滚动判定
            // 改掉，而『刚打开这一页』不存在『用户上翻过』这回事。
            val first = !pinnedToBottom
            if (first) autoFollow = true
            // 先放出内容，再补滚：贴底要等末项测量完，实测 20~40ms（2~3 帧）。
            // 以前把 alpha 绑在「贴底完成」上，这段等待就表现成切会话时的整块空白；
            // 初始 index 已经指着最后一条，早一帧显示看到的是这条消息本身，不是列表顶部。
            pinnedToBottom = true
            if (autoFollow) scrollToBottom()
            pinnedOnce = true
        }
    }
    // 兜底：进度环、面板切换等极端情况下视口可能长时间量不到高度，
    // 宁可显示在当前位置，也不能让消息区一直空白。
    LaunchedEffect(listState) {
        delay(PIN_TIMEOUT_MILLIS)
        pinnedToBottom = true
    }
    LaunchedEffect(session.id, model.scrollToBottomTick) {
        autoFollow = true
        // 切会话时这条与视口那条会同时醒来：首次贴底交给视口那条（它才是布局就绪的信号），
        // 这里只处理「用户点回到底部按钮」——那时 pinnedOnce 早已为 true。
        if (!pinnedOnce) return@LaunchedEffect
        // 切会话/发送新消息时列表可能还没测量：等到「有内容且量出视口高度」再贴底，
        // 否则越界距离会被当时的 0 高度夹掉，停在最后一项的顶部（长回复就像没到底）。
        awaitLayout()
        scrollToBottom()
    }
    // 流式输出增长会改变内容高度，跟随贴底。
    // 这里不把 session.id 当 key：切会话由上面那条 effect 负责，它已经等到布局就绪再贴底；
    // 两条一起在这里竞争反而会让切换那一帧落到「末项顶部」（内容 key 恰好也变了的时候）。
    // 但布局仍要等：内容增长后末项还没被测量，scrollToBottom 会停在它的顶部。
    LaunchedEffect(listState, units.size, tailLength) {
        if (!autoFollow) return@LaunchedEffect
        // 切会话时 listState 换成新实例，这条也会重启：首次贴底同样交给视口那条，
        // 否则又是「8 帧 × 三条」的帧等待。
        if (!pinnedOnce) return@LaunchedEffect
        awaitLayout()
        scrollToBottom()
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
        // 该轮的归档变更清单在回答之后：高亮结束再把还没露出来的那个滚进视野，
        // 已整块可见的不动，避免把刚定位到的提问又顶出屏幕。
        // （计划不用找：它就在这一轮的计划卡里，已经紧跟在提问后面。）
        val archived = units.withIndex()
            .filter { (_, unit) -> unit is RenderUnit.RoundChanges && unit.owner === target }
            .map { it.index }
        val hidden = archived.firstOrNull { index ->
            listState.layoutInfo.visibleItemsInfo.none {
                it.index == index && it.offset + it.size <= listState.layoutInfo.viewportEndOffset
            }
        }
        if (hidden != null) listState.animateScrollToItem(hidden)
        // 高亮结束后若已停在底部，恢复自动跟随。
        autoFollow = !listState.canScrollForward
    }
    // 折叠块的展开都是往自己下方追加内容：块贴着视口底边时，新增的行整段落在外，
    // 看起来就是「点了没反应」。点击那一刻不需要记什么状态，展开后只需保证
    // 「这一块的底边在视口内」：差多少就补滚多少，块在中间时不会把它顶到顶上去。
    val revealAfterExpand: (index: Int) -> Unit = { index ->
        scope.launch {
            // 展开后的高度要先进入布局，才量得出溢出多少；等过两个帧开始，
            // 中间那一帧刚好完成重组与测量。
            withFrameNanos { }
            withFrameNanos { }
            val info = listState.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.index == index }
            if (item == null) {
                // 块已经滚出视口（右侧/上方内容增长时可能出现）：直接定位到它。
                listState.animateScrollToItem(index)
            } else {
                val overflow = item.offset + item.size - info.viewportEndOffset
                if (overflow > 0) listState.animateScrollBy(overflow.toFloat())
            }
        }
    }
    LazyColumn(
        state = listState,
        // 贴底完成前不画内容：写 alpha 而不是跳过组合，列表仍需参与测量才知道真实高度。
        modifier = modifier.fillMaxSize().graphicsLayer {
            alpha = if (pinnedToBottom) 1f else 0f
        },
        contentPadding = PaddingValues(horizontal = chatContentPadding, vertical = 8.dp),
        // 内容不足一屏时整体贴底，消除底部空白；超过一屏时退化为普通顶部对齐。
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
        // 限制快速滑动的惯性，避免加速度过大时一冲到列表顶部。
        flingBehavior = BoundedFlingBehavior(),
    ) {
        // 带稳定 key：切换会话时整列内容换掉，按下标复用会把上一会话的条目状态错配过来，
        // 条目内的 remember(item.text) 缓存也随之全部失效、Markdown 重解析一遍。
        itemsIndexed(units, key = { _, unit -> unit.key }) { index, unit ->
            // 折叠组之后的条目要接住组内最后一条的上下文，轮次标题与阶段分隔线才不会错位。
            val previous = units.getOrNull(index - 1)?.lastItem
            // 消息列统一收敛到 chatContentMaxWidth 并居中：提问气泡、回答正文、工具/变更卡片
            // 共用一条列宽，宽屏下不会出现「正文居中、气泡贴面板最右」的错位。
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = chatContentMaxWidth).fillMaxWidth()) {
                    when (unit) {
                        is RenderUnit.Single -> ItemContent(
                            unit.item,
                            previous,
                            model.project,
                            styling,
                            renderer,
                            askUser,
                        )
                        is RenderUnit.Process -> ProcessGroupBlock(
                            unit,
                            previous,
                            model.project,
                            styling,
                            renderer,
                            askUser,
                        ) {
                            val expand = !unit.owner.processExpanded
                            unit.owner.processExpanded = expand
                            if (expand) revealAfterExpand(index)
                        }
                        is RenderUnit.RoundChanges -> RoundChangeBlock(unit, model.project) { expand ->
                            unit.owner.roundChangesExpanded = expand
                            if (expand) revealAfterExpand(index)
                        }
                    }
                }
            }
        }
    }
}

/**
 * 输入卡片工具行右侧的翻页按钮：左右排列，向上回最近一次提问，向下回最新内容。
 *
 * 原先浮在消息区右下角，长回答回看时总盖住最后几行；挪到工具行后位置恒定,
 * 不占正文空间，也不会随内容滚走。底色仍用输入卡片同款 fieldBackground + 细描边。
 */
@Composable
private fun ScrollNavButtons(
    canJumpUp: Boolean,
    canJumpDown: Boolean,
    onJumpUp: () -> Unit,
    onJumpDown: () -> Unit,
    modifier: Modifier = Modifier,
    /** 悬停提示与无障碍标签：主对话回到「最近一次提问」，只读窗口里回到的是「任务开头」。 */
    upHint: String = "回到最近一次提问",
    downHint: String = "回到最新内容",
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        ScrollNavButton(ComposerIcons.CHEVRON_UP, upHint, canJumpUp, onJumpUp)
        ScrollNavButton(ComposerIcons.CHEVRON_DOWN, downHint, canJumpDown, onJumpDown)
    }
}

/**
 * 翻页按钮向上的目标：本对话最新的一条提问。
 *
 * 提问永远是独立的 Single 单元，直接复用「历史提问跳转」那套滚动 + 短暂高亮，
 * 反馈语言与浮层里点选一致；答完 ask_user 的那句不算——它在消息流里没有单元
 * （答案在卡片上），跳过去只会原地不动。
 */
private fun latestQuestionOf(items: List<UiItem>): UiItem.User? =
    orderedItems(items).filterIsInstance<UiItem.User>()
        .lastOrNull { !it.answering || it.images.isNotEmpty() }

/**
 * 单个翻页按钮：24dp 小方块，与工具行图标按钮同一套状态语言。
 *
 * 不可用时只降透明度、照旧占位：两个按钮的位置固定，不会因为「到底了」就少一个，
 * 鼠标不用重新找目标。
 */
@Composable
private fun ScrollNavButton(
    svg: String,
    hint: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(6.dp)
    TooltipBox(hint) {
        Box(
            Modifier
                .size(24.dp)
                .shadow(if (hovered && enabled) 3.dp else 0.dp, shape)
                .clip(shape)
                .background(
                    when {
                        !enabled -> fieldBackground.copy(alpha = 0.55f)
                        hovered -> rowHoverColor
                        else -> fieldBackground.copy(alpha = 0.92f)
                    },
                )
                .border(1.dp, borderColor, shape)
                .hoverable(interaction)
                .clickable(
                    enabled = enabled,
                    interactionSource = interaction,
                    indication = null,
                    onClickLabel = hint,
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            SvgGlyph(
                svg,
                12.dp,
                when {
                    !enabled -> textMuted.copy(alpha = 0.35f)
                    hovered -> textPrimary
                    else -> textMuted
                },
            )
        }
    }
}

/**
 * 消息列表里的一个可渲染单元。
 *
 * 引入这层是为了「只影响展示」：session.items 的存储、顺序、数量都不变，
 * 折叠只是把若干条目在渲染时合并成一个单元，历史恢复/切换会话走的是同一条路径。
 */
internal sealed interface RenderUnit {
    /** 该单元最后一条可视条目，供下一条计算轮次标题与阶段分隔线。 */
    val lastItem: UiItem

    /**
     * LazyColumn 的稳定 key。
     *
     * 用条目对象本身（引用身份）而不是下标：切换会话时列表内容整体换掉，
     * 按下标复用会把上一会话的条目状态错配到新会话上，`remember(item.text)`
     * 的 Markdown 缓存也会全部失效重解析。对象身份在会话内稳定，跨会话天然不同。
     */
    val key: Any

    class Single(val item: UiItem) : RenderUnit {
        override val lastItem: UiItem get() = item
        override val key: Any get() = item
    }

    /** 本轮的全部过程内容：思考、过程说明、工具调用，合并为一个折叠组。 */
    class Process(
        val items: List<UiItem>,
        val owner: UiItem.User,
        val summary: String,
    ) : RenderUnit {
        override val lastItem: UiItem get() = items.last()
        // 归属提问在一轮内唯一：用它当 key，组内条目增减不会让整组重建。
        // 必须再包一层：这条提问自己也是一个 Single 单元、key 就是它本身，
        // 两个单元同时可见时裸用 owner 会撞 key（LazyColumn 抛异常，整列空白）。
        override val key: Any get() = ProcessKey(owner)
    }

    /**
     * 一轮结束时归档的文件变更：默认折叠成一行，展开后逐文件查看 Diff。
     *
     * 只在已结束的轮次上出现：当前轮由输入框上方的汇总卡片负责。
     */
    class RoundChanges(
        val owner: UiItem.User,
        val changes: List<FileChangeUi>,
        private val anchor: UiItem,
    ) : RenderUnit {
        override val lastItem: UiItem get() = anchor
        // 一轮只有一条归档：用归属提问当 key，与同轮的 Process 单元天然区分（类型不同）。
        override val key: Any get() = RoundChangesKey(owner)
    }

    /** Process 的 key 包装：同一轮的提问气泡是 Single、key 为这条 User，两者必须能区分。 */
    private data class ProcessKey(val owner: UiItem.User)

    /** RoundChanges 的 key 包装：同一轮的提问气泡与 Process 也以归属提问为身份，必须能区分。 */
    private data class RoundChangesKey(val owner: UiItem.User)
}

/**
 * 把条目流切成「提问 / 过程折叠组 / 最终回复」三类单元。
 *
 * 判定边界：一条用户提问之后、下一条提问之前为一轮；轮内 isFinal 的助手正文是最终回复，
 * 保持可见，其余（思考、过程说明、工具调用、步骤提示）全部进同一个组，不拆成多块。
 * streaming 为 true 时最后一轮不折叠——生成过程中必须实时可见。
 *
 * 一轮 = 用户发一次请求到模型给出最终回复：ask_user 的回答同样是一轮的开头，
 * 因此它和普通提问一样夺走归属，上一段的变更也随之归档。
 * 计划不归档：它只出现在输入框上方的计划卡片里（见 [dropPlanCards]）。
 */
internal fun buildRenderUnits(
    items: List<UiItem>,
    streaming: Boolean,
): List<RenderUnit> {
    if (items.isEmpty()) return emptyList()
    val result = ArrayList<RenderUnit>(items.size)
    val buffer = ArrayList<UiItem>()
    var owner: UiItem.User? = null

    /**
     * 产出一段内容。
     *
     * @param roundOver true = 这一段确实是一轮的结尾（下一条是新的提问）：除折叠组外
     *   再把变更归档成常驻块；false = 正在跑的当前轮，或轮中间的 ask_user 停顿。
     * @param live true = 正在生成的那一段：不折叠，过程要实时可见。
     */
    fun flush(roundOver: Boolean, live: Boolean) {
        if (buffer.isEmpty()) return
        if (streaming && live) {
            buffer.forEach { result += RenderUnit.Single(it) }
            buffer.clear()
            return
        }
        // 失败/取消的轮次：提示本身就是 isFinal 的助手正文（默认值），
        // 因此走 finalAnswers 分支保持可见，不会被过程组吞掉。
        // ask_user 是「在等你回答」的控件，不是可收起的执行细节：
        // 折进过程组会让问题随组一起消失。它保持独立，并且与最终回复一起按原始顺序输出：
        // 计划待确认的兜底卡片是正文之后才补上来的（见 ReActAgent 的 autoAsked），
        // 固定「提问在前」会把它排到结论上面，看起来像先问再解释。
        // 计划卡不进这里：它们已在 [dropPlanCards] 里整体摘掉，计划只在输入框上方的卡片上出现。
        fun escapesFold(item: UiItem): Boolean =
            item.isFinalAnswer() || (item is UiItem.Tool && item.name == "ask_user")

        val visible = buffer.filter { escapesFold(it) }
        val finalAnswers = buffer.filter { it.isFinalAnswer() }
        val process = buffer.filterNot { escapesFold(it) }
        // 提问卡本身也是一次模型调用（问题就写在那次调用的入参里），但它不进过程组。
        // 不把它的轮次补进摘要，就会出现「5 次模型调用」后面紧跟一行孤立的「第 6 轮」：
        // 摘要按过程条目数轮次，而这一次调用除提问卡外没有任何条目。
        // 放行到组外的计划卡同样是一次工具调用：不算进「N 次工具调用」就会少报。
        val offFold = visible.filterIsInstance<UiItem.Tool>()
        val askRounds = offFold.map { it.round }
        val user = owner
        if (process.isNotEmpty()) {
            // 没有提问的残缺段落不折叠，避免出现没有归属的摘要行。
            if (user != null) {
                // 只出正文的那一次调用没有任何过程条目，不把它的轮次补进来就会少算一次。
                val answerRound = finalAnswers.maxOfOrNull { it.round } ?: 0
                result += RenderUnit.Process(
                    process,
                    user,
                    processSummary(
                        process,
                        answerRound,
                        askRounds.maxOrNull() ?: 0,
                        offFold.size,
                    ),
                )
            } else {
                process.forEach { result += RenderUnit.Single(it) }
            }
        }
        visible.forEach { result += RenderUnit.Single(it) }
        // 已结束的轮次把变更归档成折叠块：只统计主对话自己工具卡记录的变更，
        // 保留/撤销不影响归档结果；最后一段（当前轮）不归档，交给输入框上方的卡片。
        // 子代理的改动不进来：它在自己的卡片里单独回看，混进来会被当成「本轮变更」。
        if (roundOver && user != null) {
            val archived = ArrayList<FileChangeUi>()
            buffer.filterIsInstance<UiItem.Tool>()
                .filter { it.name != SUBAGENT_TOOL }
                .forEach { mergeChanges(archived, it.changes) }
            if (archived.isNotEmpty()) {
                result += RenderUnit.RoundChanges(user, archived, buffer.last())
            }
        }
        buffer.clear()
    }

    items.forEachIndexed { _, item ->
        if (item is UiItem.User) {
            // 每条提问都是一轮的开头（ask_user 的回答也是）：先把上一段归档，再换归属。
            flush(roundOver = true, live = false)
            // 答完 ask_user 的那条消息不画气泡（答案、快照都在卡片上）：没带图片时
            // 整条不占位置——留一个空单元只会在两轮之间多出一道缝。
            if (!item.answering || item.images.isNotEmpty()) result += RenderUnit.Single(item)
            owner = item
        } else {
            buffer += item
        }
    }
    flush(roundOver = false, live = true)
    return result
}

private fun UiItem.isFinalAnswer(): Boolean = this is UiItem.Assistant && isFinal

/**
 * 摘要文案：只报有内容的类别，例如「深度思考 + 3 次模型调用 + 5 次工具调用」。
 *
 * 「模型调用」按轮次去重，而不是数中间文本：一轮里可能只思考、只请求工具，
 * 不产出任何中间文本，但每次都是实打实的一次请求。
 *
 * [answerRound] 是最终回答所在的轮次：最后一次调用常常只产出正文（无思考、无工具），
 * 不补进来就会把 7 次调用报成 6 次（重启恢复后尤其明显）。
 *
 * [askRound] 同理：提问卡不属于过程组，但它占用的那次调用照样要算一次。
 *
 * [offFoldTools] 是留在组外但仍算工具调用的卡片数（提问卡、计划卡）：
 * 它们被 [flush] 放行成独立单元，不数进来摘要就会少报。
 */
private fun processSummary(
    items: List<UiItem>,
    answerRound: Int = 0,
    askRound: Int = 0,
    offFoldTools: Int = 0,
): String {
    val hasThinking = items.any { it is UiItem.Thinking }
    val rounds = items.asSequence().map { it.round }.filter { it > 0 }.toMutableSet()
    if (answerRound > 0) rounds += answerRound
    if (askRound > 0) rounds += askRound
    val calls = rounds.size
    val tools = items.count { it is UiItem.Tool } + offFoldTools
    val parts = ArrayList<String>(3)
    if (hasThinking) parts += "深度思考"
    if (calls > 0) parts += "$calls 次模型调用"
    if (tools > 0) parts += "$tools 次工具调用"
    return if (parts.isEmpty()) "过程内容" else parts.joinToString(" + ")
}

/**
 * 单个消息条目的渲染（提问、最终回复、思考、工具、过程说明共用）。
 *
 * 从 MessageList 里抽出来，是为了让折叠组展开后复用同一套
 * 「轮次标题 + 阶段分隔线」的排版，不出现两套样式。
 */
@Composable
private fun ItemContent(
    item: UiItem,
    previous: UiItem?,
    project: Project,
    styling: MarkdownStyling,
    renderer: MarkdownBlockRenderer,
    askUser: AskUserActions,
) {
    val previousStage = previous?.let { stageOf(it) }
    val previousRound = previous?.round ?: 0
    val stage = stageOf(item)
    val round = item.round
    val isFinalAnswer = item is UiItem.Assistant && item.isFinal
    // 提问卡是「停下来等回答」的交互控件，不算过程步骤：它可能独占一次模型调用
    //（只发问题，不产思考与正文），按轮次标题渲染会在两段摘要之间冒出一行孤立的「第 6 轮」。
    // 那次调用的轮次已并入上方摘要的「N 次模型调用」，卡片自己不再打标题。
    val isAskUserCard = item is UiItem.Tool && item.name == "ask_user"
    // 每轮第一项前显示轮次标题；最终返回不参与分块，避免出现多余的轮次标题。
    val showRoundHeader = !isFinalAnswer && !isAskUserCard && round > 0 && round != previousRound
    // 每个条目是一个独立的选区容器：正文、思考、工具入参/输出都能直接拖选复制，
    // 跨条目不做选区（LazyColumn 里的离屏条目会被回收，跨条目选区无法保持）。
    SelectionContainer {
        // 用一个 Column 包住「轮次标题 + 分隔线 + 阶段小标题 + 内容」，保证纵向堆叠可控。
        // 左侧补 8dp：折叠组摘要行是「边框 + 8dp 内边距」的卡片，正文如果从 0 开始，
        // 文字就会比同一轮里折叠行的文字左出一截，看起来像「正文没有缩进」。
        // 提问卡片例外：它和总览、计划、变更这些汇总卡片一样顶到消息列两端，
        // 不跟着摘要行缩 8dp，否则同一列卡片会有一张窄出一截。
        val flushToEdges = item is UiItem.Tool && item.name == "ask_user"
        Column(Modifier.fillMaxWidth().padding(start = if (flushToEdges) 0.dp else 8.dp)) {
            if (showRoundHeader) {
                BasicText(
                    text = "第 $round 轮",
                    style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = textMuted),
                )
                Spacer(Modifier.height(4.dp))
            }
            // 阶段之间只靠这条分隔线划界，不再补「过程说明 / 工具调用」小标题：
            // 两类内容的长相（淡色中间文本、带图标的工具卡）本身就能区分。
            if (!showRoundHeader && previous != null && previousRound == round &&
                previousStage != null && stage != null && previousStage != stage
            ) {
                StageDivider()
                Spacer(Modifier.height(6.dp))
            }
            when (item) {
                is UiItem.User -> UserBubble(item, project)
                // 空的回答块已在 display 里过滤掉，这里直接渲染。
                is UiItem.Assistant -> AssistantBlock(item, project, styling, renderer)
                is UiItem.Thinking -> ThinkingBlock(item)
                is UiItem.Tool -> ToolBlock(item, project, askUser)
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
    styling: MarkdownStyling,
    renderer: MarkdownBlockRenderer,
    askUser: AskUserActions,
    onToggle: () -> Unit,
) {
    val expanded = unit.owner.processExpanded
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = summaryRowHeight)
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
                ItemContent(
                    item,
                    if (index > 0) unit.items[index - 1] else previous,
                    project,
                    styling,
                    renderer,
                    askUser,
                )
            }
        }
    }
}

/**
 * 一轮结束后归档的变更清单：默认折叠成一行，点开逐文件查看 Diff。
 *
 * 与输入框上方的汇总卡片同源（都来自工具卡片记录的真实变更），区别是不提供保留/撤销：
 * 那时文件早已落盘，这里只用于回看。展开状态挂在提问上，离屏回收后依然能保持。
 *
 * 折叠行的点击交给调用方：展开后新增的文件行在下方，需要由消息列表把它们带进视野。
 */
@Composable
private fun RoundChangeBlock(
    unit: RenderUnit.RoundChanges,
    project: Project,
    onToggle: (Boolean) -> Unit,
) {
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
                .clickable { onToggle(!expanded) }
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
            // 滚动状态要拿到手：展开某个文件的内嵌预览时，得把预览带进这块的视口。
            val listScroll = remember { ScrollState(0) }
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 200.dp)
                    .verticalScroll(listScroll),
            ) {
                unit.changes.forEach { change -> RoundChangeRow(change, project, listScroll) }
            }
        }
    }
}

/**
 * 归档变更里的一行：点击查看该文件的差异。
 *
 * 实时轮次有前后全文，默认打开 IDE 的左右对照；传 [inlineOnly]（子代理卡片、
 * 从磁盘恢复的历史记录）时只把 diff 展开在行下方，不打开一对比空内容的 Diff 页。
 *
 * 预览在行下方展开，行本身又被 200dp 的变更列裁着，所以展开后要自己把预览带进 [listScroll] 的视口。
 */
@Composable
private fun RoundChangeRow(
    change: FileChangeUi,
    project: Project,
    listScroll: ScrollState,
    inlineOnly: Boolean = !change.hasFullText,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // 没有全文 = 从磁盘恢复的历史记录：只能内嵌预览。
    var expanded by remember { mutableStateOf(false) }
    // 这一行（含展开后的预览）在变更列内容坐标里的底边与预览顶边：列滚到哪里都不影响它们。
    var bottomInContent by remember { mutableStateOf(0f) }
    var previewTop by remember { mutableStateOf(Float.MAX_VALUE) }

    // 预览是追加在行下方的：行贴着 200dp 列的底边时，点开的内容整段落在列视口外，
    // 看起来就像点不动。展开后把这行带进可见范围：只补差额，但绝不越过预览顶边——
    // diff 往往比 200dp 的列高得多，与其滚到末尾看尾巴，不如从开头读。
    LaunchedEffect(expanded) {
        if (!expanded) return@LaunchedEffect
        // 等预览的高度参与布局，量到的底边才是展开后的。
        withFrameNanos { }
        withFrameNanos { }
        val viewport = listScroll.viewportSize
        if (viewport <= 0) return@LaunchedEffect
        val target = minOf(bottomInContent - viewport, previewTop)
        if (target > listScroll.value) listScroll.animateScrollTo(target.toInt())
    }

    fun toggleDiff() {
        if (inlineOnly) expanded = !expanded else openFileDiff(project, change)
    }

    Column(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { bottomInContent = it.positionInParent().y + it.size.height },
    ) {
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
            Box(
                Modifier
                    .padding(start = 6.dp, end = 6.dp, bottom = 4.dp)
                    .onGloballyPositioned { previewTop = it.positionInParent().y },
            ) {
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
 * 收尾内容（最终返回 `isFinal` 与 ask_user 提问卡片）统一排在整段回答的最后，不属于任何轮次块。
 *
 * ask_user 卡片跟着最终返回走：它是用户要动手回答的地方，不能排在结论上面。
 * 两者之间保持原有先后——计划待确认的兜底卡片是模型给完结论才补上来的（见 ReActAgent 的 autoAsked），
 * 固定「提问在前」会把它排到那段结论之上，读起来像先问再解释。
 *
 * 以用户提问为分段边界；块内同阶段保持原有先后顺序（多个工具调用的相对次序不变）。
 */
private fun orderedItems(items: List<UiItem>): List<UiItem> {
    val result = ArrayList<UiItem>(items.size)
    val segment = ArrayList<UiItem>()

    fun isTail(item: UiItem): Boolean =
        (item is UiItem.Assistant && item.isFinal) || (item is UiItem.Tool && item.name == "ask_user")

    fun flush() {
        if (segment.isEmpty()) return
        segment.filterNot(::isTail)
            .groupBy { it.round }
            .toSortedMap()
            .forEach { (_, roundItems) ->
                ReplyStage.entries.forEach { stage ->
                    roundItems.forEach { item -> if (stageOf(item) == stage) result += item }
                }
            }
        segment.filter(::isTail).forEach { result += it }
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

/**
 * 摘掉消息流里的全部计划卡（`todo_write` 工具卡）。
 *
 * `todo_write` 是模型的进度同步工具，每推进一步都会重发整份清单：留在对话里
 * 就是同一份计划反复叠出好几张，每张还整段重列一遍。计划只该有一个去处——
 * 输入框上方那张「计划待确认 / 任务进度」卡片（见 [TodoProgressCard]），
 * 它按当前轮的最终清单渲染，也是唯一实时更新的那一份。
 *
 * 注意这里只影响渲染：`session.items` 原样保留，[currentRoundPlan] 等
 * 仍从条目里读计划，历史恢复也不受影响。
 */
private fun dropPlanCards(items: List<UiItem>): List<UiItem> =
    items.filterNot { it is UiItem.Tool && it.name == TODO_WRITE_TOOL }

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
private fun UserBubble(item: UiItem.User, project: Project) {
    // ask_user 的回答不再单独占一个气泡：答案已经写在提问卡片的折叠行里（见 [AskUserCard]），
    // 再摊一遍等于同一句话在一屏里出现两次。这条消息本身仍然留下来——
    // 它带着本轮实际注入的现场快照（快照改从提问卡片上展开），回答时附带的图片也只在这里。
    if (item.answering) {
        // 只有一个平面：答案在提问卡片的折叠行里，快照与它的展开入口也在卡片上，
        // 这条消息只剩「当时附带的图片」需要显示——卡片里没有它们的位置。
        // 图片都没有时整条返回，buildRenderUnits 也不再给它排位置。
        if (item.images.isEmpty()) return
        UserImageChips(item, project)
        return
    }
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
    // 消息下方那一行按钮（复制这条、展开本轮上下文）跟着整条消息的悬停走：
    // 指针落在气泡上或下方的操作区里都算停在这条消息上，两个按钮一起出现，移开就隐去。
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Column(
        Modifier.fillMaxWidth().hoverable(interaction),
        horizontalAlignment = Alignment.End,
    ) {
        if (item.images.isNotEmpty()) {
            // 图片排在一行文件名里（不摊缩略图）：气泡宽度上限留给文字，
            // 而 96dp 见方的缩略图几张就能把一条提问撑得比回答还高。
            UserImageChips(item, project)
            Spacer(Modifier.height(3.dp))
        }
        // 气泡贴右；复制按钮已经挪到下面那一行，气泡行里只放气泡。
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            UserBubbleBody(item, project, bubbleColor.value)
        }
        Spacer(Modifier.height(2.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 复制用户看得见的那份：引用块标签只给模型，粘到别处不该带着 XML。
            CopyIconButton(splitQuotedAnswers(item.text).first, size = 12.dp, visible = hovered)
            Spacer(Modifier.width(6.dp))
            // 收藏同样只收用户看得见的那份：星标状态按可见文本比对，
            // 否则同一句话在气泡里显示的内容和收藏夹里存的 XML 原文对不上。
            FavoriteStarButton(splitQuotedAnswers(item.text).first, visible = hovered)
            if (!item.context.isNullOrBlank()) {
                Spacer(Modifier.width(6.dp))
                UserContextButton(item, hovered)
            }
        }
        UserContextPanel(item)
    }
}

/** 提问气泡本体：从底部输入框发出的提问走这里（贴右，操作按钮挂在消息下方）。 */
@Composable
private fun UserBubbleBody(item: UiItem.User, project: Project, background: Color) {
    Box(
        Modifier
            .widthIn(max = 340.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(background)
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
            text = remember(project, item.text, item.mentions, item.mentionPaths) {
                userTextWithMentions(project, item.text, item.mentions, item.mentionPaths)
            },
            style = TextStyle(fontSize = 13.sp, color = textPrimary),
        )
    }
}

/**
 * 消息操作区里的「本轮上下文」按钮：本轮实际注入的现场快照的展开入口。
 *
 * 界面展示原文，模型看到的是原文 + 该快照；给一个入口，是为了排查「模型为什么知道这些信息」。
 * 做成图标按钮而不是一行文字：它和复制按钮并排，文字会把这一行撑得比正文还显眼，
 * 同一排两个图标也与工具卡、提问卡片上的操作区一致。
 * 快照没记下来（旧的历史记录）时按钮不出现——按下也没东西可展。
 *
 * [visible] 与复制按钮同源：鼠标停在整条消息上才出现，离开就隐去；
 * 隐去时只改透明度、不抽走占位，悬停前后消息不会上下跳。
 * 展开后图标转成正文色，和复制按钮的「已复制 ✓」同一套反馈语言。
 */
@Composable
private fun UserContextButton(user: UiItem.User, visible: Boolean) {
    if (user.context.isNullOrBlank()) return
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    TooltipBox(if (user.contextExpanded) "收起本轮上下文" else "查看本轮上下文", enabled = visible) {
        Box(
            Modifier
                // 与复制按钮同一套几何：4dp 圆角 + 3dp 内边距，两个图标大小、间距逐项对齐。
                .alpha(if (visible) 1f else 0f)
                .clip(RoundedCornerShape(4.dp))
                .background(if (hovered) chipBackground else Color.Transparent)
                // 隐藏时也不接指针：不能让人点到看不见的按钮。
                .then(if (visible) Modifier.hoverable(interaction) else Modifier)
                .then(
                    if (visible) {
                        Modifier.clickable { user.contextExpanded = !user.contextExpanded }
                    } else {
                        Modifier
                    },
                )
                .padding(3.dp),
        ) {
            SvgGlyph(
                svg = ActionIcons.CONTEXT,
                size = 12.dp,
                tint = if (user.contextExpanded) textPrimary else textMuted,
            )
        }
    }
}

/** 展开后的上下文快照：等宽小字，展示的就是注入给模型的原文。 */
@Composable
private fun UserContextPanel(item: UiItem.User) {
    val context = item.context
    if (context.isNullOrBlank() || !item.contextExpanded) return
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

/**
 * 提问附带的图片：每张只占一行文件名 chip，不摊缩略图。
 *
 * 缩略图要占 96dp 见方，几张就能把一条提问撑得比回答还高；而这里真正需要确认的
 * 只是「贴了哪张图」。点名字在编辑器里打开原图（见 [openImageInEditor]）。
 * 多张时竖着排：气泡本就在最右侧，名字长短不齐也不会互相挡到一个看不全。
 */
@Composable
private fun UserImageChips(item: UiItem.User, project: Project) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        item.images.forEachIndexed { index, url ->
            UserImageChip(project, url, imageLabelOf(item, index))
        }
    }
}

/** 单张图片的文件名块：沿用输入框里文件块（`@Foo.kt`）的视觉——强调色文字 + 浅强调色底。 */
@Composable
private fun UserImageChip(project: Project, dataUrl: String, name: String) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
TooltipBox("在编辑器中打开图片") {
        Row(
            Modifier
                .widthIn(max = 260.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(accentColor.copy(alpha = if (hovered) 0.20f else 0.12f))
                .hoverable(interaction)
                .clickable(
                    onClickLabel = "在编辑器中打开图片",
                    onClick = { openImageInEditor(project, dataUrl, name) },
                )
                .padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SvgGlyph(ComposerIcons.IMAGE, 12.dp, accentColor)
            BasicText(
                text = name,
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = accentColor),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 图片块的显示名：发送时的真实文件名；旧会话没存名字时按序号兜底。 */
private fun imageLabelOf(item: UiItem.User, index: Int): String =
    item.imageLabels.getOrNull(index)?.takeIf { it.isNotBlank() } ?: "图片 ${index + 1}"

/** 附件缓存的目录名取内容哈希的前几位：同一张图只落一份，不同图的同名文件也不会互相覆盖。 */
private const val ATTACHMENT_HASH_CHARS = 16

/**
 * 在编辑器里打开提问附带的图片。
 *
 * 气泡上只留文件名，点开看的是当时发给模型的那份图：data URL 解出的字节落到系统目录下的
 * 附件缓存，再当成普通文件打开——IDE 的图片查看器只认文件，不认内存里的位图。
 * 文件名就用界面上的那个名字，标签页标题才不会变成一串哈希。
 */
private fun openImageInEditor(project: Project, dataUrl: String, name: String) {
    val bytes = runCatching {
        Base64.getDecoder().decode(dataUrl.substringAfter("base64,", ""))
    }.getOrNull()
    if (bytes == null || bytes.isEmpty()) {
        notifyUser(project, "无法打开图片：$name（图片数据已损坏）")
        return
    }
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }
        .take(ATTACHMENT_HASH_CHARS)
    val dir = Paths.get(PathManager.getSystemPath(), "code-assistant", "attachments", digest)
    val file = dir.resolve(imageFileName(name, dataUrl))
    val opened = runCatching {
        Files.createDirectories(dir)
        if (!Files.exists(file)) Files.write(file, bytes)
        val virtualFile = LocalFileSystem.getInstance()
            .refreshAndFindFileByPath(file.toAbsolutePath().toString().replace(File.separatorChar, '/'))
        if (virtualFile == null) return@runCatching false
        FileEditorManager.getInstance(project).openFile(virtualFile, true)
        true
    }.getOrDefault(false)
    if (!opened) notifyUser(project, "无法打开图片：$name")
}

/**
 * 落盘文件名：去掉路径与非法字符，缺扩展名时按 MIME 补一个。
 *
 * 扩展名不是装饰：IDE 靠它认出这是图片并交给图片查看器（文件名来自用户，可能带空格或中文）。
 */
internal fun imageFileName(label: String, dataUrl: String): String {
    val base = label.substringAfterLast('/').substringAfterLast('\\').trim()
    val cleaned = base.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), "_").trim()
    val ext = when (dataUrl.substringBefore(';').removePrefix("data:").lowercase(Locale.ROOT)) {
        "image/jpeg", "image/jpg" -> "jpg"
        "image/gif" -> "gif"
        "image/webp" -> "webp"
        else -> "png"
    }
    val suffix = cleaned.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return when {
        cleaned.isBlank() -> "image.$ext"
        suffix in setOf("png", "jpg", "jpeg", "gif", "webp") -> cleaned
        else -> "$cleaned.$ext"
    }
}

// ---------------------------------------------------------------------------
// 任务进度（输入框上方的卡片）与计划（轮次归档块）
// ---------------------------------------------------------------------------

/** 计划里「已经有结论」的状态：完成或取消，都不再是待办。 */
private fun TodoWriteTool.State.settled(): Boolean =
    this == TodoWriteTool.State.DONE || this == TodoWriteTool.State.CANCELLED

/** 任务进度里的状态符：与工具结果里的 `[x]` 文案不同，这里要一眼能分辨。 */
private fun TodoWriteTool.State.glyph(): String = when (this) {
    TodoWriteTool.State.DONE -> "✓"
    TodoWriteTool.State.ACTIVE -> "▸"
    TodoWriteTool.State.PENDING -> "○"
    TodoWriteTool.State.CANCELLED -> "✕"
}

/**
 * 一次 todo_write 调用的计划条目。
 *
 * 与工具结果共用 [TodoWriteTool.itemsOf]：卡片上看到的和模型收到的一定是同一份计划。
 * 入参解析不出来（截断、手工改过、历史里没存）时返回空列表，卡片索性不出现，
 * 而不是画一张空计划。
 */
private fun todoItemsOf(item: UiItem.Tool): List<TodoWriteTool.Item> {
    if (item.name != TODO_WRITE_TOOL) return emptyList()
    val args = runCatching {
        com.google.gson.JsonParser.parseString(item.arguments).asJsonObject
    }.getOrNull() ?: return emptyList()
    val raw = args.get("items")?.takeIf { it.isJsonPrimitive }?.asString ?: return emptyList()
    return TodoWriteTool.itemsOf(raw)
}

/**
 * 当前轮对话的起点：最后一条用户提问。
 *
 * 一轮 = 用户发一次请求到模型给出最终回复，ask_user 的回答也是一次发送，
 * 因而同样是新一轮的起点（见 [UiItem.User.answering]：那里只决定这条消息画不画气泡）。
 * 找不到提问时返回 -1（调用方自己决定当成「什么都没有」处理）。
 */
private fun currentRoundStart(items: List<UiItem>): Int =
    items.indexOfLast { it is UiItem.User }

/**
 * 当前轮归属的提问：卡片（计划/变更/子代理）的展开态存在它身上。
 *
 * 与 [currentRoundStart] 同一口径：回答也是新一轮的起点，归属随之换到它上面。
 */
private fun roundOwner(items: List<UiItem>): UiItem.User? =
    items.lastOrNull { it is UiItem.User } as? UiItem.User

/**
 * 本轮是否还挂着一个没回答的提问。
 *
 * 计划要等用户确认后才算数：模型写完计划立刻弹确认时，把计划清单摆出来
 * 会让人以为已经开工。回答之后（点选项或直接发下一条，见 `settlePendingAskUser`）
 * 这里立刻变 false，卡片照常出现——所以这个判断只影响「何时出现」，不影响内容。
 *
 * 优先读 agent 报上来的审批状态（[UiSession.planApproval]）：它由闸门在写计划那一刻给出，
 * 比「ask_user 卡片到了没有」早——模型常常先写计划、再读几份文件、最后才提问，
 * 那几步里卡片会误报「任务进度 0/N」。
 * 字段为 null（历史会话恢复、本轮还没收到事件）时才退回扫卡片：
 * 恢复出来的会话没有事件可读，只能靠条目里那张已答/未答的 ask_user 判断。
 */
private fun awaitingApproval(session: UiSession): Boolean {
    session.planApproval?.let { return it == PlanApproval.PENDING }
    val items = session.items
    val start = currentRoundStart(items)
    if (start < 0) return false
    // 只看本轮：上一轮的提问轮到下一轮时必然已经被结算成回答。
    var pending = false
    for (index in start + 1 until items.size) {
        val item = items[index]
        if (item is UiItem.Tool && item.name == "ask_user") pending = item.answer == null
    }
    return pending
}

/**
 * 本轮是否有一张还没回答的提问卡片。
 *
 * 与 [awaitingApproval] 是两件事：那个看的是「计划闸门待确认」，模型写完计划就为真，
 * 哪怕它还没开口问。卡片标题只按这里区分——没有提问就老老实实叫「任务进度」，
 * 否则用户会看到一张「计划待确认」却找不到任何要他确认的问题。
 *
 * 扫描口径必须与 [awaitingApproval] 的兜底分支一致：都只看本轮**最后一个** ask_user。
 * 两条各取一头（一条命中即返回、一条扫完为止）时，同一轮里出现「先问后答」或
 * 「先答后问」，标题与下方清单会各说各话——标题说待确认，清单却已经是答过的那份。
 */
private fun roundHasOpenQuestion(session: UiSession): Boolean {
    val items = session.items
    val start = currentRoundStart(items)
    if (start < 0) return false
    val last = (start + 1 until items.size)
        .mapNotNull { items[it] as? UiItem.Tool }
        .lastOrNull { it.name == "ask_user" }
    return last != null && last.answer == null
}

/**
 * 一次成功写入的计划条目；「不是计划」「失败」「空计划」一律返回 null。
 *
 * 模型收尾时会用空 items 清空计划，那不是一份新计划——跳过它，
 * 卡面上的清单才不会在轮次结束时整张消失。
 */
private fun writtenPlanOf(item: UiItem?): List<TodoWriteTool.Item>? {
    if (item !is UiItem.Tool || item.name != TODO_WRITE_TOOL || item.ok == false) return null
    return todoItemsOf(item).takeIf { it.isNotEmpty() }
}

/**
 * 从 [start] 这一轮开始往后生效的计划。
 *
 * 计划是「这一轮要做哪几步」的清单。取本轮最后一次成功写入的那一份：
 * 模型每次都会重发整份清单，最后一次就是当时的状态快照，进度卡片读到的勾选
 * 因此与模型手里的计划一致（见 [writtenPlanOf]）。
 * 本轮还没写时沿用上一轮「写完计划、等用户确认」的那一份：ask_user 结束一轮，
 * 用户的下一条消息（点选项或直接发）就是确认、属于新的一轮，计划跟着确认转到那一轮，
 * 不能因为模型这一轮先读文件就让卡片空着。
 */
private fun roundPlan(items: List<UiItem>, start: Int): List<TodoWriteTool.Item> {
    if (start < 0) return emptyList()
    for (index in items.lastIndex downTo start) {
        val plan = writtenPlanOf(items.getOrNull(index))
        if (plan != null) return plan
    }
    return inheritedPlan(items, start)
}

/**
 * 上一轮「写完计划、等用户确认」的那份计划。
 *
 * 只认确实弹过确认卡片、且已经被回答的情况：没有确认的草稿不会自动变成现行计划。
 * 只取上一轮最后一次成功写入的那一份，与 [roundPlan] 同一数据源。
 */
private fun inheritedPlan(items: List<UiItem>, start: Int): List<TodoWriteTool.Item> {
    if (start <= 0) return emptyList()
    val previousStart = items.subList(0, start).indexOfLast { it is UiItem.User }
    if (previousStart < 0) return emptyList()
    var confirmed = false
    var plan: List<TodoWriteTool.Item>? = null
    for (index in previousStart + 1 until start) {
        val item = items.getOrNull(index) ?: continue
        if (item is UiItem.Tool && item.name == "ask_user" && item.answer != null) {
            confirmed = true
        } else {
            val written = writtenPlanOf(item)
            if (written != null) plan = written
        }
    }
    return if (confirmed) plan.orEmpty() else emptyList()
}

/**
 * 当前轮（最后一条提问之后）的计划。
 *
 * 只看本轮与「刚被确认的上一轮」：更早的计划就留在它们自己的计划卡里，
 * 输入框上方不该继续挂着它。
 */
private fun currentRoundPlan(session: UiSession): List<TodoWriteTool.Item> {
    // plan 模式的计划由编排器维护（见 [UiSession.planItems]）：消息流里没有 todo_write 卡，
    // 只能优先用这份；Craft 模式没有这条事件，仍然走下面的消息条目口径。
    // 展示不截断：120 字是工具结果进上下文的上限，不是界面读取的上限。
    val orchestrated = TodoWriteTool.itemsOf(session.planItems, maxItemChars = Int.MAX_VALUE)
    if (orchestrated.isNotEmpty()) return orchestrated
    val items = session.items
    val start = currentRoundStart(items)
    if (start < 0) return emptyList()
    return roundPlan(items, start)
}

/**
 * 当前轮（最后一条提问之后）工具调用改过的文件，同路径合并计数。
 *
 * 与 [currentRoundPlan] 同一口径：数据源是消息条目里工具记录的变更，
 * 而不是会被「保留 / 撤销」清空的待确认列表——卡片要常驻整轮，
 * 历史会话恢复后条目里仍有这些变更，重启后也能看到当时改了什么。
 */
private fun currentRoundChanges(session: UiSession): List<FileChangeUi> {
    val items = session.items
    val start = currentRoundStart(items)
    if (start < 0) return emptyList()
    val merged = ArrayList<FileChangeUi>()
    for (index in start until items.size) {
        val item = items[index]
        // 子代理的改动有它自己那张卡片，不算「本轮变更」：主对话既不能保留也不能撤销它。
        if (item is UiItem.Tool && item.name != SUBAGENT_TOOL) mergeChanges(merged, item.changes)
    }
    return merged
}

/**
 * 当前轮（最后一条提问之后）派发过的子代理，按派发顺序。
 *
 * 与 [currentRoundChanges] 同一口径：数据源是消息条目而不是运行期状态，
 * 所以轮次结束后卡片依然在，直到下一轮发起才整张消失。
 */
private fun currentRoundSubAgents(session: UiSession): List<SubAgentUi> {
    val items = session.items
    val start = currentRoundStart(items)
    if (start < 0) return emptyList()
    // 本轮是否还在跑：决定「没有结果」是「正在跑」还是「被打断了」。
    val active = session.phase != null
    val agents = ArrayList<SubAgentUi>()
    for (index in start until items.size) {
        val item = items[index]
        if (item is UiItem.Tool && item.name == SUBAGENT_TOOL) agents += subAgentOf(item, active)
    }
    return agents
}

/**
 * 工具卡片 → 胶囊内容：类型取自入参 `type`，状态取自执行结果。
 *
 * 取消的轮次不会回填 `ok`，如果只看 `ok`，被中断的派发会一直转圈；
 * 因此「没有结果」还要结合本轮是否还在进行，否则一律当结束。
 */
private fun subAgentOf(item: UiItem.Tool, roundActive: Boolean): SubAgentUi {
    val type = subAgentTypeOf(item.arguments).orEmpty()
    val state = when {
        item.ok == true -> SubAgentState.DONE
        item.ok == false -> SubAgentState.FAILED
        roundActive -> SubAgentState.RUNNING
        // 本轮结束了它仍没有结果：派发被中断（取消、报错前就掉线），没有结论可看。
        else -> SubAgentState.INTERRUPTED
    }
    return SubAgentUi(item.callId, subAgentLabel(type), state)
}

/**
 * 派发参数里的子代理类型（`explorer` / `executor`）；参数不合法时 null。
 *
 * 胶囊、标签页命名、窗口的角色名都从这一处取：三处各解析一次，迟早会有一个跟不上格式。
 */
private fun subAgentTypeOf(arguments: String): String? =
    runCatching { com.google.gson.JsonParser.parseString(arguments).asJsonObject }
        .getOrNull()?.get("type")?.takeIf { it.isJsonPrimitive }?.asString?.trim()

/** 胶囊显示名：`explorer` → `code-explorer`。
 *
 * 卡片标题已经叫「子代理」，胶囊里只写 `explorer` 会读成同一个词的不同写法；
 * 加前缀让它看起来是一个具体角色（与派发参数里的 id 同源，大小写不敏感）。
 * 认不出的类型原样显示，不硬拼前缀：拼出来会是一个并不存在的角色名。
 */
private fun subAgentLabel(type: String): String =
    SubAgentType.fromId(type)?.let { "code-" + it.id } ?: type.ifBlank { "subagent" }

/** 头部统计：按类型合并计数（首次派发的顺序），如 `code-explorer ×2、code-executor ×1`。 */
private fun subAgentBreakdown(agents: List<SubAgentUi>): String {
    val counts = LinkedHashMap<String, Int>()
    agents.forEach { agent -> counts[agent.label] = (counts[agent.label] ?: 0) + 1 }
    return counts.entries.joinToString("、") { (label, count) -> "$label ×$count" }
}

/** 子代理在本轮的状态：还在跑、已交回结论、失败、没跑完就中断了。 */
private enum class SubAgentState { RUNNING, DONE, FAILED, INTERRUPTED }

/** 子代理卡片里的一个胶囊：显示名、状态，以及它的会话 id（点击打开窗口用）。 */
private class SubAgentUi(val id: String, val label: String, val state: SubAgentState)

/**
 * 输入框上方的任务进度卡片（只服务当前轮）。
 *
 * 报的是「这一轮推到哪了」：完成总数 + 当前这一项 + 每项状态符，展开看逐条进度。
 * 这是计划唯一实时更新、也是唯一显示的那一份（消息流里的计划卡已被 [dropPlanCards] 摘掉）。
 * ——只列「当时定下的那几步」（有序列表），不标状态。
 * 计划要等用户确认后才算数：确认那条消息开启新的一轮，计划跟着它转过来（见 [roundPlan]）。
 */
@Composable
private fun TodoProgressCard(model: ChatModel) {
    val session = model.activeSession
    val plan = currentRoundPlan(session)
    if (plan.isEmpty()) return
    // 计划还没被确认：不报进度（一行「0/N」会让人以为已经开工），但也不能整张收起——
    // 提问卡片上只有一句「按这个计划执行吗」，清单看不见就只能盲确认。
    // 所以这时改画只读预览：默认展开、标题标明待确认，点一下仍可收起。
    val pending = awaitingApproval(session)
    // 标题只认「真有未回答的提问」：闸门待确认但模型还没开口时，叫「任务进度」即可。
    // plan 模式例外：它不靠 ask_user 收尾，审批状态就是唯一的确认信号，
    // 没有这条判断，「计划待确认」永远不会出现在编排器的计划卡上。
    val asking = roundHasOpenQuestion(session) || (session.planItems.isNotBlank() && pending)
    val done = plan.count { it.state.settled() }
    // 折叠行尾部的「现在做到哪」：第一个还没落定的条目（先看进行中的那个）。
    // 不展开就看得出还在干哪一件，全部完成时这一格变成「全部完成」。
    // 条目正文里的 `**标题**` 只在这一行去标记：它是单行预览，不做富文本，星号留着只是噪声。
    val current = plan.firstOrNull { !it.state.settled() }?.text?.replace("**", "")
    // 展开态挂在提问上：切会话或消息流重建后仍是用户刚才的选择；
    // 没动过就按默认收起——进度卡片先占一行，要看逐条再点开。
    // 真有提问时反过来：默认展开，不然这张卡就等于没出现。
    val owner = roundOwner(session.items)
    val expanded = owner?.todosExpanded ?: asking
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier
            // 宽度交给外层 Column 统一收敛：与消息列同宽，
            // 底色取对话背景，卡片看起来是正文的一部分而不是另一层浮层。
            .widthIn(max = chatContentMaxWidth)
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(shape)
            .background(panelBackground)
            .border(1.dp, borderColor, shape),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                // 与变更卡片同构：占满按钮以外的宽度，收起时靠右侧箭头对齐。
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { owner?.todosExpanded = !expanded }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 与消息流里的计划卡用同一枚清单图标：一眼看出这是一份任务清单。
                ToolIcon("todo_write")
                Spacer(Modifier.width(6.dp))
                BasicText(
                    text = if (asking) "计划待确认" else "任务进度",
                    style = TextStyle(fontSize = 12.sp, color = textPrimary),
                )
                Spacer(Modifier.width(4.dp))
                if (asking) {
                    // 待确认时报「共几项」，不报「完成 0/N」：此时一项都还没做。
                    BasicText(
                        text = "${plan.size} 项",
                        style = TextStyle(fontSize = 12.sp, color = textMuted),
                    )
                    Spacer(Modifier.width(4.dp))
                    BasicText(
                        text = "· 回复后可开工",
                        style = TextStyle(fontSize = 12.sp, color = textMuted),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    // 完成数单列一格：数字对齐，扫一眼就知道推了多久。
                    BasicText(
                        text = "$done/${plan.size}",
                        style = TextStyle(fontSize = 12.sp, color = textMuted),
                    )
                    Spacer(Modifier.width(4.dp))
                    BasicText(
                        text = "· ${current ?: "全部完成"}",
                        style = TextStyle(fontSize = 12.sp, color = textMuted),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.width(4.dp))
                FoldChevron(expanded)
            }
        }
        if (expanded) {
            // 计划长时限制高度并滚动，避免卡片把消息区挤没了；高度与变更卡片同一上限。
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 200.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 4.dp, end = 4.dp, bottom = 4.dp),
            ) {
                plan.forEach { TodoProgressRow(it) }
            }
        }
    }
}

/**
 * 计划卡里的一行：序号 + 文本。
 *
 * 计划只回答「要做哪几步」，不逐项标状态——进度是会变的那一份（见 [TodoProgressCard]），
 * 这张卡是当时定下的那一份，带上勾选只会很快过时。
 */
@Composable
private fun TodoRow(index: Int, step: TodoWriteTool.Item) {
    Row(
        Modifier
            .fillMaxWidth()
            // 行距与变更卡片一致：靠 4dp 上下内边距拉开，不再额外叠 Spacer。
            .padding(horizontal = 6.dp, vertical = 4.dp),
        // 条目文本经常折行：序号对齐首行，不跟着整行居中。
        verticalAlignment = Alignment.Top,
    ) {
        BasicText(
            text = "${index + 1}.",
            style = TextStyle(fontSize = 12.sp, color = textMuted),
            // 两位数序号（最多 20 项）要比一位数宽，最小宽度保证折行时仍对齐。
            modifier = Modifier.widthIn(min = 18.dp),
        )
        Spacer(Modifier.width(4.dp))
        BasicText(
            text = planItemText(step.text),
            style = TextStyle(fontSize = 12.sp, color = textPrimary, lineHeight = 17.sp),
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * 计划条目正文 → 带样式的文本：`**标题**` 渲染成加粗，其余原样。
 *
 * plan 模式的条目形如 `**标题**：具体描述`，而计划卡用 BasicText 铺纯文本，
 * 原样丢进去会让用户看到一对星号。只认成对的 `**`，落单的星号照常显示：
 * 描述里的通配符（形如星号加斜杠）不该被当成标记吃掉。
 */
private fun planItemText(raw: String): AnnotatedString = buildAnnotatedString {
    var from = 0
    while (from < raw.length) {
        val open = raw.indexOf("**", from)
        val close = if (open < 0) -1 else raw.indexOf("**", open + 2)
        if (open < 0 || close < 0) {
            append(raw.substring(from))
            return@buildAnnotatedString
        }
        append(raw.substring(from, open))
        pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
        append(raw.substring(open + 2, close))
        pop()
        from = close + 2
    }
}

/** 进度里的一行：状态符 + 文本；进行中的那一行带一层强调色底，一眼能找到「现在做到哪」。 */
@Composable
private fun TodoProgressRow(step: TodoWriteTool.Item) {
    val active = step.state == TodoWriteTool.State.ACTIVE
    val settled = step.state.settled()
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .then(
                if (active) {
                    Modifier
                        .background(accentColor.copy(alpha = 0.10f))
                        .border(1.dp, accentColor.copy(alpha = 0.28f), shape)
                } else {
                    Modifier
                },
            )
            // 行距与变更卡片一致：靠 4dp 上下内边距拉开，不再额外叠 Spacer。
            .padding(horizontal = 6.dp, vertical = 4.dp),
        // 待办文本经常折行：符号对齐首行，不跟着整行居中。
        verticalAlignment = Alignment.Top,
    ) {
        BasicText(
            text = step.state.glyph(),
            style = TextStyle(
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = when (step.state) {
                    TodoWriteTool.State.DONE -> changeCreateColor
                    TodoWriteTool.State.ACTIVE -> accentColor
                    else -> textMuted
                },
            ),
            modifier = Modifier.width(14.dp).padding(top = 1.dp),
        )
        Spacer(Modifier.width(4.dp))
        BasicText(
            text = planItemText(step.text),
            style = TextStyle(
                fontSize = 12.sp,
                color = if (settled) textMuted else textPrimary,
                lineHeight = 17.sp,
                fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                textDecoration = if (settled) TextDecoration.LineThrough else TextDecoration.None,
            ),
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * 输入框上方的子代理卡片（仅服务当前轮）。
 *
 * 子代理跑在自己的上下文里，读过什么、改了什么都不会展开在主对话里，
 * 用户只能从这张卡片看出「这一轮派了哪几类、各几个、谁还在跑」。
 * 与计划 / 变更两张卡片同一口径：常驻整轮（子代理交回结论后仍留着，只是图标换成对勾），
 * 直到下一轮发起才消失：那时子代理的产出已经写进过程记录与正文。
 */
@Composable
private fun SubAgentSummaryCard(model: ChatModel) {
    val session = model.activeSession
    val agents = currentRoundSubAgents(session)
    if (agents.isEmpty()) return
    val running = agents.count { it.state == SubAgentState.RUNNING }
    // 默认展开：胶囊本来就只有一两行，默认收起会让用户多一次点击才看到谁在跑。
    val owner = roundOwner(session.items)
    val expanded = owner?.subAgentsExpanded ?: true
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier
            // 与另外两张汇总卡片一致：宽度跟着消息列，底色取对话背景。
            .widthIn(max = chatContentMaxWidth)
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(shape)
            .background(panelBackground)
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
                    .weight(1f)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { owner?.subAgentsExpanded = !expanded }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    text = "子代理 · " + subAgentBreakdown(agents),
                    style = TextStyle(fontSize = 12.sp, color = textPrimary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                // 收起时补一句状态：只剩一行也看得出还有没有在跑。
                if (!expanded) {
                    Spacer(Modifier.width(6.dp))
                    BasicText(
                        text = if (running > 0) "$running 个运行中" else "全部结束",
                        style = TextStyle(fontSize = 11.sp, color = textMuted),
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.width(4.dp))
                FoldChevron(expanded)
            }
        }
        if (expanded) {
            WrapRow(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
            ) {
                agents.forEach { SubAgentPill(it, model.project) }
            }
        }
    }
}

/** 胶囊：子代理类型 + 状态图标。运行中转圈，结束后换成对勾 / 叉。点一下打开它的会话窗口。 */
@Composable
private fun SubAgentPill(agent: SubAgentUi, project: Project) {
    val shape = RoundedCornerShape(percent = 50)
    // 没有会话 id（旧会话或中断的派发）就不挂点击：否则点下去毫无反应，比不可点更让人困惑。
    val openable = agent.id.isNotBlank()
    Row(
        Modifier
            .clip(shape)
            .background(chipBackground)
            .border(1.dp, borderColor, shape)
            .clickable(enabled = openable) { SubAgentTranscriptOpener.open(project, agent.id) }
            .padding(start = 9.dp, end = 7.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = agent.label,
            style = TextStyle(fontSize = 11.sp, color = textPrimary),
            maxLines = 1,
        )
        Spacer(Modifier.width(5.dp))
        when (agent.state) {
            // 与润色请求共用同一颗转圈：尺寸缩到与 11sp 文字齐平。
            SubAgentState.RUNNING -> PolishingSpinner(accentColor, 9.dp)
            SubAgentState.DONE -> BasicText(
                text = "✓",
                style = TextStyle(fontSize = 10.sp, color = changeCreateColor),
            )
            SubAgentState.FAILED -> BasicText(
                text = "✕",
                style = TextStyle(fontSize = 10.sp, color = contextDangerColor),
            )
            // 中断不置红：没跑完不等于报错，用弱化的短横线区别于「已完成」。
            SubAgentState.INTERRUPTED -> BasicText(
                text = "—",
                style = TextStyle(fontSize = 10.sp, color = textMuted),
            )
        }
    }
}

/**
 * 一行放不下就换行。
 *
 * 胶囊数量与宽度都不固定，按固定列数硬分会算错；这里只需要「换行」一件事，
 * 自己量一次比引入实验期的 FlowRow 更稳：子项按内容宽度量，再按可用宽度排布。
 */
@Composable
private fun WrapRow(
    modifier: Modifier = Modifier,
    horizontalGap: Dp = 6.dp,
    verticalGap: Dp = 6.dp,
    content: @Composable () -> Unit,
) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val gap = horizontalGap.roundToPx()
        val lineGap = verticalGap.roundToPx()
        val maxWidth = constraints.maxWidth
        val placeables = measurables.map { it.measure(Constraints()) }
        var x = 0
        var y = 0
        var lineHeight = 0
        val positions = ArrayList<Pair<Int, Int>>(placeables.size)
        placeables.forEach { placeable ->
            // 首颗永远不换行：否则单颗就超出可用宽度时会先排出一行空白。
            if (x > 0 && x + placeable.width > maxWidth) {
                x = 0
                y += lineHeight + lineGap
                lineHeight = 0
            }
            positions += x to y
            x += placeable.width + gap
            lineHeight = maxOf(lineHeight, placeable.height)
        }
        val height = if (placeables.isEmpty()) 0 else y + lineHeight
        layout(maxWidth, height) {
            placeables.forEachIndexed { index, placeable ->
                placeable.place(positions[index].first, positions[index].second)
            }
        }
    }
}

/**
 * 输入框上方的排队消息卡片：有排队就常驻，没有就整张消失。
 *
 * 每行一条待发送的提问，右侧三个动作：
 * - 「插队」：提到队首，当前轮结束后先跑它；
 * - 「停止并插队」：断掉当前轮同时把它提到队首，当前轮收尾后立刻开跑，其余排队项顺序不变；
 * - 「删除」：只把它从队列里去掉，不碰当前轮。
 *
 * 之前队列只有状态行里一句「N 条消息排队中」，既看不到排的是什么，也没法调整顺序；
 * 卡片是唯一入口，因此状态行不再重复报数（见 ChatScreen 的 statusLabel）。
 */
@Composable
private fun QueuedMessageCard(model: ChatModel) {
    val session = model.activeSession
    val queue = session.queue
    if (queue.isEmpty()) return
    // 默认展开：这张卡存在的理由就是那三个按钮，收起态没有意义。
    // 但排队多了会挤占消息区，收起后只留头条，行数由用户自己控。
    var expanded by remember(session.id) { mutableStateOf(true) }
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier
            // 与任务进度 / 变更卡片同一套外形：跟着消息列宽度，底色取对话背景。
            .widthIn(max = chatContentMaxWidth)
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(shape)
            .background(panelBackground)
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
                    .weight(1f)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    text = "排队消息 · ${queue.size} 条",
                    style = TextStyle(fontSize = 12.sp, color = textPrimary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(4.dp))
                FoldChevron(expanded)
            }
        }
        // 暂停时说明一句，否则看起来就像卡住了：队列没在跑，是因为模型正等用户回答。
        if (session.pausedForAnswer) {
            BasicText(
                text = "模型正在等待你的回答，回答后这些消息会按顺序发出",
                style = TextStyle(fontSize = 11.sp, color = textMuted),
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 4.dp),
            )
        }
        if (expanded) {
            // 排队多时限高滚动：卡片常驻在输入框上方，不能把消息区挤没。
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 180.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 4.dp, end = 4.dp, bottom = 4.dp),
            ) {
                // key 用 QueuedTurn.id 而不是下标：插队重排、删除后行会前移，
                // 用下标做 key 会把重排后的行当成同一行复用，按钮点到的就不是原来那条。
                queue.forEachIndexed { index, turn ->
                    key(turn.id) {
                        QueuedMessageRow(
                            index = index,
                            turn = turn,
                            generating = session.generating,
                            pausedForAnswer = session.pausedForAnswer,
                            onPromote = { model.promoteQueued(index) },
                            onStopAndPromote = { model.stopAndPromoteQueued(index) },
                            onRemove = { model.removeQueued(index) },
                        )
                    }
                }
            }
        }
    }
}

/** 排队卡片的一行：序号 + 单行预览 + 图片张数；三个动作只在鼠标移到这一行时才出现。 */
@Composable
private fun QueuedMessageRow(
    index: Int,
    turn: QueuedTurn,
    generating: Boolean,
    pausedForAnswer: Boolean,
    onPromote: () -> Unit,
    onStopAndPromote: () -> Unit,
    onRemove: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            // 悬停时才铺一行底色：按钮出现的同时给出「这一行现在可操作」的落点提示。
            .background(if (hovered) rowHoverColor else Color.Transparent)
            .hoverable(interaction)
            .padding(horizontal = 2.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = "${index + 1}",
            style = TextStyle(fontSize = 12.sp, color = textMuted),
            modifier = Modifier.width(18.dp),
        )
        // 预览只留一行：排队时看的是「排的是哪几句」，全文展开会把卡片撑成消息区。
        BasicText(
            text = turn.text.ifBlank { "（仅图片）" },
            style = TextStyle(fontSize = 12.sp, color = textPrimary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (turn.images.isNotEmpty()) {
            Spacer(Modifier.width(6.dp))
            BasicText(
                text = "图 ${turn.images.size}",
                style = TextStyle(fontSize = 11.sp, color = textMuted),
            )
        }
        if (hovered) {
            Spacer(Modifier.width(8.dp))
            // 队首已经是下一条要跑的，「插队」对它无事可做；但队列暂停在等用户回答时例外——
            // 那时点队首等于「不回答这张卡片，先跑这条」，是唯一能让队列重新动起来的手动入口。
            SummaryActionButton(
                label = "插队",
                background = null,
                contentColor = textPrimary,
                enabled = index > 0 || pausedForAnswer,
                tooltip = "把这条移到队首，下一条就发它",
                onClick = onPromote,
            )
            Spacer(Modifier.width(4.dp))
            // 「停止并插队」只有在真有一轮在跑时才有额外含义；空闲（或它已在队首）时无事可做。
            SummaryActionButton(
                label = "停止并插队",
                background = null,
                contentColor = textPrimary,
                enabled = generating || index > 0,
                tooltip = "停止当前回答，立刻发送这一条",
                onClick = onStopAndPromote,
            )
            Spacer(Modifier.width(4.dp))
SummaryActionButton(
                label = "删除",
                background = revertButtonColor,
                contentColor = Color.White,
                tooltip = "从队列中移除这一条",
                onClick = onRemove,
            )
        }
    }
}

/**
 * 输入框上方的文件变更汇总卡片（仅服务当前轮）。
 *
 * 当前轮的工具调用产生过写文件操作（write_file / apply_edit / apply_patch）时，
 * 就把本轮涉及的文件汇总到这里：可以整体保留、整体撤销，也可以逐个文件确认或还原。
 * 卡片常驻整轮（与任务进度同一口径）：保留/撤销只改变行内结论，卡片不会跟着消失；
 * 直到下一轮发起才把这一轮归档成消息流里的折叠块。没有改过文件时整张卡片不渲染，不占位。
 */
@Composable
private fun FileChangeSummaryCard(model: ChatModel) {
    val session = model.activeSession
    // 数据源是「本轮工具记录过的变更」而不是待确认列表：保留/撤销会清空后者，
    // 卡片却要常驻整轮（与任务进度同一口径），不能跟着一起消失。
    val changes = currentRoundChanges(session)
    if (changes.isEmpty()) return
    val waiting = session.pendingChanges.mapTo(HashSet()) { it.absolutePath }
    // 折叠行为与任务进度卡片同构：生成后默认收起，用户点过之后记在提问上。
    // 收起不影响处理——「保留 / 撤销」在头条上，不必先展开文件清单。
    val owner = roundOwner(session.items)
    val expanded = owner?.changesExpanded ?: false
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier
            // 与任务进度卡片一致：宽度跟着消息列，底色取对话背景。
            .widthIn(max = chatContentMaxWidth)
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(shape)
            .background(panelBackground)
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
                    .clickable { owner?.changesExpanded = !expanded }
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
            // 没有待确认的文件时这两个按钮无事可做，整行隐藏；回看差异直接点行或行尾的图标。
            if (waiting.isNotEmpty()) {
SummaryActionButton(
                    "保留",
                    background = textPrimary,
                    contentColor = panelBackground,
                    tooltip = "保留本轮的全部文件变更",
                ) {
                    model.keepAllChanges()
                }
                Spacer(Modifier.width(4.dp))
                SummaryActionButton(
                    "撤销",
                    background = revertButtonColor,
                    contentColor = Color.White,
                    tooltip = "撤销本轮的全部文件变更",
                ) {
                    model.revertAllChanges()
                }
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
                changes.forEach { change ->
                    FileChangeSummaryRow(
                        change = change,
                        model = model,
                        pending = change.absolutePath in waiting,
                        kept = session.settledChanges[change.absolutePath],
                    )
                }
            }
        }
    }
}

/**
 * 汇总卡片里的一行：工具图标 + 文件名 + 相对路径 + 增删行数（悬停换成确认/还原）+ 查看变更。
 *
 * @param pending 还在等确认；只有它才给「确认 / 还原」，处理过的文件只显示结论。
 * @param kept 处理结论：true 保留、false 撤销、null 未知（历史恢复或尚未处理）。
 */
@Composable
private fun FileChangeSummaryRow(
    change: FileChangeUi,
    model: ChatModel,
    pending: Boolean,
    kept: Boolean?,
) {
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
            // 已撤销的文件内容已不在了，跟计划里已完成的条一样降为次要色；
            // 已保留的改动还在文件里，保持正文色。
            style = TextStyle(
                fontSize = 12.sp,
                color = if (!pending && kept == false) textMuted else textPrimary,
            ),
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
        // 悬停时把增删行数换成「确认 / 还原」，避免两套按钮同时出现；
        // 已经处理过的文件不再给按钮，只在数字后面写一行结论。
        if (hovered && pending) {
            RowGlyph("✓", changeCreateColor, tooltip = "保留这个文件的变更") { model.keepChange(change) }
            Spacer(Modifier.width(2.dp))
            RowGlyph("✗", diffRemoveColor, tooltip = "撤销这个文件的变更") { model.revertChange(change) }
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
            if (!pending && kept != null) {
                Spacer(Modifier.width(6.dp))
                BasicText(
                    text = if (kept) "已保留" else "已撤销",
                    style = TextStyle(fontSize = 11.sp, color = textMuted),
                )
            }
        }
        Spacer(Modifier.width(6.dp))
DiffGlyphButton(tooltip = "在编辑器中查看差异") { model.showDiff(change) }
    }
}

/**
 * 卡片头部 / 排队行内的小动作按钮：有底色时是填充按钮，无底色时是描边按钮。
 *
 * 尺寸按「一行里并排三个动作仍放得下预览文字」定：内边距 7×2、字号 11sp，
 * 高度约 20dp。卡片里名词只有两个汉字（保留 / 撤销），不需要标准按钮那么大的点击区域。
 */
@Composable
private fun SummaryActionButton(
    label: String,
    background: Color?,
    contentColor: Color,
    enabled: Boolean = true,
    tooltip: String? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(5.dp)
    // 禁用态统一走描边 + 弱化文字：队列首行已经是下一条要跑的，「插队」对它无事可做，
    // 但按钮留着比整行消失好——三个按钮的位置在所有行上保持一致。
    val fill = if (enabled) background else null
    val textColor = if (enabled) contentColor else textMuted
    TooltipBox(tooltip) {
        Box(
            Modifier
                .clip(shape)
                .then(if (fill != null) Modifier.background(fill) else Modifier.border(1.dp, borderColor, shape))
                .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 7.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                text = label,
                style = TextStyle(fontSize = 11.sp, color = textColor, fontWeight = FontWeight.Medium),
            )
        }
    }
}

/** 行内的 ✓ / ✗ 小按钮。 */
@Composable
private fun RowGlyph(glyph: String, color: Color, tooltip: String? = null, onClick: () -> Unit) {
    TooltipBox(tooltip) {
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
}

/** 行尾的「+」小方框按钮：打开该文件的左右对照 Diff。 */
@Composable
private fun DiffGlyphButton(tooltip: String? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(3.dp)
    TooltipBox(tooltip) {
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
}

/** 文件变更卡片：文件名 + 状态 + 增删行数；「查看变更」打开 IDE 的左右对照 Diff。 */
@Composable
private fun FileChangeCard(change: FileChangeUi, project: Project) {
    var expanded by remember { mutableStateOf(false) }
    // 悬停整张卡片才显示复制按钮，与思考块/工具卡的悬停高亮同一块区域。
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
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
                .hoverable(interaction)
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
            CopyIconButton(changeCopyText(change), size = 12.dp, visible = hovered)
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
private fun AssistantBlock(
    item: UiItem.Assistant,
    project: Project,
    styling: MarkdownStyling,
    renderer: MarkdownBlockRenderer,
) {
    // 工具调用前的中间文本：排版与正文一致，但不进入最终回答的 Markdown 渲染。
    if (!item.isFinal) {
        // 过程说明只在悬停时才出复制：它是一段段过程文字，常驻图标会把正文淹掉。
        val interaction = remember { MutableInteractionSource() }
        val hovered by interaction.collectIsHoveredAsState()
        // 过程说明：正文级字号/行高/颜色（阶段小标题仍保持小字灰色）。
        // 文本先 trim：模型常在段末带若干空行，BasicText 会照实渲染成一大片留白，
        // 去掉首尾空白后块高就只由实际文字决定。
        val process = item.text.trim()
        // 代码名词与 **加粗** 都在这一层处理：文本未变时不重复解析。
        val processText = remember(process) { processAnnotated(process) }
        Row(Modifier.fillMaxWidth().hoverable(interaction), verticalAlignment = Alignment.Top) {
            BasicText(
                text = processText,
                style = TextStyle(fontSize = 13.sp, lineHeight = 21.sp, color = textPrimary),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(4.dp))
            CopyIconButton(process, size = 12.dp, modifier = Modifier.padding(top = 2.dp), visible = hovered)
        }
        return
    }
    // 内容宽度由 MessageList 统一收敛（chatContentMaxWidth），这里只负责内部排版。
    SelectionContainer {
        Column(Modifier.fillMaxWidth()) {
            // 渲染器不支持 GFM 表格：先把表格降级成列表，避免整段竖线糊成一片。
            // 再把「整行加粗」的小节名升级成 ### 标题，让长回复重新有小节层级。
            // 接着把「文件：/改动：」这类行首标签加粗，模型不写 ** ** 时也能有层级。
            // 以文本为 key 缓存结果，流式刷新时不会每帧重新解析。
            val rendered = remember(item.text) {
                // 最后一步把「文件.kt:行号」「类名.成员」改写成可点击的引用 chip（见 [FilePathLinks]）：
                // 外观由 [InlineCodeChipRenderer.renderLink] 换成文件样式，点击在 IDE 里跳转。
                FilePathLinks.reduce(
                    MarkdownLabelBolder.reduce(
                        MarkdownSectionTitles.reduce(MarkdownTableReducer.reduce(item.text)),
                    ),
                )
            }
            CompositionLocalProvider(LocalComposerAppendable provides true) {
                Markdown(
                    markdown = rendered.ifBlank { " " },
                    modifier = Modifier.fillMaxWidth(),
                    // 自家 scheme 在 IDE 里跳转，http(s) 交给浏览器（之前没有回调，链接点了没反应）。
                    onUrlClick = { url -> FilePathLinks.open(project, url) },
                    // 显式传入样式与渲染器：不依赖 Markdown 默认参数去 CompositionLocal 里找，
                    // 免得某次 Jewel 升级/重载把文件引用退回默认行内代码样式。
                    markdownStyling = styling,
                    blockRenderer = renderer,
                )
            }
            // 底部一行：复制整段回答（Markdown 原文）+ 可选的用量/耗时信息。
            // 这里的复制常驻：最终回答是本轮最值得带走的内容，藏在悬停后容易找不到。
            Spacer(Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CopyIconButton(item.text)
                FavoriteStarButton(item.text)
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

/** 悬停提示的停留时长：太短会在扫过一排图标时连成一片，太长又像点了没反应。 */
private const val TOOLTIP_DELAY_MILLIS = 420L

/**
 * 图标 / 动作按钮的悬停提示：鼠标在按钮上停住一小会儿，才在它上方浮出一行说明。
 *
 * 不复用 Compose 的 `TooltipArea`（已废弃），而是复用 [SelectionIsolatedPopup] +
 * [HoverCardPositionProvider]：位置、留白与粘贴模式、上下文额度环的悬停卡片一致。
 * 提示层不接指针事件，鼠标从按钮移到提示上也不会被顶掉；[text] 为空时直接透传内容。
 */
@Composable
private fun TooltipBox(text: String?, enabled: Boolean = true, content: @Composable () -> Unit) {
    if (text.isNullOrBlank() || !enabled) {
        content()
        return
    }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var shown by remember { mutableStateOf(false) }
    // 悬停够久才弹：快速扫过整排工具按钮时不会一路弹出提示。
    LaunchedEffect(hovered, text) {
        if (hovered) {
            delay(TOOLTIP_DELAY_MILLIS)
            shown = true
        } else {
            shown = false
        }
    }
    val density = LocalDensity.current
    val gapPx = with(density) { 6.dp.roundToPx() }
    val positionProvider = remember(gapPx) { HoverCardPositionProvider(gapPx) }
    Box(Modifier.hoverable(interaction)) {
        content()
        if (shown) {
            SelectionIsolatedPopup(
                popupPositionProvider = positionProvider,
                onDismissRequest = { shown = false },
            ) {
                val shape = RoundedCornerShape(6.dp)
                Box(
                    Modifier
                        .widthIn(max = 240.dp)
                        .shadow(6.dp, shape)
                        .clip(shape)
                        .background(fieldBackground)
                        .border(1.dp, borderColor, shape)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    BasicText(text = text, style = TextStyle(fontSize = 11.sp, color = textPrimary))
                }
            }
        }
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

    /** 加入输入框：箭头落进方框，表示「把这一段搬下去」。 */
    const val APPEND = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><rect x="4" y="4" width="16" height="16" rx="3.5"/><path d="M12 8.5v7"/><path d="m9 12.5 3 3 3-3"/></svg>"""

    /** 取消某一条：收藏列表里的删除，比垃圾桶轻，不会和工具图标混。 */
    const val CLOSE = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="m6.5 6.5 11 11"/><path d="m17.5 6.5-11 11"/></svg>"""

    /**
     * 本轮上下文：一只眼睛，点开看这一轮实际拼给模型的现场快照。
     *
     * 眼白用三段显式 `C` 而不是圆弧或 `S`：插件自带的 SvgIcon 在圆弧转贝塞尔时会留缺口，
     * 12dp 下就成了一圈毛边。写死控制点后，Chrome 与 SvgIcon 两边的渲染结果一致。
     */
    const val CONTEXT = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="M2.9 12C5.5 6.9 8.6 5.3 12 5.3c3.4 0 6.5 1.6 9.1 6.7-2.6 5.1-5.7 6.7-9.1 6.7-3.4 0-6.5-1.6-9.1-6.7z"/><circle cx="12" cy="12" r="2.7"/></svg>"""
}

/** 复制成功后的对勾停留时长；短到不干扰阅读，又足够让人看到反馈。 */
private const val COPY_FEEDBACK_MILLIS = 1200L

/**
 * 通用「复制」按钮：把整块原文放进剪贴板，点击后短暂变成对勾。
 *
 * 拖选复制只适合截取片段；正文、工具入参与输出这类整块内容用这个按钮一键带走，
 * 复制的是原始文本（Markdown 源码、JSON 入参、命令输出），不是界面上的渲染结果。
 *
 * 默认只在所属内容被悬停时显示（[visible]）：一屏里同时挂着七八个复制图标会盖过内容本身，
 * 鼠标指向哪一块，才把这一块的按钮点亮。隐藏时仍然占位，
 * 出现/消失不会把同一行里的文字挤得左右跳动。
 */
@Composable
private fun CopyIconButton(
    text: String,
    modifier: Modifier = Modifier,
    size: Dp = 13.dp,
    visible: Boolean = true,
    tooltip: String = "复制",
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
    TooltipBox(tooltip, enabled = visible) {
        Box(
            modifier
                // 只是变透明，尺寸不变：布局位置固定，悬停前后的文字位置完全一致。
                .alpha(if (visible) 1f else 0f)
                .clip(RoundedCornerShape(4.dp))
                .background(if (hovered) chipBackground else Color.Transparent)
                // 隐藏时也不接指针：不能让人点到看不见的按钮。
                .then(if (visible) Modifier.hoverable(interaction) else Modifier)
                .then(
                    if (visible) {
                        Modifier.clickable {
                            clipboard.setText(AnnotatedString(text))
                            copied = true
                        }
                    } else {
                        Modifier
                    },
                )
                .padding(3.dp),
        ) {
            SvgGlyph(
                svg = if (copied) ActionIcons.CHECK else ActionIcons.COPY,
                size = size,
                tint = if (copied) textPrimary else textMuted,
            )
        }
    }
}

/**
 * 星标：点一下就把这段文本收进收藏夹，再点一次取消。
 *
 * 最终回答底部与复制按钮并排常驻：收藏是本轮最值得留下的东西，藏在悬停里就找不到入口了。
 * 用户消息下方那一行则和复制按钮一样跟着悬停出现（传 `visible`），显隐规则保持一致。
 * 已收藏时星标填上强调色，一眼能看出这段是不是已经在列表里。
 */
@Composable
private fun FavoriteStarButton(text: String, visible: Boolean = true) {
    val store = remember { FavoriteStore.getInstance() }
    // 读的是 Compose 镜像：在别处取消收藏时，这里的星标也要跟着变空心。
    val favorited = store.isFavorite(text)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    TooltipBox(if (favorited) "取消收藏" else "收藏", enabled = visible) {
        Box(
            Modifier
                // 只是变透明，尺寸不变：布局位置固定，悬停前后的文字位置完全一致。
                .alpha(if (visible) 1f else 0f)
                .clip(RoundedCornerShape(4.dp))
                .background(if (hovered && visible) chipBackground else Color.Transparent)
                // 隐藏时也不接指针：不能让人点到看不见的按钮。
                .then(if (visible) Modifier.hoverable(interaction) else Modifier)
                .then(
                    if (visible) {
                        Modifier.clickable { store.toggle(text) }
                    } else {
                        Modifier
                    },
                )
                .padding(3.dp),
        ) {
            SvgGlyph(
                svg = if (favorited) ComposerIcons.STAR_FILLED else ComposerIcons.STAR,
                size = 13.dp,
                tint = if (favorited) accentColor else textMuted,
            )
        }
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
            CopyIconButton(item.text, size = 12.dp, visible = hovered)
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

/**
 * 派发子代理的工具名。
 *
 * 它带回来的改动自成一张卡片（见 [SubAgentChangesBlock]），不进「本轮变更」：
 * 那些文件是子代理在自己的上下文里改的，主对话既没有执行前快照，也谈不上保留/撤销。
 * 同时它的自身正文要保留——「派了谁、这一步做成了什么」都在卡片里。
 */
private const val SUBAGENT_TOOL = "dispatch_subagent"

/**
 * 写计划的工具名。
 *
 * 它每推进一步都会重发整份清单，所以消息流里一张都不留（见 [dropPlanCards]），
 * 后续调用只用来刷输入框上方那张实时进度卡。
 */
private const val TODO_WRITE_TOOL = "todo_write"

@Composable
private fun ToolBlock(item: UiItem.Tool, project: Project, askUser: AskUserActions) {
    // ask_user 不是在「执行了什么」，而是在等用户做选择：渲染成带选项的提问卡片。
    askUserPrompt(item)?.let { prompt ->
        Column(Modifier.fillMaxWidth()) {
            AskUserCard(item, prompt, askUser)
            // 回答那一轮的现场快照挂在卡片下方（不是卡片里）：它是独立的一段原文，
            // 塞进边框会像卡片自己的内容；位置与形状和用户消息下方那份一致。
            item.answerUser?.let { UserContextPanel(it) }
        }
        return
    }
    // 写文件类工具：渲染成「文件名 + 状态 + 增删行数 + 查看变更」的卡片。
    // apply_patch 可能涉及多个文件，逐个堆叠。
    val changes = item.changes
    if (changes.isNotEmpty() && item.name != SUBAGENT_TOOL) {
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
                .clickable {
                    // 子代理卡片直接打开它的会话窗口：过程、工具调用、结论与继续追问都在那里，
                    // 在这张卡片里展开只能看到一段被截断的报告。
                    if (item.name == SUBAGENT_TOOL && item.callId.isNotBlank()) {
                        SubAgentTranscriptOpener.open(project, item.callId)
                    } else {
                        item.expanded = !item.expanded
                    }
                }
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
            CopyIconButton(toolCopyText(item), size = 12.dp, visible = hovered)
            Spacer(Modifier.width(4.dp))
            if (item.name == SUBAGENT_TOOL && item.callId.isNotBlank()) {
                // 这一行的点击不是展开，而是开窗口：箭头必须指向「另一个地方」，不能用折叠箭头。
                BasicText(text = "打开会话", style = TextStyle(fontSize = 11.sp, color = textMuted))
                Spacer(Modifier.width(4.dp))
                SvgGlyph(ComposerIcons.CHEVRON_RIGHT, 12.dp, textMuted)
            } else {
                FoldChevron(item.expanded)
            }
        }
        if (item.expanded) {
            Spacer(Modifier.height(4.dp))
            // 计划：工具结果是写给模型看的纯文本（`[ ]` 标记、「计划（完成 …」表头、「下一步：」尾部），
            // 原样铺开只会多一层噪声。这里按条目拆成有序列表（1./2./3.），不带状态符：
            // 这张卡留下的是「当时定下的那几步」，执行到哪一步看输入框上方那张（同源、唯一实时）。
            val plan = if (item.name == TODO_WRITE_TOOL && item.ok != false) todoItemsOf(item) else emptyList()
            if (plan.isNotEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(cardBackground)
                        .heightIn(max = 240.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                ) {
                    plan.forEachIndexed { index, step -> TodoRow(index, step) }
                }
            } else {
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
        // 子代理：报告留在卡片里，改过的文件单独一张可展开的清单。
        // 两层信息同时可见，且不用离开对话去开 IDE 的对照页。
        if (changes.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            SubAgentChangesBlock(item, changes, project)
        }
    }
}

/**
 * 子代理改过的文件：一张可折叠清单，点某个文件就在行下方展开 diff。
 *
 * 与「本轮变更」卡片分成两张：那张卡片的保留/撤销服务的是主对话自己的工具调用，
 * 子代理的改动只能回看（主对话没有它的执行前快照，也改不回原样）。
 * 展开态挂在工具卡上，离屏回收或切回历史都不会把用户的折叠弄丢。
 */
@Composable
private fun SubAgentChangesBlock(item: UiItem.Tool, changes: List<FileChangeUi>, project: Project) {
    val expanded = item.changesExpanded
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
                .clickable { item.changesExpanded = !expanded }
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                text = "子代理修改 · ${changes.size} 个文件",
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
            // 文件多时限制高度并滚动，避免把这后面的对话挤下去。
            // 滚动状态要拿到手：行内展开的 diff 超出视口时得把它带进来。
            val listScroll = remember { ScrollState(0) }
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 200.dp)
                    .verticalScroll(listScroll),
            ) {
                changes.forEach { change ->
                    // 一律行内展开：这里是回看子代理做了什么，不该在 IDE 里开一堆对照页。
                    RoundChangeRow(change, project, listScroll, inlineOnly = true)
                }
            }
        }
    }
}

/** ask_user 的结构化内容：问题与可选项；[recommendedIndex] 是模型推荐项的下标，-1 表示没有。 */
private class AskUserPrompt(
    val question: String,
    val options: List<String>,
    val recommendedIndex: Int = -1,
)

/**
 * 从工具入参解析 ask_user 的提问。
 *
 * 卡片按参数渲染而不是按 result 文本：result 是发给模型的纯文本，
 * 选项要能点就必须拿到结构化的一份。参数不合法时返回 null，退回普通工具卡。
 */
private fun askUserPrompt(item: UiItem.Tool): AskUserPrompt? {
    if (item.name != "ask_user") return null
    val args = runCatching {
        com.google.gson.JsonParser.parseString(item.arguments).asJsonObject
    }.getOrNull() ?: return null
    val question = args.get("question")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
    if (question.isEmpty()) return null
    val rawOptions = args.get("options")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
    val options = AskUserTool.optionsOf(rawOptions)
    // 模型可能把推荐项写成数字而不是字符串：gson 的 asString 对数字同样给 "2"。
    val recommended = args.get("recommended")
        ?.takeIf { it.isJsonPrimitive }
        ?.let { runCatching { it.asString }.getOrNull() }
    return AskUserPrompt(question, options, AskUserTool.recommendedIndexOf(options, recommended))
}

/** 复制提问卡片的文本：问题 + 带序号的选项，贴出去还能看懂。 */
private fun askUserCopyText(prompt: AskUserPrompt): String = buildString {
    append(prompt.question)
    prompt.options.forEachIndexed { index, option ->
        append('\n').append(index + 1).append(") ").append(option)
        if (index == prompt.recommendedIndex) append(AskUserTool.RECOMMENDED_MARK)
    }
}

/**
 * 把历史里的 ask_user 与它的下一条用户消息对上，回填「已回答」状态。
 *
 * 存储里没有「用户选了哪一项」，但 ask_user 结束本轮，用户的下一条消息就是答案。
 * 每条用户消息只回答它前面的最后一个提问（连发两次提问时不会串到同一句上）。
 *
 * 顺带把那条消息标成 [UiItem.User.answering]：答案不再画气泡（已写在卡片里）；
 * 轮次不受影响——它同样是新一轮的开头。
 */
private fun restoreAskUserAnswers(items: List<UiItem>) {
    var pending: UiItem.Tool? = null
    items.forEach { item ->
        when (item) {
            is UiItem.Tool -> if (item.name == "ask_user") pending = item
            is UiItem.User -> {
                val tool = pending
                pending = null
                if (tool != null) {
                    tool.answer = askUserAnswerOf(tool, item.text.trim())
                    // 这一轮的现场快照就挂在这条消息上：卡片要能把它展开给用户看。
                    tool.answerUser = item
                    item.answering = true
                }
            }
            else -> Unit
        }
    }
}

/**
 * 用户回答 → 选项文本。
 *
 * 精确点中某项就认它；只回了序号（`2`、`2)`）时按序号落到对应选项——
 * 卡片上就写着「回复序号即可」；其余一律视为自由回答，原样保留。
 */
private fun askUserAnswerOf(item: UiItem.Tool, answer: String): String? {
    if (answer.isEmpty()) return null
    val options = askUserPrompt(item)?.options.orEmpty()
    options.firstOrNull { it == answer }?.let { return it }
    val index = answer.trimEnd('。', '.', ')', '）').toIntOrNull() ?: return answer
    return options.getOrNull(index - 1) ?: answer
}

/**
 * 提问卡片的两种回答入口。
 *
 * [choose] 点选项：主输入框有草稿时先回填，否则直接发出；
 * [submit] 卡片自带输入框里写成一句回答：直接发出。
 * 两者都只在真正发出去后返回 true；false（正在生成、缺 Key、空文本）时卡片保持可操作。
 */
private class AskUserActions(
    val choose: (String) -> Boolean,
    val submit: (String) -> Boolean,
)

/**
 * ask_user 的提问卡片：问题 + 可直接点的选项 + 自由输入框。
 *
 * 与工具卡同一套几何（边框 + 6dp 圆角 + 8/5 标题行）。待答时正文始终可见——
 * 这是一张「等你回答」的卡片，折叠起来等于把问题藏了；答完自动收成一行摘要，
 * 「已回答 + 用户选了什么」，与工具卡、计划卡收起后的长相一致，点这一行可以回看原问题。
 * 点选项就把选项当成回答发出去（见 `ChatModel.answerQuestion`）；
 * 回答后该选项保持选中，其余选项置灰，避免同一个问题被重复回答。
 */
@Composable
private fun AskUserCard(item: UiItem.Tool, prompt: AskUserPrompt, actions: AskUserActions) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // 自由回答（没点选项）时没有哪一项会被选中：标题与提示统一用「已回答」。
    val answered = item.answer != null
    // 展开态挂在条目上（离屏回收、切会话都不会丢），默认跟随回答状态：
    // 待答摊开，答完收起。默认值是算出来的，不需要副作用，重组时自然收敛到新状态。
    val expanded = item.askUserExpanded ?: !answered
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .border(1.dp, borderColor, RoundedCornerShape(6.dp)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                // 与总览等摘要卡片同一个行高：两张卡片叠在同一列里时上下对齐。
                .heightIn(min = summaryRowHeight)
                .background(if (hovered) rowHoverColor else Color.Transparent)
                .hoverable(interaction)
                // 只有答完才能点：待答的卡片必须把问题和选项摊在眼前。
                .clickable(enabled = answered) { item.askUserExpanded = !expanded }
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolIcon(item.name)
            Spacer(Modifier.width(6.dp))
            BasicText(
                text = if (answered) "已回答" else "向你提问",
                // 已答的卡片不再需要抢注意力：标题降为次要色，答案才是这一行要看的信息。
                style = TextStyle(fontSize = 12.sp, color = if (answered) textMuted else textPrimary),
            )
            if (answered) {
                // 收起后靠这一行回看「当时选了什么」：与工具卡的「名字 + 摘要」同构。
                Spacer(Modifier.width(6.dp))
                BasicText(
                    text = item.answer.orEmpty(),
                    style = TextStyle(fontSize = 12.sp, color = textPrimary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.width(4.dp))
            CopyIconButton(askUserCopyText(prompt), size = 12.dp, visible = hovered)
            // 现场快照挂在回答这句话的那条消息上：答案不画气泡，这里就是它唯一的入口。
            // 与复制按钮同一排、同一套悬停显隐，两个图标也跟工具卡上的操作区对齐。
            item.answerUser?.takeIf { !it.context.isNullOrBlank() }?.let { user ->
                Spacer(Modifier.width(4.dp))
                UserContextButton(user, hovered)
            }
            if (answered) {
                Spacer(Modifier.width(4.dp))
                FoldChevron(expanded)
            }
        }
        if (!answered || expanded) {
            AskUserBody(item, prompt, actions, answered)
        }
    }
}

/**
 * 提问卡片的正文：问题、选项与自由输入框。
 *
 * 已答且展开时也走这里：选项退成静止清单（选中项高亮、其余置灰），输入框不再出现——
 * 回看时关心的是「当时问了什么、还能选什么」，不需要再回答一次。
 */
@Composable
private fun AskUserBody(
    item: UiItem.Tool,
    prompt: AskUserPrompt,
    actions: AskUserActions,
    answered: Boolean,
) {
    val answer = item.answer
    Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 2.dp, bottom = 6.dp)) {
        BasicText(
            text = prompt.question,
            style = TextStyle(fontSize = 13.sp, color = textPrimary, lineHeight = 19.sp),
        )
        if (prompt.options.isNotEmpty()) {
            // 已答后选项退成纯文字，不需要那么大间距；待答时留着便于点击。
            Spacer(Modifier.height(if (answered) 4.dp else 7.dp))
            prompt.options.forEachIndexed { index, option ->
                if (index > 0) Spacer(Modifier.height(3.dp))
                AskUserOptionRow(
                    index = index + 1,
                    text = option,
                    recommended = index == prompt.recommendedIndex,
                    chosen = answer != null && answer == option,
                    dimmed = answer != null && answer != option,
                    onClick = {
                        if (answer == null && actions.choose(option)) item.answer = option
                    },
                )
            }
        }
        if (!answered) {
            Spacer(Modifier.height(6.dp))
            // 选项之外总还有别的话要说：卡片自带输入框，
            // 用户不必先点一个选项、再去主输入框里另行打字。
            AskUserAnswerField(
                // 接着选项排下去：它就是清单里的下一项，只是这行可以自己写。
                index = prompt.options.size + 1,
                placeholder = if (prompt.options.isEmpty()) "输入你的回答…" else "也可以自己输入回答…",
                onSubmit = { text ->
                    val reply = text.trim()
                    // 发出去了才锁卡片：正在生成或缺 Key 时输入框还在，写好的内容不丢。
                    if (reply.isEmpty() || !actions.submit(reply)) {
                        false
                    } else {
                        // send() 里的 settlePendingAskUser 已按「选项 / 序号 / 自由回答」
                        // 归一化写过一次（手敲「2」会落到第 2 个选项）。
                        // 只有它没认领（同时挂着多张待答卡片时才会发生）才拿原文兜底，
                        // 否则会把归一化结果覆盖成原文，选中态就丢了。
                        if (item.answer == null) item.answer = reply
                        true
                    }
                },
            )
        }
    }
}

/**
 * 提问卡片里的一个选项。
 *
 * 三种状态用「底色」而不是「颜色深浅」区分：
 * 待答——每行都有底色，看上去就是可点的；
 * 选中——强调色浅底 + 细描边 + ✓，是整张卡唯一被强调的一行；
 * 其余（已答后）——底色抽掉、文字转灰，退成一份静止的清单，
 * 不再和「已回答」的标题抢注意力。
 *
 * [recommended] 只是模型给出的偏好，不是对用户的选择施压：用一枚小徽标标在行尾，
 * 底色与可点性仍由上面三种状态决定，用户点别的不会被拦。
 */
@Composable
private fun AskUserOptionRow(
    index: Int,
    text: String,
    recommended: Boolean,
    chosen: Boolean,
    dimmed: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(6.dp)
    val background = when {
        chosen -> accentColor.copy(alpha = 0.10f)
        dimmed -> Color.Transparent
        hovered -> rowHoverColor
        else -> chipBackground
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(background)
            .border(
                width = 1.dp,
                color = if (chosen) accentColor.copy(alpha = 0.30f) else Color.Transparent,
                shape = shape,
            )
            .hoverable(interaction)
            .clickable(enabled = !dimmed) { onClick() }
            .padding(horizontal = 7.dp, vertical = 5.dp),
        // 选项文本经常折成两行：序号/✓ 对齐首行而不是整行居中，
        // 否则标记会落在一行字的中间，看着像浮动的小图标。
        verticalAlignment = Alignment.Top,
    ) {
        BasicText(
            text = if (chosen) "✓" else index.toString(),
            style = TextStyle(
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = if (dimmed) textMuted.copy(alpha = 0.7f) else accentColor,
            ),
            modifier = Modifier.width(14.dp).padding(top = 1.dp),
        )
        Spacer(Modifier.width(3.dp))
        BasicText(
            text = text,
            style = TextStyle(
                fontSize = 12.sp,
                color = if (dimmed) textMuted else textPrimary,
                lineHeight = 17.sp,
            ),
            modifier = Modifier.weight(1f),
        )
        if (recommended) {
            Spacer(Modifier.width(6.dp))
            BasicText(
                text = "推荐",
                style = TextStyle(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (dimmed) textMuted.copy(alpha = 0.7f) else accentColor,
                ),
                modifier = Modifier
                    .padding(top = 1.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (dimmed) Color.Transparent else accentColor.copy(alpha = 0.12f))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
    }
}

/**
 * 提问卡片自带的自由输入行：选项之外的回答直接在这里写。
 *
 * 与主输入框刻意分开：写在这张卡片里的句子就是「对这个问题」的回答，
 * 不会被主输入框里残留的草稿拖住（点选项走 `choose`，那条路径才需要先保住草稿）。
 * 提交失败（正在生成、缺 Key）时保留已写内容，什么都不丢。
 */
@Composable
private fun AskUserAnswerField(
    index: Int,
    placeholder: String,
    onSubmit: (String) -> Boolean,
) {
    // 整条消息在 SelectionContainer 里（正文可拖选复制）。输入框必须退出这层选区接管：
    // 否则在输入框里拖选文字会被外层当成「选中整条消息」，自己编辑不了自己的文字。
    DisableSelection { AskUserAnswerRow(index, placeholder, onSubmit) }
}

@Composable
private fun AskUserAnswerRow(
    index: Int,
    placeholder: String,
    onSubmit: (String) -> Boolean,
) {
    var text by remember { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val canSubmit = text.isNotBlank()
    fun submit(): Boolean {
        if (!onSubmit(text)) return false
        text = ""
        return true
    }
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 26.dp)
            .clip(shape)
            .background(fieldBackground)
            .border(1.dp, if (focused) accentColor.copy(alpha = 0.55f) else borderColor, shape)
            // 输入行高于文字本身：点在内边距上也应该把光标给到输入框。
            // 不要点击水波纹：这里只是把焦点引导到输入框，背景不该闪一下。
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { runCatching { focus.requestFocus() } }
            .padding(start = 7.dp, end = 3.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 序号与选项行同宽同色：整列文字左边缘对齐，输入行不会突出来一块。
        BasicText(
            text = index.toString(),
            style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = accentColor),
            modifier = Modifier.width(14.dp),
        )
        Spacer(Modifier.width(3.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) {
                BasicText(placeholder, style = TextStyle(fontSize = 12.sp, color = textMuted))
            }
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                textStyle = TextStyle(fontSize = 12.sp, color = textPrimary),
                cursorBrush = SolidColor(accentColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 18.dp)
                    .focusRequester(focus)
                    .onFocusChanged { focused = it.isFocused }
                    .onPreviewKeyEvent { event ->
                        // Enter 直接发出，与主输入框一致；Shift+Enter 保留给未来的换行。
                        if (event.type == KeyEventType.KeyDown &&
                            (event.key == Key.Enter || event.key == Key.NumPadEnter) &&
                            !event.isShiftPressed
                        ) {
                            submit()
                            return@onPreviewKeyEvent true
                        }
                        false
                    },
            )
        }
        Spacer(Modifier.width(4.dp))
        TooltipBox("发送回答") {
            Box(
                Modifier
                    .size(20.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (canSubmit) accentColor else chipBackground)
                    .then(if (canSubmit) Modifier.clickable { submit() } else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                SvgGlyph(ComposerIcons.SEND, 11.dp, if (canSubmit) Color.White else textMuted)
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
 *
 * 文件块挂的是链接而不是纯样式：`BasicText` 只对 [LinkAnnotation] 派发点击，
 * 只加 `SpanStyle` 的引用看起来一样却点不动。外观仍由 [referenceChipLinkStyles] 提供
 * （与最终回复里的引用 chip 同一份），点击交给 [FilePathLinks.open]。
 */
private fun userTextWithMentions(
    project: Project,
    raw: String,
    mentions: List<String>,
    mentionPaths: Map<String, String> = emptyMap(),
): AnnotatedString {
    // 引用块标签只服务提示词：气泡里去掉标签本身，正文淡一档，和用户自己写的话分开。
    val (text, quoted) = splitQuotedAnswers(raw)
    if (text.isEmpty()) return AnnotatedString(text)
    val blocks = if ('@' in text) {
        mentionBlocks(text, mentions).ifEmpty { bubbleMentionBlocks(text) }
    } else {
        emptyList()
    }
    val builder = AnnotatedString.Builder(text)
    quoted.forEach { builder.addStyle(quotedSpanStyle(), it.first, it.last + 1) }
    blocks.forEach { block ->
        val reference = text.substring(block.start, block.end)
        // 行范围与 `@` 都不是文件名的一部分，查路径快照前先剥掉。
        val path = mentionPaths[stripMentionRange(reference.removePrefix("@"))]
        val url = FilePathLinks.mentionUrl(reference, path)
        if (url == null) {
            // 认不出的引用退回纯样式：至少外观还与输入框里的文件块一致。
            builder.addStyle(mentionSpanStyle(), block.start, block.end)
            return@forEach
        }
        builder.addLink(
            LinkAnnotation.Clickable(
                url,
                referenceChipLinkStyles,
                LinkInteractionListener { FilePathLinks.open(project, url) },
            ),
            block.start,
            block.end,
        )
    }
    return builder.toAnnotatedString()
}

/**
 * 拆出气泡里的引用块：去掉标签本身，并记下正文在新文本里的区间。
 *
 * 标签是给模型看的，界面上读起来只是一段乱码。没有闭合的标签原样保留——
 * 用户可能正在改这段草稿，半截标签不该把后面的文字一起吞掉。
 */
private fun splitQuotedAnswers(raw: String): Pair<String, List<IntRange>> {
    if (!raw.contains(QUOTED_ANSWER_OPEN)) return raw to emptyList()
    val sb = StringBuilder(raw.length)
    val ranges = ArrayList<IntRange>()
    var from = 0
    while (true) {
        val open = raw.indexOf(QUOTED_ANSWER_OPEN, from)
        if (open < 0) break
        val bodyStart = open + QUOTED_ANSWER_OPEN.length
        val close = raw.indexOf(QUOTED_ANSWER_CLOSE, bodyStart)
        if (close < 0) break
        sb.append(raw, from, open)
        val body = raw.substring(bodyStart, close).trim()
        if (body.isNotEmpty()) {
            val start = sb.length
            sb.append(body)
            ranges += start until start + body.length
        }
        from = close + QUOTED_ANSWER_CLOSE.length
    }
    sb.append(raw, from, raw.length)
    return sb.toString() to ranges
}

/** 引用段在气泡里的样子：比正文淡一档，暗示「这段不是我说的」。 */
private fun quotedSpanStyle(): SpanStyle = SpanStyle(color = textMuted)

/**
 * 草稿里引用块标签字面的位置。
 *
 * 输入框只淡化它们、不隐藏也不改长度：标签仍然是普通文字，光标能进去、能整段删掉；
 * 隐藏需要 OffsetMapping 映射，一旦算错就会让光标跳到别处。
 */
private fun quotedTagRanges(raw: String): List<IntRange> {
    if (!raw.contains(QUOTED_ANSWER_OPEN)) return emptyList()
    val ranges = ArrayList<IntRange>()
    var from = 0
    while (true) {
        val open = raw.indexOf(QUOTED_ANSWER_OPEN, from)
        if (open < 0) break
        ranges += open until open + QUOTED_ANSWER_OPEN.length
        val close = raw.indexOf(QUOTED_ANSWER_CLOSE, open + QUOTED_ANSWER_OPEN.length)
        if (close < 0) break
        ranges += close until close + QUOTED_ANSWER_CLOSE.length
        from = close + QUOTED_ANSWER_CLOSE.length
    }
    return ranges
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
    /** 内联补全尾巴：只追加在显示层，不进入 TextFieldValue。 */
    private val ghost: String = "",
    private val ghostStyle: SpanStyle = SpanStyle(),
    /** 引用块标签的淡化样式：标签是给模型看的，留在草稿里但不该抢正文的注意力。 */
    private val tagStyle: SpanStyle = SpanStyle(),
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val builder = AnnotatedString.Builder(text)
        if (text.isNotEmpty() && names.isNotEmpty()) {
            mentionBlocks(text.text, names).forEach { builder.addStyle(style, it.start, it.end) }
        }
        if (text.isNotEmpty()) {
            quotedTagRanges(text.text).forEach { builder.addStyle(tagStyle, it.first, it.last + 1) }
        }
        if (ghost.isEmpty()) return TransformedText(builder.toAnnotatedString(), OffsetMapping.Identity)
        builder.append(ghost)
        builder.addStyle(ghostStyle, text.length, text.length + ghost.length)
        // 追加区在原文之外：两个方向的偏移都夹回原文范围，光标只能落在草稿里，
        // 选区、退格与文件块定位也就都看不到这段尾巴。
        return TransformedText(builder.toAnnotatedString(), GhostOffsetMapping(text.length))
    }
}

/** 把原文长度之后的偏移全部折回原文末尾：显示层多出来的 ghost 不可编辑、不可选中。 */
private class GhostOffsetMapping(private val length: Int) : OffsetMapping {
    override fun originalToTransformed(offset: Int): Int = offset.coerceIn(0, length)
    override fun transformedToOriginal(offset: Int): Int = offset.coerceIn(0, length)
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
private fun Composer(panel: ChatComposePanel, model: ChatModel, listState: LazyListState) {
    var modeMenuOpen by remember { mutableStateOf(false) }
    // 历史提问浮层是否展开；与引用选择器、收藏浮层互斥，同一时刻只留一个。
    var historyOpen by remember { mutableStateOf(false) }
    // 收藏浮层是否展开：入口是本行工具按钮，列表里每条都带复制与插入。
    var favoritesOpen by remember { mutableStateOf(false) }
    // 选择框宽度与模式按钮严格对齐，用实测像素宽度而不是估算值。
    var modeAnchorWidth by remember { mutableStateOf(0) }
    // 引用插入后把焦点还给输入框，方便继续输入。
    val inputFocus = remember { FocusRequester() }

    // 右键菜单「添加到对话 / 编辑」插入文件引用后，把焦点交给输入框，用户可以立刻接着写问题。
    LaunchedEffect(model.inputFocusTick) {
        if (model.inputFocusTick > 0) runCatching { inputFocus.requestFocus() }
    }
    // 块样式：强调色文字 + 12% 强调色浅底（与 chip / 列表选中态的用量一致）。
    // 文件引用与图片块共用同一套：两者都是输入框里的一整块，颜色与整块删除必须完全一致。
    // 只有从选择器插入过的文件名、以及还留在草稿里的图片块才会被渲染成块。
    val chipNames = model.mentionNames + model.imageChipNames
    // 内联补全尾巴：只交给 visualTransformation 画在原文之后，input 一个字符都不增。
    val ghost = model.ghostSuffix
    val mentionHighlight = remember(accentColor, chipNames, ghost) {
        MentionHighlightTransformation(
            style = mentionSpanStyle(),
            names = chipNames,
            ghost = ghost,
            ghostStyle = SpanStyle(color = textMuted.copy(alpha = 0.65f)),
            tagStyle = SpanStyle(color = textMuted.copy(alpha = 0.55f)),
        )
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
        // 引用 / 图片 / 历史提问 / 收藏 / 技能，右侧放上下文进度环。
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box {
                ComposerToolButton(ComposerIcons.AT, tooltip = "引用文件") {
                    historyOpen = false
                    favoritesOpen = false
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
            ComposerToolButton(ComposerIcons.IMAGE, tooltip = "添加图片") { model.pickImages() }
            // 第三个按钮：本会话的历史提问浮层。展开时按钮进入选中态。
            Box {
                ComposerToolButton(ComposerIcons.QUESTIONS, selected = historyOpen, tooltip = "历史提问") {
                    historyOpen = !historyOpen
                    if (historyOpen) {
                        model.closeMentionPicker()
                        favoritesOpen = false
                    }
                }
                if (historyOpen) {
                    HistoryQuestionPopup(
                        // 与消息列表同一套排序规则，序号即显示顺序；每条提问都是一轮，回答也上榜。
                        questions = orderedItems(model.activeSession.items)
                            .filterIsInstance<UiItem.User>(),
                        selected = model.selectedHistoryQuestion,
                        onDismiss = { historyOpen = false },
                        onPick = { question ->
                            historyOpen = false
                            model.jumpToHistoryQuestion(question)
                        },
                    )
                }
            }
            // 第四个按钮：收藏浮层。星标入口与最终回答底部的星标写同一份列表。
            Box {
                ComposerToolButton(ComposerIcons.STAR, selected = favoritesOpen, tooltip = "收藏夹") {
                    favoritesOpen = !favoritesOpen
                    if (favoritesOpen) {
                        model.closeMentionPicker()
                        historyOpen = false
                    }
                }
                if (favoritesOpen) {
                    FavoritesPopup(
                        favorites = FavoriteStore.getInstance().favorites,
                        onDismiss = { favoritesOpen = false },
                        // 插入后收起浮层：已经拿到东西了，再盖着输入框没有意义。
                        onInsert = { text ->
                            favoritesOpen = false
                            model.insertFavoriteText(text)
                        },
                        onRemove = { item -> FavoriteStore.getInstance().remove(item.id) },
                    )
                }
            }
            ComposerToolButton(ComposerIcons.SCISSORS, tooltip = "技能") { model.notify("暂无可用技能") }
            // 粘贴模式开关：纯文本 / 行号引用，悬停显示当前模式。
            PasteModeButton(model)
            Spacer(Modifier.weight(1f))
            // 翻页按钮：紧挨上下文用量环左右排列。
            // 放在这里而不是压在消息区右下角：不盖住长回答的最后几行，工具行位置恒定，
            // 每轮都在同一处，不用满屏幕找。
            val jumpTarget = latestQuestionOf(model.activeSession.items)
            if (model.activeSession.items.isNotEmpty()) {
                ScrollNavButtons(
                    canJumpUp = jumpTarget != null,
                    canJumpDown = listState.canScrollForward,
                    onJumpUp = { jumpTarget?.let(model::jumpToHistoryQuestion) },
                    // 回到底部并恢复自动跟随：与发送后强制贴底共用同一条通道，
                    // 流式回答会继续跟着跑。
                    onJumpDown = { model.scrollToBottomTick++ },
                )
                Spacer(Modifier.width(4.dp))
            }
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
            // 候选的第 2、3 条：首条已经交给占位符与内联补全，其余几条放在这里，
            // 否则为它们付的 token 就白花了。点击直接填入输入框，光标落到末尾。
            // 一旦开始输入就整行收起：用户在写自己的句子时不需要更多建议。
            val extraSuggestions = model.suggestionList.drop(1)
            if (model.inputText.isEmpty() && extraSuggestions.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    extraSuggestions.forEach { candidate ->
                        BasicText(
                            text = candidate,
                            style = TextStyle(fontSize = 11.sp, color = textMuted),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .clip(RoundedCornerShape(8.dp))
                                .background(chipBackground)
                                .clickable { model.applySuggestion(candidate) }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 26.dp)) {
                if (model.inputText.isEmpty()) {
                    // 有轮末预测时把第一条候选直接当占位符：回车前就能看到「接下来大概要说什么」。
                    // 候选不进 TextFieldValue，@ 文件块的偏移与光标都不受影响。
                    val predicted = model.suggestedInput
                    BasicText(
                        text = predicted ?: "提问或输入\"/\"快捷命令",
                        style = TextStyle(
                            fontSize = 13.sp,
                            color = if (predicted != null) textPrimary.copy(alpha = 0.45f) else textMuted,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = model.input,
                    // 删掉图片块后立即回收它的图片数据：看不见的图不该继续占名额、也不该被发出去。
                    onValueChange = {
                        model.input = it
                        model.pruneImageChips()
                    },
                    textStyle = TextStyle(fontSize = 13.sp, color = textPrimary),
                    // 文件和图片块在输入框内一律以强调色标签呈现，与页面里 chip 的强调色用法一致。
                    visualTransformation = mentionHighlight,
                    cursorBrush = SolidColor(textPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 22.dp, max = 120.dp)
                        .focusRequester(inputFocus)
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown) {
                                // Tab 接受补全（ghost 尾巴或空输入时的首条候选）；
                                // 没有可接受的内容就返回 false，Tab 继续用于焦点切换。
                                if (event.key == Key.Tab && !event.isShiftPressed &&
                                    model.acceptSuggestion()
                                ) {
                                    return@onPreviewKeyEvent true
                                }
                                // Esc 收起本轮候选：用户不认同这次预测时手动关掉，不必等它过期。
                                if (event.key == Key.Escape && model.dismissSuggestions()) {
                                    return@onPreviewKeyEvent true
                                }
                                // 退格/删除命中文件块、图片块时整块移除，不逐字拆开。
                                val deleted = when (event.key) {
                                    Key.Backspace -> backspaceMentionBlock(model.input, chipNames)
                                    Key.Delete -> deleteMentionBlock(model.input, chipNames)
                                    else -> null
                                }
                                if (deleted != null) {
                                    model.input = deleted
                                    model.pruneImageChips()
                                    return@onPreviewKeyEvent true
                                }
                                // 剪贴板里是截图（或 Finder 里复制的图片文件）时接管粘贴：
                                // 与文件引用一样插成 `@名字` 块；文字粘贴返回 false，仍走输入框默认行为。
                                if ((event.isMetaPressed || event.isCtrlPressed) && event.key == Key.V &&
                                    model.pasteImageFromClipboard()
                                ) {
                                    return@onPreviewKeyEvent true
                                }
                                // 行号模式下粘贴：换成 @文件#L起-止 引用块；
                                // 定位不到出处时返回 false，仍走输入框默认的纯文本粘贴。
                                if ((event.isMetaPressed || event.isCtrlPressed) && event.key == Key.V &&
                                    model.pasteAsReference && model.pasteReferenceFromClipboard()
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
                    ComposerChip(onClick = { modeMenuOpen = !modeMenuOpen }, tooltip = "对话模式") {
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
                            listOf("Craft", "Chat", "Plan").forEach { option ->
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
                    tooltip = "润色提示词",
                    onClick = { model.polishPrompt() },
                ) {
                    if (model.polishing) {
                        PolishingSpinner(textPrimary, 15.dp)
                    } else {
                        SvgGlyph(ComposerIcons.SPARKLES, 15.dp, textMuted)
                    }
                }
                Spacer(Modifier.width(6.dp))
                // 发送按钮跟随当前会话：本会话正在生成时显示停止，别的标签页在跑不影响这里继续发。
                // 队列暂停（等用户回答）时不算「在跑」：那时点停止只会把排队的消息全清掉，
                // 而用户想做的其实是发一句回答，所以按钮保持发送。
                val generating = model.activeSession.generating
                val active = model.inputText.isNotBlank() || model.hasImages || generating
                ComposerSquareButton(
                    svg = if (generating) ComposerIcons.STOP else ComposerIcons.SEND,
                    tint = if (active) Color.White else textPrimary,
                    background = if (active) accentColor else chipBackground,
                    tooltip = if (generating) "停止生成" else "发送",
                    onClick = { if (generating) model.stop() else model.send() },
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
private fun ComposerToolButton(
    svg: String,
    selected: Boolean = false,
    tooltip: String? = null,
    onHoverChange: ((Boolean) -> Unit)? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // 需要悬停卡片时把状态交出去：按钮自身只负责画背景。
    LaunchedEffect(hovered) { onHoverChange?.invoke(hovered) }
    val shape = RoundedCornerShape(6.dp)
    // 悬停用 chip 底色、选中用强调色浅底 + 描边，和模式 chip / 列表项保持同一套状态语言。
    TooltipBox(tooltip) {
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
}

/** 剪贴板内容在编辑器里的出处：文件绝对路径 + 起止行（1-based，含两端）。 */
private data class ClipboardSource(val path: String, val startLine: Int, val endLine: Int)

/**
 * 粘贴模式开关：纯文本 ⇄ 行号引用。
 *
 * 纯文本把剪贴板原样贴进来；行号引用把复制到的代码换成 `@文件#L起-止` 块，
 * 正文里只留一条引用，模型按行号自己去读原文。
 *
 * 按钮本身只有一个图标，模式文字放在悬停卡片里：工具行宽度紧张，
 * 常驻文字会把后面按钮挤走；强调色选中态只告诉人「开着」，具体含义靠悬停查看。
 */
@Composable
private fun PasteModeButton(model: ChatModel) {
    var buttonHovered by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    val cardInteraction = remember { MutableInteractionSource() }
    val cardHovered by cardInteraction.collectIsHoveredAsState()
    val density = LocalDensity.current
    val gapPx = with(density) { 6.dp.roundToPx() }
    val positionProvider = remember(gapPx) { HoverCardPositionProvider(gapPx) }

    // 鼠标从按钮移到卡片上时会瞬间失去 hover；留一小段宽限期，卡片不会闪断。
    LaunchedEffect(buttonHovered, cardHovered) {
        if (buttonHovered || cardHovered) {
            expanded = true
        } else {
            delay(140)
            expanded = false
        }
    }

    Box {
        ComposerToolButton(
            svg = ComposerIcons.LINE_REFERENCE,
            selected = model.pasteAsReference,
            onHoverChange = { buttonHovered = it },
        ) {
            model.pasteAsReference = !model.pasteAsReference
        }
        if (expanded) {
            SelectionIsolatedPopup(
                popupPositionProvider = positionProvider,
                onDismissRequest = {
                    buttonHovered = false
                    expanded = false
                },
            ) {
                val shape = RoundedCornerShape(10.dp)
                Column(
                    Modifier
                        .widthIn(min = 190.dp, max = 240.dp)
                        .shadow(8.dp, shape)
                        .clip(shape)
                        .background(fieldBackground)
                        .border(1.dp, borderColor, shape)
                        .hoverable(cardInteraction)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    BasicText(
                        text = "粘贴模式",
                        style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = textMuted),
                    )
                    Spacer(Modifier.height(6.dp))
                    BasicText(
                        text = if (model.pasteAsReference) "行号引用" else "纯文本",
                        style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = textPrimary),
                    )
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        text = if (model.pasteAsReference) {
                            "粘贴时把复制的代码换成 @文件#L起-止 引用块"
                        } else {
                            "粘贴时原样贴入剪贴板里的文字"
                        },
                        style = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, color = textMuted),
                    )
                }
            }
        }
    }
}

/** 灰底圆角 chip，用于模式 / 模型 / 技能这类带文字的按钮。 */
@Composable
private fun ComposerChip(
    onClick: () -> Unit,
    tooltip: String? = null,
    background: Color = chipBackground,
    content: @Composable RowScope.() -> Unit,
) {
    TooltipBox(tooltip) {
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
}

/** 28×28 的方形插槽：内容由调用方决定，[enabled] 为 false 时不响应点击。 */
@Composable
private fun ComposerSquareSlot(
    background: Color,
    enabled: Boolean,
    tooltip: String? = null,
    onClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    TooltipBox(tooltip) {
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

/** 对话消息列允许的最大滑动速度：超过此速度会被限制，避免快速滑动时一冲到列表顶部。 */
private const val MAX_FLING_VELOCITY = 300f

/** 历史提问跳转后的高亮时长：足够看清定位，又不会长时间干扰阅读。 */
private const val QUESTION_HIGHLIGHT_MILLIS = 1500L

/**
 * 限速的 FlingBehavior：防止快速滑动加速度过大时直接冲到列表边界。
 * 对话场景下过度的惯性滑动会造成视觉困扰，这里把最大速度限在 300dp/s。
 */
private class BoundedFlingBehavior : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        // 把速度夹在允许范围内，消除过度加速的惯性。
        val boundedVelocity = initialVelocity.coerceIn(-MAX_FLING_VELOCITY, MAX_FLING_VELOCITY)
        // 返回被限制后的速度，让 Compose 用它继续减速动画。
        return boundedVelocity
    }
}


/** 贴底时额外下滚的距离：越界会被 LazyList 夹住，用于让高于视口的最后一项真正露到底部。 */
private const val SCROLL_TO_BOTTOM_OVERSCROLL = 100_000f

/**
 * 贴底最多补滚几次。
 *
 * 一屏以上的末项一次 `scrollBy` 只能露出已测量到的部分，需要几轮「重新测量 + 再滚」；
 * 上限用来兜住「停在列表中途」这种还能继续往下滚、但永远到底不了的情况，避免死循环。
 */
private const val SCROLL_TO_BOTTOM_MAX_PASSES = 8

/**
 * 等待「末项被测量出来」的单轮超时。
 *
 * `scrollBy` 在末项还没测量时会被夹成 0，看起来与「已经到底」完全一样；贴底前先等它的
 * 尺寸出现在 `visibleItemsInfo` 里。正常一两帧就有结果，超时只是防止某一项始终不进视口
 * 时把整个贴底流程挂住。
 */
private const val BOTTOM_MEASURE_TIMEOUT_MILLIS = 120L

/**
 * 首次贴底的兜底等待时长。
 *
 * 正常情况下视口高度在第一帧布局后就变成非零，贴底随即完成；只有面板还没真正显示
 * （例如工具窗仍收起）时才走这条超时：宁可先露出当前位置，也不能让消息区一直空白。
 */
private const val PIN_TIMEOUT_MILLIS = 400L

/**
 * 双击会话标签的判定窗口。
 *
 * 与系统双击超时同量级：太短会让「连点两次切页」被误判成重命名，
 * 太长则重命名要点两下都不一定命中。
 */
private const val TAB_DOUBLE_TAP_MILLIS = 300L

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

/**
 * 轮末预测的开头（临时关掉时改这里：false = 不发旁路请求，也不出候选）。
 *
 * 关掉的理由不限于效果：它是每轮结束后的第二次请求，会在 `Praxis.Request` 旁边多出一串
 * `Praxis.PredictInput` 日志，排查主请求缓存命中时算干扰项。改回 true 即恢复，其余代码不用动。
 */
private const val SUGGESTIONS_ENABLED = false

/** 轮末预测的候选条数：显示只用第一条，其余留给后续的前缀补全。 */
private const val SUGGEST_COUNT = 3

/**
 * 单条候选的字符上限。
 *
 * 这里要的是「一句能直接发送的话」：短了（“继续”“好的”）没有信息量，用户还得自己补全；
 * 长了占位符会截断。40 字差不多是中文一句完整指令的长度（带上文件或函数名）。
 */
private const val SUGGEST_MAX_CHARS = 40

/** 预测温度略高：三条候选要覆盖不同方向，而不是同一句话的三种说法。 */
private const val SUGGEST_TEMPERATURE = 0.8

/** 预测的输出上限：三条 40 字候选 + 换行 ≈ 180 token，留出余量免得第三句被截断。 */
private const val SUGGEST_MAX_TOKENS = 240

/** 预测的网络超时：它只是锦上添花，卡住就放弃，绝不能拖住下一轮发送。 */
private const val SUGGEST_TIMEOUT_SECONDS = 30L

/** 预测请求的日志：前缀逐条对比与 usage 只在这里可见，排查缓存先看它。 */
private val PREDICT_LOG = Logger.getInstance("Praxis.PredictInput")

/** 主请求的日志：带图的提问记一行张数与体积；每次模型调用记一行用量与耗时。
 *
 * 排查前缀缓存看后者：`cached` 接近 `prompt` 才是真的命中了，`miss` 突然变大就是这一整段重算。
 */
private val REQUEST_LOG = Logger.getInstance("Praxis.Request")

private const val SUGGEST_SYSTEM_PROMPT = """你是输入补全器。读上面的对话，写出提问者接下来最可能输入的三句话。
规则：
1. 每行一句，共三行。不要编号、引号、项目符号、解释或代码块。
2. 每句最多 $SUGGEST_MAX_CHARS 个字，写成可以直接发送的完整一句：说清对象和动作（哪个文件、哪个符号、什么现象要改成什么），不要只写「继续」「好的」这类没有信息量的短句。
3. 三句覆盖不同方向：一句追问细节，一句要求继续或执行，一句纠正或补充约束。
4. 不要复述用户已经说过的内容，不要替助手回答，不要调用任何工具。"""

/** 行首编号（`1.` / `1、` / `1)`）与列表符号，解析时统一剥掉。 */
private val SUGGEST_INDEX_PREFIX = Regex("^\\d+\\s*[.、)）,，:：]\\s*")

/**
 * 从模型输出里取候选：一行一句，剥掉编号/引号/列表符号，丢掉解释性长句与空行。
 *
 * 模型偶尔会加上「用户：」前缀或整段分析，这里一律收敛成能直接放进输入框的短句。
 */
private fun parseSuggestions(raw: String): List<String> =
    raw.lineSequence()
        .map { it.trim() }
        .map { SUGGEST_INDEX_PREFIX.replace(it, "") }
        .map { it.removePrefix("- ").removePrefix("* ").removePrefix("用户：").removePrefix("用户:") }
        .map { it.trim('"', '\'', '“', '”', '‘', '’', '「', '」', '『', '』', '`', ' ') }
        .filter { it.isNotEmpty() && it.length <= SUGGEST_MAX_CHARS }
        .distinct()
        .take(SUGGEST_COUNT)
        .toList()

/** 28×28 的方形图标按钮，用于发送 / 停止。 */
@Composable
private fun ComposerSquareButton(
    svg: String,
    tint: Color,
    background: Color,
    tooltip: String? = null,
    onClick: () -> Unit,
) {
    TooltipBox(tooltip) {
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
 *    点击后跳转到设置里的模型设置页；行样式与模型项一致，只靠加号图标与右侧提示区分。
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
// 下拉里鼠标停在哪个模型上：右侧二级浮层展示该模型的上下文大小。
    // 只在进入某一行时更新，离开不清空——清空会与浮层抢焦点形成闪烁循环。
var hoveredModel by remember { mutableStateOf<String?>(null) }
    // 每一行在窗口里的矩形，供二级浮层贴靠。
    val rowBounds = remember { mutableStateMapOf<String, IntRect>() }
    var hoveredRect by remember { mutableStateOf<IntRect?>(null) }
    // 一级弹层在窗口里的矩形：二级浮层的顶边与它齐平。
    var popupRect by remember { mutableStateOf<IntRect?>(null) }

    Box(Modifier.onGloballyPositioned { anchorWidth = it.size.width }) {
        ComposerChip(onClick = {
            // 打开下拉时刷新一次：用户可能在设置页里新增/改名了模型。
            if (!expanded) revision++
            expanded = !expanded
        }, tooltip = "切换模型", background = Color.Transparent) {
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
            ComposerPopup(
                anchorWidth = anchorWidth,
                minWidth = 208.dp,
                onDismissRequest = { expanded = false },
                onBoundsChange = { popupRect = it },
            ) {
                settings.models.ifEmpty { listOf(current) }.forEach { profile ->
                    val label = profile.displayName.ifBlank { profile.name }
                    PopupItem(
                        text = label,
                        selected = label == name,
                        leading = { ModelBadge(label, profile.baseUrl, 14.dp) },
                        trailing = {
                            BasicText(
                                text = formatContextLength(settings.contextLengthOf(profile)),
                                style = TextStyle(fontSize = 10.sp, color = textMuted),
                                maxLines = 1,
                            )
                        },
onHoverChange = { hovering ->
                            // 进入某一行就切到那一条的上下文面板；离开不清空。
                            // 离开就清空会与二级浮层抢焦点形成开→关→开的闪烁循环，
                            // 关闭统一交给「切到别的行」或「收起下拉」。
                            if (hovering) hoveredModel = label
                        },
                        onBoundsChange = { rect ->
                            rowBounds[label] = rect
                            if (hoveredModel == label) hoveredRect = rect
                        },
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
// 只在切换悬停行或收起下拉时关闭二级浮层。
    // 不能「鼠标离开就关」：浮层可获焦（输入框要用），拿到焦点的一瞬间主窗口的 hover 就丢了，
    // 关掉后焦点又回到主窗口、hover 恢复，于是开→关→开地循环闪烁。
    if (!expanded) {
        LaunchedEffect(expanded) { hoveredModel = null }
    }
    val detailLabel = hoveredModel ?: return
    val detailProfile = settings.models.firstOrNull {
        (it.displayName.ifBlank { it.name }) == detailLabel
    } ?: current
val detailRect = rowBounds[detailLabel] ?: hoveredRect ?: return
    // 顶边对齐一级弹层，而不是对齐某一行：两者是同一层级的两个面板。
    val panelRect = popupRect ?: detailRect
    Popup(
        popupPositionProvider = remember(panelRect) { BesidePanelPositionProvider(panelRect) },
        // 可获焦才能点选档位；关闭只由切换行 / 收起下拉驱动，不依赖 hover。
        focusable = true,
        onDismissRequest = { hoveredModel = null },
    ) {
        ContextLengthPanel(
            profile = detailProfile,
            fallback = settings.contextLength,
            onChanged = { changed, tokens ->
                changed.contextLength = tokens
                revision++
            },
        )
    }
}

/**
 * 二级浮层定位：贴在一级弹层的右侧，顶边与一级弹层对齐。
 *
 * 不用「行顶边」：一级弹层有 6dp 内边距，行与弹层顶边本来就错开一截，
 * 再按行对齐会让二级浮层看起来比一级高一块。两者顶边齐平才像同一个层级的两个面板。
 * 右侧放不下时（窗口很窄）退回到一级弹层左侧，避免被窗口裁掉一半。
 */
private class BesidePanelPositionProvider(private val panel: IntRect) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val gapPx = 4
        val rightX = panel.right + gapPx
        val x = if (rightX + popupContentSize.width <= windowSize.width) {
            rightX
        } else {
            (panel.left - gapPx - popupContentSize.width)
                .coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))
        }
        // 顶边与一级弹层齐平；底部超出窗口时上移。
        val y = panel.top.coerceIn(0, maxOf(0, windowSize.height - popupContentSize.height))
        return IntOffset(x, y)
    }
}

/**
 * 模型下拉的二级浮层：列出可选的上下文档位，档位范围由设置页里的上下文大小决定。
 *
 * 不提供手输框：这一层只是「在当前模型的窗口内挑一档」，
 * 真正的窗口大小在设置 - 模型设置里维护，两处并存会让用户不知道该信哪个。
 * 「0 = 跟随全局」是刻意的默认：旧配置没有每模型字段，
 * 未单独设置时选中「等于全局值」的那一档，并在底部注明来源。
 */
@Composable
private fun ContextLengthPanel(
    profile: LlmSettings.ModelProfile,
    fallback: Int,
    onChanged: (LlmSettings.ModelProfile, Int) -> Unit,
) {
    val effective = if (profile.contextLength > 0) profile.contextLength else fallback
    // 选中态按生效值判定：未单独设置时等同于选中了全局那一档。
    val selectedTokens = effective
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier
            // 与下拉本体同一套外形：10dp 圆角、1dp 主题边框、8dp 阴影。
            .width(180.dp)
            .shadow(elevation = 8.dp, shape = shape, clip = false)
            .clip(shape)
            .background(fieldBackground)
            .border(1.dp, borderColor, shape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        BasicText("上下文大小", style = TextStyle(fontSize = 11.sp, color = textMuted))
        Spacer(Modifier.height(6.dp))
        // 档位上限取该模型的生效窗口，超出上限的档直接不出现——
        // 选了服务端也不收，不如不给这个选项。
        Column(Modifier.fillMaxWidth()) {
            contextLengthPresets(effective).forEachIndexed { index, tokens ->
                if (index > 0) Spacer(Modifier.height(4.dp))
                val selected = tokens == selectedTokens
                val rowShape = RoundedCornerShape(6.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(rowShape)
                        .background(if (selected) accentColor.copy(alpha = 0.12f) else Color.Transparent)
                        .border(
                            1.dp,
                            if (selected) accentColor.copy(alpha = 0.5f) else borderColor,
                            rowShape,
                        )
                        .clickable { onChanged(profile, tokens) }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        text = formatContextLength(tokens),
                        style = TextStyle(
                            fontSize = 12.sp,
                            color = if (selected) accentColor else textPrimary,
                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    if (selected) {
                        SvgGlyph(ActionIcons.CHECK, 12.dp, accentColor)
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        BasicText(
            text = if (profile.contextLength > 0) {
                "该模型已单独设置"
            } else {
                "跟随设置中的 ${contextLengthInKLabel(fallback)}K"
            },
            style = TextStyle(fontSize = 10.sp, color = textMuted),
        )
    }
}

/**
 * 上下文窗口的预设档位：不超过 [limit] 的常用值，至少给出一项。
 *
 * 用户把上限设成 512K 就不该再看到 1M（服务端不会接受），
 * 但上限本身低于最小档（比如 128K）时仍给出一项，否则浮层里只剩手输框。
 */
private fun contextLengthPresets(limit: Int): List<Int> {
    val candidates = listOf(256_000, 512_000, 1_000_000)
    val within = candidates.filter { it <= limit.coerceAtLeast(1) }
    return within.ifEmpty { listOf(limit.coerceAtLeast(1)) }
}

/** 千位显示：与设置页的「上下文长度 (K)」同一单位，避免这里写 token 数、那里写 K。 */
private fun contextLengthInKLabel(tokens: Int): String =
    ((tokens.coerceAtLeast(0) + 500) / 1000).toString()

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
 * 向下展开、且右边界与锚点右边界对齐的定位。
 *
 * 标签栏最右端的「还有 N 个会话」按钮用它：按左对齐展开时，弹层会从箭头左侧一直伸到
 * 窗口右缘之外，被 `coerceIn` 夹回来后就跑到箭头左边，看起来像挂错了地方。
 */
private class RightAlignedBelowAnchorPositionProvider(private val gapPx: Int = 6) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = (anchorBounds.right - popupContentSize.width)
            .coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))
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
 * [positionProvider] 显式指定时优先于 [above]：标签栏右端的「还有 N 个会话」
 * 需要右对齐锚点，否则弹层会被窗口右缘夹回来、跑到箭头左边。
 */
@Composable
private fun ComposerPopup(
    anchorWidth: Int,
    minWidth: Dp = 168.dp,
    width: Dp? = null,
    above: Boolean = true,
    onDismissRequest: () -> Unit,
    positionProvider: PopupPositionProvider? = null,
    onBoundsChange: ((IntRect) -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val gapPx = with(density) { 6.dp.roundToPx() }
    val resolvedProvider = positionProvider ?: remember(gapPx, above) {
        if (above) AboveAnchorPositionProvider(gapPx) else BelowAnchorPositionProvider(gapPx)
    }
    // 宽度优先级：显式 width > 触发按钮实测宽度 > minWidth 兜底。
    val widthModifier = when {
        width != null -> Modifier.width(width)
        anchorWidth > 0 -> Modifier.width(maxOf(minWidth, with(density) { anchorWidth.toDp() }))
        else -> Modifier.widthIn(min = minWidth)
    }
    Popup(popupPositionProvider = resolvedProvider, onDismissRequest = onDismissRequest) {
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
                .then(
                    if (onBoundsChange != null) {
                        Modifier.onGloballyPositioned { node ->
                            val origin = node.localToWindow(Offset.Zero)
                            val far = node.localToWindow(Offset(node.size.width.toFloat(), node.size.height.toFloat()))
                            onBoundsChange(
                                IntRect(
                                    left = origin.x.roundToInt(),
                                    top = origin.y.roundToInt(),
                                    right = far.x.roundToInt(),
                                    bottom = far.y.roundToInt(),
                                ),
                            )
                        }
                    } else {
                        Modifier
                    },
                )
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
 * 下拉框里的「动作项」：与可选模型是同一套行样式，只靠图标与右侧提示区分语义。
 *
 * 之前用虚线边框 + 强调色浅底，和弹层里其它行（透明底、悬停灰底、选中才有强调色边框）不是一套语言，
 * 整块看起来像嵌进来的外来控件。现在统一成普通行：
 * - 悬停用 rowHoverColor，与模型项一致，不加选中态；
 * - 加号改为文字色描边图标：模型项放的是品牌图标或首字母块，这里不需要第二套强调色；
 * - 右侧「模型设置 ›」用弱化色，明确这是跳转，而不是选中后立即生效。
 */
@Composable
private fun PopupActionItem(text: String, hint: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // 几何参数（圆角 6dp、内边距 8/6）与上面的模型项完全一致。
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .clip(shape)
            .background(if (hovered) rowHoverColor else Color.Transparent)
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SvgGlyph(ComposerIcons.PLUS, 14.dp, textMuted)
        Spacer(Modifier.width(7.dp))
        BasicText(
            text = text,
            style = TextStyle(fontSize = 12.sp, color = textPrimary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        BasicText(
            text = hint,
            style = TextStyle(fontSize = 10.sp, color = textMuted),
            maxLines = 1,
        )
        Spacer(Modifier.width(2.dp))
        SvgGlyph(ComposerIcons.CHEVRON_RIGHT, 12.dp, textMuted)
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
private fun questionSummary(text: String): String {
    // 引用块是模型上一轮的原文，不是用户问的话：摘要只留用户自己写的那部分。
    val asked = splitQuotedAnswers(text).first
    val summary = asked.replace(Regex("\\s+"), " ").trim()
    if (summary.isNotBlank()) return summary
    // 只搬了引用、还没写下问题时，列表里要说明这条提问里装的是什么。
    return if (text.contains(QUOTED_ANSWER_OPEN)) "（引用了一段回答）" else "（空提问）"
}

/**
 * 收藏浮层。
 *
 * 结构与历史提问浮层一致：标题行（星标 + 条数）→ 分隔线 → 收藏列表（可滚动）→ 底部操作提示；
 * 每行右侧的复制 / 插入 / 删除只在悬停时显形（隐藏时仍占位，文字不会左右跳）。
 */
@Composable
private fun FavoritesPopup(
    favorites: List<FavoriteItem>,
    onDismiss: () -> Unit,
    onInsert: (String) -> Unit,
    onRemove: (FavoriteItem) -> Unit,
) {
    ComposerPopup(anchorWidth = 0, minWidth = 300.dp, width = 340.dp, onDismissRequest = onDismiss) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SvgGlyph(ComposerIcons.STAR_FILLED, 13.dp, textMuted)
            Spacer(Modifier.width(6.dp))
            BasicText("收藏", style = TextStyle(fontSize = 11.sp, color = textMuted))
            Spacer(Modifier.weight(1f))
            if (favorites.isNotEmpty()) {
                BasicText("${favorites.size} 条", style = TextStyle(fontSize = 10.sp, color = textMuted))
            }
        }
        PopupDivider()
        if (favorites.isEmpty()) {
            // 空状态：还没在任何一条回答上点过星标。
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp)) {
                BasicText("还没有收藏", style = TextStyle(fontSize = 12.sp, color = textPrimary))
                Spacer(Modifier.height(3.dp))
                BasicText(
                    text = "在最终回答底部的星标上点一下，就能把那一段整段收进来。",
                    style = TextStyle(fontSize = 10.sp, lineHeight = 14.sp, color = textMuted),
                )
            }
            return@ComposerPopup
        }
        LazyColumn(Modifier.heightIn(max = 280.dp)) {
            itemsIndexed(favorites, key = { _, item -> item.id }) { _, item ->
                FavoriteRow(
                    text = item.text,
                    onInsert = { onInsert(item.text) },
                    onRemove = { onRemove(item) },
                )
            }
        }
        BasicText(
            text = "悬停条目可复制或添加到输入框",
            style = TextStyle(fontSize = 10.sp, color = textMuted),
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 2.dp),
        )
    }
}

/** 收藏列表的一行：两行摘要 + 悬停时才出现的右侧动作。 */
@Composable
private fun FavoriteRow(text: String, onInsert: () -> Unit, onRemove: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .clip(shape)
            .background(if (hovered) rowHoverColor else Color.Transparent)
            .hoverable(interaction)
            .padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = favoriteSummary(text),
            style = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, color = textPrimary),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(4.dp))
        // 与消息区的复制按钮同一份实现：复制成功后短暂变对勾。
        CopyIconButton(text, size = 12.dp, visible = hovered)
        FavoriteRowAction(ActionIcons.APPEND, visible = hovered, tooltip = "加入输入框", onClick = onInsert)
        FavoriteRowAction(ActionIcons.CLOSE, visible = hovered, tooltip = "从收藏中移除", onClick = onRemove)
    }
}

/**
 * 收藏行的动作按钮：与 [CopyIconButton] 同款。
 *
 * 悬停显形、隐藏时只变透明不拆尺寸，行内文字和三个按钮的位置都不会被挤动；
 * 隐藏时也不接指针，不能让人点到看不见的按钮。
 */
@Composable
private fun FavoriteRowAction(svg: String, visible: Boolean, tooltip: String? = null, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    TooltipBox(tooltip, enabled = visible) {
        Box(
            Modifier
                .alpha(if (visible) 1f else 0f)
                .clip(RoundedCornerShape(4.dp))
                .background(if (hovered) chipBackground else Color.Transparent)
                .then(if (visible) Modifier.hoverable(interaction) else Modifier)
                .then(if (visible) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(3.dp),
        ) {
            SvgGlyph(svg, 12.dp, textMuted)
        }
    }
}

/** 收藏摘要：折掉换行与连续空白，否则多段落原文在窄弹层里会撑成大块留白。 */
private fun favoriteSummary(text: String): String =
    text.replace(Regex("\\s+"), " ").trim().ifEmpty { "（空内容）" }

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

/** 选择框内的一项：可选前置图标 / 尾部槽位，悬停高亮，选中项用强调色 + 圆点标识。 */
@Composable
private fun PopupItem(
    text: String,
    selected: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onHoverChange: ((Boolean) -> Unit)? = null,
    onBoundsChange: ((IntRect) -> Unit)? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    if (onHoverChange != null) {
        LaunchedEffect(hovered) { onHoverChange(hovered) }
    }
    // 行在窗口里的矩形（不是父容器内坐标）：二级浮层与列表不在同一个 Popup 里，
    // 只有窗口坐标能把它贴到这一行的右侧。
    fun reportBounds(node: LayoutCoordinates) {
        val origin = node.localToWindow(Offset.Zero)
        val far = node.localToWindow(Offset(node.size.width.toFloat(), node.size.height.toFloat()))
        onBoundsChange?.invoke(
            IntRect(
                left = origin.x.roundToInt(),
                top = origin.y.roundToInt(),
                right = far.x.roundToInt(),
                bottom = far.y.roundToInt(),
            ),
        )
    }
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
            .then(if (onBoundsChange != null) Modifier.onGloballyPositioned { reportBounds(it) } else Modifier)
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
        if (trailing != null) {
            Spacer(Modifier.width(6.dp))
            trailing()
        }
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

    /** 行号引用：左侧行号列 + 右侧文本行。 */
    const val LINE_REFERENCE = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="M9.8 6.5h9.7"/><path d="M9.8 12h9.7"/><path d="M9.8 17.5h9.7"/><path d="M4.6 6.5h1.9"/><path d="M4.6 12h1.9"/><path d="M4.6 17.5h1.9"/></svg>"""

    const val CHEVRON_DOWN = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="m6 9.5 6 6 6-6"/></svg>"""

    const val CHEVRON_UP = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="m6 14.5 6-6 6 6"/></svg>"""

    const val CHEVRON_RIGHT = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="m9.5 6 6 6-6 6"/></svg>"""

    /** 加号：用在「自定义模型」这类动作项上（描边更粗，缩小后依然清晰）。 */
    const val PLUS = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round"><path d="M12 5.5v13"/><path d="M5.5 12h13"/></svg>"""

    const val SEARCH = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><circle cx="10.6" cy="10.6" r="6.1"/><path d="m15.2 15.2 4.3 4.3"/></svg>"""

    /** 收藏（未选中）：空心五角星，与下方实心版共用同一条路径。 */
    const val STAR = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="M12 3.7 14.65 9.1 20.6 9.95 16.3 14.15 17.3 20.05 12 17.25 6.7 20.05 7.7 14.15 3.4 9.95 9.35 9.1z"/></svg>"""

    /** 收藏（已选中）：实心五角星。fill=currentColor 由 SvgIcon 换成传入的主题色。 */
    const val STAR_FILLED = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="currentColor" stroke="currentColor" stroke-width="1.4" stroke-linejoin="round"><path d="M12 3.7 14.65 9.1 20.6 9.95 16.3 14.15 17.3 20.05 12 17.25 6.7 20.05 7.7 14.15 3.4 9.95 9.35 9.1z"/></svg>"""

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
// 文件变更卡片：diff 计算
// ---------------------------------------------------------------------------

/** 用执行前后的内容逐个文件算变更摘要；没有实际变化的不展示。 */
private fun computeFileChanges(project: Project, tool: UiItem.Tool): List<FileChangeUi> {
    if (tool.pendingFiles.isEmpty()) return emptyList()
    return tool.pendingFiles.mapNotNull { (path, oldText) ->
        fileChangeOf(project, path, oldText, readFileText(path), tool.name)
    }
}

/**
 * 子代理带回来的改动：执行前后的全文都在事件里，直接算 diff，不用再读一次文件。
 *
 * 与 [computeFileChanges] 的差别只在数据来源：子代理的写操作发生在它自己的上下文里，
 * 主对话从没记过 `pendingFiles`，事后再读也只能看到改完的样子。
 */
private fun subAgentChanges(project: Project, toolName: String, changes: List<ToolFileChange>): List<FileChangeUi> =
    changes.mapNotNull { change -> fileChangeOf(project, change.path, change.before, change.after, toolName) }

/** 单个文件的变更摘要；两侧内容都取不到、或前后完全一致时返回 null（不进卡片）。 */
private fun fileChangeOf(
    project: Project,
    path: String,
    oldText: String?,
    newText: String?,
    toolName: String,
): FileChangeUi? {
    val relative = displayRelativePath(project, path)
    return when {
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
                toolName = toolName,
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
                    toolName = toolName,
                    absolutePath = path,
                )
            }
        }
        else -> null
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

internal fun displayRelativePath(project: Project, path: String): String {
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
        "send_input" -> "输入"
        "stop_process" -> "停止"
        "write_file" -> "写入"
        "delete_path" -> "删除"
        "move_path" -> "移动"
        "apply_edit" -> "编辑"
        "apply_patch" -> "编辑"
        "read_file" -> "读取"
        "read_image" -> "图片"
        "list_directory" -> "目录"
        "web_search" -> "搜索"
        "search_code" -> "搜索"
        "glob_files" -> "查找"
        "find_symbol" -> "符号"
        "file_outline" -> "结构"
        "find_references" -> "引用"
        "call_hierarchy" -> "调用链"
        "read_diagnostics" -> "诊断"
        "run_tests" -> "测试"
        "list_tests" -> "测试清单"
        "run_configuration" -> "运行配置"
        "list_run_configurations" -> "运行配置"
        "git_info" -> "Git"
        "fetch_url" -> "抓取"
        "rename_symbol" -> "重命名"
        "library_api" -> "库 API"
        "archive_inspect" -> "归档清单"
        "project_dependencies" -> "依赖"
        "ask_user" -> "提问"
        "todo_write" -> "计划"
        "memory_write" -> "记忆"
        "dispatch_subagent" -> "子代理"
        else -> name
    }

    /** 工具自带的 SVG 源码，和 Swing 版使用的是同一套 ToolIcons。 */
    fun svg(name: String): String = when (name) {
        "start_process" -> ToolIcons.START_PROCESS
        "read_log" -> ToolIcons.PROCESS_LOG
        "send_input" -> ToolIcons.SEND_INPUT
        "stop_process" -> ToolIcons.STOP_PROCESS
        "web_search" -> ToolIcons.WEB_SEARCH
        "search_code" -> ToolIcons.SEARCH_CODE
        "read_file" -> ToolIcons.READ_FILE
        "read_image" -> ToolIcons.IMAGE
        "write_file" -> ToolIcons.WRITE_FILE
        "apply_edit" -> ToolIcons.APPLY_EDIT
        "apply_patch" -> ToolIcons.APPLY_PATCH
        "list_directory" -> ToolIcons.LIST_DIRECTORY
        "glob_files" -> ToolIcons.GLOB_FILES
        "find_symbol" -> ToolIcons.FIND_SYMBOL
        "run_command" -> ToolIcons.RUN_COMMAND
        "file_outline" -> ToolIcons.FILE_OUTLINE
        "find_references" -> ToolIcons.FIND_REFERENCES
        "call_hierarchy" -> ToolIcons.CALL_HIERARCHY
        "read_diagnostics" -> ToolIcons.READ_DIAGNOSTICS
        "run_tests" -> ToolIcons.RUN_TESTS
        "list_tests" -> ToolIcons.LIST_TESTS
        "run_configuration" -> ToolIcons.RUN_CONFIGURATION
        "list_run_configurations" -> ToolIcons.RUN_CONFIGURATION
        "git_info" -> ToolIcons.GIT
        "fetch_url" -> ToolIcons.FETCH_URL
        "rename_symbol" -> ToolIcons.RENAME
        "library_api" -> ToolIcons.LIBRARY
        "archive_inspect" -> ToolIcons.ARCHIVE
        "project_dependencies" -> ToolIcons.DEPENDENCIES
        "ask_user" -> ToolIcons.ASK_USER
        "todo_write" -> ToolIcons.TODO
        "memory_write" -> ToolIcons.MEMORY
        "dispatch_subagent" -> ToolIcons.SUBAGENT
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
                // 带 pattern 是「搜串」而不是「读行段」：卡片上要能看出问的是哪个关键字。
                val pattern = str("pattern")
                when {
                    file.isBlank() -> ""
                    pattern.isNotBlank() -> "$file · \"${pattern.take(40)}\""
                    else -> "$file " + if (range.isBlank()) "L1-End" else "L$range"
                }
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
            // 归档清单：文件 + glob 才是这次调用真正问的问题。
            "archive_inspect" -> listOf(
                path.substringAfterLast('/').substringAfterLast('\\'),
                str("glob"),
            ).filter { it.isNotBlank() }.joinToString(" · ")
            // 依赖清单：默认是全部模块，带过滤词/模块名时直接把限定条件写出来。
            "project_dependencies" -> listOf(
                str("module"),
                str("filter"),
            ).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "全部模块" }
            "call_hierarchy" -> str("symbol") + str("depth").let { if (it.isBlank()) "" else " · $it 层" }
            "run_configuration" -> str("name")
            "memory_write" -> str("title").take(24)
            // 子代理：先报类型（explorer / executor），再报交给它的任务，卡片上一眼能看出这一轮在干什么。
            "dispatch_subagent" -> listOf(str("type"), str("task").replace('\n', ' ').take(40))
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            "read_image" -> path.substringAfterLast('/').substringAfterLast('\\')
            "send_input" -> str("id") + " ← " + str("text").replace('\n', ' ').ifBlank { "回车" }
            "ask_user" -> str("question")
            // 计划：只报份量（「10 步」）。进度（0/10 · 现在做到哪）是输入框上方那张卡的职责，
            // 这张卡是静态的那一份，把实时数字写在它头上会过时。
            "todo_write" -> {
                val items = TodoWriteTool.itemsOf(str("items"))
                if (items.isEmpty()) "已清空" else "${items.size} 步"
            }
            else -> path.ifBlank { arguments.replace(Regex("\\s+"), " ").take(80) }
        }
    }
}

// ---------------------------------------------------------------------------
// 子代理会话窗口（编辑器页）
// ---------------------------------------------------------------------------

/**
 * 子代理会话页：头部、消息列与输入区。
 *
 * 布局与主对话同一套组件（[ItemContent] / [ProcessGroupBlock] / [RoundChangeBlock]），
 * 所以思考块、工具卡、折叠组、最终回复的长相与主对话完全一致，没有第二套样式要维护。
 *
 * 输入区是真的可以用的：一条消息交给 [SubAgentSessionService.send]，
 * 它会重接同一个子代理（内存里有活会话就用它，重启后用落盘历史重建）继续执行。
 * 现阶段子代理大多是一次性任务，追问主要用来看「这一步到底查了什么」；
 * 等 executor 变成可交互角色，这个输入框不需要再改。
 */
internal class SubAgentChatPanel(
    private val project: Project,
    transcriptId: String,
    /** 派发参数里的类型：自动打开时 header 还没落盘，先靠它把角色名与空态说对。 */
    typeHint: String? = null,
) {

    private val model = SubAgentChatModel(project, transcriptId, typeHint)

    val component: JComponent = JewelComposePanel {
        // 样式工厂在主面板的伴生对象里：两处必须共用同一份定义。
        val styling = remember { ChatComposePanel.buildMarkdownStyling() }
        // 与主对话同一个行内渲染器：文件引用仍是可点的 chip，代码名词仍是橙色等宽。
        val renderer = remember(styling) {
            MarkdownBlockRenderer.create(styling, emptyList(), InlineCodeChipRenderer())
        }
        ProvideMarkdownStyling(project, styling, markdownBlockRenderer = renderer) {
            // 字号跟随「设置 → 通用」：同一个对话正文在两处不能是两个字号。
            val baseDensity = LocalDensity.current
            val fontScale = GeneralSettings.getInstance().chatFontScale
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, baseDensity.fontScale * fontScale),
            ) {
                SubAgentScreen(model, styling, renderer)
            }
        }
    }.apply {
        background = JBColor.PanelBackground
        isOpaque = true
        // 焦点要能真进到 Compose 场景里：ComposePanel 的 setFocusable 会同步给它内部的内容组件，
        // 只把组件交给 IDE、不标可聚焦的话，requestFocusInWindow 会被直接拒掉。
        firstComposePanel(this)?.isFocusable = true
        // 编辑器页关闭即释放组合：否则每开一次子代理窗口都会留一份渲染（同设置页的做法）。
        (this as? java.awt.Container)?.components?.forEach { child ->
            (child as? androidx.compose.ui.awt.ComposePanel)?.isDisposeOnRemove = true
        }
    }

    /**
     * 编辑器页的焦点入口：里面那层 Compose 面板。
     *
     * 外层 JPanel 不可聚焦，交给 IDE 也接不住键盘；而返回 null 就是日志里那条
     * 「Cannot focus editor (preferredFocusedComponent is null)」的来源——打开子代理页后
     * Tab、方向键、Esc 全都没有去处。Compose 面板由 Jewel 在构造时挂上，
     * 但为了不在时序上赌一把，每次都重新往下找。
     */
    val focusTarget: JComponent
        get() = firstComposePanel(component) ?: component

    fun dispose() = model.dispose()
}

/** 找面板里的 Compose 面板：Jewel 的外层是普通 JPanel，真正接键盘的是它挂上去的那一层。 */
private fun firstComposePanel(root: JComponent): JComponent? {
    val queue = ArrayDeque<java.awt.Component>()
    queue.add(root)
    while (queue.isNotEmpty()) {
        val current = queue.removeFirst()
        if (current is androidx.compose.ui.awt.ComposePanel) return current
        (current as? java.awt.Container)?.components?.forEach(queue::add)
    }
    return null
}

/**
 * 子代理窗口的状态：从落盘记录恢复历史，再从服务的事件流继续往下写。
 *
 * 与主对话的 `ChatModel` 分开：这里没有会话标签、模式、引用、图片与排队，
 * 只有「一个子代理的一段对话」，用一个会拖入整套主对话状态的模型反而更容易出错。
 */
private class SubAgentChatModel(
    val project: Project,
    val id: String,
    /** 派发参数里的类型：meta 还没落盘时，头部与空态字靠它。 */
    val typeHint: String? = null,
) : SubAgentSessionService.Listener {

    private val service = SubAgentSessionService.getInstance(project)

    val items = mutableStateListOf<UiItem>()

    /** 是否有一轮在跑：决定头部是否转圈、底部是否显示「执行中」。 */
    var running by mutableStateOf(service.isRunning(id))

    /** 最近一轮的失败原因；成功完成后清空。 */
    var error by mutableStateOf<String?>(null)

    /** 会话身份（类型 / 任务 / 是否只读）；打开时先读一次，首份事件到达时再补一次。 */
    var meta by mutableStateOf(service.meta(id))

    /**
     * 编排器下发给这个子代理的任务全文（首条 user 记录的内容）。
     *
     * 顶部区域展示的就是这一份原文：窗口只读，用户看到的就是「它当初被告知了什么」。
     * 不用重新拼提示词：落盘的那条就是真正发出去的那份，提示词结构以后改了也对得上。
     */
    var briefing by mutableStateOf(loadBriefing())
        private set

    /**
     * 顶部任务卡是否展开。
     *
     * 默认折叠：只露开头几行，长任务一旦铺开就会把下方过程区挤没，一打开窗口先看到的
     * 也应该不是任务全文。但折叠必须留出路：头部那个「展开任务」把它换成全文，
     * 展开后仍限高、可在卡片内滚动——不能变成另一种「看不全」。
     */
    var briefExpanded by mutableStateOf(false)

    /**
     * 上下文用量：打开时按历史估算一次（后台算），之后每轮从服务读取估算 + 实测的最新快照。
     *
     * 与主对话共用 [ContextProgressRing]：预算取当前设置的窗口大小、分词器取当前模型的编码，
     * 子代理与主对话本来就是同一份模型配置。数字由服务端在与主对话同一处记账并落盘
     * （见 `SubAgentSessionService`），这里只负责把它们搬上界面。
     */
    var usage by mutableStateOf<ContextUsage?>(null)

    /** 翻页按钮「向下」的请求：+1 表示回到底部并恢复跟随。 */
    var scrollToBottomTick by mutableStateOf(0)

    /** 翻页按钮「向上」的请求：+1 表示回到任务开头（消息列看到它变化就去滚）。 */
    var scrollToTopTick by mutableStateOf(0)
        private set

    // 一轮的流式记账：事件回调已在 EDT（服务负责切线程），状态直接在回调里改。
    private var round = 0
    private var thinkingItem: UiItem.Thinking? = null
    private var textItem: UiItem.Assistant? = null
    private val thinkingBuffer = StringBuilder()
    private val textBuffer = StringBuilder()
    private val toolItems = HashMap<String, UiItem.Tool>()

    init {
        items += subAgentUiItems(service.records(id))
        ensureBriefing()
        // 先按落盘快照恢复：重启、重开窗口看到的都是上次那个数字。
        usage = service.usage(id)?.toContextUsage()
        service.attach(id, this)
        // 没有快照，或快照里缺估算（旧版本只写过实测两项）时补算一次：
        // 悬停卡片与环的估算侧都靠它，缺了就只能显示 0。
        if ((usage?.estimatedTokens ?: 0) <= 0) {
            refreshEstimate()
        }
    }

    /** 读历史、跑分词都在后台：窗口先出来，估算到了再填进去。 */
    private fun refreshEstimate() {
        ApplicationManager.getApplication().executeOnPooledThread {
            val estimated = runCatching { service.estimateTokens(id) }.getOrDefault(0)
            ApplicationManager.getApplication().invokeLater {
                if (estimated <= 0) return@invokeLater
                // 只补估算：实测两项是服务端的真数字，不能被本地估算盖掉。
                val current = usage
                usage = if (current == null) {
                    contextUsage(estimated)
                } else if (current.estimatedTokens <= 0) {
                    current.copy(estimatedTokens = estimated)
                } else {
                    current
                }
            }
        }
    }

    fun dispose() = service.detach(id, this)

    /** 翻页按钮「向上」：回到任务开头（消息列负责滚动）。 */
    fun scrollToTop() {
        scrollToTopTick++
    }

    /** 预算与分词器现取：与主对话同口径，换了模型后环的分母不会对不上。 */
    private fun contextUsage(estimatedTokens: Int): ContextUsage =
        SessionUsage(estimatedTokens = estimatedTokens).toContextUsage()

    /** 落盘快照 → 展示用量：估算/实测用落盘值，预算与分词器按当前设置重算。 */
    private fun SessionUsage.toContextUsage(): ContextUsage {
        val settings = LlmSettings.getInstance().settings
        return ContextUsage(
            estimatedTokens = estimatedTokens,
            measuredTokens = measuredTokens,
            measuredCompletionTokens = measuredCompletionTokens,
            measuredAgainstEstimate = measuredAgainstEstimate,
            budgetTokens = settings.activeContextLength().coerceAtLeast(1),
            encoding = TokenCounter.encodingLabelFor(settings.getActiveModel().name),
        )
    }

    override fun onEvent(event: AgentStreamEvent) {
        ensureBriefing()
        when (event) {
            is AgentStreamEvent.LlmCallStarted -> {
                running = true
                round = event.round
                // 新一轮开头：服务已经把「这一轮要发出去多少」估算好了，换掉上一轮的实测值，
                // 否则等待模型响应的那段时间里，环上还是上一轮的数字。
                if (event.round <= 1) refreshUsage()
                thinkingBuffer.setLength(0)
                textBuffer.setLength(0)
                thinkingItem = null
                textItem = null
            }
            is AgentStreamEvent.ThinkingToken -> {
                thinkingBuffer.append(event.text)
                val target = thinkingItem ?: UiItem.Thinking("", round).also {
                    thinkingItem = it
                    items += it
                }
                target.text = thinkingBuffer.toString()
            }
            is AgentStreamEvent.Token -> {
                textBuffer.append(event.text)
                val target = textItem ?: UiItem.Assistant("", round).also {
                    it.isFinal = false
                    textItem = it
                    items += it
                }
                target.text = textBuffer.toString()
            }
            is AgentStreamEvent.LlmCallFinished -> {
                // 有工具调用：这段文字只是过程说明；没有：它就是最终返回。
                textItem?.isFinal = !event.hasToolCalls
                if (event.hasToolCalls) textBuffer.setLength(0)
                // 实测值到达：服务已把「估算 + 这次实测」写进快照（估算与偏差都只有在
                // 那次请求发出前算出来的值才可比，见 SubAgentSessionService.persistMeasuredUsage），
                // 这里直接读回，这一屏才不会只剩一个孤零零的实测数字。
                if ((event.usage?.promptTokens ?: 0) > 0) refreshUsage()
            }
            is AgentStreamEvent.ToolCallStarted -> {
                val tool = UiItem.Tool(event.name, event.arguments, round, event.callId)
                toolItems[keyOf(event.callId, event.name)] = tool
                items += tool
            }
            is AgentStreamEvent.ToolExecuted -> {
                val target = toolItems.remove(keyOf(event.callId, event.name))
                target?.result = event.content
                target?.ok = event.ok
                if (event.changes.isNotEmpty()) {
                    target?.changes = subAgentChanges(project, event.name, event.changes)
                }
            }
            is AgentStreamEvent.Complete -> {
                running = false
                // 回复底部的 token / 耗时 chip：与主对话一致，报的是整轮消耗。
                // 数字由服务在同一轮里累加并随回答落盘，这里只负责挂到刚流式写完的那条回答上。
                val answer = textItem
                if (answer != null && answer.isFinal && answer.text.isNotBlank()) {
                    service.answerUsage(id)?.let { saved ->
                        answer.tokens = saved.completionTokens
                        answer.promptTokens = saved.promptTokens
                        answer.seconds = saved.seconds
                        answer.usage = saved.toLlmUsageOrNull()
                    }
                }
                // 轮末的快照已经是「落定历史」的估算 + 本轮实测：这才是下一轮开始前的真实水位。
                refreshUsage()
            }
            else -> Unit
        }
    }

    override fun onFinished(error: String?) {
        running = false
        // 失败/取消时本轮可能一次实测都没有：快照里至少还留着发送前的估算，换上去别让环停在旧值。
        refreshUsage()
        if (error != null) {
            this.error = error
            // 失败不落盘（没有 assistant 记录可恢复），但当前这一屏必须说清楚为什么停了。
            items += UiItem.Assistant("子代理执行失败：$error")
        }
    }

    /** 把服务端那份用量快照搬上界面；还没有快照时保持原样（绝不把已有的数字抹掉）。 */
    private fun refreshUsage() {
        service.usage(id)?.toContextUsage()?.let { usage = it }
    }

    private fun keyOf(callId: String, name: String): String = callId.ifBlank { "$name#$round" }

    /**
     * 补齐会话身份与任务全文。
     *
     * 自动打开发生在 header 落盘之前：那一刻只有派发参数里的类型可用，顶部区域只能先空着。
     * 首份事件到达时 header 与首条 user 记录已经落盘（见 SubAgentSessionService.ensureSession），
     * 在这里读一次就能把「它究竟被告知了什么」补全；已经拿到就不再读盘。
     */
    private fun ensureBriefing() {
        if (meta != null && briefing.isNotBlank()) return
        meta = service.meta(id) ?: meta
        if (briefing.isBlank()) briefing = loadBriefing()
    }

    /** 首条 user 记录 = 下发给它的任务原文；旧记录里没有这一条时按 header 重拼一份兜底。 */
    private fun loadBriefing(): String {
        val records = runCatching { service.records(id) }.getOrNull().orEmpty()
        records.firstOrNull { it.kind == StoredMessage.KIND_MESSAGE && it.role == Role.USER }
            ?.content
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
        return service.meta(id)?.let { subAgentPrompt(it) }.orEmpty()
    }
}

/**
 * 子代理首条 user 消息的正文：直接用派发时拼提示词的那份代码（见 SubAgentRequest.prompt）。
 *
 * 不在这里重拼一遍：重构了提示词结构而忘了同步，屏幕上给的就是一份假的「发给了什么」。
 */
private fun subAgentPrompt(meta: SubAgentTranscriptMeta): String =
    SubAgentRequest(
        type = SubAgentType.fromId(meta.type) ?: SubAgentType.EXPLORER,
        task = meta.task,
        context = meta.context,
        files = meta.files,
        verify = meta.verify,
        step = meta.step,
    ).prompt()

/**
 * 落盘记录 → 消息条目（与主对话 `restore` 同一口径）。
 *
 * 子代理没有图片，跳过这一项不会丢信息；用量照主对话同一套字段恢复：
 * 回复底部的 token / 耗时 chip 重开窗口后必须还是派发时那两个数，而不是又变回「只有复制」。
 */
private fun subAgentUiItems(records: List<StoredMessage>): List<UiItem> {
    val items = ArrayList<UiItem>(records.size)
    records.forEach { record ->
        when (record.kind) {
            StoredMessage.KIND_THINKING ->
                items += UiItem.Thinking(record.content.orEmpty(), record.round)
            StoredMessage.KIND_TOOL ->
                items += UiItem.Tool(
                    record.toolName.orEmpty(),
                    record.toolArgs.orEmpty(),
                    record.round,
                    record.toolCallId.orEmpty(),
                ).also {
                    it.result = record.content
                    it.ok = record.ok
                    it.changes = record.changes.mapNotNull { change -> change.toUi() }
                }
            StoredMessage.KIND_PROCESS_TEXT ->
                items += UiItem.Assistant(record.content.orEmpty(), record.round).also { it.isFinal = false }
            else -> when (record.role) {
                Role.USER -> items += UiItem.User(record.content.orEmpty())
                Role.ASSISTANT -> if (record.toolCalls.isEmpty() && !record.content.isNullOrBlank()) {
                    items += UiItem.Assistant(record.content.orEmpty(), record.round).also { answer ->
                        // 落过用量的回答：把 chip 的数字原样恢复（与主对话 restore 同一条路）。
                        record.usage?.let { saved ->
                            answer.tokens = saved.completionTokens
                            answer.promptTokens = saved.promptTokens
                            answer.seconds = saved.seconds
                            answer.usage = saved.toLlmUsageOrNull()
                        }
                    }
                }
                else -> Unit
            }
        }
    }
    return items
}

@Composable
private fun SubAgentScreen(
    model: SubAgentChatModel,
    styling: MarkdownStyling,
    renderer: MarkdownBlockRenderer,
) {
    // 按轮次与阶段排好序，再据此定位初始可见项（打开即贴底）。
    // 用户侧的消息不上屏：编排器下发的任务已经在顶部灰色区域完整展示（见 [SubAgentHeader]），
    // 再列一遍提问气泡就是同一句话在一屏里出现两次。窗口也因此是只读的。
    val display = orderedItems(model.items)
        .filterNot { it is UiItem.User }
        .filterNot { it is UiItem.Assistant && it.text.isBlank() }
    // 子代理窗口不把过程折成摘要行：它是「看它到底做了什么」的窗口，点胶囊打开就是为了读那段
    // 过程说明与工具卡，而 buildRenderUnits 在轮次结束时会把它们（包括过程说明正文）收进一行
    // 「深度思考 + N 次模型调用」，正文得再点一下才看得到。主对话需要折叠是因为结论之后
    // 还有下一轮；这里没有下一轮要挤，折叠只会把用户刚打开就想看的东西藏起来。
    val units = display.map { RenderUnit.Single(it) }
    // 翻页按钮在底部工具条、消息列在上方：滚动状态只能在这里持有，两边共用。
    val listState = remember(model.id) { LazyListState((units.size - 1).coerceAtLeast(0), 0) }
    Column(Modifier.fillMaxSize().background(panelBackground)) {
        SubAgentHeader(model)
        SubAgentMessageList(model, units, listState, Modifier.weight(1f), styling, renderer)
        val error = model.error
        if (error != null) {
            AgentStatusRow("执行失败：$error")
        } else if (model.running) {
            AgentStatusRow("子代理执行中...")
        }
        SubAgentFooter(model, listState)
    }
}

/** 任务原文是否需要折叠入口：行数超过折叠行数，或一行就超过三行的字数。 */
private fun subAgentBriefFoldable(text: String): Boolean =
    text.length > SUB_AGENT_BRIEF_FOLD_CHARS ||
        text.count { it == '\n' } >= SUB_AGENT_BRIEF_COLLAPSED_LINES

/**
 * 头部：角色名 + 读写权限 + 编排器下发的**完整任务**。
 *
 * 子代理窗口是只读的：用户看不到也改不了对话，所以顶部这块灰卡就是窗口里唯一的
 * 「它被要求做什么、带着什么前提」。以前只截三行 `meta.task`（那只是任务标题的那一行），
 * 计划位置、已确认结论、相关文件与验证要求全部看不到——这就是用户说的「呈现得不完整」。
 * 这里直接读下发时那条 user 记录的原文，默认折叠到 [SUB_AGENT_BRIEF_COLLAPSED_LINES] 行，
 * 头部「展开任务」一键铺开全文（限高、卡片内可滚）——默认收得干净，又不藏着读不到。
 */
@Composable
private fun SubAgentHeader(model: SubAgentChatModel) {
    val meta = model.meta
    // 按钮和卡片必须看同一份全文：只在需要折叠时才出「展开任务」，否则又是一个多余的入口。
    val briefing = model.briefing
    val foldable = subAgentBriefFoldable(briefing)
    val expanded = model.briefExpanded
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = chatContentPadding, end = chatContentPadding, top = 10.dp, bottom = 4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                text = subAgentLabel(meta?.type ?: model.typeHint.orEmpty()),
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = textPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            // 读写权限要等 header 落盘才知道：宁可先不写，也不能把只读窗口标成「可写」。
            if (meta != null) {
                Spacer(Modifier.width(6.dp))
                BasicText(
                    text = if (meta.parentReadOnly) "只读" else "可写",
                    style = TextStyle(fontSize = 11.sp, color = textMuted),
                )
            }
            Spacer(Modifier.weight(1f))
            // 长任务给一个「展开任务」：默认只露三行，全文的入口就摆在同一行。
            if (foldable) {
                BasicText(
                    text = if (expanded) "收起任务" else "展开任务",
                    style = TextStyle(fontSize = 11.sp, color = accentColor),
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { model.briefExpanded = !model.briefExpanded }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
                Spacer(Modifier.width(6.dp))
            }
            if (model.running) PolishingSpinner(accentColor, 10.dp)
        }
        Spacer(Modifier.height(6.dp))
        if (briefing.isBlank()) {
            // 自动打开发生在 header 落盘之前：先说清在等什么，不要留一块空白。
            BasicText(
                text = if (model.typeHint != null) "等待任务说明..." else "没有找到下发的任务说明",
                style = TextStyle(fontSize = 11.sp, color = textMuted),
            )
            return@Column
        }
        // 折叠态只有几行；展开后仍限高、卡片内滚动：长任务不会把下方过程区挤没。
        val briefScroll = rememberScrollState()
        Box(
            Modifier
                .fillMaxWidth()
                .then(
                    if (expanded) {
                        Modifier.heightIn(max = subAgentBriefMaxHeight).verticalScroll(briefScroll)
                    } else {
                        Modifier
                    },
                )
                .clip(RoundedCornerShape(8.dp))
                .background(composerShell)
                .border(1.dp, borderColor, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            BasicText(
                text = briefing,
                // 折叠态只露开头几行，超出部分用省略号收尾；展开后不限制行数。
                maxLines = if (expanded) Int.MAX_VALUE else SUB_AGENT_BRIEF_COLLAPSED_LINES,
                overflow = TextOverflow.Ellipsis,
                // 等宽：下发的是 `## 任务` / `## 相关文件` 这类纯文本结构，等宽下层级看得清。
                style = TextStyle(
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                    fontFamily = FontFamily.Monospace,
                    color = textPrimary.copy(alpha = 0.86f),
                ),
            )
        }
    }
}

/**
 * 消息列：每条各自成块（不折叠过程，见 [SubAgentScreen]），因此过程说明、思考与工具卡的正文
 * 打开就在。
 *
 * 滚动策略与主对话一致，因为下面那条工具条的两个翻页按钮就挂在它身上：
 * 首帧贴底（布局就绪后才滚）、停在底部时跟随新内容、手动上翻后不再抢位置、
 * 「向上」回到任务开头、「向下」回到底部。少任何一条，两个按钮就会看起来「按了没反应」：
 * 位置已经到底但 canScrollForward 仍为真，或者上翻一次之后整轮流式输出再也不跟随。
 */
@Composable
private fun SubAgentMessageList(
    model: SubAgentChatModel,
    units: List<RenderUnit>,
    listState: LazyListState,
    modifier: Modifier,
    styling: MarkdownStyling,
    renderer: MarkdownBlockRenderer,
) {
    if (units.isEmpty()) {
        // 三种空态要分开：刚出发（header 还没落盘）、已有会话但还没输出、真的没这份记录——
        // 用户要做的事不一样（等、等、别等了）。
        val text = when {
            model.meta != null -> "这个子代理还没有输出"
            model.typeHint != null -> "子代理启动中..."
            else -> "没有找到这个子代理的会话记录"
        }
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            BasicText(
                text = text,
                style = TextStyle(fontSize = 12.sp, color = textMuted),
            )
        }
        return
    }
    var autoFollow by remember(listState) { mutableStateOf(true) }
    // 只认「滚动过又停下」：首帧的“未滚动”不能当成用户上翻，否则永远不会贴底。
    LaunchedEffect(listState) {
        var wasScrolling = false
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (scrolling) {
                wasScrolling = true
            } else if (wasScrolling) {
                wasScrolling = false
                autoFollow = !listState.canScrollForward
            }
        }
    }
    // 贴底的目标下标要跟着内容增长：长生命周期的效果不能捕获上一次的 units。
    val lastUnitIndex by rememberUpdatedState(units.lastIndex)
    /**
     * 是否已经完成首次贴底（先隐藏消息列、贴好再放出来）。
     *
     * 首帧布局完成前不知道视口高度，先画再滚会看到「停在半空 → 跳到底」，
     * 而且那时的 scrollBy 会被 0 高度夹掉——停在最后一条的**顶部**，
     * 向下翻页按钮因此永远“差一点到底”（canScrollForward 一直为真）。
     */
    var pinnedToBottom by remember(listState) { mutableStateOf(false) }
    // 尾条是流式回复时，文本长度变化也要跟随滚动，否则新 token 会跑到视口外。
    // 取原始条目里的最后一段回答：orderedItems 的重排不会改变「谁是最后一段」。
    val tailLength = (model.items.lastOrNull { it is UiItem.Assistant } as? UiItem.Assistant)?.text
        ?.length ?: 0
    // 贴底：交给共享实现——它先等末项测出来，再按位置推进与否判断是否真的到底。
    val scrollToBottom: suspend () -> Unit = { listState.scrollToTrueBottom(lastUnitIndex) }
    // 视口高度是第一帧布局之后才有的值：把它变成非零当作「布局就绪」，
    // 每次变化（含首次）重新贴底，拖大拖小窗口时也能继续跟着底部。
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo.viewportSize.height }.collect { height ->
            if (height <= 0) return@collect
            // 布局就绪的第一次无条件贴底：打开这一页不存在「用户上翻过」这回事。
            if (!pinnedToBottom) autoFollow = true
            if (autoFollow) scrollToBottom()
            pinnedToBottom = true
        }
    }
    // 兜底：窗口在后台标签页时可能长时间量不到高度，宁可显示在当前位置，也不能让消息区一直空白。
    LaunchedEffect(listState) {
        delay(PIN_TIMEOUT_MILLIS)
        pinnedToBottom = true
    }
    // 流式输出增长会改变内容高度，跟随贴底。
    LaunchedEffect(units.size, tailLength) {
        if (autoFollow) scrollToBottom()
    }
    // 翻页按钮「向下」：回到底部并恢复跟随（与发送后贴底同一条通道）。
    LaunchedEffect(listState, model.scrollToBottomTick) {
        autoFollow = true
        // 列表可能还没测量：先等首帧布局落定再贴底，否则越界距离会被当时的 0 高度夹掉。
        withFrameNanos { }
        withFrameNanos { }
        scrollToBottom()
    }
    // 翻页按钮「向上」：回到任务开头（顶部那片下发的任务说明）。
    LaunchedEffect(model.scrollToTopTick) {
        // 跳转是「往回看」：先关掉自动跟随，避免之后的内容增长把人拽回底部。
        autoFollow = false
        listState.animateScrollToItem(0)
    }
    // 子代理没有 ask_user（见 SubAgentType 的工具名单）：两个入口都给“发不出去”，卡片保持只读。
    val askUser = remember { AskUserActions({ false }, { false }) }
    LazyColumn(
        state = listState,
        // 贴底完成前不画内容：写 alpha 而不是跳过组合，列表仍需参与测量才知道真实高度。
        modifier = modifier.fillMaxWidth().graphicsLayer {
            alpha = if (pinnedToBottom) 1f else 0f
        },
        contentPadding = PaddingValues(horizontal = chatContentPadding, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
        // 限制快速滑动的惯性，避免加速度过大时一冲到列表顶部。
        flingBehavior = BoundedFlingBehavior(),
    ) {
        // 与主消息列同一口径：带稳定 key，避免按下标复用导致条目状态与 Markdown 缓存错配。
        itemsIndexed(units, key = { _, unit -> unit.key }) { index, unit ->
            val previous = units.getOrNull(index - 1)?.lastItem
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = chatContentMaxWidth).fillMaxWidth()) {
                    when (unit) {
                        is RenderUnit.Single -> ItemContent(
                            unit.item,
                            previous,
                            model.project,
                            styling,
                            renderer,
                            askUser,
                        )
                        is RenderUnit.Process -> ProcessGroupBlock(
                            unit,
                            previous,
                            model.project,
                            styling,
                            renderer,
                            askUser,
                        ) {
                            unit.owner.processExpanded = !unit.owner.processExpanded
                        }
                        is RenderUnit.RoundChanges -> RoundChangeBlock(unit, model.project) { expand ->
                            unit.owner.roundChangesExpanded = expand
                        }
                    }
                }
            }
        }
    }
}

/**
 * 底部工具条：翻页按钮 + 上下文用量环。
 *
 * 子代理窗口没有输入框：一次派发是一次性任务，用户不在这里和它对话（编排器负责给任务、
 * 收结论）。但回看这段过程仍然需要「回到任务开头 / 回到最新」与剩余预算，所以剥掉输入框，
 * 只留下右侧这一行控制件。
 */
@Composable
private fun SubAgentFooter(model: SubAgentChatModel, listState: LazyListState) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 没有过程可看时两个按钮都不可用，干脆不画，空窗口不摆两个灰块。
        if (model.items.isNotEmpty()) {
            ScrollNavButtons(
                // 「向上」不叫「回到最近一次提问」：窗口里没有提问，回到的是顶部那片任务说明。
                canJumpUp = listState.canScrollBackward,
                canJumpDown = listState.canScrollForward,
                onJumpUp = { model.scrollToTop() },
                onJumpDown = { model.scrollToBottomTick++ },
                upHint = "回到任务开头",
            )
            Spacer(Modifier.width(4.dp))
        }
        ContextProgressRing(model.usage)
    }
}
