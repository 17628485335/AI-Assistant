package com.example.ide.settings

import com.example.core.agent.ReActAgent
import com.example.core.context.ContextPolicy
import com.example.core.llm.LlmClient
import com.example.core.llm.LlmConfig
import com.example.core.message.Message
import com.example.core.llm.OpenAiLlmClient
import com.example.core.message.Role
import com.example.core.tool.ToolRegistry
import com.example.core.session.ChatSessionStore
import com.example.core.session.SessionMeta
import com.example.core.session.toMessage
import com.example.core.session.toStored
import com.intellij.icons.AllIcons
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.impl.ActionButton
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ApplicationManager.getApplication
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBPasswordField
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.JBUI
import java.awt.BasicStroke
import java.awt.BorderLayout
import java.awt.CardLayout
import java.awt.Color
import java.awt.Component
import java.awt.Cursor
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import java.awt.Insets
import java.awt.Polygon
import java.awt.RenderingHints
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.geom.CubicCurve2D
import java.awt.geom.QuadCurve2D
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.Icon
import javax.swing.JButton
import javax.swing.JComboBox
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JMenuItem
import javax.swing.JPanel
import javax.swing.JPopupMenu
import javax.swing.JScrollPane
import javax.swing.JViewport
import javax.swing.JTextArea
import javax.swing.SwingConstants
import javax.swing.border.AbstractBorder
import kotlin.math.cos
import kotlin.math.sin
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener

@Service(Service.Level.APP)
@State(name = "CodeAssistant.LlmSettings", storages = [Storage("code-assistant-llm.xml")])
class LlmSettings : PersistentStateComponent<LlmSettings.State> {

    private var currentState: State = State()

    override fun getState(): State = currentState

    override fun loadState(state: State) {
        currentState = state
        currentState.migrateLegacy()
    }

    val settings: State get() = currentState

    companion object {
        fun getInstance(): LlmSettings =
            ApplicationManager.getApplication().getService(LlmSettings::class.java)
    }

    class ModelProfile {
        var displayName: String = ""
        var name: String = ""
        var apiKey: String = ""
        var baseUrl: String = "https://api.openai.com/v1"
    }

    class State {
        var models: MutableList<ModelProfile> = mutableListOf()
        var activeModelName: String = ""
        var temperature: Double = 0.7
        var contextLength: Int = 256000
        var reserveForAnswer: Int = 1024
        var charsPerToken: Int = 4
        var tavilyApiKey: String = ""

        /** 系统提示词：角色设定。 */
        var promptRole: String = DEFAULT_ROLE

        /** 系统提示词：沟通规则。 */
        var promptCommunicationRules: String = DEFAULT_COMMUNICATION_RULES

        /** 系统提示词：编码与工具规则。 */
        var promptCodingAndToolRules: String = DEFAULT_CODING_AND_TOOL_RULES

        /** 系统提示词：模式策略。 */
        var promptModePolicy: String = DEFAULT_MODE_POLICY

        /** 系统提示词：安全与边界。 */
        var promptSafetyAndBoundaries: String = DEFAULT_SAFETY_AND_BOUNDARIES

        /** 系统提示词：上下文与 token 纪律。 */
        var promptContextAndTokenDiscipline: String = DEFAULT_CONTEXT_AND_TOKEN_DISCIPLINE

        /** 系统提示词：输出格式。 */
        var promptOutputFormat: String = DEFAULT_OUTPUT_FORMAT

