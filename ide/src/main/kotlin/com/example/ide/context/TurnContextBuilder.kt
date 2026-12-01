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
 * 采集拆成两步，便于"点击发送的瞬间"与"后台补数据"解耦：
 * - [captureEditor] 必须在 EDT / 读锁中执行，采集当前文件、光标、选区与诊断；
 * - [captureGit] 在后台线程执行 `git status`，拿到分支与未提交文件（EDT 上回退为只读 .git/HEAD）。
 *
 * 保留策略：每轮快照随当轮用户消息永久保留（历史只追加、不重写，前缀缓存才能逐轮命中）；
 * 体积超预算时由 ContextPolicy 按整轮折叠，界面展示时用
 * [ConversationContextBuilder.stripTurnContext] 去掉快照。
 *
 * 长期记忆（[LongTermMemory]）也放在这里而不是静态 SystemMessage：
 * 它可能在对话中途被写入，放进 system 会让整段前缀失效；
 * 作为快照字段则只影响新增的那条用户消息，旧消息逐字节不变。
 */
object TurnContextBuilder {

    /**
     * @param mode 当前运行模式（ask / craft），与静态提示词里的 mode_policy 对应。
     * @param mentionedFiles 用户通过 @ 显式引用的文件/目录，未引用时为空。
     * @param maxDiagnostics 当前文件诊断最多注入几条。
     * @param maxSelectedChars 每一段选中代码的最大字符数，超出截断。
     * @param maxSelections 单轮最多注入几段选中代码。
     */
    data class Options(
        val mode: String = "craft",
        val mentionedFiles: List<String> = emptyList(),
        // Open Tabs 字段已停用（信息噪声大、命中率低），采集与注入一并注释。
        // val maxOpenTabs: Int = 8,
        val maxDiagnostics: Int = 8,
        val maxSelectedChars: Int = 4_000,
        val maxSelections: Int = MAX_SELECTIONS,
    )

    /**
     * 编辑器现场快照；必须在 EDT / 读锁中采集，之后可在任意线程渲染。
     *
     * [selections] 是选区列表：实时采集最多一段，右键菜单「添加到对话」可以累计多段。
     */
    class EditorSnapshot(
        val activeFile: String?,
        val activeAbsolutePath: String?,
        val cursorLine: Int?,
        // 打开标签页不再进入 turn_context，字段保留注释便于恢复。
        // val openTabs: List<String>,
        val diagnostics: List<String>,
        val selections: List<Selection>,
    )

    /**
     * 一段选中代码。
     *
     * [file] 只在多段选区时使用：单段沿用原有的 `Selected Code (Lines a-b)` 格式（文件由 Active File 给出），
     * 多段时每段自带路径，避免模型分不清代码来自哪个文件。
     */
    class Selection(
        val startLine: Int,
        val endLine: Int,
        val language: String,
        val code: String,
        val file: String? = null,
    )

    /** git 现场快照；[changedFiles] 为 null 表示未执行 `git status`（EDT 回退路径）。 */
    class GitSnapshot(
        val branch: String?,
        val changedFiles: Int?,
        val changedPaths: List<String> = emptyList(),
    )

    /** 单轮选区上限：与右键菜单的累计上限一致，每段还会按 [Options.maxSelectedChars] 截断。 */
    internal const val MAX_SELECTIONS = 6

    private const val OPEN = "<turn_context>"
    private const val CLOSE = "</turn_context>"
    private const val MAX_DIRTY_FILES = 8

    /**
     * 「找不到符号」类报错的识别词：中文/英文两套诊断文案都要能命中。
     *
     * 这类报错只有两种根因：代码本身写错，或项目模型没同步（依赖没进 classpath）。
     */
    private val UNRESOLVED_MARKERS = listOf(
        "cannot resolve", "unresolved reference", "找不到符号", "无法解析",
    )

    /** 扫描子模块构建文件时跳过的构建产物/缓存目录。 */
    private val BUILD_SCAN_SKIP = setOf("build", "out", "target", "node_modules", "gradle")

    fun build(
        project: Project?,
        options: Options = Options(),
        /** 当轮生效的长期记忆行；默认取当前设置，预览与实际请求保持一致。 */
        memory: List<String> = LongTermMemory.lines(project?.basePath),
    ): String = render(project, options, captureEditor(project, options), captureGit(project?.basePath), memory)

