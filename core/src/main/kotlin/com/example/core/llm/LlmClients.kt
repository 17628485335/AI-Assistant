package com.example.core.llm

/**
 * 按协议创建客户端。
 *
 * 所有发起请求的地方都走这里，而不是直接 new 具体实现：
 * 新增一种协议时只改这一处，上层（agent、润色、标题、记忆提炼、轮末预测）不必逐个改。
 */
object LlmClients {
    fun create(config: LlmConfig): LlmClient = when (config.protocol) {
        LlmProtocol.OPENAI -> OpenAiLlmClient(config)
        LlmProtocol.ANTHROPIC -> AnthropicLlmClient(config)
    }
}
