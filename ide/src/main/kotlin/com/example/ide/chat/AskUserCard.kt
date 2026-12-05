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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ide.tools.AskUserTool

// ---------------------------------------------------------------------------
// 提问卡（ask_user）：从工具入参解析问题与选项，渲染成可点选的卡片，
// 并把回答写回消息。收起状态挂在消息条目上（见 UiItem.Tool.askUserExpanded）。
// ---------------------------------------------------------------------------
import androidx.compose.ui.unit.sp
import com.example.core.agent.ReActAgent
/** ask_user 的结构化内容：问题与可选项；[recommendedIndex] 是模型推荐项的下标，-1 表示没有。 */
internal class AskUserPrompt(
    val question: String,
    val options: List<String>,
    val recommendedIndex: Int = -1,
)

/**
 * 从工具入参解析 ask_user 的提问。
 *
 * 卡片按参数渲染而不是按 result 文本：result 是发给模型的纯文本，
 * 选项要能点就必须拿到结构化的一份。参数不合法时返回 null，退回普通工具卡。
 */
internal fun askUserPrompt(item: UiItem.Tool): AskUserPrompt? {
    if (item.name != "ask_user") return null
    val args = runCatching {
        com.google.gson.JsonParser.parseString(item.arguments).asJsonObject
    }.getOrNull() ?: return null
    val question = args.get("question")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
    if (question.isEmpty()) return null
    val rawOptions = args.get("options")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
    val options = AskUserTool.optionsOf(rawOptions)
    // 模型可能把推荐项写成数字而不是字符串：gson 的 asString 对数字同样给 "2"。
    val recommended = args.get("recommended")
        ?.takeIf { it.isJsonPrimitive }
        ?.let { runCatching { it.asString }.getOrNull() }
    return AskUserPrompt(question, options, AskUserTool.recommendedIndexOf(options, recommended))
}

/** 复制提问卡片的文本：问题 + 带序号的选项，贴出去还能看懂。 */
internal fun askUserCopyText(prompt: AskUserPrompt): String = buildString {
    append(prompt.question)
    prompt.options.forEachIndexed { index, option ->
        append('\n').append(index + 1).append(") ").append(option)
        if (index == prompt.recommendedIndex) append(AskUserTool.RECOMMENDED_MARK)
    }
}

/** 同一批里被跳过的提问卡的占位答案：只用于锁住卡片，不会再发出去。 */
internal const val ASK_USER_SKIPPED_ANSWER = "（已跳过）"

/**
 * 同一批里模型问了不止一句时，用户只答了其中一张，其余的就标成「已跳过」。
 *
 * 一次回答只能对应一个 user 消息，剩下的卡片如果继续可点，点下去会被当成新消息，
 * 卡片却永远不锁——看起来像没点中。这里把它们就地锁住，并明确告诉用户没答。
 *
 * 只处理**本轮**里与 [answered] 同一次模型调用（round 相同）的卡片：
 * 更早轮次的卡片可能恰好用了相同的 round 序号，不能被波及。
 */
internal fun skipSiblingAskCards(items: List<UiItem>, answered: UiItem.Tool) {
    val turnStart = items.indexOfLast { it is UiItem.User && it.startsRound() }
    items.subList(turnStart + 1, items.size).forEach { item ->
        if (item is UiItem.Tool && item !== answered &&
            item.name == "ask_user" && item.answer == null &&
            item.round == answered.round
        ) {
            item.answer = ASK_USER_SKIPPED_ANSWER
        }
    }
}

/**
 * 同一批里除 [answered] 之外、**本轮**同 round 的提问原文。
 *
 * 用于告诉模型「这几句没有被回答」；轮次边界必须限定在本轮内：
 * 更早轮次的 round 序号会从 1 重新数，不能把它们当成同一批。
 */
internal fun siblingAskQuestions(items: List<UiItem>, answered: UiItem.Tool): List<String> {
    val turnStart = items.indexOfLast { it is UiItem.User && it.startsRound() }
    return items.subList(turnStart + 1, items.size)
        .filterIsInstance<UiItem.Tool>()
        .filter { it !== answered && it.name == "ask_user" && it.round == answered.round }
        .mapNotNull { askUserPrompt(it)?.question }
}

