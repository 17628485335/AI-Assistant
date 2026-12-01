package com.example.ide.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ide.agent.AgentPoolService
import com.example.ide.settings.ui.FormRow
import com.example.ide.settings.ui.HGap
import com.example.ide.settings.ui.HintText
import com.example.ide.settings.ui.NarrowField
import com.example.ide.settings.ui.PageDescription
import com.example.ide.settings.ui.PrimaryButton
import com.example.ide.settings.ui.RowTexts
import com.example.ide.settings.ui.SecondaryButton
import com.example.ide.settings.ui.SectionHeader
import com.example.ide.settings.ui.Separator
import com.example.ide.settings.ui.SettingsPage
import com.example.ide.settings.ui.SettingsRow
import com.example.ide.settings.ui.SettingsTextField
import com.example.ide.settings.ui.jewelSettingsPanel
import com.example.ide.settings.ui.settingsAccent
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.project.ProjectManager
import javax.swing.JComponent

/** 推理强度可选值：默认 high；`off` 表示请求里不带 `reasoning` 字段。 */
private val REASONING_EFFORTS = listOf(
    "high" to "高",
    "medium" to "中",
    "low" to "低",
    "off" to "关闭",
)

/** 一个模型的可编辑副本：页面里所有改动先落在这里，Apply 时再写回配置。 */
private class ModelDraft(
    displayName: String = "",
    name: String = "",
    apiKey: String = "",
    baseUrl: String = "https://api.openai.com/v1",
    reasoningEffort: String = "high",
) {
    var displayName by mutableStateOf(displayName)
    var name by mutableStateOf(name)
    var apiKey by mutableStateOf(apiKey)
    var baseUrl by mutableStateOf(baseUrl)
    var reasoningEffort by mutableStateOf(reasoningEffort)
}

private class LlmPageState(settings: LlmSettings.State) {

    val drafts = mutableStateListOf<ModelDraft>()
    var activeIndex by mutableStateOf(0)
    var temperature by mutableStateOf(settings.temperature.toString())
    // 上下文预算跟着对话参数一起放：它只影响「一次对话能装多少」，不是模型身份的一部分。
    var contextLengthK by mutableStateOf(contextLengthInK(settings.contextLength).toString())
    var apiKeyVisible by mutableStateOf(false)

    init {
        load(settings)
    }

    fun load(settings: LlmSettings.State) {
        drafts.clear()
        settings.models.forEach { drafts += ModelDraft(it.displayName, it.name, it.apiKey, it.baseUrl, it.reasoningEffort) }
        val index = drafts.indexOfFirst { it.displayName == settings.activeModelName }
        activeIndex = if (index >= 0) index else if (drafts.isNotEmpty()) 0 else -1
        temperature = settings.temperature.toString()
        contextLengthK = contextLengthInK(settings.contextLength).toString()
    }

    fun addModel() {
        drafts += ModelDraft(displayName = "模型 ${drafts.size + 1}", name = "model-${drafts.size + 1}")
        activeIndex = drafts.lastIndex
        apiKeyVisible = false
    }

    fun removeActive() {
        val index = activeIndex
        if (index !in drafts.indices) return
        drafts.removeAt(index)
        activeIndex = if (drafts.isEmpty()) -1 else minOf(index, drafts.lastIndex)
        apiKeyVisible = false
    }

    fun readTemperature(): Double = (temperature.trim().toDoubleOrNull() ?: 0.7).coerceIn(0.0, 2.0)

    fun readContextLength(): Int =
        ((contextLengthK.trim().toIntOrNull() ?: 256) * 1000).coerceAtLeast(1000)

    fun isDirty(settings: LlmSettings.State): Boolean {
        if (drafts.size != settings.models.size) return true
        drafts.forEachIndexed { index, draft ->
            val origin = settings.models[index]
            if (draft.displayName != origin.displayName ||
                draft.name != origin.name ||
                draft.apiKey != origin.apiKey ||
                draft.baseUrl != origin.baseUrl ||
                draft.reasoningEffort != origin.reasoningEffort
            ) {
                return true
            }
        }
        if (readTemperature() != settings.temperature) return true
        if (readContextLength() != settings.contextLength) return true
        return activeName() != settings.activeModelName
    }

    fun activeName(): String = drafts.getOrNull(activeIndex)?.displayName.orEmpty()
}

/** 「模型设置」页：Compose + Jewel 渲染，编辑模型列表、密钥与对话参数。 */
class LlmConfigurable : Configurable {

    private var state: LlmPageState? = null

    override fun getDisplayName(): String = "模型设置"

    override fun createComponent(): JComponent {
        val page = LlmPageState(LlmSettings.getInstance().settings)
        state = page
        return jewelSettingsPanel { LlmPage(page) }
    }

    override fun isModified(): Boolean {
        val page = state ?: return false
        return page.isDirty(LlmSettings.getInstance().settings)
    }

    override fun apply() {
        val page = state ?: return
        persistModels(page)
    }

    override fun reset() {
        state?.load(LlmSettings.getInstance().settings)
    }
}

/** 上下文长度以 K（1000 token）为单位展示：输入 256 就是 256000 token。 */
private fun contextLengthInK(tokens: Int): Int = (tokens + 500) / 1000

