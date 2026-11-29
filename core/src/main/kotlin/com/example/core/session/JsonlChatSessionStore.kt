package com.example.core.session

import com.google.gson.Gson
import com.google.gson.GsonBuilder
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
import java.util.UUID

private data class SessionIndex(
    var version: Int = 1,
    var activeSessionId: String? = null,
    var sessions: MutableList<SessionMeta> = mutableListOf(),
)

class JsonlChatSessionStore(baseDir: Path) : ChatSessionStore {
    private val rootDir: Path = baseDir
    private val sessionsDir: Path = rootDir.resolve("sessions")
    private val indexFile: Path = rootDir.resolve("index.json")
    private val indexGson = GsonBuilder().setPrettyPrinting().create()
    private val lineGson = Gson()
    private val lock = Any()

    private var index: SessionIndex

    init {
        Files.createDirectories(sessionsDir)
        index = readIndex()
        reconcile()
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

    override fun loadMessages(sessionId: String): List<StoredMessage> = synchronized(lock) {
        val file = sessionFile(sessionId)
        if (!Files.exists(file)) return emptyList()

        Files.newBufferedReader(file, UTF_8).useLines { lines ->
            lines.mapNotNull { line ->
                if (line.isBlank()) return@mapNotNull null
                try {
                    lineGson.fromJson(line, StoredMessage::class.java)
                } catch (_: Exception) {
                    null
                }
            }.toList()
        }
    }

    override fun createSession(title: String): SessionMeta = synchronized(lock) {
        val now = System.currentTimeMillis()
        val meta = SessionMeta(
            id = UUID.randomUUID().toString(),
            title = title,
            createdAt = now,
            updatedAt = now,
        )
        index.sessions.add(meta)
        if (index.activeSessionId == null) index.activeSessionId = meta.id

        Files.createDirectories(sessionFile(meta.id).parent)
        Files.createFile(sessionFile(meta.id))
        writeIndex()
        meta.copy()
    }

    override fun appendMessages(sessionId: String, messages: List<StoredMessage>) {
        if (messages.isEmpty()) return

        synchronized(lock) {
            val meta = index.sessions.firstOrNull { it.id == sessionId } ?: return
            val now = System.currentTimeMillis()
            val records = messages.mapIndexed { offset, message ->
                message.copy(
                    seq = meta.messageCount + offset + 1,
                    createdAt = message.createdAt.takeIf { it > 0 } ?: now,
                )
            }

            Files.newBufferedWriter(sessionFile(sessionId), UTF_8, CREATE, WRITE, APPEND).use { writer ->
                records.forEach { message ->
                    lineGson.toJson(message, writer)
                    writer.newLine()
                }
            }

            meta.messageCount += records.size
            meta.updatedAt = now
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

        writeLines(sessionFile(sessionId), records)
        meta.messageCount = records.size
        meta.updatedAt = now
        writeIndex()
    }

    override fun clearMessages(sessionId: String) = synchronized(lock) {
        val meta = index.sessions.firstOrNull { it.id == sessionId } ?: return
        Files.deleteIfExists(sessionFile(sessionId))
        meta.messageCount = 0
        meta.updatedAt = System.currentTimeMillis()
        writeIndex()
    }

    override fun deleteSession(sessionId: String) = synchronized(lock) {
        val meta = index.sessions.firstOrNull { it.id == sessionId } ?: return
        index.sessions.remove(meta)
        if (index.activeSessionId == sessionId) {
            index.activeSessionId = index.sessions.lastOrNull()?.id
        }
        Files.deleteIfExists(sessionFile(sessionId))
        writeIndex()
    }

    override fun close() = Unit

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
        val iterator = index.sessions.iterator()
        while (iterator.hasNext()) {
            val meta = iterator.next()
            if (!Files.exists(sessionFile(meta.id))) {
                iterator.remove()
                dirty = true
            }
        }
        if (index.activeSessionId != null && index.sessions.none { it.id == index.activeSessionId }) {
            index.activeSessionId = null
            dirty = true
        }
        if (dirty) writeIndex()
    }

    private fun writeIndex() {
        writeJson(indexFile, index)
    }

    private fun writeLines(file: Path, messages: List<StoredMessage>) {
        val temp = tempFile(file)
        Files.createDirectories(temp.parent)
        Files.newBufferedWriter(temp, UTF_8, CREATE, TRUNCATE_EXISTING, WRITE).use { writer ->
            messages.forEach { message ->
                lineGson.toJson(message, writer)
                writer.newLine()
            }
        }
        moveIntoPlace(temp, file)
    }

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

    private fun sessionFile(sessionId: String): Path {
        val safeId = sessionId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return sessionsDir.resolve("$safeId.jsonl")
    }
}
