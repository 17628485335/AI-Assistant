package com.example.ide.context

import com.intellij.codeInsight.daemon.impl.DaemonCodeAnalyzerImpl
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectRootManager
import com.intellij.psi.PsiDocumentManager
import java.io.File
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * 生成 `<turn_context>`：每轮请求发起时的动态现场快照。
 *
 * 设计约定（与静态 SystemMessage 配合，保证前缀缓存可复用）：
 * - 只注入高信噪比字段，不塞整个文件内容；
 * - 空值整段省略，不输出空代码块或空列表；
 * - 输出按模板逐行拼接，字段顺序固定，便于模型稳定解析。
 *
 * 组装顺序：静态 SystemMessage → 历史消息 → 本轮 `<turn_context>` → 用户提问；
 * 即快照永远挂在最新一条 UserMessage 的头部（见 ChatComposePanel.send）。
 *
 * 保留策略：只有最新一轮携带完整快照，历史轮次在写入对话历史时由
 * `stripTurnContext` 剥离，避免多轮对话里 Diagnostics / Selected Code 反复堆积。
 *
 * 路径约定：`cwd` 作为唯一基准，工程内文件一律输出相对路径；不在 cwd 下的
 * 本地文件（Scratch、外部模块）输出绝对路径，jar 内的库源码直接过滤。
 */
object TurnContextBuilder {

    /**
     * @param mode 当前运行模式（ask / craft），与静态提示词里的 mode_policy 对应。
     * @param mentionedFiles 用户通过 @ 显式引用的文件/目录，未引用时为空。
     * @param maxOpenTabs 打开的标签页最多注入几条。
     * @param maxDiagnostics 当前文件诊断最多注入几条。
     * @param maxSelectedChars 选中代码的最大字符数，超出截断。
     */
    data class Options(
        val mode: String = "craft",
        val mentionedFiles: List<String> = emptyList(),
        val maxOpenTabs: Int = 8,
        val maxDiagnostics: Int = 8,
        val maxSelectedChars: Int = 4_000,
    )

    private const val OPEN = "<turn_context>"
    private const val CLOSE = "</turn_context>"

    fun build(project: Project?, options: Options = Options()): String {
        val snapshot = readSnapshot(project, options)
        val git = gitInfo(project?.basePath)
        val sb = StringBuilder(OPEN)

        appendField(sb, "Mode", options.mode)
        appendField(sb, "Working Directory (cwd)", project?.basePath)
        appendField(sb, "OS / Shell", osAndShell())
        appendField(sb, "Date", LocalDate.now().toString())
        appendField(sb, "Git Branch", gitLine(git, project?.basePath))
        appendList(sb, "Dirty Files", git?.changedPaths.orEmpty().map { displayPath(project, it) })
        appendField(sb, "Project SDK / Build", sdkAndBuild(project, snapshot?.activeAbsolutePath))

        if (snapshot != null) {
            if (snapshot.activeFile != null) {
                val lineSuffix = snapshot.cursorLine?.let { " (Line $it)" }.orEmpty()
                appendField(sb, "Active File", snapshot.activeFile + lineSuffix)
            }
            appendList(sb, "Open Tabs", snapshot.openTabs)
            appendList(sb, "Diagnostics in Active File", snapshot.diagnostics)
            snapshot.selection?.let { selection ->
                sb.append("\n- Selected Code (Lines ").append(selection.startLine).append('-')
                    .append(selection.endLine).append("):")
                sb.append("\n```").append(selection.language).append('\n')
                sb.append(selection.code)
                if (!selection.code.endsWith('\n')) sb.append('\n')
                sb.append("```")
            }
        }

        appendList(sb, "Mentioned Files", options.mentionedFiles.map { displayPath(project, it) })

        sb.append('\n').append(CLOSE)
        return sb.toString()
    }

    // -----------------------------------------------------------------------
    // 渲染辅助：只有有值时才拼这一行
    // -----------------------------------------------------------------------

