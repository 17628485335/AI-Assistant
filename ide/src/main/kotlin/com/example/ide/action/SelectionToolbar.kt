package com.example.ide.action

import com.intellij.openapi.Disposable
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.editor.event.EditorFactoryEvent
import com.intellij.openapi.editor.event.EditorFactoryListener
import com.intellij.openapi.editor.event.SelectionEvent
import com.intellij.openapi.editor.event.SelectionListener
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.keymap.KeymapUtil
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.popup.JBPopup
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.ui.popup.JBPopupListener
import com.intellij.openapi.ui.popup.LightweightWindowEvent
import com.intellij.openapi.util.Disposer
import com.intellij.ui.JBColor
import com.intellij.ui.awt.RelativePoint
import com.intellij.util.Alarm
import com.intellij.util.ui.JBUI
import java.awt.Color
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Point
import java.awt.RenderingHints
import java.awt.event.FocusAdapter
import java.awt.event.FocusEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.BoxLayout
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.SwingUtilities

/**
 * 选中一段代码后，在选区旁边浮出的「添加到对话 / 生成代码」小条。
 *
 * 为什么自绘而不用平台的 CodeFloatingToolbar：平台那套只能把动作渲染成图标按钮，
 * 而这里要的是「文字 + 快捷键提示」的条目（与右键菜单同一批动作、同一个说法），
 * 所以用无边框弹窗承载一张自绘卡片。
 *
 * 挂载方式：注册成 `editorFactoryListener`（应用级单例），按编辑器逐个挂选区/滚动/文档监听，
 * 编辑器释放时一并撤销；弹窗本身不可聚焦，点外面的编辑器即自动收起。
 */
class SelectionToolbarListener : EditorFactoryListener {

    /** 每个编辑器当前挂着的监听与浮条状态，释放编辑器时清掉。 */
    private val editors = HashMap<Editor, EditorState>()

    override fun editorCreated(event: EditorFactoryEvent) {
        attach(event.editor)
    }

    override fun editorReleased(event: EditorFactoryEvent) {
        editors.remove(event.editor)?.dispose()
    }

    private fun attach(editor: Editor) {
        if (editors.containsKey(editor)) return
        val project = editor.project ?: return
        if (project.isDefault) return
        // 只读视图（库源码、反编译）没有可回传的本地路径；单行编辑器大多是搜索框、内联重命名，
        // 在这些地方浮出工具条只会挡视线。
        if (editor.isViewer) return
        if ((editor as? EditorEx)?.isOneLineMode == true) return
        editors[editor] = EditorState(project, editor).also { it.install() }
    }

    private inner class EditorState(private val project: Project, private val editor: Editor) {

        private val disposable = Disposer.newDisposable("praxis.selection.toolbar")
        private val alarm = Alarm(Alarm.ThreadToUse.SWING_THREAD, disposable)
        private var popup: JBPopup? = null

        private val focusListener = object : FocusAdapter() {
            override fun focusLost(e: FocusEvent) = hide()
        }

        fun install() {
            editor.selectionModel.addSelectionListener(object : SelectionListener {
                override fun selectionChanged(e: SelectionEvent) {
                    if (!editor.selectionModel.hasSelection()) {
                        alarm.cancelAllRequests()
                        hide()
                        return
                    }
                    // 拖选时会连续触发：等手停下来再浮出，避免一路重建弹窗。
                    alarm.cancelAllRequests()
                    alarm.addRequest({ show() }, SHOW_DELAY_MS)
                }
            }, disposable)
            // 滚动、改正文、失焦之后浮条指向的已经不是那段代码了，直接收起。
            editor.scrollingModel.addVisibleAreaListener({ hide() }, disposable)
            editor.document.addDocumentListener(object : DocumentListener {
                override fun documentChanged(event: DocumentEvent) = hide()
            }, disposable)
            editor.contentComponent.addFocusListener(focusListener)
        }

        fun dispose() {
            hide()
            editor.contentComponent.removeFocusListener(focusListener)
            Disposer.dispose(disposable)
        }

        private fun show() {
            val selection = editor.selectionModel
            if (!selection.hasSelection()) return
            // 焦点不在编辑器里（比如用户点开了对话面板）就不再浮出。
            if (!editor.contentComponent.isFocusOwner) return
            val start = editor.offsetToLogicalPosition(selection.selectionStart)
            val end = editor.offsetToLogicalPosition(
                (selection.selectionEnd - 1).coerceAtLeast(selection.selectionStart),
            )
            val startPoint = editor.logicalPositionToXY(start) ?: return
            val endPoint = editor.logicalPositionToXY(end) ?: return

            hide()
            val card = buildCard()
            val size = card.preferredSize
            val area = editor.scrollingModel.visibleArea
            // 首选贴在选区首行上方；上方被顶栏占满就落到选区尾部下方，再不行贴住可见区底边。
            var y = startPoint.y - size.height - GAP
            if (y < area.y) {
                y = endPoint.y + editor.lineHeight + GAP
                if (y + size.height > area.y + area.height) {
                    y = (area.y + area.height - size.height).coerceAtLeast(area.y)
                }
            }
            val x = minOf(startPoint.x, endPoint.x)
                .coerceIn(area.x, (area.x + area.width - size.width).coerceAtLeast(area.x))

            val created = JBPopupFactory.getInstance()
                .createComponentPopupBuilder(card, card)
                // 不抢焦点：选区、光标、输入法状态都保持原样，用户点条目之外的任何地方都不受影响。
                .setRequestFocus(false)
                .setFocusable(false)
                .setCancelOnClickOutside(true)
                .setShowBorder(false)
                .setShowShadow(true)
                .setResizable(false)
                .setMovable(false)
                .createPopup()
            created.addListener(object : JBPopupListener {
                override fun onClosed(event: LightweightWindowEvent) {
                    if (popup === created) popup = null
                }
            })
            popup = created
            // logicalPositionToXY / visibleArea 都是内容组件里的坐标，换成屏幕坐标再交给弹窗，
            // 滚动、分屏、窗口缩放都不会让浮条与选区错位。
            val screenPoint = SwingUtilities.convertPoint(
                editor.contentComponent,
                Point(x, y),
                null,
            )
            created.show(RelativePoint(screenPoint))
        }

        private fun hide() {
            alarm.cancelAllRequests()
            popup?.let {
                popup = null
                it.cancel()
            }
        }

        private fun buildCard(): JPanel {
            val card = ToolbarCard()
            card.add(
                ToolbarEntry("添加到对话", shortcutOf(ADD_TO_CHAT_ACTION_ID)) {
                    submit(prompt = null, editMode = false)
                },
            )
            card.add(
                ToolbarEntry("生成代码", shortcutOf(GENERATE_CODE_ACTION_ID)) {
                    submit(prompt = GENERATE_CODE_PROMPT, editMode = true)
                },
            )
            return card
        }

        /** 点条目：先冻结选区再收起浮条，激活工具窗后选区就消失了。 */
        private fun submit(prompt: String?, editMode: Boolean) {
            val selection = captureSelection(project, editor, file = null)
            hide()
            if (selection != null) submitSelectionToChat(project, selection, prompt, editMode)
        }

        private fun shortcutOf(actionId: String): String =
            runCatching { KeymapUtil.getFirstKeyboardShortcutText(actionId) }.getOrDefault("")
    }

