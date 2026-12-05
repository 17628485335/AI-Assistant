@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.example.ide.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.agent.PlanApproval
import com.example.core.agent.subagent.SubAgentType
import com.example.ide.tools.TodoWriteTool
import com.intellij.openapi.project.Project
import kotlinx.coroutines.flow.first


// ---------------------------------------------------------------------------
// 任务进度（输入框上方的卡片）与计划（轮次归档块）
// ---------------------------------------------------------------------------

/** 计划里「已经有结论」的状态：完成或取消，都不再是待办。 */
internal fun TodoWriteTool.State.settled(): Boolean =
    this == TodoWriteTool.State.DONE || this == TodoWriteTool.State.CANCELLED

/**
 * 进度卡头部的完成数：只数真正做完的条目。
 *
 * 取消是「主动放弃」，不是「做完了」：算进完成数会让一张全被放弃的计划显示成
 * 「5/5」，一眼看过去像是任务达成了。
 */
internal fun List<TodoWriteTool.Item>.doneCount(): Int =
    count { it.state == TodoWriteTool.State.DONE }

/**
 * 进度卡收尾时的那一格文案：没有待办条目时用它。
 *
 * 有取消项就写「已取消」而不是「全部完成」：后者描述的是这份计划达成了，
 * 而实际上至少有一条是被放弃的。
 */
internal fun List<TodoWriteTool.Item>.finishedLabel(): String =
    if (any { it.state == TodoWriteTool.State.CANCELLED }) "已取消" else "全部完成"

/**
 * 这份计划是否已经收尾：每一条都有结论（完成 / 取消）。
 *
 * 归档进度卡（见 `RenderUnit.RoundProgress`）只认收尾的计划：还没走完的那份就是
 * 「当前计划」，输入框上方的待办卡与该周期的计划卡都在展示它；再在每轮末尾贴一行
 * 「任务进度 · 0/N · <第一条>」，同一份清单就出现了第三遍（对话流里那张重复卡）。
 * 收尾后输入框上方那张会消失（见 `inheritedPlan`），这一行才成为该轮唯一的进度记录。
 */
internal fun List<TodoWriteTool.Item>.allSettled(): Boolean =
    isNotEmpty() && all { it.state.settled() }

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
 * 只读那次调用自己的入参快照：每次进度更新都是一次新的 `todo_write`，各条记录各自带着
 * 当时的整份清单，谁也不需要被后来的写入覆盖。计划卡因此是「当时确认的那一版」，
 * 实时进度由 [currentRoundPlan] 从最新一条里取。
 *
 * 与工具结果共用 [TodoWriteTool.itemsOf]：卡片上看到的和模型收到的一定是同一份计划。
 * 入参解析不出来（截断、手工改过、历史里没存）时返回空列表，卡片索性不出现，
 * 而不是画一张空计划。
 */
internal fun todoItemsOf(item: UiItem.Tool): List<TodoWriteTool.Item> {
    if (item.name != TODO_WRITE_TOOL) return emptyList()
    val raw = planItemsArgument(item.arguments) ?: return emptyList()
    return TodoWriteTool.itemsOf(raw)
}

/** 从 `todo_write` 的入参 JSON 里取出 items 原文。 */
internal fun planItemsArgument(arguments: String): String? = runCatching {
    com.google.gson.JsonParser.parseString(arguments).asJsonObject
        .get("items")?.takeIf { it.isJsonPrimitive }?.asString
}.getOrNull()

/**
 * plan 模式的计划正文 → 消息流里的计划卡条目。
 *
 * Craft 模式里这张卡来自模型的 `todo_write` 调用；plan 模式的计划写在编排器状态里，
 * 子代理拿不到那个工具，界面只能从 [com.example.core.agent.AgentStreamEvent.PlanUpdated]
 * 拿到清单。这里把它补成一条同名条目，而不是给 plan 模式再写一套计划卡——
 * 渲染（`MessagePlanCard`）、取舍（[keepPlanCards]）、回答后收起（`collapseRoundPlans`）
 * 于是与 Craft 完全共用一份实现。
 *
 * 入参保持 `{"items": ...}` 的形状：卡片与待办进度都按这个结构解析（见 [todoItemsOf]）。
 * 空计划返回 null：清空计划不是一份新计划，不该在消息流里贴一张空卡。
 */
internal fun planCardOf(items: String, round: Int = 0): UiItem.Tool? {
    if (items.isBlank()) return null
    val arguments = """{"items":${com.google.gson.JsonPrimitive(items)}}"""
    return UiItem.Tool(TODO_WRITE_TOOL, arguments, round).apply { ok = true }
}

/**
 * 这条提问是不是「新一轮的开头」。
 *
 * 一轮 = 用户发一次请求 → 模型给出最终回复。ask_user 的回答只是同一轮里的继续
 * （模型在等用户拍板，还没给出最终回复），因此不算新一轮的起点；它只决定这条消息
 * 画不画气泡（见 [UiItem.User.answering]）。
 */
