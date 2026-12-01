package com.example.ide.chat

import com.example.core.message.Role
import com.example.core.session.StoredMessage
import com.example.core.session.StoredToolCall
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 落盘记录 → 请求历史的重建。
 *
 * 工具结果现在只存一份（kind=tool），历史里的 tool 消息靠这里的展开还原；
 * 重建错了会直接把下一轮请求打断（tool_calls 与 tool 消息必须成对且相邻）。
 */
class HistoryRebuildTest {

    private fun call(id: String) = listOf(StoredToolCall(id, "read_file", """{"path":"A.java"}"""))

    @Test
    fun `expands tool calls from the single tool record`() {
        val uiTool = StoredMessage.tool(
            name = "read_file",
            arguments = """{"path":"A.java"}""",
            result = "class A {}",
            ok = true,
            callId = "c1",
            round = 1,
        )
        val stored = listOf(
            StoredMessage(role = Role.USER, content = "看看 A", kind = StoredMessage.KIND_MESSAGE),
            // 界面投影先落盘，历史投影在轮末；两者的顺序本来就不一致。
            uiTool,
            StoredMessage(
                role = Role.ASSISTANT,
                content = "",
                toolCalls = call("c1"),
                kind = StoredMessage.KIND_MESSAGE,
            ),
            StoredMessage(role = Role.ASSISTANT, content = "A 没有问题", kind = StoredMessage.KIND_MESSAGE),
        )

        val history = rebuildHistory(stored)

        assertEquals(listOf(Role.USER, Role.ASSISTANT, Role.TOOL, Role.ASSISTANT), history.map { it.role })
        // tool 消息必须紧跟声明它的 assistant，并且带同一个 callId。
        assertEquals("c1", history[1].toolCalls.single().id)
        assertEquals("c1", history[2].toolCallId)
        assertEquals("class A {}", history[2].content)
    }

    @Test
    fun `ignores legacy tool records stored as plain messages`() {
        val stored = listOf(
            StoredMessage(role = Role.USER, content = "看看 A", kind = StoredMessage.KIND_MESSAGE),
            StoredMessage(
                role = Role.ASSISTANT,
                content = "",
                toolCalls = call("c1"),
                kind = StoredMessage.KIND_MESSAGE,
            ),
            // 旧版本双写留下的历史投影：内容与 kind=tool 那条完全相同。
            StoredMessage(role = Role.TOOL, content = "class A {}", toolCallId = "c1", kind = StoredMessage.KIND_MESSAGE),
            StoredMessage.tool(
                name = "read_file",
                arguments = """{"path":"A.java"}""",
                result = "class A {}",
                ok = true,
                callId = "c1",
                round = 1,
            ),
            StoredMessage(role = Role.ASSISTANT, content = "A 没有问题", kind = StoredMessage.KIND_MESSAGE),
        )

        val history = rebuildHistory(stored)

        // 只出现一条 tool 消息：两条会让服务端看到重复的 tool_call_id。
        assertEquals(1, history.count { it.role == Role.TOOL })
        assertEquals(listOf(Role.USER, Role.ASSISTANT, Role.TOOL, Role.ASSISTANT), history.map { it.role })
    }

    @Test
    fun `drops tool calls without a matching result`() {
        val stored = listOf(
            StoredMessage(role = Role.USER, content = "看看 A", kind = StoredMessage.KIND_MESSAGE),
            StoredMessage(
                role = Role.ASSISTANT,
                content = "",
                toolCalls = call("c1") + call("c2"),
                kind = StoredMessage.KIND_MESSAGE,
            ),
            StoredMessage.tool(
                name = "read_file",
                arguments = "{}",
                result = "class A {}",
                ok = true,
                callId = "c1",
                round = 1,
            ),
        )

        val history = rebuildHistory(stored)

        assertEquals(1, history.count { it.role == Role.TOOL })
        assertTrue(history.none { it.role == Role.TOOL && it.toolCallId == "c2" })
    }
}
