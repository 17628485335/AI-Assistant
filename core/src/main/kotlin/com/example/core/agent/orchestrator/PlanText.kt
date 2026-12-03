package com.example.core.agent.orchestrator

/**
 * 计划文本的唯一实现：模型输出 ↔ 计划条目 ↔ 状态标记。
 *
 * 这套格式有三个使用者——编排器（解析模型输出、维护进度）、执行节点（把条目当任务）、
 * 界面（计划卡逐条渲染）。起先三处各写一份解析，改一次格式（比如去掉 `[ ]` 方括号）
 * 要同步改三遍，漏一处就是「卡片显示一种、闸门认另一种」。所以解析与渲染只留在这里。
 *
 * 两套入口不要混用：
 * - [parse]：模型交回来的**自由文本**（可能带开场白、编号、加粗标题、行尾标记），严格挑条目；
 * - [items]：内部已经清洗过的 [PlanAndExecuteState.planItems]（每行一条，带标记），宽松解析。
 *
 * 对外形态是普通编号列表 `1. **标题**：描述`，方括号标记只是框架内部的进度表示；
 * 模型需要带回来的只有「已完成 / 已取消」，用行尾的自然语言标记表达。
 */
object PlanText {

    /** 行尾的完成标记：模型沿用现有计划时写回，也只在这里被识别。 */
    const val DONE_LABEL = "（已完成）"

    /**
     * 单条计划的正文上限（含 `**标题**`）。
     *
     * 这份正文有三个读者：计划卡（用户确认前逐条读）、执行子代理（当这一步的任务）、
     * replan（据此改计划）。实测模型会把调研结论整段塞进来——一条 200+ 字，
     * 九条计划要滚三屏才算看完，而用户确认的其实只是「要做哪几步」。
     *
     * 提示词里已经要求「一条一句话（≤60 字）」，这里是硬兜底：上限比要求宽一倍，
     * 正常写出来的条目不会被碰到，只有明显失控的那几条会被截。
     */
    const val MAX_ITEM_CHARS = 120

    /** 代码围栏里的条目是示例或说明，不是计划条目。 */
    private const val FENCE = "```"

    /**
     * 有序列表序号：`1.` / `1、` / `1)`。
     *
     * 序号是条目的唯一标识，也是「这一行是不是计划」的主要判据；但它不入库——
     * 它是位置，由调用方现算，存下来只会在 replan 插入条目后错位。
     */
    private val ORDERED_PREFIX = Regex("""^\s*\d+\s*[.、)]\s*""")

    /**
     * 行首的旧式状态标记：`[ ]` / `[~]` / `[x]` / `[✓]` / `[-]` / `[>]`，全角括号也认。
     *
     * 新格式不再要求写它，但模型照抄旧计划（或既有计划的快照）时会出现；
     * 认出来当状态用，比把它当成正文的一部分更安全。
     */
    private val LEAD_MARK = Regex("""^(?:\[|［)([ |~xX✓>\-])(?:]|］)\s*""")

    /**
     * 列表符号：`-` / `*` / `+` / `•`，后面必须有空白。
     *
     * 要求空白是为了不把加粗标记的首个星号当成列表符：`**标题**` 去掉一个 `*`
     * 就变成 `*标题**`，加粗失效、条目前缀也会多出一个星号。
     */
    private val BULLET = Regex("""^[-*+•]\s+""")

    /** 行尾的完成标记：`（已完成）`，半角括号也认。 */
    private val DONE_TAG = Regex("""\s*[（(]\s*已完成\s*[)）]\s*$""")

    /** 行尾的取消标记：`（已取消：原因）`，原因属于条目正文，解析后保留。 */
    private val CANCEL_TAG = Regex("""[（(]\s*已取消[^)）]*[)）]\s*$""")

    /** 一个计划条目：状态 + 正文（已去掉序号、列表符号与状态标记）。 */
    data class Item(val status: StepStatus, val text: String)

