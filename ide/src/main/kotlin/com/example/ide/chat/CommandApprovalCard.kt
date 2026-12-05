@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.example.ide.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.agent.CommandDecision
import com.example.ide.ui.themeColor

/** 危险命令确认卡 vertices：琥珀色警示底 + 红色描边，与蓝色提问卡明显区分。 */
private val commandApprovalBackground: Color
    get() = themeColor(0xFFFFF7ED, 0xFF33291F)

private val commandApprovalBorder: Color
    get() = themeColor(0xFFE0A458, 0xFFB26A00)

private val commandApprovalAccent: Color
    get() = themeColor(0xFFB3261E, 0xFFF28B82)

private object CommandApprovalIcons {
    const val WARNING = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3.6 2.9 19.3h18.2L12 3.6z"/><path d="M12 9.2v4.6"/><path d="M12 16.8h.01"/></svg>"""
}

/** 卡片按钮把决定送回 agent；返回 false 表示这一轮已经结束或这张卡已经答过。 */
internal class CommandApprovalActions(
    val decide: (UiItem.Tool, CommandDecision) -> Boolean,
)

/**
 * 危险命令确认卡。
 *
 * 这是与 ask_user 完全不同的一类交互：ask_user 的回答要走一次新请求（但仍属同一轮对话），
 * 而这里的决定只放行当前这一条命令，模型仍在同一次请求里继续。卡片因此采用警示配色 + 代码块主体 +
 * 三个平级动作按钮，不出现选项序号、推荐徽标或自由输入框。
 *
 * 点完任何一个选项后自动收起成一行：这张卡是「执行前的闸门」，拍板之后它只剩回看价值，
 * 一轮里连着批几条命令时，几张已经答过的卡各自摊着两块代码，会把后面的对话顶出屏幕。
 * 收起态仍留标题、结论徽标与一行命令预览，点这一行可以重新摊开看命令全文与输出。
 */
@Composable
internal fun CommandApprovalCard(item: UiItem.Tool, actions: CommandApprovalActions) {
    val approval = item.commandApproval ?: return
    val request = approval.request
    val decision = approval.decision
    val decided = decision != null
    // 初始值按「有没有决定」来定，而不是「这一次点过没有」：切走会话再切回来、
    // 或从历史里重新打开时卡片是重新组合的，只记住「刚点过」会丢，
    // 那几张早就答过的卡又会全部摊开。
    var expanded by remember(item) { mutableStateOf(!decided) }
    val outline = if (decided) borderColor else commandApprovalBorder
    val shape = RoundedCornerShape(8.dp)

    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(commandApprovalBackground)
            .border(1.dp, outline, shape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                // 答过之后整行是一次「展开 / 收起」：标题行里已经没有按钮，点它不会误触。
                .then(if (decided) Modifier.clickable { expanded = !expanded } else Modifier),
            verticalAlignment = if (expanded) Alignment.Top else Alignment.CenterVertically,
        ) {
            SvgGlyph(
                CommandApprovalIcons.WARNING,
                16.dp,
                if (decided) textMuted else commandApprovalAccent,
            )
            Spacer(Modifier.width(7.dp))
            if (expanded) {
                Column(Modifier.weight(1f)) {
                    BasicText(
                        text = "危险命令确认",
                        style = TextStyle(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (decided) textMuted else textPrimary,
                        ),
                    )
                    if (request.reason.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        BasicText(
                            text = request.reason,
                            style = TextStyle(fontSize = 11.sp, color = textMuted, lineHeight = 16.sp),
                        )
                    }
                }
            } else {
                // 收起态：标题 + 命令首行。回看时最先要知道的就是「当时跑的是什么」，
                // 命令整段（常常是 heredoc）收在展开态里。
                BasicText(
                    text = "危险命令确认",
                    style = TextStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = textMuted,
                    ),
                    maxLines = 1,
                )
                Spacer(Modifier.width(8.dp))
                BasicText(
                    text = request.command.lineSequence().firstOrNull()?.trim().orEmpty(),
                    style = TextStyle(
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = textMuted,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.width(6.dp))
            DecisionBadge(decision)
            if (decided) {
                Spacer(Modifier.width(4.dp))
                FoldChevron(expanded)
            }
        }

        if (!expanded) return@Column

        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(codeBlockBackground)
                .border(1.dp, codeBlockBorder, RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            BasicText(
                text = request.command,
                style = TextStyle(
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = textPrimary,
                    lineHeight = 18.sp,
                ),
            )
        }
        if (!request.cwd.isNullOrBlank()) {
            Spacer(Modifier.height(5.dp))
            BasicText(
                text = "执行目录：${request.cwd}",
                style = TextStyle(fontSize = 11.sp, color = textMuted),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (!decided) {
            Spacer(Modifier.height(9.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 决定被收下（返回 true）才收起：轮次已经结束或这张卡已经答过时，
                // 收起来会让人以为这次点击生效了。
                ApprovalButton("取消", highlighted = false) {
                    if (actions.decide(item, CommandDecision.CANCEL)) expanded = false
                }
                Spacer(Modifier.width(6.dp))
                ApprovalButton("跳过", highlighted = false) {
                    if (actions.decide(item, CommandDecision.SKIP)) expanded = false
                }
                Spacer(Modifier.width(6.dp))
                ApprovalButton("允许", highlighted = true) {
                    if (actions.decide(item, CommandDecision.ALLOW)) expanded = false
                }
            }
        } else if (decision == CommandDecision.ALLOW && item.result != null) {
            // 放行后的命令输出不另画一张普通工具卡，结论留在这张卡里回看。
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(codeBlockBackground)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                BasicText(
                    text = item.result!!.ifBlank { "(无输出)" },
                    style = TextStyle(
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (item.ok == false) commandApprovalAccent else textMuted,
                        lineHeight = 16.sp,
                    ),
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DecisionBadge(decision: CommandDecision?) {
    if (decision == null) return
    val label = when (decision) {
        CommandDecision.ALLOW -> "已允许"
        CommandDecision.SKIP -> "已跳过"
        CommandDecision.CANCEL -> "已取消"
    }
    val color = if (decision == CommandDecision.CANCEL) commandApprovalAccent else textMuted
    val shape = RoundedCornerShape(4.dp)
    Box(
        Modifier
            .clip(shape)
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 5.dp, vertical = 2.dp),
    ) {
        BasicText(text = label, style = TextStyle(fontSize = 10.sp, color = color))
    }
}

@Composable
private fun ApprovalButton(
    label: String,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(6.dp)
    val background = when {
        highlighted && hovered -> commandApprovalAccent.copy(alpha = 0.22f)
        highlighted -> commandApprovalAccent.copy(alpha = 0.14f)
        hovered -> rowHoverColor
        else -> fieldBackground
    }
    val outline = if (highlighted) commandApprovalAccent.copy(alpha = 0.55f) else borderColor
    val foreground = if (highlighted) commandApprovalAccent else textPrimary
    TooltipBox(
        when (label) {
            "允许" -> "执行这一条命令；下一条危险命令仍会重新确认"
            "跳过" -> "不执行，让模型换一种做法"
            else -> "不执行并停止本轮"
        },
    ) {
        Box(
            Modifier
                .clip(shape)
                .background(background)
                .border(1.dp, outline, shape)
                .hoverable(interaction)
                .clickable(onClick = onClick)
                .padding(horizontal = 11.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                text = label,
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = foreground),
            )
        }
    }
}