    private fun appendField(sb: StringBuilder, label: String, value: String?) {
        if (value.isNullOrBlank()) return
        sb.append("\n- ").append(label).append(": ").append(value)
    }

    private fun appendList(sb: StringBuilder, label: String, values: List<String>) {
        val items = values.map { it.trim() }.filter { it.isNotEmpty() }
        if (items.isEmpty()) return
        sb.append("\n- ").append(label).append(':')
        items.forEach { sb.append("\n  - ").append(it) }
    }

    // -----------------------------------------------------------------------
    // 环境信息
    // -----------------------------------------------------------------------

    private fun osAndShell(): String {
        val name = System.getProperty("os.name").orEmpty()
        val version = System.getProperty("os.version").orEmpty()
        val os = when {
            name.startsWith("Mac", ignoreCase = true) -> "macOS $version"
            name.startsWith("Windows", ignoreCase = true) -> "Windows $version"
            else -> "$name $version"
        }.trim()
        val shell = when {
            name.startsWith("Windows", ignoreCase = true) -> "PowerShell"
            name.startsWith("Mac", ignoreCase = true) -> "zsh"
            else -> "bash"
        }
        return if (os.isEmpty()) shell else "$os / $shell"
    }

    private class GitInfo(
        val branch: String?,
        val changedFiles: Int?,
        /** 未提交文件的相对路径（最多 [MAX_DIRTY_FILES] 条），EDT 回退路径下为空。 */
        val changedPaths: List<String> = emptyList(),
    )

    private const val MAX_DIRTY_FILES = 8

    private fun gitLine(git: GitInfo?, cwd: String?): String? {
        val branch = git?.branch
        if (branch == null) {
            // 不是 git 仓库时显式说明，避免模型误以为只是字段被省略。
            return if (cwd != null && File(cwd).isDirectory) "(no git repository)" else null
        }
        val changed = git.changedFiles ?: return branch
        if (changed <= 0) return branch
        return "$branch ($changed modified file${if (changed == 1) "" else "s"})"
    }

    private fun gitInfo(cwd: String?): GitInfo? {
        cwd ?: return null
        // 一次 `git status --branch` 同时拿到分支与变更数；
        // 设置页预览可能跑在 EDT 上，此时退回读取 .git/HEAD，避免同步等待外部进程。
        if (!ApplicationManager.getApplication().isDispatchThread) {
            runGitStatus(cwd)?.let { return it }
        }
        val branch = readGitHead(cwd) ?: return null
        return GitInfo(branch, null)
    }

    /** 从 cwd 向上找 .git/HEAD，解析分支名；找不到（或游离 HEAD）时返回 null。 */
    private fun readGitHead(cwd: String): String? {
        var dir: File? = File(cwd).absoluteFile
        var depth = 0
        while (dir != null && depth < 6) {
            val head = File(dir, ".git/HEAD")
            if (head.isFile) {
                val content = runCatching { head.readText().trim() }.getOrNull() ?: return null
                return content.removePrefix("ref: refs/heads/")
                    .takeIf { content.startsWith("ref: ") && it.isNotBlank() }
            }
            dir = dir.parentFile
            depth++
        }
        return null
    }

    /** 解析 `git status --porcelain --branch`：首行 `## branch...origin/branch`，其余为变更条目。 */
    private fun runGitStatus(cwd: String): GitInfo? = try {
        val process = ProcessBuilder("git", "-C", cwd, "status", "--porcelain", "--branch")
            .redirectErrorStream(true)
            .start()
        if (!process.waitFor(1_500, TimeUnit.MILLISECONDS)) {
            process.destroyForcibly()
            null
        } else {
            val lines = process.inputStream.bufferedReader().use { it.readText() }
                .lineSequence()
                .filter { it.isNotBlank() }
                .toList()
            val header = lines.firstOrNull()?.takeIf { it.startsWith("## ") }
            val branch = header?.let { parseBranchHeader(it.removePrefix("## ")) }
            if (branch == null) {
                null
            } else {
                val entries = lines.filterNot { it.startsWith("## ") }
                GitInfo(branch, entries.size, entries.mapNotNull(::dirtyPathOf).take(MAX_DIRTY_FILES))
            }
        }
    } catch (_: Exception) {
        null
    }

