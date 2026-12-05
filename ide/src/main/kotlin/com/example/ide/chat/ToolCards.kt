@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.example.ide.chat

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.intellij.openapi.project.Project
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.diff.DiffContentFactory
import com.intellij.diff.DiffManager
import com.intellij.diff.editor.DiffViewerVirtualFile
import com.intellij.diff.requests.SimpleDiffRequest
import com.intellij.openapi.fileEditor.FileEditorManager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
/** 行尾的「+」小方框按钮：打开该文件的左右对照 Diff。 */
@Composable
internal fun DiffGlyphButton(tooltip: String? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(3.dp)
    TooltipBox(tooltip) {
        Box(
            Modifier
                .size(16.dp)
                .clip(shape)
                .border(1.dp, borderColor, shape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(text = "+", style = TextStyle(fontSize = 10.sp, color = textMuted))
        }
    }
}

/** 文件变更卡片：文件名 + 状态 + 增删行数；「查看变更」打开 IDE 的左右对照 Diff。 */
@Composable
internal fun FileChangeCard(change: FileChangeUi, project: Project) {
    var expanded by remember { mutableStateOf(false) }
    // 悬停整张卡片才显示复制按钮，与思考块/工具卡的悬停高亮同一块区域。
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    ChatCardSurface(messageCardStyle) {
        ChatCardHeader(
            style = messageCardStyle,
            modifier = Modifier.fillMaxWidth(),
            interaction = interaction,
            hovered = hovered,
            onClick = { expanded = !expanded },
            expanded = expanded,
        ) {
            FileTypeBadge(change.path)
            Spacer(Modifier.width(8.dp))
            BasicText(
                text = change.fileName,
                style = TextStyle(fontSize = 12.sp, color = textPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(6.dp))
            BasicText(
                text = change.kindLabel,
                style = TextStyle(fontSize = 12.sp, color = changeKindColor(change.kind)),
            )
            if (change.added > 0) {
                Spacer(Modifier.width(6.dp))
                BasicText(
                    text = "+${change.added}",
                    style = TextStyle(fontSize = 12.sp, color = diffAddColor),
                )
            }
            if (change.removed > 0) {
                Spacer(Modifier.width(4.dp))
                BasicText(
                    text = "-${change.removed}",
                    style = TextStyle(fontSize = 12.sp, color = diffRemoveColor),
                )
            }
            Spacer(Modifier.weight(1f))
            // 复制「路径 + 增删统计 + diff」；整行点击仍是展开内嵌预览，两者互不影响。
            CopyIconButton(changeCopyText(change), size = 12.dp, visible = hovered)
            Spacer(Modifier.width(6.dp))
            // 「查看变更」优先打开 IDE 原生的左右对照 Diff；整行点击仍是展开内嵌预览。
            // 从磁盘恢复的历史记录只有 diff 文本，此时直接展开内嵌预览，不开空白对比页。
            BasicText(
                text = if (expanded) "收起变更" else "查看变更",
                style = TextStyle(fontSize = 12.sp, color = textPrimary, textDecoration = TextDecoration.Underline),
                modifier = Modifier.clickable {
                    if (change.hasFullText) openFileDiff(project, change) else expanded = true
                },
            )
        }
        if (expanded) {
            DiffView(change.diff)
        }
    }
}

/**
 * Diff 标签页的标题：`文件名（类型）　+N -M`。
 *
 * 只用于展示与旧标签页的兜底匹配。关闭优先使用打开时登记的 [DiffViewerVirtualFile] 句柄：
 * IDE 的标签栏会经 TitleProvider 改写，按可见标题反查并不可靠。
 */
internal fun diffTitle(change: FileChangeUi): String =
    "${change.fileName}${change.kindLabel}　+${change.added} -${change.removed}"

/** 按项目保存「变更路径 -> 已打开的 Diff 标签页」，关闭时直接按句柄关，不再猜标题。 */
internal val OPEN_DIFF_TABS: com.intellij.openapi.util.Key<MutableMap<String, MutableSet<DiffViewerVirtualFile>>> =
    com.intellij.openapi.util.Key.create("chat.compose.open.diff.tabs")

internal fun openDiffTabs(project: Project): MutableMap<String, MutableSet<DiffViewerVirtualFile>> =
    project.getUserData(OPEN_DIFF_TABS) ?: mutableMapOf<String, MutableSet<DiffViewerVirtualFile>>()
        .also { project.putUserData(OPEN_DIFF_TABS, it) }

internal fun changeKey(change: FileChangeUi): String = change.absolutePath.ifBlank { change.path }

/** 用 IDE 原生的左右对照 Diff 展示变更（与「查看变更」按钮一致）。 */
internal fun openFileDiff(project: Project, change: FileChangeUi) {
    // 历史会话只落盘了 diff 文本：没有前后全文时打开只会看到两边空白，
    // 统一交给调用方退化为内嵌 diff 预览。
    if (!change.hasFullText) return
    val fileType = FileTypeManager.getInstance().getFileTypeByFileName(change.fileName)
    val factory = DiffContentFactory.getInstance()
    val request = SimpleDiffRequest(
        diffTitle(change),
        factory.create(project, change.oldText.orEmpty(), fileType),
        factory.create(project, change.newText.orEmpty(), fileType),
        "修改前",
        "修改后",
    )
    val manager = FileEditorManager.getInstance(project)
    val before = manager.openFiles.filterIsInstance<DiffViewerVirtualFile>().toSet()
    DiffManager.getInstance().showDiff(project, request)
    val after = manager.openFiles.filterIsInstance<DiffViewerVirtualFile>().toSet()
    // 优先取本次新增的页；IDE 复用已有页时退化到当前选中的 Diff 页。
    val opened = (after - before).ifEmpty {
        manager.selectedFiles.filterIsInstance<DiffViewerVirtualFile>().toSet()
    }
    if (opened.isNotEmpty()) {
        openDiffTabs(project).getOrPut(changeKey(change)) { linkedSetOf() }.addAll(opened)
    }
}

/**
 * 关闭某个变更对应的 Diff 标签页（「保留 / 撤销 / ✅ / ❌」后调用）。
 *
 * 关闭当前选中页时 IDE 会自动激活相邻标签，因此选中状态与剩余标签页保持连续。
 */
internal fun closeFileDiff(project: Project, change: FileChangeUi) {
    val manager = FileEditorManager.getInstance(project)
    val open = manager.openFiles.toSet()
    val registered = openDiffTabs(project).remove(changeKey(change)).orEmpty()
    val targets = registered.filter { it in open }.ifEmpty {
        // 兜底：没有登记信息时（例如旧会话打开的页），按标题扫描所有窗口中的 Diff 页。
        // 比较时忽略空白：标签标题里的分隔空格可能是半角/全角。
        val exact = diffTitle(change).filterNot { it.isWhitespace() }
        val prefix = (change.fileName + change.kindLabel).filterNot { it.isWhitespace() }
        manager.openFiles.filterIsInstance<DiffViewerVirtualFile>().filter { file ->
            val name = file.name.filterNot { it.isWhitespace() }
            name == exact || name.startsWith(prefix)
        }
    }
    targets.forEach { file -> runCatching { manager.closeFile(file) } }
}

/** 文件扩展名小徽标，替代 Swing 的文件类型图标。 */
@Composable
internal fun FileTypeBadge(path: String) {
    val ext = path.substringAfterLast('.', "").lowercase().ifBlank { "file" }.take(4)
    Box(
        Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(chipBackground)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        BasicText(
            text = ext,
            style = TextStyle(fontSize = 9.sp, color = textMuted),
        )
    }
}

/** 逐行 diff：`+` 绿、`-` 红，其余灰。 */
@Composable
internal fun DiffView(diff: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(cardBackground)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        if (diff.isBlank()) {
            BasicText(
                text = "没有可展示的行级差异",
                style = TextStyle(fontSize = 11.sp, color = textMuted),
            )
            return@Column
        }
        diff.lines().forEach { line ->
            val color = when {
                line.startsWith("+") -> diffAddColor
                line.startsWith("-") -> diffRemoveColor
                else -> textMuted
            }
            BasicText(
                text = line.ifEmpty { " " },
                style = TextStyle(
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    fontFamily = FontFamily.Monospace,
                    color = color,
                ),
            )
        }
    }
}

@Composable
internal fun changeKindColor(kind: FileChangeKind): Color = when (kind) {
    FileChangeKind.CREATE -> changeCreateColor
    FileChangeKind.MODIFY -> changeModifyColor
    FileChangeKind.DELETE -> diffRemoveColor
}

/** 工具调用复制成文本：工具名、状态、入参与输出按行拼好，方便直接贴到别处排查。 */
internal fun toolCopyText(item: UiItem.Tool): String {
    val state = when {
        !item.executed -> "未执行"
        item.ok == null -> "运行中"
        item.ok == true -> "完成"
        else -> "失败"
    }
    return buildString {
        append(ToolPresentation.action(item.name)).append("（").append(item.name).append("）· ").append(state)
        if (item.detail.isNotBlank()) append('\n').append(item.detail)
        if (item.arguments.isNotBlank()) append("\n\n参数：\n").append(item.arguments)
        item.result?.let { append("\n\n输出：\n").append(it.ifBlank { "(无输出)" }) }
    }
}

/** 文件变更复制成文本：路径 + 增删统计 + 逐行 diff。 */
internal fun changeCopyText(change: FileChangeUi): String = buildString {
    append(change.path).append(change.kindLabel).append(" +").append(change.added).append(" -")
        .append(change.removed)
    if (change.diff.isNotBlank()) append('\n').append(change.diff)
}

/**
 * 派发子代理的工具名。
 *
 * 它带回来的改动自成一张卡片（见 [SubAgentChangesBlock]），不进「本轮变更」：
 * 那些文件是子代理在自己的上下文里改的，主对话既没有执行前快照，也谈不上保留/撤销。
 * 同时它的自身正文要保留——「派了谁、这一步做成了什么」都在卡片里。
 */
internal const val SUBAGENT_TOOL = "dispatch_subagent"

/**
 * 写计划的工具名。
 *
 * 它每推进一步都会重发整份清单，消息流里只留「刚写出来」的那一张静态卡（见 [keepPlanCards]），
 * 后续调用只用来刷输入框上方那张实时进度卡。
 */
internal const val TODO_WRITE_TOOL = "todo_write"

@Composable
internal fun ToolBlock(
    item: UiItem.Tool,
    project: Project,
    askUser: AskUserActions,
    approvals: CommandApprovalActions,
) {
    // 危险命令是「执行前的闸门」：卡片只出现一次，决定只放行这一条命令，
    // 与 ask_user 那种「回答开启新一轮」的语义完全不同，因此走独立卡片。
    if (item.commandApproval != null) {
        CommandApprovalCard(item, approvals)
        return
    }
    // ask_user 不是在「执行了什么」，而是在等用户做选择：渲染成带选项的提问卡片。
    askUserPrompt(item)?.let { prompt ->
        Column(Modifier.fillMaxWidth()) {
            AskUserCard(item, prompt, askUser)
            // 回答那一轮的现场快照挂在卡片下方（不是卡片里）：它是独立的一段原文，
            // 塞进边框会像卡片自己的内容；位置与形状和用户消息下方那份一致。
            item.answerUser?.let { UserContextPanel(it) }
        }
        return
    }
    // 计划：工具结果是写给模型看的纯文本（`[ ]` 标记、「计划（完成 …」表头、「下一步：」尾部），
    // 原样铺开只会多一层噪声。这里按条目拆成有序列表（1./2./3.），不带状态符：
    // 这张卡留下的是「当时定下的那几步」，执行到哪一步看输入框上方那张（同源、唯一实时）。
    if (item.name == TODO_WRITE_TOOL && todoItemsOf(item).isNotEmpty()) {
        MessagePlanCard(item)
        return
    }
    // 写文件类工具：渲染成「文件名 + 状态 + 增删行数 + 查看变更」的卡片。
    // apply_patch 可能涉及多个文件，逐个堆叠。
    val changes = item.changes
    if (changes.isNotEmpty() && item.name != SUBAGENT_TOOL) {
        Column(Modifier.fillMaxWidth()) {
            changes.forEachIndexed { index, change ->
                if (index > 0) Spacer(Modifier.height(4.dp))
                FileChangeCard(change, project)
            }
        }
        return
    }
    // 悬停高亮与思考块同源（rowHoverColor + 6dp 圆角），两处不再一个亮一个不亮。
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val title = ToolPresentation.action(item.name)
    val detail = item.detail
    val state = when {
        !item.executed -> "未执行"
        item.ok == null -> "运行中"
        item.ok == true -> "完成"
        else -> "失败"
    }
    // 子代理卡片直接打开它的会话窗口：过程、工具调用、结论与继续追问都在那里，
    // 在这张卡片里展开只能看到一段被截断的报告。
    val opensTranscript = item.name == SUBAGENT_TOOL && item.callId.isNotBlank()
    Column(Modifier.fillMaxWidth()) {
        ChatCardHeader(
            style = messageRowCardStyle,
            modifier = Modifier.fillMaxWidth(),
            interaction = interaction,
            hovered = hovered,
            onClick = {
                if (opensTranscript) {
                    SubAgentTranscriptOpener.open(project, item.callId)
                } else {
                    item.expanded = !item.expanded
                }
            },
            // 开窗口那一行的箭头由「打开会话 ↗」自己表达，不再补折叠箭头。
            expanded = if (opensTranscript) null else item.expanded,
        ) {
            ToolIcon(item.name)
            Spacer(Modifier.width(6.dp))
            BasicText(
                text = title,
                style = TextStyle(fontSize = 12.sp, color = textPrimary),
            )
            Spacer(Modifier.width(6.dp))
            BasicText(
                text = detail,
                style = TextStyle(fontSize = 12.sp, color = textMuted),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(4.dp))
            // 复制整条工具调用（入参 + 输出）；展开后的面板里也能直接拖选片段。
            CopyIconButton(toolCopyText(item), size = 12.dp, visible = hovered)
            if (opensTranscript) {
                // 这一行的点击不是展开，而是开窗口：箭头必须指向「另一个地方」，不能用折叠箭头。
                Spacer(Modifier.width(4.dp))
                BasicText(text = "打开会话", style = TextStyle(fontSize = 11.sp, color = textMuted))
                Spacer(Modifier.width(4.dp))
                SvgGlyph(ComposerIcons.CHEVRON_RIGHT, 12.dp, textMuted)
            }
        }
        if (item.expanded) {
            Spacer(Modifier.height(4.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(cardBackground)
                    .padding(8.dp),
            ) {
                if (item.name == "run_command") {
                    BasicText(
                        text = item.arguments,
                        style = TextStyle(
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = textPrimary,
                            lineHeight = 16.sp,
                        ),
                    )
                    Spacer(Modifier.height(6.dp))
                }
                BasicText(
                    text = item.result?.ifBlank { "(无输出)" } ?: state,
                    style = TextStyle(
                        fontSize = 11.sp,
                        fontFamily = if (item.name == "run_command") FontFamily.Monospace else FontFamily.Default,
                        color = textMuted,
                        lineHeight = 16.sp,
                    ),
                )
            }
        }
        // 子代理：报告留在卡片里，改过的文件单独一张可展开的清单。
        // 两层信息同时可见，且不用离开对话去开 IDE 的对照页。
        if (changes.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            SubAgentChangesBlock(item, changes, project)
        }
    }
}

/**
 * 子代理改过的文件：一张可折叠清单，点某个文件就在行下方展开 diff。
 *
 * 与「本轮变更」卡片分成两张：那张卡片的保留/撤销服务的是主对话自己的工具调用，
 * 子代理的改动只能回看（主对话没有它的执行前快照，也改不回原样）。
 * 展开态挂在工具卡上，离屏回收或切回历史都不会把用户的折叠弄丢。
 */
@Composable
internal fun SubAgentChangesBlock(item: UiItem.Tool, changes: List<FileChangeUi>, project: Project) {
    val expanded = item.changesExpanded
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Column(Modifier.fillMaxWidth()) {
        ChatCardHeader(
            style = messageRowCardStyle,
            modifier = Modifier.fillMaxWidth(),
            interaction = interaction,
            hovered = hovered,
            onClick = { item.changesExpanded = !expanded },
            expanded = expanded,
        ) {
            BasicText(
                text = "子代理修改 · ${changes.size} 个文件",
                style = TextStyle(fontSize = 12.sp, color = textMuted),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (expanded) {
            Spacer(Modifier.height(4.dp))
            // 文件多时限制高度并滚动，避免把这后面的对话挤下去。
            // 滚动状态要拿到手：行内展开的 diff 超出视口时得把它带进来。
            val listScroll = remember { ScrollState(0) }
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 200.dp)
                    .verticalScroll(listScroll),
            ) {
                changes.forEach { change ->
                    // 一律行内展开：这里是回看子代理做了什么，不该在 IDE 里开一堆对照页。
                    RoundChangeRow(change, project, listScroll, inlineOnly = true)
                }
            }
        }
    }
}
