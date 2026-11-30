package com.example.ide.tools

import com.example.core.tool.ToolFailure
import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.example.core.tool.ToolParams
import com.intellij.openapi.project.Project

@ToolMeta(
    name = "run_command",
    description = "在执行目录中运行单个本地命令（直接以 argv 执行，不经过 shell）。" +
        "不支持 &&、||、管道、重定向与通配符展开：需要多条命令时请拆成多次调用。" +
        "退出码非 0 视为失败（grep/test 这类「无匹配即 1」的命令请传 allow_nonzero=true）。" +
        "用于构建、测试、lint 等；常驻服务请用 start_process 配合 read_log。",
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
            throw ToolFailure(
                "不要用 run_command 运行 javap：`-c` 会输出完整字节码，几十万字符既挤爆上下文又会被截断，只能用相同命令反复重试。\n" +
                    "请改用 library_api：filter 列出类名、class 查看该类的公开成员签名（不含字节码）。",
            )
        }
        if (tokens.first().lowercase() in CommandGuards.BLOCKED_COMMANDS) {
            throw ToolFailure("出于安全原因禁止执行: ${tokens.first()}")
        }

        val dir = ToolPaths.resolveDirectory(project, cwd, ".")
        val timeoutMs = (args["timeout_ms"] as? Number)?.toLong()?.coerceIn(1_000, 600_000) ?: 60_000
        val allowNonZero = args["allow_nonzero"] as? Boolean ?: false

        val result = ProcessRunner.run(dir, tokens, timeoutMs, maxOutputChars = RAW_OUTPUT_LIMIT)
        // Maven 会把同一批编译错误在 compiler plugin 与 reactor 摘要里各打一遍，
        // 原样回给模型等于双倍 token；这里先折叠完全相同的错误行，再按长度裁剪。
        val body = clipOutput(dedupeErrorLines(result.output))
        // 失败必须显式上报（ok=false）：否则 agent 侧「命令一直失败」和「命令成功」看起来一样，
        // 终止判断拿不到任何异常信号，只能靠模型自觉停下。
        if (result.timedOut) throw ToolFailure("命令超时（${timeoutMs}ms）\n$body")
        val content = "exitCode=${result.exitCode}\n$body"
        if (result.exitCode != 0 && !allowNonZero) throw ToolFailure(content)
        return content
    }

    /**
     * 折叠完全相同的错误行。
     *
     * Maven/Gradle 常把同一批诊断打印两次（插件一次、汇总摘要一次），
     * 重复内容对模型没有新信息，只是双倍 token。只处理明显的错误行，
     * 且短输出直接跳过，避免误伤 diff、代码片段这类合法重复。
     */
    private fun dedupeErrorLines(text: String): String {
        if (text.length < MIN_DEDUPE_CHARS) return text
        val seen = HashSet<String>()
        var removed = 0
        val kept = StringBuilder(text.length)
        text.lineSequence().forEach { line ->
            val trimmed = line.trim()
            val isDiagnostic = trimmed.length > 24 && (
                trimmed.startsWith("[ERROR]") ||
                    trimmed.startsWith("ERROR") ||
                    trimmed.startsWith("error:") ||
                    trimmed.contains(" error: ")
                )
            if (isDiagnostic && !seen.add(trimmed)) {
                removed++
            } else {
                kept.append(line).append('\n')
            }
        }
        if (removed == 0) return text
        return kept.toString().trimEnd() + "\n[已折叠 $removed 行重复错误输出]"
    }

    /**
     * 输出过大时保留头尾，并明确告知模型「已截断、不要原样重试」。
     *
     * javap -c、构建日志这类命令一次能刷几十万字符：只截头部会让模型看不到结论，
     * 于是反复执行同一条命令——这是工具调用死循环最常见的起点。
     */
    private fun clipOutput(text: String): String {
        if (text.length <= ToolText.DEFAULT_MAX_CHARS) return text
        val headSize = ToolText.DEFAULT_MAX_CHARS * 4 / 5
        val tailSize = ToolText.DEFAULT_MAX_CHARS - headSize
        val omitted = text.length - headSize - tailSize
        return buildString {
            append("【输出已截断】原始 ${text.length} 字符，仅保留前 $headSize 与末尾 $tailSize 字符（省略 $omitted 字符）。\n")
            append("请缩小命令范围后再看（例如 javap 只指定单个类、去掉 -c，或改用 search_code / read_file 定位）；")
            append("不要用相同参数重复执行同一条命令。\n")
            append("---- 开头 ----\n")
            append(text.take(headSize))
            append("\n...[中间省略 $omitted 字符]...\n")
            append("---- 结尾 ----\n")
            append(text.takeLast(tailSize))
        }
    }

    private companion object {
        /** 先按大上限收流，再自行裁剪成「头 + 尾」；避免只留开头丢掉关键结论。 */
        const val RAW_OUTPUT_LIMIT = 400_000

        /** 小于该长度的输出不做去重：短日志里的重复往往有意义（diff、代码片段）。 */
        const val MIN_DEDUPE_CHARS = 2_000
    }
}
