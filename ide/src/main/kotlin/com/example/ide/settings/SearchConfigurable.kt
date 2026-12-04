package com.example.ide.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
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
import com.example.ide.settings.ui.HintText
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

    /** 已保存的值：保存后用它刷新「当前生效」提示，配置本身不是 Compose 状态。 */
    var persisted by mutableStateOf(initialKey)
    var visible by mutableStateOf(false)
}

/** 「联网搜索」设置页：Compose + Jewel 渲染，走 DeepSeek 官方搜索接口。 */
class SearchConfigurable : Configurable {

    private var state: SearchPageState? = null

    override fun getDisplayName(): String = "联网搜索"

    override fun createComponent(): JComponent {
        val page = SearchPageState(LlmSettings.getInstance().settings.searchApiKey)
        state = page
        return jewelSettingsPanel { SearchPage(page) }
    }

    override fun isModified(): Boolean {
        val page = state ?: return false
        return page.apiKey.trim() != LlmSettings.getInstance().settings.searchApiKey.trim()
    }

    override fun apply() {
        state?.let { persistSearchKey(it) }
    }

    override fun reset() {
        val page = state ?: return
        page.apiKey = LlmSettings.getInstance().settings.searchApiKey
        page.persisted = page.apiKey
    }
}

private fun persistSearchKey(page: SearchPageState) {
    val value = page.apiKey.trim()
    LlmSettings.getInstance().settings.searchApiKey = value
    page.persisted = value
    // 工具表里的 Key 是建 agent 时注入的，改完必须让缓存失效，下一轮才会用新值。
    ProjectManager.getInstance().openProjects.forEach { project ->
        project.getService(AgentPoolService::class.java)?.invalidate()
    }
}

@Composable
private fun SearchPage(page: SearchPageState) {
    val settings = LlmSettings.getInstance().settings
    SettingsPage {
        PageDescription("使用 DeepSeek 官方搜索接口（POST https://api.deepseek.com/v1/tools/search）联网检索，让 AI 在对话中获取最新资料。")
        SectionHeader("DeepSeek 搜索")
        FormRow(
            "API Key:",
            hint = "留空即复用「模型设置」里 DeepSeek 模型的 API Key（搜索与对话共用同一账号）；" +
                "只有搜索需要独立账号时才单独填写，可从 platform.deepseek.com 获取。点击「保存」后立即生效。",
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SettingsTextField(
                    value = page.apiKey,
                    onValueChange = { page.apiKey = it },
                    modifier = Modifier.width(320.dp),
                    placeholder = "留空则复用模型 Key",
                    password = !page.visible,
                )
                HGap(8.dp)
                SecondaryButton(if (page.visible) "隐藏" else "显示") { page.visible = !page.visible }
                HGap(8.dp)
                PrimaryButton("保存") { persistSearchKey(page) }
            }
        }
        Spacer(Modifier.height(6.dp))
        HintText(effectiveKeyHint(page, settings))
    }
}

/** 说明当前走的是哪份 Key：单独配置 / 复用模型 / 未配置。 */
private fun effectiveKeyHint(page: SearchPageState, settings: LlmSettings.State): String = when {
    page.persisted.isNotBlank() -> "当前生效：本页单独配置的 Key。"
    settings.effectiveSearchApiKey().isNotBlank() ->
        "当前生效：复用模型「${settings.getActiveModel().displayName}」的 Key。"
    else ->
        "当前未生效：请在上方填写 DeepSeek API Key，或把模型设置为 DeepSeek 后复用它的 Key。"
}
