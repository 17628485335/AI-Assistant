package com.example.ide.settings.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposePanel
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.intellij.ui.JBColor
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import org.jetbrains.jewel.bridge.JewelComposePanel
import org.jetbrains.jewel.ui.component.DefaultButton
import org.jetbrains.jewel.ui.component.OutlinedButton
import org.jetbrains.jewel.ui.component.VerticalScrollbar
import java.awt.Container
import java.awt.Dimension
import javax.swing.JComponent

// ---------------------------------------------------------------------------
// 设置页统一配色（跟随 IDE 主题）
// ---------------------------------------------------------------------------

internal val settingsText: Color get() = Color(JBColor.foreground().rgb)
internal val settingsMuted: Color get() = Color(UIUtil.getInactiveTextColor().rgb)
internal val settingsPageBackground: Color get() = Color(JBColor.PanelBackground.rgb)
internal val settingsFieldBackground: Color get() = Color(JBColor.background().rgb)
internal val settingsBorder: Color get() = Color(JBColor.border().rgb)
internal val settingsAccent: Color get() = Color(JBColor.namedColor("Praxis.accent", JBColor(0x2F6FED, 0x5B8CFF)).rgb)
internal val settingsSelection: Color get() = Color(JBColor.namedColor("Praxis.selection", JBColor(0xE8F0FE, 0x2E436E)).rgb)

/** 标签列宽度：所有设置页共用，保证不同页面控件左边界一致。 */
private val labelColumnWidth = 132.dp

/**
 * 把一个 Compose 页面包装成设置对话框可用的 Swing 组件。
 *
 * `JewelComposePanel` 会注入 SwingBridgeTheme，页面里既可以用 Compose 基础控件，
 * 也可以直接用 Jewel 的 Button / Checkbox 等组件。这里的首选尺寸只影响对话框
 * 初始大小，实际布局会随窗口拉伸。
 */
@OptIn(ExperimentalComposeUiApi::class)
fun jewelSettingsPanel(content: @Composable () -> Unit): JComponent =
    JewelComposePanel { content() }.apply {
        preferredSize = Dimension(JBUI.scale(640), JBUI.scale(480))
        minimumSize = Dimension(JBUI.scale(380), JBUI.scale(200))
        background = JBColor.PanelBackground
        isOpaque = true
        // 设置对话框关闭时把面板从窗口移除，这里让 Compose 组合同步释放，
        // 否则每打开一次设置页都会残留一份组合（ComposePanel 默认不自动释放）。
        (this as? Container)?.components?.forEach { child ->
            (child as? ComposePanel)?.isDisposeOnRemove = true
        }
    }

/** 设置页根容器：统一背景、内边距、纵向滚动与 Jewel 原生滚动条。 */
@Composable
fun SettingsPage(content: @Composable ColumnScope.() -> Unit) {
    val scrollState = rememberScrollState()
    Box(Modifier.fillMaxSize().background(settingsPageBackground)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 20.dp),
            content = content,
        )
        // 页面比视口高时才需要滚动条；Jewel 的滚动条会自动隐藏滑块并跟随主题。
        VerticalScrollbar(
            scrollState,
            Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
        )
    }
}

/** 页面顶部的风险提示条：浅色底 + 描边，用于提醒谨慎修改会影响模型行为的配置。 */
@Composable
fun WarningBanner(text: String) {
    val background = Color(JBColor.namedColor("Praxis.warning.background", JBColor(0xFFF6E5, 0x3B2F1E)).rgb)
    val borderColor = Color(JBColor.namedColor("Praxis.warning.border", JBColor(0xE3B767, 0x7A6034)).rgb)
    val foreground = Color(JBColor.namedColor("Praxis.warning.text", JBColor(0x8A5B00, 0xE0B15C)).rgb)
    val shape = RoundedCornerShape(4.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(background)
            .border(1.dp, borderColor, shape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        BasicText(
            text = text,
            style = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, color = foreground),
        )
    }
}

/** 页面顶部说明文字。 */
@Composable
fun PageDescription(text: String) {
    BasicText(text, style = TextStyle(fontSize = 13.sp, color = settingsMuted))
    Spacer(Modifier.height(14.dp))
}

