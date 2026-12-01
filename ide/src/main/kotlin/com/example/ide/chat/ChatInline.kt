package com.example.ide.chat

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle

/**
 * 行内标记的唯一实现：标记有哪几种、怎么识别、怎么剥掉，全在这里。
 *
 * 聊天里有两条渲染链路，各有各的约束：
 * - 最终回复交给 Jewel 做完整 Markdown 解析：行内标记由解析器识别，样式由
 *   [InlineCodeChipRenderer] 与 InlinesStyling 承担，这一层不需要也不可能自己扫；
 * - 过程说明这类流式增长、又没有块级解析器的文本，只能自己扫标记。
 *
 * 后者以前把扫描写在渲染函数里，加一种语法就得再补一层 while；标记字符本身还散落在
 * [MarkdownSectionTitles]、[MarkdownLabelBolder] 这些源码改写器里，改一次标记要改四处。
 * 现在集中到这里：新增语法 = [Kind] 加一项 + [scan] 加一个分支，
 * 调用方只需在样式表里给出对应样式，没给样式的标记会原样保留（不吞字）。
 */
internal object ChatInline {

    /** 强调：只认双星。单星是 `*args` 这类代码写法，误伤面比收益大。 */
    const val BOLD = "**"

    /** 行内代码：单个反引号。 */
    const val CODE = "`"

    /** 代码围栏：三个反引号，遇到时整段跳过，块级内容不参与行内标记。 */
    const val FENCE = "```"

    /** 标记种类。新增语法先在这里登记，再在 [scan] 里识别。 */
    enum class Kind { CODE, BOLD }

    /**
     * 一段标记在原文里的位置。
     *
     * [start]/[end] 是**内容**（不含标记）；[markStart]/[markEnd] 覆盖标记字符本身，
     * 需要整段改写文本的调用方才能据此替换。
     */
    data class Mark(
        val kind: Kind,
        val markStart: Int,
        val markEnd: Int,
        val start: Int,
        val end: Int,
    )

    /**
     * 扫描行内标记，按出现顺序返回，区间互不重叠。
     *
     * 未闭合的标记一律不认：流式输出时半截 `**` 很常见，猜边界会让文字来回跳。
     * 空内容（`****`、``）同理。反引号优先于双星——被代码包住的星号属于代码内容。
     */
    fun scan(text: String, skipFences: Boolean = true): List<Mark> {
        if (text.isEmpty()) return emptyList()
        val marks = ArrayList<Mark>()
        var index = 0
        while (index < text.length) {
            val nextCode = text.indexOf(CODE, index)
            val nextBold = text.indexOf(BOLD, index)
            if (nextCode < 0 && nextBold < 0) break
            val codeFirst = nextCode >= 0 && (nextBold < 0 || nextCode < nextBold)
            if (codeFirst) {
                if (skipFences && text.startsWith(FENCE, nextCode)) {
                    // 围栏整段跳过：块级代码里的星号不是行内标记。
                    val fenceEnd = text.indexOf(FENCE, nextCode + FENCE.length)
                    index = if (fenceEnd < 0) text.length else fenceEnd + FENCE.length
                    continue
                }
                val close = text.indexOf(CODE, nextCode + CODE.length)
                // 未闭合或空内容（``）：按普通字符走过，不做猜测。
                if (close <= nextCode + CODE.length) {
                    index = nextCode + CODE.length
                    continue
                }
                marks += Mark(
                    kind = Kind.CODE,
                    markStart = nextCode,
                    markEnd = close + CODE.length,
                    start = nextCode + CODE.length,
                    end = close,
                )
                index = close + CODE.length
                continue
            }
            val close = text.indexOf(BOLD, nextBold + BOLD.length)
            // 未闭合：后面的星号都不认，直接收尾（流式写了一半时最常见）。
            if (close < 0) break
            if (close == nextBold + BOLD.length) {
                // 空强调（`****`）：只走过前面两颗星，否则四颗都会被吞掉。
                index = nextBold + BOLD.length
                continue
            }
            marks += Mark(
                kind = Kind.BOLD,
                markStart = nextBold,
                markEnd = close + BOLD.length,
                start = nextBold + BOLD.length,
                end = close,
            )
            index = close + BOLD.length
        }
        return marks
    }

    /**
     * 把标记换成样式，返回可直接交给 BasicText 的文本。
     *
     * [styles] 里没有的标记种类原样保留（连标记字符一起）：不认识的语法宁可露出来，
     * 也不静默吞掉用户看得见的内容。
     */
    fun annotate(
        text: String,
        styles: Map<Kind, SpanStyle>,
        skipFences: Boolean = true,
    ): AnnotatedString = buildAnnotatedString {
        appendMarked(text, 0, text.length, styles, skipFences)
    }

    /**
     * 渲染 `[from, to)` 这段文字。
     *
     * 强调内部允许再套一层行内标记（`**a `b` c**`），代码内部则是字面（`` `a ** b` `` 里的
     * 星号不是标记）。因此只有强调会递归，且 [scan] 保证区间不重叠，递归深度自然受限。
     */
    private fun AnnotatedString.Builder.appendMarked(
        text: String,
        from: Int,
        to: Int,
        styles: Map<Kind, SpanStyle>,
        skipFences: Boolean,
    ) {
        val segment = text.substring(from, to)
        val marks = scan(segment, skipFences)
        if (marks.isEmpty()) {
            append(segment)
            return
        }
        var index = 0
        marks.forEach { mark ->
            val style = styles[mark.kind] ?: return@forEach
            append(segment.substring(index, mark.markStart))
            withStyle(style) {
                if (mark.kind == Kind.CODE) {
                    append(segment.substring(mark.start, mark.end))
                } else {
                    appendMarked(segment, mark.start, mark.end, styles, skipFences)
                }
            }
            index = mark.markEnd
        }
        append(segment.substring(index))
    }
}