    private companion object {
        /** 选中后稍等一下再浮出：拖选过程中的连续事件不值得一帧一帧地重建弹窗。 */
        const val SHOW_DELAY_MS = 220

        /** 浮条与选区的间距。 */
        val GAP = JBUI.scale(6)

        const val ADD_TO_CHAT_ACTION_ID = "com.example.ide.AddSelectionToChat"
        const val GENERATE_CODE_ACTION_ID = "com.example.ide.GenerateCodeFromSelection"
    }
}

/** 圆角白底卡片：深色主题下自动换深灰，边框只画 1px，不再叠平台弹窗自带的边框。 */
private class ToolbarCard : JPanel() {

    init {
        isOpaque = false
        layout = BoxLayout(this, BoxLayout.X_AXIS)
        border = JBUI.Borders.empty(4)
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g2.color = CARD_BACKGROUND
            g2.fillRoundRect(0, 0, width - 1, height - 1, ARC, ARC)
            g2.color = CARD_BORDER
            g2.drawRoundRect(0, 0, width - 1, height - 1, ARC, ARC)
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        val CARD_BACKGROUND: Color = JBColor(0xFFFFFF, 0x2B2D30)
        val CARD_BORDER: Color = JBColor(0xE3E5E8, 0x4C4F52)
        const val ARC = 10
    }
}

/** 卡片里的一条：文字 + 快捷键提示（没有绑定时只显示文字），悬停时铺一层浅底。 */
private class ToolbarEntry(
    private val label: String,
    private val shortcut: String,
    private val onClick: () -> Unit,
) : JComponent() {

    private var hovered = false

    init {
        isOpaque = false
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        addMouseListener(object : MouseAdapter() {
            override fun mouseEntered(e: MouseEvent) {
                hovered = true
                repaint()
            }

            override fun mouseExited(e: MouseEvent) {
                hovered = false
                repaint()
            }

            override fun mousePressed(e: MouseEvent) {
                if (SwingUtilities.isLeftMouseButton(e)) onClick()
            }
        })
    }

    override fun getPreferredSize(): Dimension {
        val labelWidth = getFontMetrics(LABEL_FONT).stringWidth(label)
        val shortcutWidth = if (shortcut.isBlank()) 0 else GAP + getFontMetrics(SHORTCUT_FONT).stringWidth(shortcut)
        return Dimension(PADDING * 2 + labelWidth + shortcutWidth, HEIGHT)
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            if (hovered) {
                g2.color = ENTRY_HOVER
                g2.fillRoundRect(0, 0, width, height, ARC, ARC)
            }
            val labelMetrics = getFontMetrics(LABEL_FONT)
            val baseline = (height + labelMetrics.ascent - labelMetrics.descent) / 2
            g2.font = LABEL_FONT
            g2.color = LABEL_COLOR
            g2.drawString(label, PADDING, baseline)
            if (shortcut.isNotBlank()) {
                g2.font = SHORTCUT_FONT
                g2.color = SHORTCUT_COLOR
                g2.drawString(
                    shortcut,
                    PADDING + labelMetrics.stringWidth(label) + GAP,
                    baseline,
                )
            }
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        val HEIGHT = JBUI.scale(28)
        val PADDING = JBUI.scale(10)
        val GAP = JBUI.scale(6)
        const val ARC = 8

        val LABEL_FONT: Font = JBUI.Fonts.label(13f)
        val SHORTCUT_FONT: Font = JBUI.Fonts.label(11f)
        val LABEL_COLOR: Color = JBColor(0x1F2329, 0xDFE1E5)
        val SHORTCUT_COLOR: Color = JBColor(0x9AA0A6, 0x8A8F94)
        val ENTRY_HOVER: Color = JBColor(0xF1F3F5, 0x3D4145)
    }
}
