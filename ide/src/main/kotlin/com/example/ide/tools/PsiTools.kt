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
            Tool.of<WriteFileTool> { WriteFileTool(project).handle(it) },
            Tool.of<ApplyPatchTool> { ApplyPatchTool(project).handle(it) },
        )
    }
}
