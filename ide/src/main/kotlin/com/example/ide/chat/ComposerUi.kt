@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.example.ide.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as GeometrySize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ide.settings.FavoriteItem
import com.example.ide.settings.LlmSettings
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.runReadAction
import com.intellij.openapi.fileEditor.impl.EditorHistoryManager
import com.intellij.openapi.application.ApplicationManager.getApplication
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.project.Project
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt


/** 28×28 的方形图标按钮，用于发送 / 停止。 */
@Composable
internal fun ComposerSquareButton(
    svg: String,
    tint: Color,
    background: Color,
    tooltip: String? = null,
    onClick: () -> Unit,
) {
    TooltipBox(tooltip) {
        Box(
            Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(background)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            SvgGlyph(svg, 15.dp, tint)
        }
    }
}

/**
 * 模型图标：已知厂商用品牌标识，其余模型用首字母色块。
 * 这样任何模型都有可辨识的图标，也不会把未知模型都画成同一个占位图形。
 */
@Composable
internal fun ModelBadge(name: String, baseUrl: String, size: Dp = 15.dp) {
    val svg = remember(name, baseUrl) { ModelBranding.svgOf(name, baseUrl) }
    if (svg != null) {
        SvgGlyph(svg, size, textPrimary)
        return
    }
    val key = name.ifBlank { baseUrl }.ifBlank { "model" }
    val color = remember(key) { ModelBranding.avatarColor(key) }
    val letter = remember(key) { ModelBranding.avatarLetter(key) }
    val fontSize = with(LocalDensity.current) { (size * 0.62f).toSp() }
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.28f))
            .background(color),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = letter,
            style = TextStyle(fontSize = fontSize, color = Color.White, fontWeight = FontWeight.SemiBold),
        )
    }
}

/** 按模型名称 / Base URL 识别厂商，并提供未知模型的色块配色。 */
internal object ModelBranding {

    fun svgOf(name: String, baseUrl: String): String? {
        val key = "$name $baseUrl".lowercase()
        return when {
            "deepseek" in key -> ComposerIcons.DEEPSEEK
            "claude" in key || "anthropic" in key -> ComposerIcons.CLAUDE
            "gemini" in key || "palm" in key || "generativelanguage" in key -> ComposerIcons.GEMINI
            "openai" in key || "chatgpt" in key || "gpt" in key -> ComposerIcons.OPENAI
            else -> null
        }
    }

    fun avatarLetter(name: String): String =
        name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "M"

    fun avatarColor(name: String): Color {
        val key = name.lowercase()
        BRAND_COLORS.firstOrNull { (keyword, _) -> keyword in key }?.let { return Color(it.second) }
        return Color(FALLBACK_COLORS[abs(name.hashCode()) % FALLBACK_COLORS.size])
    }

    /** 常见国产/开源模型的品牌色，未知模型走下面的调色板。 */
    private val BRAND_COLORS = listOf(
        "qwen" to 0xFF615CED,
        "通义" to 0xFF615CED,
        "kimi" to 0xFF4B5BFF,
        "moonshot" to 0xFF4B5BFF,
        "glm" to 0xFF3B5BFD,
        "zhipu" to 0xFF3B5BFD,
        "智谱" to 0xFF3B5BFD,
        "doubao" to 0xFF2E6BE6,
        "豆包" to 0xFF2E6BE6,
        "llama" to 0xFF0866FF,
        "mistral" to 0xFFFF7000,
        "grok" to 0xFF2F3437,
    )

    private val FALLBACK_COLORS = listOf(
        0xFF6B7280,
        0xFF0EA5E9,
        0xFF10B981,
        0xFFF59E0B,
        0xFFEF4444,
        0xFF8B5CF6,
        0xFFEC4899,
        0xFF14B8A6,
    )
}

/**
 * 模型 chip：品牌图标 + 名称 + 上下文长度 + 下拉箭头，点击切换模型。
 *
 * 下拉内容分两段：
 * 1. 已配置的模型列表（可选中，选中项带圆点）；
 * 2. 分隔线之后的「自定义模型」动作项——它不是一个可选模型，
 *    点击后跳转到设置里的模型设置页；行样式与模型项一致，只靠加号图标与右侧提示区分。
 */
