package com.example.ide.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.example.ide.agent.AgentPoolService
import com.example.ide.settings.ui.FormRow
import com.example.ide.settings.ui.NarrowField
import com.example.ide.settings.ui.PageDescription
import com.example.ide.settings.ui.SectionHeader
import com.example.ide.settings.ui.SettingsPage
import com.example.ide.settings.ui.SettingsTextField
import com.example.ide.settings.ui.jewelSettingsPanel
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.project.ProjectManager
import javax.swing.JComponent

/** 页面编辑态：Compose 状态，对话框通过 [ContextConfigurable] 的 Swing 钩子读写。 */
private class ContextPageState(settings: LlmSettings.State) {
    var contextLengthK by mutableStateOf(contextLengthInK(settings.contextLength).toString())
    var reserve by mutableStateOf(settings.reserveForAnswer.toString())
    var charsPerToken by mutableStateOf(settings.charsPerToken.toString())

    fun readContextLength(): Int =
        ((contextLengthK.trim().toIntOrNull() ?: 256) * 1000).coerceAtLeast(1000)

    fun readReserve(): Int = (reserve.trim().toIntOrNull() ?: 1024).coerceAtLeast(0)

    fun readCharsPerToken(): Int = (charsPerToken.trim().toIntOrNull() ?: 4).coerceIn(1, 16)
}

private fun contextLengthInK(tokens: Int): Int = (tokens + 500) / 1000

/** 「上下文」设置页：Compose + Jewel 渲染，读写仍然走 [LlmSettings]。 */
class ContextConfigurable : Configurable {

    private var state: ContextPageState? = null

    override fun getDisplayName(): String = "上下文"

    override fun createComponent(): JComponent {
        val page = ContextPageState(LlmSettings.getInstance().settings)
        state = page
        return jewelSettingsPanel { ContextPage(page) }
    }

    override fun isModified(): Boolean {
        val page = state ?: return false
        val settings = LlmSettings.getInstance().settings
        return page.readContextLength() != settings.contextLength ||
            page.readReserve() != settings.reserveForAnswer ||
            page.readCharsPerToken() != settings.charsPerToken
    }

    override fun apply() {
        val page = state ?: return
        val settings = LlmSettings.getInstance().settings
        settings.contextLength = page.readContextLength()
        settings.reserveForAnswer = page.readReserve()
        settings.charsPerToken = page.readCharsPerToken()
        invalidateAgents()
    }

    override fun reset() {
        val page = state ?: return
        val settings = LlmSettings.getInstance().settings
        page.contextLengthK = contextLengthInK(settings.contextLength).toString()
        page.reserve = settings.reserveForAnswer.toString()
        page.charsPerToken = settings.charsPerToken.toString()
    }

    private fun invalidateAgents() {
        ProjectManager.getInstance().openProjects.forEach { project ->
            project.getService(AgentPoolService::class.java)?.invalidate()
        }
    }
}

@Composable
private fun ContextPage(page: ContextPageState) {
    SettingsPage {
        PageDescription("控制对话上下文的容量与裁剪策略，超出预算时会自动移除最早的消息。")
        SectionHeader("上下文预算")
        FormRow("上下文长度 (K):", hint = "模型上下文窗口大小，单位 K（1 K = 1000 token），默认 256K") {
            NarrowField {
                SettingsTextField(
                    value = page.contextLengthK,
                    onValueChange = { page.contextLengthK = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        FormRow("预留回复 Token:", hint = "为模型回复预留的 token 数，默认 1024") {
            NarrowField {
                SettingsTextField(
                    value = page.reserve,
                    onValueChange = { page.reserve = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        FormRow("每 Token 字符数:", hint = "中文约 1~2 字符/token，英文约 4 字符/token，默认 4") {
            NarrowField {
                SettingsTextField(
                    value = page.charsPerToken,
                    onValueChange = { page.charsPerToken = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
