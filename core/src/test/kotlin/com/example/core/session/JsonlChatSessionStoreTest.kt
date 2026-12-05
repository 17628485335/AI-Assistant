package com.example.core.session

import com.example.core.message.HumanMessage
import com.example.core.message.Role
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.nio.file.Path

class JsonlChatSessionStoreTest {

    /** 1×1 透明 PNG：只验证字节往返，不需要能看的图。 */
    private val IMAGE_DATA_URL =
        "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="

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
    fun `answer usage survives a restart`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        store.appendMessages(
            meta.id,
            listOf(
                StoredMessage(role = Role.USER, content = "跑一下测试"),
                StoredMessage(role = Role.ASSISTANT, content = "全部通过").also { answer ->
                    answer.usage = StoredUsage(
                        promptTokens = 1200,
                        completionTokens = 300,
                        cachedTokens = 800,
                        cacheMissTokens = 400,
                        reasoningTokens = 120,
                        seconds = 12.5,
                        measured = true,
                    )
                },
            ),
        )
        store.close()

        val reopened = JsonlChatSessionStore(dir)
        val messages = reopened.loadMessages(meta.id)
        // 提问没有 chip，字段保持 null：不能读出一个空快照把「没量过」当成 0 token。
        assertNull(messages[0].usage)
        val usage = messages[1].usage!!
        assertEquals(1200, usage.promptTokens)
        assertEquals(300, usage.completionTokens)
        assertEquals(800, usage.cachedTokens)
        assertEquals(400, usage.cacheMissTokens)
        assertEquals(120, usage.reasoningTokens)
        assertEquals(12.5, usage.seconds)
        assertTrue(usage.measured)
        reopened.close()
    }

    /**
     * 计划状态（正文 + 审批 + 进度）随会话落盘：重建 agent 后闸门接着上次的位置。
     *
     * 清空历史时计划一起作废：没有历史可依的计划就只是上一段对话的残留，
     * 留着它只会让新任务一开始就卡在「待确认」。
     */
    @Test
    fun `plan state survives a restart and dies with the history`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        // 从未写过计划：读出来是 null，不能拿空快照去锁闸门。
        assertNull(store.readPlan(meta.id))
        store.writePlan(
            meta.id,
            SessionPlan(
                items = "[x] 读代码\n[~] 改实现\n[ ] 跑测试",
                approval = "approved",
                exploredSincePlan = false,
            ),
        )
        store.close()

        val reopened = JsonlChatSessionStore(dir)
        val plan = reopened.readPlan(meta.id)!!
        assertEquals("[x] 读代码\n[~] 改实现\n[ ] 跑测试", plan.items)
        assertEquals("approved", plan.approval)
        assertFalse(plan.exploredSincePlan)

        // 清空历史：计划写成空快照，读回来等同于「没有计划」。
        reopened.clearMessages(meta.id)
        assertNull(reopened.readPlan(meta.id))

        // 只探索、没写计划也要存：探索标记本身就足以拦下 executor。
        reopened.writePlan(meta.id, SessionPlan(approval = "none", exploredSincePlan = true))
        assertTrue(reopened.readPlan(meta.id)!!.exploredSincePlan)

        reopened.deleteSession(meta.id)
        assertNull(reopened.readPlan(meta.id))
        reopened.close()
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

    @Test
    fun `duplicate tool record with same callId is written once`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        val tool = StoredMessage.tool(
            name = "apply_patch",
            arguments = "{\"path\":\"a.kt\"}",
            result = "已应用",
            ok = true,
            callId = "call-1",
        )
        store.appendMessages(meta.id, listOf(StoredMessage(role = Role.USER, content = "改一下"), tool))
        // 重试/事件重放会带着新的消息 id 再提交同一次工具结果，只能落库一次。
        store.appendMessages(meta.id, listOf(tool.copy(id = "another-id")))
        store.close()

        val reopened = JsonlChatSessionStore(dir)
        val messages = reopened.loadMessages(meta.id)
        assertEquals(2, messages.size)
        assertEquals(2, reopened.listSessions().single().messageCount)
        assertEquals(listOf("call-1"), messages.filter { it.isToolRecord() }.map { it.toolCallId })
        // 文件行数 = header + 消息数：被丢弃的记录不能占用 seq。
        val lines = Files.readAllLines(dir.resolve("sessions").resolve("${meta.id}.jsonl"), UTF_8)
        assertEquals(3, lines.size)
    }

    @Test
    fun `different callIds are all kept`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        store.appendMessages(meta.id, listOf(StoredMessage.tool("read_file", "{}", "a", true, "call-1")))
        store.appendMessages(meta.id, listOf(StoredMessage.tool("read_file", "{}", "b", true, "call-2")))

        val messages = store.loadMessages(meta.id)
        assertEquals(listOf("call-1", "call-2"), messages.map { it.toolCallId })
        assertEquals(listOf(1, 2), messages.map { it.seq })
    }

    @Test
    fun `tool records without callId keep legacy append behavior`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        val legacy = StoredMessage.tool("run_command", "{}", "ok", true, callId = "")
        store.appendMessages(meta.id, listOf(legacy))
        store.appendMessages(meta.id, listOf(legacy.copy(id = "second")))

        // 没有 callId 就无法判定重复，不能靠工具名+参数猜测。
        assertEquals(2, store.loadMessages(meta.id).size)
    }

    @Test
    fun `ui and history projections of one call are both kept`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        // 一次工具调用会落两条：界面卡片（kind=tool）与历史消息（role=TOOL）。
        val uiRecord = StoredMessage.tool("read_file", "{}", "内容", true, "call-1")
        val historyRecord = StoredMessage(role = Role.TOOL, content = "内容", toolCallId = "call-1")
        store.appendMessages(meta.id, listOf(uiRecord, historyRecord))

        // 两条投影互不当成重复：界面恢复只读 kind=tool，历史恢复只读 kind=message。
        val messages = store.loadMessages(meta.id)
        assertEquals(2, messages.size)
        assertEquals(1, messages.count { it.isToolRecord() })
        assertEquals(1, messages.count { it.kind == StoredMessage.KIND_MESSAGE })

        // 同一条投影内部重复落盘（中断后重跑、事件重放）必须挡掉：
        // 历史里出现两个相同 tool_call_id 的 tool 消息会让请求直接被服务端判 400。
        store.appendMessages(meta.id, listOf(uiRecord.copy(id = "ui-2"), historyRecord.copy(id = "msg-2")))
        val afterRetry = store.loadMessages(meta.id)
        assertEquals(2, afterRetry.size)
        assertEquals(1, afterRetry.count { it.isToolRecord() })
        assertEquals(1, afterRetry.count { it.kind == StoredMessage.KIND_MESSAGE })
    }

    @Test
    fun `clearMessages resets dedup index`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        val tool = StoredMessage.tool("apply_patch", "{}", "ok", true, "call-1")
        store.appendMessages(meta.id, listOf(tool))
        store.clearMessages(meta.id)
        store.appendMessages(meta.id, listOf(tool.copy(id = "after-clear")))

        assertEquals(listOf("call-1"), store.loadMessages(meta.id).map { it.toolCallId })
    }

    @Test
    fun `replaceMessages rebuilds dedup index`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        val tool = StoredMessage.tool("apply_patch", "{}", "ok", true, "call-1")
        store.appendMessages(meta.id, listOf(tool))
        // 整表替换后旧记录已不存在，同一个 callId 必须能再写进来。
        store.replaceMessages(meta.id, emptyList())
        store.appendMessages(meta.id, listOf(tool.copy(id = "after-replace")))

        assertEquals(listOf("call-1"), store.loadMessages(meta.id).map { it.toolCallId })
    }

    @Test
    fun `persists file change summaries across reopen`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        store.appendMessages(
            meta.id,
            listOf(
                StoredMessage.tool(
                    name = "apply_patch",
                    arguments = "{}",
                    result = "已应用",
                    ok = true,
                    callId = "call-1",
                    round = 1,
                    changes = listOf(
                        StoredFileChange(
                            path = "src/A.kt",
                            kind = "MODIFY",
                            added = 3,
                            removed = 1,
                            diff = "@@ -1 +1 @@\n-a\n+b",
                            toolName = "apply_patch",
                            absolutePath = "/tmp/A.kt",
                        ),
                    ),
                ),
            ),
        )
        store.close()

        // 重启后靠这些字段重建「本轮变更」折叠块；前后全文不落盘，Diff 退化为内嵌预览。
        val tool = JsonlChatSessionStore(dir).loadMessages(meta.id).single()
        assertEquals(1, tool.changes.size)
        val change = tool.changes.single()
        assertEquals("src/A.kt", change.path)
        assertEquals("MODIFY", change.kind)
        assertEquals(3, change.added)
        assertEquals(1, change.removed)
        assertTrue(change.diff.isNotBlank())
        assertEquals("apply_patch", change.toolName)
        assertEquals("/tmp/A.kt", change.absolutePath)
    }

    @Test
    fun `legacy tool record without changes parses as empty list`(@TempDir dir: Path) {
        val legacyId = "legacy-tool"
        val sessionsDir = dir.resolve("sessions")
        Files.createDirectories(sessionsDir)
        // 旧版本写入的工具记录没有 changes 字段，反序列化必须回退到空列表而不是丢掉整条记录。
        Files.writeString(
            sessionsDir.resolve("$legacyId.jsonl"),
            "{\"type\":\"header\",\"version\":1,\"sessionId\":\"$legacyId\",\"title\":\"Legacy\",\"createdAt\":0}\n" +
                "{\"seq\":1,\"role\":\"TOOL\",\"content\":\"ok\",\"kind\":\"tool\",\"ok\":true," +
                "\"toolName\":\"apply_patch\",\"toolArgs\":\"{}\",\"toolCallId\":\"call-1\",\"round\":1}\n",
        )

        val tool = JsonlChatSessionStore(dir).loadMessages(legacyId).single()
        assertEquals("call-1", tool.toolCallId)
        assertTrue(tool.changes.isEmpty())
    }

    @Test
    fun `summary file is created per session and can be overwritten`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        // 每个会话一个摘要文件：新建后就已经存在（空摘要）。
        val file = dir.resolve("summaries").resolve("${meta.id}.summary.json")
        assertTrue(Files.exists(file))
        assertEquals(null, store.readSummary(meta.id))

        store.writeSummary(meta.id, SessionSummary("第一版摘要", "USER:1"))
        store.writeSummary(meta.id, SessionSummary("第二版摘要", "USER:2"))
        store.close()

        // 可覆写：重启后只剩最后一份，且只对应一个摘要文件。
        val reopened = JsonlChatSessionStore(dir)
        val summary = reopened.readSummary(meta.id)!!
        assertEquals("第二版摘要", summary.summary)
        assertEquals("USER:2", summary.anchor)
        assertEquals(1L, Files.list(dir.resolve("summaries")).use { it.count() })

        // 清空历史时摘要一起清掉：否则新一轮开头会挂着上一段历史的摘要。
        reopened.clearMessages(meta.id)
        assertEquals(null, reopened.readSummary(meta.id))

        // 会话删掉，摘要文件跟着清掉。
        reopened.deleteSession(meta.id)
        assertEquals(null, reopened.readSummary(meta.id))
        assertTrue(!Files.exists(file))
    }

    @Test
    fun `summary write for unknown session is dropped`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        store.deleteSession(meta.id)

        // 会话已不在索引里（另一个窗口删的）：不能再写，否则 summaries/ 会积下无主的孤儿文件。
        store.writeSummary(meta.id, SessionSummary("旧会话的摘要", "USER:1"))
        assertEquals(null, store.readSummary(meta.id))
        assertEquals(0L, Files.list(dir.resolve("summaries")).use { it.count() })

        // 仍存在的会话不受影响。
        val alive = store.createSession("Chat 2")
        store.writeSummary(alive.id, SessionSummary("摘要", "USER:2"))
        assertEquals("摘要", store.readSummary(alive.id)?.summary)
    }

    @Test
    fun `usage snapshot is persisted per session and cleared with history`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        // 还没发过请求：没有用量可恢复，进度环应保持空。
        assertEquals(null, store.readUsage(meta.id))

        store.writeUsage(
            meta.id,
            SessionUsage(
                estimatedTokens = 1_200,
                measuredTokens = 1_100,
                measuredCompletionTokens = 200,
                measuredAgainstEstimate = 1_000,
                budgetTokens = 32_000,
                encoding = "cl100k_base",
            ),
        )
        store.close()

        // 重启后能读回同一份快照：实测与估算都是按那份历史算的，历史在，数字就仍然成立。
        val reopened = JsonlChatSessionStore(dir)
        val usage = reopened.readUsage(meta.id)!!
        assertEquals(1_200, usage.estimatedTokens)
        assertEquals(1_100, usage.measuredTokens)
        assertEquals(200, usage.measuredCompletionTokens)
        assertEquals(1_000, usage.measuredAgainstEstimate)
        assertEquals(1L, Files.list(dir.resolve("usage")).use { it.count() })

        // 历史清空后旧数字不再对应任何内容，必须一并作废。
        reopened.clearMessages(meta.id)
        assertEquals(null, reopened.readUsage(meta.id))

        // 会话删掉，用量文件跟着清掉，不留无主文件。
        reopened.writeUsage(meta.id, SessionUsage(estimatedTokens = 10))
        assertEquals(1L, Files.list(dir.resolve("usage")).use { it.count() })
        reopened.deleteSession(meta.id)
        assertEquals(0L, Files.list(dir.resolve("usage")).use { it.count() })
    }

    @Test
    fun `open session ids survive a restart and drop deleted sessions`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        // 旧索引里没有这份清单：null 与空列表含义不同，界面靠 null 走「全部打开」的老口径。
        assertNull(store.readOpenSessionIds())

        val first = store.createSession("Chat 1")
        val second = store.createSession("Chat 2")
        store.writeOpenSessionIds(listOf(second.id, first.id))
        store.close()

        val reopened = JsonlChatSessionStore(dir)
        // 读取顺序即标签顺序：不能被索引里会话的建库顺序改写。
        assertEquals(listOf(second.id, first.id), reopened.readOpenSessionIds())

        // 删除会话时清单里也要移除，否则重启会去恢复一个不存在的标签。
        reopened.deleteSession(second.id)
        assertEquals(listOf(first.id), reopened.readOpenSessionIds())
    }

    @Test
    fun `open session ids drop unknown entries`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        // 索引被手改或会话被外部删掉时，残留的 id 不能带进标签栏。
        store.writeOpenSessionIds(listOf(meta.id, "missing"))
        assertEquals(listOf(meta.id), store.readOpenSessionIds())
    }

    @Test
    fun `paste images are stored as files and survive a restart`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        val names = store.saveImages(meta.id, listOf(IMAGE_DATA_URL))
        store.appendMessages(
            meta.id,
            listOf(
                StoredMessage(
                    role = Role.USER,
                    content = "这是什么问题？",
                    images = names,
                    // 界面上显示的是这个名字而不是内容哈希，必须跟着图一起活过重启。
                    imageLabels = listOf("截图.png"),
                ),
            ),
        )
        store.close()

        // 图片字节不进 jsonl：文件里只有文件名，否则启动时整体解析会话文件会被 base64 拖慢。
        val line = Files.readAllLines(dir.resolve("sessions").resolve("${meta.id}.jsonl"), UTF_8)[1]
        assertTrue(line.contains(names.single()))
        assertTrue(line.contains("截图.png"))
        assertFalse(line.contains("base64"))
        assertTrue(Files.exists(dir.resolve("images").resolve(meta.id).resolve(names.single())))

        val reopened = JsonlChatSessionStore(dir)
        val record = reopened.loadMessages(meta.id).single()
        assertEquals(names, record.images)
        assertEquals(listOf("截图.png"), record.imageLabels)
        // 读回来的 data URL 要能直接拼回请求：多模态消息靠它带图。
        assertEquals(listOf(IMAGE_DATA_URL), reopened.loadImages(meta.id, record.images))
        val message = record.toMessage(reopened.loadImages(meta.id, record.images))
        assertEquals(listOf(IMAGE_DATA_URL), (message as HumanMessage).images)
    }

    @Test
    fun `same image is stored once`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        val first = store.saveImages(meta.id, listOf(IMAGE_DATA_URL, IMAGE_DATA_URL))
        // 文件名就是内容指纹：同一张图重贴不占第二份空间，也不产生两个文件。
        assertEquals(first[0], first[1])
        val files = dir.resolve("images").resolve(meta.id).toFile().listFiles().orEmpty()
        assertEquals(1, files.size)
    }

    @Test
    fun `missing image files are skipped`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        val names = store.saveImages(meta.id, listOf(IMAGE_DATA_URL))
        Files.delete(dir.resolve("images").resolve(meta.id).resolve(names.single()))

        // 一张坏图不能把整段历史读不出来：跳过它，其余照旧。
        assertTrue(store.loadImages(meta.id, names + "gone.png" + "../escape.png").isEmpty())
    }

    @Test
    fun `clearing and deleting sessions removes image files`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val first = store.createSession("Chat 1")
        val second = store.createSession("Chat 2")
        store.saveImages(first.id, listOf(IMAGE_DATA_URL))
        store.saveImages(second.id, listOf(IMAGE_DATA_URL))

        store.clearMessages(first.id)
        assertFalse(Files.exists(dir.resolve("images").resolve(first.id)))

        store.deleteSession(second.id)
        assertFalse(Files.exists(dir.resolve("images").resolve(second.id)))
    }

    @Test
    fun `conversation count follows appended records`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        fun count() = store.listSessions().single { it.id == meta.id }.conversationCount

        store.appendMessages(meta.id, listOf(StoredMessage(role = Role.USER, content = "查一下构建失败")))
        // 只有提问还没有回复：不算完整对话。
        assertEquals(0, count())
        // ask_user 停下来问一句：模型这一轮还没给结论，同样不算。
        store.appendMessages(meta.id, listOf(StoredMessage.tool("ask_user", "{}", "看哪一段日志？", true, "ask-1")))
        assertEquals(0, count())
        // 用户回答卡片属于同一次对话，不开启新的一次。
        store.appendMessages(meta.id, listOf(StoredMessage(role = Role.USER, content = "第二段")))
        assertEquals(0, count())
        store.appendMessages(
            meta.id,
            listOf(StoredMessage(role = Role.ASSISTANT, content = "是依赖版本冲突").also { it.finalReply = true }),
        )
        assertEquals(1, count())

        // 取消补的收尾提示不是模型回复：这一轮不计入。
        store.appendMessages(
            meta.id,
            listOf(
                StoredMessage(role = Role.USER, content = "再试一次"),
                StoredMessage(role = Role.ASSISTANT, content = "已取消").also { it.finalReply = false },
            ),
        )
        assertEquals(1, count())
    }

    @Test
    fun `conversation count is rebuilt from session files`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        store.appendMessages(
            meta.id,
            listOf(
                StoredMessage(role = Role.USER, content = "一问"),
                StoredMessage(role = Role.ASSISTANT, content = "一答").also { it.finalReply = true },
                StoredMessage(role = Role.USER, content = "二问"),
                StoredMessage(role = Role.ASSISTANT, content = "二答").also { it.finalReply = true },
            ),
        )
        assertEquals(2, store.listSessions().single().conversationCount)
        store.close()

        // 索引丢失：按会话文件重建时，完整对话数同样要算出来。
        Files.delete(dir.resolve("index.json"))
        val rebuilt = JsonlChatSessionStore(dir)
        assertEquals(2, rebuilt.listSessions().single().conversationCount)
    }

    @Test
    fun `conversation count follows replace and clear`(@TempDir dir: Path) {
        val store = JsonlChatSessionStore(dir)
        val meta = store.createSession("Chat 1")
        store.appendMessages(
            meta.id,
            listOf(
                StoredMessage(role = Role.USER, content = "一问"),
                StoredMessage(role = Role.ASSISTANT, content = "一答").also { it.finalReply = true },
            ),
        )
        assertEquals(1, store.listSessions().single().conversationCount)

        store.replaceMessages(
            meta.id,
            listOf(
                StoredMessage(role = Role.USER, content = "重写后的一问"),
                StoredMessage(role = Role.ASSISTANT, content = "重写后的一答").also { it.finalReply = true },
                StoredMessage(role = Role.USER, content = "重写后的二问"),
                StoredMessage(role = Role.ASSISTANT, content = "重写后的二答").also { it.finalReply = true },
            ),
        )
        assertEquals(2, store.listSessions().single().conversationCount)

        store.clearMessages(meta.id)
        assertEquals(0, store.listSessions().single().conversationCount)
    }
}
