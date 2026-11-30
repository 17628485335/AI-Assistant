package com.example.ide.tools

import com.example.core.tool.ToolFailure
import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.example.core.tool.ToolParams
import com.intellij.openapi.project.Project

/**
 * 长驻进程三件套：启动（后台）→ 读日志 → 停止。
 *
 * 替代「`nohup ... &` + `sleep` + `curl` + `kill`」这类循环：
 * 每次探测都占一整轮，而且 kill 后原样重启几乎总是同一个失败，
 * 是历史上单轮跑到 60+ 轮的主要来源。
 */
@ToolMeta(
    name = "start_process",
    description = "在后台启动长驻进程（服务、观察程序），立即返回 id / pid / 日志路径，不阻塞。" +
        "输出（含 stderr）写入日志文件，用 read_log 查看，结束用 stop_process。" +
        "启动服务请用它，不要用 run_command 拼 nohup + sleep 的循环。",
    icon = ToolIcons.START_PROCESS,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(
            name = "command",
            description = "启动命令及参数，如 tools/apache-maven-3.9.9/bin/mvn -f demo-api/pom.xml spring-boot:run",
            required = true,
        ),
        ToolParam(name = "log", description = "日志文件（相对 cwd 或绝对路径）；默认写到系统临时目录"),
    ],
)
class StartProcessTool(private val project: Project) {
    fun handle(args: Map<String, Any?>): String {
        val command = args["command"] as? String ?: throw IllegalArgumentException("缺少 command 参数")
        CommandGuards.shellSyntaxError(command)?.let { throw ToolFailure(it) }
        val tokens = CommandGuards.tokenize(command)
        if (tokens.isEmpty()) throw IllegalArgumentException("command 不能为空")
        if (tokens.first().substringAfterLast('/').lowercase() in CommandGuards.BLOCKED_COMMANDS) {
            throw ToolFailure("出于安全原因禁止启动: ${tokens.first()}")
        }

        val dir = ToolPaths.resolveDirectory(project, args[ToolParams.CWD] as? String, ".")
        val record = ProcessRegistryService.getInstance(project)
            .start(dir, tokens, args["log"] as? String)
        return buildString {
            appendLine("已启动 id=${record.id} pid=${record.pid}")
            appendLine("日志：${record.logPath}")
            append(
                "下一步：read_log(id=\"${record.id}\") 确认是否出现 Started / 监听端口；" +
                    "验证完成后 stop_process(id=\"${record.id}\")。",
            )
        }
    }
}

@ToolMeta(
    name = "read_log",
    description = "查看 start_process 启动的后台进程日志尾部（默认 80 行，最多 500 行）。" +
        "进程已退出也能读；启动失败时先读日志再决定是否重启，不要原样重试。",
    icon = ToolIcons.PROCESS_LOG,
    params = [
        ToolParam(name = "id", description = "start_process 返回的进程 id，如 proc-1", required = true),
        ToolParam(name = "lines", type = ToolParamType.INTEGER, description = "读取末尾行数，默认 80"),
    ],
)
class ReadLogTool(private val project: Project) {
    fun handle(args: Map<String, Any?>): String {
        val id = args["id"] as? String ?: throw IllegalArgumentException("缺少 id 参数")
        val registry = ProcessRegistryService.getInstance(project)
        val record = registry.find(id)
            ?: throw ToolFailure("没有找到 id=$id 的进程。当前登记：${registry.ids()}")
        val lines = ((args["lines"] as? Number)?.toInt() ?: 80).coerceIn(10, 500)
        val state = if (record.alive) {
            "运行中"
        } else {
            val exit = record.exitCode()
            if (exit != null) "已退出（exit=$exit）" else "已退出"
        }
        val text = registry.tail(record, lines)
        return buildString {
            appendLine("id=${record.id} pid=${record.pid} $state")
            appendLine("日志：${record.logPath}")
            appendLine("---- 末尾 $lines 行 ----")
            append(text.ifBlank { "(日志为空)" })
        }
    }
}

@ToolMeta(
    name = "stop_process",
    description = "停止 start_process 启动的后台进程（含子进程）。日志会保留，停止后仍可用 read_log 查看。",
    icon = ToolIcons.STOP_PROCESS,
    params = [
        ToolParam(name = "id", description = "进程 id，如 proc-1", required = true),
    ],
)
class StopProcessTool(private val project: Project) {
    fun handle(args: Map<String, Any?>): String {
        val id = args["id"] as? String ?: throw IllegalArgumentException("缺少 id 参数")
        val registry = ProcessRegistryService.getInstance(project)
        val record = registry.find(id)
            ?: throw ToolFailure("没有找到 id=$id 的进程。当前登记：${registry.ids()}")
        registry.stop(record)
        return "已停止 id=${record.id} pid=${record.pid}；日志保留在 ${record.logPath}（仍可用 read_log 查看）"
    }
}
