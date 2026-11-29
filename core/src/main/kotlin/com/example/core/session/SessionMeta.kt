package com.example.core.session

data class SessionMeta(
    var id: String = "",
    var title: String = "",
    var createdAt: Long = 0L,
    var updatedAt: Long = 0L,
    var messageCount: Int = 0,
)
