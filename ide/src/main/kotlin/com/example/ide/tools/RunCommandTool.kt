package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.example.core.tool.ToolParams
import com.intellij.openapi.project.Project
import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.TimeUnit

@ToolMeta(
    name = "run_command",
    description = "在执行目录中运行本地命令，不支持 shell 管道。用于构建、测试、lint 等。",
    icon = ToolIcons.RUN_COMMAND,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "command", description = "命令及参数，如 ./gradlew test", required = true),
        ToolParam(name = "timeout_ms", type = ToolParamType.INTEGER, description = "超时毫秒数，默认 60000"),
    ],
)
class RunCommandTool(private val project: Project) {
    fun handle(args: Map<String, Any?>): String {
        val cwd = args[ToolParams.CWD] as? String
        val command = args["command"] as? String ?: throw IllegalArgumentException("缺少 command 参数")
        val tokens = tokenize(command)
        if (tokens.isEmpty()) throw IllegalArgumentException("command 不能为空")
        if (tokens.first().lowercase() in BLOCKED_COMMANDS) {
            return "出于安全原因禁止执行: ${tokens.first()}"
        }

        val dir = ToolPaths.resolveDirectory(project, cwd, ".")
        val timeoutMs = (args["timeout_ms"] as? Number)?.toLong()?.coerceIn(1_000, 600_000) ?: 60_000

        val process = ProcessBuilder(tokens)
            .directory(dir.toFile())
            .redirectErrorStream(true)
            .start()

        val output = StringBuilder()
        val reader = Thread {
            process.inputStream.bufferedReader(UTF_8).useLines { lines ->
                lines.forEach { output.append(it).append('\n') }
            }
        }.apply { isDaemon = true }
        reader.start()

        val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!finished) {
            process.destroyForcibly()
            reader.join(1_000)
            return "命令超时（${timeoutMs}ms）\n${ToolText.truncate(output.toString())}"
        }

        reader.join(2_000)
        return "exitCode=${process.exitValue()}\n${ToolText.truncate(output.toString())}"
    }

    private fun tokenize(command: String): List<String> {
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

    companion object {
        private val BLOCKED_COMMANDS = setOf("sudo", "shutdown", "reboot", "mkfs", "diskutil")
    }
}
