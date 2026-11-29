package com.example.core.agent
import com.example.core.message.Message

data class AgentResult(
    val messages: List<Message>,
    val answer: String,
    val steps: Int,
    /** 最后一次 LLM 调用的结束原因（stop / length / tool_calls …），便于排查空回答。 */
    val finishReason: String? = null,
)
