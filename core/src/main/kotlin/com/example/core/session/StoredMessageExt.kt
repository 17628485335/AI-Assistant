package com.example.core.session

import com.example.core.message.AiMessage
import com.example.core.message.HumanMessage
import com.example.core.message.Message
import com.example.core.message.Role
import com.example.core.message.SystemMessage
import com.example.core.message.ToolCall
import com.example.core.message.ToolMessage
import java.util.UUID

/**
 * 落盘记录 → 请求用消息。
 *
 * @param images 这条消息的图片 data URL（由会话存储按 [StoredMessage.images] 读回）；
 *   只对用户消息生效，其它角色即使传了也忽略——只有多模态用户消息能带图。
 */
fun StoredMessage.toMessage(images: List<String> = emptyList()): Message = when (role) {
    Role.SYSTEM -> SystemMessage(content.orEmpty())
    Role.USER -> HumanMessage(content.orEmpty(), images)
    Role.ASSISTANT -> AiMessage(content, toolCalls.map { ToolCall(it.id, it.name, it.arguments) })
    Role.TOOL -> ToolMessage(content.orEmpty(), toolCallId.orEmpty())
}
