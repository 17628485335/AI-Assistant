package com.example.core.llm

/**
 * 接口协议：决定请求地址、鉴权头、请求体结构与流式事件格式。
 *
 * 现在只有两家：OpenAI 兼容（`/chat/completions`）与 Anthropic（`/v1/messages`）。
 * 差异全部封在各自的 [LlmClient] 实现里，上层只按枚举选择实现。
 */
enum class LlmProtocol(val id: String, val label: String) {
    OPENAI("openai", "OpenAI 兼容"),
    ANTHROPIC("anthropic", "Anthropic");

    companion object {
        /**
         * 解析存盘的协议标识。
         *
         * 空值/未知值一律回落到 [OPENAI]：老配置里没有这个字段，
         * 而它们存的时候只有 OpenAI 兼容一家，回落即等价于「保持原状」。
         */
        fun fromId(id: String?): LlmProtocol {
            val normalized = id?.trim()?.lowercase()
            return entries.firstOrNull { it.id == normalized } ?: OPENAI
        }
    }
}
