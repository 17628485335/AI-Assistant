@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.example.ide.chat

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as GeometrySize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ide.ui.SvgIcon
import kotlinx.coroutines.delay
import org.jetbrains.jewel.markdown.rendering.MarkdownBlockRenderer
import org.jetbrains.jewel.markdown.rendering.MarkdownStyling


@Composable
internal fun ChatScreen(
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
            keepPlanCards(
                orderedItems(session.items)
                    .filterNot { it is UiItem.Assistant && it.text.isBlank() },
            )
        }
    }
    // 一轮结束后把过程内容（思考 / 过程说明 / 工具调用）收成一个折叠组，最终回复仍单独展示。
    // 正在流式的会话保持展开：生成过程中反复折叠既打断阅读，也会让新 token 看不见。
    // 子代理 / 变更在下一轮开启时归档成折叠卡附在这一轮末尾；进度只在计划收尾后归档——
    // 没走完的计划正是输入框上方那张待办卡在展示的那份，再归档就是重复（见 [buildRenderUnits]）。
    // 当前轮仍由输入框上方那几张卡片负责。归档要读完整条目流：
    // display 已被 [keepPlanCards] 滤掉进度更新，进度会归档成「刚写出来」的那一份。
    val units by remember(session.id) {
        derivedStateOf {
            buildRenderUnits(display, session.generating, archiveSource = session.items)
        }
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
            // 也不报秒数和「可点停止」：停止按钮就在输入框上，同一件事说两遍，越看越像卡住。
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
                // 三张汇总卡只在这一轮还在生成时出现：会话一结束就并入消息流
                // （最终回复之后、操作行之前），不在输入框上方重复。
                // 本轮派发的子代理：谁在跑、谁已经交回结论。
                SubAgentSummaryCard(model)
                // 工具调用改过文件时，汇总本轮改动（带保留/撤销）。
                FileChangeSummaryCard(model)
                // 还没收尾的任务进度：紧贴输入框常驻，做到哪一步不用往下翻。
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

/** 顶部工具行的一个图标按钮。 */
@Composable
internal fun ComposerToolButton(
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
internal data class ClipboardSource(val path: String, val startLine: Int, val endLine: Int)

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
internal fun PasteModeButton(model: ChatModel) {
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
internal fun ComposerChip(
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
internal fun ComposerSquareSlot(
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
internal fun PolishingSpinner(color: Color, diameter: Dp) {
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
internal const val QUESTION_HIGHLIGHT_MILLIS = 1500L

/**
 * 限速的 FlingBehavior：防止快速滑动加速度过大时直接冲到列表边界。
 * 对话场景下过度的惯性滑动会造成视觉困扰，这里把最大速度限在 300dp/s。
 */
internal class BoundedFlingBehavior : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        // 把速度夹在允许范围内，消除过度加速的惯性。
        val boundedVelocity = initialVelocity.coerceIn(-MAX_FLING_VELOCITY, MAX_FLING_VELOCITY)
        // 返回被限制后的速度，让 Compose 用它继续减速动画。
        return boundedVelocity
    }
}


/** 贴底时额外下滚的距离：越界会被 LazyList 夹住，用于让高于视口的最后一项真正露到底部。 */
internal const val SCROLL_TO_BOTTOM_OVERSCROLL = 100_000f

/**
 * 贴底最多补滚几次。
 *
 * 一屏以上的末项一次 `scrollBy` 只能露出已测量到的部分，需要几轮「重新测量 + 再滚」；
 * 上限用来兜住「停在列表中途」这种还能继续往下滚、但永远到底不了的情况，避免死循环。
 */
internal const val SCROLL_TO_BOTTOM_MAX_PASSES = 8

/**
 * 等待「末项被测量出来」的单轮超时。
 *
 * `scrollBy` 在末项还没测量时会被夹成 0，看起来与「已经到底」完全一样；贴底前先等它的
 * 尺寸出现在 `visibleItemsInfo` 里。正常一两帧就有结果，超时只是防止某一项始终不进视口
 * 时把整个贴底流程挂住。
 */
internal const val BOTTOM_MEASURE_TIMEOUT_MILLIS = 120L

/**
 * 首次贴底的兜底等待时长。
 *
 * 正常情况下视口高度在第一帧布局后就变成非零，贴底随即完成；只有面板还没真正显示
 * （例如工具窗仍收起）时才走这条超时：宁可先露出当前位置，也不能让消息区一直空白。
 */
internal const val PIN_TIMEOUT_MILLIS = 400L

/**
 * 双击会话标签的判定窗口。
 *
 * 与系统双击超时同量级：太短会让「连点两次切页」被误判成重命名，
 * 太长则重命名要点两下都不一定命中。
 */
internal const val TAB_DOUBLE_TAP_MILLIS = 300L

internal fun formatContextLength(length: Int): String = when {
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

    /**
     * 星芒：插件图标、工具窗侧边条与「生成提交信息」共用的同一枚图标。
     *
     * 24 视口、1.7 描边的线性画法；深浅主题都靠 `currentColor`，
     * 与 `META-INF/pluginIcon*.svg` 的路径保持一致。
     */
    const val SPARKLES = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="M11 3.5 13 9l5.5 2-5.5 2-2 5.5-2-5.5L3.5 11 9 9z"/><path d="M18.5 15.5l.9 2.4 2.4.9-2.4.9-.9 2.4-.9-2.4-2.4-.9 2.4-.9z"/></svg>"""

    const val SEND = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="M12 3.6 20.4 20 12 16.2 3.6 20z"/></svg>"""

    /** 停止：在 16px 图标位里把方块放大到与发送 / 星芒相当的视觉重量。 */
    const val STOP = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="currentColor"><rect x="4" y="4" width="16" height="16" rx="3.5"/></svg>"""

    /** OpenAI 标识的近似画法：三段椭圆旋转交织成结。 */
    const val OPENAI = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.3"><ellipse cx="12" cy="12" rx="8.8" ry="3.9"/><ellipse cx="12" cy="12" rx="8.8" ry="3.9" transform="matrix(0.5,0.866,-0.866,0.5,16.392,-4.392)"/><ellipse cx="12" cy="12" rx="8.8" ry="3.9" transform="matrix(-0.5,0.866,-0.866,-0.5,28.392,7.608)"/></svg>"""

    /** Anthropic Claude 标识的近似画法：橙色放射状星芒。 */
    const val CLAUDE = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="#D97757" stroke-width="1.9" stroke-linecap="round"><path d="M12 2.8v5.6"/><path d="M12 15.6v5.6"/><path d="M2.8 12h5.6"/><path d="M15.6 12h5.6"/><path d="m5.5 5.5 3.9 3.9"/><path d="m14.6 14.6 3.9 3.9"/><path d="m18.5 5.5-3.9 3.9"/><path d="m9.4 14.6-3.9 3.9"/></svg>"""

    /** Google Gemini 标识：四角星。 */
    const val GEMINI = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="#4C8DF6"><path d="M12 2.4c.9 4.7 4 7.8 8.7 8.7-4.7.9-7.8 4-8.7 8.7-.9-4.7-4-7.8-8.7-8.7 4.7-.9 7.8-4 8.7-8.7z"/></svg>"""

    /** DeepSeek 品牌标识的近似画法：蓝色圆底 + 白色鲸鱼形弧线。 */
    const val DEEPSEEK = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><circle cx="12" cy="12" r="11" fill="#4D6BFE"/><path d="M5.8 14.3c2.6-4.5 6.9-6.6 10.5-5.3 1.8.6 3 2.1 3.3 3.9-1.7-.9-3.4-.7-4.8.5" fill="none" stroke="#FFFFFF" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/><path d="M8.6 17.6c1.9.9 4 .8 5.8-.3" fill="none" stroke="#FFFFFF" stroke-width="1.6" stroke-linecap="round"/></svg>"""

    /** 会话标签上的 DeepSeek 标识：去掉蓝色圆底，只留鲸鱼剪影，跟随正文色。 */
    const val DEEPSEEK_TAB = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="currentColor"><path d="M4.1 14.9c2.6-4.7 6.9-7 11.3-5.6 1.7.5 3 1.7 3.7 3.4-1.8-.9-3.7-.8-5.3.4-2 1.5-4.5 2-7 1.3z"/><path d="M8.3 17.2c2.1 1.1 4.5 1 6.6-.3-.8 2.2-3 3.5-5.3 3z"/></svg>"""

    /**
     * “全村的 API”配色标识：四段彩色环 + 白色圆心。
     *
     * SvgIcon 暂不支持渐变，这里用四段实色弧近似设计稿里的渐变环；
     * 16dp 下与浏览器标签里的小图标观感一致。
     */
    const val VILLAGE_API = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><circle cx="12" cy="12" r="11" fill="#FFFFFF"/><path d="M12 1.8A10.2 10.2 0 0 1 22.2 12H16.8A4.8 4.8 0 0 0 12 7.2Z" fill="#2EC6F5"/><path d="M22.2 12A10.2 10.2 0 0 1 12 22.2V16.8A4.8 4.8 0 0 0 16.8 12Z" fill="#8B5CF6"/><path d="M12 22.2A10.2 10.2 0 0 1 1.8 12H7.2A4.8 4.8 0 0 0 12 16.8Z" fill="#4D6BFE"/><path d="M1.8 12A10.2 10.2 0 0 1 12 1.8V7.2A4.8 4.8 0 0 0 7.2 12Z" fill="#FF5DA2"/><circle cx="12" cy="12" r="4.6" fill="#FFFFFF"/></svg>"""
}
