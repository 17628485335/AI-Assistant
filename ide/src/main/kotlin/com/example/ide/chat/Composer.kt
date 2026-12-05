@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.example.ide.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ide.settings.FavoriteStore


@Composable
internal fun Composer(panel: ChatComposePanel, model: ChatModel, listState: LazyListState) {
    var modeMenuOpen by remember { mutableStateOf(false) }
    // 历史提问浮层是否展开；与引用选择器、收藏浮层互斥，同一时刻只留一个。
    var historyOpen by remember { mutableStateOf(false) }
    // 收藏浮层是否展开：入口是本行工具按钮，列表里每条都带复制与插入。
    var favoritesOpen by remember { mutableStateOf(false) }
    // 选择框宽度与模式按钮严格对齐，用实测像素宽度而不是估算值。
    var modeAnchorWidth by remember { mutableStateOf(0) }
    // 引用插入后把焦点还给输入框，方便继续输入。
    val inputFocus = remember { FocusRequester() }

    // 右键菜单「添加到对话 / 编辑」插入文件引用后，把焦点交给输入框，用户可以立刻接着写问题。
    LaunchedEffect(model.inputFocusTick) {
        if (model.inputFocusTick > 0) runCatching { inputFocus.requestFocus() }
    }
    // 块样式：强调色文字 + 12% 强调色浅底（与 chip / 列表选中态的用量一致）。
    // 文件引用与图片块共用同一套：两者都是输入框里的一整块，颜色与整块删除必须完全一致。
    // 只有从选择器插入过的文件名、以及还留在草稿里的图片块才会被渲染成块。
    val chipNames = model.mentionNames + model.imageChipNames
    // 内联补全尾巴：只交给 visualTransformation 画在原文之后，input 一个字符都不增。
    val ghost = model.ghostSuffix
    val mentionHighlight = remember(accentColor, chipNames, ghost) {
        MentionHighlightTransformation(
            style = mentionSpanStyle(),
            names = chipNames,
            ghost = ghost,
            ghostStyle = SpanStyle(color = textMuted.copy(alpha = 0.65f)),
            tagStyle = SpanStyle(color = textMuted.copy(alpha = 0.55f)),
        )
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(composerShell)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        // 顶部工具行（左对齐、图标等高、间距由按钮内边距统一）：
        // 引用 / 图片 / 历史提问 / 收藏 / 技能，右侧放上下文进度环。
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box {
                ComposerToolButton(ComposerIcons.AT, tooltip = "引用文件") {
                    historyOpen = false
                    favoritesOpen = false
                    if (model.mentionOpen) model.closeMentionPicker() else model.openMentionPicker()
                }
                if (model.mentionOpen) {
                    MentionPicker(
                        model = model,
                        onDismiss = {
                            model.closeMentionPicker()
                            // 面板可能在关闭/销毁过程中，焦点请求失败不影响功能。
                            runCatching { inputFocus.requestFocus() }
                        },
                        onInserted = { runCatching { inputFocus.requestFocus() } },
                    )
                }
            }
            ComposerToolButton(ComposerIcons.IMAGE, tooltip = "添加图片") { model.pickImages() }
            // 第三个按钮：本会话的历史提问浮层。展开时按钮进入选中态。
            Box {
                ComposerToolButton(ComposerIcons.QUESTIONS, selected = historyOpen, tooltip = "历史提问") {
                    historyOpen = !historyOpen
                    if (historyOpen) {
                        model.closeMentionPicker()
                        favoritesOpen = false
                    }
                }
                if (historyOpen) {
                    HistoryQuestionPopup(
                        // 与消息列表同一套排序规则，序号即显示顺序；只有真正开启新一轮的提问才算一条，
                        // ask_user 的回答属于上一轮（答案也写在卡片里），不再占一条「历史提问」。
                        questions = orderedItems(model.activeSession.items)
                            .filterIsInstance<UiItem.User>()
                            .filterNot { it.answering },
                        selected = model.selectedHistoryQuestion,
                        onDismiss = { historyOpen = false },
                        onPick = { question ->
                            historyOpen = false
                            model.jumpToHistoryQuestion(question)
                        },
                    )
                }
            }
            // 第四个按钮：收藏浮层。星标入口与最终回答底部的星标写同一份列表。
            Box {
                ComposerToolButton(ComposerIcons.STAR, selected = favoritesOpen, tooltip = "收藏夹") {
                    favoritesOpen = !favoritesOpen
                    if (favoritesOpen) {
                        model.closeMentionPicker()
                        historyOpen = false
                    }
                }
                if (favoritesOpen) {
                    FavoritesPopup(
                        favorites = FavoriteStore.getInstance().favorites,
                        onDismiss = { favoritesOpen = false },
                        // 插入后收起浮层：已经拿到东西了，再盖着输入框没有意义。
                        onInsert = { text ->
                            favoritesOpen = false
                            model.insertFavoriteText(text)
                        },
                        onRemove = { item -> FavoriteStore.getInstance().remove(item.id) },
                    )
                }
            }
            ComposerToolButton(ComposerIcons.SCISSORS, tooltip = "技能") { model.notify("暂无可用技能") }
            // 粘贴模式开关：纯文本 / 行号引用，悬停显示当前模式。
            PasteModeButton(model)
            Spacer(Modifier.weight(1f))
            // 翻页按钮：紧挨上下文用量环左右排列。
            // 放在这里而不是压在消息区右下角：不盖住长回答的最后几行，工具行位置恒定，
            // 每轮都在同一处，不用满屏幕找。
            val jumpTarget = latestQuestionOf(model.activeSession.items)
            if (model.activeSession.items.isNotEmpty()) {
                ScrollNavButtons(
                    canJumpUp = jumpTarget != null,
                    canJumpDown = listState.canScrollForward,
                    onJumpUp = { jumpTarget?.let(model::jumpToHistoryQuestion) },
                    // 回到底部并恢复自动跟随：与发送后强制贴底共用同一条通道，
                    // 流式回答会继续跟着跑。
                    onJumpDown = { model.scrollToBottomTick++ },
                )
                Spacer(Modifier.width(4.dp))
            }
            // 上下文进度环：常驻在输入卡片右上方，悬停展开明细。
            // 放在工具行右侧而不是底部按钮行：那里空间恒定，不会把发送按钮挤出去。
            ContextProgressRing(model.contextUsage)
        }
        Spacer(Modifier.height(6.dp))
        // 输入卡片：输入区 + 底部 chip 行。
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(fieldBackground)
                .padding(start = 12.dp, end = 10.dp, top = 10.dp, bottom = 6.dp),
        ) {
            // 候选的第 2、3 条：首条已经交给占位符与内联补全，其余几条放在这里，
            // 否则为它们付的 token 就白花了。点击直接填入输入框，光标落到末尾。
            // 一旦开始输入就整行收起：用户在写自己的句子时不需要更多建议。
            val extraSuggestions = model.suggestionList.drop(1)
            if (model.inputText.isEmpty() && extraSuggestions.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    extraSuggestions.forEach { candidate ->
                        BasicText(
                            text = candidate,
                            style = TextStyle(fontSize = 11.sp, color = textMuted),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .clip(RoundedCornerShape(8.dp))
                                .background(chipBackground)
                                .clickable { model.applySuggestion(candidate) }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 26.dp)) {
                if (model.inputText.isEmpty()) {
                    // 有轮末预测时把第一条候选直接当占位符：回车前就能看到「接下来大概要说什么」。
                    // 候选不进 TextFieldValue，@ 文件块的偏移与光标都不受影响。
                    val predicted = model.suggestedInput
                    BasicText(
                        text = predicted ?: "提问或输入\"/\"快捷命令",
                        style = TextStyle(
                            fontSize = 13.sp,
                            color = if (predicted != null) textPrimary.copy(alpha = 0.45f) else textMuted,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = model.input,
                    // 删掉图片块后立即回收它的图片数据：看不见的图不该继续占名额、也不该被发出去。
                    onValueChange = {
                        model.input = it
                        model.pruneImageChips()
                    },
                    textStyle = TextStyle(fontSize = 13.sp, color = textPrimary),
                    // 文件和图片块在输入框内一律以强调色标签呈现，与页面里 chip 的强调色用法一致。
                    visualTransformation = mentionHighlight,
                    cursorBrush = SolidColor(textPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 22.dp, max = 120.dp)
                        .focusRequester(inputFocus)
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown) {
                                // Tab 接受补全（ghost 尾巴或空输入时的首条候选）；
                                // 没有可接受的内容就返回 false，Tab 继续用于焦点切换。
                                if (event.key == Key.Tab && !event.isShiftPressed &&
                                    model.acceptSuggestion()
                                ) {
                                    return@onPreviewKeyEvent true
                                }
                                // Esc 收起本轮候选：用户不认同这次预测时手动关掉，不必等它过期。
                                if (event.key == Key.Escape && model.dismissSuggestions()) {
                                    return@onPreviewKeyEvent true
                                }
                                // 退格/删除命中文件块、图片块时整块移除，不逐字拆开。
                                val deleted = when (event.key) {
                                    Key.Backspace -> backspaceMentionBlock(model.input, chipNames)
                                    Key.Delete -> deleteMentionBlock(model.input, chipNames)
                                    else -> null
                                }
                                if (deleted != null) {
                                    model.input = deleted
                                    model.pruneImageChips()
                                    return@onPreviewKeyEvent true
                                }
                                // 剪贴板里是截图（或 Finder 里复制的图片文件）时接管粘贴：
                                // 与文件引用一样插成 `@名字` 块；文字粘贴返回 false，仍走输入框默认行为。
                                if ((event.isMetaPressed || event.isCtrlPressed) && event.key == Key.V &&
                                    model.pasteImageFromClipboard()
                                ) {
                                    return@onPreviewKeyEvent true
                                }
                                // 行号模式下粘贴：换成 @文件#L起-止 引用块；
                                // 定位不到出处时返回 false，仍走输入框默认的纯文本粘贴。
                                if ((event.isMetaPressed || event.isCtrlPressed) && event.key == Key.V &&
                                    model.pasteAsReference && model.pasteReferenceFromClipboard()
                                ) {
                                    return@onPreviewKeyEvent true
                                }
                                // Enter 发送，Shift+Enter 换行。
                                if ((event.key == Key.Enter || event.key == Key.NumPadEnter) &&
                                    !event.isShiftPressed
                                ) {
                                    model.send()
                                    return@onPreviewKeyEvent true
                                }
                            }
                            false
                        },
                    maxLines = 6,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.onGloballyPositioned { modeAnchorWidth = it.size.width }) {
                    ComposerChip(onClick = { modeMenuOpen = !modeMenuOpen }, tooltip = "对话模式") {
                        SvgGlyph(ComposerIcons.TERMINAL, 14.dp, textPrimary)
                        Spacer(Modifier.width(5.dp))
                        BasicText(model.mode, style = TextStyle(fontSize = 12.sp, color = textPrimary))
                        Spacer(Modifier.width(2.dp))
                        SvgGlyph(ComposerIcons.CHEVRON_DOWN, 12.dp, textMuted)
                    }
                    if (modeMenuOpen) {
                        ComposerPopup(
                            anchorWidth = modeAnchorWidth,
                            onDismissRequest = { modeMenuOpen = false },
                        ) {
                            listOf("Craft", "Chat", "Plan").forEach { option ->
                                PopupItem(option, selected = option == model.mode) {
                                    model.mode = option
                                    modeMenuOpen = false
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.width(2.dp))
                ModelChip(onOpenModelSettings = { panel.openModelSettings() })
                Spacer(Modifier.weight(1f))
                // 润色提示词：请求期间显示转圈并禁止重复点击。
                ComposerSquareSlot(
                    background = chipBackground,
                    enabled = !model.polishing,
                    tooltip = "润色提示词",
                    onClick = { model.polishPrompt() },
                ) {
                    if (model.polishing) {
                        PolishingSpinner(textPrimary, 15.dp)
                    } else {
                        SvgGlyph(ComposerIcons.SPARKLES, 15.dp, textMuted)
                    }
                }
                Spacer(Modifier.width(6.dp))
                // 发送按钮跟随当前会话：本会话正在生成时显示停止，别的标签页在跑不影响这里继续发。
                // 队列暂停（等用户回答）时不算「在跑」：那时点停止只会把排队的消息全清掉，
                // 而用户想做的其实是发一句回答，所以按钮保持发送。
                val generating = model.activeSession.generating
                val active = model.inputText.isNotBlank() || model.hasImages || generating
                ComposerSquareButton(
                    svg = if (generating) ComposerIcons.STOP else ComposerIcons.SEND,
                    tint = if (active) Color.White else textPrimary,
                    background = if (active) accentColor else chipBackground,
                    tooltip = if (generating) "停止生成" else "发送",
                    onClick = { if (generating) model.stop() else model.send() },
                )
            }
        }
    }
}

/**
 * 输入卡片右上方常驻的上下文额度环：一圈轨道 + 一段「剩余」弧，悬停展开明细。
 *
 * 弧长表示**还剩多少空间**：初始满环，随上下文占用逐渐减少，用尽时归零。
 * 与「用了多少」的增量式进度条相比，满环→空环更像燃料表，
 * 不用做心算就知道还能撑多久；精确数字交给悬停卡片。
 * 没有用量数据时仍然是满环（等同于「还没开始用」），位置固定，输入区不会因为第一次提问而跳动。
 */