/** 分组标题。 */
@Composable
fun SectionHeader(text: String) {
    Spacer(Modifier.height(4.dp))
    BasicText(text, style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold, color = settingsText))
    Spacer(Modifier.height(6.dp))
}

/** 控件下方的灰色说明文字，支持自动换行。 */
@Composable
fun HintText(text: String, modifier: Modifier = Modifier) {
    BasicText(
        text = text,
        style = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, color = settingsMuted),
        modifier = modifier.fillMaxWidth(),
    )
}

/**
 * 「左侧标签 + 右侧控件」的表单行，和 IDE 原生设置页的排列方式一致。
 * 说明文字固定跟在控件下方，页面之间靠 [FormRow] 统一间距。
 */
@Composable
fun FormRow(
    label: String,
    hint: String? = null,
    labelWidth: Dp = labelColumnWidth,
    control: @Composable ColumnScope.() -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        BasicText(
            text = label,
            style = TextStyle(fontSize = 12.sp, color = settingsText),
            modifier = Modifier.width(labelWidth).padding(top = 7.dp),
        )
        Column(Modifier.weight(1f)) {
            control()
            if (!hint.isNullOrBlank()) {
                Spacer(Modifier.height(5.dp))
                HintText(hint)
            }
        }
    }
}

/** 单行输入框。 */
@Composable
fun SettingsTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    password: Boolean = false,
    enabled: Boolean = true,
    onSubmit: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier
            .heightIn(min = 28.dp)
            .clip(shape)
            .background(settingsFieldBackground)
            .border(1.dp, if (focused) settingsAccent else settingsBorder, shape)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty() && placeholder.isNotEmpty()) {
            BasicText(placeholder, style = TextStyle(fontSize = 12.sp, color = settingsMuted))
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            textStyle = TextStyle(fontSize = 12.sp, color = if (enabled) settingsText else settingsMuted),
            cursorBrush = SolidColor(settingsAccent),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    if (onSubmit != null && event.type == KeyEventType.KeyDown && event.key == Key.Enter) {
                        onSubmit()
                        true
                    } else {
                        false
                    }
                },
        )
    }
}

/** 多行输入框：高度随内容增长，超出后由页面滚动承载。 */
@Composable
fun SettingsTextArea(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    minHeight: Dp = 96.dp,
    enabled: Boolean = true,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clip(shape)
            .background(settingsFieldBackground)
            .border(1.dp, if (focused) settingsAccent else settingsBorder, shape)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            textStyle = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, color = if (enabled) settingsText else settingsMuted),
            cursorBrush = SolidColor(settingsAccent),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused },
        )
    }
}

/** 主操作按钮（保存 / 应用）。onClick 放在最后，便于用尾随 lambda 调用。 */
@Composable
fun PrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    DefaultButton(onClick = onClick, modifier = modifier.heightIn(min = 28.dp), enabled = enabled) {
        ButtonLabel(text)
    }
}

/** 次要操作按钮（显示密码、新增等）。 */
@Composable
fun SecondaryButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    OutlinedButton(onClick = onClick, modifier = modifier.heightIn(min = 28.dp), enabled = enabled) {
        ButtonLabel(text)
    }
}

@Composable
private fun ButtonLabel(text: String) {
    BasicText(text, style = TextStyle(fontSize = 12.sp))
}

/** 可点击的列表行，用于「个人设置」的入口和模型列表。 */
@Composable
fun SettingsRow(
    selected: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val shape = RoundedCornerShape(4.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) settingsSelection else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** 列表行标题 + 副标题。 */
@Composable
fun RowTexts(title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    Column(modifier) {
        BasicText(title, style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = settingsText))
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            BasicText(subtitle, style = TextStyle(fontSize = 11.sp, color = settingsMuted))
        }
    }
}

/** 行内小间距。 */
@Composable
fun HGap(width: Dp) {
    Spacer(Modifier.width(width))
}

/** 列表行之间的细分隔线。 */
@Composable
fun Separator() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(settingsBorder.copy(alpha = 0.7f)))
}

/** 输入框固定宽度辅助（用于短字段，如端口 / Temperature）。 */
@Composable
fun NarrowField(content: @Composable () -> Unit) {
    Box(Modifier.widthIn(max = 160.dp), contentAlignment = Alignment.CenterStart) { content() }
}