    /** 一次性渲染：编辑器快照在 EDT、git 在后台分别采集后传入。 */
    fun render(
        project: Project?,
        options: Options,
        editor: EditorSnapshot?,
        git: GitSnapshot?,
        memory: List<String> = emptyList(),
    ): String {
        val sb = StringBuilder(OPEN)

        appendField(sb, "Mode", options.mode)
        appendField(sb, "Working Directory (cwd)", project?.basePath)
        appendField(sb, "OS / Shell", EnvironmentInfo.osAndShell())
        appendField(sb, "Date", LocalDate.now().toString())
        appendField(sb, "Git Branch", gitLine(git, project?.basePath))
        appendList(sb, "Dirty Files", git?.changedPaths.orEmpty().map { displayPath(project, it) })
        appendField(sb, "Project SDK / Build", sdkAndBuild(project, editor?.activeAbsolutePath))

        if (editor != null) {
            if (editor.activeFile != null) {
                val lineSuffix = editor.cursorLine?.let { " (Line $it)" }.orEmpty()
                appendField(sb, "Active File", editor.activeFile + lineSuffix)
            }
            // Open Tabs 已移除：标签页列表对定位问题的帮助有限，还会挤占上下文预算。
            // appendList(sb, "Open Tabs", editor.openTabs)
            appendList(sb, "Diagnostics in Active File", editor.diagnostics)
            // 诊断也会过期：项目模型没同步时，「无法解析」报错不是代码错。
            // 不标可信度，模型就把诊断当事实，直接去改本来正确的代码（实测会去改 .iml）。
            appendField(sb, "Diagnostics Caveat", unresolvedCaveat(editor.diagnostics))
            // 诊断类型直接决定首步该用哪个工具：这一步不写，模型就会去读生成物拼证据。
            appendField(sb, "First Step Strategy", unresolvedStrategy(editor.diagnostics))
            // 多段选区时每段补上文件路径：此时 Active File 未必是选中代码所在的文件。
            val multiple = editor.selections.size > 1
            editor.selections.take(options.maxSelections).forEach { selection ->
                sb.append("\n- Selected Code (Lines ").append(selection.startLine).append('-')
                    .append(selection.endLine)
                if (multiple && !selection.file.isNullOrBlank()) {
                    sb.append(", ").append(selection.file)
                }
                sb.append("):")
                sb.append("\n```").append(selection.language).append('\n')
                sb.append(selection.code)
                if (!selection.code.endsWith('\n')) sb.append('\n')
                sb.append("```")
            }
        }

        appendList(sb, "Mentioned Files", options.mentionedFiles.map { displayPath(project, it) })
        // 长期记忆放在最后：它是「本轮随请求带上的背景知识」，与前面的现场快照分开展示。
        appendList(sb, "Long-term Memory", memory)

        sb.append('\n').append(CLOSE)
        return sb.toString()
    }