@Composable
internal fun ModelChip(onOpenModelSettings: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    // settings 不是 Compose 状态，切换模型后靠这个版本号触发重算。
    var revision by remember { mutableStateOf(0) }
    val settings = LlmSettings.getInstance().settings
    val current = remember(revision) { settings.getActiveModel() }
    val name = remember(revision) { current.displayName.ifBlank { current.name }.ifBlank { "选择模型" } }
    val badge = remember(revision) { formatContextLength(settings.contextLength) }
    // 选择框宽度跟随模型按钮实测宽度，名称或上下文标签变化时自动同步。
    var anchorWidth by remember { mutableStateOf(0) }
// 下拉里鼠标停在哪个模型上：右侧二级浮层展示该模型的上下文大小。
    // 只在进入某一行时更新，离开不清空——清空会与浮层抢焦点形成闪烁循环。
var hoveredModel by remember { mutableStateOf<String?>(null) }
    // 每一行在窗口里的矩形，供二级浮层贴靠。
    val rowBounds = remember { mutableStateMapOf<String, IntRect>() }
    var hoveredRect by remember { mutableStateOf<IntRect?>(null) }
    // 一级弹层在窗口里的矩形：二级浮层的顶边与它齐平。
    var popupRect by remember { mutableStateOf<IntRect?>(null) }

    Box(Modifier.onGloballyPositioned { anchorWidth = it.size.width }) {
        ComposerChip(onClick = {
            // 打开下拉时刷新一次：用户可能在设置页里新增/改名了模型。
            if (!expanded) revision++
            expanded = !expanded
        }, tooltip = "切换模型", background = Color.Transparent) {
            ModelBadge(name, current.baseUrl, 15.dp)
            Spacer(Modifier.width(5.dp))
            BasicText(
                text = name,
                style = TextStyle(fontSize = 12.sp, color = textPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 118.dp),
            )
            Spacer(Modifier.width(4.dp))
            BasicText(badge, style = TextStyle(fontSize = 11.sp, color = textMuted))
            Spacer(Modifier.width(2.dp))
            SvgGlyph(ComposerIcons.CHEVRON_DOWN, 12.dp, textMuted)
        }
if (expanded) {
            ComposerPopup(
                anchorWidth = anchorWidth,
                minWidth = 208.dp,
                onDismissRequest = { expanded = false },
                onBoundsChange = { popupRect = it },
            ) {
                settings.models.ifEmpty { listOf(current) }.forEach { profile ->
                    val label = profile.displayName.ifBlank { profile.name }
                    PopupItem(
                        text = label,
                        selected = label == name,
                        leading = { ModelBadge(label, profile.baseUrl, 14.dp) },
                        trailing = {
                            BasicText(
                                text = formatContextLength(settings.contextLengthOf(profile)),
                                style = TextStyle(fontSize = 10.sp, color = textMuted),
                                maxLines = 1,
                            )
                        },
onHoverChange = { hovering ->
                            // 进入某一行就切到那一条的上下文面板；离开不清空。
                            // 离开就清空会与二级浮层抢焦点形成开→关→开的闪烁循环，
                            // 关闭统一交给「切到别的行」或「收起下拉」。
                            if (hovering) hoveredModel = label
                        },
                        onBoundsChange = { rect ->
                            rowBounds[label] = rect
                            if (hoveredModel == label) hoveredRect = rect
                        },
                    ) {
                        settings.activeModelName = label
                        revision++
                        expanded = false
                    }
                }
                PopupDivider()
                PopupActionItem(
                    text = "自定义模型",
                    hint = "模型设置",
                    onClick = {
                        expanded = false
                        onOpenModelSettings()
                        // 设置里可能新增了模型，回来后刷新 chip 与列表。
                        revision++
                    },
                )
            }
        }
    }
// 只在切换悬停行或收起下拉时关闭二级浮层。
    // 不能「鼠标离开就关」：浮层可获焦（输入框要用），拿到焦点的一瞬间主窗口的 hover 就丢了，
    // 关掉后焦点又回到主窗口、hover 恢复，于是开→关→开地循环闪烁。
    if (!expanded) {
        LaunchedEffect(expanded) { hoveredModel = null }
    }
    val detailLabel = hoveredModel ?: return
    val detailProfile = settings.models.firstOrNull {
        (it.displayName.ifBlank { it.name }) == detailLabel
    } ?: current
val detailRect = rowBounds[detailLabel] ?: hoveredRect ?: return
    // 顶边对齐一级弹层，而不是对齐某一行：两者是同一层级的两个面板。
    val panelRect = popupRect ?: detailRect
    Popup(
        popupPositionProvider = remember(panelRect) { BesidePanelPositionProvider(panelRect) },
        // 可获焦才能点选档位；关闭只由切换行 / 收起下拉驱动，不依赖 hover。
        focusable = true,
        onDismissRequest = { hoveredModel = null },
    ) {
        ContextLengthPanel(
            profile = detailProfile,
            fallback = settings.contextLength,
            onChanged = { changed, tokens ->
                changed.contextLength = tokens
                revision++
            },
        )
    }
}

/**
 * 二级浮层定位：贴在一级弹层的右侧，顶边与一级弹层对齐。
 *
 * 不用「行顶边」：一级弹层有 6dp 内边距，行与弹层顶边本来就错开一截，
 * 再按行对齐会让二级浮层看起来比一级高一块。两者顶边齐平才像同一个层级的两个面板。
 * 右侧放不下时（窗口很窄）退回到一级弹层左侧，避免被窗口裁掉一半。
 */
private class BesidePanelPositionProvider(private val panel: IntRect) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val gapPx = 4
        val rightX = panel.right + gapPx
        val x = if (rightX + popupContentSize.width <= windowSize.width) {
            rightX
        } else {
            (panel.left - gapPx - popupContentSize.width)
                .coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))
        }
        // 顶边与一级弹层齐平；底部超出窗口时上移。
        val y = panel.top.coerceIn(0, maxOf(0, windowSize.height - popupContentSize.height))
        return IntOffset(x, y)
    }
}

/**
 * 模型下拉的二级浮层：列出可选的上下文档位，档位范围由设置页里的上下文大小决定。
 *
 * 不提供手输框：这一层只是「在当前模型的窗口内挑一档」，
 * 真正的窗口大小在设置 - 模型设置里维护，两处并存会让用户不知道该信哪个。
 * 「0 = 跟随全局」是刻意的默认：旧配置没有每模型字段，
 * 未单独设置时选中「等于全局值」的那一档，并在底部注明来源。
 */
