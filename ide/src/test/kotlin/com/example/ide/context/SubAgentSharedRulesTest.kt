package com.example.ide.context

import com.example.ide.settings.LlmSettings
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 子代理共享段的边界：带上用户/项目规矩，把编排器专属的段挡在外面。
 *
 * 塞错段不会报错，只会让子代理被要求做它没有工具的事（派发、计划、todo）——
 * 扫描闸门那次就是这么卡住的，所以用断言把「哪些段能进」钉死。
 */
class SubAgentSharedRulesTest {

    private val shared = SystemPromptBuilder.buildSharedRules(
        project = null,
        settings = LlmSettings.State(),
    )

    @Test
    fun `user facing sections are carried into sub agents`() {
        assertTrue(shared.contains("<communication_rules>"))
        assertTrue(shared.contains("<safety_and_boundaries>"))
        assertTrue(shared.contains("<context_and_token_discipline>"))
        assertTrue(shared.contains("<citation_format>"))
    }

    @Test
    fun `orchestrator only sections are kept out`() {
        // role 会让子代理以为自己是编排器；后两段讲的是它没有的工具（dispatch / todo / 计划）。
        assertFalse(shared.contains("<role>"))
        assertFalse(shared.contains("<coding_and_tool_rules>"))
        assertFalse(shared.contains("<mode_policy>"))
        // 交付格式由每种类型自己的提示词定义，主对话的排版要求插进去只会互相打架。
        assertFalse(shared.contains("<output_format>"))
    }

    /**
     * 共享段与主对话同源：子代理拿到的必须是设置里那份最新文案，而不是另一套手写副本。
     *
     * 比具体句子：折叠策略与 turn_context 字段清单刚对齐过实现，若子代理侧还停在旧描述，
     * 它就会按「更早的历史已被丢弃」来理解自己看到的上下文。
     */
    @Test
    fun `shared sections are the current defaults`() {
        assertTrue(shared.contains("passes 90% of the window"))
        assertTrue(shared.contains("`Diagnostics Caveat`"))
        assertTrue(shared.contains("`First Step Strategy`"))
    }
}
