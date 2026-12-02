package com.example.ide.chat

import com.example.core.message.Role
import com.example.core.session.SessionUsage
import com.example.core.session.StoredMessage
import com.example.core.session.StoredUsage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.nio.file.Path

/**
 * 子代理会话的落盘存储。
 *
 * 一个会话文件必须能整份读回来：读不回来时 `append` 也会跟着失效（它先读后写），
 * 表现就是窗口里只有第一行 header、正文永远空白——用户看到的是「什么都没发给模型」。
 */
class SubAgentTranscriptStoreTest {

    private fun meta(id: String) = SubAgentTranscriptMeta(
        id = id,
        parentSessionId = "parent",
        type = "explorer",
        task = "扫一遍 api 模块",
        context = "已知结论",
        files = listOf("core/src"),
        step = "1/N",
    )

    private fun userRecord(text: String) = StoredMessage(
        id = "u1",
        role = Role.USER,
        content = text,
    )

    @Test
    fun `header and records round-trip through one file`(@TempDir dir: Path) {
        val store = SubAgentTranscriptStore(dir)
        store.ensure(meta("call_1"))
        store.append("call_1", listOf(userRecord("## 任务\n扫一遍 api 模块")))

        val read = store.meta("call_1")
        assertNotNull(read)
        assertEquals("explorer", read!!.type)
        assertEquals("扫一遍 api 模块", read.task)
        assertEquals(listOf("core/src"), read.files)

        val records = store.records("call_1")
        assertEquals(1, records.size)
        assertEquals(Role.USER, records.single().role)
        assertEquals("## 任务\n扫一遍 api 模块", records.single().content)
        assertEquals(1, records.single().seq)
    }

    /** 首行必须是单行 JSON：写成多行时逐行解析认不出 header，整份文件都读不回来。 */
    @Test
    fun `header is written as a single line`(@TempDir dir: Path) {
        val store = SubAgentTranscriptStore(dir)
        store.ensure(meta("call_2"))

        val firstLine = Files.readAllLines(dir.resolve("call_2.jsonl"), UTF_8).first()
        assertTrue(firstLine.startsWith("{") && firstLine.endsWith("}"), firstLine)
        assertNotNull(store.meta("call_2"))
    }

    /** 旧版本留下的多行 header 仍然要能读，之后再追加也不能把会话写丢。 */
    @Test
    fun `reads a legacy pretty-printed header`(@TempDir dir: Path) {
        val file = dir.resolve("call_3.jsonl")
        Files.createDirectories(dir)
        Files.writeString(
            file,
            """
            {
              "type": "subagent",
              "version": 1,
              "meta": {
                "id": "call_3",
                "type": "executor",
                "task": "补上测试",
                "step": "2/N"
              }
            }
            """.trimIndent() + "\n" +
                """{"seq":1,"id":"u1","role":"USER","content":"补上测试"}""" + "\n",
            UTF_8,
        )

        val store = SubAgentTranscriptStore(dir)
        assertEquals("executor", store.meta("call_3")!!.type)
        assertEquals(1, store.records("call_3").size)

        store.append("call_3", listOf(userRecord("再补一条")))
        val records = store.records("call_3")
        assertEquals(2, records.size)
        assertEquals("再补一条", records.last().content)
        assertEquals(2, records.last().seq)
    }

    /**
     * 回答自己的用量快照要随记录一起读回来。
     *
     * 窗口重开时回复底部的 token / 耗时 chip 全靠它：读不回来就退回「只有复制」，
     * 与派发时看到的数字不是同一组。
     */
    @Test
    fun `answer usage round-trips inside the record`(@TempDir dir: Path) {
        val store = SubAgentTranscriptStore(dir)
        store.ensure(meta("call_7"))
        val answer = StoredMessage(
            id = "a1",
            role = Role.ASSISTANT,
            content = "改完了",
        ).also {
            it.usage = StoredUsage(
                promptTokens = 8_100,
                completionTokens = 640,
                cachedTokens = 6_000,
                seconds = 12.5,
                measured = true,
            )
        }
        store.append("call_7", listOf(answer))

        val saved = store.records("call_7").single().usage
        assertNotNull(saved)
        assertEquals(8_100, saved!!.promptTokens)
        assertEquals(640, saved.completionTokens)
        assertEquals(12.5, saved.seconds, 1e-9)
        assertTrue(saved.measured)
    }

    /** 用量快照是独立的小文件：它与会话正文分开落盘，重开后能读回上一次的数字。 */
    @Test
    fun `usage snapshot round-trips next to the transcript`(@TempDir dir: Path) {
        val store = SubAgentTranscriptStore(dir)
        store.ensure(meta("call_4"))
        store.writeUsage(
            "call_4",
            SessionUsage(estimatedTokens = 12_000, measuredTokens = 11_500, measuredCompletionTokens = 700),
        )

        val saved = store.usage("call_4")
        assertNotNull(saved)
        assertEquals(12_000, saved!!.estimatedTokens)
        assertEquals(11_500, saved.measuredTokens)
        assertEquals(700, saved.measuredCompletionTokens)
        assertFalse(saved.isEmpty)
        // 快照不能写进 jsonl：正文与数字共用一个文件会把它写成读不回来的格式。
        assertTrue(Files.exists(dir.resolve("usage").resolve("call_4.usage.json")))
        assertNotNull(store.meta("call_4"))
    }

    /** 全零快照等同于「没量过」，与主会话的 `SessionUsage.isEmpty` 同一套语义。 */
    @Test
    fun `all-zero usage snapshot reads as absent`(@TempDir dir: Path) {
        val store = SubAgentTranscriptStore(dir)
        store.ensure(meta("call_5"))
        store.writeUsage("call_5", SessionUsage())
        assertNull(store.usage("call_5"))
    }

    /** 删会话时快照一并清掉：同名会话重开（callId 复用）不能读到上一个的数字。 */
    @Test
    fun `delete removes the usage snapshot`(@TempDir dir: Path) {
        val store = SubAgentTranscriptStore(dir)
        store.ensure(meta("call_6"))
        store.writeUsage("call_6", SessionUsage(measuredTokens = 900, measuredCompletionTokens = 100))

        store.delete("call_6")

        assertNull(store.usage("call_6"))
        assertNull(store.meta("call_6"))
        assertFalse(Files.exists(dir.resolve("usage").resolve("call_6.usage.json")))
    }
}