    /** 从 `git status --porcelain` 的一条记录里取文件路径：去掉 `XY ` 前缀，重命名取新路径。 */
    private fun dirtyPathOf(entry: String): String? {
        val raw = entry.drop(3).trim()
        if (raw.isEmpty()) return null
        val path = raw.substringAfter(" -> ", raw).trim().trim('"')
        return path.ifBlank { null }
    }

    private fun parseBranchHeader(text: String): String? {
        var value = text.trim()
        if (value.startsWith("No commits yet on ")) value = value.removePrefix("No commits yet on ")
        if (value.startsWith("HEAD (no branch)")) return null
        return value.substringBefore("...")
            .substringBefore(' ')
            .removeSuffix("[gone]")
            .takeIf { it.isNotBlank() }
    }

    /**
     * 一行环境线索：优先取 Project SDK，其次探测构建系统；
     * 有 .venv 时补充 Python 虚拟环境信息。
     */
    private fun sdkAndBuild(project: Project?, activePath: String?): String? {
        val sdk = projectSdkLabel(project)
        val build = buildSystemOf(project, activePath)
        val venv = project?.basePath?.let { File(it, ".venv").isDirectory } == true
        val buildLabel = build ?: if (venv) "Python .venv" else null
        return when {
            sdk != null && buildLabel != null -> "$sdk ($buildLabel)"
            sdk != null -> sdk
            buildLabel != null -> buildLabel
            else -> null
        }
    }

    private fun projectSdkLabel(project: Project?): String? {
        project ?: return null
        return try {
            val sdk = ProjectRootManager.getInstance(project).projectSdk ?: return null
            val type = sdk.sdkType.name.removeSuffix(" SDK").trim()
            if (type.isEmpty() || sdk.name.contains(type, ignoreCase = true)) sdk.name else "$type ${sdk.name}"
        } catch (_: Exception) {
            null
        }
    }

    /** 从 active file 所在目录向上探测到 cwd，识别多模块工程。 */
    private fun buildSystemOf(project: Project?, activePath: String?): String? {
        val cwd = project?.basePath ?: return activePath?.let { detectBuildSystem(File(it).parentFile ?: return null) }
        val base = File(cwd)
        var dir: File? = activePath?.let { File(it).parentFile } ?: base
        var depth = 0
        while (dir != null && depth < 8) {
            detectBuildSystem(dir)?.let { return it }
            if (dir == base) break
            dir = dir.parentFile
            depth++
        }
        return detectBuildSystem(base)
    }

    private fun detectBuildSystem(dir: File): String? = when {
        File(dir, "pom.xml").isFile -> "Maven"
        File(dir, "build.gradle.kts").isFile || File(dir, "build.gradle").isFile -> "Gradle"
        File(dir, "pyproject.toml").isFile || File(dir, "poetry.lock").isFile -> "Poetry"
        File(dir, "requirements.txt").isFile || File(dir, "setup.py").isFile -> "pip"
        File(dir, "package.json").isFile -> "npm"
        else -> null
    }

    /** 工程内路径转相对 cwd；cwd 之外的本地文件保留绝对路径，避免模型拼错。 */
    private fun displayPath(project: Project?, path: String): String {
        val base = project?.basePath ?: return path
        return try {
            val basePath = File(base).toPath()
            val target = File(path).toPath()
            if (target.isAbsolute && target.startsWith(basePath)) {
                basePath.relativize(target).toString().ifBlank { path }
            } else {
                path
            }
        } catch (_: Exception) {
            path
        }
    }

