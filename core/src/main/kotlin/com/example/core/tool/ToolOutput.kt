package com.example.core.tool

/**
 * 工具的结构化输出。
 *
 * 为什么不是纯字符串：有四个能力必须由工具本身表达，而不是靠模型猜——
 * - [images]：`read_image` 读到的图要真正进入下一轮请求（OpenAI 协议里 tool 消息只能带文本，
 *   所以由 agent 在 tool 结果之后补一条带图的消息）；
 * - [stop]：`ask_user` 提问后必须结束本轮，等用户回答，而不是继续自问自答地调工具；
 * - [conclusive]：这次调用已经把某条线索查到底了，再查同类事实不会改变答案。
 * - [noNewInfo]：这次调用什么都没查到（零命中、零输出），可以确定但没有任何新信息；
 * - [changes]：这次调用造成的文件变更，带执行前后的全文。
 *   子代理跑在独立上下文里，它是宿主事后唯一能画出 diff、能撤销的依据。
 *
 * 绝大多数工具只返回文本，`Tool.of` 会把字符串自动包成本类型，调用点不用改。
 */
data class ToolOutput(
    val text: String,
    /** 图片 data URL（`data:image/png;base64,…`）。 */
    val images: List<String> = emptyList(),
    /**
     * true = 这一步要求把控制权交回用户（`ask_user`）：结束当前执行段，
     * 由 agent 把内容作为这一段的结果；用户下一条消息开启下一段（仍是同一轮对话）。
     */
    val stop: Boolean = false,
    /**
     * true = 本次结果已给出结论，后续同类取证不会改变答案。
     *
     * 与 [stop] 的区别：`stop` 是「本轮到此为止」，本标记只是「这条线索到此为止」，
     * 模型仍可继续做别的事（改代码、跑测试）。是否拦截后续取证由 agent 决定。
     */
    val conclusive: Boolean = false,
    /**
     * true = 结果本身是确定的「什么都没有」：搜索零命中、列举空目录一类。
     *
     * 为什么单独一个位：这种结果长度往往够长、内容每次又不同，按「输出指纹重复」判定
     * 永远抓不到，agent 会把它当成一步进展——实测就是这个缺口让「搜不到 → 换个词再搜 →
     * 仍然搜不到」的来回白付了好几轮请求。由工具直接声明「没有信息」，agent 才能计入停滞。
     */
    val noNewInfo: Boolean = false,
    /** 这次调用造成的文件变更（绝对路径 + 前后全文）；不改文件的工具留空。 */
    val changes: List<ToolFileChange> = emptyList(),
) {
    companion object {
        fun text(text: String): ToolOutput = ToolOutput(text)
    }
}
