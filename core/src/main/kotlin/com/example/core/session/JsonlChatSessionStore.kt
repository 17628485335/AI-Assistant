package com.example.core.session

import com.example.core.message.Role
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

private const val HEADER_TYPE = "header"
private const val SESSION_FILE_SUFFIX = ".jsonl"
private const val SUMMARY_FILE_SUFFIX = ".summary.json"
private const val USAGE_FILE_SUFFIX = ".usage.json"
private const val CHANGE_FILE_SUFFIX = ".changes.json"
private const val PLAN_FILE_SUFFIX = ".plan.json"
private const val UI_STATE_FILE_SUFFIX = ".ui.json"

/** 图片文件名取指纹的前 16 个十六进制字符：足够防碰撞，也短到能人眼对得上。 */
private const val IMAGE_NAME_CHARS = 16

private data class SessionIndex(
    var version: Int = 1,
    var activeSessionId: String? = null,
    var sessions: MutableList<SessionMeta> = mutableListOf(),
    /**
     * 标签栏上开着的会话 id；null = 旧版索引（没有这个概念），读取时按「全部打开」处理。
     *
     * 只存 id 不存会话内容：关闭标签不影响会话本身，删会话时才从这份清单里移除。
     */
    var openSessionIds: MutableList<String>? = null,
)

/** jsonl 首行的会话头：让单个文件自包含会话身份，index.json 丢失也能还原会话。 */
private data class SessionHeader(
    val type: String = HEADER_TYPE,
    val version: Int = 1,
    val sessionId: String = "",
    val title: String = "",
    val createdAt: Long = 0L,
)

private class SessionFileContent(
    val header: SessionHeader?,
    val messages: List<StoredMessage>,
)

/** 一张待落盘的图片：解码后的字节 + 文件名（文件名就是内容指纹，天然去重）。 */
private class StoredImage(val bytes: ByteArray, val name: String)

class JsonlChatSessionStore(baseDir: Path) : ChatSessionStore {
    private val rootDir: Path = baseDir
    private val sessionsDir: Path = rootDir.resolve("sessions")
    private val summariesDir: Path = rootDir.resolve("summaries")
    private val usageDir: Path = rootDir.resolve("usage")
    private val changesDir: Path = rootDir.resolve("changes")
    private val plansDir: Path = rootDir.resolve("plans")
    private val uiStateDir: Path = rootDir.resolve("ui-state")
    private val imagesDir: Path = rootDir.resolve("images")
    private val indexFile: Path = rootDir.resolve("index.json")
    private val indexGson = GsonBuilder().setPrettyPrinting().create()
    private val lineGson = Gson()
    private val lock = Any()

    /**
     * 每个会话已落库的去重键（见 [dedupeKey]）。
     *
     * 同一条工具结果可能被重复提交（事件重放、重试、catch 补写与正常写入重叠），
     * 追加式 jsonl 自身不会去重，重开历史就会出现两条一模一样的工具卡片。
     * 用 callId 做幂等键，会话首次写入时从文件惰性重建。
     */
    private val seenToolCalls = HashMap<String, MutableSet<String>>()

    /**
     * 每个会话的「完整对话数」状态（口径见 [ConversationCounter]）。
     *
     * 启动的 [reconcile] 本来就要把每个会话文件解析一遍，顺手喂出这份状态；
     * 之后追加消息只按新记录推进，不必为了一个数字重读整份历史。
     */
    private val conversationCounters = HashMap<String, ConversationCounter>()

    private var index: SessionIndex

    init {
        Files.createDirectories(sessionsDir)
        Files.createDirectories(summariesDir)
        Files.createDirectories(usageDir)
        Files.createDirectories(changesDir)
        Files.createDirectories(plansDir)
        Files.createDirectories(uiStateDir)
        Files.createDirectories(imagesDir)
        index = readIndex()
        reconcile()
        // 每个会话都有自己的一份摘要文件（初始为空），升级前建立的会话在这里补上。
        index.sessions.forEach { ensureSummaryFile(it.id) }
    }

    override fun listSessions(): List<SessionMeta> = synchronized(lock) {
        index.sessions.map { it.copy() }
    }

    override fun getActiveSessionId(): String? = synchronized(lock) {
        index.activeSessionId
    }

    override fun setActiveSessionId(sessionId: String?) = synchronized(lock) {
        if (index.activeSessionId == sessionId) return
        index.activeSessionId = sessionId
        writeIndex()
    }

