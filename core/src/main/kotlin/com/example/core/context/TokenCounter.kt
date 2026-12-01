package com.example.core.context

import com.example.core.message.HumanMessage
import com.example.core.message.Message
import com.example.core.tool.ToolSpec
import com.knuddels.jtokkit.Encodings
import com.knuddels.jtokkit.api.Encoding
import com.knuddels.jtokkit.api.EncodingType

/**
 * 本地 token 计数（tiktoken 编码）。
 *
 * 和 [com.example.core.llm.LlmUsage] 分工不同，不要混用：
 * - **实测**：服务端 `usage.prompt_tokens`，请求发出后才拿得到，是唯一权威值；
 * - **估算**：这里。请求发出前就能算出「即将发送的完整上下文」有多大，
 *   界面才能在发送前显示用量，也不用为了看用量白跑一次请求。
 *
 * 编码按模型名推断（[encodingTypeFor]）：o200k_base 覆盖 gpt-4o / gpt-4.1 / gpt-5 / o1 / o3，
 * 其余一律 cl100k_base——DeepSeek、Qwen 等兼容网关的分词与 cl100k 接近，实测偏差通常 <5%。
 *
 * 词表懒加载：只有真正计过数才会把几 MB 的编码表读进内存，启动阶段不付这个成本。
 */
object TokenCounter {

    /** OpenAI 的消息封装开销：每条消息固定 3 个分隔 token，整个序列末尾再加 3 个。 */
    private const val TOKENS_PER_MESSAGE = 3
    private const val TOKENS_PRIMING = 3

    /**
     * 每张图的估算值。
     *
     * 图片的 token 不由字节数决定，而由尺寸决定：长边 1568 的图约切成 4 个 512 tile，
     * 按 OpenAI 的 `85 + 170 × tiles` 约 765，这里取整到 800 留点余量。
     * 图片按 data URL 存在正文之外，只算字符会把一张图算成几万个 token（base64 很长），
     * 所以计数时必须按张数单独累加、跳过 base64 本身。
     */
    private const val TOKENS_PER_IMAGE = 800

    /**
     * 文本 → token 数的缓存上限。
     *
     * 界面每轮都要估算同一份历史（system 提示词尤其大且恒定），
     * 不缓存的话一次请求里同一个词表要重算十几遍。
     */
    private const val MAX_CACHED_TEXTS = 512

    private val registry by lazy { Encodings.newDefaultEncodingRegistry() }
    private val encodings = HashMap<EncodingType, Encoding>()

    /** 加载失败的编码：记下来，避免每次计数都重试一次几 MB 的词表解析。 */
    private val failed = HashSet<EncodingType>()

