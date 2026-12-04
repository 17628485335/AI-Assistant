package com.example.core.session

import com.example.core.message.Role
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class TurnRecorderTest {

    @Test
    fun `process records land on disk as soon as they arrive`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        val recorder = TurnRecorder(meta.id, store)

        recorder.add(StoredMessage.thinking("先看构建脚本"))
        assertEquals(1, store.loadMessages(meta.id).size)

        recorder.add(StoredMessage.processText("准备运行测试"))
        assertEquals(2, store.loadMessages(meta.id).size)

        recorder.add(
            StoredMessage.tool(
                name = "run_command",
                arguments = """{"command":"gradle test"}""",
                result = "ok",
                ok = true,
                callId = "call-1",
            ),
        )
        assertEquals(3, store.loadMessages(meta.id).size)
        store.close()
    }

    @Test
    fun `flush does not duplicate records and deferred tail keeps answer order`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        val recorder = TurnRecorder(meta.id, store)

        recorder.add(StoredMessage.thinking("先看构建脚本"))
        val tail = StoredMessage.tool(
            name = "ask_user",
            arguments = """{"question":"按计划执行吗？"}""",
            result = "按计划执行吗？",
            ok = true,
            callId = "call-2",
        )
        recorder.add(tail, defer = true)

        val flushed = recorder.flushPending(skip = tail)
        assertEquals(listOf(tail), flushed)
        // 尾卡还没写，过程说明也没有重复写。
        assertEquals(1, store.loadMessages(meta.id).size)

        store.appendMessages(
            meta.id,
            listOf(StoredMessage(role = Role.ASSISTANT, content = "最终回答"), flushed.single()),
        )
        val messages = store.loadMessages(meta.id)
        assertEquals(3, messages.size)
        assertEquals("先看构建脚本", messages[0].content)
        assertEquals("最终回答", messages[1].content)
        assertEquals("按计划执行吗？", messages[2].content)
        store.close()
    }

    @Test
    fun `write failure stays pending and is retried on flush`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        var errors = 0
        var fail = true
        val failingStore = object : ChatSessionStore by store {
            override fun appendMessages(sessionId: String, messages: List<StoredMessage>) {
                if (fail) throw IllegalStateException("disk full")
                store.appendMessages(sessionId, messages)
            }
        }
        val recorder = TurnRecorder(meta.id, failingStore, onWriteError = { errors++ })

        val record = StoredMessage.thinking("先查一下")
        recorder.add(record)
        assertEquals(1, errors)
        assertTrue(store.loadMessages(meta.id).isEmpty())

        fail = false
        recorder.flushPending()
        assertEquals(1, store.loadMessages(meta.id).size)
        // 成功后不再重复写。
        recorder.flushPending()
        assertEquals(1, store.loadMessages(meta.id).size)
        store.close()
    }
}