    override fun readOpenSessionIds(): List<String>? = synchronized(lock) {
        // 索引里可能残留已删除会话的 id：读出来先按现存会话过滤，界面不必再防一手。
        // distinct 是保险：同一会话在清单里出现两次会得到两个内容互不影响的标签。
        index.openSessionIds
            ?.filter { id -> index.sessions.any { it.id == id } }
            ?.distinct()
    }

    override fun writeOpenSessionIds(ids: List<String>) = synchronized(lock) {
        val open = ids.filter { id -> index.sessions.any { it.id == id } }
        if (index.openSessionIds == open) return
        index.openSessionIds = open.toMutableList()
        writeIndex()
    }

    override fun loadMessages(sessionId: String): List<StoredMessage> = synchronized(lock) {
        readSessionFile(sessionFile(sessionId)).messages
    }

    override fun createSession(title: String): SessionMeta = synchronized(lock) {
        val now = System.currentTimeMillis()
        val meta = SessionMeta(
            id = UUID.randomUUID().toString(),
            title = title,
            createdAt = now,
            updatedAt = now,
        )

        // 先落盘会话文件（含 header）再登记索引，避免索引残留指向不存在文件的条目。
        Files.createDirectories(sessionsDir)
        writeSessionFile(sessionFile(meta.id), meta, emptyList())
        ensureSummaryFile(meta.id)

        index.sessions.add(meta)
        conversationCounters[meta.id] = ConversationCounter()
        if (index.activeSessionId == null) index.activeSessionId = meta.id
        writeIndex()
        meta.copy()
    }

    /**
     * 重命名会话：索引里的标题与会话文件头的标题一起改。
     *
     * 会话文件是「首行 header + 逐行消息」的追加式日志，改标题要重写整个文件；
     * 标题变更只发生在首次提问后，频率极低，这点写放大可以接受。
     */
    override fun renameSession(sessionId: String, title: String) = synchronized(lock) {
        val newTitle = title.trim()
        if (newTitle.isEmpty()) return
        val meta = index.sessions.firstOrNull { it.id == sessionId } ?: return
        if (meta.title == newTitle) return
        meta.title = newTitle
        meta.updatedAt = System.currentTimeMillis()
        writeIndex()
        val file = sessionFile(sessionId)
        if (Files.exists(file)) rewriteHeader(file, headerOf(meta))
    }

    override fun appendMessages(sessionId: String, messages: List<StoredMessage>) {
        if (messages.isEmpty()) return

        synchronized(lock) {
            val meta = index.sessions.firstOrNull { it.id == sessionId } ?: return
            // 去重必须发生在分配 seq 之前：被丢弃的重复记录不能占用序号，
            // 否则 messageCount 会跟文件实际行数错位。
            val accepted = distinctToolRecords(sessionId, messages)
            if (accepted.isEmpty()) return
            val now = System.currentTimeMillis()
            val records = accepted.mapIndexed { offset, message ->
                message.copy(
                    seq = meta.messageCount + offset + 1,
                    createdAt = message.createdAt.takeIf { it > 0 } ?: now,
                )
            }

            val file = sessionFile(sessionId)
            if (startsWithHeader(file)) {
                Files.newBufferedWriter(file, UTF_8, CREATE, WRITE, APPEND).use { writer ->
                    records.forEach { message ->
                        lineGson.toJson(message, writer)
                        writer.newLine()
                    }
                }
            } else {
                // 新会话或旧格式（首行不是 header）：整文件重写，顺带补上会话头。
                writeSessionFile(file, meta, readSessionFile(file).messages + records)
            }

            meta.messageCount += records.size
            // 对话数跟着新记录推进：ask_user 的答案与普通提问的区别由计数器自己判。
            val counter = conversationCounter(sessionId)
            records.forEach(counter::accept)
            meta.conversationCount = counter.completed
            meta.updatedAt = now
            rememberToolCalls(sessionId, records)
            writeIndex()
        }
    }

