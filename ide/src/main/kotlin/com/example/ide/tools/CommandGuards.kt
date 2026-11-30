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
