package com.example.ide.tools

/**
 * 命令行校验与切分，[RunCommandTool] 与 [ProcessTools] 共用。
 *
 * 这两个工具都直接以 argv 调 [ProcessBuilder]，不经过 shell，因此必须自己拦 shell 语法：
 * 否则模型写 `mkdir -p lib && unzip -q x.zip -d org | head` 时，
 * 第一个程序会把 `&&`、`-q`、`|`、`head` 全当成自己的参数
 * （macOS 的 mkdir 就这么在项目里建出过一堆 `-q`、`&&` 目录）。
 */
internal object CommandGuards {

    /** 无条件禁止执行的命令（与平台相关的高危操作）。 */
    val BLOCKED_COMMANDS = setOf("sudo", "shutdown", "reboot", "mkfs", "diskutil")

    /**
     * 命中即要先给用户看卡片的命令，按程序名判定。
     *
     * 与 [BLOCKED_COMMANDS] 的区别：那一条是「没有允许按钮」，这里是「点允许就能跑这一条」。
     * 判据只管「会不会删东西 / 覆盖东西 / 杀进程」，构建与测试照常放行——
     * 把 `./gradlew test` 也拿去问用户，审批很快就退化成一路回车。
     */
    private val APPROVAL_COMMANDS = mapOf(
        "rm" to "删除文件或目录",
        "rmdir" to "删除目录",
        "unlink" to "删除文件",
        "shred" to "不可逆地擦除文件",
        "dd" to "直接写磁盘或覆盖文件",
        "kill" to "结束进程",
        "pkill" to "按名字结束进程",
        "killall" to "按名字结束进程",
        "chmod" to "修改文件权限",
        "chown" to "修改文件归属",
        "launchctl" to "修改系统服务",
        "systemctl" to "修改系统服务",
        "diskutil" to "修改磁盘",
    )

    /** `git` 里会丢掉工作区内容或改写历史的子命令。 */
    private val DESTRUCTIVE_GIT_COMMANDS = setOf(
        "clean", "reset", "checkout", "restore", "rebase", "push", "branch",
    )

    /** 包管理器里会卸载软件包的子命令。 */
    private val UNINSTALL_ARGS = setOf("uninstall", "remove", "purge", "rm", "erase")

    /** 会覆盖既有文件的解压 / 归档参数。 */
    private val OVERWRITE_ARGS = setOf("-o", "--overwrite", "x", "xf", "xvf")

    /**
     * 只读子代理（explorer）可以执行的命令。
     *
     * 为什么不干脆禁掉 shell：explorer 的工具表里连 `run_command` 都没有时，「扫整个项目」
     * 这类任务只能退回主对话里自己 grep，读过的内容全部留在编排器的上下文里——
     * 那正是子代理要省掉的开销。放开它、再逐条判定命令，才能既省上下文又不给它写能力。
     */
    private val READ_ONLY_COMMANDS = setOf(
        "ls", "tree", "find", "grep", "rg", "wc", "head", "tail", "cat", "diff",
        "sort", "stat", "file", "du", "df", "pwd", "echo", "basename", "dirname", "realpath",
    )

    /** `git` 后面允许的子命令：会动索引、工作区或仓库配置的一律不在其中。 */
    private val READ_ONLY_GIT_SUBCOMMANDS = setOf(
        "status", "log", "diff", "show", "rev-parse", "ls-files", "blame", "describe", "shortlog", "grep",
    )

    /** `git` 里无副作用、可以跳过再找子命令的全局开关。 */
    private val GIT_GLOBAL_FLAGS = setOf(
        "--no-pager", "--paginate", "--no-replace-objects", "--literal-pathspecs", "--no-optional-locks",
    )

    /** `find` 里会删除文件、派生子进程或直接写文件的参数。 */
    private val FIND_WRITE_ARGS = setOf(
        "-delete", "-exec", "-execdir", "-ok", "-okdir", "-fprint", "-fprint0", "-fprintf", "-fls",
    )

    /** 会写文件的通用参数（`sort -o`、`tree -o` 之类）。 */
    private val OUTPUT_ARGS = setOf("-o", "--output")

