package com.example.core.context

import com.example.core.message.Message
import com.example.core.message.ToolCall
import com.example.core.tool.ToolParamType
import com.example.core.tool.ToolSpec
import com.knuddels.jtokkit.api.EncodingType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TokenCounterTest {

    @Test
    fun `english text is counted by tiktoken rather than by length`() {
        // cl100k 把 "hello world" 切成 2 个 token；按 4 字符/token 会算成 3。
        assertEquals(2, TokenCounter.count("hello world", "gpt-4"))
    }

    @Test
    fun `chinese text is denser than its character count suggests`() {
        val tokens = TokenCounter.count("上下文用量应该实时显示出来", "gpt-4")
        // 15 个汉字：既不能退化成 fallback（≈10+），也不能按 4 字符/token（≈4）。
        assertTrue(tokens in 5..20, "中文 token 数异常：$tokens")
    }

    @Test
    fun `encoding follows the model name`() {
        assertEquals(EncodingType.O200K_BASE, TokenCounter.encodingTypeFor("gpt-4o-mini"))
        assertEquals(EncodingType.O200K_BASE, TokenCounter.encodingTypeFor("o3-mini"))
        assertEquals(EncodingType.CL100K_BASE, TokenCounter.encodingTypeFor("gpt-4-turbo"))
        assertEquals(EncodingType.CL100K_BASE, TokenCounter.encodingTypeFor("deepseek-chat"))
    }

    @Test
    fun `estimate adds per-message overhead and counts tool calls`() {
        val plain = TokenCounter.estimate(listOf(Message.user("hello")), "gpt-4")
        val withTool = TokenCounter.estimate(
            listOf(
                Message.assistant(
                    null,
                    listOf(ToolCall("call-1", "read_file", """{"path":"src/main/Foo.kt"}""")),
                ),
                Message.tool("ok", "call-1"),
            ),
            "gpt-4",
        )
        // 单条 "hello" 必须包含封装开销（>= 3），不能只有 1~2 个 token。
        assertTrue(plain >= 4, "消息开销缺失：$plain")
        assertTrue(withTool > plain, "tool_calls 参数没有被计入")
    }

    @Test
    fun `images cost by count instead of by base64 length`() {
        val oneImage = Message.user("看这张图", listOf("data:image/png;base64," + "A".repeat(40_000)))
        val textOnly = Message.user("看这张图")
        val withImage = TokenCounter.estimateOne(oneImage, "gpt-4")
        val withoutImage = TokenCounter.estimateOne(textOnly, "gpt-4")
        // 一张图必须按固定预算计入，且不能把 40k 字符的 base64 当成正文 token。
        assertTrue(withImage in withoutImage + 700..withoutImage + 900, "图片 token 估算异常：$withImage")
    }

    @Test
    fun `tool schemas are counted as request cost`() {
        val spec = ToolSpec(
            name = "read_file",
            description = "按行读取项目内的文本文件",
            parameters = mapOf(
                "path" to ToolSpec.ParameterSpec(ToolParamType.STRING, "相对项目根目录的路径"),
            ),
            required = listOf("path"),
        )
        val cost = TokenCounter.estimateTools(listOf(spec), "gpt-4")
        // 至少要盖住描述本身：只算消息会把几千 token 的 tools 声明漏掉。
        assertTrue(cost > TokenCounter.count(spec.description, "gpt-4"))
        assertEquals(0, TokenCounter.estimateTools(emptyList(), "gpt-4"))
    }

    @Test
    fun `empty input costs nothing`() {
        assertEquals(0, TokenCounter.estimate(emptyList(), "gpt-4"))
        assertEquals(0, TokenCounter.count("", "gpt-4"))
    }

    @Test
    fun `usage shows the measured value when available`() {
        val usage = ContextUsage(
            estimatedTokens = 1_000,
            measuredTokens = 1_100,
            measuredCompletionTokens = 200,
            measuredAgainstEstimate = 1_000,
            budgetTokens = 4_000,
            encoding = "cl100k_base",
        )
        // 实测 = 输入 + 输出：输出会进入历史，成为下一轮 prompt 的一部分。
        assertEquals(1_300, usage.tokens)
        assertEquals(0.325, usage.ratio, 1e-9)
        assertTrue(usage.hasMeasurement)
        // 偏差只看输入：分母是那次请求发出前的估算（不含回答）。
        assertEquals(1.1, usage.driftRatio!!, 1e-9)

        // 没有实测时状态条只按估算显示，drift 不可比较。
        val estimateOnly = usage.copy(measuredTokens = 0, measuredAgainstEstimate = 0)
        assertEquals(1_000, estimateOnly.tokens)
        assertEquals(null, estimateOnly.driftRatio)
        assertTrue(!estimateOnly.hasMeasurement)
    }
}
