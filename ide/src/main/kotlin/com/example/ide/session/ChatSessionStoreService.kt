package com.example.ide.session

import com.example.core.session.ChatSessionStore
import com.example.core.session.JsonlChatSessionStore
import com.example.core.session.SessionChangeState
import com.example.core.session.SessionMeta
import com.example.core.session.SessionPlan
import com.example.core.session.SessionSummary
import com.example.core.session.SessionUiState
import com.example.core.session.SessionUsage
import com.example.core.session.StoredMessage
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.PathManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Path
import java.nio.file.Paths
import java.security.MessageDigest

@Service(Service.Level.PROJECT)
class ChatSessionStoreService(private val project: Project) : ChatSessionStore, Disposable {
    @Volatile
    private var delegate: ChatSessionStore? = null

    override fun listSessions(): List<SessionMeta> = store().listSessions()
    override fun getActiveSessionId(): String? = store().getActiveSessionId()
    override fun setActiveSessionId(sessionId: String?) = store().setActiveSessionId(sessionId)
    override fun readOpenSessionIds(): List<String>? = store().readOpenSessionIds()
    override fun writeOpenSessionIds(ids: List<String>) = store().writeOpenSessionIds(ids)
    override fun loadMessages(sessionId: String): List<StoredMessage> = store().loadMessages(sessionId)
    override fun createSession(title: String): SessionMeta = store().createSession(title)
    override fun renameSession(sessionId: String, title: String) = store().renameSession(sessionId, title)
    override fun appendMessages(sessionId: String, messages: List<StoredMessage>) =
        store().appendMessages(sessionId, messages)
    override fun replaceMessages(sessionId: String, messages: List<StoredMessage>) =
        store().replaceMessages(sessionId, messages)
    override fun clearMessages(sessionId: String) = store().clearMessages(sessionId)
    override fun deleteSession(sessionId: String) = store().deleteSession(sessionId)
    override fun saveImages(sessionId: String, dataUrls: List<String>): List<String> =
        store().saveImages(sessionId, dataUrls)
    override fun loadImages(sessionId: String, names: List<String>): List<String> =
        store().loadImages(sessionId, names)
    override fun readSummary(sessionId: String): SessionSummary? = store().readSummary(sessionId)
    override fun writeSummary(sessionId: String, summary: SessionSummary) =
        store().writeSummary(sessionId, summary)
    override fun readUsage(sessionId: String): SessionUsage? = store().readUsage(sessionId)
    override fun writeUsage(sessionId: String, usage: SessionUsage) = store().writeUsage(sessionId, usage)
    override fun readChangeState(sessionId: String): SessionChangeState? = store().readChangeState(sessionId)
    override fun writeChangeState(sessionId: String, state: SessionChangeState) =
        store().writeChangeState(sessionId, state)
    override fun readPlan(sessionId: String): SessionPlan? = store().readPlan(sessionId)
    override fun writePlan(sessionId: String, plan: SessionPlan) = store().writePlan(sessionId, plan)
    override fun readUiState(sessionId: String): SessionUiState? = store().readUiState(sessionId)
    override fun writeUiState(sessionId: String, state: SessionUiState) = store().writeUiState(sessionId, state)

    override fun dispose() {
        delegate?.close()
        delegate = null
    }

    private fun store(): ChatSessionStore =
        delegate ?: synchronized(this) {
            delegate ?: JsonlChatSessionStore(resolveBaseDir()).also { delegate = it }
        }

    private fun resolveBaseDir(): Path {
        val key = project.basePath?.let { "path:$it" } ?: "name:${project.name}"
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(16)
        return Paths.get(PathManager.getSystemPath(), "code-assistant", "sessions", hash)
    }

    companion object {
        fun getInstance(project: Project): ChatSessionStoreService =
            project.getService(ChatSessionStoreService::class.java)
    }
}
