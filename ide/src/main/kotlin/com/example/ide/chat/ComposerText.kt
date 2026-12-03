@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.example.ide.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontWeight
import com.intellij.openapi.project.Project
import kotlinx.coroutines.flow.first
import java.io.File

/**
 * 输入框里的文件块：文件选择器插入的 `@文件名`，区间为 `[start, end)`。
 *
 * 位置按「文本里出现的已知文件名」推导，而不是用正则吃掉一整段非空白字符：
 * 块后面紧接着敲的字不算块的一部分，也就不会继承文件块的样式。
 */
internal data class MentionBlock(val start: Int, val end: Int)

/** `@` 前面出现这些字符时不算引用（邮箱、`a@b`、路径片段里的 @ 都不算）。 */
internal fun isMentionBoundaryChar(c: Char): Boolean =
    c.isLetterOrDigit() || c == '_' || c == '.' || c == '/' || c == '\\' || c == '-'

internal fun mentionBlocks(text: String, names: Collection<String>): List<MentionBlock> {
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
internal fun mentionSpanStyle(): SpanStyle = SpanStyle(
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
internal val BUBBLE_MENTION = Regex(
    """@[A-Za-z0-9_\u4e00-\u9fa5][\w\u4e00-\u9fa5./\\-]*\.[A-Za-z0-9]{1,8}(?:#L\d+(?:-L\d+)?)?""",
)

internal fun bubbleMentionBlocks(text: String): List<MentionBlock> {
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
internal fun userTextWithMentions(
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
internal fun splitQuotedAnswers(raw: String): Pair<String, List<IntRange>> {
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
internal fun quotedSpanStyle(): SpanStyle = SpanStyle(color = textMuted)

/**
 * 草稿里引用块标签字面的位置。
 *
 * 输入框只淡化它们、不隐藏也不改长度：标签仍然是普通文字，光标能进去、能整段删掉；
 * 隐藏需要 OffsetMapping 映射，一旦算错就会让光标跳到别处。
 */
internal fun quotedTagRanges(raw: String): List<IntRange> {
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
internal class MentionHighlightTransformation(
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
internal class GhostOffsetMapping(private val length: Int) : OffsetMapping {
    override fun originalToTransformed(offset: Int): Int = offset.coerceIn(0, length)
    override fun transformedToOriginal(offset: Int): Int = offset.coerceIn(0, length)
}

/**
 * 退格删除文件块：命中块时返回删除后的输入状态，未命中返回 null 交回输入框默认处理。
 *
 * 光标在块内或紧贴块尾时，按一次退格删掉整块（含块后的分隔空格），不会退化成 `@Fo` 这种残缺引用。
 */
internal fun backspaceMentionBlock(value: TextFieldValue, names: List<String>): TextFieldValue? {
    val text = value.text
    if (!value.selection.collapsed) return deleteSelectedMentionBlocks(value, names)
    val caret = value.selection.start
    val block = mentionBlocks(text, names).firstOrNull { caret in it.start until it.end } ?: return null
    val end = if (text.getOrNull(block.end)?.isWhitespace() == true) block.end + 1 else block.end
    return TextFieldValue(text.removeRange(block.start, end), TextRange(block.start))
}

/** 向前删除文件块：光标在块内或块首时整块移除。 */
internal fun deleteMentionBlock(value: TextFieldValue, names: List<String>): TextFieldValue? {
    val text = value.text
    if (!value.selection.collapsed) return deleteSelectedMentionBlocks(value, names)
    val caret = value.selection.start
    val block = mentionBlocks(text, names).firstOrNull { caret in it.start until it.end } ?: return null
    val end = if (text.getOrNull(block.end)?.isWhitespace() == true) block.end + 1 else block.end
    return TextFieldValue(text.removeRange(block.start, end), TextRange(block.start))
}

/** 选区只要碰到文件块，就把边界扩到整块，避免删出半截引用。 */
internal fun deleteSelectedMentionBlocks(value: TextFieldValue, names: List<String>): TextFieldValue? {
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

// ---------------------------------------------------------------------------
// 提问里的 @ 引用：识别、行范围后缀解析
// ---------------------------------------------------------------------------

/**
 * 匹配提问里的 `@path` 引用。
 *
 * 前面允许行首、空白以及中文/英文标点（如「看下这个，@src/Foo.kt」），
 * 但不允许紧跟在字母数字后面，避免把邮箱 `user@example.com` 这类文本当成引用。
 */
internal val MENTION_PATTERN = Regex("(?:^|[^\\w./\\\\-])@([^\\s@]+)")

/**
 * 引用块尾部的行范围后缀，例如 `@A.kt#L12-L30`（单行 `#L12`）。
 *
 * 用 `#L` 不用 `:12`：冒号在 Windows 路径里合法，而行号只可能出现在末尾，
 * 剥掉后缀时不会误伤路径。
 */
internal val MENTION_RANGE_SUFFIX = Regex("#L\\d+(?:-L\\d+)?")

/** 去掉引用尾部的行范围（`A.kt#L12-L30` → `A.kt`）；解析文件前必须剥掉，否则会被当成文件名。 */
internal fun stripMentionRange(raw: String): String {
    val match = MENTION_RANGE_SUFFIX.find(raw) ?: return raw
    return if (match.range.last == raw.lastIndex) raw.removeRange(match.range) else raw
}

/** 行范围后缀：没有行号时不写；单行只写一个行号。 */
internal fun lineRangeSuffix(startLine: Int, endLine: Int): String {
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
internal fun mentionedPaths(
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
