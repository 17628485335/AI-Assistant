@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.example.ide.chat

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ide.ui.SvgIcon
import com.intellij.openapi.application.PathManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale

// ---------------------------------------------------------------------------
// 用户消息：气泡、附带的图片，以及气泡下方那一行（复制 / 上下文快照）。
// 与计划、提问一样属于「消息流里的卡片」，但不参与折叠。
// ---------------------------------------------------------------------------

@Composable
internal fun UserBubble(item: UiItem.User, project: Project) {
    // ask_user 的回答不再单独占一个气泡：答案已经写在提问卡片的折叠行里（见 [AskUserCard]），
    // 再摊一遍等于同一句话在一屏里出现两次。这条消息本身仍然留下来——
    // 它带着本轮实际注入的现场快照（快照改从提问卡片上展开），回答时附带的图片也只在这里。
    if (item.answering) {
        // 只有一个平面：答案在提问卡片的折叠行里，快照与它的展开入口也在卡片上，
        // 这条消息只剩「当时附带的图片」需要显示——卡片里没有它们的位置。
        // 图片都没有时整条返回，buildRenderUnits 也不再给它排位置。
        if (item.images.isEmpty()) return
        UserImageChips(item, project)
        return
    }
    // 从历史提问列表跳转过来时，气泡短暂加深做定位反馈；
    // 颜色用动画过渡，滚动到位后淡出，不会突兀地闪一下。
    val bubbleColor = animateColorAsState(
        targetValue = if (item.highlighted) {
            textPrimary.copy(alpha = 0.10f)
        } else {
            chipBackground
        },
        animationSpec = tween(durationMillis = 220),
    )
    // 消息下方那一行按钮（复制这条、展开本轮上下文）跟着整条消息的悬停走：
    // 指针落在气泡上或下方的操作区里都算停在这条消息上，两个按钮一起出现，移开就隐去。
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // 气泡里的可见文本。只贴图片、不写字（或文字只剩引用块标签）时它是空串：
    // 空串仍会被画出内边距，右侧就留下一颗灰色小圆角块，看着像一条「空白消息」。
    // 这里先算出来，气泡与复制/收藏两个按钮都按它是否存在来决定画不画。
    val bubbleText = remember(project, item.text, item.mentions, item.mentionPaths) {
        userTextWithMentions(project, item.text, item.mentions, item.mentionPaths)
    }
    val hasText = bubbleText.text.isNotBlank()
    Column(
        Modifier.fillMaxWidth().hoverable(interaction),
        horizontalAlignment = Alignment.End,
    ) {
        if (item.images.isNotEmpty()) {
            // 图片排在一行文件名里（不摊缩略图）：气泡宽度上限留给文字，
            // 而 96dp 见方的缩略图几张就能把一条提问撑得比回答还高。
            UserImageChips(item, project)
            Spacer(Modifier.height(3.dp))
        }
        // 气泡贴右；复制按钮已经挪到下面那一行，气泡行里只放气泡。
        if (hasText) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                UserBubbleBody(bubbleText, item.highlighted, bubbleColor.value)
            }
            Spacer(Modifier.height(2.dp))
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 复制与收藏都以文字为单位：没有文字时它们只能复制/收藏一个空串，整对不出现。
            if (hasText) {
                // 复制用户看得见的那份：引用块标签只给模型，粘到别处不该带着 XML。
                CopyIconButton(splitQuotedAnswers(item.text).first, size = 12.dp, visible = hovered)
                Spacer(Modifier.width(6.dp))
                // 收藏同样只收用户看得见的那份：星标状态按可见文本比对，
                // 否则同一句话在气泡里显示的内容和收藏夹里存的 XML 原文对不上。
                FavoriteStarButton(splitQuotedAnswers(item.text).first, visible = hovered)
            }
            if (!item.context.isNullOrBlank()) {
                if (hasText) Spacer(Modifier.width(6.dp))
                UserContextButton(item, hovered)
            }
        }
        UserContextPanel(item)
    }
}

