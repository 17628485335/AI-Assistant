package com.example.core.tool

/**
 * 一次工具调用的结果。
 *
 * [images]、[stop]、[conclusive] 与 [noNewInfo] 是给 agent 用的控制位，不是给模型看的文本：
 * - [images]：OpenAI 协议的 tool 消息只能带文本，agent 会在其后补一条带图消息；
 * - [stop]：本轮到此结束（`ask_user` 提问后必须停下来等用户回答）；
 * - [conclusive]：这条线索已经查到底，agent 可拦掉后续同类取证；
 * - [noNewInfo]：结果确定但没有任何新信息（零命中），不该计入「本轮有收获」。
 *
 * [changes] 同理不是给模型看的：它是文件变更的前后全文，只经流式事件交给宿主（画 diff / 撤销）。
 */
data class ToolResult(
    val ok: Boolean,
    val content: String,
    val images: List<String> = emptyList(),
    val stop: Boolean = false,
    val conclusive: Boolean = false,
    val noNewInfo: Boolean = false,
    /** 这次调用造成的文件变更（绝对路径 + 前后全文）；不改文件的工具为空。 */
    val changes: List<ToolFileChange> = emptyList(),
)
