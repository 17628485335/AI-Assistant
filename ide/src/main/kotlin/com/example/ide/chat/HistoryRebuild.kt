package com.example.ide.chat

import com.example.core.message.Message
import com.example.core.message.Role
import com.example.core.session.StoredMessage
import com.example.core.session.toMessage

/**
 * 从落盘记录重建请求历史。
 *
 * 工具结果只落一份（kind=tool 记录，内容与历史里的 tool 消息逐字节相同），
 * 因此这里按 assistant 的 toolCalls 顺序展开成 tool 消息：顺序与在线时一致
 * （紧跟对应的 tool_calls），重启后下一轮的前缀缓存才不会因为顺序不同而失效。
 *
 * 旧会话文件里还有单独存的 role=TOOL 记录（上一版双写的产物），一律跳过——
 * 否则同一次调用会出现两条相同 tool_call_id 的消息，请求直接被服务端判 400。
 * 反过来，assistant 声明了 tool_call 却找不到结果记录（旧版本中断留下的），
 * 也不再补一条空消息：宁可少一条，也不产生服务端会拒绝的历史。
 */
internal fun rebuildHistory(
    stored: List<StoredMessage>,
    imagesByRecord: Map<StoredMessage, List<String>> = emptyMap(),
): List<Message> {
    // callId → 结果正文：UI 投影与旧的历史投影内容相同，谁后写都一样。
    val results = HashMap<String, String>()
    for (item in stored) {
        val callId = item.toolCallId?.takeIf { it.isNotBlank() } ?: continue
        if (item.kind == StoredMessage.KIND_TOOL || item.role == Role.TOOL) {
            results[callId] = item.content.orEmpty()
        }
    }
    val history = ArrayList<Message>(stored.size)
    for (item in stored) {
        if (item.kind != StoredMessage.KIND_MESSAGE) continue
        val message = item.toMessage(imagesByRecord[item].orEmpty())
        if (message.role == Role.TOOL) continue
        history += message
        if (message.role != Role.ASSISTANT) continue
        for (call in message.toolCalls) {
            val result = results[call.id] ?: continue
            history += Message.tool(result, call.id)
        }
    }
    return history
}
