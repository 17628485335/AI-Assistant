package com.example.ide.chat
import com.example.core.agent.AgentResult
import com.example.core.agent.AgentStreamEvent
import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolParams
import com.example.ide.context.PsiContextBuilder
import com.example.ide.session.ChatSessionStoreService
import com.example.ide.settings.LlmSettings
import com.example.ide.settings.OverviewConfigurable
import com.example.ide.ui.SvgIcon
import com.example.core.message.Message
import com.example.core.message.Role
import com.example.core.session.ChatSessionStore
import com.example.core.session.SessionMeta
import com.example.core.session.StoredMessage
import com.example.core.session.toMessage
import com.example.core.session.toStored
import com.intellij.icons.AllIcons
import com.intellij.ide.BrowserUtil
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
import com.intellij.ui.RoundedLineBorder
import com.intellij.ui.components.JBHtmlPane
import com.intellij.ui.components.JBHtmlPaneConfiguration
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBPasswordField
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.ExtendableHTMLViewFactory
import com.intellij.util.ui.JBUI
import com.google.gson.JsonParser
import java.awt.BasicStroke
import java.awt.BorderLayout
import java.awt.CardLayout
import java.awt.Color
import java.awt.Component
import java.awt.Cursor
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import java.awt.FontMetrics
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import java.awt.Insets
import java.awt.Polygon
import java.awt.RenderingHints
import java.awt.Shape
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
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
import javax.swing.SwingUtilities
import kotlinx.coroutines.runBlocking
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener
import javax.swing.text.Element
import javax.swing.text.GlyphView
import javax.swing.text.View
import javax.swing.text.html.HTML


/** 思考/过程折叠块的统一标题，避免标题随轮次或事件通道漂移。 */
private const val THINKING_TITLE = "深度思考"

private object ToolStepFormatter {
    fun action(name: String): String = when (name) {
        "web_search", "search_code" -> "搜索"
        "read_file" -> "读取"
        "write_file" -> "写入"
        "apply_edit", "apply_patch" -> "编辑"
        "list_directory" -> "目录"
        "glob_files" -> "查找"
        "find_symbol" -> "符号"
        "run_command" -> "执行"
        else -> name
    }

    fun icon(name: String, svg: String = ""): Icon {
        if (svg.isNotBlank()) return SvgIcon.of(svg, JBUI.scale(16))
        // 历史恢复时事件里没有 svg，用工具内置图标兜底，避免退化成通用图标。
        val builtin = when (name) {
            "web_search" -> ToolIcons.WEB_SEARCH
            "search_code" -> ToolIcons.SEARCH_CODE
            "read_file" -> ToolIcons.READ_FILE
            "write_file" -> ToolIcons.WRITE_FILE
            "apply_edit" -> ToolIcons.APPLY_EDIT
            "apply_patch" -> ToolIcons.APPLY_PATCH
            "list_directory" -> ToolIcons.LIST_DIRECTORY
            "glob_files" -> ToolIcons.GLOB_FILES
            "find_symbol" -> ToolIcons.FIND_SYMBOL
            "run_command" -> ToolIcons.RUN_COMMAND
            else -> ""
        }
        if (builtin.isNotBlank()) return SvgIcon.of(builtin, JBUI.scale(16))
        return when (name) {
            "web_search", "search_code", "find_symbol", "glob_files" -> AllIcons.Actions.Search
            "read_file", "list_directory" -> AllIcons.Actions.Show
            "write_file", "apply_edit", "apply_patch" -> AllIcons.Actions.Edit
            else -> AllIcons.Actions.Execute
        }
    }

    fun detail(name: String, arguments: String): String {
        // 参数里可能带换行（例如补丁内容），压成一行避免撑坏简单工具行。
        fun oneLine(raw: String): String = raw.replace(Regex("\\s+"), " ").trim()
        val args = runCatching {
            JsonParser.parseString(arguments).asJsonObject
        }.getOrNull() ?: return oneLine(arguments).take(120)

        fun str(key: String): String = args.get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

        val path = str("path")
        val range = str("range")
        // 读取/目录只显示末级名称：完整路径太长，会把这一行挤满。
        when (name) {
            "read_file" -> {
                if (path.isBlank()) return ""
                val fileName = path.substringAfterLast('/').substringAfterLast('\\')
                return "$fileName " + if (range.isNotBlank()) "L$range" else "L1-End"
            }
            "list_directory" -> {
                val dir = path.ifBlank { str(ToolParams.CWD) }
                if (dir.isBlank()) return "当前目录"
                return dir.trimEnd('/', '\\')
                    .substringAfterLast('/')
                    .substringAfterLast('\\')
                    .ifBlank { dir }
            }
        }
        if (path.isNotBlank()) {
            return buildString {
                append(path)
                if (range.isNotBlank()) append(" ").append(range)
            }
        }
        return when (name) {
            "web_search", "search_code" -> str("query").ifBlank { oneLine(arguments) }
            "glob_files" -> str("pattern").ifBlank { oneLine(arguments) }
            "find_symbol" -> str("symbol").ifBlank { oneLine(arguments) }
            "run_command" -> str("command").ifBlank { oneLine(arguments) }
            // 补丁没有单一目标文件，展示涉及的文件数，而不是把整段 patch 塞进这一行。
            "apply_patch" -> {
                val files = Regex("""\*\*\* (?:Add|Update|Delete) File: (.+)""")
                    .findAll(arguments)
                    .map { it.groupValues[1].trim() }
                    .toList()
                when {
                    files.isEmpty() -> "补丁"
                    files.size == 1 -> files.first().substringAfterLast('/').substringAfterLast('\\')
                    else -> "${files.size} 个文件"
                }
            }
            else -> oneLine(arguments).take(120)
        }
    }

    data class CommandInfo(
        val command: String,
        val description: String,
        val cwd: String,
    )

    fun commandInfo(arguments: String): CommandInfo? {
        val args = runCatching {
            JsonParser.parseString(arguments).asJsonObject
        }.getOrNull() ?: return null
        fun str(key: String): String = args.get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        val command = str("command")
        if (command.isBlank()) return null
        val description = str("description").ifBlank { describeCommand(command) }
        return CommandInfo(command, description, str(ToolParams.CWD))
    }

    private fun describeCommand(command: String): String {
        val lower = command.lowercase()
        return when {
            "test" in lower -> "运行测试套件，检查是否有异常或失败"
            "build" in lower || "gradlew" in lower -> "构建项目，验证编译是否通过"
            "lint" in lower || "check" in lower -> "运行代码检查，查找潜在问题"
            "compile" in lower -> "编译源代码"
            "install" in lower || "dependency" in lower -> "安装依赖"
            "git " in lower -> "执行 Git 操作"
            else -> "执行命令：$command"
        }
    }

    data class FileChangeInfo(
        val fileName: String,
        val added: Int,
        val removed: Int,
        val isNew: Boolean,
    )

    fun fileChangeInfo(name: String, arguments: String): FileChangeInfo? {
        if (name !in setOf("write_file", "apply_edit", "apply_patch")) return null
        val args = runCatching {
            JsonParser.parseString(arguments).asJsonObject
        }.getOrNull() ?: return null
        fun str(key: String): String = args.get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        val path = str("path")
        if (path.isBlank()) return null
        val fileName = path.substringAfterLast('/').substringAfterLast('\\')

        val (added, removed, isNew) = when (name) {
            "write_file" -> {
                val content = str("content")
                val lines = if (content.isEmpty()) 0 else content.lineSequence().count()
                Triple(lines, 0, true)
            }
            "apply_edit" -> {
                val oldLines = str("old_text").let { if (it.isEmpty()) 0 else it.lineSequence().count() }
                val newLines = str("new_text").let { if (it.isEmpty()) 0 else it.lineSequence().count() }
                Triple(newLines, oldLines, false)
            }
            else -> Triple(0, 0, false)
        }
        return FileChangeInfo(fileName, added, removed, isNew)
    }
}

class ChatPanel(private val project: Project) {

    private val store: ChatSessionStore = ChatSessionStoreService.getInstance(project)

    private class Session(val meta: SessionMeta) {
        val id: String get() = meta.id
        val title: String get() = meta.title
        val messages = mutableListOf<Message>()
        var storedMessages: List<StoredMessage> = emptyList()
        val messagesPanel: JPanel = object : JPanel() {
            override fun getPreferredSize(): Dimension {
                val size = super.getPreferredSize()
                val available = (parent as? JViewport)?.height ?: 0
                return if (available > size.height) Dimension(size.width, available) else size
            }
        }.apply {
            layout = GridBagLayout()
            background = CHAT_BACKGROUND
            isOpaque = true
        }

        // GridBagLayout 里所有消息行 weighty 都是 0，当内容高度不足一屏时，
        // 它会把剩余高度平均分给每一行的上下方，消息整体变成垂直居中，
        // 看起来就是“最新一条对话浮在页面中间”。这里放一个 weighty = 1 的
        // 空白行占住 gridy 0，让剩余高度全部由它吸收，消息自然贴到底部；
        // 内容超过一屏时它的高度为 0，不影响正常滚动。
        val topSpacer: JPanel = JPanel().apply {
            isOpaque = false
            minimumSize = Dimension(0, 0)
            preferredSize = Dimension(0, 0)
        }

        var welcomeView: JComponent? = null
        var nextRow: Int = 1
        var tokenUsage: Int = 0
        // 视图还没完成首次布局时目标滚动位置会被丢掉，标记一下等组件拿到有效尺寸再滚。
        var pendingScroll: Boolean = false
        lateinit var view: JComponent

        init {
            attachSpacer()
        }

        fun attachSpacer() {
            messagesPanel.add(topSpacer, GridBagConstraints().apply {
                gridx = 0
                gridy = 0
                gridwidth = 1
                weightx = 1.0
                weighty = 1.0
                fill = GridBagConstraints.BOTH
                anchor = GridBagConstraints.CENTER
                insets = Insets(0, 0, 0, 0)
            })
        }
    }

    private fun addMessageRow(
        session: Session,
        component: JComponent,
        growY: Boolean = false,
        alignRight: Boolean = false,
        fillWidth: Boolean = true,
    ) {
        session.messagesPanel.add(component, GridBagConstraints().apply {
            gridx = 0
            gridy = session.nextRow++
            gridwidth = 1
            weightx = 1.0
            weighty = if (growY) 1.0 else 0.0
            fill = if (fillWidth) GridBagConstraints.HORIZONTAL else GridBagConstraints.NONE
            anchor = when {
                alignRight -> GridBagConstraints.EAST
                growY -> GridBagConstraints.CENTER
                else -> GridBagConstraints.WEST
            }
            // 左右留白从 24 收到 16：窄面板下工具卡片能多出一行有效宽度，
            // 上下保持 4，相邻消息之间的视觉间距正好是 8。
            insets = JBUI.insets(4, 16)
        })
    }

