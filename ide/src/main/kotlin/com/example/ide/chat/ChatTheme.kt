@file:OptIn(
    androidx.compose.ui.ExperimentalComposeUiApi::class,
    androidx.compose.ui.text.ExperimentalTextApi::class,
)

package com.example.ide.chat

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ide.ui.themeColor
import com.intellij.ui.JBColor
import com.intellij.util.ui.UIUtil
import java.awt.GraphicsEnvironment

/**
 * 对话页的配色、字体与尺寸。
 *
 * 从 [ChatComposePanel] 里搬出来：这些值散在 12k 行的面板文件中间，
 * 调一个颜色要在视图代码里翻半天；挪到这里之后，「视觉常量」与「视图逻辑」分开，
 * 但包名不变（仍是 `com.example.ide.chat`），所有使用点一行都不用改。
 *
 * 取值都是 `internal` 顶层属性，而不是 `private`：`private` 顶层在 Kotlin 里是文件可见，
 * 搬出去之后就看不见了。`get()` 形式的属性每次读取都跟着当前主题求值，深浅色切换即时生效。
 */

// ---------------------------------------------------------------------------
// 基础配色
// ---------------------------------------------------------------------------

internal val panelBackground: Color get() = Color(JBColor.PanelBackground.rgb)
internal val cardBackground: Color get() = Color(JBColor.background().rgb)
internal val textPrimary: Color get() = Color(JBColor.foreground().rgb)
internal val textMuted: Color get() = Color(UIUtil.getInactiveTextColor().rgb)
internal val borderColor: Color get() = Color(JBColor.border().rgb)

// 输入区配色：外层浅灰容器 + 纯白输入卡片 + 灰底 chip，深浅色主题各一套。
internal val composerShell: Color get() = themeColor(0xFFF2F3F5, 0xFF2B2D30)
internal val fieldBackground: Color get() = themeColor(0xFFFFFFFF, 0xFF3A3D41)
internal val chipBackground: Color get() = themeColor(0xFFEDEFF2, 0xFF474A4E)
internal val accentColor: Color get() = themeColor(0xFF2F6FED, 0xFF5B8CFF)
internal val ringColor: Color get() = themeColor(0xFFD7D9DE, 0xFF5A5D61)

// 会话标签栏：整条标签带与对话页同底色，未选中标签直接透出这层背景。
// 选中标签用输入卡片的白色（深色主题沿用卡片色），底部强调线在 SessionTabs 里绘制。
internal val tabStripBackground: Color get() = panelBackground
internal val tabSelectedBackground: Color get() = fieldBackground

// 上下文用量的阈值配色：超过 70% 转黄、超过 90% 转红，接近窗口上限时提前预警。
internal val contextWarnColor: Color get() = themeColor(0xFFB26A00, 0xFFE0A458)
internal val contextDangerColor: Color get() = themeColor(0xFFB3261E, 0xFFF28B82)

// 文件变更卡片配色：新增/修改状态与 diff 的增删行。
internal val changeCreateColor: Color get() = themeColor(0xFF2E7D32, 0xFF7BD88F)

/** 标签上「已完成、还没看」的绿点：与新增文件的绿同一色系，深色主题用亮绿才压得住深底。 */
internal val doneDotColor: Color get() = themeColor(0xFF2E7D32, 0xFF7BD88F)
internal val changeModifyColor: Color get() = themeColor(0xFFB26A00, 0xFFE0A458)
internal val diffAddColor: Color get() = themeColor(0xFF1B7F3B, 0xFF6FD08C)
internal val diffRemoveColor: Color get() = themeColor(0xFFB3261E, 0xFFF28B82)

// 正文 Markdown 配色：代码块/行内代码的底色与描边、链接与引用条。
internal val codeBlockBackground: Color get() = themeColor(0xFFF7F8FA, 0xFF2B2D30)
internal val codeBlockBorder: Color get() = themeColor(0xFFE3E5E8, 0xFF43454A)

// 行内代码的配色：沿用代码语法的橙色，不另造一套颜色。
// 正文里只有两类高亮——蓝色的文件引用（能点）与橙色的代码名词（不能点），
// 颜色本身就是「能不能点」的信号，比底色更不容易漏看。
internal val inlineCodeColor: Color get() = themeColor(0xFFB66900, 0xFFCC7832)

// 文件变更汇总卡片：「撤销」按钮底色与行悬停底色。
internal val revertButtonColor: Color get() = themeColor(0xFF4C4F55, 0xFF5A5D61)
internal val rowHoverColor: Color get() = themeColor(0xFFF2F3F5, 0xFF393B40)

// ---------------------------------------------------------------------------
// 正文排版
// ---------------------------------------------------------------------------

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

/**
 * 聊天正文的字体家族：显式绑定系统 UI 的中文字面。
 *
 * 为什么不能直接用 `FontFamily.Default`：在 macOS 上它由 skiko 解析到系统回退字体，
 * 中文的笔画比浏览器（`-apple-system` → PingFang SC）更粗、字面更宽，观感对不上参考稿。
 * 这里按平台取常见的中文 UI 字面并交给 Compose：
 * macOS → PingFang SC，Windows → 微软雅黑，Linux → Noto Sans CJK / Source Han Sans。
 * 都不可用时才退回 `FontFamily.Default`，保证不会因缺字体而空白。
 */
