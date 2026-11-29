package com.example.core.session

import com.example.core.message.AiMessage
import com.example.core.message.HumanMessage
import com.example.core.message.Message
import com.example.core.message.Role
import com.example.core.message.SystemMessage
import com.example.core.message.ToolCall
import com.example.core.message.ToolMessage
import java.util.UUID

fun StoredMessage.toMessage(): Message = when (role) {
    Role.SYSTEM -> SystemMessage(content.orEmpty())
    Role.USER -> HumanMessage(content.orEmpty())
    Role.ASSISTANT -> AiMessage(content, toolCalls.map { ToolCall(it.id, it.name, it.arguments) })
    Role.TOOL -> ToolMessage(content.orEmpty(), toolCallId.orEmpty())
}
