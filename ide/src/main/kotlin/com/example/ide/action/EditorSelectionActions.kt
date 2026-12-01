package com.example.ide.action

import com.example.ide.chat.ChatPanelRegistry
import com.example.ide.chat.CodeSelection
import com.example.ide.chat.ComposerIcons
import com.example.ide.context.TurnContextBuilder
import com.example.ide.ui.SvgIcon
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.wm.ToolWindowManager

/**
 * 编辑器右键菜单里的「Praxis」子菜单。
 *
 * 交互与对话面板保持一致：
 * - 提问里只写「要做什么」，代码交给 turn_context 的 Selected Code，气泡不会被长代码撑爆；
 * - 「添加到对话 / 编辑」只把文件引用插进输入框，由用户补充具体要求；
 * - 没有选中代码时整组隐藏，不在已经很长的编辑器菜单里留一个永远点不动的条目。
 */
class EditorSelectionMenuGroup : DefaultActionGroup("Praxis", true) {

    init {
        // 与输入区「润色」按钮同一枚 sparkles 图标，右键菜单里也能一眼认出是 Praxis。
        templatePresentation.icon = SvgIcon.of(ComposerIcons.SPARKLES, 16)
    }

    // Editor 的选区只能在 EDT 上读：update 固定跑在 EDT，避免线程断言。
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun update(e: AnActionEvent) {
        // 子项在 plugin.xml 里通过 add-to-group 注入，由 DefaultActionGroup 统一维护。
        super.update(e)
        // 没有选区时整组隐藏：编辑器右键菜单本来就很长，不留一个永远点不动的条目。
        if (e.getData(CommonDataKeys.EDITOR)?.selectionModel?.hasSelection() != true) {
            e.presentation.isVisible = false
            e.presentation.isEnabled = false
        }
    }
}

/**
 * 选中代码相关动作的公共实现。
 *
 * @param prompt 直接发送的提问；为空表示只把代码引用放进输入框（「添加到对话 / 编辑」）。
 * @param editMode true = 切到 Craft 模式（允许改代码）。
 */
abstract class EditorSelectionAction(
    private val prompt: String?,
    private val editMode: Boolean = false,
) : AnAction() {

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun update(e: AnActionEvent) {
        val hasSelection = e.getData(CommonDataKeys.EDITOR)?.selectionModel?.hasSelection() == true
        e.presentation.isEnabledAndVisible = e.project != null && hasSelection
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        // 选区在这里就冻结：之后激活工具窗会让编辑器失去焦点、选区消失。
        val selection = captureSelection(project, e) ?: return
        submitSelectionToChat(project, selection, prompt, editMode)
    }
}

/**
 * 把一份已冻结的选区交给对话面板。
 *
 * 右键菜单与编辑器里的浮动工具条共用：两边都必须在激活工具窗前先取好快照，
 * 只剩「怎么把快照送进去」这一步是同一套逻辑。
 */
internal fun submitSelectionToChat(
    project: Project,
    selection: CodeSelection,
    prompt: String?,
    editMode: Boolean,
) {
    ChatPanelRegistry.get(project)?.let {
        it.submitSelection(selection, prompt, editMode)
        return
    }
    // 工具窗还没创建过内容：激活后工厂才会注册面板，回调里再取一次。
    val toolWindow = ToolWindowManager.getInstance(project).getToolWindow(CHAT_TOOL_WINDOW_ID) ?: return
    toolWindow.activate {
        ChatPanelRegistry.get(project)?.submitSelection(selection, prompt, editMode)
    }
}

/** 点击菜单瞬间的选区快照。 */
internal fun captureSelection(project: Project, e: AnActionEvent): CodeSelection? {
    val editor = e.getData(CommonDataKeys.EDITOR) ?: return null
    return captureSelection(project, editor, e.getData(CommonDataKeys.VIRTUAL_FILE))
}

/** [file] 为空时回落到编辑器文档对应的文件。 */
internal fun captureSelection(project: Project, editor: Editor, file: VirtualFile?): CodeSelection? {
    val virtualFile = file
        ?: FileDocumentManager.getInstance().getFile(editor.document)
        ?: return null
    // 库源码、反编译视图等非本地文件没有可回传的路径，直接忽略。
    if (!virtualFile.isInLocalFileSystem) return null
    return selectionOf(project, editor, virtualFile)
}

private fun selectionOf(project: Project, editor: Editor, file: VirtualFile): CodeSelection? {
    val model = editor.selectionModel
    if (!model.hasSelection()) return null
    val raw = model.selectedText ?: return null
    // 选区常带尾随空行：去掉后代码块里不会多出一截空白。
    val text = raw.trimEnd()
    if (text.isBlank()) return null
    val document = editor.document
    val lastOffset = document.textLength.coerceAtLeast(0)
    val startLine = document.getLineNumber(model.selectionStart.coerceIn(0, lastOffset)) + 1
    val endLine = document.getLineNumber((model.selectionEnd - 1).coerceIn(0, lastOffset)) + 1
    val code = if (text.length > MAX_SELECTION_CHARS) {
        text.take(MAX_SELECTION_CHARS) + "\n... [已截断]"
    } else {
        text
    }
    return CodeSelection(
        displayPath = TurnContextBuilder.displayPath(project, file.path),
        absolutePath = file.path,
        startLine = startLine,
        endLine = endLine,
        // 文件类型名足够用作 markdown 语言标识（Kotlin → kotlin、PY → py）。
        language = file.fileType.name.lowercase(),
        code = code,
    )
}

/** 与 TurnContextBuilder.Options.maxSelectedChars 保持一致：超长选区截断，避免撑爆上下文。 */
private const val MAX_SELECTION_CHARS = 4_000

private const val CHAT_TOOL_WINDOW_ID = "Praxis"

/** 添加到对话：只插入引用，不发送。 */
class AddSelectionToChatAction : EditorSelectionAction(prompt = null)

/** 编辑：切到 Craft 模式并聚焦输入框，等用户说明要改什么。 */
class EditSelectionAction : EditorSelectionAction(prompt = null, editMode = true)

/** 解释代码。 */
class ExplainSelectionAction : EditorSelectionAction(prompt = "解释选中的代码")

/** 优化代码。 */
class OptimizeSelectionAction : EditorSelectionAction(prompt = "优化选中的代码")

/** 生成注释。 */
class CommentSelectionAction : EditorSelectionAction(prompt = "为选中的代码生成注释")

/** 生成代码：切到 Craft 模式，按选中的代码（签名、注释、伪代码）写出实现。 */
class GenerateCodeSelectionAction : EditorSelectionAction(
    prompt = GENERATE_CODE_PROMPT,
    editMode = true,
)

/** 浮动工具条上「生成代码」用的提问，「右键菜单」里的同名动作共用同一句。 */
internal const val GENERATE_CODE_PROMPT = "为选中的代码生成实现"
