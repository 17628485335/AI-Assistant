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
    var changes: List<StoredFileChange> = emptyList(),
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
            changes: List<StoredFileChange> = emptyList(),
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
            changes = changes,
        )
    }
}

/**
 * 一条落盘的写文件变更摘要。
 *
 * 只存展示与回看所需的最小集合：路径、状态、增删统计与行级 diff。
 * 不落前后全文：一个文件每轮就要多存两份正文，会话文件会成倍变大；
 * 代价是恢复后的「查看变更」无法重开左右对照，只显示这份 diff 文本。
 * [kind] 存枚举名（CREATE / MODIFY / DELETE），由 UI 层映射回展示枚举。
 */
data class StoredFileChange(
    var path: String = "",
    var kind: String = "",
    var added: Int = 0,
    var removed: Int = 0,
    var diff: String = "",
    var toolName: String = "",
    var absolutePath: String = "",
)

/**
 * 是否为一条可去重的工具执行记录。
 *
 * 只有带 callId 的 tool 记录能按调用去重；没有 callId 的老数据无处比对，
 * 保持原样写入，避免把同一工具的不同轮次误当成重复。
 */
fun StoredMessage.isToolRecord(): Boolean = kind == StoredMessage.KIND_TOOL && !toolCallId.isNullOrBlank()


fun Message.toStored(createdAt: Long = System.currentTimeMillis()): StoredMessage = StoredMessage(
    id = UUID.randomUUID().toString(),
    role = role,
    content = content,
    toolCalls = toolCalls.map { StoredToolCall(it.id, it.name, it.arguments) },
    toolCallId = toolCallId,
    createdAt = createdAt,
    kind = StoredMessage.KIND_MESSAGE,
)
