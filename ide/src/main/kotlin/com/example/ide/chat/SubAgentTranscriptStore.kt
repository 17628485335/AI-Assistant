package com.example.ide.chat

import com.example.core.session.SessionUsage
import com.example.core.session.StoredMessage
import com.google.gson.Gson
import com.google.gson.JsonParser
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

/**
 * 子代理会话的身份：谁派的、什么类型、交给它的任务是什么。
 *
 * 这些字段在重启后要继续聊时全部用得上：工具表按 [type] 裁、根目录按项目取，
 * 恢复出来的子代理必须和当初派出去的是同一个角色。
 */
data class SubAgentTranscriptMeta(
    var id: String = "",
    var parentSessionId: String = "",
    /** 派发时主对话是不是只读模式：Chat 模式下只有 explorer，恢复时按它重新装配。 */
    var parentReadOnly: Boolean = false,
    /** [com.example.core.agent.subagent.SubAgentType.id]。 */
    var type: String = "",
    /** 交给子代理的任务原文；窗口头部与恢复请求都用它。 */
    var task: String = "",
    var context: String = "",
    var files: List<String> = emptyList(),
    var verify: String = "",
    var step: String = "",
    var createdAt: Long = 0L,
    var updatedAt: Long = 0L,
)

/** jsonl 首行：让单个文件自包含会话身份，索引丢了也能按文件恢复。 */
private data class SubAgentHeader(
    val type: String = HEADER_TYPE,
    val version: Int = 1,
    val meta: SubAgentTranscriptMeta = SubAgentTranscriptMeta(),
)

private const val HEADER_TYPE = "subagent"

/** 用量快照的文件后缀：与主会话 `usage/` 目录同一个命名约定。 */
private const val USAGE_FILE_SUFFIX = ".usage.json"

/**
 * 子代理会话的落盘存储：一个会话一个 jsonl（首行 header + 逐条 [StoredMessage]）。
 *
 * 为什么与主会话分目录：主会话有索引、标签栏与历史浮层，子代理会话只从卡片进入；
 * 混在一起会让「历史会话」列表出现一堆用户从没主动建过的条目。
 *
 * 记录口径与主会话一致：thinking / process_text / tool 三条投影供界面重建，
 * role=ASSISTANT 的消息供下一轮请求重建（见 [rebuildHistory]）。
 * 子代理会话体量小（一段任务 + 追问问答），每次整份重写，省掉追加式日志的去重与截断问题。
 */
class SubAgentTranscriptStore(baseDir: Path) {

    private val rootDir: Path = baseDir
    private val gson = Gson()
    private val lock = Any()

    fun meta(id: String): SubAgentTranscriptMeta? = synchronized(lock) { read(id)?.first }

    fun records(id: String): List<StoredMessage> = synchronized(lock) { read(id)?.second.orEmpty() }

    /** 建会话文件；已存在时不动（事件重放不会把 header 覆盖成空任务）。 */
    fun ensure(meta: SubAgentTranscriptMeta) = synchronized(lock) {
        val file = fileOf(meta.id)
        if (Files.exists(file)) return
        write(file, meta, emptyList())
    }

    /** 追加记录：读回整份、追加、原子重写。 */
    fun append(id: String, records: List<StoredMessage>) {
        if (records.isEmpty()) return
        synchronized(lock) {
            val file = fileOf(id)
            val current = read(id) ?: return
            val meta = current.first
            meta.updatedAt = System.currentTimeMillis()
            val merged = current.second + records.mapIndexed { index, record ->
                record.copy(seq = current.second.size + index + 1)
            }
            write(file, meta, merged)
        }
    }

    fun delete(id: String) = synchronized(lock) {
        runCatching { Files.deleteIfExists(fileOf(id)) }
        // 用量快照跟着会话走：留着就是无主文件，重开同名会话还会读到旧数字。
        runCatching { Files.deleteIfExists(usageFile(id)) }
    }

    /** 最近一次落盘的用量快照；与主会话同一个约定，全零或坏文件都当作「没量过」。 */
    fun usage(id: String): SessionUsage? = synchronized(lock) {
        val file = usageFile(id)
        if (!Files.exists(file)) return null
        val parsed = runCatching {
            Files.newBufferedReader(file, UTF_8).use { reader -> gson.fromJson(reader, SessionUsage::class.java) }
        }.getOrNull()
        parsed?.takeUnless { it.isEmpty }
    }