    /** 版本探测类程序：配合 [VERSION_FLAGS] 时只问工具链在不在，不改工作区。
     *
     * 不收 python：`python -v` 不是打印版本而是进入 verbose 交互模式，会一直等输入直到超时。
     */
    private val VERSION_PROBES = setOf(
        "mvn", "gradle", "java", "javac", "node", "npm", "go", "dotnet", "kotlinc",
    )

    private val VERSION_FLAGS = setOf("-v", "-V", "--version", "-version")

    /**
     * 允许包一层 shell 的程序：包装内的脚本会按 shell 语法拆开后逐条判定。
     *
     * 为什么不能直接拒：模型统计项目规模时习惯写 `bash -lc "find ... | wc -l"`，
     * 拒掉整条会让它拿不到「项目有多大」这个客观事实，进而把「审查整个项目」
     * 收窄成「只看当前改动的文件」。放行的前提是内部命令仍要逐条过白名单。
     */
    private val SHELL_WRAPPERS = setOf("bash", "sh", "zsh")

    /** 递归层数上限：`bash -lc "bash -lc ..."` 这种套娃没有正当用途。 */
    private const val MAX_WRAPPER_DEPTH = 3

    /**
     * 只读命令判定：只读子代理里 `run_command` 的唯一闸门。
     *
     * 返回 null = 可以执行；返回文本 = 拒绝原因（原样作为工具失败回给子代理）。
     * 判定看「程序 + 参数」两层：白名单内的程序才放行，`find` / `git` / `sort` / `tree`
     * 再按会落盘的子命令与参数细化——只按程序名判定会给出一条 `find . -delete` 的后门。
     */
    fun readOnlyViolation(command: String): String? = readOnlyViolation(command, depth = 0)

    private fun readOnlyViolation(command: String, depth: Int): String? {
        val tokens = tokenize(command)
        val program = tokens.firstOrNull()?.substringAfterLast('/') ?: return null
        val args = tokens.drop(1)
        // 版本探测：`mvn -v` / `gradle --version` 只看工具链，不产生构建产物。
        if (program in VERSION_PROBES && args.size == 1 && args.first() in VERSION_FLAGS) return null
        if (program == "go" && args == listOf("version")) return null
        if (program == "git") return gitViolation(args)
        if (program in SHELL_WRAPPERS) return shellViolation(tokens, args, depth)
        if (program !in READ_ONLY_COMMANDS) return readOnlyRefusal(tokens)
        if (program == "find") {
            args.firstOrNull { it in FIND_WRITE_ARGS }?.let { return readOnlyRefusal(tokens) }
        }
        if (program == "sort" || program == "tree") {
            if (args.any { it in OUTPUT_ARGS || it.startsWith("--output=") }) return readOnlyRefusal(tokens)
        }
        return null
    }

    /**
     * 危险命令判据：返回 null = 直接执行；返回文本 = 先弹卡片问用户。
     *
     * 与 [readOnlyViolation] 分开是刻意的：只读守卫回答「explorer 能不能跑」，
     * 这里回答「任何模式下要不要先问一句」。只读命令一定不危险，但危险命令未必是
     * 只读白名单之外——`chmod` 对 explorer 是拒绝，对主对话则应该是「问过再跑」。
     * 判据看参数而不只看程序名：`git status` 放行，`git reset --hard` 要问。
     */
    fun dangerousReason(command: String): String? = dangerousReason(command, depth = 0)

