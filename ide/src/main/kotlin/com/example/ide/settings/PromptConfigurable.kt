package com.example.ide.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ide.agent.AgentPoolService
import com.example.ide.context.SystemPromptBuilder
import com.example.ide.context.TurnContextBuilder
import com.example.ide.settings.ui.FormRow
import com.example.ide.settings.ui.HGap
import com.example.ide.settings.ui.HintText
import com.example.ide.settings.ui.PageDescription
import com.example.ide.settings.ui.PrimaryButton
import com.example.ide.settings.ui.SecondaryButton
import com.example.ide.settings.ui.SectionHeader
import com.example.ide.settings.ui.Separator
import com.example.ide.settings.ui.SettingsPage
import com.example.ide.settings.ui.SettingsTextArea
import com.example.ide.settings.ui.WarningBanner
import com.example.ide.settings.ui.jewelSettingsPanel
import com.example.ide.settings.ui.settingsBorder
import com.example.ide.settings.ui.settingsMuted
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.project.ProjectManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import javax.swing.JComponent

/**
 * 系统提示词的编辑态。
 *
 * 七段可编辑内容各自独立，页面里每段都有自己的「保存 / 恢复默认」，
 * 与对话框的 Apply / Reset 互不影响；turn_context 由 [TurnContextBuilder] 动态生成，不在此维护。
 */
private class PromptPageState(settings: LlmSettings.State) {
    var role by mutableStateOf(settings.promptRole)
    var communicationRules by mutableStateOf(settings.promptCommunicationRules)
    var codingRules by mutableStateOf(settings.promptCodingAndToolRules)
    var modePolicy by mutableStateOf(settings.promptModePolicy)
    var safetyAndBoundaries by mutableStateOf(settings.promptSafetyAndBoundaries)
    var contextAndTokenDiscipline by mutableStateOf(settings.promptContextAndTokenDiscipline)
    var outputFormat by mutableStateOf(settings.promptOutputFormat)

    fun load(settings: LlmSettings.State) {
        role = settings.promptRole
        communicationRules = settings.promptCommunicationRules
        codingRules = settings.promptCodingAndToolRules
        modePolicy = settings.promptModePolicy
        safetyAndBoundaries = settings.promptSafetyAndBoundaries
        contextAndTokenDiscipline = settings.promptContextAndTokenDiscipline
        outputFormat = settings.promptOutputFormat
    }

    fun isDirty(settings: LlmSettings.State): Boolean =
        role != settings.promptRole ||
            communicationRules != settings.promptCommunicationRules ||
            codingRules != settings.promptCodingAndToolRules ||
            modePolicy != settings.promptModePolicy ||
            safetyAndBoundaries != settings.promptSafetyAndBoundaries ||
            contextAndTokenDiscipline != settings.promptContextAndTokenDiscipline ||
            outputFormat != settings.promptOutputFormat

    fun valueOf(field: PromptFieldSpec): String = when (field) {
        PromptFieldSpec.Role -> role
        PromptFieldSpec.CommunicationRules -> communicationRules
        PromptFieldSpec.CodingRules -> codingRules
        PromptFieldSpec.ModePolicy -> modePolicy
        PromptFieldSpec.SafetyAndBoundaries -> safetyAndBoundaries
        PromptFieldSpec.ContextAndTokenDiscipline -> contextAndTokenDiscipline
        PromptFieldSpec.OutputFormat -> outputFormat
    }

    fun update(field: PromptFieldSpec, value: String) {
        when (field) {
            PromptFieldSpec.Role -> role = value
            PromptFieldSpec.CommunicationRules -> communicationRules = value
            PromptFieldSpec.CodingRules -> codingRules = value
            PromptFieldSpec.ModePolicy -> modePolicy = value
            PromptFieldSpec.SafetyAndBoundaries -> safetyAndBoundaries = value
            PromptFieldSpec.ContextAndTokenDiscipline -> contextAndTokenDiscipline = value
            PromptFieldSpec.OutputFormat -> outputFormat = value
        }
    }
}

