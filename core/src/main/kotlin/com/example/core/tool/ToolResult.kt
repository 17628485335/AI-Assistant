package com.example.core.tool

/**
 * 一次工具调用的结果。
 *
 * [images]、[stop] 与 [conclusive] 是给 agent 用的控制位，不是给模型看的文本：
 * - [images]：OpenAI 协议的 tool 消息只能带文本，agent 会在其后补一条带图消息；
 * - [stop]：本轮到此结束（`ask_user` 提问后必须停下来等用户回答）；
 * - [conclusive]：这条线索已经查到底，agent 可拦掉后续同类取证。
 */
data class ToolResult(
    val ok: Boolean,
    val content: String,
    val images: List<String> = emptyList(),
    val stop: Boolean = false,
    val conclusive: Boolean = false,
)
