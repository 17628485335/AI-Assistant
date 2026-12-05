package com.example.core.llm

data class LlmConfig(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val temperature: Double = 0.7,
    /** 等响应头的超时；拿到响应体后由 [streamIdleTimeoutSeconds] 接管。 */
    val timeoutSeconds: Long = 30,
    /**
     * 流式响应空闲超时：连续这么多秒没收到任何 SSE 数据就主动断流。
     *
     * 不限制整轮总时长——模型连续吐 token 时不会被掐断，只针对“连上后沉默”的挂起。
     */
    val streamIdleTimeoutSeconds: Long = 30,
    /**
     * 输出 token 上限；null 表示不传，交给服务端默认值。
     *
     * 旁路请求（标题、润色、下一句预测）必须封顶：它们只要几句话，
     * 偶发一次长输出就会把成本放大几十倍。主请求保持 null，请求体字节不变。
     */
    val maxTokens: Int? = null,
    /** 命中即停止的字符串；为空表示不传，同样用于给旁路请求封口。 */
    val stop: List<String> = emptyList(),
    /**
     * 推理强度：`off` / `low` / `medium` / `high`，null 表示不发送。
     *
     * 为什么需要显式传：混合思考模型（如 DeepSeek 的 flash 版本）默认只回正文，
     * 只有带上 `reasoning.effort` 才会流式返回 `reasoning_content`，
     * 不传时界面上的「深度思考」永远不会出现——不是渲染坏了，是服务端没给。
     *
     * 网关不认识这个字段时会自动去掉重试，并在这份 client 上记住，后续不再重发。
     */
    val reasoningEffort: String? = null,
    /**
     * 接口协议：默认 OpenAI 兼容（历史行为），选 Anthropic 时改用 Messages API。
     *
     * 放在末尾且带默认值：现有调用点都是按位置传前三个参数，加在尾部不会改变它们。
     */
    val protocol: LlmProtocol = LlmProtocol.OPENAI,
)
