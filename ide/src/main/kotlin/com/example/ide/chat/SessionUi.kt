@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.example.ide.chat

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.session.ChatSessionStore
import com.example.core.session.SessionMeta
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import androidx.compose.ui.geometry.Size as GeometrySize


/**
 * 历史会话浮层。
 *
 * 结构：遮罩 → 卡片（标题行 + 搜索框 + 会话列表 + 底部提示）。
 * 视觉沿用输入区弹层：卡片 14dp 圆角 + 1dp 主题边框，列表项 6dp 圆角、悬停 rowHoverColor，
 * 当前会话用强调色标题，与标签栏的选中态一致。
 * 删除是行尾的一次点击，不做二次确认：会话都还在本地，误删的代价比多点一次低。
 */
@Composable
internal fun SessionHistoryOverlay(model: ChatModel) {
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
internal fun SessionHistoryRow(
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
internal fun sessionMetaDetail(meta: SessionMeta): String = listOf(
    sessionTimeLabel(meta.updatedAt),
    if (meta.messageCount > 0) "${meta.messageCount} 条记录" else "",
).filter { it.isNotEmpty() }.joinToString(" · ")

/**
 * 会话时间标签：今天只给时刻，昨天带「昨天」，同年给月日，跨年补年份。
 *
 * 列表按最近更新倒序，扫一眼就能分出「刚才那轮」与「上季度那条」，
 * 不必每行都铺一遍完整日期。
 */
internal fun sessionTimeLabel(millis: Long): String {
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
internal fun AgentStatusRow(label: String) {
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
internal fun SessionTabStatusSlot(busy: Boolean, unseen: Boolean) {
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
internal fun tabTitle(title: String, maxChars: Int = TAB_TITLE_MAX_CHARS): String {
    if (title.codePointCount(0, title.length) <= maxChars) return title
    return title.substring(0, title.offsetByCodePoints(0, maxChars)) + "…"
}

@Composable
internal fun SessionTabs(model: ChatModel) {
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
internal fun SessionOverflowMenu(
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
internal fun SessionTabCloseButton(onClick: () -> Unit) {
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
internal fun SessionTabMenu(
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
internal suspend fun LazyListState.scrollToTrueBottom(lastIndex: Int) {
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