internal fun UiItem.User.startsRound(): Boolean = !answering

/** 这一轮真的收尾了：最后一条是模型的最终回复，且当前没有在生成。 */
internal fun roundFinished(session: UiSession): Boolean =
    !session.generating && session.items.lastOrNull()?.let { it is UiItem.Assistant && it.isFinal } == true

/**
 * 当前轮对话的起点：最后一条「开启新一轮」的用户提问。
 *
 * 找不到提问时返回 -1（调用方自己决定当成「什么都没有」处理）。
 */
private fun currentRoundStart(items: List<UiItem>): Int =
    items.indexOfLast { it is UiItem.User && it.startsRound() }

/**
 * 当前轮归属的提问：卡片（计划/变更/子代理）的展开态存在它身上。
 *
 * 与 [currentRoundStart] 同一口径：回答不开启新一轮，归属仍是这一轮开头的那条提问。
 */
internal fun roundOwner(items: List<UiItem>): UiItem.User? =
    items.lastOrNull { it is UiItem.User && it.startsRound() } as? UiItem.User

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
internal fun awaitingApproval(session: UiSession): Boolean {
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
 * 计划卡在消息流里时输入框上方那张不出现（见 [roundHasPlanCard]），所以这里只服务
 * 「没有计划卡可看却要确认」的情形：执行中计划被改成另一份、需要重新确认时
 * （Plan 模式同样可能如此，它只是没有 ask_user 卡片）。标题据此叫「计划待确认」还是「任务进度」。
 *
 * 扫描口径与 [awaitingApproval] 的兜底分支一致：都只看本轮**最后一个** ask_user。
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
 * 已结束轮次里最后一次成功写入的计划，供消息流里的归档进度卡回看。
 *
 * 与 [roundPlan] 同一数据源（该轮最后一次 `todo_write`），但不要求用户确认过：
 * 轮次已经结束，这一份就是当时真实的进度快照。
 */
internal fun archivedPlanOf(items: List<UiItem>): List<TodoWriteTool.Item> =
    items.asReversed().firstNotNullOfOrNull(::writtenPlanOf).orEmpty()

/**
 * 从 [start] 这一轮开始往后生效的计划。
 *
 * 计划是「这一轮要做哪几步」的清单。取本轮最后一次成功写入的那一份：
 * 模型每次都会重发整份清单，最后一次就是当时的状态快照，进度卡片读到的勾选
 * 因此与模型手里的计划一致（见 [writtenPlanOf]）。
 * 本轮还没写时沿用上一轮「写完计划、等用户确认」的那一份：确认之后模型常要先读几份文件
 * 才重发 `todo_write`，卡片不能因此空着。ask_user 的回答不开启新一轮，
 * 计划更不会因为「停下来问一句」就丢（见 [UiItem.User.startsRound]）。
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
 * 更早轮次里「写完计划、已被确认」的那份计划。
 *
 * 只认确实弹过确认卡片、且已经被回答的情况：没有确认的草稿不会自动变成现行计划。
 * 不能只看紧邻的上一轮：新的一轮开头模型常常只提一个澄清问题（`ask_user`）而不重发
 * `todo_write`，这一轮没有任何计划条目。只看一轮的话，进度卡就会整张消失
 * （14 项的计划做到一半突然没了）。因此从上一轮一路往回找最近的一份计划，
 * 并要求它之后确实有过回答；已经全部完成 / 取消的计划视为收尾，不再带进新一轮。
 */
private fun inheritedPlan(items: List<UiItem>, start: Int): List<TodoWriteTool.Item> {
    if (start <= 0) return emptyList()
    var roundEnd = start
    var confirmed = false
    while (roundEnd > 0) {
        val roundStart = items.subList(0, roundEnd).indexOfLast { it is UiItem.User }
        if (roundStart < 0) return emptyList()
        var plan: List<TodoWriteTool.Item>? = null
        for (index in roundStart + 1 until roundEnd) {
            val item = items.getOrNull(index) ?: continue
            if (item is UiItem.Tool && item.name == "ask_user" && item.answer != null) {
                confirmed = true
            } else {
                val written = writtenPlanOf(item)
                if (written != null) plan = written
            }
        }
        if (plan != null) {
            val finished = plan.all {
                it.state == TodoWriteTool.State.DONE || it.state == TodoWriteTool.State.CANCELLED
            }
            return if (confirmed && !finished) plan else emptyList()
        }
        roundEnd = roundStart
    }
    return emptyList()
}

/**
 * 当前轮（最后一条提问之后）的计划。
 *
 * 本轮没写计划时沿用更早轮次里「已确认、还没走完」的那一份：中间可能夹着几轮
 * 只提澄清问题的对话（没有 `todo_write`），进度不能因此在回答后消失。
 * 已收尾的计划不再带出来；更早的计划留在它们自己的计划卡里，输入框上方不重复挂。
 */
internal fun currentRoundPlan(session: UiSession): List<TodoWriteTool.Item> {
    // plan 模式的进度由编排器维护（见 [UiSession.planItems]）；这里先读编排器那份，
    // 内容不被展示上限截断。Craft 模式没有这条事件，仍然走下面的消息条目口径：
    // 每步进度都落一条新的 `todo_write`，最后一条就是当时的进度快照。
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
internal fun currentRoundChanges(session: UiSession): List<FileChangeUi> {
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
internal fun currentRoundSubAgents(session: UiSession): List<SubAgentUi> {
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
        // 闸门拦下时工具压根没跑：不能把它算成子代理启动失败。
        !item.executed -> SubAgentState.SKIPPED
        item.ok == true -> SubAgentState.DONE
        item.ok == false -> SubAgentState.FAILED
        roundActive -> SubAgentState.RUNNING
        // 本轮结束了它仍没有结果：派发被中断（取消、报错前就掉线），没有结论可看。
        else -> SubAgentState.INTERRUPTED
    }
    return SubAgentUi(item.callId, subAgentLabel(type), state)
}

/**
 * 已结束轮次里派发过的子代理，按派发顺序，供消息流里的归档卡回看。
 *
 * 与 [currentRoundSubAgents] 的区别只有「轮次是否还在跑」：归档时轮次必然结束，
 * 没有结果的一律按被中断处理，不会留下一个永远转圈的胶囊。
 */
internal fun archivedSubAgentsOf(items: List<UiItem>): List<SubAgentUi> =
    items.filterIsInstance<UiItem.Tool>()
        .filter { it.name == SUBAGENT_TOOL }
        .map { subAgentOf(it, roundActive = false) }

/**
 * 派发参数里的子代理类型（`explorer` / `executor`）；参数不合法时 null。
 *
 * 胶囊、标签页命名、窗口的角色名都从这一处取：三处各解析一次，迟早会有一个跟不上格式。
 */
internal fun subAgentTypeOf(arguments: String): String? =
    runCatching { com.google.gson.JsonParser.parseString(arguments).asJsonObject }
        .getOrNull()?.get("type")?.takeIf { it.isJsonPrimitive }?.asString?.trim()

/** 胶囊显示名：`explorer` → `code-explorer`。
 *
 * 卡片标题已经叫「子代理」，胶囊里只写 `explorer` 会读成同一个词的不同写法；
 * 加前缀让它看起来是一个具体角色（与派发参数里的 id 同源，大小写不敏感）。
 * 认不出的类型原样显示，不硬拼前缀：拼出来会是一个并不存在的角色名。
 */
internal fun subAgentLabel(type: String): String =
    SubAgentType.fromId(type)?.let { "code-" + it.id } ?: type.ifBlank { "subagent" }

/** 头部统计：按类型合并计数（首次派发的顺序），如 `code-explorer ×2、code-executor ×1`。 */
internal fun subAgentBreakdown(agents: List<SubAgentUi>): String {
    val counts = LinkedHashMap<String, Int>()
    agents.forEach { agent -> counts[agent.label] = (counts[agent.label] ?: 0) + 1 }
    return counts.entries.joinToString("、") { (label, count) -> "$label ×$count" }
}

/** 子代理在本轮的状态：还在跑、已交回结论、失败、没跑完就中断了、被闸门拦下根本没启动。 */
internal enum class SubAgentState { RUNNING, DONE, FAILED, INTERRUPTED, SKIPPED }

/** 子代理卡片里的一个胶囊：显示名、状态，以及它的会话 id（点击打开窗口用）。 */
internal class SubAgentUi(val id: String, val label: String, val state: SubAgentState)

/** 展开内容的高度上限：卡片常驻输入框上方，不能把消息区挤没。 */
internal val chatCardBodyMaxHeight = 200.dp

/**
 * 卡片外观参数：一种卡片形态就是一份取值，不再为每种卡写一个子类。
 *
 * 为什么不写成抽象类 + override：Compose 的复用单位是「函数 + slot」。圆角、底色、
 * 内边距、行高这些都是**配置**，用参数表达就够；真正随卡片变化的是数据与回调，
 * 那些留在各自函数的签名里。继承会把两者绑在一起，基类最后只能长成一堆可空字段，
 * 而且 `open @Composable` 是虚调用，编译器和重组都优化不了。
 *
 * @param corner 卡片圆角。
 * @param background 卡片底色；[Color.Transparent] 表示与正文同一层（对话流里的卡）。
 * @param headerMinHeight 头条最小高度，用来与相邻卡片对齐行高；0 表示不设下限。
 * @param headerHorizontalPadding 头条左右内边距。
 * @param headerVerticalPadding 头条上下内边距。
 * @param headerClip 头条点击区的圆角；0 表示不裁剪。
 * @param headerHoverBackground 悬停时是否给头条铺一层 hover 底色。
 * @param headerBorder 描边画在头条上而不是整张卡片上：工具卡、子代理改动清单的展开内容
 *   自成一块（带自己的底色），外框只属于那一行，这两种卡用这个变体。
 */
@Immutable
internal data class ChatCardStyle(
    val corner: Dp = 6.dp,
    val background: Color = Color.Transparent,
    val headerMinHeight: Dp = 0.dp,
    val headerHorizontalPadding: Dp = 8.dp,
    val headerVerticalPadding: Dp = 6.dp,
    val headerClip: Dp = 0.dp,
    val headerHoverBackground: Boolean = false,
    val headerBorder: Boolean = false,
)

/** 对话流里的卡（工具卡 / 提问卡 / 文件卡）：6dp 圆角 + 描边，不铺底色，与正文同属一层。 */
internal val messageCardStyle = ChatCardStyle()

/** 提问卡：与相邻摘要卡对齐 28dp 行高，悬停时整行提亮。 */
internal val askUserCardStyle = messageCardStyle.copy(
    headerMinHeight = summaryRowHeight,
    headerVerticalPadding = 5.dp,
    headerHoverBackground = true,
)

/** 思考块：外框由 [ChatCardSurface] 画（包住展开后的正文），头条只染悬停底色。 */
internal val messageHoverCardStyle = messageCardStyle.copy(
    headerVerticalPadding = 5.dp,
    headerHoverBackground = true,
)

/**
 * 工具卡 / 子代理改动清单：外框只属于头条那一行，展开内容自成一块。
 *
 * 展开后的内容有自己的底色与圆角（`cardBackground`），若外框仍包住整块，
 * 看起来会像「框里又套了一个框」；这两种卡沿用「行即卡片」的形态。
 */
internal val messageRowCardStyle = messageHoverCardStyle.copy(
    headerClip = 6.dp,
    headerBorder = true,
)

/** 输入框上方的汇总卡：10dp 圆角、对话底色，头条点击区自带 6dp 圆角。 */
internal val composerCardStyle = ChatCardStyle(
    corner = 10.dp,
    background = panelBackground,
    headerHorizontalPadding = 4.dp,
    headerVerticalPadding = 2.dp,
    headerClip = 6.dp,
)

/**
 * 卡片外壳：圆角、底色、描边三种卡共用一份。
 *
 * 宽度由调用方的 `modifier` 决定：对话流里的卡跟着消息列，输入框上方的卡自己限宽。
 * 外壳不关心这个上下文差异，也就不需要为两种场景各留一个子类。
 */
@Composable
internal fun ChatCardSurface(
    style: ChatCardStyle,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(style.corner)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(style.background)
            .border(1.dp, borderColor, shape),
        content = content,
    )
}

/**
 * 卡片头条：「图标 + 标题 + 徽标 + 尾部摘要」一行，整行可点，折叠箭头由这里补。
 *
 * @param interaction 悬停来源；null 表示这张卡不关心悬停（输入框上方的卡）。
 * @param hovered [interaction] 的当前状态；[ChatCardStyle.headerHoverBackground] 为真时铺底色。
 * @param onClick 整行点击；null 表示不可折叠。
 * @param enabled 点击是否生效（提问卡答完之前不能收起）。
 * @param expanded 非 null 时在行尾补箭头；null 表示不画（提问卡待答时）。
 * @param content 图标、标题、徽标与尾部摘要。
 */
@Composable
internal fun ChatCardHeader(
    style: ChatCardStyle,
    modifier: Modifier = Modifier,
    interaction: MutableInteractionSource? = null,
    hovered: Boolean = false,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    expanded: Boolean? = null,
    content: @Composable RowScope.() -> Unit,
) {
    // 裁剪先于底色与描边：hover 底色与 1dp 描边要跟着圆角走，否则四角会露出直角。
    val shape = RoundedCornerShape(style.headerClip)
    Row(
        modifier
            .then(if (style.headerMinHeight > 0.dp) Modifier.heightIn(min = style.headerMinHeight) else Modifier)
            .then(if (style.headerClip > 0.dp) Modifier.clip(shape) else Modifier)
            .then(if (style.headerHoverBackground && hovered) Modifier.background(rowHoverColor) else Modifier)
            .then(if (style.headerBorder) Modifier.border(1.dp, borderColor, shape) else Modifier)
            .then(if (interaction == null) Modifier else Modifier.hoverable(interaction))
            .then(if (onClick == null) Modifier else Modifier.clickable(enabled = enabled, onClick = onClick))
            .padding(
                horizontal = style.headerHorizontalPadding,
                vertical = style.headerVerticalPadding,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
        if (expanded != null) {
            Spacer(Modifier.width(4.dp))
            FoldChevron(expanded)
        }
    }
}

/**
 * 输入框上方那一排汇总卡片共用的外壳（[ChatCardSurface] + [ChatCardHeader] 的组合）。
 *
 * 四张卡（任务进度 / 子代理 / 本轮变更 / 排队消息）原本各写一遍同样的二十来行：
 * 外形、头条、右侧动作区、展开内容限高滚动。这些都收在这里，改一次四处生效。
 *
 * 边界：只抽象「壳」。头条里的文案与取舍（比如待确认时报「共几项」而不是「0/N」）、
 * 展开后的行、右侧按钮的可用条件，差异远大于共性，仍留在各自的卡片函数里。
 *
 * @param expanded 当前是否展开；折叠状态由调用方保管（挂在提问上或 remember）。
 * @param onToggle 点击头条。整个头条是一次点击区域，除右侧 [actions] 外都算。
 * @param bodyMaxHeight 展开内容超过这个高度就滚动；传 null 表示不限高（内容本身就是一行胶囊）。
 * @param bodyBottomPadding 展开内容的下内边距：胶囊行比列表行留得多一点。
 * @param notice 头条与展开内容之间常显的一行说明（如「模型正在等待你的回答」）。
 * @param actions 右侧动作区：不参与折叠，始终可见。
 * @param header 头条内容（图标、标题、徽标、尾部摘要）；折叠箭头由外壳补在最后。
 * @param body 展开后的内容：内边距与滚动由外壳负责，这里只摆内容。
 */
@Composable
internal fun ChatCardFrame(
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    bodyMaxHeight: Dp? = chatCardBodyMaxHeight,
    bodyBottomPadding: Dp = 4.dp,
    notice: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    header: @Composable RowScope.() -> Unit,
    body: @Composable ColumnScope.() -> Unit,
) {
    // 宽度交给外层 Column 统一收敛：与消息列同宽，卡片看起来是正文的一部分而不是另一层浮层。
    ChatCardSurface(composerCardStyle, modifier.widthIn(max = chatContentMaxWidth).padding(bottom = 6.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 占满按钮以外的宽度，收起时靠右侧箭头对齐。
            ChatCardHeader(
                style = composerCardStyle,
                modifier = Modifier.weight(1f),
                onClick = onToggle,
                expanded = expanded,
                content = header,
            )
            actions()
        }
        if (notice != null) {
            BasicText(
                text = notice,
                style = TextStyle(fontSize = 11.sp, color = textMuted),
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 4.dp),
            )
        }
        if (expanded) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (bodyMaxHeight == null) {
                            Modifier
                        } else {
                            Modifier.heightIn(max = bodyMaxHeight).verticalScroll(rememberScrollState())
                        },
                    )
                    .padding(start = 4.dp, end = 4.dp, bottom = bodyBottomPadding),
                content = { body() },
            )
        }
    }
}

