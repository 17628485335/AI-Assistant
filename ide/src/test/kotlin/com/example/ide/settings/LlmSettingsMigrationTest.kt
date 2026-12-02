package com.example.ide.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * explorer 判据的迁移：从「只认多文件改动」扩到「改动 + 宽范围只读扫描」。
 *
 * 这条规则的失效方式很安静：配置里留着旧判据，模型就照着「这不是改动」不派子代理，
 * 界面上一切正常，只是整份全项目排查都在主对话里自己做——所以用断言把它钉住。
 */
class LlmSettingsMigrationTest {

    private val broadSweep =
        "Every change that touches two or more files, and every broad read-only sweep - a whole-project bug " +
            "hunt, an audit, mapping an unfamiliar module or dependency chain - must start with one `explorer` " +
            "call per module or area instead of reading those files yourself"

    private val changesOnly =
        "Every change that touches two or more files must start with one `explorer` call instead of " +
            "reading those files yourself"

    private val oldest =
        "Start a refactor or a cross-module change with one `explorer` call instead of reading files yourself"

    /** 默认值本身必须带上新判据：只改迁移、不改默认，新用户永远拿不到它。 */
    @Test
    fun `default rules already cover broad read only sweeps`() {
        assertTrue(LlmSettings.State().promptCodingAndToolRules.contains("every broad read-only sweep"))
    }

    @Test
    fun `upgrades the changes only trigger`() {
        val state = LlmSettings.State().apply {
            promptCodingAndToolRules = promptCodingAndToolRules.replace(broadSweep, changesOnly)
        }
        assertFalse(state.promptCodingAndToolRules.contains("broad read-only sweep"))

        state.migrateLegacy()

        assertTrue(state.promptCodingAndToolRules.contains("every broad read-only sweep"))
        assertTrue(state.promptCodingAndToolRules.contains("one `explorer` call per module or area"))
    }

    /** 最早那代（只在重构 / 跨模块改动时探索）要一路升到现行判据，不能停在中间那代。 */
    @Test
    fun `upgrades the oldest trigger all the way`() {
        val state = LlmSettings.State().apply {
            promptCodingAndToolRules = promptCodingAndToolRules
                .replace(broadSweep, changesOnly)
                .replace(changesOnly, oldest)
        }
        assertTrue(state.promptCodingAndToolRules.contains(oldest))

        state.migrateLegacy()

        assertTrue(state.promptCodingAndToolRules.contains("every broad read-only sweep"))
        assertFalse(state.promptCodingAndToolRules.contains(oldest))
    }

    /** 用户改写过这段就一字不动：升级只替换仍是默认原文的句子。 */
    @Test
    fun `hand written rules are left untouched`() {
        val custom = "- **My Rule**: 自定义的编排规则，升级时不许被改。"
        val state = LlmSettings.State().apply { promptCodingAndToolRules = custom }

        state.migrateLegacy()

        assertEquals(custom, state.promptCodingAndToolRules)
    }
}
