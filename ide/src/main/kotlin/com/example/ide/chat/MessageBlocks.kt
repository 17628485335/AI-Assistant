@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.example.ide.chat

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ide.tools.TodoWriteTool
import com.intellij.openapi.project.Project
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import org.jetbrains.jewel.markdown.rendering.MarkdownBlockRenderer
import org.jetbrains.jewel.markdown.rendering.MarkdownStyling
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.CompositionLocalProvider
import org.jetbrains.jewel.markdown.Markdown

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

    /**
     * 一轮结束时归档的子代理：默认折叠成一行，展开后看当时派了哪几类、各自结果。
     *
     * 与 [RoundChanges] 同一时机（下一轮开启时归档）：当前轮由输入框上方的卡片负责。
     */
    class RoundSubAgents(
        val owner: UiItem.User,
        val agents: List<SubAgentUi>,
        private val anchor: UiItem,
    ) : RenderUnit {
        override val lastItem: UiItem get() = anchor
        override val key: Any get() = RoundSubAgentsKey(owner)
    }

    /**
     * 一轮结束时归档的任务进度：默认折叠成一行（完成 N/M），展开后逐条回看。
     *
     * 计划原文留在该轮的计划卡上，这里只记「当时推到哪一步」——所以一步都没推进
     * 的轮次不产出这个单元（见 [buildRenderUnits]，判据是 `started()`）。
     */
    class RoundProgress(
        val owner: UiItem.User,
        val plan: List<TodoWriteTool.Item>,
        private val anchor: UiItem,
    ) : RenderUnit {
        override val lastItem: UiItem get() = anchor
        override val key: Any get() = RoundProgressKey(owner)
    }

    /** Process 的 key 包装：同一轮的提问气泡是 Single、key 为这条 User，两者必须能区分。 */
    private data class ProcessKey(val owner: UiItem.User)

    /** RoundChanges 的 key 包装：同一轮的提问气泡与 Process 也以归属提问为身份，必须能区分。 */
    private data class RoundChangesKey(val owner: UiItem.User)

    /** 同上的归档单元 key：类型不同即可，一轮最多各一条。 */
    private data class RoundSubAgentsKey(val owner: UiItem.User)

    private data class RoundProgressKey(val owner: UiItem.User)
}

/**
 * 把条目流切成「提问 / 过程折叠组 / 最终回复」三类单元。
 *
 * 判定边界：一条用户提问之后、下一条提问之前为一轮；轮内 isFinal 的助手正文是最终回复，
 * 保持可见，其余（思考、过程说明、工具调用、步骤提示）全部进同一个组，不拆成多块。
 * streaming 为 true 时最后一轮不折叠——生成过程中必须实时可见。
 *
 * 一轮 = 用户发一次请求到模型给出最终回复：ask_user 的回答同样是一轮的开头，
 * 因此它和普通提问一样夺走归属，上一段的变更/子代理/进度也随之归档。
 * 计划卡只在写出来的那一轮露一次面（见 [keepPlanCards]），之后的实时进度
 * 由输入框上方的待办卡承担；轮次结束后进度归档成一张折叠卡。
 *
 * @param archiveSource 归档采集用的完整条目流（未经 [keepPlanCards] 过滤）。进度归档必须
 *   看到那些被滤掉的进度更新，只靠 [items] 只能拿到「刚写出来」的那一份。
 */
