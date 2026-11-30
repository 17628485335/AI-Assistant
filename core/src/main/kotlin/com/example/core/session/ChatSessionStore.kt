package com.example.core.session

interface ChatSessionStore : AutoCloseable {
    fun listSessions(): List<SessionMeta>
    fun getActiveSessionId(): String?
    fun setActiveSessionId(sessionId: String?)

    fun loadMessages(sessionId: String): List<StoredMessage>
    fun createSession(title: String): SessionMeta

    /**
     * 重命名会话：索引与会话文件头一起更新，
     * 保证索引丢失后按文件重建时标题不会退回旧值。
     */
    fun renameSession(sessionId: String, title: String)

    fun appendMessages(sessionId: String, messages: List<StoredMessage>)
    fun replaceMessages(sessionId: String, messages: List<StoredMessage>)
    fun clearMessages(sessionId: String)
    fun deleteSession(sessionId: String)

    override fun close() = Unit

    companion object {
        /**
         * 新会话的默认标题。
         *
         * 只在「新建标签页」这一处定义，界面（标签页标题）、持久化（会话头/索引）与
         * 初始化兜底都引用它，避免各处文案不一致。
         */
        const val DEFAULT_TITLE: String = "Empty Chat"
    }
}
