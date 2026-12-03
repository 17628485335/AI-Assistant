package com.example.ide.tools

import com.example.core.tool.ToolFailure
import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.example.core.tool.ToolParams
import com.intellij.openapi.project.Project
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

@ToolMeta(
    name = "run_command",
    description = "在执行目录中运行单个本地命令（直接以 argv 执行，不经过 shell）。" +
        "不支持 &&、||、管道、重定向与通配符展开：需要多条命令时请拆成多次调用。" +
        "explorer 子代理里纯只读管道（如 `find ... | wc -l`）会被包装执行，其他模式仍不支持。" +
        "退出码非 0 视为失败（grep/test 这类「无匹配即 1」的命令请传 allow_nonzero=true）。" +
        "不支持也不应读取二进制（class/jar/图片）；看 jar 里的类与方法请用 library_api。" +
        "用于构建、测试、lint 等；mvn / gradle / npm 不在 PATH 时{为自动定位 wrapper 或 tools/**/bin}；" +
            "常驻服务请用 start_process 配合 read_log。" +
        "构建/测试类命令只返回结论摘要（省略编译与启动过程）；" +
        "输出过大时只保留开头与结尾，请缩小命令范围而不是原样重跑。" +
        "带 -q/--quiet/--silent 的命令不会输出任何内容，需要看结果时不要加它。",
    icon = ToolIcons.RUN_COMMAND,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "command", description = "命令及参数，如 ./gradlew test", required = true),
        ToolParam(name = "timeout_ms", type = ToolParamType.INTEGER, description = "超时毫秒数，默认 60000"),
        ToolParam(
            name = "allow_nonzero",
            type = ToolParamType.BOOLEAN,
            description = "为 true 时退出码非 0 也算成功；grep / test 这类「没有匹配就返回 1」的命令建议开启",
        ),
    ],
)
class RunCommandTool(private val project: Project) {
    fun handle(args: Map<String, Any?>): String {
        val cwd = args[ToolParams.CWD] as? String
        val command = args["command"] as? String ?: throw IllegalArgumentException("缺少 command 参数")
        // 先拦 shell 语法与危险命令（两个命令工具共用同一套规则）。
        CommandGuards.shellSyntaxError(command)?.let { throw ToolFailure(it) }
        val tokens = CommandGuards.tokenize(command)
        if (tokens.isEmpty()) throw IllegalArgumentException("command 不能为空")
        // javap 会把全部成员甚至字节码一次性刷进上下文，是 token 爆炸的主要来源；
        // 引导到专门的 library_api（列类名 / 输出公开签名）。
        if (tokens.first().substringAfterLast('/').startsWith("javap")) {
            throw ToolFailure("不要用 run_command 运行 javap。\n$LIBRARY_API_HINT")
        }
        // 把 class/jar 原样吐出来（unzip -p xxx.class、xxd/od/strings 指向 jar）同理：
        // 输出是乱码，模型读不懂，只会用同一命令反复重试。
        binaryDumpHint(tokens)?.let { throw ToolFailure(it) }
        // 与守卫判据同一口径：绝对路径（/usr/bin/sudo）也不能绕过硬禁名单。
        val program = tokens.first().substringAfterLast('/').lowercase()
        if (program in CommandGuards.BLOCKED_COMMANDS) {
            throw ToolFailure("出于安全原因禁止执行: $program")
        }

        val dir = ToolPaths.resolveDirectory(project, cwd, ".")
        val timeoutMs = (args["timeout_ms"] as? Number)?.toLong()?.coerceIn(1_000, 600_000) ?: 60_000
        val allowNonZero = args["allow_nonzero"] as? Boolean ?: false

        // 裸写 mvn / gradle 是最常见的失败源：沙箱 IDE 的 PATH 往往没有它们，
        // 得到的是 exit=2 "command not found"，模型却当成构建失败去改代码。
        // 与 run_tests 共用同一套定位顺序，找不到时给明确提示而不是让它盲试。
        val argv = BuildCommands.rewrite(dir, tokens)

        // 启动时间要在进程起来之前记：产物是「这次命令写出来的」，与旧文件靠 mtime 区分。
        val startedAt = System.currentTimeMillis()
        val result = try {
            ProcessRunner.run(dir, argv, timeoutMs, maxOutputChars = RAW_OUTPUT_LIMIT)
        } catch (e: IOException) {
            // 进程压根没起来：把真因翻译成人话（见 [startupFailure]）。
            throw ToolFailure(startupFailure(tokens, e))
        }
        // 二进制输出（cat 了一个 .class、脚本打印了图片）：内容对模型不可读，
        // 发出去只会占满上下文并被当成「没有进展」，所以直接丢弃并指路。
        if (isBinary(result.output)) {
            throw ToolFailure(
                "命令输出是二进制内容（${result.output.length} 字符，exit=${result.exitCode}），已丢弃。\n" +
                    LIBRARY_API_HINT,
            )
        }
        // 三层过滤，顺序不能换：
        // 1. 构建日志只留结论（编译/启动过程对模型是纯噪音，且每轮都重新计费）；
        // 2. Maven 会把同一批编译错误在 compiler plugin 与 reactor 摘要里各打一遍，折叠重复行；
        // 3. 仍然过长时按长度裁剪，头尾各留一段。
        val body = clipOutput(dedupeErrorLines(BuildLog.condense(result.output, result.exitCode)))
        // 失败必须显式上报（ok=false）：否则 agent 侧「命令一直失败」和「命令成功」看起来一样，
        // 终止判断拿不到任何异常信号，只能靠模型自觉停下。
        if (result.timedOut) throw ToolFailure("命令超时（${timeoutMs}ms）\n$body")
        // 成功时 exit=0 没有信息量（ok 已经表达了成功），失败才需要退出码。
        // 但空输出必须显式说一句：返回空串时模型看不到任何反馈，
        // 会以为命令没执行，于是用相同参数反复重试。
        val content = when {
            result.exitCode != 0 -> "exitCode=${result.exitCode}\n$body"
            body.isNotBlank() -> body
            else -> emptyOutputMessage(tokens)
        }
        if (result.exitCode != 0 && !allowNonZero) throw ToolFailure(content)
        // 构建成功时把产物清单一并给出：「产物在哪、有几个、各多大」本该由这次命令回答，
        // 否则模型要再花 2~4 轮去列目录、再查包里有什么（见 [BuildArtifacts]）。
        return content + BuildArtifacts.summary(dir, argv, startedAt)
    }

