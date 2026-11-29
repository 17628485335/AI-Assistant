package com.example.core.session

import com.example.core.message.AiMessage
import com.example.core.message.HumanMessage
import com.example.core.message.Message
import com.example.core.message.Role
import com.example.core.message.SystemMessage
import com.example.core.message.ToolCall
import com.example.core.message.ToolMessage
import java.util.UUID

data class StoredMessage(
    var seq: Int = 0,
    var id: String = "",
    var role: Role = Role.USER,
    var content: String? = null,
    var toolCalls: List<StoredToolCall> = emptyList(),
    var toolCallId: String? = null,
    var createdAt: Long = 0L,
    var kind: String = KIND_MESSAGE,
    var ok: Boolean? = null,
    var toolName: String? = null,
    var toolArgs: String? = null,
    var round: Int = 0,
) {
    companion object {
        const val KIND_MESSAGE = "message"
        const val KIND_THINKING = "thinking"
        const val KIND_TOOL = "tool"
        const val KIND_PROCESS_TEXT = "process_text"

        fun thinking(
            content: String,
            round: Int = 0,
            createdAt: Long = System.currentTimeMillis(),
        ): StoredMessage = StoredMessage(
            id = UUID.randomUUID().toString(),
            role = Role.ASSISTANT,
            content = content,
            createdAt = createdAt,
            kind = KIND_THINKING,
            round = round,
        )

        fun processText(
            content: String,
            round: Int = 0,
            createdAt: Long = System.currentTimeMillis(),
        ): StoredMessage = StoredMessage(
            id = UUID.randomUUID().toString(),
            role = Role.ASSISTANT,
            content = content,
            createdAt = createdAt,
            kind = KIND_PROCESS_TEXT,
            round = round,
        )

        fun tool(
            name: String,
            arguments: String,
            result: String,
            ok: Boolean,
            callId: String = "",
            round: Int = 0,
            createdAt: Long = System.currentTimeMillis(),
        ): StoredMessage = StoredMessage(
            id = UUID.randomUUID().toString(),
            role = Role.TOOL,
            content = result,
            toolCallId = callId,
            createdAt = createdAt,
            kind = KIND_TOOL,
            ok = ok,
            toolName = name,
            toolArgs = arguments,
            round = round,
        )
    }
}


fun Message.toStored(createdAt: Long = System.currentTimeMillis()): StoredMessage = StoredMessage(
    id = UUID.randomUUID().toString(),
    role = role,
    content = content,
    toolCalls = toolCalls.map { StoredToolCall(it.id, it.name, it.arguments) },
    toolCallId = toolCallId,
    createdAt = createdAt,
    kind = StoredMessage.KIND_MESSAGE,
)
