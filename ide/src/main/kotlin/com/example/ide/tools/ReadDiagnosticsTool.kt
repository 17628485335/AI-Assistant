package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.example.core.tool.ToolParams
import com.intellij.codeInsight.daemon.impl.DaemonCodeAnalyzerImpl
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.runReadAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectRootManager
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiDocumentManager

/**
 * 读取 IDE 的实时诊断（编译错误 / 警告）。
 *
 * 数据源是 daemon 已经算好的高亮，所以只在文件被打开过、且 daemon 跑完时才有结果；
 * 传 path 时会短暂打开该文件并轮询等待一次分析，避免"改完代码看不到错误"。
 */
@Suppress("UnstableApiUsage")
@ToolMeta(
    name = "read_diagnostics",
    description = "读取文件的编译错误与警告（IDE 实时诊断）。改完代码后先调它确认没有引入语法/解析错误，" +
        "再决定是否跑 run_tests。不传 path 时返回所有已打开文件的诊断。",
    icon = ToolIcons.READ_DIAGNOSTICS,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "path", description = "目标文件；留空表示扫描所有已打开文件"),
        ToolParam(name = "severity", description = "error/warning/all，默认 all"),
        ToolParam(name = "max_items", type = ToolParamType.INTEGER, description = "每个文件最多条数，默认 50"),
    ],
)
class ReadDiagnosticsTool(private val project: Project) {

    fun handle(args: Map<String, Any?>): String {
        val cwd = args[ToolParams.CWD] as? String
        val path = args["path"] as? String
        val severity = (args["severity"] as? String ?: "all").lowercase()
        val maxItems = (args["max_items"] as? Number)?.toInt()?.coerceIn(1, 200) ?: 50

        val files = if (path.isNullOrBlank()) {
            openFiles()
        } else {
            listOfNotNull(resolveVirtualFile(cwd, path))
        }
        if (files.isEmpty()) return "(没有可检查的文件)"

        val blocks = StringBuilder()
        var total = 0
        var analyzed = 0
        var unavailable = 0
        var clean = 0
        files.forEach { file ->
            val reason = unavailableReason(file)
            if (reason != null) {
                unavailable++
                blocks.appendLine("## ${relative(file)}: ⚠ 诊断不可用 — $reason")
                return@forEach
            }
            analyzed++
            val issues = diagnosticsOf(file, severity, maxItems)
            if (issues.isEmpty()) {
                // 「无问题」不逐文件输出：一文件两行，扫全部已打开文件时全是噪声。
                clean++
            } else {
                total += issues.size
                blocks.appendLine("## ${relative(file)} (${issues.size} 个问题)")
                issues.forEach { blocks.appendLine(it) }
            }
        }
        return ToolText.truncate(buildString {
            append(blocks)
            when {
                // 一个文件都没真正分析：空高亮不能当「没有错误」，否则模型会拿它当验证依据。
                analyzed == 0 -> append(
                    "⚠ 以上文件都没有可用的语言级诊断（$unavailable 个不可分析），这不是「检查通过」。" +
                        "请用 run_tests 或 run_command 做编译验证。",
                )

                total == 0 -> append(
                    "无问题：已检查 $analyzed 个文件（severity=$severity）。" +
                        "daemon 可能尚未分析完；若刚改完文件，可稍后重试或跑 run_tests 做编译验证。" +
                        if (unavailable > 0) "另有 $unavailable 个文件无法分析（见上）。" else "",
                )

                clean > 0 -> append("另有 $clean 个文件无问题")
            }
        }.trimEnd(), DIAGNOSTICS_MAX_CHARS)
    }