/**
 * 本轮消息流里是否贴着一张计划卡（见 [keepPlanCards]）。
 *
 * 只在「确认阶段」用它让位：清单已经摊在对话里，输入框上方不必再并排一份。
 * 用户回答之后计划卡仍留在同一轮里（回答不算新一轮），那时进度要回到输入框上方，
 * 所以不能拿它当「整轮隐藏进度卡」的判据。
 */
private fun roundHasPlanCard(session: UiSession): Boolean {
    val items = session.items
    val start = currentRoundStart(items)
    return planCardIndexes(items).any { it > start }
}

/**
 * 闸门报出 PENDING 时，把本轮这份计划标成「已提交确认」。
 *
 * 上一份计划可能还有没勾完的条目，[planCardIndexes] 会把本轮的 `todo_write`
 * 当成它的进度更新滤掉——提问卡前面就没有计划卡，输入框上方倒先冒出任务进度。
 * 这个标记只由审批事件写入，正好把「重新确认的新计划」与「同一份计划的推进」分开；
 * Craft 用模型那次 `todo_write` 的卡，plan 模式没有那次调用，就从编排器正文补一张。
 */
internal fun markPlanForApproval(session: UiSession, round: Int, rewritten: Boolean = false) {
    val items = session.items
    val start = currentRoundStart(items)
    if (start < 0) return
    val current = (start + 1 until items.size)
        .mapNotNull { items[it] as? UiItem.Tool }
        .lastOrNull { it.name == TODO_WRITE_TOOL && it.ok != false && todoItemsOf(it).isNotEmpty() }
        ?: planCardOf(session.planItems, round)?.also { items += it }
        ?: return
    current.planAwaitingApproval = true
    // 是否「重写版」由闸门在事件里给出（正文与用户确认过的那份不同），界面不自己猜：
    // 只有一条判据，卡头的「已重写」与确认卡的问法才不会互相矛盾。
    current.planRewritten = rewritten
}

