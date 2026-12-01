package com.example.ide.tools

import com.example.core.tool.ToolFailure
import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.intellij.execution.ProgramRunnerUtil
import com.intellij.execution.RunManager
import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project

/**
 * 用户已经在 IDE 里配好的运行配置。
 *
 * 为什么不直接用 `run_command ./gradlew bootRun`：那条路拿不到用户在运行配置里设的
 * 环境变量、VM options、程序参数、工作目录——同一个入口在命令行和 IDE 里跑出来可以完全不同，
 * 而用户看到的「能跑」往往正是 IDE 里那份配置。
 */
@ToolMeta(
    name = "list_run_configurations",
    description = "列出用户在 IDE 里已配置的运行/调试配置（名称 + 类型）。" +
        "要运行项目而不是跑某条命令时先看这里，再用 run_configuration 启动。",
    icon = ToolIcons.RUN_CONFIGURATION,
    params = [],
)
class ListRunConfigurationsTool(private val project: Project) {

    fun handle(args: Map<String, Any?>): String {
        val items = RunManager.getInstance(project).allConfigurationsList
        if (items.isEmpty()) {
            return "项目里还没有运行配置。可以自己用 start_process 或 run_command 启动，或在 IDE 里添加一个。"
        }
        return buildString {
            appendLine("${items.size} 个运行配置：")
            items.take(MAX_LISTED).forEach { configuration ->
                append("- ").append(configuration.name)
                append("  [").append(configuration.type.displayName).append(']')
                appendLine()
            }
            if (items.size > MAX_LISTED) appendLine("（只列前 $MAX_LISTED 个）")
            append("用 run_configuration(name=\"…\") 启动。")
        }
    }

    private companion object {
        const val MAX_LISTED = 30
    }
}

@ToolMeta(
    name = "run_configuration",
    description = "用 IDE 里已有的运行配置启动项目（带用户配好的 env / VM 参数 / 工作目录）。" +
        "输出在 IDE 的 Run 工具窗口，这个工具读不到；需要读日志的长驻服务请改用 start_process。",
    icon = ToolIcons.RUN_CONFIGURATION,
    params = [
        ToolParam(name = "name", description = "运行配置名（先用 list_run_configurations 查）", required = true),
    ],
)
class RunConfigurationTool(private val project: Project) {

    fun handle(args: Map<String, Any?>): String {
        val name = (args["name"] as? String)?.trim().orEmpty()
        if (name.isEmpty()) throw IllegalArgumentException("缺少 name 参数")
        val manager = RunManager.getInstance(project)
        // 统一走 allSettings：findConfigurationByName 与 allConfigurationsList 返回的类型不同，
        // 混着写会让 settings 推断成 Any。这里也顺便支持大小写不敏感的匹配。
        val settings = manager.allSettings.firstOrNull {
            it.configuration.name.equals(name, ignoreCase = true)
        } ?: throw ToolFailure(
            "没有找到运行配置 '$name'。现有配置：" +
                manager.allSettings.joinToString(", ") { it.configuration.name }.ifBlank { "(空)" },
        )
        // 必须在 EDT 上执行：ProgramRunner 会创建 UI 与运行上下文。
        ApplicationManager.getApplication().invokeAndWait {
            ProgramRunnerUtil.executeConfiguration(settings, DefaultRunExecutor.getRunExecutorInstance())
        }
        return "已在 IDEA 中启动「${settings.name}」（Run 执行器）。" +
            "输出在 Run 工具窗口，我这边读不到；需要读日志请用 start_process。"
    }
}
