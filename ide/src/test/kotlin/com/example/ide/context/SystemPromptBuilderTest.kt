package com.example.ide.context

import com.example.ide.settings.LlmSettings
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 提示词「随插件一起分发」的守护测试。
 *
 * 七段静态提示词只存在代码常量里，设置页的「恢复默认」、新装用户的初始 State、子代理共享段
 * 全部读同一份；一旦某段被回退成旧副本或拼装顺序被调换，用户装完插件拿到的就不是最新版。
 * 这些断言钉住三件事：新装 State 等于常量、拼装段齐全且顺序不变、迁移不污染新装默认值。
 */
class SystemPromptBuilderTest {

    private val tags = listOf(
        "role",
        "communication_rules",
        "coding_and_tool_rules",
        "mode_policy",
        "safety_and_boundaries",
        "context_and_token_discipline",
        "output_format",
        "citation_format",
    )

    /** 新装即用：不依赖任何外部文件，默认 State 直接拼出完整的 system 提示词。 */
    @Test
    fun `fresh install renders every default section`() {
        SystemPromptBuilder.invalidate()
        val prompt = SystemPromptBuilder.build(LlmSettings.State(), project = null)

        tags.forEach { tag ->
            assertTrue(prompt.contains("<$tag>"), "缺少 <$tag>：这段默认值没有随插件一起发出")
        }
        // 顺序是模型侧前缀缓存与指令优先级的一部分，插段只能加在末尾。
        val positions = tags.map { prompt.indexOf("<$it>") }
        assertEquals(positions.sorted(), positions, "段落顺序被改动，缓存前缀会整段失效")
    }

    /** 全新 State 的每一段必须逐字等于代码里的默认常量，不能是某个旧副本或空串。 */
    @Test
    fun `fresh state equals the shipped defaults`() {
        val state = LlmSettings.State()

        assertEquals(LlmSettings.State.DEFAULT_ROLE, state.promptRole)
        assertEquals(LlmSettings.State.DEFAULT_COMMUNICATION_RULES, state.promptCommunicationRules)
        assertEquals(LlmSettings.State.DEFAULT_CODING_AND_TOOL_RULES, state.promptCodingAndToolRules)
        assertEquals(LlmSettings.State.DEFAULT_MODE_POLICY, state.promptModePolicy)
        assertEquals(LlmSettings.State.DEFAULT_SAFETY_AND_BOUNDARIES, state.promptSafetyAndBoundaries)
        assertEquals(
            LlmSettings.State.DEFAULT_CONTEXT_AND_TOKEN_DISCIPLINE,
            state.promptContextAndTokenDiscipline,
        )
        assertEquals(LlmSettings.State.DEFAULT_OUTPUT_FORMAT, state.promptOutputFormat)
    }

    /**
     * 锁定「最新版」的标志句：默认值被回退成旧文案时，这里先红，而不是等用户装完发现行为不对。
     *
     * 只挑那些「改过一次就说明版本变了」的句子，不逐字比对全文——全文改排版时不该拦。
     */
    @Test
    fun `defaults carry the current rules`() {
        val state = LlmSettings.State()

        assertTrue(state.promptRole.contains("expert AI coding assistant"))
        assertTrue(state.promptCommunicationRules.contains("Ambiguous Input"))
        // 编排：数到 3 就派 explorer、探索报告不是开干许可。
        assertTrue(state.promptCodingAndToolRules.contains("Count Them: three reconnaissance calls"))
        assertTrue(state.promptCodingAndToolRules.contains("permission to act"))
        // 上下文：摘要器的真实行为（90% 触发、<conversation_summary>、保留最近两轮）。
        assertTrue(state.promptContextAndTokenDiscipline.contains("passes 90% of the window"))
        assertTrue(state.promptContextAndTokenDiscipline.contains("<conversation_summary>"))
        // turn_context 字段清单：只在「无法解析符号」时出现的两项不能漏。
        assertTrue(state.promptContextAndTokenDiscipline.contains("`Diagnostics Caveat`"))
        assertTrue(state.promptContextAndTokenDiscipline.contains("`First Step Strategy`"))
        // 输出格式：一条列表一个事实 + 引用改动必须带行号。
        assertTrue(state.promptOutputFormat.contains("One fact per bullet"))
        assertTrue(state.promptOutputFormat.contains("Cite the Changed Line"))
        // 引用格式是代码常量段，不在设置里，也不允许被改坏。
        SystemPromptBuilder.invalidate()
        assertTrue(SystemPromptBuilder.build(state, project = null).contains("路径:行号"))
    }

    /** 迁移只服务旧配置：对新装默认值必须无操作，否则升级逻辑会往最新文案里塞回旧句。 */
    @Test
    fun `migration leaves a fresh state untouched`() {
        val fresh = LlmSettings.State()
        val migrated = LlmSettings.State().apply { migrateLegacy() }

        assertEquals(fresh.promptRole, migrated.promptRole)
        assertEquals(fresh.promptCommunicationRules, migrated.promptCommunicationRules)
        assertEquals(fresh.promptCodingAndToolRules, migrated.promptCodingAndToolRules)
        assertEquals(fresh.promptModePolicy, migrated.promptModePolicy)
        assertEquals(fresh.promptSafetyAndBoundaries, migrated.promptSafetyAndBoundaries)
        assertEquals(fresh.promptContextAndTokenDiscipline, migrated.promptContextAndTokenDiscipline)
        assertEquals(fresh.promptOutputFormat, migrated.promptOutputFormat)
    }
}