    /**
     * 采集编辑器现场。调用方需处于 EDT 或已持有读锁；
     * 这里是纯内存/Psi 访问，不启动外部进程，可以安全地在点击发送时同步调用。
     */
    fun captureEditor(project: Project?, options: Options = Options()): EditorSnapshot? {
        project ?: return null
        return try {
            ApplicationManager.getApplication().runReadAction<EditorSnapshot?> {
                val fileEditorManager = FileEditorManager.getInstance(project)
                val editor = selectedEditor(fileEditorManager)
                val psiFile = editor?.let { PsiDocumentManager.getInstance(project).getPsiFile(it.document) }
                val activePath = psiFile?.virtualFile?.path
                val language = psiFile?.language?.displayName.orEmpty()

                // 采集打开的标签页（已停用，随 Open Tabs 字段一起注释）：
                // val openTabs = fileEditorManager.openFiles
                //     // jar/远程等非本地文件（JDK 源码、库源码）不参与，避免无意义路径。
                //     .filter { it.isInLocalFileSystem }
                //     .map { it.path }
                //     .filter { it != activePath }
                //     .map { displayPath(project, it) }
                //     .distinct()
                //     .take(options.maxOpenTabs.coerceAtLeast(0))

                EditorSnapshot(
                    activeFile = activePath?.let { displayPath(project, it) },
                    activeAbsolutePath = activePath,
                    cursorLine = editor?.caretModel?.logicalPosition?.line?.plus(1),
                    diagnostics = editor?.let { diagnosticsOf(project, it, options.maxDiagnostics) }.orEmpty(),
                    selections = listOfNotNull(editor?.let { selectionOf(it, language, options.maxSelectedChars) }),
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * 采集 git 现场：后台线程执行 `git status --porcelain --branch`，
     * 一次拿到分支、变更数与未提交文件；EDT 上不启动外部进程，退回只读 .git/HEAD。
     */
    fun captureGit(cwd: String?): GitSnapshot? {
        cwd ?: return null
        if (!ApplicationManager.getApplication().isDispatchThread) {
            runGitStatus(cwd)?.let { return it }
        }
        val branch = readGitHead(cwd) ?: return null
        return GitSnapshot(branch, null)
    }

    // -----------------------------------------------------------------------
    // 渲染辅助：只有有值时才拼这一行
    // -----------------------------------------------------------------------

    private fun appendField(sb: StringBuilder, label: String, value: String?) {
        if (value.isNullOrBlank()) return
        sb.append("\n- ").append(label).append(": ").append(value)
    }

    /**
     * 诊断的可信度说明：只对「无法解析符号」类报错给出。
     *
     * 这类报错有两种截然不同的根因（真缺依赖 / 项目模型没同步），未经验证前不能当事实用；
     * 语法、类型不匹配这类诊断与项目模型无关，不需要额外说明，否则成了每轮都有的噪声。
     */
    private fun unresolvedCaveat(diagnostics: List<String>): String? {
        if (!hasUnresolved(diagnostics)) return null
        return "「无法解析 / Cannot resolve」多数是 IDE 项目模型未同步时的残余报错，不等于代码有错；" +
            "先用 project_dependencies 分辨，未确认前不要改代码，也不要改 .iml"
    }

    private fun hasUnresolved(diagnostics: List<String>): Boolean =
        diagnostics.any { line -> UNRESOLVED_MARKERS.any { line.contains(it, true) } }

    /**
     * 「找不到符号」类报错的首步策略。
     *
     * 实测这类问题里模型会先读 .iml、`ls ~/.m2`、grep jar 路径反复拼证据（同一件事验了七遍，
     * 十几轮里只有前两轮在推进）。而 `project_dependencies` 一次调用就能分开两种根因，
     * 所以把判断顺序写进现场快照，第一步就不用猜。
     */
    private fun unresolvedStrategy(diagnostics: List<String>): String? {
        if (!hasUnresolved(diagnostics)) return null
        return "当前文件有「无法解析符号」类报错。先调 project_dependencies 查这个包/库是否在模块 classpath 里：" +
            "在 → 是代码问题，直接看引用处怎么改；不在 → 是项目模型没同步，" +
            "请用户在 Maven/Gradle 面板点 Reload；不要读 .iml、也不要去 ~/.m2 找 jar 拼证据。" +
            "若 classpath 整体为空（IDE 没导入任何依赖），它就是根因：给结论 + 让用户 Reload 即可收尾；" +
            "不要再用「编译能过 / 测试能过」来反证代码没问题——编译走的是构建工具，与 IDE 索引是两套。"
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

    private fun gitLine(git: GitSnapshot?, cwd: String?): String? {
        // 不是 git 仓库时显式说明，避免模型误以为只是字段被省略。
        val branch = git?.branch
            ?: return if (cwd != null && File(cwd).isDirectory) "(no git repository)" else null
        val changed = git.changedFiles ?: return branch
        if (changed <= 0) return branch
        return "$branch ($changed modified file${if (changed == 1) "" else "s"})"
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
    private fun runGitStatus(cwd: String): GitSnapshot? = try {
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
                GitSnapshot(branch, entries.size, entries.mapNotNull(::dirtyPathOf).take(MAX_DIRTY_FILES))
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

        // 根目录没有标准构建文件时，显式给出子模块构建系统或 IDEA 模块，
        // 避免模型按最常见的 pom.xml / build.gradle 盲猜。
        val modules = childBuildSystems(base)
        if (modules.isNotEmpty()) {
            return "根目录无构建文件；子模块 " + modules.joinToString(", ") { "${it.first} (${it.second})" }
        }
        return if (hasIdeaModule(base)) "IntelliJ IDEA 模块 (.iml)" else null
    }

    /** 一级子目录里的构建系统，跳过构建产物目录，避免把 target/build 下的文件当模块线索。 */
    private fun childBuildSystems(base: File, limit: Int = 5): List<Pair<String, String>> =
        base.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") && it.name !in BUILD_SCAN_SKIP }
            ?.mapNotNull { dir -> detectBuildSystem(dir)?.let { dir.name to it } }
            ?.sortedBy { it.first }
            ?.take(limit)
            .orEmpty()

    private fun hasIdeaModule(base: File): Boolean =
        base.listFiles()?.any { it.isFile && it.extension.equals("iml", ignoreCase = true) } == true

    private fun detectBuildSystem(dir: File): String? = when {
        File(dir, "pom.xml").isFile -> "Maven"
        File(dir, "build.gradle.kts").isFile || File(dir, "build.gradle").isFile -> "Gradle"
        File(dir, "pyproject.toml").isFile || File(dir, "poetry.lock").isFile -> "Poetry"
        File(dir, "requirements.txt").isFile || File(dir, "setup.py").isFile -> "pip"
        File(dir, "package.json").isFile -> "npm"
        else -> null
    }

    /** 工程内路径转相对 cwd；cwd 之外的本地文件保留绝对路径，避免模型拼错。 */
    internal fun displayPath(project: Project?, path: String): String {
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
    // 编辑器快照细节
    // -----------------------------------------------------------------------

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