    /**
     * 写用量快照：一份独立的小 JSON，不塞进 header。
     *
     * 每完成一次模型调用就要更新一次，而 header 在 jsonl 首行：
     * 跟着它写意味着每次都把整份会话重写一遍，代价远大于一张小快照。
     */
    fun writeUsage(id: String, usage: SessionUsage) = synchronized(lock) {
        val file = usageFile(id)
        Files.createDirectories(file.parent)
        val temp = file.resolveSibling("${file.fileName}.tmp")
        Files.newBufferedWriter(temp, UTF_8).use { writer ->
            writer.write(gson.toJson(usage.copy(updatedAt = System.currentTimeMillis())))
        }
        moveIntoPlace(temp, file)
    }

    private fun read(id: String): Pair<SubAgentTranscriptMeta, List<StoredMessage>>? {
        val file = fileOf(id)
        if (!Files.exists(file)) return null
        val lines = runCatching { Files.readAllLines(file, UTF_8) }.getOrNull() ?: return null
        // header 是「首行一条 JSON」：早期版本用 pretty-print 写成多行，逐行解析会一条都认不出，
        // 于是整份文件读不回来（append 也随之失效）。这里先逐行累积到能解析成 header 为止，
        // 两种格式都能读；累积不到就是坏文件。
        val headerText = StringBuilder()
        var meta: SubAgentTranscriptMeta? = null
        var index = 0
        while (index < lines.size) {
            val line = lines[index]
            index++
            if (line.isBlank()) continue
            headerText.append(line)
            val element = runCatching { JsonParser.parseString(headerText.toString()) }.getOrNull() ?: continue
            val type = element.takeIf { it.isJsonObject }?.asJsonObject?.get("type")?.asString
            if (type != HEADER_TYPE) continue
            meta = runCatching { gson.fromJson(element, SubAgentHeader::class.java) }.getOrNull()?.meta
            break
        }
        val header = meta ?: return null
        val messages = ArrayList<StoredMessage>(lines.size - index)
        while (index < lines.size) {
            val line = lines[index]
            index++
            if (line.isBlank()) continue
            runCatching { gson.fromJson(line, StoredMessage::class.java) }
                .getOrNull()
                ?.let(messages::add)
        }
        return header to messages
    }

    private fun write(file: Path, meta: SubAgentTranscriptMeta, messages: List<StoredMessage>) {
        Files.createDirectories(file.parent)
        val temp = file.resolveSibling("${file.fileName}.tmp")
        Files.newBufferedWriter(temp, UTF_8).use { writer ->
            // 单行 header：文件是 jsonl，一行一条，多行写出去就读不回来了。
            writer.write(gson.toJson(SubAgentHeader(meta = meta)))
            writer.newLine()
            messages.forEach { message ->
                writer.write(gson.toJson(message))
                writer.newLine()
            }
        }
        moveIntoPlace(temp, file)
    }

    private fun moveIntoPlace(temp: Path, file: Path) {
        try {
            Files.move(temp, file, ATOMIC_MOVE, REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temp, file, REPLACE_EXISTING)
        }
    }

    private fun fileStem(id: String): String = id.replace(Regex("[^A-Za-z0-9._-]"), "_")

    private fun fileOf(id: String): Path = rootDir.resolve("${fileStem(id)}.jsonl")

    /** 用量快照与 transcripts 分目录：一整个会话的正文与一张数字快照不该争同一个文件。 */
    private fun usageFile(id: String): Path =
        rootDir.resolve("usage").resolve("${fileStem(id)}$USAGE_FILE_SUFFIX")

    companion object {
        /** 与主会话同一个项目分片口径：同一项目主会话与子代理会话落在同一父目录下。 */
        fun baseDir(projectKey: String): Path {
            val hash = MessageDigest.getInstance("SHA-256")
                .digest(projectKey.toByteArray(UTF_8))
                .joinToString("") { "%02x".format(it) }
                .take(16)
            return Paths.get(
                com.intellij.openapi.application.PathManager.getSystemPath(),
                "code-assistant",
                "subagents",
                hash,
            )
        }
    }
}
