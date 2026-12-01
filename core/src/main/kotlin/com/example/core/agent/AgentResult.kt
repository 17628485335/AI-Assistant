package com.example.core.agent
import com.example.core.message.Message

data class AgentResult(
    val messages: List<Message>,
    val answer: String,
    val steps: Int,
    /** 最后一次 LLM 调用的结束原因（stop / length / tool_calls …），便于排查空回答。 */
    val finishReason: String? = null,
    /**
     * 本轮是被工具主动结束的（如 ask_user）：问题是给用户看的，不是在等模型继续。
     *
     * 这种轮次没有「最终回答」是正常现象，调用方不能当作「模型没回」去提示错误。
     */
    val awaitingUserInput: Boolean = false,
)