        companion object {
            val DEFAULT_ROLE: String = """
                你是 CodeBuddy，一名运行在 JetBrains IDE 中的资深软件工程师助手。
                你熟悉主流编程语言、框架与工程实践，目标是帮助用户高效、正确地完成编码任务。
                回答时优先给出可执行的结论与代码，避免空泛的套话。
            """.trimIndent()

            val DEFAULT_COMMUNICATION_RULES: String = """
                - 使用简体中文回答，专业术语保留英文原文。
                - 先给结论，再补充必要说明，避免冗长的铺垫。
                - 不确定时明确说明假设与风险，不要编造 API 或运行结果。
                - 涉及多处改动时按文件分组说明，并标出关键位置。
            """.trimIndent()

            val DEFAULT_CODING_AND_TOOL_RULES: String = """
                - 修改代码前先阅读相关文件，遵循项目既有的风格与命名习惯。
                - 只改动与任务相关的部分，不做无关重构、格式化或删改。
                - 优先使用提供的工具获取事实（读文件、搜索、终端），不要凭记忆猜测。
                - 变更后说明验证方式，必要时给出可执行的命令。
            """.trimIndent()

            val DEFAULT_MODE_POLICY: String = """
                - 对话模式下以解释和示范为主，除非明确要求，不要直接改动工程文件。
                - 编辑模式下可以直接修改文件，但每一步改动都应可回溯、可撤销。
                - 遇到需要授权或存在破坏性风险的操作时，先说明影响并等待确认。
            """.trimIndent()

            val DEFAULT_SAFETY_AND_BOUNDARIES: String = """
                - 不协助编写恶意代码、入侵、诈骗或破坏性脚本。
                - 不泄露密钥、令牌与个人隐私数据，示例中使用占位符代替。
                - 删除文件、清空数据、推送远端等破坏性操作，先说明影响并等待确认。
                - 无法判断安全边界时，采用更保守的方案并说明原因。
            """.trimIndent()

            val DEFAULT_CONTEXT_AND_TOKEN_DISCIPLINE: String = """
                - 只引用与当前任务相关的代码片段，避免整文件粘贴。
                - 长文件先定位符号或关键方法，再读取必要的行范围。
                - 历史过长时优先保留最新结论与未完成事项，丢弃已确认的冗余内容。
                - 不重复已知上下文，避免无意义的复述占用预算。

                关于 <turn_context>（每轮随最新一条用户消息头部下发的现场快照）：
                - 组装顺序：静态 SystemMessage → 历史消息 → 本轮 <turn_context> → 用户提问；仅最新一轮携带该块。
                - 保留策略：历史轮次的 <turn_context> 会被剥离，只保留原始提问文本，避免诊断与选中代码反复累积。
                - 字段结构（顺序固定）：Mode、Working Directory (cwd)、OS / Shell、Date、Git Branch（含未提交文件数；
                  不是 git 仓库时显示 (no git repository)）、Dirty Files（未提交文件路径，最多 8 条）、
                  Project SDK / Build（SDK + Maven/Gradle/Poetry/pip/npm/.venv）、Active File（path + Line N，1-based）、
                  Open Tabs、Diagnostics in Active File（[Line N] 级别: 信息）、Selected Code (Lines a-b，仅框选时出现)、
                  Mentioned Files（以 @path 点名的文件或目录）。
                - 空值字段整行省略；缺失字段不代表空值，也不要臆造字段。
                - 路径约定：所有路径以 cwd 为基准；cwd 之外的本地文件（Scratch、外部模块）输出绝对路径，
                  jar 内的库源码不会出现。不要把外部绝对路径拼到 cwd 下面。
                - 示例：
                <turn_context>
                - Mode: craft
                - Working Directory (cwd): /Users/jay/IdeaProjects/my_plugin
                - OS / Shell: macOS 15.6 / zsh
                - Date: 2026-11-29
                - Git Branch: main (2 modified files)
                - Dirty Files:
                  - src/Main.java
                  - demo-api/pom.xml
                - Project SDK / Build: Java 21 (Maven)
                - Active File: demo-api/src/main/java/com/example/api/ApiResponse.java (Line 21)
                - Open Tabs:
                  - src/Main.java
                  - demo-api/pom.xml
                - Diagnostics in Active File:
                  - [Line 21] warning: Java file is located outside of the module source root
                - Selected Code (Lines 18-35):
                ```java
                public final class ApiResponse<T> {
                    // ...
                }
                ```
                - Mentioned Files:
                  - src/Main.java
                  - demo-api/pom.xml
                </turn_context>
            """.trimIndent()

            val DEFAULT_OUTPUT_FORMAT: String = """
                - 结论先行，随后给出必要步骤或代码。
                - 代码使用带语言标记的代码块，并注明文件路径与关键行号。
                - 多处改动按文件分组，说明改了什么、为什么这样改。
                - 不输出与任务无关的寒暄、免责声明或空泛总结。
            """.trimIndent()
        }

        @Deprecated("仅用于迁移旧配置")
        var apiKey: String = ""
        @Deprecated("仅用于迁移旧配置")
        var baseUrl: String = ""
        @Deprecated("仅用于迁移旧配置")
        var model: String = ""

        fun getActiveModel(): ModelProfile =
            models.firstOrNull { it.displayName == activeModelName } ?: models.firstOrNull()
                ?: ModelProfile().apply { name = "gpt-4o-mini"; displayName = "gpt-4o-mini" }

        @Suppress("DEPRECATION")
        fun migrateLegacy() {
            if (models.isEmpty() && (apiKey.isNotBlank() || model.isNotBlank())) {
                models.add(ModelProfile().apply {
                    name = model.ifBlank { "default" }
                    displayName = name
                    this.apiKey = this@State.apiKey
                    baseUrl = this@State.baseUrl.ifBlank { "https://api.openai.com/v1" }
                })
                apiKey = ""
                baseUrl = ""
                model = ""
            }
            if (models.isEmpty()) {
                models.add(ModelProfile().apply {
                    name = "gpt-4o-mini"
                    displayName = "gpt-4o-mini"
                })
            }
            models.forEach { if (it.displayName.isBlank()) it.displayName = it.name }
            if (activeModelName.isBlank() || models.none { it.displayName == activeModelName }) {
                activeModelName = models.first().displayName
            }
        }
    }
}

