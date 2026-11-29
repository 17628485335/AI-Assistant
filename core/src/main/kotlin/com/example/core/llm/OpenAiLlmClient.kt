package com.example.core.llm

import com.example.core.message.ToolCall
import com.example.core.message.Message
import com.example.core.tool.ToolSpec

class OpenAiLlmClient(config: LlmConfig) : BaseOpenAiCompatibleClient(config)