/**
 * 把历史里的 ask_user 与它的下一条用户消息对上，回填「已回答」状态。
 *
 * 存储里没有「用户选了哪一项」，但 ask_user 结束本轮，用户的下一条消息就是答案。
 * 每条用户消息只回答它前面的最后一个提问（连发两次提问时不会串到同一句上）。
 *
 * 顺带把那条消息标成 [UiItem.User.answering]：答案不再画气泡（已写在卡片里）；
 * 它不开启新一轮——同一轮（用户发起 → 模型最终回复）在回答之后继续。
 */
internal fun restoreAskUserAnswers(items: List<UiItem>) {
    var pending: UiItem.Tool? = null
    items.forEach { item ->
        when (item) {
            is UiItem.Tool -> if (item.name == "ask_user") pending = item
            is UiItem.User -> {
                // 优先按落盘的 callId 精确配对（同一批问了两句时，答案只属于用户点的那张）；
                // 旧数据没有这个字段，退回「前一张未答卡」的相邻关系。
                val tool = if (item.answersCallId != null) {
                    // 有明确目标就只认这张卡：找不到宁可先不配，也不能退回到别的卡上。
                    items.firstOrNull {
                        it is UiItem.Tool && it.name == "ask_user" && it.callId == item.answersCallId
                    } as? UiItem.Tool
                } else {
                    pending
                }
                pending = null
                // 已经答过 / 被跳过的卡不再覆盖：同一批里的第二句没有第二个回答。
                if (tool != null && tool.answer == null) {
                    tool.answer = askUserAnswerOf(tool, item.text.trim())
                    // 这一轮的现场快照就挂在这条消息上：卡片要能把它展开给用户看。
                    tool.answerUser = item
                    item.answering = true
                    // 同批里剩下的提问卡锁成「已跳过」，与实时回答的口径一致。
                    skipSiblingAskCards(items, tool)
                    // 恢复出来的会话同样要收掉那一轮的计划卡，与实时回答后一致；
                    // 选了「继续执行」的续做卡例外：那仍属于同一份计划，进度卡要留着。
                    if (tool.callId != ReActAgent.RESUME_CALL_ID ||
                        tool.answer != ReActAgent.RESUME_OPTION
                    ) collapseRoundPlans(items, tool)
                }
            }
            else -> Unit
        }
    }
}

/**
 * plan 模式的「回答」：计划已批准，把之前那轮贴出的计划卡收起来。
 *
 * plan 模式没有 ask_user 卡片，用户的下一条消息就是确认（见 `PlanAndExecuteState.approvePending`），
 * 界面收到 [com.example.core.agent.AgentStreamEvent.PlanStateChanged] 的 APPROVED 时才知道。
 * 收起口径与 Craft 里回答 ask_user 之后一致（见 [collapseRoundPlans]）：
 * 静态卡只留当时定下的那几步，实时进度交给输入框上方那张待办卡。
 */
internal fun collapseApprovedPlans(items: List<UiItem>) {
    val start = items.indexOfLast { it is UiItem.User }
    if (start <= 0) return
    for (index in 0 until start) {
        val item = items[index]
        if (item is UiItem.Tool && item.name == TODO_WRITE_TOOL) item.planExpanded = false
    }
}

/**
 * 回答之后把这一轮贴出的计划卡收起来。
 *
 * 消息流里的计划卡（见 `MessagePlanCard`）是只读的确认依据，用户一回答它就收起，
 * 摊开着占位置；实时进度改由输入框上方的进度卡承担。
 * 同一轮里答完任何一张提问都算——计划卡本来就是这次提问要确认的内容。
 *
 * 实时回答（`ChatModel.settlePendingAskUser`）与历史恢复共用这一份口径。
 */
internal fun collapseRoundPlans(items: List<UiItem>, asked: UiItem.Tool) {
    val index = items.indexOfFirst { it === asked }
    if (index < 0) return
    for (i in index - 1 downTo 0) {
        val item = items[i]
        // 走到这条提问所属那一轮的起点就停：上一轮的计划卡不归这次回答管。
        if (item is UiItem.User) break
        if (item is UiItem.Tool && item.name == TODO_WRITE_TOOL) item.planExpanded = false
    }
}