    private fun dangerousReason(command: String, depth: Int): String? {
        val tokens = tokenize(command)
        val program = tokens.firstOrNull()?.substringAfterLast('/')?.lowercase() ?: return null
        val args = tokens.drop(1)
        // shell 包装不能成为后门：里面的每一段脚本都按同一套判据递归检查。
        if (program in SHELL_WRAPPERS) {
            if (depth >= MAX_WRAPPER_DEPTH) return "shell 包装层数过深，无法确认会执行什么"
            val flagIndex = args.indexOfFirst { it.startsWith("-") && 'c' in it.drop(1) }
            val script = if (flagIndex >= 0) args.drop(flagIndex + 1) else args
            val parts = splitShellScript(script.joinToString(" ").trim()) ?: return "脚本里有无法逐条判定的写法"
            parts.firstNotNullOfOrNull { part ->
                dangerousReason(part, depth + 1)?.let { reason -> "shell 包装内的命令会$reason" }
            }?.let { return it }
            return null
        }
        // 硬禁命令由 RunCommandTool 直接拒，不再画一张「允许就能跑」的假卡片。
        if (program in BLOCKED_COMMANDS) return null
        APPROVAL_COMMANDS[program]?.let { return it }
        if (program == "find" && args.any { it in FIND_WRITE_ARGS }) {
            return "find 的删除或执行参数会改动文件"
        }
        if ((program == "sort" || program == "tree") && args.any { it in OUTPUT_ARGS }) {
            return "命令会把结果写到文件里"
        }
        when (program) {
            "git" -> gitDanger(args)?.let { return it }
            "npm", "npmw", "pnpm", "yarn", "brew", "pip", "pip3", "apt", "apt-get", "yum" -> {
                if (args.any { it in UNINSTALL_ARGS }) return "卸载软件包会改动环境"
            }
            "gradle", "gradlew", "mvn", "mvnw" -> {
                if ("clean" in args) return "clean 会删除构建产物"
            }
            "unzip", "tar", "jar" -> {
                if (args.any { it in OVERWRITE_ARGS }) return "解压会覆盖已有文件"
            }
        }
        return null
    }

    /** `git` 的危险子命令：只读查看与本地提交都不问，会丢内容 / 改历史的才问。 */
    private fun gitDanger(args: List<String>): String? {
        val sub = args.dropWhile { it.startsWith("-") }.firstOrNull()?.lowercase() ?: return null
        if (sub !in DESTRUCTIVE_GIT_COMMANDS) return null
        return when (sub) {
            "clean" -> "git clean 会删除未跟踪的文件"
            "reset" -> if ("--hard" in args) "git reset --hard 会丢弃工作区改动" else null
            "checkout", "restore" -> "git $sub 会覆盖工作区文件"
            "rebase" -> "git rebase 会改写提交历史"
            "push" -> if ("--force" in args || args.any { it.startsWith("--force-with-lease") } || "-f" in args) {
                "git push --force 会覆盖远端提交"
            } else {
                null
            }
            "branch" -> if ("-D" in args || "--delete" in args) "git branch -D 会删除分支" else null
            else -> null
        }
    }

    /**
     * 只读管道的 shell 执行形式：`find ... | wc -l` → `sh -c "find ... | wc -l"`。
     *
     * 为什么需要：`run_command` 直接以 argv 执行、不经过 shell，未包装的管道会被
     * [shellSyntaxError] 整条拒掉。而 explorer 统计项目规模正需要它——拒掉之后模型
     * 拿不到「每个目录有多少文件」，规划就只能按目录名猜。
     *
     * 返回 null 表示「不要包装」：没有管道，或脚本里有无法逐条判定的写法
     * （重定向、命令替换、`&&`、`;`、循环、变量展开），仍走原来的拒绝路径。
     *
     * 安全边界与 [readOnlyViolation] 完全一致：包装前把脚本拆段、逐段过白名单，
     * shell 只在静态校验通过之后参与执行。
     */
    fun readOnlyShellWrap(command: String): String? {
        if ('|' !in command) return null
        // 变量与反引号会让「校验时的命令」和「执行时的命令」不是同一条，宁可拒绝。
        if (command.any { it == '$' || it == '`' }) return null
        val parts = splitShellScript(command) ?: return null
        if (parts.size < 2) return null
        parts.forEach { part -> if (readOnlyViolation(part) != null) return null }
        return "sh -c \"" + escapeForDoubleQuotes(command) + "\""
    }

    /**
     * 让 [tokenize] 能把包装后的命令原样还原成脚本。
     *
     * tokenize 在双引号内会吃掉 `\`，所以这里只转义它处理的那两个字符；
     * 转义一层、还原一层，`sh -c` 收到的脚本与原文逐字节一致。
     */
    private fun escapeForDoubleQuotes(script: String): String = buildString {
        script.forEach { ch ->
            when (ch) {
                '\\', '"' -> {
                    append('\\')
                    append(ch)
                }
                else -> append(ch)
            }
        }
    }

