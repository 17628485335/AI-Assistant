package com.example.ide.toolwindow

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.ui.content.ContentFactory
import javax.swing.Icon

import com.example.ide.chat.ChatComposePanel

class ChatToolWindowFactory : ToolWindowFactory {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val panel = ChatComposePanel(project)
        val content = ContentFactory.getInstance().createContent(panel.component, "", false)
        toolWindow.contentManager.addContent(content)

        toolWindow.setTitleActions(listOf(
            headerAction("新建会话", AllIcons.General.Add) { panel.newSession() },
            headerAction("历史会话", AllIcons.Vcs.History) { panel.showHistory() },
            headerAction("设置", AllIcons.General.Settings) { panel.openSettings() },
            headerAction("账户", AllIcons.General.User) {
                Messages.showInfoMessage(project, "账户功能暂未开放", "CodeBuddy")
            },
        ))
    }
}

private fun headerAction(text: String, icon: Icon, action: () -> Unit): AnAction =
    object : AnAction(text, text, icon) {
        override fun actionPerformed(e: AnActionEvent) = action()
    }
