package com.example.core.agent

import com.example.core.message.Message
import com.example.core.message.Role
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

interface Agent {

    /** 追加式入口：把 [userInput] 包装成 user 消息追加到 [initialContext] 之后。 */
    fun run(
        userInput: String,
        initialContext: List<Message> = emptyList(),
        onToken: (String) -> Unit = {},
    ): AgentResult

    fun runStream(
        userInput: String,
        initialContext: List<Message> = emptyList(),
    ): Flow<AgentStreamEvent> = flow {
        val tokens = mutableListOf<String>()
        val result = run(userInput, initialContext) { tokens += it }
        tokens.forEach { emit(AgentStreamEvent.Token(it)) }
        emit(AgentStreamEvent.Complete(result))
    }

    /**
     * 完整上下文入口：直接使用调用方组装好的消息序列（system + 历史 + 本轮 user），
     * 最后一条必须是 user 消息，agent 不再自行追加。
     *
     * 默认实现拆出最后一条 user 走旧入口，便于只实现了追加式 API 的 Agent 复用。
     */
    fun run(messages: List<Message>, onToken: (String) -> Unit = {}): AgentResult {
        val last = messages.lastOrNull()
        if (last == null || last.role != Role.USER) return AgentResult(messages.toList(), "", 0)
        return run(last.content.orEmpty(), messages.dropLast(1), onToken)
    }

    fun runStream(messages: List<Message>): Flow<AgentStreamEvent> = flow {
        val tokens = mutableListOf<String>()
        val result = run(messages) { tokens += it }
        tokens.forEach { emit(AgentStreamEvent.Token(it)) }
        emit(AgentStreamEvent.Complete(result))
    }
}
