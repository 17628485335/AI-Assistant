@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.example.ide.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.key.key
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.example.ide.tools.ImageSupport
import com.intellij.openapi.application.runReadAction
import com.intellij.openapi.editor.Document
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.vfs.VirtualFile
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.io.File
import java.util.Locale
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter


/**
 * 加一张待发送的图片：在光标处插入 `@名字` 块，图片数据记进 [imageChips]。
 *
 * @param preferredName 选择文件时传真实文件名；粘贴截图时留空，自动编号成 `截图.png`。
 */
internal fun ChatModel.attachImage(dataUrl: String, preferredName: String? = null) {
    if (imageChips.size >= ChatModel.MAX_ATTACHED_IMAGES) {
        notify("一条消息最多附 $ChatModel.MAX_ATTACHED_IMAGES 张图片")
        return
    }
    // 同一张图贴两次没有意义：块已经在草稿里了，直接忽略。
    if (dataUrl in imageChips.values) return
    val name = nextImageChipName(preferredName)
    imageChips[name] = dataUrl
    insertImageChip(name)
}

/**
 * 图片块在输入框里的显示名：优先用真实文件名，重名时追序号。
 *
 * 名字只是给人看的（发送前会从正文里摘掉），但必须唯一：
 * 块按名字定位、按名字删除，两张同名图会互相覆盖。
 */
internal fun ChatModel.nextImageChipName(preferred: String?): String {
    val fileName = preferred
        ?.substringAfterLast('/')
        ?.substringAfterLast('\\')
        ?.takeIf { it.isNotBlank() }
        ?: "截图.png"
    val dot = fileName.lastIndexOf('.')
    val stem = (if (dot > 0) fileName.substring(0, dot) else fileName).ifBlank { "截图" }
    val ext = if (dot > 0) fileName.substring(dot) else ".png"
    var candidate = "$stem$ext"
    var index = 2
    while (candidate in imageChips) {
        candidate = "$stem-$index$ext"
        index++
    }
    return candidate
}

/**
 * 把图片块插到光标处（替换选区）。
 *
 * 与粘贴的落点一致：用户在哪里按的 Cmd+V，块就出现在哪里；
 * 前后补空格，块不会粘在上一句的字上，光标也有地方接着写。
 */
internal fun ChatModel.insertImageChip(name: String) {
    val value = input
    val text = value.text
    val start = value.selection.min.coerceIn(0, text.length)
    val end = value.selection.max.coerceIn(0, text.length)
    val prefix = if (start > 0 && !text[start - 1].isWhitespace()) " " else ""
    val suffix = if (end < text.length && text[end].isWhitespace()) "" else " "
    val block = "$prefix@$name$suffix"
    val inserted = text.substring(0, start) + block + text.substring(end)
    input = TextFieldValue(inserted, TextRange(start + block.length))
}

/**
 * 正文里已经没有对应块的图片数据一并丢掉。
 *
 * 块被删掉却还把图片发出去，模型会收到一张正文里毫无交代的图；
 * 名额（[ChatModel.MAX_ATTACHED_IMAGES]）也会被看不见的图片占住。
 */
internal fun ChatModel.pruneImageChips() {
    if (imageChips.isEmpty()) return
    val text = input.text
    imageChips.keys.toList().forEach { name ->
        if (!text.contains("@$name")) imageChips.remove(name)
    }
}

/** 待发送的图片：(显示名, data URL)，只取正文里仍然留着块的那些。 */
internal fun ChatModel.imagesIn(text: String): List<Pair<String, String>> =
    imageChips.entries.filter { (name, _) -> text.contains("@$name") }
        .map { it.key to it.value }

/**
 * 从正文里摘掉图片块。
 *
 * `@截图.png` 只是输入框里的占位，模型拿到的是图片本身；
 * 留着这行字会诱导它去 read_file 一个不存在的文件。
 * 插入时补的分隔空格跟着块一起走，正文里不会留下两个连续空格。
 */
internal fun ChatModel.textWithoutImageChips(text: String): String {
    if (imageChips.isEmpty() || text.isEmpty()) return text
    var out = text
    imageChips.keys.forEach { name ->
        val token = "@$name"
        val at = out.indexOf(token)
        if (at < 0) return@forEach
        var from = at
        var to = at + token.length
        if (out.getOrNull(to)?.isWhitespace() == true) {
            to++
        } else if (from > 0 && out[from - 1].isWhitespace()) {
            from--
        }
        out = out.removeRange(from, to)
    }
    return out.trim()
}

/**
 * 润色后把图片块补回新文本：润色只改文字，草稿里的图片不该跟着消失。
 */