    override fun replaceMessages(sessionId: String, messages: List<StoredMessage>) = synchronized(lock) {
        val meta = index.sessions.firstOrNull { it.id == sessionId } ?: return
        val now = System.currentTimeMillis()
        val records = messages.mapIndexed { index, message ->
            message.copy(
                seq = index + 1,
                createdAt = message.createdAt.takeIf { it > 0 } ?: now,
            )
        }

        writeSessionFile(sessionFile(sessionId), meta, records)
        // 整表替换后旧记录已不存在，索引必须按新内容重建；
        // 否则被挡住的 callId 再也不会被写回。
        seenToolCalls[sessionId] = records.mapNotNullTo(HashSet()) { it.dedupeKey() }
        // 整表替换后旧记录已不存在：对话数只能按新内容重算。
        val counter = ConversationCounter()
        records.forEach(counter::accept)
        conversationCounters[sessionId] = counter
        meta.messageCount = records.size
        meta.conversationCount = counter.completed
        meta.updatedAt = now
        writeIndex()
    }

    override fun clearMessages(sessionId: String) = synchronized(lock) {
        val meta = index.sessions.firstOrNull { it.id == sessionId } ?: return
        // 只清空消息、保留会话头，文件仍可独立还原会话身份。
        writeSessionFile(sessionFile(sessionId), meta, emptyList())
        // 历史没了，那几张图也就没人引用：一并删掉，别在 images/ 里堆无主文件。
        purgeImages(sessionId)
        // 历史没了，摘要也必须一起清：否则新一轮会挂着上一段历史的摘要。
        writeJson(summaryFile(sessionId), SessionSummary())
        // 用量同理：旧数字描述的是已经不存在的那段历史。
        writeJson(usageFile(sessionId), SessionUsage())
        // 变更处理结论也是指向那轮改动：历史没了就一起作废。
        writeJson(changesFile(sessionId), SessionChangeState())
        // 计划也是从那段历史里写出来的：历史没了，闸门只能从头再来。
        writeJson(planFile(sessionId), SessionPlan())
        // 排队提问与折叠状态都挂在消息流的条目上：历史清空后它们也无处安放。
        writeJson(uiStateFile(sessionId), SessionUiState())
        seenToolCalls.remove(sessionId)
        conversationCounters[sessionId] = ConversationCounter()
        meta.messageCount = 0
        meta.conversationCount = 0
        meta.updatedAt = System.currentTimeMillis()
        writeIndex()
    }

    override fun readSummary(sessionId: String): SessionSummary? = synchronized(lock) {
        val file = summaryFile(sessionId)
        if (!Files.exists(file)) return null
        val parsed = runCatching {
            Files.newBufferedReader(file, UTF_8).use { reader ->
                indexGson.fromJson(reader, SessionSummary::class.java)
            }
        }.getOrNull()
        // 空摘要等同于「还没摘要过」：拼接时不必多带一条空消息。
        parsed?.takeIf { it.summary.isNotBlank() }
    }

    override fun writeSummary(sessionId: String, summary: SessionSummary) = synchronized(lock) {
        // 会话已被删除（另一个窗口删的、或启动时 reconcile 掉的）时不再写：
        // 否则会在 summaries/ 里留下没有会话认领的孤儿摘要文件。
        if (index.sessions.none { it.id == sessionId }) return
        writeJson(summaryFile(sessionId), summary.copy(updatedAt = System.currentTimeMillis()))
    }

    override fun readUsage(sessionId: String): SessionUsage? = synchronized(lock) {
        val file = usageFile(sessionId)
        if (!Files.exists(file)) return null
        val parsed = runCatching {
            Files.newBufferedReader(file, UTF_8).use { reader ->
                indexGson.fromJson(reader, SessionUsage::class.java)
            }
        }.getOrNull()
        // 全零快照是「清空历史」留下的，等同于从来没量过。
        parsed?.takeUnless { it.isEmpty }
    }

    override fun writeUsage(sessionId: String, usage: SessionUsage) = synchronized(lock) {
        // 与摘要同理：会话已经不在索引里时不再落盘，避免 usage/ 里积无主文件。
        if (index.sessions.none { it.id == sessionId }) return
        writeJson(usageFile(sessionId), usage.copy(updatedAt = System.currentTimeMillis()))
    }

    override fun readChangeState(sessionId: String): SessionChangeState? = synchronized(lock) {
        val file = changesFile(sessionId)
        if (!Files.exists(file)) return null
        val parsed = runCatching {
            Files.newBufferedReader(file, UTF_8).use { reader ->
                indexGson.fromJson(reader, SessionChangeState::class.java)
            }
        }.getOrNull()
        // 没有任何结论（或本来就是清空历史留下的空文件）等同于「没处理过」。
        parsed?.takeUnless { it.isEmpty }
    }

