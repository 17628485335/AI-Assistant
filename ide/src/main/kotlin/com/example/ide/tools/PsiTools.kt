package com.example.ide.tools

import com.example.core.agent.subagent.DispatchSubAgentTool
import com.example.core.tool.Tool
import com.example.core.tool.ToolContext
import com.example.core.tool.ToolProvider
import com.intellij.openapi.project.Project

class PsiTools : ToolProvider {
    override fun provide(context: ToolContext): List<Tool> {
        val ideContext = context as? IdeToolContext ?: return emptyList()
        val project = ideContext.project
        val tools = mutableListOf(
            Tool.of<ReadFileTool> { ReadFileTool(project).handle(it) },
            Tool.of<ReadImageTool> { ReadImageTool(project).handle(it) },
            Tool.of<ApplyEditTool> { ApplyEditTool(project).handle(it) },
            Tool.of<EditLinesTool> { EditLinesTool(project).handle(it) },
            Tool.of<ListDirectoryTool> { ListDirectoryTool(project).handle(it) },
            Tool.of<GlobFileTool> { GlobFileTool(project).handle(it) },
            Tool.of<SearchCodeTool> { SearchCodeTool(project).handle(it) },
            Tool.of<FindSymbolTool> { FindSymbolTool(project).handle(it) },
            Tool.of<RunCommandTool> { RunCommandTool(project).handle(it) },
            // 长驻进程：启动 → 读日志 → 写入 stdin → 停止，避免 nohup/sleep/curl 的探测循环。
            Tool.of<StartProcessTool> { StartProcessTool(project).handle(it) },
            Tool.of<ReadLogTool> { ReadLogTool(project).handle(it) },
            Tool.of<SendInputTool> { SendInputTool(project).handle(it) },
            Tool.of<StopProcessTool> { StopProcessTool(project).handle(it) },
            Tool.of<WriteFileTool> { WriteFileTool(project).handle(it) },
            Tool.of<ApplyPatchTool> { ApplyPatchTool(project).handle(it) },
            // 文件系统写操作：清理探测文件、改包路径走受控工具，而不是 rm / mv。
            Tool.of<DeletePathTool> { DeletePathTool(project).handle(it) },
            Tool.of<MovePathTool> { MovePathTool(project).handle(it) },
            // 语义层与验证层：改完代码后先看诊断、查引用与调用链，再用 run_tests 做闭环。
            Tool.of<FileOutlineTool> { FileOutlineTool(project).handle(it) },
            Tool.of<FindReferencesTool> { FindReferencesTool(project).handle(it) },
            Tool.of<CallHierarchyTool> { CallHierarchyTool(project).handle(it) },
            Tool.of<ReadDiagnosticsTool> { ReadDiagnosticsTool(project).handle(it) },
            Tool.of<ListTestsTool> { ListTestsTool(project).handle(it) },
            Tool.of<RunTestsTool> { RunTestsTool(project).handle(it) },
            Tool.of<ListRunConfigurationsTool> { ListRunConfigurationsTool(project).handle(it) },
            Tool.of<RunConfigurationTool> { RunConfigurationTool(project).handle(it) },
            Tool.of<GitInfoTool> { GitInfoTool(project).handle(it) },
            Tool.of<RenameSymbolTool> { RenameSymbolTool(project).handle(it) },
            Tool.of<LibraryApiTool> { LibraryApiTool(project).handle(it) },
            // 归档包清单：`unzip -l` / `jar tf` 被 RunCommandTool 拦下之后，
            // 「构建产物里打进了什么」必须有一个一次就能答完的正式入口。
            Tool.of<ArchiveInspectTool> { ArchiveInspectTool(project).handle(it) },
            // 项目模型层：IDE 实际挂到 classpath 上的库清单。
            // 「pom 里有依赖、代码却报 Cannot resolve」时，一次调用就能看清根因是没同步，
            // 不必再用 ls ~/.m2 / mvn dependency:tree 一步步拼证据。
            Tool.of<ProjectDependenciesTool> { ProjectDependenciesTool(project).handle(it) },
            // 交互层：计划锚点与结构化提问（ask_user 会结束本轮等用户回答）。
            Tool.of<TodoWriteTool> { TodoWriteTool().handle(it) },
            Tool.of<AskUserTool> { AskUserTool().handle(it) },
            // 记忆层：把跨会话有效的结论写进长期记忆。
            // 不按开关动态注册：agent 实例按配置缓存在 AgentPool 里，注册表不会跟着设置变；
            // 关闭时由工具自己返回「未写入」，模型不会重试。
            Tool.of<MemoryWriteTool> { MemoryWriteTool(project).handle(it) },
        )
        // 编排层：子代理需要运行期的模型客户端与工具表，只能由装配方（AgentPoolService）
        // 通过 IdeToolContext 传进派发器；没有派发器就不注册，免得模型对它反复重试。
        ideContext.subAgents?.let { tools += DispatchSubAgentTool.tool(it) }
        return tools
    }
}
