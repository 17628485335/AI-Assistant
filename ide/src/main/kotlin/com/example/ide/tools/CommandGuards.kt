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
            append("请拆成多次调用（先建目录、再解压、最后查看输出）；")
            append("需要用管道/重定向查看输出时，改用 read_log、search_code 或 write_file。\n")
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
        return result
    }
}
