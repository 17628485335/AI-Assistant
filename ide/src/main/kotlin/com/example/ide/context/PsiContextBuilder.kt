package com.example.ide.context

import com.example.core.message.Message
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile

object PsiContextBuilder {

    fun build(project: Project, maxChars: Int = 12_000): List<Message> {
        val editor: Editor = FileEditorManager.getInstance(project).selectedTextEditor ?: return emptyList()
        val psiFile: PsiFile = PsiDocumentManager.getInstance(project).getPsiFile(editor.document) ?: return emptyList()

        val path = psiFile.virtualFile?.path ?: psiFile.name
        val selection = editor.selectionModel.selectedText
        val sb = StringBuilder()
        sb.append("当前文件: $path\n")
        sb.append("语言: ${psiFile.language.displayName}\n")

        if (!selection.isNullOrBlank()) {
            sb.append("选中代码:\n```\n$selection\n```\n")
        } else {
            val text = psiFile.text
            val content = if (text.length > maxChars) text.take(maxChars) + "\n...[已截断]" else text
            sb.append("文件内容:\n```\n$content\n```\n")
        }
        return listOf(Message.system(sb.toString()))
    }
}
