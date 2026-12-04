package com.example.core.tools
import com.example.core.search.DeepSeekSearchClient
import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.example.core.tool.ToolMeta

@ToolMeta(
    name = "web_search",
    description = "使用 DeepSeek 搜索接口检索互联网，获取最新信息、文档或实时资料。",
    icon = ToolIcons.WEB_SEARCH,
    params = [
        ToolParam(name = "query", description = "搜索关键词或问题", required = true),
        ToolParam(name = "max_results", type = ToolParamType.INTEGER, description = "返回结果数量，1-10，默认 5"),
    ],
)
class WebSearchTool(private val apiKey: String) {
    fun handle(args: Map<String, Any?>): String {
        val query = args["query"] as? String ?: return "缺少 query 参数"
        val maxResults = (args["max_results"] as? Number)?.toInt() ?: 5
        return DeepSeekSearchClient(apiKey).search(query, maxResults)
    }
}