@Composable
private fun ContextLengthPanel(
    profile: LlmSettings.ModelProfile,
    fallback: Int,
    onChanged: (LlmSettings.ModelProfile, Int) -> Unit,
) {
    val effective = if (profile.contextLength > 0) profile.contextLength else fallback
    // 选中态按生效值判定：未单独设置时等同于选中了全局那一档。
    val selectedTokens = effective
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier
            // 与下拉本体同一套外形：10dp 圆角、1dp 主题边框、8dp 阴影。
            .width(180.dp)
            .shadow(elevation = 8.dp, shape = shape, clip = false)
            .clip(shape)
            .background(fieldBackground)
            .border(1.dp, borderColor, shape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        BasicText("上下文大小", style = TextStyle(fontSize = 11.sp, color = textMuted))
        Spacer(Modifier.height(6.dp))
        // 档位上限取该模型的生效窗口，超出上限的档直接不出现——
        // 选了服务端也不收，不如不给这个选项。
        Column(Modifier.fillMaxWidth()) {
            contextLengthPresets(effective).forEachIndexed { index, tokens ->
                if (index > 0) Spacer(Modifier.height(4.dp))
                val selected = tokens == selectedTokens
                val rowShape = RoundedCornerShape(6.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(rowShape)
                        .background(if (selected) accentColor.copy(alpha = 0.12f) else Color.Transparent)
                        .border(
                            1.dp,
                            if (selected) accentColor.copy(alpha = 0.5f) else borderColor,
                            rowShape,
                        )
                        .clickable { onChanged(profile, tokens) }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        text = formatContextLength(tokens),
                        style = TextStyle(
                            fontSize = 12.sp,
                            color = if (selected) accentColor else textPrimary,
                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    if (selected) {
                        SvgGlyph(ActionIcons.CHECK, 12.dp, accentColor)
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        BasicText(
            text = if (profile.contextLength > 0) {
                "该模型已单独设置"
            } else {
                "跟随设置中的 ${contextLengthInKLabel(fallback)}K"
            },
            style = TextStyle(fontSize = 10.sp, color = textMuted),
        )
    }
}

/**
 * 上下文窗口的预设档位：不超过 [limit] 的常用值，至少给出一项。
 *
 * 用户把上限设成 512K 就不该再看到 1M（服务端不会接受），
 * 但上限本身低于最小档（比如 128K）时仍给出一项，否则浮层里只剩手输框。
 */
private fun contextLengthPresets(limit: Int): List<Int> {
    val candidates = listOf(256_000, 512_000, 1_000_000)
    val within = candidates.filter { it <= limit.coerceAtLeast(1) }
    return within.ifEmpty { listOf(limit.coerceAtLeast(1)) }
}

/** 千位显示：与设置页的「上下文长度 (K)」同一单位，避免这里写 token 数、那里写 K。 */
private fun contextLengthInKLabel(tokens: Int): String =
    ((tokens.coerceAtLeast(0) + 500) / 1000).toString()

/**
 * 下拉选择框的定位：底边贴在触发按钮的上方，并与窗口左右边界保持安全距离。
 * 用 [PopupPositionProvider] 而不是固定 offset，避免依赖弹窗高度的估算。
 */
private class AboveAnchorPositionProvider(private val gapPx: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = anchorBounds.left.coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))
        val y = (anchorBounds.top - popupContentSize.height - gapPx).coerceAtLeast(gapPx)
        return IntOffset(x, y)
    }
}

/** 向下展开的锚点定位：标签页右键菜单从标签下方弹出。 */
private class BelowAnchorPositionProvider(private val gapPx: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = anchorBounds.left.coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))
        val y = (anchorBounds.bottom + gapPx)
            .coerceAtMost(maxOf(gapPx, windowSize.height - popupContentSize.height - gapPx))
        return IntOffset(x, y)
    }
}

/**
 * 向下展开、且右边界与锚点右边界对齐的定位。
 *
 * 标签栏最右端的「还有 N 个会话」按钮用它：按左对齐展开时，弹层会从箭头左侧一直伸到
 * 窗口右缘之外，被 `coerceIn` 夹回来后就跑到箭头左边，看起来像挂错了地方。
 */
internal class RightAlignedBelowAnchorPositionProvider(private val gapPx: Int = 6) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = (anchorBounds.right - popupContentSize.width)
            .coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))
        val y = (anchorBounds.bottom + gapPx)
            .coerceAtMost(maxOf(gapPx, windowSize.height - popupContentSize.height - gapPx))
        return IntOffset(x, y)
    }
}

/**
 * 输入区用的下拉选择框，带淡入 + 轻微缩放位移动画，
 * 圆角、边框、阴影与输入卡片的视觉语言保持一致。
 *
 * [above] = true 时向上展开（输入区下拉）；false 时向下展开（标签页菜单）。
 * [positionProvider] 显式指定时优先于 [above]：标签栏右端的「还有 N 个会话」
 * 需要右对齐锚点，否则弹层会被窗口右缘夹回来、跑到箭头左边。
 */