    private class ThinkingStep(
        private val onChanged: (Boolean) -> Unit,
        private val title: String = THINKING_TITLE,
    ) {
        private val content = StringBuilder()
        private val contentView = JBHtmlPane().apply {
            isEditable = false
            isOpaque = false
            border = JBUI.Borders.empty()
            font = font.deriveFont(Font.PLAIN, 11f)
            alignmentX = Component.LEFT_ALIGNMENT
        }

        // 思考区最多同时展示 10 行；超过后高度锁定为 10 行，剩余内容由滚动条浏览
        private val maxVisibleLines = 10
        private val measureWidth = JBUI.scale(520)
        private val verticalPadding = JBUI.scale(16)
        // 单行高度由字体度量计算，不依赖 JBHtmlPane 的测量状态
        private var lineHeight = JBUI.scale(18)
        private var measuredHeight = lineHeight

        /**
         * 按文本内容本身统计在当前宽度下会占多少可视行。
         * 流式场景下每来一个 token 都会重建 HTML 文档，JBHtmlPane.preferredSize
         * 可能仍停留在上一次布局的单行高度，因此这里用字体宽度做确定性计算：
         * 显式 \n 换行与按可用宽度自动折行都会被计入。
         */
        private fun visualLineCount(text: String, width: Int, metrics: FontMetrics): Int {
            if (text.isEmpty()) return 1
            // 预留少量边距，避免刚好卡在边界导致少算一行
            val maxWidth = (width - JBUI.scale(8)).coerceAtLeast(JBUI.scale(40))
            return ChatPanel.wrapTextLines(text, maxWidth, metrics).size.coerceAtLeast(1)
        }

        /**
         * 高度规则：
         * 1. 文本为空：保留一行高度，避免容器塌陷；
         * 2. 不超过 10 行：高度 = 行数 × 单行高度，随文本增长自动扩展；
         * 3. 超过 10 行：高度固定为 10 行，超出部分由滚动条查看。
         * 行数与单行高度都由文本和字体度量算出，避免流式刷新时读到过时的组件测量值。
         */
        private fun refreshMeasure() {
            // 以 detail 的实际内容宽度为准：detail 的 componentResized 可能早于
            // JScrollPane/JViewport 完成布局，此时 viewport.viewSize 仍是旧值，
            // 优先用它会把行数算少（宽度偏大），导致容器一直停在单行。
            val borderInsets = detail.border?.getBorderInsets(detail)
            val detailWidth = detail.width - (borderInsets?.left ?: 0) - (borderInsets?.right ?: 0)
            val viewportWidth = scroll.viewport?.viewSize?.width ?: 0
            val width = when {
                detailWidth > 0 -> detailWidth
                viewportWidth > 0 -> viewportWidth
                else -> measureWidth
            }

            val metrics = contentView.getFontMetrics(contentView.font)
            lineHeight = (metrics.height + JBUI.scale(2)).coerceAtLeast(1)
            val maxHeight = lineHeight * maxVisibleLines
            val lines = visualLineCount(content.toString(), width, metrics)
            measuredHeight = (lineHeight * minOf(lines, maxVisibleLines)).coerceAtLeast(lineHeight)
            scroll.preferredSize = Dimension(measureWidth, measuredHeight)
            scroll.minimumSize = Dimension(JBUI.scale(160), measuredHeight)
            // 高度上限锁定为 10 行，内容超出时由 JScrollPane 提供滚动
            scroll.maximumSize = Dimension(Int.MAX_VALUE, maxHeight)
        }

        private val scroll = JBScrollPane(contentView).apply {
            border = JBUI.Borders.empty()
            horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_NEVER
            verticalScrollBarPolicy = JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED
            viewport.isOpaque = false
            isOpaque = false
            preferredSize = Dimension(measureWidth, measuredHeight)
        }

        private val detail = object : JPanel(BorderLayout()) {
            override fun getPreferredSize(): Dimension {
                val size = super.getPreferredSize()
                return Dimension(maxOf(size.width, measureWidth), measuredHeight + verticalPadding)
            }

            override fun getMinimumSize(): Dimension =
                Dimension(JBUI.scale(160), measuredHeight + verticalPadding)

            // 容器高度同样不得超过 10 行 + 内边距，避免外层布局把高度重新撑开
            override fun getMaximumSize(): Dimension =
                Dimension(Int.MAX_VALUE, lineHeight * maxVisibleLines + verticalPadding)
        }.apply {
            isOpaque = true
            background = LIGHT_BG
            alignmentX = Component.LEFT_ALIGNMENT
            border = BorderFactory.createCompoundBorder(
                RoundedLineBorder(CARD_BORDER, JBUI.scale(6), 1),
                BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 2, 0, 0, BORDER_COLOR),
                    JBUI.Borders.empty(8, 14, 8, 8),
                ),
            )
            add(scroll, BorderLayout.CENTER)
            isVisible = false
        }

        private val button = JButton(title, ChatPanel.chevronIcon(expanded = false)).apply {
            isContentAreaFilled = false
            isFocusPainted = false
            isBorderPainted = false
            foreground = MUTED
            font = font.deriveFont(Font.PLAIN, 12f)
            // 图标放标题右侧，方向与工具行的折叠箭头一致。
            horizontalTextPosition = SwingConstants.LEFT
            iconTextGap = JBUI.scale(3)
            horizontalAlignment = SwingConstants.LEFT
            alignmentX = Component.LEFT_ALIGNMENT
            border = JBUI.Borders.empty()
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        }

        val component: JComponent = object : JPanel() {
            override fun getMaximumSize(): Dimension =
                Dimension(Int.MAX_VALUE, Int.MAX_VALUE)
        }.apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
            alignmentX = Component.LEFT_ALIGNMENT
            add(button)
            add(detail)
        }

        private var streaming = false

        private fun remeasureIfChanged() {
            if (content.isEmpty()) return
            val previous = measuredHeight
            refreshMeasure()
            if (measuredHeight != previous) {
                // 重新测量后 preferredSize 变了，必须让父级 BoxLayout/GridBagLayout
                // 重新分配高度，否则 detail 仍保持上一轮的单行 bounds。
                detail.revalidate()
                (component.parent as? JComponent)?.revalidate()
                detail.repaint()
            }
        }

        init {
            detail.addComponentListener(object : ComponentAdapter() {
                override fun componentResized(e: ComponentEvent?) = remeasureIfChanged()
            })
            scroll.addComponentListener(object : ComponentAdapter() {
                override fun componentResized(e: ComponentEvent?) = remeasureIfChanged()
            })
            button.addActionListener {
                if (streaming) return@addActionListener
                val show = !detail.isVisible
                detail.isVisible = show
                button.icon = ChatPanel.chevronIcon(show)
                if (show) remeasureIfChanged()
                onChanged(false)
            }
        }

        fun hasContent(): Boolean = content.isNotEmpty()

        fun append(token: String) {
            content.append(token)
            contentView.text = ChatPanel.thinkingHtml(content.toString())
            contentView.caretPosition = contentView.document.length
            streaming = true
            detail.isVisible = true
            button.icon = ChatPanel.chevronIcon(expanded = true)

            refreshMeasure()
            detail.revalidate()
            SwingUtilities.invokeLater {
                detail.revalidate()
                detail.repaint()
                scroll.validate()
                scroll.verticalScrollBar.value = scroll.verticalScrollBar.maximum
            }
            onChanged(true)
        }

        /**
         * 追加内容但不改变展开状态与标题。
         * 用于把工具调用轮的正文并入本轮思考块，保证同一轮只出现一个折叠块、标题始终一致。
         */
        fun appendSilently(token: String) {
            content.append(token)
            contentView.text = ChatPanel.thinkingHtml(content.toString())
            contentView.caretPosition = contentView.document.length
            refreshMeasure()
            detail.revalidate()
            onChanged(true)
        }

        fun collapse() {
            streaming = false
            detail.isVisible = false
            button.icon = ChatPanel.chevronIcon(expanded = false)
            onChanged(true)
        }

        fun finish() {
            streaming = false
            // 读取结束后自动收起，只留标题行；想看内容再点开即可。
            detail.isVisible = false
            button.icon = ChatPanel.chevronIcon(expanded = false)
            remeasureIfChanged()
            // 自动收起时不要把对话视口拽到底部，用户可能正在看上面的内容。
            onChanged(false)
        }
    }

    private class ToolStep(
        private val name: String,
        arguments: String,
        iconSvg: String = "",
        private val onChanged: (Boolean) -> Unit,
    ) {
        private var resultText: String? = null
        private var expanded = false
        private var commandOk: Boolean? = null
        private var finished = false

        private val fileInfo = ToolStepFormatter.fileChangeInfo(name, arguments)
        private val commandInfo = if (name == "run_command") ToolStepFormatter.commandInfo(arguments) else null
        private val action = ToolStepFormatter.action(name)
        private val icon: Icon = ToolStepFormatter.icon(name, iconSvg)
        private val detailText = ToolStepFormatter.detail(name, arguments)

        // 读取和目录只展示调用本身，不需要展开查看结果，因此不给折叠/展开入口。
        private val showResult = name != "read_file" && name != "list_directory"

        // 命令卡与它的输出共用同一底色，避免白色色块和卡片拼接。
        private val commandCardBg = JBColor(0xF2F3F5, 0x3A3A3A)

        // 结果区最多展示 10 行，超出部分由滚动条查看（与思考区的高度规则一致）。
        private val resultMaxLines = 10
        // 结果区上下留白保持对称：命令输出换行后，上下空白完全一致。
        private val resultTopPadding = JBUI.scale(4)
        private val resultBottomPadding = resultTopPadding
        private val resultLeftPadding = JBUI.scale(33)
        private val resultRightPadding = JBUI.scale(10)
        private var resultLineHeight = JBUI.scale(16)
        private var measuredResultHeight = resultLineHeight
        private val resultArea = JTextArea().apply {
            isEditable = false
            // 输出沿用命令卡的底色，不再单独铺一层白底；类型差异只靠前景色区分。
            isOpaque = commandInfo != null
            background = commandCardBg
            lineWrap = true
            // 命令输出按字符折行，和按字体宽度算出的行数保持一致；普通结果仍按词折行。
            wrapStyleWord = commandInfo == null
            border = JBUI.Borders.empty()
            // 命令输出字号比命令文本小一档（11pt），既保持等宽可读性，也让卡片更紧凑；
            // 行高由字体度量实时计算，高 DPI 与不同字体缩放下都不会挤压文字。
            font = if (commandInfo != null) {
                Font(Font.MONOSPACED, Font.PLAIN, 10)
            } else {
                font.deriveFont(Font.PLAIN, 11f)
            }
            foreground = MUTED
            alignmentX = Component.LEFT_ALIGNMENT
        }
        private val resultScroll = JBScrollPane(resultArea).apply {
            // 命令输出与命令卡共用底色（圆角区域只做区域分隔），其他工具的结果仍贴在时间线上。
            border = if (commandInfo != null) {
                BorderFactory.createCompoundBorder(
                    JBUI.Borders.empty(JBUI.scale(6), 0, 0, 0),
                    BorderFactory.createCompoundBorder(
                        RoundedLineBorder(CARD_BORDER, JBUI.scale(8), 1),
                        // 左 33 + 边框 1 = 34，与命令文本列对齐；
                        // 上下留白会在测量时改成非对称（上 4 / 下 4 + 一行行高）。
                        JBUI.Borders.empty(
                            resultTopPadding,
                            resultLeftPadding,
                            resultBottomPadding,
                            resultRightPadding,
                        ),
                    ),
                )
            } else {
                // 普通工具的结果与调用行文本同列：图标 16 + 行内间距 5 = 21。
                JBUI.Borders.empty(JBUI.scale(2), JBUI.scale(21), 0, 0)
            }
            horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_NEVER
            verticalScrollBarPolicy = JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED
            isOpaque = false
            // 让边框内的整块区域（含内边距）都与命令卡同色；scrollPane 本身保持透明，
            // 圆角外侧仍然是对话背景，不会切出一个方角。
            viewport.isOpaque = commandInfo != null
            viewport.background = commandCardBg
            isVisible = false
        }

        private val chevron = JBLabel(ChatPanel.chevronIcon(expanded = false)).apply {
            foreground = MUTED
            isVisible = false
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        }

        private val statusIcon = JBLabel(AllIcons.Actions.Execute).apply { isVisible = false }

        // 命令卡：折叠态最多两行（超出用省略号截断），展开态换行显示完整命令。
        private val commandFullText = commandInfo?.command.orEmpty()
        private val collapsedMaxLines = 2
        private val collapsedCommand = object : JTextArea(commandFullText.replace('\n', ' ')) {
            // 高度由文本行数决定（1 行或 2 行），避免父布局把它拉伸。
            override fun getMaximumSize(): Dimension =
                Dimension(Int.MAX_VALUE, preferredSize.height)
        }.apply {
            isEditable = false
            isOpaque = false
            lineWrap = false
            border = JBUI.Borders.empty()
            font = Font(Font.MONOSPACED, Font.PLAIN, 11)
            foreground = TEXT_COLOR
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            addComponentListener(object : ComponentAdapter() {
                override fun componentResized(e: ComponentEvent) = refreshCollapsedCommand()
            })
            // 首次布局前先用估算宽度折行，避免超长单行把初始 preferredSize 撑大。
            text = ChatPanel.wrapTextLines(commandFullText, JBUI.scale(520), getFontMetrics(font))
                .take(collapsedMaxLines)
                .joinToString("\n")
        }
        private val commandArea = object : JTextArea(commandFullText) {
            // 折行高度依赖当前宽度，宽度为 0 时 JTextArea 会按单行测量，展开后高度不够。
            override fun getPreferredSize(): Dimension {
                val available = (parent?.width ?: 0) - insets.left - insets.right
                if (available > 0 && width != available) {
                    setSize(available, height.coerceAtLeast(1))
                }
                return super.getPreferredSize()
            }
        }.apply {
            isEditable = false
            isOpaque = false
            lineWrap = true
            // 展开态按单词折行，避免把 application/json 这类参数从中间拆开。
            wrapStyleWord = true
            border = JBUI.Borders.empty()
            font = Font(Font.MONOSPACED, Font.PLAIN, 11)
            foreground = TEXT_COLOR
            caretPosition = 0
            select(0, 0)
            isVisible = false
        }
        private val commandTextHolder = JPanel(BorderLayout()).apply {
            isOpaque = false
            add(collapsedCommand, BorderLayout.CENTER)
            // 卡片宽度变化时也要重算折叠文本：collapsedCommand 自身不一定先收到 resize，
            // 一旦用旧宽度折行，超出的字符会被裁掉，看起来就像被右侧按钮盖住了。
            addComponentListener(object : ComponentAdapter() {
                override fun componentResized(e: ComponentEvent) = refreshCollapsedCommand()
            })
        }
        // 复制命令：折叠/展开都显示，点击后短暂变成对勾作为反馈。
        private val copyButton = JBLabel(AllIcons.Actions.Copy).apply {
            toolTipText = "复制命令"
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) {
                    val selection = java.awt.Toolkit.getDefaultToolkit().systemClipboard
                    selection.setContents(java.awt.datatransfer.StringSelection(commandFullText), null)
                    icon = AllIcons.Actions.Checked
                    toolTipText = "已复制"
                    javax.swing.Timer(1200) {
                        icon = AllIcons.Actions.Copy
                        toolTipText = "复制命令"
                    }.apply {
                        isRepeats = false
                        start()
                    }
                }
            })
        }
        private val collapseButton = JBLabel(ChatPanel.chevronIcon(expanded = true)).apply {
            toolTipText = "收起"
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            isVisible = false
        }
        private val expandChevron = JBLabel(ChatPanel.chevronIcon(expanded = false)).apply {
            foreground = MUTED
            toolTipText = "展开命令输出"
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        }

        private val header: JComponent
        val component: JComponent

        init {
            val toggle = {
                expanded = !expanded
                applyExpandedState()
                // 这里不能传 true：展开/收起只改这一张卡片的高度，跟着滚到底
                // 会把整个对话视口拽到最下方，用户刚点的位置就丢了。
                onChanged(false)
            }
            chevron.addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) = toggle()
            })
            collapsedCommand.addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) = toggle()
            })
            expandChevron.addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) = toggle()
            })
            collapseButton.addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) = toggle()
            })

            header = when {
                commandInfo != null -> buildCommandHeader(toggle)
                fileInfo != null -> buildFileCard(fileInfo, toggle)
                else -> buildSimpleRow(toggle)
            }

            component = object : JPanel(GridBagLayout()) {
                override fun getMaximumSize(): Dimension =
                    Dimension(Int.MAX_VALUE, Int.MAX_VALUE)
            }.apply {
                isOpaque = false
                alignmentX = Component.LEFT_ALIGNMENT
                // 用单列 GridBag 而不是 BoxLayout：BoxLayout 下命令卡和结果卡
                // 可能各自按 preferred 宽度排布，导致左右边界一宽一窄；GridBag 的
                // HORIZONTAL + weightx 会让两者始终同宽、边界严格对齐。
                add(header, GridBagConstraints().apply {
                    gridx = 0
                    gridy = 0
                    weightx = 1.0
                    fill = GridBagConstraints.HORIZONTAL
                    insets = Insets(0, 0, 0, 0)
                })
                add(resultScroll, GridBagConstraints().apply {
                    gridx = 0
                    gridy = 1
                    weightx = 1.0
                    fill = GridBagConstraints.HORIZONTAL
                    insets = Insets(0, 0, 0, 0)
                })
            }
        }

        /** 命令卡按状态切换：折叠两行命令 + ⇅，展开完整命令 + 复制/收起。 */
        private fun applyExpandedState() {
            if (commandInfo != null) {
                collapsedCommand.isVisible = !expanded
                commandArea.isVisible = expanded
                commandTextHolder.removeAll()
                commandTextHolder.add(
                    if (expanded) commandArea else collapsedCommand,
                    BorderLayout.CENTER,
                )
                commandTextHolder.revalidate()
                // 复制按钮常驻，折叠/展开只切换右侧 chevron 的方向。
                collapseButton.isVisible = expanded
                expandChevron.isVisible = !expanded
                if (expanded) {
                    // 第一次展开时父容器还没给过宽度，折行高度要等布局完成后再量一次。
                    SwingUtilities.invokeLater {
                        val width = commandTextHolder.width
                        if (width > 0 && commandArea.width != width) {
                            commandArea.setSize(
                                width,
                                commandArea.preferredSize.height.coerceAtLeast(1),
                            )
                            commandArea.revalidate()
                        }
                        refreshResultMeasure()
                    }
                }
            } else {
                chevron.icon = ChatPanel.chevronIcon(expanded)
            }
            resultScroll.isVisible = expanded && resultText != null
            header.revalidate()
            header.repaint()
        }

        /**
         * 折叠态高度规则：
         * 1. 命令只有一行时，容器高度就是一行；
         * 2. 命令达到两行及以上时固定两行，第二行末尾用省略号表示还有未显示的内容。
         * 折行与截断都按字体宽度计算，不依赖组件的测量时机。
         */
        private fun refreshCollapsedCommand() {
            val metrics = collapsedCommand.getFontMetrics(collapsedCommand.font)
            // 预留 6px 安全间距：字体测量与实际绘制有细微差异时，文本也不会顶到右侧按钮。
            val available = collapsedCommand.width -
                collapsedCommand.insets.left - collapsedCommand.insets.right - JBUI.scale(6)
            val target = if (available > JBUI.scale(48)) {
                val lines = ChatPanel.wrapTextLines(commandFullText, available, metrics)
                if (lines.size <= collapsedMaxLines) {
                    lines.joinToString("\n")
                } else {
                    val kept = lines.take(collapsedMaxLines).toMutableList()
                    var last = kept.last()
                    while (last.isNotEmpty() && metrics.stringWidth("$last...") > available) {
                        last = last.dropLast(1)
                    }
                    kept[kept.lastIndex] = "$last..."
                    kept.joinToString("\n")
                }
            } else {
                commandFullText.replace('\n', ' ')
            }
            // 改文本会反过来影响 preferredSize，先比较再赋值，避免 resize -> setText 循环。
            if (collapsedCommand.text != target) collapsedCommand.text = target
        }

        /**
         * 命令结果区高度规则（与思考区一致）：
         * 1. 结果为空时保留一行高度，避免容器塌陷；
         * 2. 不超过 10 行时高度 = 行数 × 单行高度，随内容自动扩展；
         * 3. 超过 10 行时高度固定为 10 行，剩余内容由滚动条查看。
         * 行数与行高都由文本和字体度量算出，不依赖 JTextArea 的测量时机。
         */
        private fun refreshResultMeasure() {
            val metrics = resultArea.getFontMetrics(resultArea.font)
            // 与 JTextArea 实际行高保持一致（不加额外行距），否则每行多算的像素会全堆在底部。
            resultLineHeight = metrics.height.coerceAtLeast(1)
            val insets = resultScroll.border?.getBorderInsets(resultScroll)
            // 优先用父容器的宽度：刚展开时 viewport 可能还是折叠前的旧尺寸，
            // 拿它算行数会偏多，结果区下面就会空出一大块。
            val containerWidth = (resultScroll.parent as? JComponent)?.width ?: 0
            val available = when {
                containerWidth > 0 ->
                    containerWidth - (insets?.left ?: 0) - (insets?.right ?: 0)
                resultScroll.viewport.width > 0 -> resultScroll.viewport.width
                else -> JBUI.scale(480)
            }
            val lines = ChatPanel.wrapTextLines(resultArea.text, available, metrics).size
            measuredResultHeight = resultLineHeight * minOf(lines.coerceAtLeast(1), resultMaxLines)
            // 组件高度要把边框上下 insets（顶部间隔、非对称留白、1px 描边）一起算进去，
            // 否则内容会被边框吃掉几像素、底部冒出滚动条。
            val verticalInsets = (insets?.top ?: 0) + (insets?.bottom ?: 0)
            val height = measuredResultHeight + verticalInsets
            resultScroll.preferredSize = Dimension(JBUI.scale(520), height)
            resultScroll.minimumSize = Dimension(JBUI.scale(200), height)
            resultScroll.maximumSize =
                Dimension(Int.MAX_VALUE, resultLineHeight * resultMaxLines + verticalInsets)
        }

        private fun buildSimpleRow(toggle: () -> Unit): JComponent {
            val row = JPanel(FlowLayout(FlowLayout.LEFT, 5, 0)).apply {
                isOpaque = false
                alignmentX = Component.LEFT_ALIGNMENT
            }
            row.add(JBLabel(icon).apply { foreground = MUTED })
            row.add(JBLabel(action).apply {
                font = font.deriveFont(Font.PLAIN, 12f)
                // 动作名比参数稍深，和详情拉开层次。
                foreground = TEXT_COLOR
            })
            row.add(JBLabel(detailText).apply {
                font = font.deriveFont(Font.PLAIN, 12f)
                foreground = MUTED
                // 没有可展开的结果时不再显示手型光标。
                if (showResult) cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            }.also { label ->
                if (showResult) {
                    label.addMouseListener(object : MouseAdapter() {
                        override fun mouseClicked(e: MouseEvent) = toggle()
                    })
                }
            })
            row.add(statusIcon)
            // 读取/目录不展示调用结果，去掉折叠展开图标。
            if (showResult) row.add(chevron)
            return row
        }

        private fun buildCommandHeader(toggle: () -> Unit): JComponent {
            val terminalColor = JBColor(0x6B6B6B, 0x9E9E9E)

            // 用工具自带的 SVG 图标（终端形状），顶部对齐首行命令：
            // 多行命令时图标不会漂到垂直中间，文本缩进基准保持稳定。
            val prompt = JBLabel(icon).apply {
                foreground = terminalColor
                verticalAlignment = SwingConstants.TOP
                border = JBUI.Borders.empty(JBUI.scale(1), 0, 0, JBUI.scale(8))
                toolTipText = "终端"
            }

            val left = JPanel(BorderLayout()).apply {
                isOpaque = false
                add(prompt, BorderLayout.WEST)
                add(commandTextHolder, BorderLayout.CENTER)
            }

            // 右侧固定顺序：复制命令、收起（仅展开）、展开 chevron（仅折叠）。
            val right = JPanel(FlowLayout(FlowLayout.RIGHT, JBUI.scale(2), 0)).apply {
                isOpaque = false
                // 和命令文本之间留出固定间隔，按钮组永远占住自己的宽度，不会被文本压住。
                border = JBUI.Borders.emptyLeft(JBUI.scale(4))
                add(copyButton)
                add(collapseButton)
                add(expandChevron)
            }

            return object : JPanel(BorderLayout()) {
                override fun getMaximumSize(): Dimension =
                    Dimension(Int.MAX_VALUE, Int.MAX_VALUE)
            }.apply {
                background = commandCardBg
                border = BorderFactory.createCompoundBorder(
                    RoundedLineBorder(CARD_BORDER, JBUI.scale(8), 1),
                    // 与文件变更卡保持一致的内边距。
                    JBUI.Borders.empty(6, 10),
                )
                alignmentX = Component.LEFT_ALIGNMENT
                add(left, BorderLayout.CENTER)
                add(right, BorderLayout.EAST)
                // 折叠态点卡片任意空白处展开；展开态不折叠，方便选中命令文本。
                addMouseListener(object : MouseAdapter() {
                    override fun mouseClicked(e: MouseEvent) {
                        if (!expanded) toggle()
                    }
                })
            }
        }

        private fun buildFileCard(info: ToolStepFormatter.FileChangeInfo, toggle: () -> Unit): JComponent {
            val green = JBColor(0x238636, 0x3FB950)
            val red = JBColor(0xC0392B, 0xF85149)
            val orange = JBColor(0xD29922, 0xE3B341)
            val linkColor = JBColor(0x0969DA, 0x58A6FF)

            val inner = object : JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(5), 0)) {
                override fun getMaximumSize(): Dimension =
                    Dimension(Int.MAX_VALUE, Int.MAX_VALUE)
            }.apply {
                isOpaque = false
                // 统一使用工具自带的 SVG 图标；之前这里取的是文件类型图标，
                // write_file / apply_edit / apply_patch 的 SVG 因此从未被绘制。
                add(JBLabel(icon).apply { foreground = MUTED })
                add(JBLabel(info.fileName).apply {
                    font = font.deriveFont(Font.PLAIN, 12f)
                    foreground = TEXT_COLOR
                })
                add(JBLabel(if (info.isNew) "（新建）" else "（修改）").apply {
                    font = font.deriveFont(Font.PLAIN, 12f)
                    foreground = orange
                })
                if (info.added > 0) {
                    add(JBLabel("+${info.added}").apply {
                        font = font.deriveFont(Font.PLAIN, 12f)
                        foreground = green
                    })
                }
                if (info.removed > 0) {
                    add(JBLabel("-${info.removed}").apply {
                        font = font.deriveFont(Font.PLAIN, 12f)
                        foreground = red
                    })
                }
            }

            val right = JPanel(FlowLayout(FlowLayout.RIGHT, JBUI.scale(5), 0)).apply {
                isOpaque = false
                add(JBLabel("查看变更").apply {
                    font = font.deriveFont(Font.PLAIN, 12f)
                    foreground = linkColor
                    cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                    addMouseListener(object : MouseAdapter() {
                        override fun mouseClicked(e: MouseEvent) = toggle()
                    })
                })
                add(statusIcon)
                add(chevron)
            }

            return object : JPanel(BorderLayout()) {
                override fun getMaximumSize(): Dimension =
                    Dimension(Int.MAX_VALUE, Int.MAX_VALUE)
            }.apply {
                background = SURFACE
                border = BorderFactory.createCompoundBorder(
                    RoundedLineBorder(CARD_BORDER, JBUI.scale(8), 1),
                    JBUI.Borders.empty(6, 10),
                )
                alignmentX = Component.LEFT_ALIGNMENT
                add(inner, BorderLayout.WEST)
                add(right, BorderLayout.EAST)
            }
        }

        fun appendOutput(text: String) {
            if (commandInfo == null) return
            resultArea.text = (resultText ?: "") + text
            resultText = resultArea.text
            scrollToBottom()
            onChanged(true)
        }

        private fun scrollToBottom() {
            SwingUtilities.invokeLater {
                resultScroll.revalidate()
                resultScroll.validate()
                resultScroll.verticalScrollBar.value = resultScroll.verticalScrollBar.maximum
            }
        }

        fun finish(content: String, ok: Boolean) {
            finished = true
            resultText = content
            commandOk = ok

            if (commandInfo != null) {
                // 去掉首部 exitCode 标记和尾部多余换行：尾随空行会在结果区底部变成一整行空白。
                resultArea.text = content
                    .replaceFirst(Regex("^exitCode=\\d+\\r?\\n"), "")
                    .trimEnd('\n', '\r')
                resultArea.caretPosition = 0
            } else {
                resultArea.text = content.trimEnd('\n', '\r')
                resultArea.caretPosition = 0
                statusIcon.icon = if (ok) AllIcons.Actions.Checked else AllIcons.General.Error
                statusIcon.toolTipText = if (ok) "执行成功" else "执行失败"
                statusIcon.isVisible = true
            }
            // 工具调用完成后统一保持折叠，输出由用户点开再看。
            expanded = false
            resultArea.foreground = if (commandInfo != null) {
                val success = commandOk == true && Regex("^exitCode=0").containsMatchIn(resultText ?: "")
                if (success) TEXT_COLOR else JBColor(0xC0392B, 0xFF8A80)
            } else if (ok) MUTED else JBColor(0xC0392B, 0xFF8A80)

            // 按文本行数计算高度：空一行、最多十行，超出滚动。
            refreshResultMeasure()
            if (commandInfo != null) {
                applyExpandedState()
            } else {
                resultScroll.isVisible = expanded && showResult
                chevron.icon = ChatPanel.chevronIcon(expanded)
                chevron.isVisible = showResult
                resultScroll.revalidate()
            }
            onChanged(false)
        }

        fun abortIfRunning() {
            if (finished) return
            val partial = resultText?.takeIf { it.isNotBlank() }
            finish(if (partial == null) "已中断" else "$partial\n\n[已中断]", false)
            // 中断后同样保持折叠，和正常的工具调用状态一致。
            expanded = false
            applyExpandedState()
            if (commandInfo == null) {
                chevron.icon = ChatPanel.chevronIcon(expanded = false)
                chevron.isVisible = showResult
            }
            resultScroll.revalidate()
            onChanged(false)
        }
    }

    /**
     * 行内代码胶囊：GlyphView 默认只画文字，这里在文本下方补一层圆角底色。
     * 颜色跟随主题的 LIGHT_BG，深浅色都能自适应。
     */
    private class CodeChipView(elem: Element) : GlyphView(elem) {
        override fun paint(g: Graphics, a: Shape) {
            val start = runCatching { modelToView(startOffset, a) }.getOrNull()
            val end = runCatching { modelToView(endOffset, a) }.getOrNull()
            if (start != null && end != null) {
                val left = start.bounds.x
                val width = end.bounds.x - left
                if (width > 0) {
                    val g2 = g.create() as Graphics2D
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                    g2.color = LIGHT_BG
                    g2.fillRoundRect(
                        left - JBUI.scale(3),
                        start.bounds.y,
                        width + JBUI.scale(6),
                        start.bounds.height,
                        JBUI.scale(6),
                        JBUI.scale(6),
                    )
                    g2.dispose()
                }
            }
            super.paint(g, a)
        }
    }

    /**
     * 只把「行内代码的文本叶子」换成 CodeChipView，其余标签继续走默认视图，
     * 避免影响表格、图片、列表的渲染。JBHtmlPane 不允许替换 EditorKit，
     * 因此通过它的视图工厂扩展点注入，而不是自定义 HTMLEditorKit。
     */
    private class CodeChipExtension : ExtendableHTMLViewFactory.Extension {
        override fun invoke(element: Element, view: View): View {
            // Element.getName() 返回字符串，和 HTML.Tag 的 toString() 对应
            if (element.name == HTML.Tag.CONTENT.toString() &&
                element.parentElement?.name == HTML.Tag.CODE.toString()
            ) {
                return CodeChipView(element)
            }
            return view
        }
    }

    /**
     * JBHtmlPane 不允许替换 EditorKit，行内代码视图通过配置钩子注册。
     */
    private open class ChipHtmlPane : JBHtmlPane() {
        override fun initializePaneConfiguration(builder: JBHtmlPaneConfiguration.Builder) {
            super.initializePaneConfiguration(builder)
            builder.extensions(listOf(CodeChipExtension()))
            // 行内代码比正文小一档，字体沿用 HTML 默认的等宽 code 样式。
            builder.customStyleSheet("code { font-size: 10pt; }")
        }
    }

    private class AssistantView(
        private val container: JPanel,
        private val timeline: JPanel,
        private val body: JBHtmlPane,
        private val meta: JPanel,
        private val tokenLabel: JButton,
        private val timeLabel: JButton,
        private val waiting: JComponent,
        private val refresh: (Boolean) -> Unit,
    ) {
        private val toolSteps = mutableListOf<ToolStep>()
        private val toolStepsByCallId = mutableMapOf<String, ToolStep>()
        private var currentThinking: ThinkingStep? = null
        private val roundContent = StringBuilder()
        private var activeRound: Int? = null
        private var currentRoundPanel: JPanel? = null
        private var bodyCommitted = false
        private var aborted = false
        private var completed = false

        val hasBody: Boolean get() = bodyCommitted

        /** 收到第一个流式事件或回合结束时收起「等待模型响应...」。 */
        private fun hideWaiting() {
            if (!waiting.isVisible) return
            waiting.isVisible = false
            refresh(false)
        }

        fun beginLlmCall(round: Int) {
            if (aborted || completed) return
            if (activeRound == round && currentRoundPanel != null) return
            currentThinking?.finish()
            currentThinking = null
            activeRound = round
            currentRoundPanel = null
            roundContent.setLength(0)
        }

        private fun ensureRoundPanel(): JPanel {
            currentRoundPanel?.let { return it }
            val round = activeRound ?: 0
            val panel = JPanel().apply {
                layout = BoxLayout(this, BoxLayout.Y_AXIS)
                isOpaque = false
                alignmentX = Component.LEFT_ALIGNMENT
                maximumSize = Dimension(Int.MAX_VALUE, Int.MAX_VALUE)
            }
            if (round > 1) panel.add(buildRoundHeader(round))
            timeline.add(panel)
            timeline.isVisible = true
            currentRoundPanel = panel
            return panel
        }

        private fun buildRoundHeader(round: Int): JComponent = object : JPanel(BorderLayout()) {
            override fun getMaximumSize(): Dimension =
                Dimension(Int.MAX_VALUE, preferredSize.height)
        }.apply {
            isOpaque = false
            alignmentX = Component.LEFT_ALIGNMENT
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, BORDER_COLOR),
                JBUI.Borders.empty(6, 0, 2, 0),
            )
            add(JBLabel("第 $round 轮").apply {
                font = font.deriveFont(Font.PLAIN, 10f)
                foreground = MUTED
            }, BorderLayout.WEST)
        }

        fun appendThinking(token: String) {
            if (aborted || completed) return
            hideWaiting()
            val step = currentThinking ?: ThinkingStep(refresh).also {
                currentThinking = it
                addStep(it.component)
            }
            step.append(token)
        }

        fun appendAnswer(token: String) {
            if (aborted || completed) return
            hideWaiting()
            roundContent.append(token)
            body.isVisible = true
            body.text = ChatPanel.plainTextHtml(roundContent.toString())
            body.caretPosition = body.document.length
            // 回复文本是直接写进 body 的，必须主动触发父布局重新计算高度，
            // 否则流式过程中正文可能停留在旧高度。
            refresh(true)
        }

        fun endLlmCall(hasToolCalls: Boolean) {
            if (aborted || completed) return
            hideWaiting()
            val processText = roundContent.toString()
            if (hasToolCalls) {
                // 工具调用轮次里的正文属于过程说明，并入本轮思考块，
                // 不再单独生成标题为「过程」的块，避免同一区域标题随轮次漂移。
                if (processText.isNotBlank()) appendProcessText(processText)
                roundContent.setLength(0)
                body.text = ChatPanel.markdownToHtml("")
                body.caretPosition = 0
                body.isVisible = false
                bodyCommitted = false
            }
            currentThinking?.finish()
            currentThinking = null
            refresh(true)
        }

        fun beginToolCall(name: String, arguments: String, callId: String = "", icon: String = "") {
            if (aborted || completed) return
            hideWaiting()
            val step = ToolStep(name, arguments, icon, refresh)
            toolSteps.add(step)
            if (callId.isNotBlank()) toolStepsByCallId[callId] = step
            addStep(step.component)
        }

        fun endToolCall(name: String, result: String, ok: Boolean, callId: String = "") {
            if (aborted || completed) return
            val step = if (callId.isNotBlank()) toolStepsByCallId[callId] else toolSteps.lastOrNull()
            step?.finish(result, ok)
            refresh(true)
        }

        /**
         * 把过程说明并入本轮思考块；本轮还没有思考块时新建一个，标题同样使用 [THINKING_TITLE]。
         * 这样无论内容是 reasoning 还是工具轮正文，折叠块标题都保持一致。
         */
        private fun appendProcessText(text: String) {
            val step = currentThinking ?: ThinkingStep(refresh).also {
                currentThinking = it
                addStep(it.component)
            }
            step.appendSilently(if (step.hasContent()) "\n\n$text" else text)
            step.finish()
        }

        /** 步骤之间统一留 6px，避免思考块和工具卡片上下贴在一起。 */
        private fun addStep(component: JComponent) {
            val panel = ensureRoundPanel()
            if (panel.componentCount > 0) {
                panel.add(Box.createVerticalStrut(JBUI.scale(6)))
            }
            panel.add(component)
            refresh(true)
        }

        fun finish(finalAnswer: String, tokens: Int, seconds: Double, incomplete: Boolean = false) {
            if (aborted || completed) return
            completed = true
            hideWaiting()
            // 兜底：如果 LlmCallFinished 丢失，思考块不能在最终状态里继续显示为 streaming。
            currentThinking?.finish()
            currentThinking = null
            body.isVisible = true
            if (finalAnswer.isNotBlank()) {
                body.text = ChatPanel.markdownToHtml(finalAnswer)
                body.caretPosition = body.document.length
            } else if (!bodyCommitted) {
                body.text = ChatPanel.plainTextHtml(
                    if (incomplete) "未完成：模型达到最大步数或未返回最终回复"
                    else "未产生最终回复",
                )
                body.caretPosition = 0
            }
            bodyCommitted = true
            tokenLabel.text = String.format("▤ %,d", tokens)
            timeLabel.text = String.format("◷ %.1fs", seconds)
            // metaHolder 初始是隐藏的，不在这里打开的话 token 用量、耗时和反馈按钮永远看不到。
            meta.isVisible = true
            refresh(true)
        }

        fun abort(message: String) {
            if (aborted || completed) return
            aborted = true
            hideWaiting()
            currentThinking?.finish()
            currentThinking = null
            toolSteps.forEach { it.abortIfRunning() }
            // 保留已经流式输出的部分，取消后不要整块内容凭空消失。
            val partial = roundContent.toString()
            body.isVisible = true
            body.text = if (partial.isNotBlank()) {
                ChatPanel.plainTextHtml("$partial\n\n$message")
            } else {
                ChatPanel.plainTextHtml(message)
            }
            body.caretPosition = body.document.length
            bodyCommitted = true
            refresh(true)
        }

        fun setThinking(text: String) {
            val step = ThinkingStep(refresh)
            step.append(text)
            step.finish()
            addStep(step.component)
            // 历史恢复时记录本轮思考块，后续 KIND_PROCESS_TEXT 会并入同一块。
            currentThinking = step
        }

        fun setProcessText(text: String) {
            appendProcessText(text)
        }

        fun setBody(text: String) {
            body.isVisible = true
            body.text = ChatPanel.markdownToHtml(text)
            body.caretPosition = body.document.length
            bodyCommitted = true
            refresh(true)
        }
    }

    private val sessions = mutableListOf<Session>()
    private var activeSessionIndex = 0
    private lateinit var cardPanel: JPanel
    private lateinit var tabStrip: JPanel
    private lateinit var modeButton: JButton
    private lateinit var modelButton: JComponent
    private lateinit var modelNameLabel: JBLabel
    private lateinit var contextBadge: JBLabel
    private lateinit var contextRing: ContextRing
    private lateinit var input: JTextArea
    private lateinit var sendButton: ChipButton
    private var selectedMode = "Craft"
    private var lastTokenUsage = 0
    private var sending = false
    private var sendingSessionId: String? = null

    val component: JComponent

    init {
        val storedSessions = store.listSessions().toMutableList()
        if (storedSessions.isEmpty()) {
            storedSessions += store.createSession("Chat 1")
        }

        component = buildComponent()
        storedSessions.forEach { meta ->
            val session = Session(meta)
            val loaded = store.loadMessages(meta.id)
            session.storedMessages = loaded
            session.messages.addAll(
                loaded.filter { it.kind == StoredMessage.KIND_MESSAGE }.map { it.toMessage() }
            )
            val view = createSessionView(session)
            session.view = view
            cardPanel.add(view, session.id)
            sessions += session
            renderRestoredMessages(session)
        }

        refreshModels()
        rebuildTabs()
        val activeId = store.getActiveSessionId()
        val restoredIndex = activeId?.let { id -> sessions.indexOfFirst { it.id == id } } ?: -1
        switchSession(if (restoredIndex >= 0) restoredIndex else sessions.lastIndex)
    }

    private fun buildComponent(): JComponent {
        cardPanel = JPanel(CardLayout()).apply { background = CHAT_BACKGROUND }

        tabStrip = JPanel(FlowLayout(FlowLayout.LEFT, 1, 0)).apply {
            background = CHAT_BACKGROUND
            border = BorderFactory.createMatteBorder(0, 0, 1, 0, BORDER_COLOR)
        }

        input = object : JBTextArea(2, 20) {
            override fun paintComponent(g: Graphics) {
                super.paintComponent(g)
                if (text.isBlank()) {
                    val g2 = g.create() as Graphics2D
                    g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
                    g2.color = MUTED
                    g2.font = font.deriveFont(13f)
                    val metrics = g2.fontMetrics
                    g2.drawString("问题", insets.left, insets.top + metrics.ascent)
                    g2.dispose()
                }
            }
        }.apply {
            lineWrap = true
            wrapStyleWord = true
            border = JBUI.Borders.empty(2, 4)
            font = font.deriveFont(13f)
            isOpaque = false
            background = COMPOSER_BG
            addKeyListener(object : KeyAdapter() {
                override fun keyPressed(e: KeyEvent) {
                    if (e.keyCode == KeyEvent.VK_ENTER && e.modifiersEx and KeyEvent.SHIFT_DOWN_MASK == 0) {
                        e.consume()
                        send()
                    }
                }
            })
            document.addDocumentListener(object : DocumentListener {
                private fun refresh() {
                    // 输入法 composing 期间同步改动组件结构会导致 IME 的 committed range 失效，
                    // 延后到事件队列末尾，等输入法处理完当前事件再调整布局。
                    SwingUtilities.invokeLater {
                        val lines = text.split('\n').sumOf { 1 + (it.length / 52) }.coerceIn(2, 8)
                        if (rows != lines) {
                            rows = lines
                            revalidate()
                        }
                        updateSendButton()
                    }
                }
                override fun insertUpdate(e: DocumentEvent) = refresh()
                override fun removeUpdate(e: DocumentEvent) = refresh()
                override fun changedUpdate(e: DocumentEvent) = refresh()
            })
        }

        modeButton = lightChip(AllIcons.Nodes.Console, "$selectedMode ⌄", "切换交互模式") { showModePopup() }
        modelButton = buildModelButton()
        val skillsButton = lightChip(AllIcons.Nodes.Plugin, "Skills", "技能", radius = 14) { notify("暂无可用技能") }
        val polishButton = squareButton(AllIcons.Actions.Edit, "润色提示词") { polishPrompt() }
        sendButton = squareButton(PaperPlaneIcon(), "发送") { send() }
        contextRing = ContextRing()

        val composer = JPanel(BorderLayout(JBUI.scale(6), 0)).apply {
            background = COMPOSER_BG
            border = BorderFactory.createCompoundBorder(
                RoundedLineBorder(BORDER_COLOR, JBUI.scale(14), 1),
                JBUI.Borders.empty(8),
            )
        }

        val bottomBar = JPanel(BorderLayout(0, 0)).apply { isOpaque = false }
        bottomBar.add(JPanel().apply {
            layout = BoxLayout(this, BoxLayout.X_AXIS)
            isOpaque = false
            add(modeButton)
            add(Box.createHorizontalStrut(JBUI.scale(3)))
            add(modelButton)
            add(Box.createHorizontalStrut(JBUI.scale(3)))
            add(skillsButton)
        }, BorderLayout.WEST)
        bottomBar.add(JPanel().apply {
            layout = BoxLayout(this, BoxLayout.X_AXIS)
            isOpaque = false
            add(contextRing)
            add(Box.createHorizontalStrut(JBUI.scale(3)))
            add(polishButton)
            add(Box.createHorizontalStrut(JBUI.scale(3)))
            add(sendButton)
        }, BorderLayout.EAST)
        bottomBar.add(Box.createHorizontalGlue(), BorderLayout.CENTER)
        composer.add(bottomBar, BorderLayout.SOUTH)

        val inputRow = JPanel(BorderLayout(6, 0)).apply {
            isOpaque = false
            add(JBLabel(AllIcons.Actions.Help).apply {
                border = JBUI.Borders.empty(0, 2, 0, 0)
            }, BorderLayout.WEST)
            add(input, BorderLayout.CENTER)
            add(iconButton(AllIcons.General.ChevronUp, "展开/收起更多操作") {
                bottomBar.isVisible = !bottomBar.isVisible
                composer.revalidate()
                composer.repaint()
            }, BorderLayout.EAST)
        }
        composer.add(inputRow, BorderLayout.CENTER)
        updateSendButton()

        return JPanel(BorderLayout()).apply {
            background = CHAT_BACKGROUND
            add(JPanel(BorderLayout()).apply {
                background = CHAT_BACKGROUND
                add(tabStrip, BorderLayout.NORTH)
                add(cardPanel, BorderLayout.CENTER)
            }, BorderLayout.CENTER)
            add(JPanel(BorderLayout()).apply {
                background = CHAT_BACKGROUND
                border = JBUI.Borders.empty(4, 8, 10, 8)
                add(composer, BorderLayout.CENTER)
            }, BorderLayout.SOUTH)
        }
    }

    private fun createSessionView(session: Session): JComponent = JBScrollPane(session.messagesPanel).apply {
        border = JBUI.Borders.empty(8, 8)
        verticalScrollBarPolicy = JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED
        horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_NEVER
        addComponentListener(object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent) {
                session.messagesPanel.revalidate()
                // 会话刚被显示出来时 viewport 才有有效高度，这里补一次切会话时被跳过的滚动。
                if (session.pendingScroll) scrollToBottom(session)
            }
        })
    }.also { showWelcome(session) }

    private fun renderRestoredMessages(session: Session) {
        val stored = session.storedMessages.filter {
            it.kind == StoredMessage.KIND_TOOL || it.content?.isNotBlank() == true
        }
        if (stored.isEmpty()) return
        hideWelcome(session)

        var currentView: AssistantView? = null
        fun viewForRound(round: Int): AssistantView {
            val view = currentView ?: addAssistantMessage(session, emptyList(), showMeta = true)
                .also { currentView = it }
            view.beginLlmCall(round)
            return view
        }

        stored.forEach { item ->
            when (item.kind) {
                StoredMessage.KIND_THINKING -> {
                    viewForRound(item.round).setThinking(item.content.orEmpty())
                }
                StoredMessage.KIND_PROCESS_TEXT -> {
                    viewForRound(item.round).setProcessText(item.content.orEmpty())
                }
                StoredMessage.KIND_TOOL -> {
                    val view = viewForRound(item.round)
                    val name = item.toolName.orEmpty()
                    view.beginToolCall(name, item.toolArgs.orEmpty(), item.toolCallId.orEmpty())
                    view.endToolCall(
                        name,
                        item.content.orEmpty(),
                        item.ok ?: true,
                        item.toolCallId.orEmpty(),
                    )
                }
                else -> when (item.role) {
                    Role.USER -> {
                        currentView = null
                        addUserMessage(session, item.content.orEmpty())
                    }
                    Role.ASSISTANT -> {
                        // 带工具调用的 AI 消息只用于 API 历史，展示层已由 thinking/tool 记录覆盖。
                        if (item.toolCalls.isEmpty()) {
                            val target = currentView
                            if (target != null && !target.hasBody) {
                                target.setBody(item.content.orEmpty())
                            } else {
                                val view = addAssistantMessage(session, emptyList(), showMeta = true)
                                view.setBody(item.content.orEmpty())
                                currentView = view
                            }
                        }
                    }
                    else -> Unit
                }
            }
        }
    }

    private fun showWelcome(session: Session) {
        if (session.welcomeView != null) return
        // 欢迎页自己用了 weighty = 1 来垂直居中，此时必须让 spacer 退出布局，
        // 否则两者会平分剩余高度，欢迎页被顶到页面下半部分。
        session.topSpacer.isVisible = false
        val welcome = buildWelcomePanel()
        session.welcomeView = welcome
        addMessageRow(session, welcome, growY = true)
        session.messagesPanel.revalidate()
        session.messagesPanel.repaint()
    }

    private fun hideWelcome(session: Session) {
        val welcome = session.welcomeView ?: return
        session.messagesPanel.remove(welcome)
        session.welcomeView = null
        session.topSpacer.isVisible = true
        // welcome 占用了 spacer 之后的第一行；只有面板里仅剩 spacer 时才从第一行重新排，
        // 避免覆盖已有消息行。
        if (session.messagesPanel.componentCount <= 1) {
            session.nextRow = 1
        }
        session.messagesPanel.revalidate()
        session.messagesPanel.repaint()
    }

    private fun buildWelcomePanel(): JComponent {
        val outer = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
            alignmentX = Component.CENTER_ALIGNMENT
            maximumSize = Dimension(Int.MAX_VALUE, Int.MAX_VALUE)
        }
        outer.add(Box.createVerticalGlue())
        outer.add(JBLabel("使用 CodeBuddy 构建").apply {
            font = font.deriveFont(Font.BOLD, JBUI.scale(20).toFloat())
            foreground = TEXT_COLOR
            horizontalAlignment = SwingConstants.CENTER
            alignmentX = Component.CENTER_ALIGNMENT
        })
        outer.add(Box.createVerticalStrut(JBUI.scale(6)))
        outer.add(JBLabel("需求拆解、计划制定，从 0 到 1 生成应用。").apply {
            font = font.deriveFont(JBUI.scale(13).toFloat())
            foreground = MUTED
            horizontalAlignment = SwingConstants.CENTER
            alignmentX = Component.CENTER_ALIGNMENT
        })
        outer.add(Box.createVerticalStrut(JBUI.scale(14)))
        outer.add(buildGuideCard())
        outer.add(Box.createVerticalGlue())
        return outer
    }

    private fun buildGuideCard(): JComponent {
        val card = object : JPanel(BorderLayout(JBUI.scale(16), JBUI.scale(12))) {
            override fun getMaximumSize(): Dimension =
                Dimension(JBUI.scale(620), preferredSize.height)
        }.apply {
            background = SURFACE
            border = BorderFactory.createCompoundBorder(
                RoundedLineBorder(CARD_BORDER, JBUI.scale(14), 1),
                JBUI.Borders.empty(16, 22),
            )
            alignmentX = Component.CENTER_ALIGNMENT
        }

        val left = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
            alignmentX = Component.LEFT_ALIGNMENT
        }
        left.add(JBLabel("欢迎来到 vibe 编程的世界", AllIcons.General.BalloonInformation, SwingConstants.LEFT).apply {
            font = font.deriveFont(Font.BOLD, JBUI.scale(14).toFloat())
            foreground = TEXT_COLOR
            iconTextGap = JBUI.scale(8)
            alignmentX = Component.LEFT_ALIGNMENT
        })
        left.add(Box.createVerticalStrut(JBUI.scale(12)))
        val bullets = listOf("使用 AI 加速编程", "数分钟完成原型设计", "轻松理解代码库")
        bullets.forEachIndexed { index, text ->
            left.add(JBLabel(text, AllIcons.Actions.Checked, SwingConstants.LEFT).apply {
                font = font.deriveFont(JBUI.scale(13).toFloat())
                foreground = TEXT_COLOR
                iconTextGap = JBUI.scale(8)
                alignmentX = Component.LEFT_ALIGNMENT
            })
            if (index < bullets.lastIndex) {
                left.add(Box.createVerticalStrut(JBUI.scale(10)))
            }
        }

        card.add(left, BorderLayout.CENTER)
        card.add(JPanel(FlowLayout(FlowLayout.CENTER, 0, 0)).apply {
            isOpaque = false
            add(JBLabel(AllIcons.Toolwindows.ToolWindowAskAI).apply {
                preferredSize = Dimension(JBUI.scale(96), JBUI.scale(96))
            })
        }, BorderLayout.EAST)
        return card
    }

    private fun installClick(component: Component, action: () -> Unit) {
        component.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (SwingUtilities.isLeftMouseButton(e)) action()
            }
        })
        if (component is java.awt.Container) {
            component.components.forEach { installClick(it, action) }
        }
    }

    private fun iconButton(icon: Icon, tooltip: String, action: () -> Unit): JComponent {
        val actionInstance = object : AnAction() {
            override fun actionPerformed(e: AnActionEvent) {
                action()
            }
        }.apply {
            templatePresentation.icon = icon
            templatePresentation.text = tooltip
        }
        return ActionButton(
            actionInstance,
            null,
            "CodeAssistant",
            Dimension(JBUI.scale(24), JBUI.scale(24)),
        ).apply {
            isFocusable = false
            toolTipText = tooltip
        }
    }

    private fun toolButton(text: String, tooltip: String, action: () -> Unit): JButton = JButton(text).apply {
        isBorderPainted = false
        isContentAreaFilled = false
        isFocusPainted = false
        foreground = MUTED
        font = font.deriveFont(Font.PLAIN, 13f)
        toolTipText = tooltip
        preferredSize = Dimension(JBUI.scale(22), JBUI.scale(22))
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        addActionListener { action() }
    }

    private fun smallIconButton(icon: Icon, tooltip: String, action: () -> Unit): JButton = JButton(icon).apply {
        isBorderPainted = false
        isContentAreaFilled = false
        isFocusPainted = false
        toolTipText = tooltip
        preferredSize = Dimension(JBUI.scale(24), JBUI.scale(24))
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        addActionListener { action() }
    }

    /** 信息型小标签（token / 耗时）：只展示数据，不响应点击，所以不给手型光标。 */
    private fun pillButton(text: String, tooltip: String): JButton = JButton(text).apply {
        isFocusPainted = false
        isBorderPainted = false
        background = PILL_BG
        foreground = JBColor(0x555555, 0xCCCCCC)
        font = font.deriveFont(Font.PLAIN, 12f)
        border = BorderFactory.createCompoundBorder(
            RoundedLineBorder(PILL_BG, JBUI.scale(9), 1),
            JBUI.Borders.empty(3, 9),
        )
        toolTipText = tooltip
    }

    private class ChipButton(
        text: String?,
        icon: Icon?,
        private val radius: Int,
        private val square: Boolean = false,
    ) : JButton(text, icon) {
        init {
            isFocusPainted = false
            isBorderPainted = false
            background = LIGHT_BG
            border = BorderFactory.createCompoundBorder(
                RoundedLineBorder(LIGHT_BG, JBUI.scale(radius), 1),
                JBUI.Borders.empty(3, 5),
            )
        }

        override fun getPreferredSize(): Dimension =
            if (square) {
                Dimension(JBUI.scale(28), JBUI.scale(28))
            } else {
                val size = super.getPreferredSize()
                Dimension(size.width, maxOf(size.height, JBUI.scale(28)))
            }

        override fun getMinimumSize(): Dimension = if (square) preferredSize else super.getMinimumSize()

        fun setFill(color: Color) {
            background = color
            border = BorderFactory.createCompoundBorder(
                RoundedLineBorder(color, JBUI.scale(radius), 1),
                (border as? javax.swing.border.CompoundBorder)?.insideBorder ?: JBUI.Borders.empty(3, 5),
            )
            repaint()
        }
    }

    private fun lightChip(icon: Icon, text: String, tooltip: String, radius: Int = 7, action: () -> Unit): JButton =
        ChipButton(text, icon, radius).apply {
            horizontalAlignment = SwingConstants.LEFT
            verticalAlignment = SwingConstants.CENTER
            alignmentY = Component.CENTER_ALIGNMENT
            iconTextGap = JBUI.scale(4)
            font = font.deriveFont(Font.PLAIN, 11f)
            foreground = TEXT_COLOR
            toolTipText = tooltip
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            addActionListener { action() }
        }

    private fun squareButton(icon: Icon, tooltip: String, action: () -> Unit): ChipButton =
        ChipButton(null, icon, 7, square = true).apply {
            horizontalAlignment = SwingConstants.CENTER
            verticalAlignment = SwingConstants.CENTER
            alignmentY = Component.CENTER_ALIGNMENT
            font = font.deriveFont(Font.PLAIN, 12f)
            toolTipText = tooltip
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            addActionListener { action() }
        }

    private fun buildModelButton(): JComponent {
        modelNameLabel = JBLabel("选择模型").apply {
            font = font.deriveFont(Font.PLAIN, 11f)
            foreground = TEXT_COLOR
        }
        contextBadge = JBLabel("256K").apply {
            font = font.deriveFont(Font.PLAIN, 10f)
            foreground = MUTED
        }
        return object : JPanel() {
            init {
                layout = BoxLayout(this, BoxLayout.X_AXIS)
            }

            override fun getPreferredSize(): Dimension {
                val size = super.getPreferredSize()
                return Dimension(size.width, maxOf(size.height, JBUI.scale(28)))
            }
        }.apply {
            background = LIGHT_BG
            alignmentY = Component.CENTER_ALIGNMENT
            border = BorderFactory.createCompoundBorder(
                RoundedLineBorder(LIGHT_BG, JBUI.scale(7), 1),
                JBUI.Borders.empty(3, 5),
            )
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            add(JBLabel(AllIcons.Toolwindows.ToolWindowAskAI))
            add(Box.createHorizontalStrut(JBUI.scale(3)))
            add(modelNameLabel)
            add(Box.createHorizontalStrut(JBUI.scale(3)))
            add(contextBadge)
            add(Box.createHorizontalStrut(JBUI.scale(3)))
            // 模型选择器的下拉指示也用同一套 chevron SVG。
            add(JBLabel(ChatPanel.chevronIcon(expanded = true)).apply {
                foreground = MUTED
            })
            installClick(this, ::showModelPopup)
        }
    }

    private fun updateSendButton() {
        if (!::sendButton.isInitialized) return
        val active = input.text.isNotBlank() && !sending
        val bg = if (active) ACCENT else LIGHT_BG
        sendButton.setFill(bg)
        sendButton.foreground = if (active) Color.WHITE else MUTED
        sendButton.repaint()
    }

    private fun finishSending() {
        sending = false
        sendingSessionId = null
        sendButton.isEnabled = true
        updateSendButton()
        input.requestFocusInWindow()
    }

    private class PaperPlaneIcon : Icon {
        override fun paintIcon(c: Component?, g: Graphics, x: Int, y: Int) {
            val g2 = g.create() as Graphics2D
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g2.translate(x, y)
            val size = iconWidth
            g2.color = c?.foreground ?: Color.WHITE
            g2.stroke = BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g2.drawPolygon(Polygon(
                intArrayOf(size / 2, size - 2, size / 2, 2),
                intArrayOf(1, size - 3, size - 5, size - 3),
                4,
            ))
            g2.drawLine(2, size - 3, size / 2, size - 5)
            g2.drawLine(size - 2, size - 3, size / 2, size - 5)
            g2.dispose()
        }

        override fun getIconWidth(): Int = JBUI.scale(14)
        override fun getIconHeight(): Int = JBUI.scale(14)
    }

    private class ContextRing : JPanel() {
        var ratio: Double = 0.0
            set(value) {
                field = value.coerceIn(0.0, 1.0)
                repaint()
            }

        init {
            isOpaque = false
            alignmentY = Component.CENTER_ALIGNMENT
            preferredSize = Dimension(JBUI.scale(14), JBUI.scale(14))
            minimumSize = preferredSize
            toolTipText = "上下文用量"
        }

        override fun paintComponent(g: Graphics) {
            super.paintComponent(g)
            val g2 = g.create() as Graphics2D
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            val diameter = (minOf(width, height) - 4).coerceAtLeast(1)
            val x = (width - diameter) / 2
            val y = (height - diameter) / 2
            g2.stroke = BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g2.color = LIGHT_BG
            g2.drawOval(x, y, diameter, diameter)
            if (ratio > 0.0) {
                g2.color = if (ratio > 0.9) Color(0xE5A23C) else ACCENT
                g2.drawArc(x, y, diameter, diameter, -90, (360 * ratio).toInt())
            }
            g2.dispose()
        }
    }

    private fun messageText(text: String = "", muted: Boolean = false): JTextArea =
        object : JTextArea(text, 1, 40) {
            override fun getMaximumSize(): Dimension = Dimension(JBUI.scale(560), preferredSize.height)
        }.apply {
            isEditable = false
            isOpaque = false
            lineWrap = true
            wrapStyleWord = true
            border = JBUI.Borders.empty()
            font = font.deriveFont(13f)
            foreground = if (muted) MUTED else TEXT_COLOR
            alignmentX = Component.LEFT_ALIGNMENT
            caretPosition = 0
            select(0, 0)
        }

    private fun addUserMessage(session: Session, text: String) {
        hideWelcome(session)
        val maxWidth = JBUI.scale(320)
        val probe = JBLabel()
        probe.font = probe.font.deriveFont(12f)
        val fm = probe.getFontMetrics(probe.font)
        val lines = mutableListOf<String>()
        text.split('\n').forEach { paragraph ->
            if (paragraph.isEmpty()) {
                lines.add("")
                return@forEach
            }
            var line = StringBuilder()
            var width = 0
            for (ch in paragraph) {
                val cw = fm.charWidth(ch)
                if (width + cw > maxWidth && line.isNotEmpty()) {
                    lines.add(line.toString())
                    line = StringBuilder()
                    width = 0
                }
                line.append(ch)
                width += cw
            }
            lines.add(line.toString())
        }

        val textPanel = JPanel(GridBagLayout()).apply { isOpaque = false }
        lines.forEachIndexed { index, line ->
            textPanel.add(JBLabel(line).apply {
                font = font.deriveFont(12f)
                foreground = TEXT_COLOR
            }, GridBagConstraints().apply {
                gridx = 0
                gridy = index
                weightx = 1.0
                anchor = GridBagConstraints.WEST
                fill = GridBagConstraints.NONE
                insets = JBUI.insets(0, 0, if (index < lines.lastIndex) JBUI.scale(2) else 0, 0)
            })
        }

        val bubbleCard = JPanel(BorderLayout()).apply {
            background = CHAT_BACKGROUND
            border = BorderFactory.createCompoundBorder(
                RoundedLineBorder(CARD_BORDER, JBUI.scale(12), 1),
                JBUI.Borders.empty(8, 12),
            )
            add(textPanel, BorderLayout.CENTER)
        }

        val wrapper = JPanel(BorderLayout()).apply {
            isOpaque = false
            add(bubbleCard, BorderLayout.EAST)
        }
        addMessageRow(session, wrapper, fillWidth = true)
        scrollToBottom(session)
    }

    private fun addAssistantMessage(
        session: Session,
        thinkingLines: List<String>,
        showMeta: Boolean = false,
        showWaiting: Boolean = false,
    ): AssistantView {
        val card = JPanel(GridBagLayout()).apply {
            isOpaque = false
            // 只留底部 4：消息行本身上下各 4，相邻消息间距固定为 8。
            border = JBUI.Borders.empty(0, 0, 4, 0)
        }

        val timeline = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
            alignmentX = Component.LEFT_ALIGNMENT
            isVisible = thinkingLines.isNotEmpty()
        }
        // thinkingLines 原本只用来决定 timeline 是否可见，内容被直接丢掉，
        // 首轮发送时那几条“读取上下文”的步骤完全看不到。
        thinkingLines.forEachIndexed { index, line ->
            timeline.add(JBLabel(line).apply {
                font = font.deriveFont(Font.PLAIN, 11f)
                foreground = MUTED
                alignmentX = Component.LEFT_ALIGNMENT
                // 最后一条提示与后续步骤之间留 6，和 addStep 的步骤间距保持一致。
                border = JBUI.Borders.empty(
                    1,
                    0,
                    if (index == thinkingLines.lastIndex) JBUI.scale(6) else 0,
                    0,
                )
                // BoxLayout 会按 maximumSize 拉伸，不锁高度的话每行会吃掉整个 timeline。
                maximumSize = Dimension(Int.MAX_VALUE, preferredSize.height)
            })
        }
        val body = object : ChipHtmlPane() {
            // HTML 里的表格和长行会按内容算出很宽的 preferredSize，撑大 GridBag 的列宽后
            // 整块内容被视口裁掉。这里先按父容器宽度重新布局，表格单元格才会按列宽折行。
            override fun getPreferredSize(): Dimension {
                val available = parent?.width ?: 0
                if (available > 0 && width != available) {
                    setSize(available, height.coerceAtLeast(1))
                }
                val pref = super.getPreferredSize()
                return if (available > 0) Dimension(available, pref.height) else pref
            }

            override fun getMaximumSize(): Dimension =
                Dimension(Int.MAX_VALUE, preferredSize.height)
        }.apply {
            isEditable = false
            isOpaque = false
            border = JBUI.Borders.empty()
            foreground = TEXT_COLOR
            // 兜底字体：即使 HTML 的 font-size 样式没被解析，正文也比其它区域大一档。
            font = font.deriveFont(Font.PLAIN, 13f)
            alignmentX = Component.LEFT_ALIGNMENT
            // 正文里的 Markdown 链接点击后用系统浏览器打开。
            addHyperlinkListener { event ->
                if (event.eventType == javax.swing.event.HyperlinkEvent.EventType.ACTIVATED) {
                    event.url?.let { BrowserUtil.browse(it.toString()) }
                }
            }
            // 行内代码的圆角底色由 ChipHtmlPane 的视图扩展提供。
            text = ChatPanel.markdownToHtml("")
            caretPosition = 0
            select(0, 0)
            isVisible = false
        }

        val meta = JPanel(FlowLayout(FlowLayout.LEFT, 6, 0)).apply {
            isOpaque = false
            alignmentX = Component.LEFT_ALIGNMENT
            isVisible = showMeta
        }
        // 反馈按钮目前没有后端，点击给出明确提示，避免看起来像坏掉的按钮。
        meta.add(toolButton("👍", "赞") { notify("反馈功能暂未开放") })
        meta.add(toolButton("👎", "踩") { notify("反馈功能暂未开放") })
        meta.add(toolButton("⋯", "更多") { notify("暂无可用的更多操作") })
        val tokenLabel = pillButton("0 tokens", "Token 用量")
        val timeLabel = pillButton("0.0s", "耗时")
        meta.add(tokenLabel)
        meta.add(timeLabel)

        val metaHolder = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
            alignmentX = Component.LEFT_ALIGNMENT
            isVisible = false
            add(Box.createVerticalStrut(JBUI.scale(3)))
            add(meta)
        }

        fun addCardRow(component: JComponent, gridy: Int, fill: Int, top: Int = 0) {
            card.add(component, GridBagConstraints().apply {
                gridx = 0
                this.gridy = gridy
                weightx = 1.0
                weighty = 0.0
                this.fill = fill
                anchor = GridBagConstraints.WEST
                insets = JBUI.insets(top, 0, 0, 0)
            })
        }

        // 等待首个 token 期间显示的占位行，收到第一个流式事件后隐藏。
        val waitingLabel = JBLabel("等待模型响应...").apply {
            font = font.deriveFont(Font.PLAIN, 11f)
            foreground = MUTED
            alignmentX = Component.LEFT_ALIGNMENT
            isVisible = showWaiting
        }

        addCardRow(waitingLabel, 0, GridBagConstraints.NONE)
        addCardRow(timeline, 1, GridBagConstraints.HORIZONTAL)
        // 步骤区与正文之间留 8，正文与底部操作按钮之间留 4，形成 8 / 4 的层级节奏。
        addCardRow(body, 2, GridBagConstraints.HORIZONTAL, top = JBUI.scale(8))
        addCardRow(metaHolder, 3, GridBagConstraints.NONE, top = JBUI.scale(4))

        addMessageRow(session, card)
        val refresh = { scroll: Boolean ->
            // 思考区从隐藏变为可见时，BoxLayout/GridBagLayout 的父容器可能仍然是
            // valid 状态，只 revalidate messagesPanel 不会重新计算 timeline 的高度。
            timeline.revalidate()
            card.revalidate()
            session.messagesPanel.revalidate()
            session.messagesPanel.repaint()
            if (scroll) scrollToBottom(session)
        }
        refresh(false)

        return AssistantView(card, timeline, body, metaHolder, tokenLabel, timeLabel, waitingLabel, refresh)
    }

    private fun scrollToBottom(session: Session) {
        getApplication().invokeLater {
            session.messagesPanel.revalidate()
            session.messagesPanel.repaint()
            val scrollPane = session.view as? JScrollPane ?: return@invokeLater
            if (scrollPane.viewport.height <= 0) {
                // 视图还没拿到有效尺寸，此时滚动无效，等 componentResized 再补一次。
                session.pendingScroll = true
                return@invokeLater
            }
            session.pendingScroll = false
            // revalidate 只是提交布局请求；先 validate 再读 maximum，避免用旧的最大值导致滚不到底部。
            scrollPane.validate()
            val bar = scrollPane.verticalScrollBar
            bar.value = bar.maximum
        }
    }

    fun newSession() {
        val meta = store.createSession(nextSessionTitle())
        val session = Session(meta)
        sessions.add(session)
        session.view = createSessionView(session)
        cardPanel.add(session.view, session.id)
        switchSession(sessions.lastIndex)
    }

    private fun nextSessionTitle(): String {
        val used = sessions.mapTo(mutableSetOf()) { it.title }
        var index = 1
        while ("Chat $index" in used) index++
        return "Chat $index"
    }

    fun showHistory() {
        if (sessions.isEmpty()) return
        val popup = JPopupMenu()
        sessions.forEachIndexed { index, session ->
            val marker = if (index == activeSessionIndex) "✓ " else "   "
            popup.add(JMenuItem("$marker${session.title}").apply {
                addActionListener { switchSession(index) }
            })
        }
        popup.show(tabStrip, 0, tabStrip.height)
    }

    fun openSettings() {
        ShowSettingsUtil.getInstance().showSettingsDialog(project, OverviewConfigurable::class.java)
        // 设置对话框关闭后同步模型名称和上下文长度。
        refreshModels()
    }

    private fun closeSession(index: Int) {
        if (index !in sessions.indices) return
        val target = sessions[index]
        if (target.id == sendingSessionId) {
            notify("当前会话正在生成回复，请稍后再关闭")
            return
        }
        if (sessions.size == 1) {
            resetSession()
            return
        }
        val removed = sessions.removeAt(index)
        cardPanel.remove(removed.view)
        store.deleteSession(removed.id)
        if (activeSessionIndex >= sessions.size) {
            activeSessionIndex = sessions.lastIndex
        } else if (index < activeSessionIndex) {
            activeSessionIndex--
        }
        switchSession(activeSessionIndex)
    }

    private fun resetSession() {
        val session = sessions[activeSessionIndex]
        store.clearMessages(session.id)
        session.messages.clear()
        session.storedMessages = emptyList()
        session.tokenUsage = 0
        lastTokenUsage = 0
        session.messagesPanel.removeAll()
        // removeAll 会把占位行一起移除，必须重新挂回去，否则又回到垂直居中。
        session.attachSpacer()
        session.nextRow = 1
        session.welcomeView = null
        showWelcome(session)
        (session.view as? JScrollPane)?.verticalScrollBar?.value = 0
        updateContextRing()
    }

    private fun switchSession(index: Int) {
        if (index !in sessions.indices) return
        activeSessionIndex = index
        store.setActiveSessionId(sessions[index].id)
        (cardPanel.layout as CardLayout).show(cardPanel, sessions[index].id)
        lastTokenUsage = sessions[index].tokenUsage
        updateContextRing()
        rebuildTabs()
        input.requestFocusInWindow()
        // 切回会话时默认落在最新一条对话上，而不是停在历史消息顶部。
        scrollToBottom(sessions[index])
    }

    private fun rebuildTabs() {
        tabStrip.removeAll()
        sessions.forEachIndexed { index, session ->
            val active = index == activeSessionIndex
            val tab = JPanel(BorderLayout()).apply {
                isOpaque = true
                background = if (active) CHAT_BACKGROUND else PILL_BG
                border = BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(
                        0, 0, if (active) 2 else 0, 0,
                        if (active) ACCENT else BORDER_COLOR,
                    ),
                    JBUI.Borders.empty(6, 10, 6, 6),
                )
                preferredSize = Dimension(JBUI.scale(160), JBUI.scale(32))
                maximumSize = Dimension(JBUI.scale(190), JBUI.scale(32))
            }
            val shortTitle = if (session.title.length > 12) session.title.take(11) + "…" else session.title
            val titleLabel = JBLabel(shortTitle).apply {
                font = font.deriveFont(if (active) Font.BOLD else Font.PLAIN, 12f)
                foreground = if (active) TEXT_COLOR else MUTED
            }
            tab.add(titleLabel, BorderLayout.WEST)
            val close = iconButton(AllIcons.Actions.Close, "删除会话") { closeSession(index) }
            close.addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) {
                    e.consume()
                }
            })
            tab.add(close, BorderLayout.EAST)
            installClick(titleLabel) { switchSession(index) }
            tab.addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) {
                    if (SwingUtilities.isLeftMouseButton(e)) switchSession(index)
                }
            })
            tabStrip.add(tab)
        }
        tabStrip.revalidate()
        tabStrip.repaint()
    }

    private fun refreshModels() {
        val settings = LlmSettings.getInstance().settings
        val name = if (settings.models.isEmpty()) {
            "选择模型"
        } else {
            settings.getActiveModel().displayName.ifBlank { "选择模型" }
        }
        modelNameLabel.text = name
        contextBadge.text = formatContextLength(settings.contextLength)
        updateContextRing()
    }

    private fun updateContextRing() {
        val length = LlmSettings.getInstance().settings.contextLength
        contextRing.ratio = if (length > 0) lastTokenUsage.toDouble() / length else 0.0
        contextRing.toolTipText = "上下文用量 $lastTokenUsage / $length"
    }

    private fun formatContextLength(length: Int): String =
        // 四舍五入到 K，和设置页里 contextLengthInK 的取整方式保持一致，
        // 否则 1500 会被显示成「1K」。
        if (length >= 1000) "${(length + 500) / 1000}K" else length.toString()

    private fun showModePopup() {
        val popup = JPopupMenu()
        listOf("Craft", "Chat").forEach { mode ->
            popup.add(JMenuItem(mode).apply {
                addActionListener {
                    selectedMode = mode
                    modeButton.text = "$mode ⌄"
                    popup.isVisible = false
                }
            })
        }
        popup.show(modeButton, 0, modeButton.height)
    }

    private fun polishPrompt() {
        val text = input.text.trim()
        if (text.isEmpty()) {
            notify("请先输入提示词")
            return
        }
        if (!text.startsWith("请")) {
            input.text = "请$text"
            // 重设 text 会把光标丢回开头，继续输入时会插到“请”前面。
            input.caretPosition = input.document.length
        }
        input.requestFocusInWindow()
    }

    private fun showModelPopup() {
        val settings = LlmSettings.getInstance().settings
        val models = settings.models.toList()
        val popup = JPopupMenu().apply { border = JBUI.Borders.empty() }

        val root = JPanel(BorderLayout()).apply {
            background = SURFACE
            border = JBUI.Borders.empty()
        }
        root.add(JBLabel("内置模型").apply {
            font = font.deriveFont(Font.BOLD, JBUI.scale(13).toFloat())
            foreground = TEXT_COLOR
            border = JBUI.Borders.empty(10, 12, 6, 12)
        }, BorderLayout.NORTH)

        val list = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            background = SURFACE
        }
        if (models.isEmpty()) {
            list.add(JBLabel("请先在设置中添加模型").apply {
                font = font.deriveFont(JBUI.scale(12).toFloat())
                foreground = MUTED
                border = JBUI.Borders.empty(8, 12)
                alignmentX = Component.LEFT_ALIGNMENT
            })
        } else {
            val activeDisplayName = settings.getActiveModel().displayName
            models.forEach { model ->
                val selected = model.displayName == activeDisplayName
                val row = JPanel(BorderLayout(JBUI.scale(8), 0)).apply {
                    background = SURFACE
                    border = JBUI.Borders.empty(6, 12)
                    maximumSize = Dimension(Int.MAX_VALUE, JBUI.scale(34))
                    cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                }
                val left = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
                    isOpaque = false
                }
                left.add(JBLabel(AllIcons.Toolwindows.ToolWindowAskAI))
                left.add(JBLabel(model.displayName.ifBlank { model.name }).apply {
                    font = font.deriveFont(Font.BOLD, JBUI.scale(12).toFloat())
                    foreground = TEXT_COLOR
                })
                left.add(JBLabel(formatContextLength(settings.contextLength)).apply {
                    font = font.deriveFont(JBUI.scale(11).toFloat())
                    foreground = MUTED
                })
                left.add(JBLabel("High").apply {
                    font = font.deriveFont(JBUI.scale(11).toFloat())
                    foreground = MUTED
                })
                row.add(left, BorderLayout.WEST)
                row.add(JBLabel("${if (selected) "✓ " else ""}0.00x").apply {
                    font = font.deriveFont(JBUI.scale(11).toFloat())
                    foreground = if (selected) JBColor(0x299438, 0x6BBF59) else MUTED
                    horizontalAlignment = SwingConstants.RIGHT
                }, BorderLayout.EAST)
                installClick(row) {
                    settings.activeModelName = model.displayName
                    refreshModels()
                    popup.isVisible = false
                }
                list.add(row)
            }
        }
        root.add(list, BorderLayout.CENTER)

        val footer = JPanel(BorderLayout()).apply {
            background = SURFACE
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, BORDER_COLOR),
                JBUI.Borders.empty(6, 12),
            )
        }
        val footerLabel = { text: String ->
            JBLabel(text).apply {
                font = font.deriveFont(JBUI.scale(12).toFloat())
                foreground = TEXT_COLOR
                cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                addMouseListener(object : MouseAdapter() {
                    override fun mouseClicked(e: MouseEvent) {
                        popup.isVisible = false
                        openSettings()
                    }
                })
            }
        }
        footer.add(footerLabel("添加自定义模型"), BorderLayout.WEST)
        footer.add(footerLabel("打开配置文件"), BorderLayout.EAST)
        root.add(footer, BorderLayout.SOUTH)

        val preferred = root.preferredSize
        root.preferredSize = Dimension(maxOf(preferred.width, JBUI.scale(360)), preferred.height)
        popup.add(root)
        popup.pack()
        popup.show(modelButton, 0, -popup.preferredSize.height)
    }

    private fun send() {
        if (sending) return
        val text = input.text.trim()
        if (text.isEmpty()) return

        val settings = LlmSettings.getInstance().settings
        val profile = settings.getActiveModel()
        if (profile.apiKey.isBlank()) {
            notify("请先配置 API Key：Settings > CodeBuddy")
            return
        }

        val session = sessions[activeSessionIndex]
        val userMessage = Message.user(text)
        // 快照必须包含本轮用户消息之前的历史；用户消息立即加入内存历史，
        // 这样调用失败或取消后，下一轮仍然能带上这条消息。
        val historySnapshot = session.messages.toList()
        session.messages.add(userMessage)
        addUserMessage(session, text)
        store.appendMessages(session.id, listOf(userMessage.toStored()))
        input.inputContext?.endComposition()
        input.text = ""
        val view = addAssistantMessage(
            session,
            // 不预置任何占位步骤，步骤区只展示真实发生的思考/工具调用。
            emptyList(),
            showWaiting = true,
        )
        sending = true
        sendingSessionId = session.id
        updateSendButton()
        sendButton.isEnabled = false
        val start = System.currentTimeMillis()

        val agent = com.example.ide.agent.AgentPoolService.getInstance(project).agent(settings)

        ProgressManager.getInstance().run(object : Task.Backgroundable(project, "CodeBuddy", true) {
            override fun onCancel() {
                getApplication().invokeLater { view.abort("已取消") }
            }

            override fun onFinished() {
                // 任务可能在进入 run 之前就被取消，onFinished 能保证发送状态恢复。
                getApplication().invokeLater { finishSending() }
            }

            override fun run(indicator: ProgressIndicator) {
                val answer = StringBuilder()
                val roundThinking = StringBuilder()
                val roundContent = StringBuilder()
                var round = 0
                var lastRoundHadTools = false
                val processRecords = mutableListOf<StoredMessage>()
                // 已发起但还没拿到结果的工具调用；取消/失败时要按「已中断」落库。
                val pendingTools = mutableMapOf<String, Pair<String, String>>()
                try {
                    val context = ApplicationManager.getApplication()
                        .runReadAction<List<Message>> { PsiContextBuilder.build(project) }
                    val prefixSize = context.size + historySnapshot.size + 1
                    var result: AgentResult? = null
                    runBlocking {
                        agent.runStream(text, context + historySnapshot).collect { event ->
                            // 取消只改了 UI 状态，流本身不会自己停；不在这里中断的话
                            // 后台会继续把剩余的 LLM 请求和工具调用跑完。
                            if (indicator.isCanceled) {
                                throw com.intellij.openapi.progress.ProcessCanceledException()
                            }
                            when (event) {
                                is AgentStreamEvent.LlmCallStarted -> {
                                    round = event.round
                                    roundThinking.setLength(0)
                                    roundContent.setLength(0)
                                    getApplication().invokeLater { view.beginLlmCall(event.round) }
                                }
                                is AgentStreamEvent.ThinkingToken -> {
                                    roundThinking.append(event.text)
                                    getApplication().invokeLater { view.appendThinking(event.text) }
                                }
                                is AgentStreamEvent.Token -> {
                                    answer.append(event.text)
                                    roundContent.append(event.text)
                                    getApplication().invokeLater { view.appendAnswer(event.text) }
                                }
                                is AgentStreamEvent.LlmCallFinished -> {
                                    lastRoundHadTools = event.hasToolCalls
                                    if (roundThinking.isNotBlank()) {
                                        processRecords += StoredMessage.thinking(
                                            roundThinking.toString(),
                                            round = round,
                                        )
                                    }
                                    if (event.hasToolCalls && roundContent.isNotBlank()) {
                                        processRecords += StoredMessage.processText(
                                            roundContent.toString(),
                                            round = round,
                                        )
                                    }
                                    roundThinking.setLength(0)
                                    if (event.hasToolCalls) roundContent.setLength(0)
                                    getApplication().invokeLater { view.endLlmCall(event.hasToolCalls) }
                                }
                                is AgentStreamEvent.ToolCallStarted -> {
                                    // 没有 callId 时用「名称#轮次」兜底，保证同一轮同名工具不互相覆盖。
                                    pendingTools[event.callId.ifBlank { "${event.name}#$round" }] =
                                        event.name to event.arguments
                                    getApplication().invokeLater {
                                        view.beginToolCall(event.name, event.arguments, event.callId, event.icon)
                                    }
                                }
                                is AgentStreamEvent.ToolExecuted -> {
                                    pendingTools.remove(event.callId)
                                    processRecords += StoredMessage.tool(
                                        name = event.name,
                                        arguments = event.arguments,
                                        result = event.content,
                                        ok = event.ok,
                                        callId = event.callId,
                                        round = round,
                                    )
                                    getApplication().invokeLater {
                                        view.endToolCall(event.name, event.content, event.ok, event.callId)
                                    }
                                }
                                is AgentStreamEvent.Complete -> result = event.result
                            }
                        }
                    }
                    if (indicator.isCanceled) {
                        throw com.intellij.openapi.progress.ProcessCanceledException()
                    }
                    val agentResult = result ?: error("流式对话未返回结果")
                    // 最后一轮仍在请求工具，说明流程在最大步数处结束，不能把该轮内容当成最终回复。
                    val incomplete = lastRoundHadTools
                    val finalAnswer = if (incomplete) null else Message.assistant(agentResult.answer)
                        .takeIf { it.content?.isNotBlank() == true }
                    val conversationalMessages = agentResult.messages
                        .filter { it.role != Role.SYSTEM }
                        .toMutableList()
                        .apply { finalAnswer?.let { add(it) } }

                    session.messages.clear()
                    session.messages.addAll(conversationalMessages)

                    val newMessages = agentResult.messages.drop(prefixSize) + listOfNotNull(finalAnswer)
                    store.appendMessages(
                        session.id,
                        processRecords + newMessages.map { it.toStored() },
                    )
                    // 已经落库，清空避免异常路径重复写入同一批记录。
                    processRecords.clear()
                    // 用设置里的「每 token 字符数」估算，之前硬编码 4，中文场景会明显偏低。
                    val tokens = answer.length / settings.charsPerToken.coerceAtLeast(1) + 1
                    getApplication().invokeLater {
                        session.tokenUsage = tokens
                        if (sessions.getOrNull(activeSessionIndex)?.id == session.id) {
                            lastTokenUsage = tokens
                            updateContextRing()
                        }
                        view.finish(
                            finalAnswer = if (incomplete) "" else agentResult.answer,
                            tokens = tokens,
                            seconds = (System.currentTimeMillis() - start) / 1000.0,
                            incomplete = incomplete,
                        )
                    }
                } catch (e: Exception) {
                    val canceled = e is com.intellij.openapi.progress.ProcessCanceledException ||
                        e is kotlinx.coroutines.CancellationException
                    // 取消/失败时也要把已产生的过程落库，否则重新打开会话会看不到
                    // 这一轮的思考、正文和（执行到一半的）工具调用。
                    if (roundThinking.isNotBlank()) {
                        processRecords += StoredMessage.thinking(roundThinking.toString(), round = round)
                        roundThinking.setLength(0)
                    }
                    if (roundContent.isNotBlank()) {
                        processRecords += StoredMessage.processText(roundContent.toString(), round = round)
                        roundContent.setLength(0)
                    }
                    pendingTools.forEach { (callId, tool) ->
                        processRecords += StoredMessage.tool(
                            name = tool.first,
                            arguments = tool.second,
                            result = if (canceled) "已取消" else "未执行完成",
                            ok = false,
                            callId = callId,
                            round = round,
                        )
                    }
                    pendingTools.clear()
                    if (processRecords.isNotEmpty()) {
                        // 存储失败不能影响用户的取消/错误提示。
                        runCatching { store.appendMessages(session.id, processRecords) }
                        processRecords.clear()
                    }
                    getApplication().invokeLater {
                        view.abort(
                            if (canceled) "已取消"
                            else "调用失败: ${e.message ?: e.javaClass.simpleName}",
                        )
                    }
                }
            }
        })
    }

    private fun notify(message: String) {
        NotificationGroupManager.getInstance()
            .getNotificationGroup("Code Assistant")
            .createNotification(message, NotificationType.WARNING)
            .notify(project)
    }

    companion object {
        private val CHAT_BACKGROUND = JBColor(0xF5F6F8, 0x2B2B2B)
        private val SURFACE = JBColor(0xFFFFFF, 0x3C3C3C)
        private val COMPOSER_BG = JBColor(0xFFFFFF, 0x3C3C3C)
        private val BORDER_COLOR = JBColor(0xE5E7EB, 0x4A4A4A)
        private val CARD_BORDER = JBColor(0xE5E7EB, 0x4A4A4A)
        private val PILL_BG = JBColor(0xF0F2F5, 0x454545)
        private val LIGHT_BG = JBColor(0xEFEFEF, 0x4A4A4A)
        private val ACCENT = JBColor(0x2F6FED, 0x5B8CFF)
        private val MUTED = JBColor(0x8C8C8C, 0x9E9E9E)
        private val TEXT_COLOR = JBColor(0x222222, 0xDDDDDD)
        private val BUBBLE_COLOR = JBColor(0xFFFFFF, 0x414141)
        private val AVATAR_COLOR = JBColor(0x2F6FED, 0x5B8CFF)
        private val BRAND_DARK = JBColor(0x2B3245, 0x1E2430)

        /**
         * 按字体宽度把文本折成多行。
         * - 显式 \n（含 \r\n）视为强制换行，空行也保留一行；
         * - 每行宽度不超过 maxWidth，至少容纳一个字符，避免宽度过小时死循环。
         */
        fun wrapTextLines(text: String, maxWidth: Int, metrics: FontMetrics): List<String> {
            val width = maxWidth.coerceAtLeast(JBUI.scale(40))
            val lines = mutableListOf<String>()
            text.split('\n').forEach { raw ->
                val paragraph = raw.trimEnd('\r')
                if (paragraph.isEmpty()) {
                    lines.add("")
                    return@forEach
                }
                var start = 0
                while (start < paragraph.length) {
                    var end = start
                    var used = 0
                    while (end < paragraph.length) {
                        val charWidth = metrics.charWidth(paragraph[end])
                        if (used + charWidth > width && end > start) break
                        used += charWidth
                        end++
                    }
                    lines.add(paragraph.substring(start, end))
                    start = end
                }
            }
            return if (lines.isEmpty()) listOf("") else lines
        }

        // 对话里所有折叠/展开统一用同一套细线 chevron SVG，颜色跟随组件前景色。
        private const val CHEVRON_RIGHT_SVG = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <path d="m9 6 6 6-6 6"/>
</svg>"""

        private const val CHEVRON_DOWN_SVG = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <path d="m6 9 6 6 6-6"/>
</svg>"""

        /** 折叠态是向右的 chevron，展开态是向下的 chevron。 */
        fun chevronIcon(expanded: Boolean, size: Int = 12): Icon =
            SvgIcon.of(if (expanded) CHEVRON_DOWN_SVG else CHEVRON_RIGHT_SVG, JBUI.scale(size))

        fun stepTextArea(): JTextArea = object : JTextArea("", 1, 40) {
            override fun getMaximumSize(): Dimension = Dimension(JBUI.scale(560), preferredSize.height)
        }.apply {
            isEditable = false
            isOpaque = false
            lineWrap = true
            wrapStyleWord = true
            border = JBUI.Borders.empty()
            font = font.deriveFont(13f)
            foreground = MUTED
            alignmentX = Component.LEFT_ALIGNMENT
            caretPosition = 0
            select(0, 0)
        }

        fun plainTextHtml(raw: String): String {
            val color = "#%06X".format(TEXT_COLOR.rgb and 0xFFFFFF)
            // 最终回复是对话页面的主内容，字号比消息/工具行（13pt）大一档。
            return "<html><body text=\"$color\" face=\"Dialog\" style=\"font-size:13px;margin:0\">" +
                escapeHtml(raw).replace("\n", "<br>") + "</body></html>"
        }

        fun thinkingHtml(raw: String): String {
            val color = "#%06X".format(MUTED.rgb and 0xFFFFFF)
            return "<html><body text=\"$color\" face=\"Dialog\" style=\"font-size:11px;margin:0\">" +
                escapeHtml(raw).replace("\n", "<br>") + "</body></html>"
        }

        /**
         * 块级解析 + 行内解析两层：
         * 块级负责标题 / 列表 / 代码块 / 引用 / 分隔线 / 段落，
         * 行内负责行内代码、链接、粗体、斜体、删除线。
         */
        fun markdownToHtml(raw: String): String {
            val text = hex(TEXT_COLOR)
            val muted = hex(MUTED)
            val codeBg = hex(LIGHT_BG)
            val border = hex(CARD_BORDER)
            val html = StringBuilder(
                "<html><body text=\"$text\" face=\"Dialog\" style=\"font-size:13px;margin:0\">",
            )
            val lines = raw.lines()
            var index = 0
            // 1 = 当前处于 <ul>，2 = 当前处于 <ol>，0 = 不在列表中
            var listType = 0

            fun closeList() {
                when (listType) {
                    1 -> html.append("</ul>")
                    2 -> html.append("</ol>")
                }
                listType = 0
            }

            while (index < lines.size) {
                val trimmed = lines[index].trimStart()

                // 代码块：``` 开头，收集到下一个 ``` 为止，语言标记作为标签展示
                if (trimmed.startsWith("```")) {
                    closeList()
                    val lang = trimmed.removePrefix("```").trim()
                    val code = StringBuilder()
                    index++
                    while (index < lines.size && !lines[index].trimStart().startsWith("```")) {
                        if (code.isNotEmpty()) code.append('\n')
                        code.append(lines[index])
                        index++
                    }
                    if (index < lines.size) index++
                    html.append(codeBlock(code.toString(), lang, codeBg, muted))
                    continue
                }

                if (trimmed.isEmpty()) {
                    closeList()
                    index++
                    continue
                }

                // Markdown 表格：表头行 + 分隔行（|---|）+ 若干数据行。
                // 用 width="100%" 的表格承载，单元格文本会按列宽折行，
                // 长表格行不会再横向溢出、被右侧裁掉。
                if (trimmed.startsWith("|") &&
                    index + 1 < lines.size &&
                    isTableSeparator(lines[index + 1])
                ) {
                    closeList()
                    val header = splitTableRow(trimmed)
                    index += 2
                    val rows = mutableListOf<List<String>>()
                    while (index < lines.size && lines[index].trimStart().startsWith("|")) {
                        rows += splitTableRow(lines[index])
                        index++
                    }
                    html.append(tableBlock(header, rows))
                    continue
                }

                // 标题：#### ~ #
                val heading = Regex("^(#{1,4})\\s+(.*)").find(trimmed)
                if (heading != null) {
                    closeList()
                    html.append(headingBlock(heading.groupValues[1].length, inlineMarkdown(heading.groupValues[2])))
                    index++
                    continue
                }

                // 分隔线
                if (Regex("^(-{3,}|\\*{3,}|_{3,})\$").matches(trimmed)) {
                    closeList()
                    html.append("<hr>")
                    index++
                    continue
                }

                // 引用块：连续的 > 行合并为一段
                if (trimmed.startsWith(">")) {
                    closeList()
                    val quote = StringBuilder()
                    while (index < lines.size) {
                        val current = lines[index].trimStart()
                        if (!current.startsWith(">")) break
                        if (quote.isNotEmpty()) quote.append("<br>")
                        quote.append(inlineMarkdown(current.removePrefix(">").trimStart()))
                        index++
                    }
                    html.append(quoteBlock(quote.toString(), border, muted))
                    continue
                }

                // 无序列表
                val bullet = Regex("^[-*+]\\s+(.*)").find(trimmed)
                if (bullet != null) {
                    if (listType != 1) {
                        closeList()
                        html.append("<ul>")
                        listType = 1
                    }
                    html.append("<li style=\"margin-top:3px\">").append(inlineMarkdown(bullet.groupValues[1])).append("</li>")
                    index++
                    continue
                }

                // 有序列表
                val ordered = Regex("^(\\d+)[.)]\\s+(.*)").find(trimmed)
                if (ordered != null) {
                    if (listType != 2) {
                        closeList()
                        html.append("<ol>")
                        listType = 2
                    }
                    html.append("<li style=\"margin-top:3px\">").append(inlineMarkdown(ordered.groupValues[2])).append("</li>")
                    index++
                    continue
                }

                // 普通段落
                closeList()
                html.append("<p style=\"margin-top:6px\">")
                    .append(inlineMarkdown(trimmed))
                    .append("</p>")
                index++
            }
            closeList()
            html.append("</body></html>")
            return html.toString()
        }

        /** 表格分隔行：| --- | :---: | ---: | 等写法都算。 */
        private fun isTableSeparator(line: String): Boolean {
            val cells = line.trim().trim('|').trim()
            if (cells.isEmpty()) return false
            return cells.split("|").all { cell -> Regex("^\\s*:?-{3,}:?\\s*\$").matches(cell) }
        }

        private fun splitTableRow(row: String): List<String> =
            row.trim().trim('|').split("|").map { it.trim() }

        /** 表格固定 100% 宽度，单元格文本按列宽折行，长行不再被右侧裁掉。 */
        private fun tableBlock(header: List<String>, rows: List<List<String>>): String {
            val headerBg = hex(LIGHT_BG)
            val sb = StringBuilder("<table border=\"1\" cellspacing=\"0\" cellpadding=\"4\" width=\"100%\">")
            sb.append("<tr>")
            header.forEach { cell ->
                sb.append("<th bgcolor=\"").append(headerBg).append("\">")
                    .append(inlineMarkdown(cell)).append("</th>")
            }
            sb.append("</tr>")
            rows.forEach { row ->
                sb.append("<tr>")
                row.forEach { cell ->
                    sb.append("<td>").append(inlineMarkdown(cell)).append("</td>")
                }
                sb.append("</tr>")
            }
            sb.append("</table>")
            return sb.toString()
        }

        /** 标题用相对正文字号略大 + 加粗，避免 Swing 对 h1 的夸张默认样式。 */
        private fun headingBlock(level: Int, text: String): String {
            val size = when (level) {
                1 -> 16
                2 -> 15
                3 -> 14
                else -> 13
            }
            return "<div style=\"margin-top:12px;margin-bottom:2px\">" +
                "<span style=\"font-size:${size}px\"><b>$text</b></span></div>"
        }

        /** 引用块用左侧 2px 竖线 + 缩进模拟，Swing 不支持 blockquote 的样式。 */
        private fun quoteBlock(text: String, border: String, muted: String): String =
            "<table border=\"0\" cellspacing=\"0\" cellpadding=\"0\" width=\"100%\">" +
                "<tr><td width=\"2\" bgcolor=\"$border\"></td><td width=\"8\"></td>" +
                "<td><font color=\"$muted\">$text</font></td></tr></table>"

        /** 代码块：浅色底 + 等宽小字号，不再加终端提示符 `>_`。 */
        private fun codeBlock(code: String, lang: String, codeBg: String, muted: String): String {
            val label = if (lang.isBlank()) {
                ""
            } else {
                "<div align=\"right\"><font size=\"1\" color=\"$muted\">${escapeHtml(lang)}</font></div>"
            }
            return "<table border=\"0\" cellspacing=\"0\" cellpadding=\"8\" width=\"100%\" bgcolor=\"$codeBg\">" +
                "<tr><td>$label<pre><font face=\"Monospaced\" size=\"2\">${escapeHtml(code)}</font></pre></td></tr></table>"
        }

        private fun escapeHtml(text: String): String = text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")

        private fun inlineMarkdown(text: String): String {
            var html = escapeHtml(text)
            // 行内代码输出 <code>，圆角底色由 CodeChipView 绘制，文字颜色继承正文。
            html = html.replace(Regex("`([^`]+)`")) {
                "<code>${it.groupValues[1]}</code>"
            }
            // 链接 [text](url)
            html = html.replace(Regex("\\[([^]]+)]\\(([^)]+)\\)")) { match ->
                val label = match.groupValues[1]
                val url = match.groupValues[2].replace("\"", "&quot;")
                "<a href=\"$url\">$label</a>"
            }
            // 粗体先于斜体，避免 ** 被单星号规则拆开
            html = html.replace(Regex("\\*\\*([^*]+)\\*\\*")) { "<b>${it.groupValues[1]}</b>" }
            html = html.replace(Regex("(?<!\\*)\\*([^*]+)\\*(?!\\*)")) { "<i>${it.groupValues[1]}</i>" }
            html = html.replace(Regex("~~([^~]+)~~")) { "<strike>${it.groupValues[1]}</strike>" }
            return html
        }

        private fun hex(color: Color): String = "#%06X".format(color.rgb and 0xFFFFFF)
    }
}