/**
 * 输入框上方的任务进度卡片（只服务当前轮）。
 *
 * 报的是「这一轮推到哪了」：完成总数 + 当前这一项 + 每项状态符，展开看逐条进度。
 * 计划原文在消息流里那张只读计划卡上（见 [MessagePlanCard]）；这里只负责「做到哪了」，
 * 并且要等用户回答确认之后才出现。
 * 计划要等用户确认后才算数：确认那条消息开启新的一轮，计划跟着它转过来（见 [roundPlan]）。
 * 计划收尾后这张卡并入消息流（见 `buildRenderUnits` 的归档分支），不再挂在输入框上方。
 */
@Composable
internal fun TodoProgressCard(model: ChatModel) {
    val session = model.activeSession
    val plan = currentRoundPlan(session)
    if (plan.isEmpty()) return
    // 计划已收尾、这一轮也真的结束了：归档卡已经接走进度。
    // 只是停下来提问时这一轮还没完（用户回答后还要继续），卡要留在输入框上方。
    if (plan.allSettled() && roundFinished(session)) return
    // 还有一张没回答的提问：用户要先做选择，进度卡这会儿只是噪声。
    // 兜底判据会把「未答的 ask_user」误报成「计划待确认」，尤其在执行中途的续做提问上。
    if (roundHasOpenQuestion(session)) return
    // 计划还没被确认：不报进度（一行「0/N」会让人以为已经开工），标题标明待确认，
    // 并默认展开——不然用户只能盲确认。plan 模式的确认信号是审批状态本身（没有 ask_user）；
    // 两种模式走到这里，都只会是「计划在执行中被改大、要重新确认」这类没有计划卡可看的情形。
    val pending = awaitingApproval(session)
    val asking = pending && (roundHasOpenQuestion(session) || session.planItems.isNotBlank())
    // 计划已经提交、提问卡还没上屏的这一小段：先别把「任务进度 / 计划待确认」摆出来，
    // 免得用户还没看到要确认什么，就先看到一张进度卡。
    if (pending && !asking) return
    // 确认阶段、本轮的计划卡已经摊在对话里：输入框上方不再并排一份。
    // 注意只在「还等着确认」时让位——用户回答之后计划卡仍在同一轮里（回答不算新一轮），
    // 那时进度要回到输入框上方，不能因为这张卡还挂着就一直躲着。
    if (asking && roundHasPlanCard(session)) return
    val done = plan.doneCount()
    // 折叠行尾部的「现在做到哪」：第一个还没落定的条目（先看进行中的那个）。
    // 不展开就看得出还在干哪一件；收尾时这一格按有无取消项报「全部完成 / 已取消」。
    // 条目正文里的 `**标题**` 只在这一行去标记：它是单行预览，不做富文本，星号留着只是噪声。
    val current = plan.firstOrNull { !it.state.settled() }?.text?.replace("**", "")
    // 展开态挂在提问上：切会话或消息流重建后仍是用户刚才的选择；
    // 没动过就按默认收起——进度卡片先占一行，要看逐条再点开。
    // 真有提问时反过来：默认展开，不然这张卡就等于没出现。
    val owner = roundOwner(session.items)
    val expanded = owner?.todosExpanded ?: asking
    ChatCardFrame(
        expanded = expanded,
        onToggle = { owner?.todosExpanded = !expanded },
        header = {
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
                    text = "· ${current ?: plan.finishedLabel()}",
                    style = TextStyle(fontSize = 12.sp, color = textMuted),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        },
    ) {
        plan.forEach { TodoProgressRow(it) }
    }
}

