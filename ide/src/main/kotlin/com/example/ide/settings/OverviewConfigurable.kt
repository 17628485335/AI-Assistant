package com.example.ide.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ide.settings.ui.PageDescription
import com.example.ide.settings.ui.RowTexts
import com.example.ide.settings.ui.SectionHeader
import com.example.ide.settings.ui.Separator
import com.example.ide.settings.ui.SettingsPage
import com.example.ide.settings.ui.SettingsRow
import com.example.ide.settings.ui.jewelSettingsPanel
import com.example.ide.settings.ui.settingsMuted
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.ProjectManager
import javax.swing.JComponent

/** 「个人设置」首页：列出各个子设置页的入口。 */
class OverviewConfigurable : Configurable {

    override fun getDisplayName(): String = "个人设置"

    override fun createComponent(): JComponent = jewelSettingsPanel { OverviewPage() }

    override fun isModified(): Boolean = false

    override fun apply() = Unit

    override fun reset() = Unit
}

private class OverviewEntry(
    val title: String,
    val description: String,
    val configurable: Class<out Configurable>,
)

private val overviewEntries = listOf(
    OverviewEntry(
        title = "通用",
        description = "调整对话页面的整体字体大小等界面偏好",
        configurable = GeneralConfigurable::class.java,
    ),
    OverviewEntry(
        title = "模型设置",
        description = "选择默认使用的模型，管理模型名称与 API Key",
        configurable = LlmConfigurable::class.java,
    ),
    OverviewEntry(
        title = "提示词",
        description = "维护角色设定、沟通规则、编码规范与模式策略",
        configurable = PromptConfigurable::class.java,
    ),
    OverviewEntry(
        title = "联网搜索",
        description = "配置 DeepSeek 搜索 Key，让 AI 在对话中联网检索",
        configurable = SearchConfigurable::class.java,
    ),
    OverviewEntry(
        title = "记忆",
        description = "维护长期记忆，管理参与对话的项目知识",
        configurable = MemoryConfigurable::class.java,
    ),
)

@Composable
private fun OverviewPage() {
    SettingsPage {
        PageDescription("管理账号信息及 AI 功能的个性化配置。")
        SectionHeader("AI 功能")
        overviewEntries.forEach { entry ->
            SettingsRow(onClick = { openPage(entry.configurable) }) {
                RowTexts(entry.title, entry.description, Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                BasicText(text = "›", style = TextStyle(fontSize = 15.sp, color = settingsMuted))
            }
            Separator()
        }
        Spacer(Modifier.height(8.dp))
    }
}

private fun openPage(configurable: Class<out Configurable>) {
    val project = ProjectManager.getInstance().openProjects.firstOrNull()
    ShowSettingsUtil.getInstance().showSettingsDialog(project, configurable)
}