/** 把页面编辑态写回配置，并同步回页面（名称补全后的结果要立刻可见）。 */
private fun persistModels(page: LlmPageState) {
    val settings = LlmSettings.getInstance().settings
    settings.models.clear()
    page.drafts.forEachIndexed { index, draft ->
        settings.models += LlmSettings.ModelProfile().apply {
            displayName = draft.displayName.trim().ifEmpty { draft.name.trim().ifEmpty { "模型 ${index + 1}" } }
            name = draft.name.trim().ifEmpty { displayName }
            apiKey = draft.apiKey.trim()
            baseUrl = draft.baseUrl.trim().ifEmpty { "https://api.openai.com/v1" }
            // 空串/auto 只可能来自旧数据（已统一升级为 high），这里兼作兜底。
            reasoningEffort = draft.reasoningEffort.trim().lowercase().ifEmpty { "high" }
        }
    }
    val active = settings.models.getOrNull(page.activeIndex) ?: settings.models.firstOrNull()
    settings.activeModelName = active?.displayName.orEmpty()
    settings.temperature = page.readTemperature()
    settings.contextLength = page.readContextLength()
    page.load(settings)
    ProjectManager.getInstance().openProjects.forEach { project ->
        project.getService(AgentPoolService::class.java)?.invalidate()
    }
}

@Composable
private fun LlmPage(page: LlmPageState) {
    SettingsPage {
        PageDescription("为 Praxis 选择对话使用的模型，并维护对应的 API 密钥与对话参数。")

        SectionHeader("模型列表")
        if (page.drafts.isEmpty()) {
            HintText("还没有模型，点击下方「新增」创建一个。")
        } else {
            page.drafts.forEachIndexed { index, draft ->
                SettingsRow(selected = index == page.activeIndex, onClick = { page.activeIndex = index }) {
                    RowTexts(
                        title = draft.displayName.ifBlank { "未命名模型" },
                        subtitle = draft.name.ifBlank { "未设置模型名称" },
                        modifier = Modifier.weight(1f),
                    )
                    if (index == page.activeIndex) {
                        BasicText(text = "当前", style = TextStyle(fontSize = 11.sp, color = settingsAccent))
                    }
                }
                Separator()
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SecondaryButton("新增") { page.addModel() }
            HGap(8.dp)
            SecondaryButton("删除", enabled = page.activeIndex in page.drafts.indices) { page.removeActive() }
            HGap(8.dp)
            PrimaryButton("保存") { persistModels(page) }
        }

        SectionHeader("模型配置")
        val current = page.drafts.getOrNull(page.activeIndex)
        if (current == null) {
            HintText("请先新增或选择一个模型。")
        } else {
            FormRow("显示名称:", hint = "该模型在对话界面中显示的名称，便于区分") {
                SettingsTextField(
                    value = current.displayName,
                    onValueChange = { current.displayName = it },
                    modifier = Modifier.width(320.dp),
                )
            }
            FormRow("模型名称:", hint = "API 请求中的 model 参数，例如 gpt-4o-mini、deepseek-chat") {
                SettingsTextField(
                    value = current.name,
                    onValueChange = { current.name = it },
                    modifier = Modifier.width(320.dp),
                )
            }
            FormRow("API Key:", hint = "该模型对应服务的密钥，默认以掩码显示") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SettingsTextField(
                        value = current.apiKey,
                        onValueChange = { current.apiKey = it },
                        modifier = Modifier.width(320.dp),
                        placeholder = "sk-...",
                        password = !page.apiKeyVisible,
                    )
                    HGap(8.dp)
                    SecondaryButton(if (page.apiKeyVisible) "隐藏" else "显示") {
                        page.apiKeyVisible = !page.apiKeyVisible
                    }
                }
            }
            FormRow("Base URL:", hint = "OpenAI 兼容接口根地址，例如 https://api.deepseek.com/v1") {
                SettingsTextField(
                    value = current.baseUrl,
                    onValueChange = { current.baseUrl = it },
                    modifier = Modifier.width(320.dp),
                )
            }
            FormRow(
                "推理强度:",
                hint = "对应请求里的 reasoning.effort，默认「高」。混合思考模型（如 DeepSeek 的 flash 版）默认只回正文，" +
                    "只有带上这个字段才会流式返回思考过程；网关不认识它时会自动去掉重试并在本次会话记住，不会报错。" +
                    "选「关闭」则不发该字段，聊天里不会出现「深度思考」。",
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    REASONING_EFFORTS.forEach { (value, label) ->
                        if (current.reasoningEffort == value) {
                            PrimaryButton(label) { current.reasoningEffort = value }
                        } else {
                            SecondaryButton(label) { current.reasoningEffort = value }
                        }
                        HGap(6.dp)
                    }
                }
            }
        }

        SectionHeader("对话参数")
        HintText(
            "上下文长度决定窗口预算：进度环、预算与压缩阈值都用它换算；历史不会按长度裁剪，" +
                "只在实测占用超过窗口 90% 时把较早轮次摘要成一段（保留最近 2 轮原文）。",
        )
        FormRow("Temperature:", hint = "取值 0.0 - 2.0，越大回复越随机") {
            NarrowField {
                SettingsTextField(
                    value = page.temperature,
                    onValueChange = { page.temperature = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        FormRow("上下文长度 (K):", hint = "模型上下文窗口大小，单位 K（1 K = 1000 token），默认 256K") {
            NarrowField {
                SettingsTextField(
                    value = page.contextLengthK,
                    onValueChange = { page.contextLengthK = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
