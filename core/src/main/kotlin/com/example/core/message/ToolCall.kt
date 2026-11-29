package com.example.core.message

data class ToolCall(
    val id: String,
    val name: String,
    val arguments: String,
)