@Composable
internal fun ComposerPopup(
    anchorWidth: Int,
    minWidth: Dp = 168.dp,
    width: Dp? = null,
    above: Boolean = true,
    onDismissRequest: () -> Unit,
    positionProvider: PopupPositionProvider? = null,
    onBoundsChange: ((IntRect) -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val gapPx = with(density) { 6.dp.roundToPx() }
    val resolvedProvider = positionProvider ?: remember(gapPx, above) {
        if (above) AboveAnchorPositionProvider(gapPx) else BelowAnchorPositionProvider(gapPx)
    }
    // 宽度优先级：显式 width > 触发按钮实测宽度 > minWidth 兜底。
    val widthModifier = when {
        width != null -> Modifier.width(width)
        anchorWidth > 0 -> Modifier.width(maxOf(minWidth, with(density) { anchorWidth.toDp() }))
        else -> Modifier.widthIn(min = minWidth)
    }
    Popup(popupPositionProvider = resolvedProvider, onDismissRequest = onDismissRequest) {
        val progress = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            progress.animateTo(1f, tween(durationMillis = 120, easing = FastOutSlowInEasing))
        }
        // 圆角取 10dp：比输入卡片（14dp）紧一档，与对话页面的 6dp 卡片形成层级，
        // 但不至于像 12dp 那样圆得脱离页面；阴影同步降到 8dp，弱化「独立窗口」的观感。
        val shape = RoundedCornerShape(10.dp)
        Column(
            Modifier
                .graphicsLayer {
                    alpha = progress.value
                    val scale = 0.94f + 0.06f * progress.value
                    scaleX = scale
                    scaleY = scale
                    translationY = (1f - progress.value) * 6.dp.toPx()
                }
                .shadow(elevation = 8.dp, shape = shape, clip = false)
                .then(widthModifier)
                .then(
                    if (onBoundsChange != null) {
                        Modifier.onGloballyPositioned { node ->
                            val origin = node.localToWindow(Offset.Zero)
                            val far = node.localToWindow(Offset(node.size.width.toFloat(), node.size.height.toFloat()))
                            onBoundsChange(
                                IntRect(
                                    left = origin.x.roundToInt(),
                                    top = origin.y.roundToInt(),
                                    right = far.x.roundToInt(),
                                    bottom = far.y.roundToInt(),
                                ),
                            )
                        }
                    } else {
                        Modifier
                    },
                )
                .clip(shape)
                .background(fieldBackground)
                .border(1.dp, borderColor, shape)
                .padding(vertical = 6.dp),
            content = content,
        )
    }
}

/** 下拉框里的分隔线，用来把「可选模型」与「动作项」分开。 */
@Composable
internal fun PopupDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .height(1.dp)
            .background(borderColor),
    )
}

/**
 * 下拉框里的「动作项」：与可选模型是同一套行样式，只靠图标与右侧提示区分语义。
 *
 * 之前用虚线边框 + 强调色浅底，和弹层里其它行（透明底、悬停灰底、选中才有强调色边框）不是一套语言，
 * 整块看起来像嵌进来的外来控件。现在统一成普通行：
 * - 悬停用 rowHoverColor，与模型项一致，不加选中态；
 * - 加号改为文字色描边图标：模型项放的是品牌图标或首字母块，这里不需要第二套强调色；
 * - 右侧「模型设置 ›」用弱化色，明确这是跳转，而不是选中后立即生效。
 */
@Composable
private fun PopupActionItem(text: String, hint: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // 几何参数（圆角 6dp、内边距 8/6）与上面的模型项完全一致。
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .clip(shape)
            .background(if (hovered) rowHoverColor else Color.Transparent)
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SvgGlyph(ComposerIcons.PLUS, 14.dp, textMuted)
        Spacer(Modifier.width(7.dp))
        BasicText(
            text = text,
            style = TextStyle(fontSize = 12.sp, color = textPrimary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        BasicText(
            text = hint,
            style = TextStyle(fontSize = 10.sp, color = textMuted),
            maxLines = 1,
        )
        Spacer(Modifier.width(2.dp))
        SvgGlyph(ComposerIcons.CHEVRON_RIGHT, 12.dp, textMuted)
    }
}

/**
 * 历史提问浮层。
 *
 * 结构：标题行（图标 + 条数）→ 分隔线 → 提问列表（可滚动）→ 底部操作提示；
 * 视觉沿用输入区弹层的语言（10dp 圆角、1dp 主题边框、8dp 阴影），
 * 列表项与模型下拉/@ 引用一致（6dp 圆角、8×6 内边距、悬停 rowHoverColor、选中强调色底 + 边框），
 * 保证三种浮层看起来是同一套控件。
 */
@Composable
internal fun HistoryQuestionPopup(
    questions: List<UiItem.User>,
    selected: UiItem.User?,
    onDismiss: () -> Unit,
    onPick: (UiItem.User) -> Unit,
) {
    ComposerPopup(anchorWidth = 0, minWidth = 260.dp, width = 300.dp, onDismissRequest = onDismiss) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SvgGlyph(ComposerIcons.QUESTIONS, 13.dp, textMuted)
            Spacer(Modifier.width(6.dp))
            BasicText("历史提问", style = TextStyle(fontSize = 11.sp, color = textMuted))
            Spacer(Modifier.weight(1f))
            if (questions.isNotEmpty()) {
                BasicText("${questions.size} 条", style = TextStyle(fontSize = 10.sp, color = textMuted))
            }
        }
        PopupDivider()
        if (questions.isEmpty()) {
            // 空状态：新会话/清空后的会话还没有任何提问。
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp)) {
                BasicText("本会话还没有提问记录", style = TextStyle(fontSize = 12.sp, color = textPrimary))
                Spacer(Modifier.height(3.dp))
                BasicText(
                    text = "发送第一条提问后，就能从这里快速跳回任意一条。",
                    style = TextStyle(fontSize = 10.sp, lineHeight = 14.sp, color = textMuted),
                )
            }
            return@ComposerPopup
        }
        val listState = rememberLazyListState()
        // 展开时把当前选中项滚进视口：列表很长时也能立刻看到「我在哪」。
        LaunchedEffect(questions.size) {
            val index = questions.indexOfFirst { it === selected }
            if (index >= 0) listState.scrollToItem(index)
        }
        LazyColumn(state = listState, modifier = Modifier.heightIn(max = 260.dp)) {
            itemsIndexed(questions) { index, question ->
                HistoryQuestionRow(
                    index = index,
                    text = question.text,
                    selected = question === selected,
                    onClick = { onPick(question) },
                )
            }
        }
        BasicText(
            text = "点击跳转到该提问",
            style = TextStyle(fontSize = 10.sp, color = textMuted),
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 2.dp),
        )
    }
}