/** 七个可编辑提示词字段的静态描述，避免页面里出现重复的标签/说明字面量。 */
private enum class PromptFieldSpec(
    val title: String,
    val hint: String,
    val defaultValue: String,
) {
    Role(
        title = "角色:",
        hint = "role：定义 Praxis 的身份、职责与能力边界，作为系统提示词的起始部分。",
        defaultValue = LlmSettings.State.DEFAULT_ROLE,
    ),
    CommunicationRules(
        title = "沟通规则:",
        hint = "communication_rules：约束回复语言、结构与表达方式，例如先结论后解释、不编造事实。",
        defaultValue = LlmSettings.State.DEFAULT_COMMUNICATION_RULES,
    ),
    CodingRules(
        title = "编码与工具规则:",
        hint = "coding_and_tool_rules：约束写代码与调用工具的方式，例如先读文件、最小改动、变更后可验证。",
        defaultValue = LlmSettings.State.DEFAULT_CODING_AND_TOOL_RULES,
    ),
    ModePolicy(
        title = "模式策略:",
        hint = "mode_policy：定义对话模式与编辑模式下的行为差异，以及需要确认的高风险操作。",
        defaultValue = LlmSettings.State.DEFAULT_MODE_POLICY,
    ),
    SafetyAndBoundaries(
        title = "安全与边界:",
        hint = "safety_and_boundaries：约束可协助的范围与破坏性操作的确认流程，例如不泄露密钥、改动前等待确认。",
        defaultValue = LlmSettings.State.DEFAULT_SAFETY_AND_BOUNDARIES,
    ),
    ContextAndTokenDiscipline(
        title = "上下文与 token 纪律:",
        hint = "context_and_token_discipline：约束读取与引用方式，例如只读必要行范围、历史过长时保留最新结论。",
        defaultValue = LlmSettings.State.DEFAULT_CONTEXT_AND_TOKEN_DISCIPLINE,
    ),
    OutputFormat(
        title = "输出格式:",
        hint = "output_format：约束回复结构，例如结论先行、代码块标注语言与文件路径；改动文件由工具卡片展示，回复中不逐文件罗列。",
        defaultValue = LlmSettings.State.DEFAULT_OUTPUT_FORMAT,
    ),
}

/** 「提示词」设置页：Compose + Jewel 渲染。 */
class PromptConfigurable : Configurable {

    private var state: PromptPageState? = null

    override fun getDisplayName(): String = "提示词"

    override fun createComponent(): JComponent {
        val page = PromptPageState(LlmSettings.getInstance().settings)
        state = page
        return jewelSettingsPanel { PromptPage(page) }
    }

    override fun isModified(): Boolean {
        val page = state ?: return false
        return page.isDirty(LlmSettings.getInstance().settings)
    }

    override fun apply() {
        val page = state ?: return
        val settings = LlmSettings.getInstance().settings
        PromptFieldSpec.entries.forEach { field -> writePromptField(settings, field, page.valueOf(field)) }
        // 对话框的「应用」可能一次改了多段，同样需要重建静态提示词缓存。
        SystemPromptBuilder.invalidate()
        invalidateAgents()
    }

    override fun reset() {
        state?.load(LlmSettings.getInstance().settings)
    }
}

/** 把单个字段写入持久化配置（供页面内的「保存」按钮使用）。 */
private fun persistPromptField(field: PromptFieldSpec, value: String) {
    writePromptField(LlmSettings.getInstance().settings, field, value)
    // 保存后立刻丢弃静态提示词缓存，下一轮请求即使用新内容重建。
    SystemPromptBuilder.invalidate()
    invalidateAgents()
}

private fun writePromptField(settings: LlmSettings.State, field: PromptFieldSpec, value: String) {
    when (field) {
        PromptFieldSpec.Role -> settings.promptRole = value
        PromptFieldSpec.CommunicationRules -> settings.promptCommunicationRules = value
        PromptFieldSpec.CodingRules -> settings.promptCodingAndToolRules = value
        PromptFieldSpec.ModePolicy -> settings.promptModePolicy = value
        PromptFieldSpec.SafetyAndBoundaries -> settings.promptSafetyAndBoundaries = value
        PromptFieldSpec.ContextAndTokenDiscipline -> settings.promptContextAndTokenDiscipline = value
        PromptFieldSpec.OutputFormat -> settings.promptOutputFormat = value
    }
}

private fun invalidateAgents() {
    ProjectManager.getInstance().openProjects.forEach { project ->
        project.getService(AgentPoolService::class.java)?.invalidate()
    }
}

