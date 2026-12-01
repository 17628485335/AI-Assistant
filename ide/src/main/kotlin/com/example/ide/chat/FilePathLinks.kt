package com.example.ide.chat

import com.intellij.ide.BrowserUtil
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.runReadAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.IndexNotReadyException
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.search.FilenameIndex
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.PsiShortNamesCache
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * 把正文里的「文件引用」和「符号引用」渲染成可点击的 chip，并接上 IDE 跳转。
 *
 * - 文件：`ide/src/…/ProjectRules.kt:14`、`ProjectRules.kt`（可带行号）
 * - 符号：`ConversationContextBuilder.withTurnContext`（类名.成员名）
 *
 * 为什么要在交给 Markdown 渲染器之前改写文本：Jewel 只能给行内代码上样式，
 * 不能给某段文字挂「点击打开」的语义；而 Markdown 链接可以（`[文字](目的地)`）。
 * 于是把 `Foo.kt:14` 改写成 `[Foo.kt:14](praxis-file://open?ref=…)`：
 * 外观由链接样式（强调色 + 12% 强调色底 + Medium，见 ChatComposePanel 的
 * `referenceChipStyle`）画出来，点击由 `onUrlClick` 交回 [open] 处理——
 * 自家 scheme 在 IDE 里打开，`http(s)` 才交给浏览器。
 *
 * 链接文字刻意**不**包反引号：行内代码自带等宽字和深底色，一旦和链接叠在一起，
 * 深底色会把链接的 chip 底色盖掉，看起来就是个普通代码块（下划线没了但也不像文件块）。
 * 纯文本作为链接内容，才能保证外观完全由链接样式决定，和输入框里的文件块一致。
 *
 * 改写只在最终回复的正文上做，且刻意保守：只认白名单里的源码/配置扩展名与
 * 「大写开头类名 + 小写开头成员」的形状；``` 围栏里的代码、已有的 Markdown 链接一律不动。
 */
internal object FilePathLinks {

    /** 自定义 URL scheme：只在本文件内解析，避免和外部链接混在一起。 */
    const val FILE_SCHEME = "praxis-file"
    const val SYMBOL_SCHEME = "praxis-symbol"

    private const val FILE_OPEN_PREFIX = "$FILE_SCHEME://open?ref="
    private const val SYMBOL_OPEN_PREFIX = "$SYMBOL_SCHEME://open?ref="

    /**
     * 认作家文件的扩展名。
     *
     * 不按「任意 xx.yy」匹配：正文里 `1.5`、`Dispatchers.IO`、`e.g.` 都会命中，
     * 把普通文本变成一堆假的文件 chip，比漏认几个更糟。
     */
    private val EXTENSIONS = setOf(
        "kt", "kts", "java", "xml", "json", "yaml", "yml", "toml", "gradle", "properties",
        "md", "txt", "html", "css", "scss", "js", "mjs", "jsx", "ts", "tsx", "vue",
        "py", "rb", "php", "go", "rs", "swift", "m", "h", "c", "cc", "cpp", "hpp", "cs",
        "sh", "zsh", "bat", "cmd", "ps1", "sql", "proto", "ini", "conf", "cfg", "log", "env",
    )

    /**
     * 一条可点击引用：先按文件形状匹配，不中再按符号形状匹配。
     *
     * 两端的断言保证它落在「词边界」上：既不会从 URL 中间（`host.com/a.kt`）开始匹配，
     * 也不会把 `Foo.kt.bak` 截成 `Foo.kt`；符号后面紧跟 `(`、`.`、`/` 时不认，
     * 避免把 `foo.Bar.baz` 这类链式调用截成半截。
     */
    private val REFERENCE = Regex(
        """
        (?<![\w@${'$'}./:\-])
        (?:
            (?:\.{0,2}/)?(?:[\w@${'$'}.\-]+/)*[\w@${'$'}.\-]+\.[A-Za-z][A-Za-z0-9]{0,7}(?::\d{1,6})?
          | [A-Z][A-Za-z0-9_${'$'}]*\.[a-z][A-Za-z0-9_${'$'}]*
        )
        (?![\w/(.])
        """.trimIndent(),
        RegexOption.COMMENTS,
    )

    /** 符号形状：大写开头（类/对象）+ 小写开头（成员）。 */
    private val SYMBOL_SHAPE = Regex("""[A-Z][A-Za-z0-9_${'$'}]*\.[a-z][A-Za-z0-9_${'$'}]*""")

    /** 已存在的 Markdown 链接：文字里可能也写着路径，再包一层会变成嵌套链接。 */
    private val EXISTING_LINK = Regex("""\[[^\]\n]{0,300}]\([^)\n]{0,500}\)""")

    /** 占位符：`\u0000序号\u0000`，不含点号，不会被 [REFERENCE] 再次命中。 */
    private val SHIELD = Regex("\u0000(\\d+)\u0000")

    /** 改写正文；任何异常都退回原文，宁可少几个可点的 chip，也不能把回复渲染坏。 */
    fun reduce(text: String): String {
        if ('.' !in text) return text
        return try {
            transform(text)
        } catch (_: Exception) {
            text
        }
    }

    /** 链接要显示的文本：自家 scheme 才有值，其余交给调用方按普通链接处理。 */
    fun labelOf(url: String): String? = when {
        url.startsWith(FILE_OPEN_PREFIX) -> decode(url, FILE_OPEN_PREFIX)
        url.startsWith(SYMBOL_OPEN_PREFIX) -> decode(url, SYMBOL_OPEN_PREFIX)
        else -> null
    }

    /** 行号后缀：`:12` / `:12-30`，短名化时要原样接回去。 */
    private val LINE_SUFFIX = Regex(""":\d{1,6}(?:-\d{1,6})?$""")

    /**
     * 工具回显的前缀：`位置：demo-api/pom.xml:42`。
     *
     * 模型很容易把整行当作引用抄进反引号，前缀本身不是路径的一部分，剥掉后 chip 仍然可用。
     */
    private val POSITION_PREFIX = Regex("""^(?:位置|position)\s*[:：]\s*""", RegexOption.IGNORE_CASE)

    /** 全角标点：出现在「路径」里只能说明这仍是一句话，宁可不成 chip 也不要点出一条死链。 */
    private const val WIDE_PUNCTUATION = "：；，。、（）【】「」《》“”‘’"

    /**
     * 正文里引用到底写什么：只留文件名（带行号），完整路径藏在链接目的地里。
     *
     * 长路径会把一行 chip 撑到换行（`…/demo/controller/ChatController.java:108`），
     * 只写 `ChatController.java:108` 既够辨识又不会挤占正文宽度；
     * 要完整路径时点一下就跳到对应文件。
     */
    fun displayOf(reference: String): String {
        val suffix = LINE_SUFFIX.find(reference)?.value.orEmpty()
        val path = if (suffix.isEmpty()) reference else reference.dropLast(suffix.length)
        return path.substringAfterLast('/').substringAfterLast('\\') + suffix
    }

    /** 输入框文件块的行范围后缀：`#L12` / `#L12-L30`（与 `ChatComposePanel` 的引用块同源）。 */
    private val MENTION_RANGE = Regex("""#L(\d{1,6})(?:-L\d{1,6})?$""")

    /**
     * 已发送提问气泡里的 `@引用` 转成可点击目的地。
     *
     * 气泡里的写法是 `@A.kt#L12-L30`：`@` 只是输入框的标记，`#L…` 是行范围，
     * 两者都不是路径的一部分。[path] 是发送时快照下来的真实路径，
     * 有它就能精确打开同名文件；历史会话没有该快照，退回按文件名在索引里找。
     *
     * @return null 表示这不是一个认得出的文件引用（气泡里保持纯样式，不生成链接）。
     */
    fun mentionUrl(raw: String, path: String? = null): String? {
        val reference = raw.removePrefix("@").trim()
        val range = MENTION_RANGE.find(reference)
        val name = if (range == null) reference else reference.removeRange(range.range)
        val line = range?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val target = path?.takeIf { it.isNotBlank() } ?: name
        return chipLink(if (line > 0) "$target:$line" else target)
    }

    /**
     * 点击处理：认识的引用就在 IDE 里跳转，`http(s)` 交给浏览器。
     *
     * 解析（含索引查询）在后台线程跑，拿到结果再回 EDT 开编辑器：
     * 点击回调本身在 EDT 上，直接查索引会被平台判成慢操作。
     *
     * @return true 表示已处理；false 表示这不是本文件的链接（调用方无需再做什么）。
     */
    fun open(project: Project, url: String): Boolean {
        if (url.startsWith("http://") || url.startsWith("https://")) {
            BrowserUtil.browse(url)
            return true
        }
        val reference = labelOf(url) ?: return false
        if (DumbService.getInstance(project).isDumb) {
            notify(project, "索引还没建好，暂时无法跳转，请稍后重试。")
            return true
        }
        val symbol = url.startsWith(SYMBOL_OPEN_PREFIX)
        // 解析要查索引：FilenameIndex 首次查询会顺手建索引，在 EDT 上做会踩
        // SlowOperations 的 SEVERE，工程大时点一下卡半天。放后台线程，回 EDT 再开编辑器。
        ApplicationManager.getApplication().executeOnPooledThread {
            val outcome = runCatching {
                if (symbol) resolveSymbol(project, reference) else resolveFile(project, reference)
            }
            val target = outcome.getOrNull()
            val notReady = outcome.exceptionOrNull() is IndexNotReadyException
            ApplicationManager.getApplication().invokeLater {
                if (project.isDisposed) return@invokeLater
                when {
                    target != null -> {
                        // 3 参构造是「偏移量」；4 参是「行 + 列」，混用会跳到文件首行。
                        FileEditorManager.getInstance(project).openEditor(
                            OpenFileDescriptor(project, target.first, target.second),
                            true,
                        )
                    }
                    notReady -> notify(project, "索引还没建好，暂时无法跳转，请稍后重试。")
                    else -> notify(project, "没有找到 `$reference`，它可能不在当前工程里。")
                }
            }
        }
        return true
    }

    /** 解析文件式 `路径[:行号]`；不像文件时返回 null。 */
    fun parse(reference: String): Pair<String, Int>? {
        // 先剥工具回显的「位置：」前缀：抄错前缀不该变成一条解析不出来的死链。
        val trimmed = POSITION_PREFIX.replace(reference.trim(), "").trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
        if (trimmed.any { it in WIDE_PUNCTUATION }) return null
        val colon = trimmed.lastIndexOf(':')
        val hasLine = colon > 0 &&
            trimmed.length > colon + 1 &&
            trimmed.substring(colon + 1).all { it.isDigit() }
        val path = if (hasLine) trimmed.substring(0, colon) else trimmed
        val line = if (hasLine) trimmed.substring(colon + 1).toIntOrNull() ?: 0 else 0

        val name = path.substringAfterLast('/').substringAfterLast('\\')
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return null
        val extension = name.substring(dot + 1).lowercase()
        if (extension.all { it.isDigit() } || extension !in EXTENSIONS) return null
        return path to line
    }

    private fun transform(text: String): String {
        // 已有链接整体搬走，只在最后还原：它们的文字/目的地都不该被再次改写。
        val shielded = mutableListOf<String>()
        val masked = EXISTING_LINK.replace(text) { match ->
            shielded += match.value
            "\u0000${shielded.lastIndex}\u0000"
        }
        var inFence = false
        val reduced = masked.split('\n').joinToString("\n") { line ->
            if (line.trimStart().startsWith("```")) {
                inFence = !inFence
                line
            } else if (inFence) {
                line
            } else {
                reduceLine(line)
            }
        }
        return SHIELD.replace(reduced) { shielded[it.groupValues[1].toInt()] }
    }

    /** 逐段扫描一行：反引号里的代码按整段判断，其余文字交给 [chipify] 批量替换。 */
    private fun reduceLine(line: String): String {
        if (line.isEmpty()) return line
        val out = StringBuilder(line.length + 32)
        var index = 0
        while (index < line.length) {
            if (line[index] != '`') {
                val next = line.indexOf('`', index).let { if (it < 0) line.length else it }
                out.append(chipify(line.substring(index, next)))
                index = next
                continue
            }
            var ticks = 0
            while (index + ticks < line.length && line[index + ticks] == '`') ticks++
            val fence = "`".repeat(ticks)
            val close = line.indexOf(fence, index + ticks)
            if (close < 0) {
                // 未闭合的行内代码：原样留下，不做猜测。
                out.append(line, index, line.length)
                break
            }
            val content = line.substring(index + ticks, close)
            val link = chipLink(content.trim())
            if (ticks == 1 && link != null) {
                // 整段行内代码改写成纯文本链接：外观交给链接样式（文件 chip），
                // 点击才交给 [open] 跳转；内容不留反引号，避免行内代码的深底盖住 chip。
                // 文字只写文件名，完整路径已编进链接目的地。
                out.append('[').append(displayOf(content.trim())).append("](").append(link).append(')')
            } else {
                out.append(line, index, close + ticks)
            }
            index = close + ticks
        }
        return out.toString()
    }

    /** 普通文字里的引用：统一改写成「文件名 + 链接」，外观才是 chip 而不是裸路径。 */
    private fun chipify(text: String): String =
        REFERENCE.replace(text) { match ->
            val reference = match.value
            val url = chipLink(reference) ?: return@replace reference
            "[${displayOf(reference)}]($url)"
        }

    private fun chipLink(reference: String): String? {
        parse(reference)?.let { (path, line) ->
            val target = if (line > 0) "$path:$line" else path
            return FILE_OPEN_PREFIX + URLEncoder.encode(target, Charsets.UTF_8.name())
        }
        if (!SYMBOL_SHAPE.matches(reference)) return null
        return SYMBOL_OPEN_PREFIX + URLEncoder.encode(reference, Charsets.UTF_8.name())
    }

    private fun decode(url: String, prefix: String): String? = runCatching {
        URLDecoder.decode(url.removePrefix(prefix), Charsets.UTF_8.name())
    }.getOrNull()

    /**
     * 把文件引用落到具体文件与光标偏移上。
     *
     * 路径写法不统一（项目相对、绝对、带 `./`、甚至多了项目名前缀），所以按几组候选逐个试；
     * 都不中时退回「按文件名在工程里找」——模型偶尔只写 `ProjectRules.kt`，
     * 这种情况直接判失败会让 chip 看起来像坏的。
     */
    private fun resolveFile(project: Project, reference: String): Pair<VirtualFile, Int>? {
        val (pathText, line) = parse(reference) ?: return null
        val normalized = pathText.replace('\\', '/').removePrefix("./")
        val base = project.basePath
        val candidates = buildList {
            if (File(normalized).isAbsolute) add(File(normalized))
            if (base != null) {
                add(File(base, normalized))
                // 「项目名/…」这种写法：把第一段当项目名剥掉再试一次。
                val projectName = File(base).name
                if (normalized.startsWith("$projectName/")) {
                    add(File(base, normalized.removePrefix("$projectName/")))
                }
            }
        }
        val local = LocalFileSystem.getInstance()
        val file = candidates.firstOrNull { it.isFile }
        return runReadAction {
            val virtualFile = file?.let { runCatching { local.refreshAndFindFileByNioFile(it.toPath()) }.getOrNull() }
                ?: findByName(project, normalized)
                ?: return@runReadAction null
            val document = FileDocumentManager.getInstance().getDocument(virtualFile)
            val offset = if (document == null || line <= 0 || document.lineCount == 0) {
                0
            } else {
                document.getLineStartOffset((line - 1).coerceIn(0, document.lineCount - 1))
            }
            virtualFile to offset
        }
    }

    private fun findByName(project: Project, path: String): VirtualFile? {
        val name = path.substringAfterLast('/')
        if (name.isBlank()) return null
        return runCatching {
            // 新版索引返回 PsiFile；取虚拟文件即可，不在这里解析内容。
            FilenameIndex.getFilesByName(project, name, GlobalSearchScope.projectScope(project))
                .asSequence()
                .mapNotNull { it.virtualFile }
                .firstOrNull()
        }.getOrNull()
    }

    /**
     * 把 `类名.成员名` 落到声明处。
     *
     * 类名既可能是全限定名也可能是短名，所以先按短名查索引再按包名过滤；
     * 成员用 `findMethodsByName(…, true)` 连带父类，找不到再试字段。
     * 全程在读动作里完成，拿到偏移后由调用方在 EDT 上开编辑器。
     */
    private fun resolveSymbol(project: Project, reference: String): Pair<VirtualFile, Int>? {
        val dot = reference.lastIndexOf('.')
        if (dot <= 0 || dot == reference.length - 1) return null
        val className = reference.substring(0, dot)
        val memberName = reference.substring(dot + 1)
        val shortName = className.substringAfterLast('.')
        val scope = GlobalSearchScope.projectScope(project)
        return runCatching {
            runReadAction {
                val cache = PsiShortNamesCache.getInstance(project)
                val candidates = cache.getClassesByName(shortName, scope).toList()
                val owner = candidates.firstOrNull { it.qualifiedName == className } ?: candidates.firstOrNull()
                val member = owner?.let { psi ->
                    psi.findMethodsByName(memberName, true).firstOrNull()
                        ?: psi.findFieldByName(memberName, true)
                }
                val element = (member ?: owner)?.navigationElement ?: return@runReadAction fallbackByText(
                    project,
                    shortName,
                    memberName,
                )
                val file = element.containingFile?.virtualFile
                    ?: return@runReadAction fallbackByText(project, shortName, memberName)
                file to element.textOffset
            }
        }.getOrNull()
    }

    /**
     * 索引里找不到类时的兼容路径：按 `<类名>.kt` 定位文件，再按 `fun/val/var 成员名` 找行首。
     *
     * Kotlin 的顶层与对象成员不一定进 Java 短名索引；宁可退化成文本定位，
     * 也不要让 chip 看起来是坏的。
     */
    private fun fallbackByText(project: Project, className: String, memberName: String): Pair<VirtualFile, Int>? {
        val file = findByName(project, "$className.kt") ?: return null
        val document = FileDocumentManager.getInstance().getDocument(file) ?: return null
        val match = Regex("""\b(?:fun|val|var)\s+$memberName\b""").find(document.text) ?: return null
        return file to match.range.first
    }

    private fun notify(project: Project, message: String) {
        ApplicationManager.getApplication().invokeLater {
            NotificationGroupManager.getInstance()
                .getNotificationGroup("Praxis")
                .createNotification(message, NotificationType.INFORMATION)
                .notify(project)
        }
    }
}