/** 历史提问列表的一行：序号 + 提问摘要 + 右侧箭头，选中项用强调色。 */
@Composable
private fun HistoryQuestionRow(
    index: Int,
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .clip(shape)
            .background(
                when {
                    selected -> accentColor.copy(alpha = 0.10f)
                    hovered -> rowHoverColor
                    else -> Color.Transparent
                },
            )
            .then(if (selected) Modifier.border(1.dp, accentColor.copy(alpha = 0.45f), shape) else Modifier)
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = "${index + 1}",
            style = TextStyle(
                fontSize = 11.sp,
                color = if (selected) accentColor else textMuted,
                fontFamily = FontFamily.Monospace,
            ),
            modifier = Modifier.widthIn(min = 16.dp),
        )
        Spacer(Modifier.width(6.dp))
        BasicText(
            // 提问可能是多行：列表里压成一行摘要，完整内容在跳转后的气泡里看。
            text = questionSummary(text),
            style = TextStyle(
                fontSize = 12.sp,
                color = if (selected) accentColor else textPrimary,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(4.dp))
        SvgGlyph(ComposerIcons.CHEVRON_RIGHT, 12.dp, if (selected) accentColor else textMuted)
    }
}

/** 把多行提问压成一行摘要：折叠换行与连续空白，空白提问给占位文案。 */
private fun questionSummary(text: String): String {
    // 引用块是模型上一轮的原文，不是用户问的话：摘要只留用户自己写的那部分。
    val asked = splitQuotedAnswers(text).first
    val summary = asked.replace(Regex("\\s+"), " ").trim()
    if (summary.isNotBlank()) return summary
    // 只搬了引用、还没写下问题时，列表里要说明这条提问里装的是什么。
    return if (text.contains(QUOTED_ANSWER_OPEN)) "（引用了一段回答）" else "（空提问）"
}

/**
 * 收藏浮层。
 *
 * 结构与历史提问浮层一致：标题行（星标 + 条数）→ 分隔线 → 收藏列表（可滚动）→ 底部操作提示；
 * 每行右侧的复制 / 插入 / 删除只在悬停时显形（隐藏时仍占位，文字不会左右跳）。
 */
@Composable
internal fun FavoritesPopup(
    favorites: List<FavoriteItem>,
    onDismiss: () -> Unit,
    onInsert: (String) -> Unit,
    onRemove: (FavoriteItem) -> Unit,
) {
    ComposerPopup(anchorWidth = 0, minWidth = 300.dp, width = 340.dp, onDismissRequest = onDismiss) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SvgGlyph(ComposerIcons.STAR_FILLED, 13.dp, textMuted)
            Spacer(Modifier.width(6.dp))
            BasicText("收藏", style = TextStyle(fontSize = 11.sp, color = textMuted))
            Spacer(Modifier.weight(1f))
            if (favorites.isNotEmpty()) {
                BasicText("${favorites.size} 条", style = TextStyle(fontSize = 10.sp, color = textMuted))
            }
        }
        PopupDivider()
        if (favorites.isEmpty()) {
            // 空状态：还没在任何一条回答上点过星标。
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp)) {
                BasicText("还没有收藏", style = TextStyle(fontSize = 12.sp, color = textPrimary))
                Spacer(Modifier.height(3.dp))
                BasicText(
                    text = "在最终回答底部的星标上点一下，就能把那一段整段收进来。",
                    style = TextStyle(fontSize = 10.sp, lineHeight = 14.sp, color = textMuted),
                )
            }
            return@ComposerPopup
        }
        LazyColumn(Modifier.heightIn(max = 280.dp)) {
            itemsIndexed(favorites, key = { _, item -> item.id }) { _, item ->
                FavoriteRow(
                    text = item.text,
                    onInsert = { onInsert(item.text) },
                    onRemove = { onRemove(item) },
                )
            }
        }
        BasicText(
            text = "悬停条目可复制或添加到输入框",
            style = TextStyle(fontSize = 10.sp, color = textMuted),
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 2.dp),
        )
    }
}

/** 收藏列表的一行：两行摘要 + 悬停时才出现的右侧动作。 */
@Composable
private fun FavoriteRow(text: String, onInsert: () -> Unit, onRemove: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .clip(shape)
            .background(if (hovered) rowHoverColor else Color.Transparent)
            .hoverable(interaction)
            .padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = favoriteSummary(text),
            style = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, color = textPrimary),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(4.dp))
        // 与消息区的复制按钮同一份实现：复制成功后短暂变对勾。
        CopyIconButton(text, size = 12.dp, visible = hovered)
        FavoriteRowAction(ActionIcons.APPEND, visible = hovered, tooltip = "加入输入框", onClick = onInsert)
        FavoriteRowAction(ActionIcons.CLOSE, visible = hovered, tooltip = "从收藏中移除", onClick = onRemove)
    }
}

/**
 * 收藏行的动作按钮：与 [CopyIconButton] 同款。
 *
 * 悬停显形、隐藏时只变透明不拆尺寸，行内文字和三个按钮的位置都不会被挤动；
 * 隐藏时也不接指针，不能让人点到看不见的按钮。
 */