    /**
     * 从一段模型输出里抽出计划条目，返回内部原文（每行一条，标记由框架维护）。
     *
     * 有序行要求标题加粗才认：它能把条目行和「1. 先看目录」这类序数句分开；
     * 带旧式标记的行（`- [ ] xxx`）不需要序号，模型照抄历史计划时就是这种写法。
     *
     * 单条超过 [MAX_ITEM_CHARS] 时截断（见 [clamp]）：plan 与 replan 都走这里，
     * 双向截断后两边正文仍能逐字对上，进度不会被重新对齐。
     *
     * 没有任何条目时返回空串：那表示「模型没按格式写」，调用方据此保持原计划不变，
     * 而不是把计划清空——清空会让闸门以为任务已经结束。
     */
    fun parse(answer: String): String {
        val items = mutableListOf<String>()
        var inFence = false
        answer.lineSequence().forEach { raw ->
            if (raw.trimStart().startsWith(FENCE)) {
                inFence = !inFence
                return@forEach
            }
            if (inFence) return@forEach
            val numbered = ORDERED_PREFIX.containsMatchIn(raw)
            var rest = if (numbered) raw.replaceFirst(ORDERED_PREFIX, "") else raw
            rest = rest.trimStart()
            BULLET.find(rest)?.let { rest = rest.substring(it.range.last + 1) }
            val lead = LEAD_MARK.find(rest)
            if (lead != null) rest = rest.substring(lead.range.last + 1)
            // 既没有序号也没有标记的行不是条目：模型的解说、表头、小结都在这里被丢掉。
            if (!numbered && lead == null) return@forEach
            var body = rest.trim()
            if (numbered && lead == null && !body.startsWith("**")) return@forEach
            var status = lead?.let { statusOfMark(it.groupValues[1]) } ?: StepStatus.PENDING
            // 行尾标记先于截断处理：条目正文可能已经贴着上限，补上标记再截会把状态截掉。
            if (DONE_TAG.containsMatchIn(body)) {
                body = body.replace(DONE_TAG, "").trim()
                status = StepStatus.DONE
            } else if (CANCEL_TAG.containsMatchIn(body)) {
                status = StepStatus.SKIPPED
            }
            body = clamp(body)
            if (body.isEmpty()) return@forEach
            items += status.mark + " " + body
        }
        return items.joinToString("\n")
    }

    /** 逐行清洗：去掉列表符号与前导空白，空行不计。 */
    fun lines(raw: String): List<String> = raw.lineSequence()
        .map { it.trim().trimStart('-', '*', '•', ' ').trim() }
        .filter { it.isNotEmpty() }
        .toList()

    /**
     * 宽松解析：内部计划原文 → 条目。
     *
     * 与 [parse] 的分工：这里不做「像不像模型在写计划」的判断，每一行都算一条；
     * 缺标记的裸文本按待执行处理（`todo_write` 的历史数据里出现过）。
     */
    fun items(raw: String): List<Item> = lines(raw).map { line ->
        val mark = LEAD_MARK.find(line)
        when {
            mark != null -> Item(statusOfMark(mark.groupValues[1]), line.substring(mark.range.last + 1).trim())
            // 认不出的括号（如 `[foo]`）仍按旧口径当成标记剥掉，免得正文里留半截方括号。
            line.startsWith("[") && line.contains(']') -> Item(StepStatus.PENDING, line.substringAfter(']').trim())
            else -> Item(StepStatus.PENDING, line)
        }
    }

    /** 计划原文 → 条目数。 */
    fun countOf(raw: String): Int = lines(raw).size

    /**
     * 计划原文 → 去掉状态标记的正文，用来判断「计划是不是被改写了」。
     *
     * 只做去标记，不做归一化：中文措辞的「更具体」与「换成另一件事」
     * 在字面上分不开，归一化只会制造假阳性。
     */
    fun bodyOf(raw: String): String = lines(raw).joinToString("\n", transform = ::bodyOfLine)