internal fun buildRenderUnits(
    items: List<UiItem>,
    streaming: Boolean,
    archiveSource: List<UiItem> = items,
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
        // 计划卡同理：它是「要用户确认的那份清单」，折进过程组就等于让用户盲确认。
        // 只有 [keepPlanCards] 留下的那几张会走到这里，每轮最多一张。
        fun escapesFold(item: UiItem): Boolean =
            item.isFinalAnswer() ||
                (item is UiItem.Tool && (item.name == "ask_user" || item.commandApproval != null)) ||
                (item is UiItem.Tool && item.name == TODO_WRITE_TOOL)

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
        // 已结束的轮次把「子代理 / 变更 / 进度」归档成折叠块，按输入框上方的卡片顺序排列：
        // 保留/撤销不影响归档结果；最后一段（当前轮）不归档，交给输入框上方的卡片。
        // 数据从 archiveSource 里按归属提问切出完整一轮：显示用的 buffer 已经被
        // [keepPlanCards] 滤掉了进度更新，只看它会把「做到哪一步」归档成「刚写出来」。
        // 子代理的改动不进来：它在自己的卡片里单独回看，混进来会被当成「本轮变更」。
        if (roundOver && user != null) {
            val roundItems = roundItemsOf(user, archiveSource)
            val archived = ArrayList<FileChangeUi>()
            roundItems.filterIsInstance<UiItem.Tool>()
                .filter { it.name != SUBAGENT_TOOL }
                .forEach { mergeChanges(archived, it.changes) }
            val agents = archivedSubAgentsOf(roundItems)
            val plan = archivedPlanOf(roundItems)
            val anchor = buffer.last()
            if (agents.isNotEmpty()) {
                result += RenderUnit.RoundSubAgents(user, agents, anchor)
            }
            if (archived.isNotEmpty()) {
                result += RenderUnit.RoundChanges(user, archived, anchor)
            }
            // 一步都没推进的轮次不归档：清单本身就在该轮的计划卡上，再贴一行
            // 「任务进度 · 0/N · <第一条>」只是把同一份清单说第二遍。模型写完计划
            // 就弹确认的那一轮最容易踩到——计划写完、用户还没答，进度自然是 0/N。
            if (plan.started()) {
                result += RenderUnit.RoundProgress(user, plan, anchor)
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

/**
 * 归属 [owner] 的这一轮在完整条目流里的全部条目（不含提问本身）。
 *
 * 与 [buildRenderUnits] 里的分段同一口径：下一条用户提问就是这一轮的终点。
 * 找不到归属（历史数据与显示列表不同源）时返回空表，归档卡索性不出现。
 */
private fun roundItemsOf(owner: UiItem.User, source: List<UiItem>): List<UiItem> {
    val start = source.indexOfFirst { it === owner }
    if (start < 0) return emptyList()
    val end = (start + 1 until source.size).firstOrNull { source[it] is UiItem.User } ?: source.size
    return source.subList(start + 1, end).toList()
}

internal fun UiItem.isFinalAnswer(): Boolean = this is UiItem.Assistant && isFinal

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
internal fun processSummary(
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
internal fun ItemContent(
    item: UiItem,
    previous: UiItem?,
    project: Project,
    styling: MarkdownStyling,
    renderer: MarkdownBlockRenderer,
    askUser: AskUserActions,
    approvals: CommandApprovalActions,
    /** 同一条消息流里的下一条：判断这段回答后面是否还有一张收尾的提问卡。 */
    next: UiItem? = null,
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
    val isApprovalCard = item is UiItem.Tool && item.commandApproval != null
    // 每轮第一项前显示轮次标题；最终返回不参与分块，避免出现多余的轮次标题。
    // 两张交互卡都独占一次工具调用，标题已并入上方摘要，不再各自冒出一行「第 N 轮」。
    val showRoundHeader = !isFinalAnswer && !isAskUserCard && !isApprovalCard && round > 0 && round != previousRound
    // 每个条目是一个独立的选区容器：正文、思考、工具入参/输出都能直接拖选复制，
    // 跨条目不做选区（LazyColumn 里的离屏条目会被回收，跨条目选区无法保持）。
    SelectionContainer {
        // 用一个 Column 包住「轮次标题 + 分隔线 + 阶段小标题 + 内容」，保证纵向堆叠可控。
        // 左侧补 8dp：折叠组摘要行是「边框 + 8dp 内边距」的卡片，正文如果从 0 开始，
        // 文字就会比同一轮里折叠行的文字左出一截，看起来像「正文没有缩进」。
        // 提问卡与计划卡例外：它们和总览、变更这些汇总卡片一样顶到消息列两端，
        // 不跟着摘要行缩 8dp，否则同一列卡片会有一张窄出一截（两张卡还常常前后相邻）。
        val flushToEdges = item is UiItem.Tool &&
            (item.name == "ask_user" || item.name == TODO_WRITE_TOOL || item.commandApproval != null)
        // 回答以提问卡收尾：卡片是这段话的延续（模型先讲完、再停下来问），
        // 复制/用量那行操作区跟着卡片一起下移，中间不再夹一排按钮（见 AnswerMetaRow）。
        val answerBeforeAsk = (previous as? UiItem.Assistant)
            ?.takeIf { it.isFinal && item is UiItem.Tool && item.name == "ask_user" }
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
                is UiItem.Assistant -> AssistantBlock(
                    item,
                    project,
                    styling,
                    renderer,
                    // 后面紧跟提问卡时，操作行交给那张卡画在它自己下面。
                    showMeta = !(item.isFinal && next.isAskUserCard()),
                )
                is UiItem.Thinking -> ThinkingBlock(item)
                is UiItem.Tool -> {
                    ToolBlock(item, project, askUser, approvals)
                    if (answerBeforeAsk != null) {
                        Spacer(Modifier.height(6.dp))
                        // 缩进 8dp：这行属于正文，与正文左侧对齐，而不是与顶到边的卡片对齐。
                        AnswerMetaRow(answerBeforeAsk, Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }
}

/** 这一条是不是提问卡（ask_user）。 */
private fun UiItem?.isAskUserCard(): Boolean = this is UiItem.Tool && name == "ask_user"

/**
 * 过程折叠块：默认只显示一行摘要，点击整行展开/收起。
 *
 * 展开后内部逐条走 ItemContent，因此轮次标题、阶段分隔线、工具卡片、
 * 复制按钮、diff 卡片全部保持原样，只是被收在同一个容器里。
 */
@Composable
internal fun ProcessGroupBlock(
    unit: RenderUnit.Process,
    previous: UiItem?,
    project: Project,
    styling: MarkdownStyling,
    renderer: MarkdownBlockRenderer,
    askUser: AskUserActions,
    approvals: CommandApprovalActions,
    onToggle: () -> Unit,
) {
    val expanded = unit.owner.processExpanded
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Column(Modifier.fillMaxWidth()) {
        ChatCardHeader(
            // 与摘要卡同一行高：这一行和工具卡、思考块排在一起时要上下对齐。
            style = messageRowCardStyle.copy(headerMinHeight = summaryRowHeight),
            modifier = Modifier.fillMaxWidth(),
            interaction = interaction,
            hovered = hovered,
            onClick = onToggle,
            expanded = expanded,
        ) {
            BasicText(
                text = unit.summary,
                style = TextStyle(fontSize = 12.sp, color = textMuted),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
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
                    approvals,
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
internal fun RoundChangeBlock(
    unit: RenderUnit.RoundChanges,
    project: Project,
    onToggle: (Boolean) -> Unit,
) {
    val expanded = unit.owner.roundChangesExpanded
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Column(Modifier.fillMaxWidth()) {
        ChatCardHeader(
            style = messageRowCardStyle,
            modifier = Modifier.fillMaxWidth(),
            interaction = interaction,
            hovered = hovered,
            onClick = { onToggle(!expanded) },
            expanded = expanded,
        ) {
            BasicText(
                text = "本轮变更 · ${unit.changes.size} 个文件",
                style = TextStyle(fontSize = 12.sp, color = textMuted),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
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
 * 一轮结束后归档的子代理：默认折叠成一行，点开看当时派了哪几类、各自结果。
 *
 * 与 [RoundChangeBlock] 同一形态：只用于回看，胶囊仍可点开各自的会话窗口。
 * 展开状态挂在提问上，离屏回收后依然能保持。
 */
@Composable
internal fun RoundSubAgentsBlock(
    unit: RenderUnit.RoundSubAgents,
    project: Project,
    onToggle: (Boolean) -> Unit,
) {
    val expanded = unit.owner.roundSubAgentsExpanded
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Column(Modifier.fillMaxWidth()) {
        ChatCardHeader(
            style = messageRowCardStyle,
            modifier = Modifier.fillMaxWidth(),
            interaction = interaction,
            hovered = hovered,
            onClick = { onToggle(!expanded) },
            expanded = expanded,
        ) {
            BasicText(
                text = "子代理 · " + subAgentBreakdown(unit.agents),
                style = TextStyle(fontSize = 12.sp, color = textMuted),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (expanded) {
            Spacer(Modifier.height(4.dp))
            WrapRow(Modifier.fillMaxWidth()) {
                unit.agents.forEach { SubAgentPill(it, project) }
            }
        }
    }
}

/**
 * 一轮结束后归档的任务进度：默认折叠成一行（完成 N/M），点开逐条回看当时的进度。
 *
 * 计划原文在该轮的计划卡上，这里只回答「当时做到哪一步」；
 * 与输入框上方那张实时进度卡同源（最后一次 `todo_write`），区别只是不再更新。
 * 一步都没推进的轮次不会出现这个块：那一行 0/N 与计划卡说的是同一件事。
 */
@Composable
internal fun RoundProgressBlock(
    unit: RenderUnit.RoundProgress,
    onToggle: (Boolean) -> Unit,
) {
    val expanded = unit.owner.roundProgressExpanded
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val done = unit.plan.count { it.state.settled() }
    // 折叠行尾部报「当时停在哪」：第一条还没落定的；全部落定就是「全部完成」。
    val current = unit.plan.firstOrNull { !it.state.settled() }?.text?.replace("**", "")
    Column(Modifier.fillMaxWidth()) {
        ChatCardHeader(
            style = messageRowCardStyle,
            modifier = Modifier.fillMaxWidth(),
            interaction = interaction,
            hovered = hovered,
            onClick = { onToggle(!expanded) },
            expanded = expanded,
        ) {
            BasicText(
                text = "任务进度 · $done/${unit.plan.size}",
                style = TextStyle(fontSize = 12.sp, color = textMuted),
                maxLines = 1,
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
        if (expanded) {
            Spacer(Modifier.height(4.dp))
            // 条目最多 20 条：限高滚动，展开后不会把后面的对话挤下去。
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 200.dp)
                    .verticalScroll(remember { ScrollState(0) }),
            ) {
                unit.plan.forEach { TodoProgressRow(it) }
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
internal fun RoundChangeRow(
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
internal enum class ReplyStage { Thinking, Process, Tool, Answer }

internal fun stageOf(item: UiItem): ReplyStage? = when (item) {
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
internal fun orderedItems(items: List<UiItem>): List<UiItem> {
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
 * 消息流里保留哪几张计划卡（`todo_write` 工具卡）。
 *
 * 两种模式都走这里：Craft 是模型真的调 `todo_write`，Plan 没有那次调用，
 * 由 [planCardOf] 按编排器事件补出同形条目（见 `planCardOf`）。
 *
 * 一份计划只在它**刚写出来**的那一轮露一次面：`todo_write` 每推进一步都会重发整份清单，
 * 全留下就是同一份计划反复叠出好几张。所以按「计划周期」取一轮里的第一张：
 * - 计划还没走完（上一份还有 `[ ]` / `[~]`）时，后续轮次的写入都只是它的进度更新，一张都不留；
 * - 计划全部勾完（或清空）即为收尾，下一个任务重新出一张。
 * 留下的那张会随进度就地更新（见 [UiItem.Tool.livePlanItems]），逐项状态在卡上就能看到；
 * 用户确认之后它自己收起（见 `collapseRoundPlans` / `collapseApprovedPlans`），
 * 输入框上方的 [TodoProgressCard] 仍是最紧凑的进度入口。
 *
 * 注意这里只影响渲染：`session.items` 原样保留，[currentRoundPlan] 等
 * 仍从条目里读计划，历史恢复也不受影响。
 */
internal fun keepPlanCards(items: List<UiItem>): List<UiItem> {
    if (items.none { it is UiItem.Tool && it.name == TODO_WRITE_TOOL }) return items
    val kept = planCardIndexes(items)
    return items.filterIndexed { index, item ->
        item !is UiItem.Tool || item.name != TODO_WRITE_TOOL || index in kept
    }
}

/**
 * [keepPlanCards] 保留的那几张计划卡在 [items] 里的下标。
 *
 * 纯函数、只看当前条目状态：工具还在跑（`ok == null`）时先按「计划已写出」算，
 * 执行失败（`ok == false`）则整条不计——同一轮里模型重试写出的那份仍会被当成第一张。
 */
internal fun planCardIndexes(items: List<UiItem>): Set<Int> {
    val kept = HashSet<Int>()
    // 上一份计划还没走完：后续轮次的 todo_write 只是它的进度更新。
    var openPlan = false
    var firstOfRound = -1
    var lastOfRound: List<TodoWriteTool.Item>? = null

    fun closeRound() {
        // 这一轮最后写下的那份已经全部落定（完成 / 取消）＝这份计划收尾，下一个任务重新出卡。
        val last = lastOfRound
        val finished = last != null && last.all {
            it.state == TodoWriteTool.State.DONE || it.state == TodoWriteTool.State.CANCELLED
        }
        if (finished) openPlan = false
        firstOfRound = -1
        lastOfRound = null
    }

    items.forEachIndexed { index, item ->
        when {
            item is UiItem.User -> closeRound()
            item is UiItem.Tool && item.name == TODO_WRITE_TOOL && item.ok != false -> {
                val plan = todoItemsOf(item)
                if (plan.isEmpty()) return@forEachIndexed
                if (firstOfRound < 0) {
                    firstOfRound = index
                    if (!openPlan) {
                        kept += index
                        openPlan = true
                    }
                }
                lastOfRound = plan
            }
        }
    }
    // 当前轮（流式中）也要收口：计划一步做完时不该在下一轮再出一张。
    closeRound()
    return kept
}

/** 阶段之间的细分隔线：比普通间距更明确，又不抢内容。 */
@Composable
internal fun StageDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(borderColor.copy(alpha = 0.55f)),
    )
}

@Composable
internal fun AssistantBlock(
    item: UiItem.Assistant,
    project: Project,
    styling: MarkdownStyling,
    renderer: MarkdownBlockRenderer,
    /** 是否在正文下面画操作行。回答后面紧跟提问卡时由卡片接手（见 [ItemContent]）。 */
    showMeta: Boolean = true,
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
            if (showMeta) {
                Spacer(Modifier.height(6.dp))
                AnswerMetaRow(item)
            }
        }
    }
}

/**
 * 最终回答底部的操作行：复制 / 星标 / 用量 / 耗时。
 *
 * 单独抽出来是因为它不总是贴着正文：回答后面紧跟提问卡（ask_user）时，
 * 这段回答是**连着卡片**看完的，操作行夹在中间会把「问」和「答」隔开，
 * 于是改由卡片画在它自己下面（见 [ItemContent]）。
 */
@Composable
internal fun AnswerMetaRow(item: UiItem.Assistant, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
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

/** 思考块：折叠态只露一行标题，展开后是模型的过程说明原文。 */
@Composable
internal fun ThinkingBlock(item: UiItem.Thinking) {
    // 标题行的几何必须和工具卡逐项对齐：12sp 文字 + 8/5 内边距 + 6dp 圆角。
    // hover 只能染标题行、不能染正文：之前挂在外层 Column 上，展开后整块发灰，
    // 而工具卡只有首行亮，同一屏里两张卡的高亮条高度和范围都对不上。
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    ChatCardSurface(messageHoverCardStyle) {
        ChatCardHeader(
            style = messageHoverCardStyle,
            modifier = Modifier.fillMaxWidth(),
            interaction = interaction,
            hovered = hovered,
            onClick = { item.expanded = !item.expanded },
            expanded = item.expanded,
        ) {
            BasicText(
                text = "深度思考",
                style = TextStyle(fontSize = 12.sp, color = textMuted),
                modifier = Modifier.weight(1f),
            )
            CopyIconButton(item.text, size = 12.dp, visible = hovered)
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
