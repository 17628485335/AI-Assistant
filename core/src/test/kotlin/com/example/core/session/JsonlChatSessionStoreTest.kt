package com.example.core.session

import com.example.core.message.Role
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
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
    fun `rename keeps index and session header in sync`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession(ChatSessionStore.DEFAULT_TITLE)
        assertEquals("Empty Chat", meta.title)
        store.appendMessages(meta.id, listOf(StoredMessage(role = Role.USER, content = "帮我看下缓存失效的问题")))
        store.renameSession(meta.id, "缓存失效排查")
        store.close()

        // 索引在：标题来自 index.json，且重写 header 不会丢消息。
        val reopened = JsonlChatSessionStore(dir)
        assertEquals("缓存失效排查", reopened.listSessions().single().title)
        assertEquals(1, reopened.loadMessages(meta.id).size)
        reopened.close()

        // 索引丢失：按会话文件头重建，标题也不应退回默认值。
        Files.delete(dir.resolve("index.json"))
        val rebuilt = JsonlChatSessionStore(dir)
        assertEquals("缓存失效排查", rebuilt.listSessions().single().title)
        rebuilt.close()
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

    @Test
    fun `session file starts with header and survives index loss`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        store.appendMessages(meta.id, listOf(StoredMessage(role = Role.USER, content = "你好")))
        store.close()

        val file = dir.resolve("sessions").resolve("${meta.id}.jsonl")
        val lines = Files.readAllLines(file, UTF_8)
        assertEquals(2, lines.size)
        assertTrue(lines[0].contains("\"type\":\"header\""))
        assertTrue(lines[0].contains(meta.id))
        assertTrue(lines[0].contains("Chat 1"))

        Files.delete(dir.resolve("index.json"))

        val reopened = JsonlChatSessionStore(dir)
        val restored = reopened.listSessions().single()
        assertEquals(meta.id, restored.id)
        assertEquals("Chat 1", restored.title)
        assertEquals(meta.createdAt, restored.createdAt)
        assertEquals(1, restored.messageCount)
        assertEquals(listOf("你好"), reopened.loadMessages(meta.id).map { it.content })
    }

    @Test
    fun `clearMessages keeps header so session survives index loss`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        store.appendMessages(meta.id, listOf(StoredMessage(role = Role.USER, content = "hello")))
        store.clearMessages(meta.id)
        store.close()

        val file = dir.resolve("sessions").resolve("${meta.id}.jsonl")
        assertTrue(Files.exists(file))
        assertEquals(1, Files.readAllLines(file, UTF_8).size)

        Files.delete(dir.resolve("index.json"))

        val reopened = JsonlChatSessionStore(dir)
        val restored = reopened.listSessions().single()
        assertEquals(meta.id, restored.id)
        assertEquals("Chat 1", restored.title)
        assertEquals(0, restored.messageCount)
        assertTrue(reopened.loadMessages(meta.id).isEmpty())
    }

    @Test
    fun `legacy file without header is still recovered from disk`(@TempDir dir: Path) {
        val legacyId = "legacy-session"
        val sessionsDir = dir.resolve("sessions")
        Files.createDirectories(sessionsDir)
        Files.writeString(
            sessionsDir.resolve("$legacyId.jsonl"),
            "{\"seq\":1,\"role\":\"USER\",\"content\":\"hi\"}\n",
        )

        val store = JsonlChatSessionStore(dir)
        val restored = store.listSessions().single()
        assertEquals(legacyId, restored.id)
        assertEquals(1, restored.messageCount)
        assertEquals(listOf("hi"), store.loadMessages(legacyId).map { it.content })

        val appended = StoredMessage(role = Role.ASSISTANT, content = "hello")
        store.appendMessages(legacyId, listOf(appended))

        // 追加时会重写成带 header 的新格式，消息保持原顺序。
        val lines = Files.readAllLines(sessionsDir.resolve("$legacyId.jsonl"), UTF_8)
        assertEquals(3, lines.size)
        assertTrue(lines[0].contains("\"type\":\"header\""))
        assertEquals(listOf("hi", "hello"), store.loadMessages(legacyId).map { it.content })
    }
}