@Composable
private fun FavoriteRowAction(svg: String, visible: Boolean, tooltip: String? = null, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    TooltipBox(tooltip, enabled = visible) {
        Box(
            Modifier
                .alpha(if (visible) 1f else 0f)
                .clip(RoundedCornerShape(4.dp))
                .background(if (hovered) chipBackground else Color.Transparent)
                .then(if (visible) Modifier.hoverable(interaction) else Modifier)
                .then(if (visible) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(3.dp),
        ) {
            SvgGlyph(svg, 12.dp, textMuted)
        }
    }
}

/** 收藏摘要：折掉换行与连续空白，否则多段落原文在窄弹层里会撑成大块留白。 */
private fun favoriteSummary(text: String): String =
    text.replace(Regex("\\s+"), " ").trim().ifEmpty { "（空内容）" }

/**
 * @ 引用选择器。
 *
 * 结构：顶部搜索框 → 分隔线 → 文件列表（可滚动）→ 底部快捷键提示；
 * 与参考图相比把搜索框从底部移到了顶部，与 IDE 的 Search Everywhere / 文件选择器一致，
 * 视线先落到搜索框、再往下看结果，列表高度也不会随搜索框位置抖动。
 *
 * 视觉复用输入区弹层的语言（10dp 圆角、1dp 主题边框、8dp 阴影），
 * 列表项与模型下拉一致（6dp 圆角、8×6 内边距、悬停 rowHoverColor、选中强调色底 + 边框）。
 */
@Composable
internal fun MentionPicker(
    model: ChatModel,
    onDismiss: () -> Unit,
    onInserted: () -> Unit,
) {
    // 工程文件在后台线程扫描一次，避免首次展开时卡住 UI；null 表示还在索引。
    var allFiles by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(Unit) {
        allFiles = withContext(Dispatchers.IO) { model.loadMentionFiles() }
    }
    // 每次（重新）打开浮层都会重新走一次过滤：最近使用顺序因此总是最新的。
    val candidates = remember(allFiles, model.mentionQuery) {
        allFiles?.let { MentionIndex.filter(model.project, it, model.mentionQuery) }.orEmpty()
    }
    val selected = model.mentionSelected.coerceIn(0, (candidates.size - 1).coerceAtLeast(0))
    val listState = rememberLazyListState()
    val searchFocus = remember { FocusRequester() }

    // 键盘上下移动时把高亮项滚进视口。
    LaunchedEffect(candidates.size, selected) {
        if (candidates.isNotEmpty()) {
            listState.animateScrollToItem(selected.coerceIn(0, candidates.lastIndex))
        }
    }

    fun insert(index: Int) {
        val path = candidates.getOrNull(index) ?: return
        model.insertMention(path)
        onInserted()
    }

    fun move(step: Int) {
        if (candidates.isEmpty()) return
        model.mentionSelected = (selected + step + candidates.size) % candidates.size
    }

    ComposerPopup(
        anchorWidth = 0,
        minWidth = 300.dp,
        width = 320.dp,
        onDismissRequest = onDismiss,
    ) {
        // 搜索框放在顶部：与 IDE 的 Search Everywhere / 文件选择器一致，
        // 视线从触发点先落到搜索框，再往下看结果，列表余量也更稳定。
        MentionSearchField(
            model = model,
            focusRequester = searchFocus,
            onKeyEvent = { event ->
                when {
                    event.type != KeyEventType.KeyDown -> false
                    event.key == Key.DirectionUp -> { move(-1); true }
                    event.key == Key.DirectionDown -> { move(1); true }
                    event.key == Key.Enter || event.key == Key.NumPadEnter -> { insert(selected); true }
                    event.key == Key.Escape -> { onDismiss(); true }
                    else -> false
                }
            },
        )
        PopupDivider()
        if (candidates.isEmpty()) {
            val hint = when {
                allFiles == null -> "正在索引工程文件…"
                model.mentionQuery.isBlank() -> "没有可引用的文件"
                else -> "没有匹配「${model.mentionQuery}」的文件"
            }
            BasicText(
                text = hint,
                style = TextStyle(fontSize = 12.sp, color = textMuted),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            )
        } else {
            LazyColumn(state = listState, modifier = Modifier.heightIn(max = 264.dp)) {
                itemsIndexed(candidates) { index, path ->
                    MentionRow(
                        path = path,
                        selected = index == selected,
                        onClick = { insert(index) },
                    )
                }
            }
            // 底部一行快捷键提示，避免用户不知道可以用键盘操作。
            BasicText(
                text = "↑↓ 选择 · ↵ 插入 · Esc 关闭",
                style = TextStyle(fontSize = 10.sp, color = textMuted),
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 2.dp),
            )
        }
    }
}

/** 引用列表的一行：文件名 + 灰色目录，选中时右侧显示「↵ 点击后添加」。 */
@Composable
private fun MentionRow(path: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(8.dp)
    val fileName = path.substringAfterLast('/')
    val folder = path.substringBeforeLast('/', "")

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .clip(shape)
            .background(
                when {
                    selected -> accentColor.copy(alpha = 0.10f)
                    hovered -> chipBackground
                    else -> Color.Transparent
                },
            )
            .then(if (selected) Modifier.border(1.dp, accentColor.copy(alpha = 0.45f), shape) else Modifier)
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = fileName,
            style = TextStyle(
                fontSize = 12.sp,
                color = if (selected) accentColor else textPrimary,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(6.dp))
        BasicText(
            text = folder,
            style = TextStyle(fontSize = 11.sp, color = textMuted),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            SvgGlyph(ComposerIcons.RETURN, 12.dp, accentColor)
            Spacer(Modifier.width(4.dp))
            BasicText("点击后添加", style = TextStyle(fontSize = 10.sp, color = accentColor))
        } else {
            SvgGlyph(ComposerIcons.CHEVRON_RIGHT, 12.dp, textMuted)
        }
    }
}