    /**
     * 「程序起不来」的说明。
     *
     * 最常见的两种：程序不在 PATH 里（沙箱里的 `mvn` 往往没有，该用项目自带的 ./mvnw），
     * 以及**路径含空格**——`run_command` 以 argv 执行，`/Applications/IntelliJ IDEA.app/...`
     * 会被拆成两段，剩下的报错只有 `Cannot run program "/Applications/IntelliJ"`，
     * 模型看不出真因（实测靠猜、最后自己加上引号才成功）。
     */
    private fun startupFailure(tokens: List<String>, cause: IOException): String = buildString {
        append("无法启动命令（${cause.javaClass.simpleName}: ${cause.message}）")
        val spaced = (2..minOf(SPACED_PATH_MAX_TOKENS, tokens.size)).firstNotNullOfOrNull { count ->
            val joined = tokens.take(count).joinToString(" ")
            runCatching { Path.of(joined).takeIf { Files.isRegularFile(it) } }.getOrNull()
        }
        if (spaced != null) {
            append("\n看起来是路径里有空格：`${spaced}` 被拆分成了多个参数。")
            append("把整个路径用双引号包起来再试（如 \"/Applications/xxx yyy/bin/tool\" --version）。")
        } else {
            append("\n检查命令名是否拼错、是否在 PATH 里（构建工具优先用项目自带的 ./mvnw、./gradlew），")
            append("或用 cwd 指定工作目录后只写相对命令。")
        }
    }

    /**
     * 「成功但一个字也没有」的解释。
     *
     * `mvn -q compile` 这类命令按设计就是静默的：只说「无输出」模型拿不到任何信息。
     * 但也不能让它去「去掉 -q 重跑」——exit=0 已经说明通过，重跑一遍仍然是静默成功，
     * 只是白花一层往返（实测就是这么连着空转的）。这里把「静默即成功」说死，
     * 只留一条真要细节时的收敛路径。
     */
    private fun emptyOutputMessage(tokens: List<String>): String = buildString {
        append("命令执行成功（exit=0，无输出）。")
        quietFlagOf(tokens)?.let { flag ->
            append("\n输出被 $flag 关掉了：exit=0 已经说明这一步通过，不要为了「看看输出」再用相近参数重跑。")
            append("\n确实需要过程细节时，改成范围更小的命令（如只跑单个测试类）并去掉 $flag。")
        }
        outsidePathHint(tokens)?.let { append('\n').append(it) }
    }