    /**
     * shell 包装的判定：只认 `-c` / `-lc`，脚本拆开后逐条递归。
     *
     * 为什么按段判定而不是信任 shell：`bash -c` 有能力执行任意命令，
     * 只看程序名等于把只读闸门整个拆掉（`bash -c "rm -rf ."`）。
     * 重定向、命令替换、后台执行这类无法逐条判定的语法一律拒绝。
     */
    private fun shellViolation(tokens: List<String>, args: List<String>, depth: Int): String? {
        if (depth >= MAX_WRAPPER_DEPTH) return wrapperRefusal(tokens, "包装层数过深")
        val flags = args.firstOrNull()?.takeIf { it.startsWith("-") }
            ?: return wrapperRefusal(tokens, "缺少 `-c`")
        // `-l`（login）无副作用，可以带；`-i`（交互）、`-s`（读 stdin）无法静态判定。
        if ('c' !in flags.drop(1) || flags.drop(1).any { it != 'c' && it != 'l' }) {
            return wrapperRefusal(tokens, "只允许 `-c` / `-lc`")
        }
        val script = args.drop(1).joinToString(" ").trim()
        if (script.isEmpty()) return wrapperRefusal(tokens, "脚本为空")
        val parts = splitShellScript(script)
            ?: return wrapperRefusal(tokens, "脚本里有重定向 / 命令替换 / 后台执行")
        if (parts.isEmpty()) return wrapperRefusal(tokens, "脚本为空")
        // 每一段都要过白名单：任何一段不安全，整条命令都不执行。
        parts.forEach { part ->
            readOnlyViolation(part, depth + 1)?.let { inner ->
                return "shell 包装内的命令不安全：$inner\n完整命令：${tokens.joinToString(" ")}"
            }
        }
        return null
    }

    /**
     * 把 `bash -c` 的脚本按 shell 操作符拆成独立命令；遇到无法逐条判定的语法返回 null。
     *
     * 引号内的操作符是普通字符（`grep 'a|b'`），不拆；换行与 `;` 都算命令分隔。
     */
    private fun splitShellScript(script: String): List<String>? {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var escaped = false
        var index = 0

        fun flush() {
            val text = current.toString().trim()
            if (text.isNotEmpty()) parts += text
            current.setLength(0)
        }

        while (index < script.length) {
            val ch = script[index]
            when {
                escaped -> {
                    current.append(ch)
                    escaped = false
                }
                ch == '\\' -> {
                    current.append(ch)
                    escaped = true
                }
                quote != null -> {
                    current.append(ch)
                    if (ch == quote) quote = null
                }
                ch == '"' || ch == '\'' -> {
                    quote = ch
                    current.append(ch)
                }
                ch == '>' || ch == '<' || ch == '`' -> return null
                ch == '$' && script.getOrNull(index + 1) == '(' -> return null
                ch == '&' -> {
                    if (script.getOrNull(index + 1) != '&') return null
                    flush()
                    index += 2
                    continue
                }
                ch == '|' -> {
                    index += if (script.getOrNull(index + 1) == '|') 2 else 1
                    flush()
                    continue
                }
                ch == ';' || ch == '\n' -> {
                    flush()
                    index++
                    continue
                }
                else -> current.append(ch)
            }
            index++
        }
        flush()
        return parts
    }

    /** shell 包装本身不合规时的说明：告诉模型哪些写法可以过，而不是让它反复换包装重试。 */
    private fun wrapperRefusal(tokens: List<String>, reason: String): String = buildString {
        append("只读子代理不接受这种 shell 包装：").append(reason).append("。\n")
        append("放行形式：`bash -lc \"<只读命令>\"` / `sh -c \"...\"`，包装内的命令会逐条按只读白名单校验。\n")
        append("本次未执行：").append(tokens.joinToString(" "))
    }

