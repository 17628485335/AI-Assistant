package com.example.core.session

interface ChatSessionStore : AutoCloseable {
    fun listSessions(): List<SessionMeta>
    fun getActiveSessionId(): String?
    fun setActiveSessionId(sessionId: String?)

    fun loadMessages(sessionId: String): List<StoredMessage>
    fun createSession(title: String): SessionMeta
    fun appendMessages(sessionId: String, messages: List<StoredMessage>)
    fun replaceMessages(sessionId: String, messages: List<StoredMessage>)
    fun clearMessages(sessionId: String)
    fun deleteSession(sessionId: String)

    override fun close() = Unit
}
