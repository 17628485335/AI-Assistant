package com.example.ide.settings.ui

import java.awt.FileDialog
import java.awt.Frame
import java.io.File

/**
 * 用系统原生文件对话框挑一份 Markdown 文档（macOS 上是访达的 NSOpenPanel）。
 *
 * 为什么用 AWT `FileDialog` 而不是 Swing `JFileChooser`：
 * 前者的默认实现直接落到平台原生面板，和 IDEA 自带的「选择文件」观感一致；
 * 后者是 Swing 自绘的一套界面，在 macOS 上和系统风格明显不搭。
 *
 * 只在 EDT 上调用：`isVisible = true` 会阻塞到对话框关闭，这正是模态选择框的预期行为。
 *
 * @param owner 父窗口，可传 null（无主窗口的模态框）。
 * @param current 当前已选路径，用作起始目录；为空或失效时从用户主目录开始。
 * @return 选中的绝对路径；取消或未选中任何文件时返回 null。
 */
fun chooseMarkdownFile(owner: Frame?, title: String, current: String = ""): String? {
    val dialog = FileDialog(owner, title, FileDialog.LOAD)
    // LOAD 模式下文件名里的通配符在 macOS/Windows 上会被当作类型过滤器。
    dialog.file = "*.md"
    val startDir = File(current.trim()).parentFile?.takeIf { it.isDirectory }
        ?: File(System.getProperty("user.home"))
    dialog.directory = startDir.absolutePath
    dialog.isVisible = true
    val name = dialog.file ?: return null
    val dir = dialog.directory ?: return null
    if (name.isBlank()) return null
    return File(dir, name).absolutePath
}