    /**
     * 计划是否全部完成/取消。
     *
     * 空计划也算 true（空集的 `all{}` 恒为真），判断「还有没有活没干完」时
     * 调用方必须先用「计划非空」排除空计划。
     */
    fun isFinished(raw: String): Boolean =
        items(raw).all { it.status == StepStatus.DONE || it.status == StepStatus.SKIPPED }

    /**
     * 把第 [index] 条勾成指定状态，返回改写后的计划原文；越界时原样返回。
     *
     * 只改标记、不动正文：正文是进度对齐的键（见 [matchKey]），改一个字，
     * replan 之后的旧结论就挂不到新条目上。
     */
    fun applyMark(raw: String, index: Int, status: StepStatus): String {
        val lines = lines(raw)
        if (index !in lines.indices) return raw
        val updated = lines.toMutableList()
        updated[index] = status.mark + " " + bodyOfLine(updated[index])
        return updated.joinToString("\n")
    }

    /** 条目正文的比较键：去掉标记与列表符号，压掉所有空白。 */
    fun matchKey(line: String): String = bodyOfLine(line)
        .trimStart('-', '*', '•', ' ')
        .filterNot { it.isWhitespace() }

    /**
     * 一条计划条目 → 给模型和用户看的行：`序号. 正文`，已完成的补 [DONE_LABEL]。
     *
     * 方括号标记是框架内部的进度表示，不往提示词与最终输出里带：三个节点都照这份格式
     * 渲染已有计划，模型照抄回来就不会把状态丢掉，用户也不会在计划正文里看到 `[x]`。
     */
    fun lineOf(step: PlanStep): String =
        "${step.index + 1}. ${step.text}" + if (step.status == StepStatus.DONE) DONE_LABEL else ""

    /** 整份计划 → 编号列表；提示词里展示「现有计划 / 当前计划」用这一份。 */
    fun render(steps: List<PlanStep>): String = steps.joinToString("\n", transform = ::lineOf)

    /** 单行状态标记 → 状态；认不出的标记一律当待执行。 */
    fun statusOf(line: String): StepStatus =
        LEAD_MARK.find(line.trim())?.let { statusOfMark(it.groupValues[1]) } ?: StepStatus.PENDING

    /** 条目正文：去掉状态标记后的部分。 */
    private fun bodyOfLine(line: String): String = line.substringAfter(']', line).trim()

    /** 把各种写法归一到四种状态。 */
    private fun statusOfMark(raw: String): StepStatus = when (raw.lowercase()) {
        "x", "✓" -> StepStatus.DONE
        "~", ">" -> StepStatus.RUNNING
        "-" -> StepStatus.SKIPPED
        else -> StepStatus.PENDING
    }

    /**
     * 超长条目收到 [MAX_ITEM_CHARS] 以内，并补一个省略号表示「后面还有、已省略」。
     *
     * 优先在句读处收尾：卡在词中间的一句话既读不通，也看不出是被截的。
     * 只在截断点足够靠后（过了一半）时才认那个句读，否则宁可硬切——
     * 否则一条「标题：短句，然后极长的清单」会被截到只剩标题。
     */
    private fun clamp(body: String): String {
        if (body.length <= MAX_ITEM_CHARS) return body
        val cut = body.take(MAX_ITEM_CHARS)
        val stop = cut.indexOfLast { it in "。；！？，,;" }
        val head = if (stop >= MAX_ITEM_CHARS / 2) cut.take(stop) else cut
        // 去掉截断处的标点与标记符号：留着会读成「。…」，加粗/代码段的收尾符被切掉一半时还会露出生记号。
        return head.trimEnd(' ', '。', '；', '！', '？', '，', ',', ';', '：', ':', '*', '`') + "…"
    }
}
