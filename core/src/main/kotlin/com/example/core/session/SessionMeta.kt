package com.example.core.session

data class SessionMeta(
    var id: String = "",
    var title: String = "",
    var createdAt: Long = 0L,
    var updatedAt: Long = 0L,
    var messageCount: Int = 0,
    /**
     * 完整对话数：用户发起 → 收到模型最终回复算 1 次，ask_user 的回答不另起一次。
     *
     * 历史会话列表行上的「N 次对话」读它；口径见 [ConversationCounter]。
     * 索引丢失时由会话文件重建，不依赖内存状态。
     */
    var conversationCount: Int = 0,
)