internal val chatTextFontFamily: FontFamily by lazy {
    val available = runCatching {
        GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames.toSet()
    }.getOrDefault(emptySet())
    val preferred = listOf("PingFang SC", "Microsoft YaHei", "Noto Sans CJK SC", "Source Han Sans SC")
        .firstOrNull { it in available }
        ?: return@lazy FontFamily.Default
    runCatching { FontFamily(preferred) }.getOrDefault(FontFamily.Default)
}

/**
 * 正文里代码名词（markdown 行内代码）的统一行内样式：等宽 + 字号降一档 + 橙色。
 *
 * 最终回复（Jewel Markdown）与过程说明（`processAnnotated`）共用这一份定义：
 * 两处都是正文，代码名词必须长成同一个样子，否则读者会以为它们是两层含义。
 *
 * 不铺底色：橙色 + 等宽已经够它从正文里跳出来，再加一层底会把行内文字拆成
 * 一个个方块，读长句时反而碎；底色留给真正需要「块感」的引用 chip。
 */
internal val inlineCodeStyle: SpanStyle get() = SpanStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 12.sp,
    color = inlineCodeColor,
)

/**
 * 过程说明的加粗：与最终回复的 strongEmphasis 同一口径。
 *
 * 必须显式绑定中文字面：只给 fontWeight 时字重是在段落基础字体上解析的，
 * 中文没有可用 Bold 时会静默降级成常规（英文却变粗），看上去像只加粗了英文。
 */
internal val processBoldStyle: SpanStyle by lazy {
    SpanStyle(fontFamily = chatTextFontFamily, fontWeight = FontWeight.Bold)
}

/** 小标题（H3）与正文同字号时靠字重建立层级，颜色与正文一致，整篇保持单色。 */
internal val markdownHeadingAccentColor: Color get() = textPrimary

// ---------------------------------------------------------------------------
// 文件/符号引用 chip
// ---------------------------------------------------------------------------

/**
 * 文件/符号引用：强调色文字 + Medium，不铺底色。
 *
 * 正文里的可点击文件名靠颜色区分就够了；12% 强调色底会变成一块明显的长方形，
 * 把本来连续的句子切碎（见 [FilePathLinks] 的改写）。不设字族与字号，跟着正文走，
 * 不会比周围的代码名词更高或更宽。
 */
internal val referenceChipStyle: SpanStyle get() =
    // 引用常常包在链接里（见 FilePathLinks）；默认关掉下划线，靠颜色提示可点。
    mentionSpanStyle().copy(background = Color.Transparent, textDecoration = TextDecoration.None)

/**
 * 引用链接的交互态：不恢复底色，改用下划线 / 降低颜色表示悬停与按下。
 *
 * 这套样式同时供两处使用：
 * - `InlineCodeChipRenderer` 把自家 scheme 的链接渲染成引用文字；
 * - `buildMarkdownStyling()` 直接把它填进 InlinesStyling 的链接样式。
 * 后者是必须的：Compose 渲染链接时会把整段链接的 SpanStyle 换成 LinkAnnotation 里那套
 * （`TextAnnotatorScope.replaceStyle`），所以链接样式本身才是最终生效的那一层；
 * 只改渲染器里 push 的 SpanStyle，遇到模型自己写的 `[xxx](url)` 仍会是下划线。
 */
internal val referenceChipHoveredStyle: SpanStyle get() =
    referenceChipStyle.copy(textDecoration = TextDecoration.Underline)

internal val referenceChipPressedStyle: SpanStyle get() =
    referenceChipStyle.copy(
        color = accentColor.copy(alpha = 0.7f),
        textDecoration = TextDecoration.Underline,
    )

internal val referenceChipLinkStyles: TextLinkStyles get() = TextLinkStyles(
    style = referenceChipStyle,
    focusedStyle = referenceChipStyle,
    hoveredStyle = referenceChipHoveredStyle,
    pressedStyle = referenceChipPressedStyle,
)

// ---------------------------------------------------------------------------
// 尺寸
// ---------------------------------------------------------------------------

/** 对话内容区左右留白：消息列与底部状态行共用，保证左右边界严格对齐（12dp 卡片边距 + 8dp 内边距）。 */
internal val chatContentPadding: Dp = 20.dp

/** 消息列的最大内容宽度：用户气泡、回答正文、工具/变更卡片共用同一列宽，宽屏下左右边界一致。 */
internal val chatContentMaxWidth: Dp = 820.dp

/**
 * 折叠成一行的小卡片（总览、提问、工具、思考）共用的最小行高。
 *
 * 行里既有 12sp 文字，也有 14dp 图标和带 3dp 内边距的复制按钮（18dp）；
 * 各自按内容撑高会差出 2dp，一列卡片排下来高低不齐，这里统一到一个基准。
 */
internal val summaryRowHeight: Dp = 28.dp
