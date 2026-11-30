package com.example.ide.tools

import com.example.core.tool.Tool
import com.example.core.tool.ToolContext
import com.example.core.tool.ToolProvider
import com.intellij.openapi.project.Project

class PsiTools : ToolProvider {
    override fun provide(context: ToolContext): List<Tool> {
        val project = (context as? IdeToolContext)?.project ?: return emptyList()
        return listOf(
            Tool.of<ReadFileTool> { ReadFileTool(project).handle(it) },
            Tool.of<ApplyEditTool> { ApplyEditTool(project).handle(it) },
            Tool.of<ListDirectoryTool> { ListDirectoryTool(project).handle(it) },
            Tool.of<GlobFileTool> { GlobFileTool(project).handle(it) },
            Tool.of<SearchCodeTool> { SearchCodeTool(project).handle(it) },
            Tool.of<FindSymbolTool> { FindSymbolTool(project).handle(it) },
            Tool.of<RunCommandTool> { RunCommandTool(project).handle(it) },
            // 长驻进程：启动 → 读日志 → 停止，避免 nohup/sleep/curl 的探测循环。
            Tool.of<StartProcessTool> { StartProcessTool(project).handle(it) },
            Tool.of<ReadLogTool> { ReadLogTool(project).handle(it) },
            Tool.of<StopProcessTool> { StopProcessTool(project).handle(it) },
            Tool.of<WriteFileTool> { WriteFileTool(project).handle(it) },
            Tool.of<ApplyPatchTool> { ApplyPatchTool(project).handle(it) },
            // 语义层与验证层：改完代码后先看诊断、查引用，再用 run_tests 做闭环。
            Tool.of<FileOutlineTool> { FileOutlineTool(project).handle(it) },
            Tool.of<FindReferencesTool> { FindReferencesTool(project).handle(it) },
            Tool.of<ReadDiagnosticsTool> { ReadDiagnosticsTool(project).handle(it) },
            Tool.of<RunTestsTool> { RunTestsTool(project).handle(it) },
            Tool.of<GitInfoTool> { GitInfoTool(project).handle(it) },
            Tool.of<RenameSymbolTool> { RenameSymbolTool(project).handle(it) },
            Tool.of<LibraryApiTool> { LibraryApiTool(project).handle(it) },
        )
    }
}