internal fun ChatModel.appendImageChips(text: String): String {
    if (imageChips.isEmpty()) return text
    val missing = imageChips.keys.filterNot { text.contains("@$it") }
    if (missing.isEmpty()) return text
    return (text.trimEnd() + " " + missing.joinToString(" ") { "@$it" }).trim()
}

/** 文件选择器添加图片：缩放与编码统一走 [ImageSupport]，与 read_image 同一套规则。 */
internal fun ChatModel.pickImages() {
    val chooser = JFileChooser().apply {
        isMultiSelectionEnabled = true
        dialogTitle = "选择图片"
        fileFilter = FileNameExtensionFilter(
            "图片 (${ChatModel.IMAGE_EXTENSIONS.joinToString(", ")})",
            *ChatModel.IMAGE_EXTENSIONS.toTypedArray(),
        )
    }
    if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return
    chooser.selectedFiles.forEach { file ->
        val dataUrl = runCatching { ImageSupport.toDataUrl(file.readBytes()) }.getOrNull()
        if (dataUrl == null) {
            notify("无法读取图片：${file.name}（格式不支持或已损坏）")
        } else {
            attachImage(dataUrl, file.name)
        }
    }
}

/**
 * 粘贴：剪贴板里有图片就接管，返回 true；纯文字粘贴返回 false，交回输入框默认处理。
 *
 * 一次粘贴可以带多张（在 Finder 里多选复制）。
 */
internal fun ChatModel.pasteImageFromClipboard(): Boolean {
    val images = clipboardImages()
    if (images.isEmpty()) return false
    images.forEach { (dataUrl, name) -> attachImage(dataUrl, name) }
    return true
}

/**
 * 从剪贴板取图片：(data URL, 建议名字)。
 *
 * macOS 上图片的载体不止一种：系统截图放 TIFF（Java 映射成 [DataFlavor.imageFlavor]），
 * 而 CleanShot、微信、浏览器里复制往往只放 PNG / JPEG 的字节流。
 * 只认 imageFlavor 就会出现「明明复制了图，粘贴却什么也没发生」，所以三种依次试：
 * 位图 → PNG/JPEG 字节流 → 文件列表（Finder 里复制的图片文件，与文件选择器同一套编码）。
 */
internal fun ChatModel.clipboardImages(): List<Pair<String, String?>> {
    val clipboard = runCatching { Toolkit.getDefaultToolkit().systemClipboard }.getOrNull()
        ?: return emptyList()
    // 1) 位图：系统截图、预览里复制的主路径。
    try {
        if (clipboard.isDataFlavorAvailable(DataFlavor.imageFlavor)) {
            val image = clipboard.getData(DataFlavor.imageFlavor) as? java.awt.Image
            val buffered = image?.let { ImageSupport.fromAwtImage(it) }
            val dataUrl = buffered?.let { ImageSupport.toDataUrl(it) }
            if (dataUrl != null) return listOf(Pair(dataUrl, null as String?))
        }
    } catch (_: Exception) {
        // 单个格式读失败不影响后面几种，继续试。
    }
    // 2) 只放了图片字节流的应用：自己解码再走同一套缩放/编码。
    for (mime in ChatModel.IMAGE_CLIPBOARD_MIMES) {
        val flavor = runCatching { DataFlavor(mime) }.getOrNull() ?: continue
        try {
            if (!clipboard.isDataFlavorAvailable(flavor)) continue
            val bytes = when (val data = clipboard.getData(flavor)) {
                is ByteArray -> data
                is java.io.InputStream -> data.use { input -> input.readBytes() }
                else -> null
            } ?: continue
            val dataUrl = ImageSupport.toDataUrl(bytes)
            if (dataUrl != null) return listOf(Pair(dataUrl, null as String?))
        } catch (_: Exception) {
            // 同上：换下一个 MIME。
        }
    }
    // 3) Finder 里复制的图片文件。
    val files = runCatching {
        if (!clipboard.isDataFlavorAvailable(DataFlavor.javaFileListFlavor)) {
            emptyList()
        } else {
            (clipboard.getData(DataFlavor.javaFileListFlavor) as? List<*>)
                ?.filterIsInstance<File>()
                .orEmpty()
        }
    }.getOrNull().orEmpty()
    val images = files.filter { it.isFile && it.extension.lowercase(Locale.ROOT) in ChatModel.IMAGE_EXTENSIONS }
    // 混着别的文件时不接管：用户多半是想粘贴那几个文件的路径。
    if (images.isEmpty() || images.size != files.size) return emptyList()
    return images.mapNotNull { file ->
        val dataUrl = runCatching { ImageSupport.toDataUrl(file.readBytes()) }.getOrNull()
        if (dataUrl == null) {
            notify("无法读取图片：${file.name}（格式不支持或已损坏）")
            null
        } else {
            dataUrl to file.name
        }
    }
}