    /**
     * 命令里主动关掉输出的开关；没有则返回 null。
     *
     * 不收录 `-s`：它在 Gradle 里是 `--stacktrace`、在 Maven 里是 `--settings`，
     * 随便推断会把「真的没输出」误报成「你把输出关了」。
     */
    private fun quietFlagOf(tokens: List<String>): String? = tokens.firstOrNull {
        it == "-q" || it == "--quiet" || it == "--silent"
    }

    /**
     * 参数里出现项目外路径时的提醒。
     *
     * run_command 能往任何地方写（`-DoutputFile=/tmp/deps.txt`），但 read_file 只认项目内文件：
     * 模型下一步读它必然失败，只能再用 cat 补一遍。结论要写进这次结果里，而不是留给下一次调用去撞墙。
     */
    private fun outsidePathHint(tokens: List<String>): String? {
        val root = ToolPaths.root(project)
        val outside = tokens
            // 第一个 token 是命令本身（`/usr/local/bin/mvn` 很常见）：它不在项目内是正常的，
            // 报出来只会让模型去改一个不存在的错误。
            .drop(1)
            .flatMap { token -> token.split('=') }
            .map { it.trim() }
            .filter { it.startsWith("/") || it.startsWith("~/") }
            .map { if (it.startsWith("~/")) System.getProperty("user.home") + it.drop(1) else it }
            .filterNot { runCatching { Path.of(it).normalize().startsWith(root) }.getOrDefault(false) }
            .distinct()
            .take(3)
        if (outside.isEmpty()) return null
        return "参数里的 ${outside.joinToString("、")} 在项目之外：read_file 读不到它，" +
            "要查看内容请用 run_command 执行 cat，或把输出写到项目内。"
    }

