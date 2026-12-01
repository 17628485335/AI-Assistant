package com.example.ide.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ide.chat.CHAT_BODY_FONT_SIZE
import com.example.ide.chat.CHAT_BODY_LINE_HEIGHT
import com.example.ide.chat.CHAT_META_FONT_SIZE
import com.example.ide.settings.ui.FormRow
import com.example.ide.settings.ui.HGap
import com.example.ide.settings.ui.PageDescription
import com.example.ide.settings.ui.SecondaryButton
import com.example.ide.settings.ui.SectionHeader
import com.example.ide.settings.ui.SettingsPage
import com.example.ide.settings.ui.jewelSettingsPanel
import com.example.ide.settings.ui.settingsMuted
import com.example.ide.settings.ui.settingsText
import com.intellij.openapi.options.Configurable
import javax.swing.JComponent
import kotlin.math.roundToInt

private class GeneralPageState(initialScale: Float) {
    var scale by mutableStateOf(initialScale)
}

/**
 * 「通用」设置页：与具体模型无关的界面偏好。
 *
 * 字号改完立即写回配置（不等 IDE 的「应用」）：这是能马上看见效果的偏好，
 * 攒到点「应用」才生效反而让人以为没生效。因此 [isModified] 恒为 false。
 */
class GeneralConfigurable : Configurable {

    private var state: GeneralPageState? = null

    override fun getDisplayName(): String = "通用"

    override fun createComponent(): JComponent {
        val page = GeneralPageState(GeneralSettings.getInstance().chatFontScale)
        state = page
        return jewelSettingsPanel { GeneralPage(page) }
    }

    override fun isModified(): Boolean = false

    override fun apply() = Unit

    override fun reset() {
        state?.scale = GeneralSettings.getInstance().chatFontScale
    }
}

/** 改字号：收敛到区间、写回配置（已打开的对话面板会立刻重组）。 */
private fun GeneralPageState.setScale(value: Float) {
    scale = GeneralSettings.normalizeChatFontScale(value)
    GeneralSettings.getInstance().updateChatFontScale(scale)
}

@Composable
private fun GeneralPage(page: GeneralPageState) {
    SettingsPage {
        PageDescription("与具体模型无关的界面偏好，调整后立即生效。")

        SectionHeader("对话页面")
        FormRow(
            "字体大小:",
            hint = "对话页面的整体字号（正文、输入框、工具卡片、计划列表一起缩放），" +
                "不影响 IDE 其它界面与本设置页；间距等布局尺寸也随之保持观感不变。",
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SecondaryButton(
                    "−",
                    enabled = page.scale > GeneralSettings.MIN_CHAT_FONT_SCALE,
                ) {
                    page.setScale(page.scale - GeneralSettings.CHAT_FONT_SCALE_STEP)
                }
                HGap(8.dp)
                BasicText(
                    text = "${(page.scale * 100).roundToInt()}%",
                    style = TextStyle(fontSize = 12.sp, color = settingsText),
                    modifier = Modifier.width(44.dp),
                )
                HGap(8.dp)
                SecondaryButton(
                    "+",
                    enabled = page.scale < GeneralSettings.MAX_CHAT_FONT_SCALE,
                ) {
                    page.setScale(page.scale + GeneralSettings.CHAT_FONT_SCALE_STEP)
                }
                HGap(16.dp)
                SecondaryButton("恢复默认") { page.setScale(GeneralSettings.DEFAULT_CHAT_FONT_SCALE) }
            }
        }

        // 设置对话框是模态的，调的时候看不到后面的对话面板；这里按同一套基准字号预览，
        // 省得反复关掉再打开。基准值直接引用对话页面自己的常量，不会两边跑偏。
        FormRow("预览:", hint = "正文与元信息两档字号的实际比例。") {
            Column {
                BasicText(
                    text = "这是对话正文的显示效果，字号随上面的设置一起变化。",
                    style = TextStyle(
                        fontSize = (CHAT_BODY_FONT_SIZE * page.scale).sp,
                        lineHeight = (CHAT_BODY_LINE_HEIGHT * page.scale).sp,
                        color = settingsText,
                    ),
                )
                Spacer(Modifier.height(4.dp))
                BasicText(
                    text = "计划 5/11 · 工具调用结果等次要信息",
                    style = TextStyle(fontSize = (CHAT_META_FONT_SIZE * page.scale).sp, color = settingsMuted),
                )
            }
        }
    }
}