/**
 * 用户回答 → 选项文本。
 *
 * 精确点中某项就认它；只回了序号（`2`、`2)`）时按序号落到对应选项——
 * 卡片上就写着「回复序号即可」；其余一律视为自由回答，原样保留。
 */
internal fun askUserAnswerOf(item: UiItem.Tool, answer: String): String? {
    if (answer.isEmpty()) return null
    val options = askUserPrompt(item)?.options.orEmpty()
    options.firstOrNull { it == answer }?.let { return it }
    val index = answer.trimEnd('。', '.', ')', '）').toIntOrNull() ?: return answer
    return options.getOrNull(index - 1) ?: answer
}

/**
 * 提问卡片的两种回答入口。
 *
 * [choose] 点选项：主输入框有草稿时先回填，否则直接发出；
 * [submit] 卡片自带输入框里写成一句回答：直接发出。
 * 两个都带上卡片的 `callId`：同一批里模型可能问了不止一句，答案必须落回用户点的这一张。
 * 两者都只在真正发出去后返回 true；false（正在生成、缺 Key、空文本）时卡片保持可操作。
 */
internal class AskUserActions(
    val choose: (option: String, callId: String) -> Boolean,
    val submit: (text: String, callId: String) -> Boolean,
)

/**
 * ask_user 的提问卡片：问题 + 可直接点的选项 + 自由输入框。
 *
 * 与工具卡同一套几何（边框 + 6dp 圆角 + 8/5 标题行）。待答时正文始终可见——
 * 这是一张「等你回答」的卡片，折叠起来等于把问题藏了；答完自动收成一行摘要，
 * 「已回答 + 用户选了什么」，与工具卡、计划卡收起后的长相一致，点这一行可以回看原问题。
 * 点选项就把选项当成回答发出去（见 `ChatModel.answerQuestion`）；
 * 回答后该选项保持选中，其余选项置灰，避免同一个问题被重复回答。
 */