    /** `git` 子命令白名单：`-C` / `-c` 这类会改变归属目录或配置的全局选项一并拒掉。 */
    private fun gitViolation(args: List<String>): String? {
        // `--no-pager` 之类无副作用的开关先跳过，子命令仍然要在白名单里。
        val sub = args.dropWhile { it in GIT_GLOBAL_FLAGS }.firstOrNull()
        if (sub == null || sub.startsWith("-") || sub !in READ_ONLY_GIT_SUBCOMMANDS) {
            return readOnlyRefusal(listOf("git") + args)
        }
        // `git log --output=x` / `git diff --output x` 会落盘，与只读身份矛盾。
        if (args.any { it == "--output" || it.startsWith("--output=") }) {
            return readOnlyRefusal(listOf("git") + args)
        }
        return null
    }

    /** 只读子代理的命令拒绝文案：说清能跑什么、以及要构建时该找谁。 */
    private fun readOnlyRefusal(tokens: List<String>): String = buildString {
        append("explorer 是只读子代理，只能跑只读命令：")
        append(READ_ONLY_COMMANDS.joinToString(" / "))
        append("、`git` 的 status / log / diff / show 等，以及 `mvn -v` 这类版本探测。\n")
        append("本次未执行：").append(tokens.joinToString(" "))
        append("\n需要构建、测试或修改文件时，把要跑的命令与目的写进报告，由编排器派 executor 执行。")
    }

    /** 命中 shell 专属语法时返回给模型的提示；没有命中返回 null。 */
    fun shellSyntaxError(command: String): String? {
        val operator = findShellOperator(command) ?: return null
        return buildString {
            append("不支持 `").append(operator).append("`：命令直接以 argv 执行，不经过 shell。\n")
            append("常见等价写法：\n")
            append("- 不需要 `2>/dev/null` 或 `> out.txt`：stdout/stderr 已由工具捕获并返回，直接去掉重定向即可。\n")
            append("- 不要 `cmd1 && cmd2` 或 `cmd | head`：拆成多次调用，根据上一步返回结果决定下一步。\n")
            append("- 需要查看文件内容用 read_file，需要搜索用 search_code，不需要 `cat` / `grep` 管道。\n")
            append("本次未执行：").append(command.trim())
        }
    }

    /** 扫描引号外的 shell 操作符；引号内的 `|`、`&&` 属于普通参数，不算语法。 */
    private fun findShellOperator(command: String): String? {
        var quote: Char? = null
        var escaped = false
        var index = 0
        while (index < command.length) {
            val ch = command[index]
            when {
                escaped -> escaped = false
                ch == '\\' && quote == '"' -> escaped = true
                quote != null -> if (ch == quote) quote = null
                ch == '"' || ch == '\'' -> quote = ch
                ch == '&' -> return if (command.getOrNull(index + 1) == '&') "&&" else "&"
                ch == '|' -> return if (command.getOrNull(index + 1) == '|') "||" else "|"
                ch == ';' || ch == '>' || ch == '<' || ch == '`' -> return ch.toString()
                ch == '$' && command.getOrNull(index + 1) == '(' -> return "\$("
            }
            index++
        }
        return null
    }

    /** 按空白切分成 argv；单双引号内的空白不切分，引号本身不保留。 */
    fun tokenize(command: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var escaped = false

        command.forEach { ch ->
            when {
                escaped -> {
                    current.append(ch)
                    escaped = false
                }
                ch == '\\' && quote == '"' -> escaped = true
                ch == '"' || ch == '\'' -> {
                    if (quote == null) quote = ch
                    else if (quote == ch) quote = null
                    else current.append(ch)
                }
                ch.isWhitespace() && quote == null -> {
                    if (current.isNotEmpty()) {
                        result += current.toString()
                        current.setLength(0)
                    }
                }
                else -> current.append(ch)
            }
        }
        if (current.isNotEmpty()) result += current.toString()
        // 工具直接用 argv 执行，不会经过 shell，因此 `~` 必须自己展开；
        // 否则 `ls ~/.m2` 会被当成一个相对路径 `~/.m2`，报「文件不存在」。
        return result.map(::expandHome)
    }

    /** 展开 shell 会处理但这里不会处理的 `~`；其它含 `~` 的写法（如 `~user`）保持原样。 */
    private fun expandHome(token: String): String {
        val home = System.getProperty("user.home").orEmpty()
        if (home.isEmpty()) return token
        return when {
            token == "~" -> home
            token.startsWith("~/") -> home + token.substring(1)
            else -> token
        }
    }
}