    /**
     * 折叠完全相同的诊断行，并丢掉构建工具的下载/进度行。
     *
     * Maven/Gradle 常把同一批诊断打印两次（插件一次、汇总摘要一次），
     * 还会刷几十行 `Downloading from ...`：前者是双倍 token，后者对定位问题零价值。
     * 短输出直接跳过，避免误伤 diff、代码片段这类合法重复。
     */
    private fun dedupeErrorLines(text: String): String {
        if (text.length < MIN_DEDUPE_CHARS) return text
        val seen = HashSet<String>()
        var removed = 0
        var progress = 0
        val kept = StringBuilder(text.length)
        text.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (PROGRESS_PREFIXES.any { trimmed.startsWith(it) }) {
                progress++
                return@forEach
            }
            val isDiagnostic = trimmed.length > 24 && (
                trimmed.startsWith("[ERROR]") ||
                    trimmed.startsWith("[WARNING]") ||
                    trimmed.startsWith("ERROR") ||
                    trimmed.startsWith("WARNING") ||
                    trimmed.startsWith("error:") ||
                    trimmed.startsWith("warning:") ||
                    trimmed.contains(" error: ")
                )
            if (isDiagnostic && !seen.add(trimmed)) {
                removed++
            } else {
                kept.append(line).append('\n')
            }
        }
        if (removed == 0 && progress == 0) return text
        val note = buildString {
            if (removed > 0) append("[已折叠 $removed 行重复诊断]")
            if (progress > 0) {
                if (removed > 0) append(' ')
                append("[已省略 $progress 行下载/进度输出]")
            }
        }
        return kept.toString().trimEnd() + "\n" + note
    }

    /**
     * 输出过大时保留头尾，并明确告知模型「已截断、不要原样重试」。
     *
     * javap -c、构建日志这类命令一次能刷几十万字符：只截头部会让模型看不到结论，
     * 于是反复执行同一条命令——这是工具调用死循环最常见的起点。
     */
    private fun clipOutput(text: String): String {
        if (text.length <= OUTPUT_CLIP_CHARS) return text
        val headSize = OUTPUT_CLIP_CHARS * 4 / 5
        val tailSize = OUTPUT_CLIP_CHARS - headSize
        val omitted = text.length - headSize - tailSize
        return buildString {
            append("【已截断】原始 ${text.length} 字符，保留前 $headSize + 末尾 $tailSize（省略 $omitted）。")
            append("缩小范围后重跑，不要用相同参数重复执行。\n")
            append(text.take(headSize))
            append("\n...[中间省略 $omitted 字符]...\n")
            append(text.takeLast(tailSize))
        }
    }

    /**
     * 会吐出二进制或整包清单的命令：unzip -p 某个 .class、xxd/od/strings/cat 指向 class/jar，
     * 以及 `jar tf` / `unzip -l` 列整包条目。
     *
     * 两类目标要分开指路：内容不可读（class 字节码）该用 library_api；
     * 清单太长（条目几千行，截断后不可用）该用 archive_inspect——它按目录聚合、
     * 能按 glob 收窄，一次调用就能回答「产物里到底有什么」。
     * 此前一律指向 library_api，实测模型想确认打包产物时会连开六七轮换命令重试。
     */
    private fun binaryDumpHint(tokens: List<String>): String? {
        val name = tokens.first().substringAfterLast('/').lowercase()
        val targets = tokens.drop(1).filter { !it.startsWith("-") }
        val classTarget = targets.any { it.endsWith(".class") }
        val archiveTarget = targets.any { it.endsWith(".jar") || it.endsWith(".zip") || it.endsWith(".war") }
        if (!classTarget && !archiveTarget) return null
        val listing = when (name) {
            // unzip -l 列整包条目；不列清单时（-p 取内容）走下面的反编译分支。
            "unzip" -> archiveTarget && tokens.any { it == "-l" }
            // jar tf / jar t 列条目；x / xf 是把内容解出来，与直接读二进制同类。
            "jar" -> targets.firstOrNull() in setOf("t", "tf", "tv")
            else -> false
        }
        if (listing) return "不要用 $name 列整包条目：几千行清单被截断后无法定位。\n$ARCHIVE_HINT"
        val readBinary = when (name) {
            "unzip" -> classTarget
            "xxd", "od", "hexdump", "strings", "cat" -> classTarget || archiveTarget
            "jar" -> targets.firstOrNull() in setOf("x", "xf")
            else -> false
        }
        if (!readBinary) return null
        return "不要用 $name 直接读 class/jar：输出是乱码，定位不到任何 API。\n$LIBRARY_API_HINT"
    }

    /**
     * 二进制判定：NUL 字节，或控制字符/替换字符（UTF-8 解码失败）占比过高。
     *
     * 只采样开头，避免对几十万字符的输出逐字节扫；中文日志不会被误判（U+FFFD 极少）。
     */
    private fun isBinary(text: String): Boolean {
        if (text.isEmpty()) return false
        val sample = text.take(BINARY_SAMPLE_CHARS)
        if (sample.indexOf('\u0000') >= 0) return true
        val bad = sample.count { it == '\uFFFD' || (it.isISOControl() && it != '\n' && it != '\r' && it != '\t') }
        return bad * 100 / sample.length > BINARY_BAD_PERCENT
    }

    private companion object {
        /** 先按大上限收流，再自行裁剪成「头 + 尾」；避免只留开头丢掉关键结论。 */
        const val RAW_OUTPUT_LIMIT = 400_000

        /** 单次命令结果上限：与 agent 层对 run_command 的限额对齐，避免被二次截断。 */
        const val OUTPUT_CLIP_CHARS = 8_000

        /** 二进制采样的字符数：class/jar 的前几 KB 就足够判断。 */
        const val BINARY_SAMPLE_CHARS = 4_000

        /** 不可打印字符占比超过该百分比即判定为二进制；实测 .class 解码后约 15%，正常文本 <1%。 */
        const val BINARY_BAD_PERCENT = 5

        /** 读二进制、查 API 的统一指路文案。 */
        const val LIBRARY_API_HINT =
            "要查 jar 里的类与方法请用 library_api：只传完整类名（如 org.foo.Bar）即可自动定位 jar；" +
                "不知道在哪个库时只传 filter，它会在项目依赖里按类名搜索。"

        /** 列整包清单的统一指路文案：与 [LIBRARY_API_HINT] 分开，回答的是另一个问题。 */
        const val ARCHIVE_HINT =
            "要确认 zip/jar 里打进了哪些文件请用 archive_inspect：传 path 即按目录聚合，加 glob 只看某一类条目；" +
                "它一次就给出条目数与体积，不用换几种命令反复试。"

        /** 小于该长度的输出不做去重：短日志里的重复往往有意义（diff、代码片段）。 */
        const val MIN_DEDUPE_CHARS = 2_000

        /** 拼回路径时最多尝试的 token 数：含空格的程序路径很少超过三段。 */
        const val SPACED_PATH_MAX_TOKENS = 4

        /** 构建工具的下载/进度行：一次几百行，对定位问题没有任何帮助。 */
        val PROGRESS_PREFIXES = listOf(
            "Downloading from",
            "Downloaded from",
            "Downloading: ",
            "Download https://",
            "Progress (",
        )
    }
}