    override fun writeChangeState(sessionId: String, state: SessionChangeState) = synchronized(lock) {
        if (index.sessions.none { it.id == sessionId }) return
        writeJson(changesFile(sessionId), state.copy(updatedAt = System.currentTimeMillis()))
    }

    override fun readPlan(sessionId: String): SessionPlan? = synchronized(lock) {
        val file = planFile(sessionId)
        if (!Files.exists(file)) return null
        val parsed = runCatching {
            Files.newBufferedReader(file, UTF_8).use { reader ->
                indexGson.fromJson(reader, SessionPlan::class.java)
            }
        }.getOrNull()
        // 三样都空（清空历史时写入的）等同于「从来没有过计划」。
        parsed?.takeUnless { it.isEmpty }
    }

    override fun writePlan(sessionId: String, plan: SessionPlan) = synchronized(lock) {
        // 与其他几份同理：会话已经不在索引里时不再落盘，避免 plans/ 里积无主文件。
        if (index.sessions.none { it.id == sessionId }) return
        writeJson(planFile(sessionId), plan.copy(updatedAt = System.currentTimeMillis()))
    }

    override fun readUiState(sessionId: String): SessionUiState? = synchronized(lock) {
        val file = uiStateFile(sessionId)
        if (!Files.exists(file)) return null
        val parsed = runCatching {
            Files.newBufferedReader(file, UTF_8).use { reader ->
                indexGson.fromJson(reader, SessionUiState::class.java)
            }
        }.getOrNull()
        // 全空快照（清空历史时留下的）等同于「从没保存过界面状态」。
        parsed?.takeUnless { it.isEmpty }
    }

    override fun writeUiState(sessionId: String, state: SessionUiState) = synchronized(lock) {
        if (index.sessions.none { it.id == sessionId }) return
        writeJson(uiStateFile(sessionId), state.copy(updatedAt = System.currentTimeMillis()))
    }

    override fun saveImages(sessionId: String, dataUrls: List<String>): List<String> = synchronized(lock) {
        if (dataUrls.isEmpty()) return emptyList()
        val dir = sessionImagesDir(sessionId)
        dataUrls.map { url ->
            val image = decodeDataUrl(url) ?: return@map ""
            runCatching {
                Files.createDirectories(dir)
                val file = dir.resolve(image.name)
                // 同一张图重贴（或同一轮里贴两次）不必写第二份：文件名就是内容指纹。
                if (!Files.exists(file)) Files.write(file, image.bytes)
                image.name
            }.getOrDefault("")
        }
    }

    override fun loadImages(sessionId: String, names: List<String>): List<String> = synchronized(lock) {
        if (names.isEmpty()) return emptyList()
        val dir = sessionImagesDir(sessionId)
        names.mapNotNull { name ->
            // 文件名来自 jsonl（用户可能手改过）：带路径分隔符的一律不认，不能读到目录外面去。
            if (name.isBlank() || '/' in name || '\\' in name) return@mapNotNull null
            val mime = imageMimeOf(name) ?: return@mapNotNull null
            runCatching {
                val file = dir.resolve(name)
                if (!Files.exists(file)) return@runCatching null
                "data:$mime;base64," + Base64.getEncoder().encodeToString(Files.readAllBytes(file))
            }.getOrNull()
        }
    }

    override fun deleteSession(sessionId: String) = synchronized(lock) {
        val meta = index.sessions.firstOrNull { it.id == sessionId } ?: return
        index.sessions.remove(meta)
        if (index.activeSessionId == sessionId) {
            index.activeSessionId = index.sessions.lastOrNull()?.id
        }
        // 会话没了，打开清单里也不能再留着它。
        index.openSessionIds?.remove(sessionId)
        Files.deleteIfExists(sessionFile(sessionId))
        Files.deleteIfExists(summaryFile(sessionId))
        Files.deleteIfExists(usageFile(sessionId))
        Files.deleteIfExists(changesFile(sessionId))
        Files.deleteIfExists(planFile(sessionId))
        Files.deleteIfExists(uiStateFile(sessionId))
        purgeImages(sessionId)
        seenToolCalls.remove(sessionId)
        conversationCounters.remove(sessionId)
        writeIndex()
    }