    /** 按「编码 + 原文」缓存的计数结果；访问敏感顺序，热 key 不会被新文本挤掉。 */
    private val counts = object : LinkedHashMap<String, Int>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?): Boolean =
            size > MAX_CACHED_TEXTS
    }

    /** 模型名 → tiktoken 编码。识别不出的模型一律用 cl100k_base（覆盖面最广）。 */
    fun encodingTypeFor(model: String): EncodingType {
        val name = model.lowercase()
        val o200k = listOf("gpt-4o", "gpt-4.1", "gpt-5", "o1", "o3", "o4", "chatgpt-4o")
        return if (o200k.any { it in name }) EncodingType.O200K_BASE else EncodingType.CL100K_BASE
    }

    /** 展示用的编码名，例如 `cl100k_base`。 */
    fun encodingLabelFor(model: String): String = encodingTypeFor(model).name.lowercase()

    /** 单段文本的 token 数。词表不可用时退化为字符特征估算，不抛异常。 */
    fun count(text: String, model: String = ""): Int {
        if (text.isEmpty()) return 0
        val type = encodingTypeFor(model)
        return countWith(encodingOrNull(type), type, text)
    }

    /**
     * 单条消息的 token 数：含消息封装开销，不含整个序列末尾的 priming。
     * 上下文预算按它逐条累计，避免为了算总账而反复编码同一批历史。
     */
    fun estimateOne(message: Message, model: String = ""): Int {
        val type = encodingTypeFor(model)
        val encoding = encodingOrNull(type)
        var total = TOKENS_PER_MESSAGE
        total += countWith(encoding, type, message.role.name.lowercase())
        message.content?.let { total += countWith(encoding, type, it) }
        if (message is HumanMessage) total += message.images.size * TOKENS_PER_IMAGE
        message.toolCalls.forEach { call ->
            total += countWith(encoding, type, call.name)
            total += countWith(encoding, type, call.arguments)
        }
        return total
    }

    /**
     * 一次请求的输入总量：消息封装开销 + 各条正文 + tool_calls 的 name/arguments。
     *
     * 只算输入侧（system + 历史 + 本轮提问），不含模型将要生成的回复——
     * 后者才是 [com.example.core.context.ContextPolicy.Budget.reserveForAnswer] 预留的那部分。
     */
    fun estimate(messages: List<Message>, model: String = ""): Int {
        if (messages.isEmpty()) return 0
        val type = encodingTypeFor(model)
        val encoding = encodingOrNull(type)
        var total = TOKENS_PRIMING
        messages.forEach { message ->
            total += TOKENS_PER_MESSAGE
            total += countWith(encoding, type, message.role.name.lowercase())
            message.content?.let { total += countWith(encoding, type, it) }
            if (message is HumanMessage) total += message.images.size * TOKENS_PER_IMAGE
            message.toolCalls.forEach { call ->
                total += countWith(encoding, type, call.name)
                total += countWith(encoding, type, call.arguments)
            }
        }
        return total
    }

    /**
     * 工具 schema 的骨架开销（`{"type":"function","function":{…}}`、括号、固定字段名）。
     *
     * tools 数组在每次请求里都完整重发，且位于 messages 之前，属于必须计入的输入成本。
     * 之前只算 messages，估算偏乐观，界面显示的已用额度会低于实际。
     */
    private const val TOKENS_PER_TOOL = 10

    /**
     * 一次请求的全部工具声明开销。
     *
     * 描述与参数名都要逐字计入：工具数量本身就是固定成本（31 个工具约 3k+ token），
     * 加工具时该成本同步上涨，这一点必须反映到上下文用量上。
     */
    fun estimateTools(specs: List<ToolSpec>, model: String = ""): Int {
        if (specs.isEmpty()) return 0
        val type = encodingTypeFor(model)
        val encoding = encodingOrNull(type)
        return specs.sumOf { spec ->
            var total = TOKENS_PER_TOOL
            total += countWith(encoding, type, spec.name)
            total += countWith(encoding, type, spec.description)
            spec.parameters.forEach { (name, param) ->
                total += countWith(encoding, type, name)
                total += countWith(encoding, type, param.type.schemaName)
                total += countWith(encoding, type, param.description)
            }
            spec.required.forEach { total += countWith(encoding, type, it) }
            total
        }
    }

    private fun countWith(encoding: Encoding?, type: EncodingType, text: String): Int {
        if (text.isEmpty()) return 0
        // 缓存 key 必须带编码：同一个字符串在 cl100k / o200k 下 token 数不同。
        val key = type.name + '\u0000' + text
        synchronized(counts) { counts[key]?.let { return it } }
        // 文本里出现特殊 token 字面量（如 <|endoftext|>）时 encode 会抛，ordinary 版本按普通文本处理。
        val value = if (encoding != null) {
            runCatching { encoding.countTokensOrdinary(text) }.getOrElse { fallbackCount(text) }
        } else {
            fallbackCount(text)
        }
        synchronized(counts) { counts[key] = value }
        return value
    }

    private fun encodingOrNull(type: EncodingType): Encoding? = synchronized(encodings) {
        encodings[type] ?: if (type in failed) {
            null
        } else {
            runCatching { registry.getEncoding(type) }
                .onFailure { failed += type }
                .getOrNull()
                ?.also { encodings[type] = it }
        }
    }

    /**
     * 词表不可用时的退化估算：CJK 按 1.5 字/token（tiktoken 对中文的典型比例），
     * 其余按 4 字符/token。只用于兜底，正常情况下永远走 tiktoken。
     */
    private fun fallbackCount(text: String): Int {
        var cjk = 0
        var other = 0
        for (ch in text) {
            val code = ch.code
            val isCjk = code in 0x2E80..0x9FFF || code in 0xF900..0xFAFF ||
                code in 0x3000..0x303F || code in 0xFF00..0xFFEF
            if (isCjk) cjk++ else other++
        }
        return cjk * 2 / 3 + other / 4 + 1
    }
}
