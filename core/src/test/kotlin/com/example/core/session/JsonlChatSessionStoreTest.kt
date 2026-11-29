package com.example.core.session

import com.example.core.message.Role
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class JsonlChatSessionStoreTest {

    @Test
    fun `persists sessions and messages across reopen`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        store.setActiveSessionId(meta.id)
        store.appendMessages(
            meta.id,
            listOf(
                StoredMessage(role = Role.USER, content = "你好"),
                StoredMessage(role = Role.ASSISTANT, content = "有什么可以帮你？"),
            ),
        )
        store.close()

        val reopened = JsonlChatSessionStore(dir)
        val sessions = reopened.listSessions()
        assertEquals(1, sessions.size)
        assertEquals(meta.id, reopened.getActiveSessionId())
        assertEquals(2, sessions.single().messageCount)

        val messages = reopened.loadMessages(meta.id)
        assertEquals(listOf(1, 2), messages.map { it.seq })
        assertEquals(listOf(Role.USER, Role.ASSISTANT), messages.map { it.role })
        assertEquals("你好", messages[0].content)
        assertEquals("有什么可以帮你？", messages[1].content)
    }

    @Test
    fun `persists thinking and tool process records across reopen`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        store.appendMessages(
            meta.id,
            listOf(
                StoredMessage(role = Role.USER, content = "运行测试"),
                StoredMessage.thinking("先查看构建脚本，再运行测试"),
                StoredMessage.tool(
                    name = "run_command",
                    arguments = "{\"command\":\"./gradlew test\"}",
                    result = "exitCode=0\nBUILD SUCCESSFUL",
                    ok = true,
                    callId = "call-1",
                ),
                StoredMessage(role = Role.ASSISTANT, content = "测试通过"),
            ),
        )
        store.close()

        val reopened = JsonlChatSessionStore(dir)
        val messages = reopened.loadMessages(meta.id)
        assertEquals(4, messages.size)
        assertEquals(StoredMessage.KIND_MESSAGE, messages[0].kind)
        assertEquals(StoredMessage.KIND_THINKING, messages[1].kind)
        assertEquals("先查看构建脚本，再运行测试", messages[1].content)
        assertEquals(StoredMessage.KIND_TOOL, messages[2].kind)
        assertEquals("run_command", messages[2].toolName)
        assertEquals(true, messages[2].ok)
        assertEquals("exitCode=0\nBUILD SUCCESSFUL", messages[2].content)
        assertEquals(StoredMessage.KIND_MESSAGE, messages[3].kind)
    }

    @Test
    fun `clear and delete update persisted index`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val first = store.createSession("Chat 1")
        val second = store.createSession("Chat 2")
        store.appendMessages(first.id, listOf(StoredMessage(role = Role.USER, content = "hello")))

        store.clearMessages(first.id)
        assertEquals(0, store.listSessions().single { it.id == first.id }.messageCount)
        assertTrue(store.loadMessages(first.id).isEmpty())

        store.deleteSession(second.id)
        assertEquals(listOf(first.id), store.listSessions().map { it.id })
        assertEquals(first.id, store.getActiveSessionId())
    }
}