    override fun close() = Unit

    /** 去掉本会话已经落过库的工具记录；不参与去重的记录保持原样。 */
    private fun distinctToolRecords(sessionId: String, messages: List<StoredMessage>): List<StoredMessage> {
        if (messages.none { it.dedupeKey() != null }) return messages
        val seen = seenToolCallIds(sessionId)
        // 同一批次内部也要去重：一次 append 里可能出现两条相同 callId。
        val fresh = HashSet<String>()
        return messages.filter { message ->
            val key = message.dedupeKey() ?: return@filter true
            key !in seen && fresh.add(key)
        }
    }

    /** 会话已落库的去重键集合；首次访问时扫一遍文件，之后常驻内存。 */
    private fun seenToolCallIds(sessionId: String): MutableSet<String> =
        seenToolCalls.getOrPut(sessionId) {
            readSessionFile(sessionFile(sessionId)).messages
                .mapNotNullTo(HashSet()) { it.dedupeKey() }
        }

    /**
     * 会话的对话计数状态；首次访问时按整份历史补齐。
     *
     * 正常路径上 [reconcile] 已经建好，新建会话也会当场登记；这里的惰性回退只防
     * 「计数器因索引异常缺席」——宁可多读一次文件，也不能让追加消息从半截状态开始数。
     */
    private fun conversationCounter(sessionId: String): ConversationCounter =
        conversationCounters.getOrPut(sessionId) {
            val counter = ConversationCounter()
            readSessionFile(sessionFile(sessionId)).messages.forEach(counter::accept)
            counter
        }

    private fun rememberToolCalls(sessionId: String, messages: List<StoredMessage>) {
        if (messages.none { it.dedupeKey() != null }) return
        val seen = seenToolCallIds(sessionId)
        messages.forEach { message ->
            message.dedupeKey()?.let { seen += it }
        }
    }

    private fun readIndex(): SessionIndex {
        if (!Files.exists(indexFile)) return SessionIndex()
        return try {
            Files.newBufferedReader(indexFile, UTF_8).use { reader ->
                indexGson.fromJson(reader, SessionIndex::class.java)
            } ?: SessionIndex()
        } catch (_: Exception) {
            SessionIndex()
        }
    }

    private fun reconcile() = synchronized(lock) {
        var dirty = false

        // 以磁盘上的 jsonl 为准补回索引：index.json 丢失或损坏时仍能恢复全部会话。
        sessionFiles().forEach { file ->
            val fileName = file.fileName.toString()
            val content = readSessionFile(file)
            val existing = index.sessions.firstOrNull { sessionFile(it.id).fileName.toString() == fileName }
            // 文件已经解析出来了：顺手把完整对话数算一遍，升级前的索引因此自动补上这一列。
            val counter = ConversationCounter()
            content.messages.forEach(counter::accept)

            if (existing == null) {
                val id = content.header?.sessionId
                    ?.takeIf { it.isNotBlank() && sessionFile(it).fileName.toString() == fileName }
                    ?: fileName.removeSuffix(SESSION_FILE_SUFFIX)
                if (index.sessions.none { it.id == id }) {
                    index.sessions.add(
                        SessionMeta(
                            id = id,
                            title = content.header?.title?.takeIf { it.isNotBlank() } ?: defaultTitle(),
                            createdAt = content.header?.createdAt?.takeIf { it > 0 } ?: lastModified(file),
                            updatedAt = lastModified(file),
                            messageCount = content.messages.size,
                            conversationCount = counter.completed,
                        ),
                    )
                    conversationCounters[id] = counter
                    dirty = true
                }
            } else {
                if (existing.messageCount != content.messages.size) {
                    existing.messageCount = content.messages.size
                    dirty = true
                }
                conversationCounters[existing.id] = counter
                if (existing.conversationCount != counter.completed) {
                    existing.conversationCount = counter.completed
                    dirty = true
                }
                val headerTitle = content.header?.title
                if (existing.title.isBlank() && !headerTitle.isNullOrBlank()) {
                    existing.title = headerTitle
                    dirty = true
                }
                val headerCreatedAt = content.header?.createdAt ?: 0L
                if (existing.createdAt <= 0 && headerCreatedAt > 0) {
                    existing.createdAt = headerCreatedAt
                    dirty = true
                }
            }
        }

        // 索引里指向已删除文件的条目随之移除。
        if (index.sessions.removeAll { !Files.exists(sessionFile(it.id)) }) dirty = true
        // 已删会话的计数状态一并清掉，地图不会随着删除越积越大。
        val liveIds = index.sessions.mapTo(HashSet()) { it.id }
        conversationCounters.keys.retainAll(liveIds)

        if (index.activeSessionId != null && index.sessions.none { it.id == index.activeSessionId }) {
            index.activeSessionId = null
            dirty = true
        }
        if (dirty) writeIndex()
    }