    // -----------------------------------------------------------------------
    // 编辑器快照（统一在 read action 中采集）
    // -----------------------------------------------------------------------

    private class Selection(
        val startLine: Int,
        val endLine: Int,
        val language: String,
        val code: String,
    )

    private class Snapshot(
        val activeFile: String?,
        val activeAbsolutePath: String?,
        val cursorLine: Int?,
        val openTabs: List<String>,
        val diagnostics: List<String>,
        val selection: Selection?,
    )

    private fun readSnapshot(project: Project?, options: Options): Snapshot? {
        project ?: return null
        return try {
            ApplicationManager.getApplication().runReadAction<Snapshot?> {
                val fileEditorManager = FileEditorManager.getInstance(project)
                val editor = selectedEditor(fileEditorManager)
                val psiFile = editor?.let { PsiDocumentManager.getInstance(project).getPsiFile(it.document) }
                val activePath = psiFile?.virtualFile?.path
                val language = psiFile?.language?.displayName.orEmpty()

                val openTabs = fileEditorManager.openFiles
                    // jar/远程等非本地文件（JDK 源码、库源码）不参与，避免无意义路径。
                    .filter { it.isInLocalFileSystem }
                    .map { it.path }
                    .filter { it != activePath }
                    .map { displayPath(project, it) }
                    .distinct()
                    .take(options.maxOpenTabs.coerceAtLeast(0))

                Snapshot(
                    activeFile = activePath?.let { displayPath(project, it) },
                    activeAbsolutePath = activePath,
                    cursorLine = editor?.caretModel?.logicalPosition?.line?.plus(1),
                    openTabs = openTabs,
                    diagnostics = editor?.let { diagnosticsOf(project, it, options.maxDiagnostics) }.orEmpty(),
                    selection = editor?.let { selectionOf(it, language, options.maxSelectedChars) },
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    /** 聊天窗口获得焦点时 selectedTextEditor 可能为空，回退到最近选中的文本编辑器。 */
    private fun selectedEditor(fileEditorManager: FileEditorManager): Editor? =
        fileEditorManager.selectedTextEditor
            ?: fileEditorManager.selectedEditors.filterIsInstance<TextEditor>().firstOrNull()?.editor

    /** 从高亮模型里取当前文件的 ERROR / WARNING，附行号，最多 [limit] 条。 */
    @Suppress("UnstableApiUsage")
    private fun diagnosticsOf(project: Project, editor: Editor, limit: Int): List<String> {
        if (limit <= 0) return emptyList()
        val document = editor.document
        val highlights = try {
            DaemonCodeAnalyzerImpl.getHighlights(document, null, project)
        } catch (_: Exception) {
            return emptyList()
        }
        return highlights.asSequence()
            .filter { it.severity == HighlightSeverity.ERROR || it.severity == HighlightSeverity.WARNING }
            .filter { !it.description.isNullOrBlank() }
            .map { info ->
                val line = document.getLineNumber(info.startOffset) + 1
                "[Line $line] ${info.severity.name.lowercase()}: ${info.description}"
            }
            .distinct()
            .take(limit)
            .toList()
    }

    /** 仅在编辑器里存在选区时生成；未选中返回 null，整段被省略。 */
    private fun selectionOf(editor: Editor, language: String, maxChars: Int): Selection? {
        val model = editor.selectionModel
        if (!model.hasSelection()) return null
        val text = model.selectedText?.takeIf { it.isNotBlank() } ?: return null
        val document = editor.document
        val startLine = document.getLineNumber(model.selectionStart) + 1
        val endLine = document.getLineNumber((model.selectionEnd - 1).coerceAtLeast(model.selectionStart)) + 1
        val code = if (text.length > maxChars) text.take(maxChars) + "\n... [已截断]" else text
        return Selection(startLine, endLine, language.lowercase().ifBlank { "text" }, code)
    }
}