/**
 * 计划卡里的一行：序号 + 文本，只读。
 *
 * 计划卡记的是「当时定下的那几步」，不随执行推进变化，所以这里不画 ✓ / ▸ 状态符
 * （那是输入框上方 [TodoProgressRow] 的事），只用有序列表的序号标明先后。
 */
@Composable
internal fun TodoRow(index: Int, text: String) {
    Row(
        Modifier
            .fillMaxWidth()
            // 行距与变更卡片一致：靠 4dp 上下内边距拉开，不再额外叠 Spacer。
            .padding(horizontal = 6.dp, vertical = 4.dp),
        // 条目文本经常折行：序号对齐首行，不跟着整行居中。
        verticalAlignment = Alignment.Top,
    ) {
        BasicText(
            text = index.toString(),
            style = TextStyle(
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = textMuted,
            ),
            modifier = Modifier.widthIn(min = 16.dp).padding(top = 1.dp),
        )
        Spacer(Modifier.width(4.dp))
        BasicText(
            text = planItemText(text),
            style = TextStyle(
                fontSize = 12.sp,
                color = textPrimary,
                lineHeight = 17.sp,
            ),
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * 消息流里的计划卡：计划写出来时贴一张，之后不再更新。
 *
 * 两种模式共用这一张：Craft 是模型调 `todo_write`，Plan 是编排器下发计划后补出的同形条目
 * （见 [planCardOf]）。[keepPlanCards] 只留计划周期里的第一张，后续每次进度更新都是新的
 * 调用记录，不会改写这张卡——它是「用户据以确认的那份清单」，只读。
 * 实时进度由输入框上方的 [TodoProgressCard] 承担，计划收尾后并入消息流的归档卡。
 * 执行中途重写的版本（[UiItem.Tool.planRewritten]）会在卡头标出「已重写」：
 * 它是一份新计划、要重新确认，不是上一张卡的重复渲染。
 * 默认展开——用户此刻要读的就是它（Craft 随后会弹 ask_user，Plan 的下一条消息就是确认）；
 * 确认之后由 `collapseRoundPlans` / `collapseApprovedPlans` 收起，点这一行仍可回看。
 */
@Composable
internal fun MessagePlanCard(item: UiItem.Tool) {
    val plan = todoItemsOf(item)
    if (plan.isEmpty()) return
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val expanded = item.planExpanded ?: true
    ChatCardSurface(messageCardStyle) {
        ChatCardHeader(
            style = messageHoverCardStyle,
            modifier = Modifier.fillMaxWidth(),
            interaction = interaction,
            hovered = hovered,
            onClick = { item.planExpanded = !expanded },
            expanded = expanded,
        ) {
            ToolIcon(TODO_WRITE_TOOL)
            Spacer(Modifier.width(6.dp))
            BasicText(
                text = "计划",
                style = TextStyle(fontSize = 12.sp, color = textPrimary),
            )
            // 执行中途重写的版本：明确标出来，否则一眼看去像同一份计划被贴了两遍。
            if (item.planRewritten) {
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(accentColor.copy(alpha = 0.12f))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    BasicText(
                        text = "已重写",
                        style = TextStyle(fontSize = 10.sp, color = accentColor),
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            BasicText(
                text = "${plan.size} 项",
                style = TextStyle(fontSize = 12.sp, color = textMuted),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (expanded) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 8.dp, bottom = 6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(cardBackground)
                    // 步骤多时限制高度并滚动：计划卡只是这一轮的开场白，不能把对话挤没。
                    .heightIn(max = 240.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            ) {
                plan.forEachIndexed { index, step -> TodoRow(index + 1, step.text) }
            }
        }
    }
}

/**
 * 计划条目正文 → 带样式的文本：`**标题**` 渲染成加粗，其余原样。
 *
 * plan 模式的条目形如 `**标题**：具体描述`，而计划卡用 BasicText 铺纯文本，
 * 原样丢进去会让用户看到一对星号。只认成对的 `**`，落单的星号照常显示：
 * 描述里的通配符（形如星号加斜杠）不该被当成标记吃掉。
 */
internal fun planItemText(raw: String): AnnotatedString = buildAnnotatedString {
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
internal fun TodoProgressRow(step: TodoWriteTool.Item) {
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
 * 输入框上方的子代理卡片（仅服务当前轮、且只在这一轮还在生成时）。
 *
 * 子代理跑在自己的上下文里，读过什么、改了什么都不会展开在主对话里，
 * 用户只能从这张卡片看出「这一轮派了哪几类、各几个、谁还在跑」。
 * 与计划 / 变更两张卡片同一口径：生成中常驻（子代理交回结论后仍留着，只是图标换成对勾）；
 * 会话一结束就并入消息流里的归档卡（见 `buildRenderUnits`），不再挂在输入框上方。
 */
@Composable
internal fun SubAgentSummaryCard(model: ChatModel) {
    val session = model.activeSession
    val agents = currentRoundSubAgents(session)
    if (agents.isEmpty()) return
    // 这一轮已经收尾：汇总卡并入消息流（见 buildRenderUnits），输入框上方不再重复。
    // 只是停下来提问不算收尾——回答之后还会接着跑，卡片要留着。
    if (roundFinished(session)) return
    val running = agents.count { it.state == SubAgentState.RUNNING }
    val skipped = agents.count { it.state == SubAgentState.SKIPPED }
    // 默认展开：胶囊本来就只有一两行，默认收起会让用户多一次点击才看到谁在跑。
    val owner = roundOwner(session.items)
    val expanded = owner?.subAgentsExpanded ?: true
    ChatCardFrame(
        expanded = expanded,
        onToggle = { owner?.subAgentsExpanded = !expanded },
        // 内容就是一行胶囊，不会撑高，不需要限高滚动。
        bodyMaxHeight = null,
        bodyBottomPadding = 6.dp,
        header = {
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
                    text = when {
                        running > 0 -> "$running 个运行中"
                        skipped > 0 -> "$skipped 个未执行"
                        else -> "全部结束"
                    },
                    style = TextStyle(fontSize = 11.sp, color = textMuted),
                    maxLines = 1,
                )
            }
        },
    ) {
        WrapRow(Modifier.fillMaxWidth()) {
            agents.forEach { SubAgentPill(it, model.project) }
        }
    }
}

/** 胶囊：子代理类型 + 状态图标。运行中转圈，结束后换成对勾 / 叉。点一下打开它的会话窗口。 */
@Composable
internal fun SubAgentPill(agent: SubAgentUi, project: Project) {
    val shape = RoundedCornerShape(percent = 50)
    // 没有会话 id（旧会话或中断的派发）就不挂点击；被闸门拦下的派发也没建过会话，同理。
    val openable = agent.id.isNotBlank() && agent.state != SubAgentState.SKIPPED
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
            // 被闸门拦下：子代理根本没启动，写明「未执行」而不是画成失败的红叉。
            SubAgentState.SKIPPED -> BasicText(
                text = "未执行",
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
internal fun WrapRow(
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
internal fun QueuedMessageCard(model: ChatModel) {
    val session = model.activeSession
    val queue = session.queue
    if (queue.isEmpty()) return
    // 默认展开：这张卡存在的理由就是那三个按钮，收起态没有意义。
    // 但排队多了会挤占消息区，收起后只留头条，行数由用户自己控。
    var expanded by remember(session.id) { mutableStateOf(true) }
    ChatCardFrame(
        expanded = expanded,
        onToggle = { expanded = !expanded },
        // 比另外两张矮一点：排队行只有一行高，180dp 已经能放下五六条。
        bodyMaxHeight = 180.dp,
        // 暂停时说明一句，否则看起来就像卡住了：要么模型在等回答，要么是用户按了停止。
        notice = when {
            session.pausedForAnswer -> "模型正在等待你的回答，回答后这些消息会按顺序发出"
            session.queuePausedByStop -> "已停止生成，这些消息已保留；点「插队」可继续发送"
            else -> null
        },
        header = {
            BasicText(
                text = "排队消息 · ${queue.size} 条",
                style = TextStyle(fontSize = 12.sp, color = textPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        },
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
                    queuePaused = session.queuePausedByStop,
                    onPromote = { model.promoteQueued(index) },
                    onStopAndPromote = { model.stopAndPromoteQueued(index) },
                    onRemove = { model.removeQueued(index) },
                )
            }
        }
    }
}

/** 排队卡片的一行：序号 + 单行预览 + 图片张数；三个动作只在鼠标移到这一行时才出现。 */
@Composable
internal fun QueuedMessageRow(
    index: Int,
    turn: QueuedTurn,
    generating: Boolean,
    pausedForAnswer: Boolean,
    queuePaused: Boolean,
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
            // 队首已经是下一条要跑的，「插队」对它无事可做；但暂停时例外——
            // 点队首等于「不回答这张卡片（或停止后继续），先跑这条」，是让队列重新动起来的手动入口。
            SummaryActionButton(
                label = "插队",
                background = null,
                contentColor = textPrimary,
                enabled = index > 0 || pausedForAnswer || queuePaused,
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
 * 输入框上方的文件变更汇总卡片（仅服务当前轮、且只在这一轮还在生成时）。
 *
 * 当前轮的工具调用产生过写文件操作（write_file / apply_edit / apply_patch）时，
 * 就把本轮涉及的文件汇总到这里：可以整体保留、整体撤销，也可以逐个文件确认或还原。
 * 保留/撤销只改变行内结论，卡片不会跟着消失。没有改过文件时整张卡片不渲染，不占位。
 * 会话一结束，这张卡连同保留/撤销一起并入消息流里的归档卡（见 `buildRenderUnits`）。
 */
@Composable
internal fun FileChangeSummaryCard(model: ChatModel) {
    val session = model.activeSession
    // 数据源是「本轮工具记录过的变更」而不是待确认列表：保留/撤销会清空后者，
    // 卡片却要常驻整轮（与任务进度同一口径），不能跟着一起消失。
    val changes = currentRoundChanges(session)
    if (changes.isEmpty()) return
    // 这一轮已经收尾：卡片连同保留/撤销一起并入消息流里的归档卡（见 buildRenderUnits），
    // 输入框上方不再重复一份。只是停下来提问不算收尾。
    if (roundFinished(session)) return
    val waiting = session.pendingChanges.mapTo(HashSet()) { it.absolutePath }
    // 折叠行为与任务进度卡片同构：生成后默认收起，用户点过之后记在提问上。
    // 收起不影响处理——「保留 / 撤销」在头条上，不必先展开文件清单。
    val owner = roundOwner(session.items)
    val expanded = owner?.changesExpanded ?: false
    ChatCardFrame(
        expanded = expanded,
        onToggle = { owner?.changesExpanded = !expanded },
        header = {
            BasicText(
                text = "本轮变更 · ${changes.size} 个文件",
                style = TextStyle(fontSize = 12.sp, color = textPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        },
        // 右侧按钮不参与折叠：窗口被拖窄时先压缩标签，保证三个操作按钮完整可见。
        actions = {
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
        },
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

/**
 * 汇总卡片里的一行：工具图标 + 文件名 + 相对路径 + 增删行数（悬停换成确认/还原）+ 查看变更。
 *
 * @param pending 还在等确认；只有它才给「确认 / 还原」，处理过的文件只显示结论。
 * @param kept 处理结论：true 保留、false 撤销、null 未知（历史恢复或尚未处理）。
 */
@Composable
internal fun FileChangeSummaryRow(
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
internal fun SummaryActionButton(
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