    /**
     * 为什么这个文件拿不到可信的诊断。
     *
     * daemon 只分析「项目内容根内的源码文件」：未索引文件、库源码、非源码类型的高亮
     * 天然是空列表，而空列表不等于没有错误。必须把这种情况单独说出来，
     * 否则模型会把「没检查」当成「检查通过」。
     */
    private fun unavailableReason(file: VirtualFile): String? {
        if (file.isDirectory) return "目标不是文件"
        val index = ProjectRootManager.getInstance(project).fileIndex
        val root = runReadAction { index.getContentRootForFile(file) }
            ?: return "不在项目内容根下（未被索引，IDE 不会分析它）"
        val inSource = runReadAction { index.isInSourceContent(file) }
        if (!inSource) {
            return "不在源码根内（${root.path} 下但不是 sources root，IDE 不做语言级分析）"
        }
        val extension = file.extension?.lowercase()
        if (extension !in SOURCE_EXTENSIONS) {
            return "扩展名 .$extension 不是可分析的源码类型"
        }
        return null
    }

    private fun openFiles(): List<VirtualFile> =
        FileEditorManager.getInstance(project).openFiles.filter { !it.isDirectory }

    private fun resolveVirtualFile(cwd: String?, path: String): VirtualFile? {
        val local = ToolPaths.resolveFile(project, cwd, path, mustExist = false)
        return VirtualFileManager.getInstance().refreshAndFindFileByNioPath(local)
    }

    private fun relative(file: VirtualFile): String {
        val root = ToolPaths.root(project)
        return runCatching { root.relativize(java.nio.file.Paths.get(file.path)).toString() }
            .getOrDefault(file.path)
            .replace('\\', '/')
    }

    private fun diagnosticsOf(file: VirtualFile, severity: String, maxItems: Int): List<String> {
        // 工具运行在后台线程：文档模型与 daemon 高亮都属于模型访问，必须包在 read action 里，
        // 否则抛 "Read access is allowed from inside read-action only"。
        val document = runReadAction { FileDocumentManager.getInstance().getDocument(file) }
            ?: return emptyList()
        // 文件没被打开过时 daemon 不会分析它；短暂打开并轮询，拿到结果就返回。
        if (!isOpen(file)) {
            runCatching {
                ApplicationManager.getApplication().invokeAndWait {
                    FileEditorManager.getInstance(project).openFile(file, false)
                    // commit 需要 EDT，跟随 openFile 一起做。
                    PsiDocumentManager.getInstance(project).commitAllDocuments()
                }
            }
            // 轮询等待 daemon 产出高亮，最多约 1 秒；拿到就提前结束。
            for (attempt in 0 until 8) {
                Thread.sleep(120)
                if (runReadAction { DaemonCodeAnalyzerImpl.getHighlights(document, null, project) }.isNotEmpty()) break
            }
        }

        val wanted = when (severity) {
            "error" -> setOf(HighlightSeverity.ERROR)
            "warning" -> setOf(HighlightSeverity.WARNING)
            else -> setOf(HighlightSeverity.ERROR, HighlightSeverity.WARNING)
        }
        val highlights = runReadAction { DaemonCodeAnalyzerImpl.getHighlights(document, null, project) }
        return highlights
            .asSequence()
            .filter { it.severity in wanted }
            .filter { !it.description.isNullOrBlank() }
            .map { info ->
                val line = runCatching { document.getLineNumber(info.startOffset) + 1 }.getOrDefault(0)
                "[Line $line] ${info.severity.name.lowercase()}: ${info.description}"
            }
            .distinct()
            .take(maxItems)
            .toList()
    }

    private fun isOpen(file: VirtualFile): Boolean =
        FileEditorManager.getInstance(project).openFiles.any { it == file }

    private companion object {
        /** daemon 会做语言级分析的源码类型；其它扩展名的「无问题」不可信。 */
        val SOURCE_EXTENSIONS = setOf("java", "kt", "kts", "groovy", "scala")

        /** 诊断输出上限：问题清单再长也不会超过这个量级，超出说明该缩小到单个文件。 */
        const val DIAGNOSTICS_MAX_CHARS = 8_000
    }
}
