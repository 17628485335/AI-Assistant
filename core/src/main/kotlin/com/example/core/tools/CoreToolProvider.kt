package com.example.core.tools
import com.example.core.tool.Tool
import com.example.core.tool.ToolProvider
import com.example.core.tool.ToolContext

class CoreToolProvider : ToolProvider {
    override fun provide(context: ToolContext): List<Tool> = listOf(
        Tool.of<WebSearchTool> { WebSearchTool(context.searchApiKey).handle(it) },
        Tool.of<FetchUrlTool> { FetchUrlTool().handle(it) },
    )
}