/**
 * 提问气泡本体：从底部输入框发出的提问走这里（贴右，操作按钮挂在消息下方）。
 *
 * [text] 由调用方算好再传进来：调用方要先用它判断「有没有东西可画」，
 * 这里再算一遍等于同一条消息在每帧里解析两次引用块。
 */
@Composable
private fun UserBubbleBody(text: AnnotatedString, highlighted: Boolean, background: Color) {
    Box(
        Modifier
            .widthIn(max = 340.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(background)
            .then(
                if (highlighted) {
                    Modifier.border(1.dp, textPrimary.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        BasicText(
            text = text,
            style = TextStyle(fontSize = 13.sp, color = textPrimary),
        )
    }
}

/**
 * 消息操作区里的「本轮上下文」按钮：本轮实际注入的现场快照的展开入口。
 *
 * 界面展示原文，模型看到的是原文 + 该快照；给一个入口，是为了排查「模型为什么知道这些信息」。
 * 做成图标按钮而不是一行文字：它和复制按钮并排，文字会把这一行撑得比正文还显眼，
 * 同一排两个图标也与工具卡、提问卡片上的操作区一致。
 * 快照没记下来（旧的历史记录）时按钮不出现——按下也没东西可展。
 *
 * [visible] 与复制按钮同源：鼠标停在整条消息上才出现，离开就隐去；
 * 隐去时只改透明度、不抽走占位，悬停前后消息不会上下跳。
 * 展开后图标转成正文色，和复制按钮的「已复制 ✓」同一套反馈语言。
 */
@Composable
internal fun UserContextButton(user: UiItem.User, visible: Boolean) {
    if (user.context.isNullOrBlank()) return
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    TooltipBox(if (user.contextExpanded) "收起本轮上下文" else "查看本轮上下文", enabled = visible) {
        Box(
            Modifier
                // 与复制按钮同一套几何：4dp 圆角 + 3dp 内边距，两个图标大小、间距逐项对齐。
                .alpha(if (visible) 1f else 0f)
                .clip(RoundedCornerShape(4.dp))
                .background(if (hovered) chipBackground else Color.Transparent)
                // 隐藏时也不接指针：不能让人点到看不见的按钮。
                .then(if (visible) Modifier.hoverable(interaction) else Modifier)
                .then(
                    if (visible) {
                        Modifier.clickable { user.contextExpanded = !user.contextExpanded }
                    } else {
                        Modifier
                    },
                )
                .padding(3.dp),
        ) {
            SvgGlyph(
                svg = ActionIcons.CONTEXT,
                size = 12.dp,
                tint = if (user.contextExpanded) textPrimary else textMuted,
            )
        }
    }
}

/** 展开后的上下文快照：等宽小字，展示的就是注入给模型的原文。 */
@Composable
internal fun UserContextPanel(item: UiItem.User) {
    val context = item.context
    if (context.isNullOrBlank() || !item.contextExpanded) return
    Spacer(Modifier.height(3.dp))
    Box(
        Modifier
            .widthIn(max = 520.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(composerShell)
            .border(1.dp, borderColor, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        BasicText(
            text = context,
            style = TextStyle(
                fontSize = 10.sp,
                lineHeight = 15.sp,
                fontFamily = FontFamily.Monospace,
                color = textMuted,
            ),
        )
    }
}

/**
 * 提问附带的图片：每张只占一行文件名 chip，不摊缩略图。
 *
 * 缩略图要占 96dp 见方，几张就能把一条提问撑得比回答还高；而这里真正需要确认的
 * 只是「贴了哪张图」。点名字在编辑器里打开原图（见 [openImageInEditor]）。
 * 多张时竖着排：气泡本就在最右侧，名字长短不齐也不会互相挡到一个看不全。
 */
@Composable
private fun UserImageChips(item: UiItem.User, project: Project) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        item.images.forEachIndexed { index, url ->
            UserImageChip(project, url, imageLabelOf(item, index))
        }
    }
}

/** 单张图片的文件名块：沿用输入框里文件块（`@Foo.kt`）的视觉——强调色文字 + 浅强调色底。 */
@Composable
private fun UserImageChip(project: Project, dataUrl: String, name: String) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
TooltipBox("在编辑器中打开图片") {
        Row(
            Modifier
                .widthIn(max = 260.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(accentColor.copy(alpha = if (hovered) 0.20f else 0.12f))
                .hoverable(interaction)
                .clickable(
                    onClickLabel = "在编辑器中打开图片",
                    onClick = { openImageInEditor(project, dataUrl, name) },
                )
                .padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SvgGlyph(ComposerIcons.IMAGE, 12.dp, accentColor)
            BasicText(
                text = name,
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = accentColor),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 图片块的显示名：发送时的真实文件名；旧会话没存名字时按序号兜底。 */
private fun imageLabelOf(item: UiItem.User, index: Int): String =
    item.imageLabels.getOrNull(index)?.takeIf { it.isNotBlank() } ?: "图片 ${index + 1}"

/** 附件缓存的目录名取内容哈希的前几位：同一张图只落一份，不同图的同名文件也不会互相覆盖。 */
private const val ATTACHMENT_HASH_CHARS = 16

/**
 * 在编辑器里打开提问附带的图片。
 *
 * 气泡上只留文件名，点开看的是当时发给模型的那份图：data URL 解出的字节落到系统目录下的
 * 附件缓存，再当成普通文件打开——IDE 的图片查看器只认文件，不认内存里的位图。
 * 文件名就用界面上的那个名字，标签页标题才不会变成一串哈希。
 */
private fun openImageInEditor(project: Project, dataUrl: String, name: String) {
    val bytes = runCatching {
        Base64.getDecoder().decode(dataUrl.substringAfter("base64,", ""))
    }.getOrNull()
    if (bytes == null || bytes.isEmpty()) {
        notifyUser(project, "无法打开图片：$name（图片数据已损坏）")
        return
    }
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }
        .take(ATTACHMENT_HASH_CHARS)
    val dir = Paths.get(PathManager.getSystemPath(), "code-assistant", "attachments", digest)
    val file = dir.resolve(imageFileName(name, dataUrl))
    val opened = runCatching {
        Files.createDirectories(dir)
        if (!Files.exists(file)) Files.write(file, bytes)
        val virtualFile = LocalFileSystem.getInstance()
            .refreshAndFindFileByPath(file.toAbsolutePath().toString().replace(File.separatorChar, '/'))
        if (virtualFile == null) return@runCatching false
        FileEditorManager.getInstance(project).openFile(virtualFile, true)
        true
    }.getOrDefault(false)
    if (!opened) notifyUser(project, "无法打开图片：$name")
}

/**
 * 落盘文件名：去掉路径与非法字符，缺扩展名时按 MIME 补一个。
 *
 * 扩展名不是装饰：IDE 靠它认出这是图片并交给图片查看器（文件名来自用户，可能带空格或中文）。
 */
internal fun imageFileName(label: String, dataUrl: String): String {
    val base = label.substringAfterLast('/').substringAfterLast('\\').trim()
    val cleaned = base.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), "_").trim()
    val ext = when (dataUrl.substringBefore(';').removePrefix("data:").lowercase(Locale.ROOT)) {
        "image/jpeg", "image/jpg" -> "jpg"
        "image/gif" -> "gif"
        "image/webp" -> "webp"
        else -> "png"
    }
    val suffix = cleaned.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return when {
        cleaned.isBlank() -> "image.$ext"
        suffix in setOf("png", "jpg", "jpeg", "gif", "webp") -> cleaned
        else -> "$cleaned.$ext"
    }
}
