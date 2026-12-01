package com.example.ide.settings.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ide.ui.SvgIcon
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import javax.swing.JLabel

/**
 * 设置页里的线性小图标。
 *
 * 与聊天输入区（`ComposerIcons`）同一套画法：24×24 视口、`currentColor` 描边，
 * 缩小到 14dp 依然清晰，并跟随主题前景色染色。
 */
internal object SettingsIcons {

    private const val STROKE = """fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round""""

    /** 编辑：斜置钢笔。 */
    const val PENCIL = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="M4 20h4.2L19 9.2a2.9 2.9 0 0 0-4.2-4.2L4 15.8z"/><path d="m13.6 6.2 4.2 4.2"/></svg>"""

    /** 删除：垃圾桶。 */
    const val TRASH = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="M4 7h16"/><path d="M9.5 7V5.5A1.5 1.5 0 0 1 11 4h2a1.5 1.5 0 0 1 1.5 1.5V7"/><path d="M6.6 7 7.5 19a1.6 1.6 0 0 0 1.6 1.5h5.8a1.6 1.6 0 0 0 1.6-1.5L17.4 7"/><path d="M10.6 11v5.4"/><path d="M13.4 11v5.4"/></svg>"""

    const val CHEVRON_LEFT = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="m14.5 6-6 6 6 6"/></svg>"""

    const val CHEVRON_RIGHT = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" $STROKE><path d="m9.5 6 6 6-6 6"/></svg>"""
}

/** 把 SVG 渲染成位图交给 Compose；按 2x 分辨率绘制，保证高 DPI 下不发虚。 */
@Composable
internal fun SettingsGlyph(svg: String, size: Dp, tint: Color) {
    val density = LocalDensity.current
    val px = with(density) { size.roundToPx() }.coerceAtLeast(1)
    val argb = tint.toArgb()
    val bitmap = remember(svg, px, argb) { renderSettingsSvg(svg, px * 2, argb) }
    if (bitmap != null) {
        Image(bitmap = bitmap, contentDescription = null, modifier = Modifier.size(size))
    }
}

/** 行内图标按钮：悬停时出现浅底，与列表行的选中态同一套视觉语言。 */
@Composable
internal fun IconAction(
    svg: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tint: Color = settingsMuted,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier
            .size(24.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(if (hovered && enabled) settingsSelection else Color.Transparent)
            .hoverable(interaction)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        SettingsGlyph(svg, 14.dp, if (enabled) tint else tint.copy(alpha = 0.4f))
    }
}

private fun renderSettingsSvg(svg: String, px: Int, argb: Int): androidx.compose.ui.graphics.ImageBitmap? {
    if (svg.isBlank()) return null
    val icon = SvgIcon.of(svg, px)
    val image = BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB)
    val graphics = image.createGraphics()
    graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    // SvgIcon 的 currentColor 取组件前景色，这里用临时 JLabel 注入目标颜色。
    icon.paintIcon(JLabel().apply { foreground = java.awt.Color(argb, true) }, graphics, 0, 0)
    graphics.dispose()
    return image.toComposeImageBitmap()
}