@Composable
private fun PromptPage(page: PromptPageState) {
    SettingsPage {
        WarningBanner(
            "请确保你完全知道自己在做什么再修改本页面内容。这些提示词会直接决定模型每一轮的行为，" +
                "改错可能导致工具调用失败、输出异常或误改代码。",
        )
        Spacer(Modifier.height(12.dp))
        PageDescription(
            "维护 Praxis 的系统提示词：可编辑的七段按顺序拼接后随每次对话发送，" +
                "轮次上下文由程序动态生成。",
        )
        SectionHeader("提示词内容")
        val fields = PromptFieldSpec.entries
        fields.forEachIndexed { index, field ->
            FormRow(label = field.title) {
                SettingsTextArea(
                    value = page.valueOf(field),
                    onValueChange = { page.update(field, it) },
                    minHeight = 96.dp,
                )
                Spacer(Modifier.height(8.dp))
                // 说明文字与操作按钮同一行：说明占满剩余宽度，按钮固定贴右，
                // 避免每个字段下面竖着叠两行（说明 + 按钮）显得零碎。
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HintText(field.hint, Modifier.weight(1f))
                    HGap(16.dp)
                    PrimaryButton("保存") { persistPromptField(field, page.valueOf(field)) }
                    HGap(8.dp)
                    SecondaryButton("恢复默认") {
                        page.update(field, field.defaultValue)
                        persistPromptField(field, field.defaultValue)
                    }
                }
            }
            if (index != fields.lastIndex) {
                Spacer(Modifier.height(2.dp))
                Separator()
                Spacer(Modifier.height(2.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        // 粗略按 4 字符/token 估算：系统提示词越长，留给历史消息的预算越少。
        val promptChars = fields.sumOf { page.valueOf(it).length }
        HintText(
            "当前提示词共 $promptChars 字符（约 ${promptChars / 4} token）。" +
                "系统提示词过长会挤压历史消息预算，建议控制在 4000 字符以内。",
        )
        Spacer(Modifier.height(2.dp))
        Separator()
        Spacer(Modifier.height(6.dp))
        SectionHeader("轮次上下文")
        HintText(
            "turn_context 不落盘、不可编辑：每轮对话开始时由程序根据当前时间、工程、" +
                "打开的文件与上下文预算动态生成，下面的预览即当前环境下的实际内容。" +
                "其中 Git Branch / Dirty Files 需要工程位于 git 仓库内，" +
                "Mentioned Files 只在提问里用 @ 引用文件时才出现（预览无输入，因此不含该项）。",
        )
        Spacer(Modifier.height(6.dp))
        BasicText("当前环境生成结果", style = TextStyle(fontSize = 11.sp, color = settingsMuted))
        Spacer(Modifier.height(4.dp))
        TurnContextPreview()
        Spacer(Modifier.height(12.dp))
        BasicText("字段齐全的示例", style = TextStyle(fontSize = 11.sp, color = settingsMuted))
        Spacer(Modifier.height(4.dp))
        ReadOnlyBlock(TurnContextExample)
    }
}

/**
 * 完整示例：包含当前环境里可能缺失的 Git Branch / Dirty Files 与 Mentioned Files，
 * 用于说明字段顺序与取值格式，与实际生成结果无关。
 */
private val TurnContextExample = """
    <turn_context>
    - Mode: craft
    - Working Directory (cwd): /Users/jay/IdeaProjects/duplicate/untitled_plugin
    - OS / Shell: macOS 15.6 / zsh
    - Date: 2026-11-29
    - Git Branch: main (2 modified files)
    - Dirty Files:
      - ide/src/main/kotlin/com/example/ide/chat/ChatComposePanel.kt
      - ide/src/main/kotlin/com/example/ide/context/TurnContextBuilder.kt
    - Project SDK / Build: Java 21 (Gradle)
    - Active File: ide/src/main/kotlin/com/example/ide/chat/ChatComposePanel.kt (Line 516)
    - Open Tabs:
      - ide/src/main/kotlin/com/example/ide/settings/PromptConfigurable.kt
      - ide/src/main/kotlin/com/example/ide/context/TurnContextBuilder.kt
    - Diagnostics in Active File:
      - [Line 516] warning: Variable 'round' is never used
    - Selected Code (Lines 58-64):
    ```kotlin
    appendField(sb, "Mode", options.mode)
    appendField(sb, "Working Directory (cwd)", project?.basePath)
    appendField(sb, "OS / Shell", osAndShell())
    ```
    - Mentioned Files:
      - ide/src/main/kotlin/com/example/ide/context/TurnContextBuilder.kt
    </turn_context>
""".trimIndent()

/** 只读文本块：灰底细边框，没有输入框语义。 */
@Composable
private fun ReadOnlyBlock(text: String) {
    val shape = RoundedCornerShape(4.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(settingsBorder.copy(alpha = 0.18f))
            .border(1.dp, settingsBorder, shape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        BasicText(
            text = text,
            style = TextStyle(fontSize = 11.sp, lineHeight = 17.sp, color = settingsMuted),
        )
    }
}

/** 预览刷新间隔：关闭设置页后协程自动取消。 */
private const val PREVIEW_REFRESH_MS = 3_000L

/** turn_context 的只读预览：纯展示，没有输入框，内容全部来自 [TurnContextBuilder]。 */
@Composable
private fun TurnContextPreview() {
    val project = ProjectManager.getInstance().openProjects.firstOrNull()
    // 生成过程要读编辑器快照、执行 git status，放到 IO 线程避免卡住设置页；
    // 定时重建，切文件 / 移动光标 / 改代码后预览会跟着更新。
    val generated by produceState(initialValue = "", project) {
        while (true) {
            value = withContext(Dispatchers.IO) { TurnContextBuilder.build(project) }
            delay(PREVIEW_REFRESH_MS)
        }
    }
    ReadOnlyBlock(generated.ifBlank { "正在生成…" })
}
