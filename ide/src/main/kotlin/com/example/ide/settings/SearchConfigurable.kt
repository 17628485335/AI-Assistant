package com.example.ide.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.ide.agent.AgentPoolService
import com.example.ide.settings.ui.FormRow
import com.example.ide.settings.ui.HGap
import com.example.ide.settings.ui.PageDescription
import com.example.ide.settings.ui.PrimaryButton
import com.example.ide.settings.ui.SecondaryButton
import com.example.ide.settings.ui.SectionHeader
import com.example.ide.settings.ui.SettingsPage
import com.example.ide.settings.ui.SettingsTextField
import com.example.ide.settings.ui.jewelSettingsPanel
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.project.ProjectManager
import javax.swing.JComponent

private class SearchPageState(initialKey: String) {
    var apiKey by mutableStateOf(initialKey)
    var visible by mutableStateOf(false)
}

/** 「联网搜索」设置页：Compose + Jewel 渲染。 */
class SearchConfigurable : Configurable {

    private var state: SearchPageState? = null

    override fun getDisplayName(): String = "联网搜索"

    override fun createComponent(): JComponent {
        val page = SearchPageState(LlmSettings.getInstance().settings.tavilyApiKey)
        state = page
        return jewelSettingsPanel { SearchPage(page) }
    }

    override fun isModified(): Boolean {
        val page = state ?: return false
        return page.apiKey.trim() != LlmSettings.getInstance().settings.tavilyApiKey
    }

    override fun apply() {
        val page = state ?: return
        persistTavilyKey(page.apiKey)
    }

    override fun reset() {
        val page = state ?: return
        page.apiKey = LlmSettings.getInstance().settings.tavilyApiKey
    }
}

private fun persistTavilyKey(value: String) {
    LlmSettings.getInstance().settings.tavilyApiKey = value.trim()
    ProjectManager.getInstance().openProjects.forEach { project ->
        project.getService(AgentPoolService::class.java)?.invalidate()
    }
}

@Composable
private fun SearchPage(page: SearchPageState) {
    SettingsPage {
        PageDescription("配置网页搜索能力，让 AI 在对话中可以联网获取最新资料。")
        SectionHeader("Tavily 配置")
        FormRow("Tavily Key:", hint = "用于 web_search 工具，可从 tavily.com 获取；点击「保存」后立即生效。") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SettingsTextField(
                    value = page.apiKey,
                    onValueChange = { page.apiKey = it },
                    modifier = Modifier.width(320.dp),
                    placeholder = "tvly-...",
                    password = !page.visible,
                )
                HGap(8.dp)
                SecondaryButton(if (page.visible) "隐藏" else "显示") { page.visible = !page.visible }
                HGap(8.dp)
                PrimaryButton("保存") { persistTavilyKey(page.apiKey) }
            }
        }
    }
}