    private fun sessionFiles(): List<Path> =
        sessionsDir.toFile()
            .listFiles { file -> file.isFile && file.name.endsWith(SESSION_FILE_SUFFIX) }
            ?.map { it.toPath() }
            ?.sortedBy { it.fileName.toString() }
            .orEmpty()

    /** 会话文件缺少 header 标题时的兜底名称，与新标签页的默认标题保持一致。 */
    private fun defaultTitle(): String = ChatSessionStore.DEFAULT_TITLE

    private fun lastModified(file: Path): Long =
        try {
            Files.getLastModifiedTime(file).toMillis()
        } catch (_: Exception) {
            System.currentTimeMillis()
        }

    /** 只读首个非空行判断是否为会话头，避免追加消息时全量解析文件。 */
    private fun startsWithHeader(file: Path): Boolean {
        if (!Files.exists(file)) return false
        val firstLine = Files.newBufferedReader(file, UTF_8).use { reader ->
            var line = reader.readLine()
            while (line != null && line.isBlank()) line = reader.readLine()
            line
        } ?: return false
        return parseHeader(firstLine) != null
    }

    private fun readSessionFile(file: Path): SessionFileContent {
        if (!Files.exists(file)) return SessionFileContent(null, emptyList())

        var header: SessionHeader? = null
        val messages = mutableListOf<StoredMessage>()
        var lineNo = 0
        Files.newBufferedReader(file, UTF_8).useLines { lines ->
            lines.forEach { line ->
                if (line.isBlank()) return@forEach
                lineNo++
                if (lineNo == 1) {
                    header = parseHeader(line)
                    if (header != null) return@forEach
                }
                val message = runCatching { lineGson.fromJson(line, StoredMessage::class.java) }.getOrNull()
                if (message != null) messages += message
            }
        }
        return SessionFileContent(header, messages)
    }

    private fun parseHeader(line: String): SessionHeader? = try {
        val element = JsonParser.parseString(line)
        val type = element.takeIf { it.isJsonObject }
            ?.asJsonObject
            ?.get("type")
            ?.takeIf { it.isJsonPrimitive }
            ?.asString
        if (type != HEADER_TYPE) null else lineGson.fromJson(element, SessionHeader::class.java)
    } catch (_: Exception) {
        null
    }

    private fun writeIndex() {
        writeJson(indexFile, index)
    }

    private fun writeSessionFile(file: Path, meta: SessionMeta, messages: List<StoredMessage>) {
        val temp = tempFile(file)
        Files.createDirectories(temp.parent)
        Files.newBufferedWriter(temp, UTF_8, CREATE, TRUNCATE_EXISTING, WRITE).use { writer ->
            lineGson.toJson(headerOf(meta), writer)
            writer.newLine()
            messages.forEach { message ->
                lineGson.toJson(message, writer)
                writer.newLine()
            }
        }
        moveIntoPlace(temp, file)
    }

    /** 只替换首行 header，正文逐行照抄，避免为了改标题把消息重新序列化一遍。 */
    private fun rewriteHeader(file: Path, header: SessionHeader) {
        if (!Files.exists(file)) return
        val lines = try {
            Files.readAllLines(file, UTF_8)
        } catch (_: Exception) {
            return
        }
        val temp = tempFile(file)
        Files.createDirectories(temp.parent)
        Files.newBufferedWriter(temp, UTF_8, CREATE, TRUNCATE_EXISTING, WRITE).use { writer ->
            lineGson.toJson(header, writer)
            writer.newLine()
            lines.drop(1).forEach { line ->
                writer.write(line)
                writer.newLine()
            }
        }
        moveIntoPlace(temp, file)
    }

    private fun headerOf(meta: SessionMeta): SessionHeader = SessionHeader(
        sessionId = meta.id,
        title = meta.title,
        createdAt = meta.createdAt,
    )

