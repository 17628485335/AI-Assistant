package com.example.core.tool

/**
 * 工具的结构化输出。
 *
 * 为什么不是纯字符串：有三个能力必须由工具本身表达，而不是靠模型猜——
 * - [images]：`read_image` 读到的图要真正进入下一轮请求（OpenAI 协议里 tool 消息只能带文本，
 *   所以由 agent 在 tool 结果之后补一条带图的消息）；
 * - [stop]：`ask_user` 提问后必须结束本轮，等用户回答，而不是继续自问自答地调工具；
 * - [conclusive]：这次调用已经把某条线索查到底了，再查同类事实不会改变答案。
 *
 * 绝大多数工具只返回文本，`Tool.of` 会把字符串自动包成本类型，调用点不用改。
 */
data class ToolOutput(
    val text: String,
    /** 图片 data URL（`data:image/png;base64,…`）。 */
    val images: List<String> = emptyList(),
    /** true = 执行完这一步就结束本轮（不再请求模型），由 agent 负责把它变成最终回答。 */
    val stop: Boolean = false,
    /**
     * true = 本次结果已给出结论，后续同类取证不会改变答案。
     *
     * 与 [stop] 的区别：`stop` 是「本轮到此为止」，本标记只是「这条线索到此为止」，
     * 模型仍可继续做别的事（改代码、跑测试）。是否拦截后续取证由 agent 决定。
     */
    val conclusive: Boolean = false,
) {
    companion object {
        fun text(text: String): ToolOutput = ToolOutput(text)
    }
}