@Composable
internal fun AskUserCard(item: UiItem.Tool, prompt: AskUserPrompt, actions: AskUserActions) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // 自由回答（没点选项）时没有哪一项会被选中：标题与提示统一用「已回答」。
    val answered = item.answer != null
    // 展开态挂在条目上（离屏回收、切会话都不会丢），默认跟随回答状态：
    // 待答摊开，答完收起。默认值是算出来的，不需要副作用，重组时自然收敛到新状态。
    val expanded = item.askUserExpanded ?: !answered
    ChatCardSurface(askUserCardStyle) {
        ChatCardHeader(
            style = askUserCardStyle,
            modifier = Modifier.fillMaxWidth(),
            interaction = interaction,
            hovered = hovered,
            // 只有答完才能点：待答的卡片必须把问题和选项摊在眼前。
            onClick = { item.askUserExpanded = !expanded },
            enabled = answered,
            // 待答时不画箭头：这张卡还不允许收起，箭头会让人以为能点。
            expanded = if (answered) expanded else null,
        ) {
            ToolIcon(item.name)
            Spacer(Modifier.width(6.dp))
            BasicText(
                text = if (answered) "已回答" else "向你提问",
                // 已答的卡片不再需要抢注意力：标题降为次要色，答案才是这一行要看的信息。
                style = TextStyle(fontSize = 12.sp, color = if (answered) textMuted else textPrimary),
            )
            if (answered) {
                // 收起后靠这一行回看「当时选了什么」：与工具卡的「名字 + 摘要」同构。
                Spacer(Modifier.width(6.dp))
                BasicText(
                    text = item.answer.orEmpty(),
                    style = TextStyle(fontSize = 12.sp, color = textPrimary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.width(4.dp))
            CopyIconButton(askUserCopyText(prompt), size = 12.dp, visible = hovered)
            // 现场快照挂在回答这句话的那条消息上：答案不画气泡，这里就是它唯一的入口。
            // 与复制按钮同一排、同一套悬停显隐，两个图标也跟工具卡上的操作区对齐。
            item.answerUser?.takeIf { !it.context.isNullOrBlank() }?.let { user ->
                Spacer(Modifier.width(4.dp))
                UserContextButton(user, hovered)
            }
        }
        if (!answered || expanded) {
            AskUserBody(item, prompt, actions, answered)
        }
    }
}

/**
 * 提问卡片的正文：问题、选项与自由输入框。
 *
 * 已答且展开时也走这里：选项退成静止清单（选中项高亮、其余置灰），输入框不再出现——
 * 回看时关心的是「当时问了什么、还能选什么」，不需要再回答一次。
 */
@Composable
private fun AskUserBody(
    item: UiItem.Tool,
    prompt: AskUserPrompt,
    actions: AskUserActions,
    answered: Boolean,
) {
    val answer = item.answer
    Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 2.dp, bottom = 6.dp)) {
        BasicText(
            text = prompt.question,
            style = TextStyle(fontSize = 13.sp, color = textPrimary, lineHeight = 19.sp),
        )
        if (prompt.options.isNotEmpty()) {
            // 已答后选项退成纯文字，不需要那么大间距；待答时留着便于点击。
            Spacer(Modifier.height(if (answered) 4.dp else 7.dp))
            prompt.options.forEachIndexed { index, option ->
                if (index > 0) Spacer(Modifier.height(3.dp))
                AskUserOptionRow(
                    index = index + 1,
                    text = option,
                    recommended = index == prompt.recommendedIndex,
                    chosen = answer != null && answer == option,
                    dimmed = answer != null && answer != option,
                    onClick = {
                        if (answer == null && actions.choose(option, item.callId)) item.answer = option
                    },
                )
            }
        }
        if (!answered) {
            Spacer(Modifier.height(6.dp))
            // 选项之外总还有别的话要说：卡片自带输入框，
            // 用户不必先点一个选项、再去主输入框里另行打字。
            AskUserAnswerField(
                // 接着选项排下去：它就是清单里的下一项，只是这行可以自己写。
                index = prompt.options.size + 1,
                placeholder = if (prompt.options.isEmpty()) "输入你的回答…" else "也可以自己输入回答…",
                onSubmit = { text ->
                    val reply = text.trim()
                    // 发出去了才锁卡片：正在生成或缺 Key 时输入框还在，写好的内容不丢。
                    if (reply.isEmpty() || !actions.submit(reply, item.callId)) {
                        false
                    } else {
                        // send() 里的 settlePendingAskUser 已按「选项 / 序号 / 自由回答」
                        // 归一化写过一次（手敲「2」会落到第 2 个选项）。
                        // 只有它没认领（同时挂着多张待答卡片时才会发生）才拿原文兜底，
                        // 否则会把归一化结果覆盖成原文，选中态就丢了。
                        if (item.answer == null) item.answer = reply
                        true
                    }
                },
            )
        }
    }
}

/**
 * 提问卡片里的一个选项。
 *
 * 三种状态用「底色」而不是「颜色深浅」区分：
 * 待答——每行都有底色，看上去就是可点的；
 * 选中——强调色浅底 + 细描边 + ✓，是整张卡唯一被强调的一行；
 * 其余（已答后）——底色抽掉、文字转灰，退成一份静止的清单，
 * 不再和「已回答」的标题抢注意力。
 *
 * [recommended] 只是模型给出的偏好，不是对用户的选择施压：用一枚小徽标标在行尾，
 * 底色与可点性仍由上面三种状态决定，用户点别的不会被拦。
 */
