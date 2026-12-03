package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.example.core.tool.ToolParams
import com.intellij.openapi.project.Project

@ToolMeta(
    name = "git_info",
    description = "读取 Git 信息（只读）：status / diff / log / branch。" +
        "确认改动范围、查看最近提交时用它，不要用 run_command 手拼 git 命令。",
    icon = ToolIcons.GIT,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "action", description = "status/diff/log/branch，默认 status"),
        ToolParam(name = "path", description = "限定文件或目录（status/diff 生效）"),
        ToolParam(name = "max_lines", type = ToolParamType.INTEGER, description = "最多输出行数，默认 120"),
    ],
)
class GitInfoTool(private val project: Project) {

    fun handle(args: Map<String, Any?>): String {
        val cwd = args[ToolParams.CWD] as? String
        val action = (args["action"] as? String ?: "status").lowercase()
        val path = (args["path"] as? String)?.takeIf { it.isNotBlank() }
        val maxLines = (args["max_lines"] as? Number)?.toInt()?.coerceIn(10, 2_000) ?: 120
        val dir = ToolPaths.resolveDirectory(project, cwd, ".")

        val command = when (action) {
            "status" -> listOf("git", "--no-pager", "status", "--porcelain=v1", "-b")
            "diff" -> listOf("git", "--no-pager", "diff", "--no-color") +
                (path?.let { listOf("--", it) } ?: emptyList())
            "log" -> listOf("git", "--no-pager", "log", "--oneline", "--decorate", "-n", "20")
            "branch" -> listOf("git", "--no-pager", "branch", "--show-current")
            else -> return "不支持的 action: $action（可用 status/diff/log/branch）"
        }

        val result = ProcessRunner.run(dir, command, 20_000, 200_000)
        val lines = result.output.lines()
        val shown = lines.take(maxLines)
        // 不在这里按字符截断：diff 常有一两万字符，砍到 8000 之后上层再 spill 出去的
        // 就是残缺文本——回执写着「完整输出已写入 …，可用 read_file 查看」，实际读回来
        // 仍然是截断版，模型只会放弃这段证据（实测审查大 diff 时如此）。
        // 单条限额统一交给 ReActAgent 的 capToolContent：它保留头尾、把**完整**内容落盘。
        return buildString {
            // 成功（exit=0）时退出码没有信息量：action 已在参数里，不重复写这两项。
            if (result.exitCode != 0) appendLine("exit=${result.exitCode}")
            append(shown.joinToString("\n").trimEnd().ifEmpty { "(无输出)" })
            if (lines.size > maxLines) {
                append("\n... [已截断，共 ${lines.size} 行：调大 max_lines 或用 path 缩小范围]")
            }
        }.trimEnd()
    }
}
