package com.example.core.llm

import com.example.core.message.Message
import com.example.core.tool.ToolSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * 用户停止本轮时统一抛出的文案。
 *
 * 走异常是因为取消可能发生在「已经发出请求、还没收到任何事件」的时候（等首个 token、
 * 退避重试中、阻塞在 socket 读上），这时没有任何事件通道可以告知取消。
 * 界面把带这个文案的取消归入「已取消」，不会当成请求失败。
 */
internal const val CANCELED_MESSAGE = "本轮已取消"

interface LlmClient {
    /**
     * 安装「即将重试」的通知器；null = 移除。
     *
     * 默认空实现：旁路请求（标题、润色、轮末预测）与测试替身不关心进度。
     * 真实的客户端会在每次退避等待开始前回调一次通知，等待结束、准备重发时再回调一次 null，
     * 让界面撤掉已经过期的「N 秒后重试」。回调跑在**请求线程**上，
     * 实现必须自行切到 UI 线程再改状态。
     */
    fun setRetryListener(listener: ((LlmRetryNotice?) -> Unit)?) {}

    /**
     * 开启新一轮：在挂停止句柄之前清掉上一轮的取消状态。
     *
     * 默认空实现：没有连接状态的测试替身与旁路请求无需处理。
     * 真实客户端在这里清标记；之后（哪怕请求还没真正发出）点停止都不会被流启动时的初始化冲掉。
     */
    fun beginTurn() {}

    /**
     * 中断正在进行的流式读取（用户点停止）。
     *
     * 默认空实现：测试替身与旁路请求没有可中断的连接。
     * 真实客户端会同时取消「还在等响应头」的请求和「已经拿到响应体」的读取：
     * 只关响应体时，前者要一直等到请求超时；只靠收集端的取消标记更不行，
     * 首个 token 到达之前根本没有事件可检查。
     */
    fun cancelStream() {}

    fun chat(
        messages: List<Message>,
        tools: List<ToolSpec> = emptyList(),
        onToken: (String) -> Unit = {},
    ): LlmResponse

    fun chatStream(
        messages: List<Message>,
        tools: List<ToolSpec> = emptyList(),
    ): Flow<LlmStreamEvent> = flow {
        val tokens = mutableListOf<String>()
        val response = chat(messages, tools) { tokens += it }
        tokens.forEach { emit(LlmStreamEvent.Token(it)) }
        emit(LlmStreamEvent.Complete(response))
    }
}