@Composable
private fun AskUserOptionRow(
    index: Int,
    text: String,
    recommended: Boolean,
    chosen: Boolean,
    dimmed: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(6.dp)
    val background = when {
        chosen -> accentColor.copy(alpha = 0.10f)
        dimmed -> Color.Transparent
        hovered -> rowHoverColor
        else -> chipBackground
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(background)
            .border(
                width = 1.dp,
                color = if (chosen) accentColor.copy(alpha = 0.30f) else Color.Transparent,
                shape = shape,
            )
            .hoverable(interaction)
            .clickable(enabled = !dimmed) { onClick() }
            .padding(horizontal = 7.dp, vertical = 5.dp),
        // 选项文本经常折成两行：序号/✓ 对齐首行而不是整行居中，
        // 否则标记会落在一行字的中间，看着像浮动的小图标。
        verticalAlignment = Alignment.Top,
    ) {
        BasicText(
            text = if (chosen) "✓" else index.toString(),
            style = TextStyle(
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = if (dimmed) textMuted.copy(alpha = 0.7f) else accentColor,
            ),
            modifier = Modifier.width(14.dp).padding(top = 1.dp),
        )
        Spacer(Modifier.width(3.dp))
        BasicText(
            text = text,
            style = TextStyle(
                fontSize = 12.sp,
                color = if (dimmed) textMuted else textPrimary,
                lineHeight = 17.sp,
            ),
            modifier = Modifier.weight(1f),
        )
        if (recommended) {
            Spacer(Modifier.width(6.dp))
            BasicText(
                text = "推荐",
                style = TextStyle(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (dimmed) textMuted.copy(alpha = 0.7f) else accentColor,
                ),
                modifier = Modifier
                    .padding(top = 1.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (dimmed) Color.Transparent else accentColor.copy(alpha = 0.12f))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
    }
}

/**
 * 提问卡片自带的自由输入行：选项之外的回答直接在这里写。
 *
 * 与主输入框刻意分开：写在这张卡片里的句子就是「对这个问题」的回答，
 * 不会被主输入框里残留的草稿拖住（点选项走 `choose`，那条路径才需要先保住草稿）。
 * 提交失败（正在生成、缺 Key）时保留已写内容，什么都不丢。
 */
@Composable
private fun AskUserAnswerField(
    index: Int,
    placeholder: String,
    onSubmit: (String) -> Boolean,
) {
    // 整条消息在 SelectionContainer 里（正文可拖选复制）。输入框必须退出这层选区接管：
    // 否则在输入框里拖选文字会被外层当成「选中整条消息」，自己编辑不了自己的文字。
    DisableSelection { AskUserAnswerRow(index, placeholder, onSubmit) }
}

@Composable
private fun AskUserAnswerRow(
    index: Int,
    placeholder: String,
    onSubmit: (String) -> Boolean,
) {
    var text by remember { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val canSubmit = text.isNotBlank()
    fun submit(): Boolean {
        if (!onSubmit(text)) return false
        text = ""
        return true
    }
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 26.dp)
            .clip(shape)
            .background(fieldBackground)
            .border(1.dp, if (focused) accentColor.copy(alpha = 0.55f) else borderColor, shape)
            // 输入行高于文字本身：点在内边距上也应该把光标给到输入框。
            // 不要点击水波纹：这里只是把焦点引导到输入框，背景不该闪一下。
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { runCatching { focus.requestFocus() } }
            .padding(start = 7.dp, end = 3.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 序号与选项行同宽同色：整列文字左边缘对齐，输入行不会突出来一块。
        BasicText(
            text = index.toString(),
            style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = accentColor),
            modifier = Modifier.width(14.dp),
        )
        Spacer(Modifier.width(3.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) {
                BasicText(placeholder, style = TextStyle(fontSize = 12.sp, color = textMuted))
            }
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                textStyle = TextStyle(fontSize = 12.sp, color = textPrimary),
                cursorBrush = SolidColor(accentColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 18.dp)
                    .focusRequester(focus)
                    .onFocusChanged { focused = it.isFocused }
                    .onPreviewKeyEvent { event ->
                        // Enter 直接发出，与主输入框一致；Shift+Enter 保留给未来的换行。
                        if (event.type == KeyEventType.KeyDown &&
                            (event.key == Key.Enter || event.key == Key.NumPadEnter) &&
                            !event.isShiftPressed
                        ) {
                            submit()
                            return@onPreviewKeyEvent true
                        }
                        false
                    },
            )
        }
        Spacer(Modifier.width(4.dp))
        TooltipBox("发送回答") {
            Box(
                Modifier
                    .size(20.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (canSubmit) accentColor else chipBackground)
                    .then(if (canSubmit) Modifier.clickable { submit() } else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                SvgGlyph(ComposerIcons.SEND, 11.dp, if (canSubmit) Color.White else textMuted)
            }
        }
    }
}

