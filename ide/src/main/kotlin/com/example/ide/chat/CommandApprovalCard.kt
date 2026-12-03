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
import androidx.compose.runtime.remember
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
 * 这是与 ask_user 完全不同的一类交互：ask_user 的答案开启新一轮，而这里的决定只放行
 * 当前这一条命令，模型仍在原来的轮次里继续。卡片因此采用警示配色 + 代码块主体 +
 * 三个平级动作按钮，不出现选项序号、推荐徽标或自由输入框。
 */
@Composable
internal fun CommandApprovalCard(item: UiItem.Tool, actions: CommandApprovalActions) {
    val approval = item.commandApproval ?: return
    val request = approval.request
    val decision = approval.decision
    val decided = decision != null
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
        Row(verticalAlignment = Alignment.Top) {
            SvgGlyph(
                CommandApprovalIcons.WARNING,
                16.dp,
                if (decided) textMuted else commandApprovalAccent,
            )
            Spacer(Modifier.width(7.dp))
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
            Spacer(Modifier.width(6.dp))
            DecisionBadge(decision)
        }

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
                ApprovalButton("取消", highlighted = false) { actions.decide(item, CommandDecision.CANCEL) }
                Spacer(Modifier.width(6.dp))
                ApprovalButton("跳过", highlighted = false) { actions.decide(item, CommandDecision.SKIP) }
                Spacer(Modifier.width(6.dp))
                ApprovalButton("允许", highlighted = true) { actions.decide(item, CommandDecision.ALLOW) }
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