    private fun writeJson(file: Path, value: Any) {
        val temp = tempFile(file)
        Files.createDirectories(temp.parent)
        Files.newBufferedWriter(temp, UTF_8, CREATE, TRUNCATE_EXISTING, WRITE).use { writer ->
            indexGson.toJson(value, writer)
        }
        moveIntoPlace(temp, file)
    }

    private fun moveIntoPlace(temp: Path, target: Path) {
        try {
            Files.move(temp, target, ATOMIC_MOVE, REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temp, target, REPLACE_EXISTING)
        }
    }

    private fun tempFile(file: Path): Path =
        file.resolveSibling("${file.fileName}.tmp")

    private fun sessionFile(sessionId: String): Path =
        sessionsDir.resolve("${safeId(sessionId)}$SESSION_FILE_SUFFIX")

    /** 摘要文件与会话文件同名（不同后缀），一个会话只对应一份、写入即覆写。 */
    private fun summaryFile(sessionId: String): Path =
        summariesDir.resolve("${safeId(sessionId)}$SUMMARY_FILE_SUFFIX")

    /** 用量快照与摘要一样是一个会话一份的覆写文件，不跟 jsonl 混在一起。 */
    private fun usageFile(sessionId: String): Path =
        usageDir.resolve("${safeId(sessionId)}$USAGE_FILE_SUFFIX")

    /** 变更处理结论同理：一个会话一份，每次保留/撤销都整份覆写。 */
    private fun changesFile(sessionId: String): Path =
        changesDir.resolve("${safeId(sessionId)}$CHANGE_FILE_SUFFIX")

    /** 计划状态也是一个会话一份：每次勾进度、确认或清空都整份覆写。 */
    private fun planFile(sessionId: String): Path =
        plansDir.resolve("${safeId(sessionId)}$PLAN_FILE_SUFFIX")

    /** 界面快照同样是一会话一份：停止、审批、折叠变化时整份覆写。 */
    private fun uiStateFile(sessionId: String): Path =
        uiStateDir.resolve("${safeId(sessionId)}$UI_STATE_FILE_SUFFIX")

    /** 一个会话的图片目录：图片按会话分开放，删会话时整个目录一起清。 */
    private fun sessionImagesDir(sessionId: String): Path = imagesDir.resolve(safeId(sessionId))

    /**
     * data URL → 可落盘的图片；不是位图、缺 baseline 或 base64 坏掉时返回 null。
     *
     * 后缀只按 MIME 定，不信任 URL 里的其它写法：格式与 `ImageSupport` 产出的那几种对齐。
     */
    private fun decodeDataUrl(dataUrl: String): StoredImage? {
        val header = dataUrl.substringBefore(',')
        if (!header.endsWith(";base64")) return null
        val extension = when (header.removePrefix("data:").removeSuffix(";base64").lowercase()) {
            "image/png" -> "png"
            "image/jpeg", "image/jpg" -> "jpg"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            else -> return null
        }
        val bytes = runCatching { Base64.getDecoder().decode(dataUrl.substringAfter(',')) }.getOrNull()
            ?: return null
        if (bytes.isEmpty()) return null
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
            .take(IMAGE_NAME_CHARS)
        return StoredImage(bytes, "$digest.$extension")
    }

    /** 落盘文件名 → MIME；认不出的后缀返回 null，读回时跳过。 */
    private fun imageMimeOf(name: String): String? =
        when (name.substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            else -> null
        }

    /** 删掉一个会话的整个图片目录；目录不存在时什么也不做。 */
    private fun purgeImages(sessionId: String) {
        val dir = sessionImagesDir(sessionId)
        if (!Files.exists(dir)) return
        // 自底向上删：先删文件再删目录，否则非空目录删不掉。
        runCatching { dir.toFile().walkBottomUp().forEach { it.delete() } }
    }

    /** 文件名里只保留安全字符：会话 id 是 UUID，脏字符只可能来自被改过的索引。 */
    private fun safeId(sessionId: String): String =
        sessionId.replace(Regex("[^A-Za-z0-9._-]"), "_")

    /** 会话还没有摘要文件时补一份空白的，保证「每个会话一个摘要文件」成立。 */
    private fun ensureSummaryFile(sessionId: String) {
        val file = summaryFile(sessionId)
        if (!Files.exists(file)) writeJson(file, SessionSummary())
    }
}
