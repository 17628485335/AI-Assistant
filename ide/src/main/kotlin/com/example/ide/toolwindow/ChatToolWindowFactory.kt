package com.example.ide.toolwindow

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.ui.content.ContentFactory
import javax.swing.Icon

import com.example.ide.chat.ChatComposePanel
import com.example.ide.chat.ChatPanelRegistry
import com.example.ide.chat.ComposerIcons
import com.example.ide.ui.SvgIcon

class ChatToolWindowFactory : ToolWindowFactory {
    /**
     * 侧边条上的图标：与「生成提交信息」动作、插件列表里的 `pluginIcon.svg` 共用同一枚星芒。
     *
     * 走 [SvgIcon] 而不是放一个 svg 资源：图标里的 `currentColor` 会取组件前景色，
     * 深浅主题各用各的，不必再维护一份 `_dark` 副本。
     */
    override fun init(toolWindow: ToolWindow) {
        toolWindow.setIcon(SvgIcon.of(ComposerIcons.SPARKLES, 16))
    }

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val panel = ChatComposePanel(project)
        // 编辑器右键菜单靠这张表拿到同一个面板实例，避免再开一个聊天窗口。
        ChatPanelRegistry.register(project, panel)
        val content = ContentFactory.getInstance().createContent(panel.component, "", false)
        // 激活工具窗时把键盘焦点交给聊天面板：默认会留在编辑器，
        // 于是输入框和编辑器同时有光标、敲字全进编辑器。
        content.setPreferredFocusedComponent { panel.focusTarget }
        toolWindow.contentManager.addContent(content)

        toolWindow.setTitleActions(listOf(
            headerAction("新建会话", AllIcons.General.Add) { panel.newSession() },
            headerAction("历史会话", AllIcons.Vcs.History) { panel.showHistory() },
            headerAction("设置", AllIcons.General.Settings) { panel.openSettings() },
        ))
    }
}

private fun headerAction(text: String, icon: Icon, action: () -> Unit): AnAction =
    object : AnAction(text, text, icon) {
        override fun actionPerformed(e: AnActionEvent) = action()
    }