/** 选择器顶部的搜索框：图标 + 输入框，焦点态用强调色描边。 */
@Composable
private fun MentionSearchField(
    model: ChatModel,
    focusRequester: FocusRequester,
    onKeyEvent: (KeyEvent) -> Boolean,
) {
    var focused by remember { mutableStateOf(false) }
    // Popup 内容在独立组合里挂载，父组合的 LaunchedEffect 执行时焦点节点还没 attach，
    // 直接 requestFocus 会抛 "FocusRequester is not initialized"。这里在搜索框自身
    // 组合完成后逐帧重试（最多 3 帧），直到焦点成功拿到。
    LaunchedEffect(Unit) {
        repeat(3) {
            withFrameNanos { }
            if (runCatching { focusRequester.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .heightIn(min = 28.dp)
            .clip(shape)
            .background(fieldBackground)
            .border(1.dp, if (focused) accentColor else borderColor, shape)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SvgGlyph(ComposerIcons.SEARCH, 14.dp, textMuted)
        Spacer(Modifier.width(6.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (model.mentionQuery.isEmpty()) {
                BasicText("搜索文件…", style = TextStyle(fontSize = 12.sp, color = textMuted))
            }
            BasicTextField(
                value = model.mentionQuery,
                onValueChange = {
                    model.mentionQuery = it
                    model.mentionSelected = 0
                },
                singleLine = true,
                textStyle = TextStyle(fontSize = 12.sp, color = textPrimary),
                cursorBrush = SolidColor(accentColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onFocusChanged { focused = it.isFocused }
                    .onPreviewKeyEvent(onKeyEvent),
            )
        }
    }
}

/**
 * @ 选择器的工程文件索引。
 *
 * 遍历 [ProjectFileIndex] 收集相对 cwd 的文件路径，结果按 15 秒缓存，
 * 避免每敲一个字符都重新遍历工程。
 *
 * 过滤规则：带空格的文件名无法用 `@path` 表达，跳过；
 * 编译产物（.class/.jar/.pyc 等）与构建目录（build、out、target …）不作为引用候选，
 * 这些内容对模型没有参考价值，还会把列表刷满。
 */
internal object MentionIndex {

    private const val MAX_FILES = 4_000
    private const val CACHE_TTL_MS = 15_000L

    /** 构建输出 / 依赖 / 版本控制目录：出现在任意层级都跳过。 */
    private val IGNORED_DIRS = setOf(
        "build", "out", "target", "bin", "obj", "dist", "node_modules",
        "__pycache__", ".gradle", ".idea", ".git", ".svn",
    )

    /** 编译产物与二进制文件扩展名。 */
    private val IGNORED_EXTENSIONS = setOf(
        "class", "jar", "war", "ear", "pyc", "pyo", "obj", "o", "a", "lib",
        "dll", "so", "dylib", "exe", "dex", "apk", "aar", "kotlin_module",
    )

    private class Snapshot(val at: Long, val files: List<String>)

    private val cache = ConcurrentHashMap<String, Snapshot>()

    /**
     * 过滤 + 排序。
     *
     * 排序规则（整张列表，不限有无关键词）：
     * 1. 主排序：最近使用时间降序 —— 取 IDE 编辑器导航历史（MRU）里的相对路径名次，
     *    名次越小越靠前；没有任何打开记录的文件统一排在已打开文件之后。
     * 2. 次排序：文件名升序（忽略大小写）。
     * 3. 兜底：完整路径升序，保证同名文件之间的顺序也确定、不随扫描顺序抖动。
     *
     * 选「文件名升序」而不是「修改时间降序」作次级依据的理由：
     * - 无打开记录的场景（刚 clone、刚重启、新建文件）本来就没有时间信号，
     *   而 mtime 会被 checkout / 构建 / 格式化整体刷新，导致列表顺序无意义地跳动；
     * - mtime 需要对每个候选文件额外 stat（上限 4000 个），跨平台精度也不一致；
     * - 用户找文件的第一心智是「我记得文件名」，词典序还与 IDE 其他列表（Search Everywhere）一致。
     *
     * 关键词非空时先按匹配度（文件名前缀 > 文件包含 > 路径包含）分档，
     * 同档内仍然按上面的规则排序，保证「搜索结果里的相对顺序」和「无关键词时的顺序」同源。
     *
     * 名次每次调用都重新读取，所以重新打开、切换会话、刷新列表都能立刻反映最新打开顺序；
     * 这里只调整顺序，不改变候选集合，选择/搜索逻辑不受影响。
     */
    fun filter(project: Project, files: List<String>, query: String, limit: Int = 80): List<String> {
        if (files.isEmpty()) return emptyList()
        val keyword = query.trim().lowercase()
        val recent = recentRank(project)
        if (keyword.isEmpty()) {
            return files.sortedWith(recentFirst(recent)).take(limit)
        }
        return files.asSequence()
            .mapNotNull { path ->
                val name = path.substringAfterLast('/').lowercase()
                val matchRank = when {
                    name.startsWith(keyword) -> 0
                    name.contains(keyword) -> 1
                    path.lowercase().contains(keyword) -> 2
                    else -> return@mapNotNull null
                }
                matchRank to path
            }
            .sortedWith(
                compareBy(
                    { it.first },
                    { recent[it.second] ?: Int.MAX_VALUE },
                    { it.second.substringAfterLast('/').lowercase() },
                    { it.second },
                ),
            )
            .map { it.second }
            .take(limit)
            .toList()
    }

    /** 最近使用在前 + 文件名升序 + 完整路径兜底，见 [filter] 的规则说明。 */
    private fun recentFirst(recent: Map<String, Int>): Comparator<String> = compareBy(
        { recent[it] ?: Int.MAX_VALUE },
        { it.substringAfterLast('/').lowercase() },
        { it },
    )

    /**
     * 最近使用名次：相对路径 → 序号（0 = 最近打开）。
     *
     * 数据来自 IDE 的编辑器导航历史，本身就是 MRU 顺序（最近打开在最前），
     * 且由 IDE 持久化，重启后仍然有效。工程外的文件（relativize 出 `..`）不参与排序。
     */
    private fun recentRank(project: Project): Map<String, Int> {
        val base = project.basePath ?: return emptyMap()
        return try {
            ApplicationManager.getApplication().runReadAction<Map<String, Int>> {
                val basePath = File(base).toPath()
                val result = HashMap<String, Int>()
                var index = 0
                EditorHistoryManager.getInstance(project).fileList.forEach { file ->
                    if (!file.isInLocalFileSystem) return@forEach
                    val relative = runCatching { basePath.relativize(File(file.path).toPath()).toString() }
                        .getOrNull()
                        ?.replace('\\', '/')
                        ?: return@forEach
                    if (relative.startsWith("..")) return@forEach
                    // 同一个文件可能在历史里出现多次，只认第一次（即最近一次）出现的位置。
                    result.putIfAbsent(relative, index++)
                }
                result
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun files(project: Project): List<String> {
        val base = project.basePath ?: return emptyList()
        val now = System.currentTimeMillis()
        cache[base]?.let { if (now - it.at < CACHE_TTL_MS) return it.files }
        val files = try {
            ApplicationManager.getApplication().runReadAction<List<String>> {
                val basePath = File(base).toPath()
                val out = ArrayList<String>(512)
                ProjectFileIndex.getInstance(project).iterateContent { file ->
                    if (out.size >= MAX_FILES) return@iterateContent false
                    if (!file.isDirectory && !file.name.contains(' ')) {
                        val relative = runCatching { basePath.relativize(File(file.path).toPath()).toString() }
                            .getOrNull()
                            ?.replace('\\', '/')
                            ?.takeIf { it.isNotBlank() }
                        if (relative != null && isMentionable(relative)) out += relative
                    }
                    true
                }
                // 扫描结果只保证「内容完整且顺序确定」，展示用的排序（最近使用优先）
                // 交给 filter 每次展示时重算，打开顺序变了也不需要等缓存过期。
                out.sort()
                out
            }
        } catch (_: Exception) {
            emptyList()
        }
        cache[base] = Snapshot(now, files)
        return files
    }

    /**
     * 输入框里只写了 `@文件名` 时还原真实相对路径：
     * 同名候选优先取最近使用（与列表排序同源），再按路径序，结果确定。
     */
    fun resolveByName(project: Project, fileName: String): String? {
        val candidates = files(project).filter { it.substringAfterLast('/') == fileName }
        if (candidates.isEmpty()) return null
        return candidates.minWithOrNull(recentFirst(recentRank(project)))
    }

    /** 编译产物 / 构建目录里的文件不进候选：路径里出现构建目录名，或扩展名属于字节码/二进制。 */
    private fun isMentionable(relativePath: String): Boolean {
        val segments = relativePath.split('/')
        if (segments.size > 1 && segments.dropLast(1).any { it in IGNORED_DIRS }) return false
        val extension = relativePath.substringAfterLast('/').substringAfterLast('.', "").lowercase()
        return extension.isEmpty() || extension !in IGNORED_EXTENSIONS
    }
}

/** 选择框内的一项：可选前置图标 / 尾部槽位，悬停高亮，选中项用强调色 + 圆点标识。 */
@Composable
internal fun PopupItem(
    text: String,
    selected: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onHoverChange: ((Boolean) -> Unit)? = null,
    onBoundsChange: ((IntRect) -> Unit)? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    if (onHoverChange != null) {
        LaunchedEffect(hovered) { onHoverChange(hovered) }
    }
    // 行在窗口里的矩形（不是父容器内坐标）：二级浮层与列表不在同一个 Popup 里，
    // 只有窗口坐标能把它贴到这一行的右侧。
    fun reportBounds(node: LayoutCoordinates) {
        val origin = node.localToWindow(Offset.Zero)
        val far = node.localToWindow(Offset(node.size.width.toFloat(), node.size.height.toFloat()))
        onBoundsChange?.invoke(
            IntRect(
                left = origin.x.roundToInt(),
                top = origin.y.roundToInt(),
                right = far.x.roundToInt(),
                bottom = far.y.roundToInt(),
            ),
        )
    }
    // 与消息区卡片同一套语言：圆角 6dp、悬停用 rowHoverColor。
    val shape = RoundedCornerShape(6.dp)
    val background = when {
        selected -> accentColor.copy(alpha = 0.10f)
        hovered -> rowHoverColor
        else -> Color.Transparent
    }
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onBoundsChange != null) Modifier.onGloballyPositioned { reportBounds(it) } else Modifier)
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .clip(shape)
            .background(background)
            .then(if (selected) Modifier.border(1.dp, accentColor.copy(alpha = 0.45f), shape) else Modifier)
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(7.dp))
        }
        BasicText(
            text = text,
            style = TextStyle(
                fontSize = 12.sp,
                color = if (selected) accentColor else textPrimary,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Spacer(Modifier.width(6.dp))
            trailing()
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .size(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(accentColor),
            )
        }
    }
}


