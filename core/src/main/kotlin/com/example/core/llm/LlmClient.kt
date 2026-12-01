package com.example.core.llm

import com.example.core.message.Message
import com.example.core.tool.ToolSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

interface LlmClient {
    /**
     * 安装「即将重试」的通知器；null = 移除。
     *
     * 默认空实现：旁路请求（标题、润色、轮末预测）与测试替身不关心进度。
     * 真实的客户端会在每次退避等待开始前回调一次；回调跑在**请求线程**上，
     * 实现必须自行切到 UI 线程再改状态。
     */
    fun setRetryListener(listener: ((LlmRetryNotice) -> Unit)?) {}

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
