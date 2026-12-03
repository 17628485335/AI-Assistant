@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.example.ide.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size as GeometrySize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.window.Popup
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.jetbrains.jewel.markdown.InlineMarkdown
import org.jetbrains.jewel.markdown.Markdown
import org.jetbrains.jewel.markdown.MarkdownBlock
import org.jetbrains.jewel.markdown.rendering.DefaultInlineMarkdownRenderer
import org.jetbrains.jewel.markdown.rendering.InlinesStyling
import org.jetbrains.jewel.markdown.rendering.MarkdownBlockRenderer


/**
 * 行内渲染：文件/符号引用换成可点的文件 chip，其余行内/块级全部沿用 Jewel 默认实现。
 *
 * 只接管链接：代码名词已经是橙色等宽（见 [inlineCodeStyle]），不需要再有任何包装。
 */
internal class InlineCodeChipRenderer : DefaultInlineMarkdownRenderer(emptyList()) {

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
internal const val QUOTED_ANSWER_OPEN = "<quoted_answer>"
internal const val QUOTED_ANSWER_CLOSE = "</quoted_answer>"

/** 包一层引用块；换行放在标签内侧，正文与标签不会粘在同一行。 */
internal fun quotedAnswerBlock(snippet: String): String =
    "$QUOTED_ANSWER_OPEN\n$snippet\n$QUOTED_ANSWER_CLOSE"

/**
 * 最终回答里「把这一段加入输入框」的开关。
 *
 * 默认关：同一个渲染器还服务设置页、帮助卡片等其它 Markdown 场景，那里不该长出按钮。
 * 只有最终回答的 Markdown 会把这块打开。
 */
internal val LocalComposerAppendable = compositionLocalOf { false }

/** 段落右侧给「加入输入框」按钮留的宽度：常驻占位，悬停显隐时不挤动文字。 */
private val appendGutter: Dp = 22.dp

/**
 * 给最终回答的每个顶层块套一个「加入输入框」入口。
 *
 * 只覆盖顶层 `render(block, …)`：列表项、引用块内部的段落仍交给 Jewel 自己递归渲染，
 * 按钮的粒度和人的阅读单位对齐——一段话、一个代码块、一整个列表。
 */
internal class AddableBlockRenderer(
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
internal fun processAnnotated(text: String): AnnotatedString =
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

