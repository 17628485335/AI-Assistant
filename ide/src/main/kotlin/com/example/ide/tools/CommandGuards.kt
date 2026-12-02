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
     * 只读命令判定：只读子代理里 `run_command` 的唯一闸门。
     *
     * 返回 null = 可以执行；返回文本 = 拒绝原因（原样作为工具失败回给子代理）。
     * 判定看「程序 + 参数」两层：白名单内的程序才放行，`find` / `git` / `sort` / `tree`
     * 再按会落盘的子命令与参数细化——只按程序名判定会给出一条 `find . -delete` 的后门。
     */
    fun readOnlyViolation(command: String): String? {
        val tokens = tokenize(command)
        val program = tokens.firstOrNull()?.substringAfterLast('/') ?: return null
        val args = tokens.drop(1)
        // 版本探测：`mvn -v` / `gradle --version` 只看工具链，不产生构建产物。
        if (program in VERSION_PROBES && args.size == 1 && args.first() in VERSION_FLAGS) return null
        if (program == "go" && args == listOf("version")) return null
        if (program == "git") return gitViolation(args)
        if (program !in READ_ONLY_COMMANDS) return readOnlyRefusal(tokens)
        if (program == "find") {
            args.firstOrNull { it in FIND_WRITE_ARGS }?.let { return readOnlyRefusal(tokens) }
        }
        if (program == "sort" || program == "tree") {
            if (args.any { it in OUTPUT_ARGS || it.startsWith("--output=") }) return readOnlyRefusal(tokens)
        }
        return null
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
