package com.example.ide.chat

import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key

/**
 * 工具窗里唯一对话面板的句柄。
 *
 * 面板由 [com.example.ide.toolwindow.ChatToolWindowFactory] 创建；编辑器右键菜单这类外部入口
 * 只能通过这里拿到同一个实例，避免出现第二个聊天窗口或丢失会话状态。
 */
object ChatPanelRegistry {

    private val KEY: Key<ChatComposePanel> = Key.create("praxis.chat.panel")

    fun register(project: Project, panel: ChatComposePanel) {
        project.putUserData(KEY, panel)
    }

    fun get(project: Project): ChatComposePanel? = project.getUserData(KEY)
}
