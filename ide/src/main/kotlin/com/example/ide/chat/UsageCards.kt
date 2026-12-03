@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.example.ide.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.llm.LlmUsage
import com.example.core.context.ContextUsage
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt


// ---------------------------------------------------------------------------
// 回复底部的元信息 chip：token 用量（悬停/点击展开明细卡片）与耗时
// ---------------------------------------------------------------------------

@Composable
internal fun TokenUsageChip(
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
internal fun MetaChip(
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
internal fun formatDuration(seconds: Double): String {
    if (seconds <= 0) return "—"
    val total = seconds.roundToInt()
    if (total < 60) return "${"%.1f".format(Locale.ROOT, seconds)}s"
    return "${total / 60}m ${total % 60}s"
}

@Composable
internal fun ContextProgressRing(usage: ContextUsage?) {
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
