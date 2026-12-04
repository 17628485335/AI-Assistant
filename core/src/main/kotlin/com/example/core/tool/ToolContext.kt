package com.example.core.tool

interface ToolContext {
    /**
     * 联网搜索（DeepSeek 官方 Search 接口）使用的 API Key。
     *
     * 空串时 `web_search` 只回一句配置提示：不同厂商的 Key 不能互用，
     * 复用逻辑（留空则取当前模型的 Key）由 IDE 层的设置决定。
     */
    val searchApiKey: String get() = ""
}