// -----------------------------------------------------------------------
// @ 引用选择器
// -----------------------------------------------------------------------

internal fun ChatModel.openMentionPicker() {
    mentionQuery = ""
    mentionSelected = 0
    mentionOpen = true
}

internal fun ChatModel.closeMentionPicker() {
    mentionOpen = false
}

/** 在后台线程加载工程文件列表（相对 cwd），@ 选择器打开时调用一次。 */
internal fun ChatModel.loadMentionFiles(): List<String> = MentionIndex.files(project)

/**
 * 把选中的文件以 `@文件名` 追加到输入框末尾（只显示名字，不显示目录），
 * 真实路径记进 [mentionResolution]，发送时再还原成相对路径供 turn_context 使用。
 *
 * 带选区时把行范围拼在引用块尾部（`@A.kt#L12-L30`）：用户能一眼看出引用的是哪几行，
 * 模型侧仍然靠 turn_context 里的 Selected Code 拿到原文。
 */
internal fun ChatModel.insertMention(path: String, startLine: Int = 0, endLine: Int = 0) {
    val text = input.text
    val prefix = if (text.isNotEmpty() && !text.last().isWhitespace()) " " else ""
    val fileName = path.substringAfterLast('/').ifBlank { path }
    mentionResolution[fileName] = path
    // 光标停在块尾的空格之后：接着输入的文字落在块外，不会继承文件块的样式。
    val inserted = text + prefix + "@" + fileName + lineRangeSuffix(startLine, endLine) + " "
    input = TextFieldValue(inserted, TextRange(inserted.length))
    mentionOpen = false
}

/**
 * 行号模式下的粘贴：剪贴板里的代码在打开的编辑器里找到出处时，
 * 换成 `@文件名#L起-L止` 引用块插进输入框，返回 true。
 *
 * 找不到出处（从浏览器、终端里复制的文字）就提示一句并返回 false，
 * 由调用方交回输入框的默认纯文本粘贴：宁可按原样贴，也不要让 cmd+V 静默失效。
 */
internal fun ChatModel.pasteReferenceFromClipboard(): Boolean {
    val text = clipboardText()?.trimEnd() ?: return false
    if (text.isBlank()) return false
    val source = locateClipboardSource(text)
    if (source == null) {
        notify("没能在打开的编辑器里找到剪贴板内容的出处，已按纯文本粘贴")
        return false
    }
    insertMention(source.path, source.startLine, source.endLine)
    return true
}

/**
 * 剪贴板里那段文字出自哪个文件的哪几行。
 *
 * 只看「当前编辑器 + 已打开的文件」：全工程搜文本要走索引，为一次粘贴付这个代价不划算，
 * 找不到就退回纯文本。文档内容都在内存里，直接在 EDT 上读即可，不必开后台线程。
 */
internal fun ChatModel.locateClipboardSource(text: String): ClipboardSource? {
    // 复制整行时末尾会多一个换行，而文件末尾那一行没有：去掉才能匹配上。
    val target = text.replace("\r\n", "\n").trimEnd('\n')
    if (target.isBlank()) return null
    val manager = FileEditorManager.getInstance(project)
    val documents = ArrayList<Pair<Document, VirtualFile>>()
    manager.selectedTextEditor?.let { editor ->
        editor.virtualFile?.let { documents += editor.document to it }
    }
    val documentManager = FileDocumentManager.getInstance()
    manager.openFiles.forEach { file ->
        if (documents.none { it.second == file }) {
            // 只读已经加载过的文档：为一次粘贴去加载大文件不划算。
            documentManager.getCachedDocument(file)?.let { documents += it to file }
        }
    }
    return runReadAction {
        for ((document, file) in documents) {
            val offset = document.text.indexOf(target)
            if (offset < 0) continue
            return@runReadAction ClipboardSource(
                path = file.path,
                startLine = document.getLineNumber(offset) + 1,
                endLine = document.getLineNumber(offset + target.length - 1) + 1,
            )
        }
        null
    }
}

/** 剪贴板里的纯文字；只有图片没有文字时返回 null。 */
internal fun ChatModel.clipboardText(): String? = runCatching {
    val clipboard = Toolkit.getDefaultToolkit().systemClipboard
    if (clipboard.isDataFlavorAvailable(DataFlavor.stringFlavor)) {
        clipboard.getData(DataFlavor.stringFlavor) as? String
    } else {
        null
    }
}.getOrNull()
