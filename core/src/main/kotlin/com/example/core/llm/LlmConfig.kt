package com.example.core.llm

data class LlmConfig(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val temperature: Double = 0.7,
    val timeoutSeconds: Long = 120,
)
