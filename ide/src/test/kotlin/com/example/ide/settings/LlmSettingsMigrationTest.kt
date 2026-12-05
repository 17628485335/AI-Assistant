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
    fun `default rules batch same file edits`() {
        assertTrue(
            LlmSettings.State().promptCodingAndToolRules.contains("**Batch Same-File Edits**"),
        )
    }

    /** 已有配置也要补上合批规则；旧默认里没有这条，不能只改新用户默认值。 */
    @Test
    fun `migrates previous defaults with batch same file edits`() {
        val state = LlmSettings.State()
        val marker = "- **Batch Same-File Edits**:"
        val text = state.promptCodingAndToolRules
        val start = text.indexOf(marker)
        assertTrue(start >= 0)
        val end = text.indexOf('\n', start).let { if (it < 0) text.length else it + 1 }
        state.promptCodingAndToolRules = text.removeRange(start, end)
        assertFalse(state.promptCodingAndToolRules.contains(marker))

        state.migrateLegacy()

        assertTrue(state.promptCodingAndToolRules.contains(marker))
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

    /**
     * 数到 3 就派：判据从「任务类型」改成计数器。
     *
     * 实测「查找这个项目的bug」那一轮，模型四次复述了「宽范围扫描要先派 explorer」之后仍然自己读了
     * 二十多步——规则越需要它自己解释越容易被跳过，所以这句必须跟着默认值一起发出去。
     */
    @Test
    fun `default rules count self scans`() {
        assertTrue(LlmSettings.State().promptCodingAndToolRules.contains("Count Them: three reconnaissance calls"))
    }

    /** 已经存过旧版编排规则的配置要补上这一句（否则手头会话永远拿不到新规则）。 */
    @Test
    fun `upgrades configs that predate the scan counter`() {
        val state = LlmSettings.State().apply {
            promptCodingAndToolRules = promptCodingAndToolRules.replace(
                "Count Them: three reconnaissance calls",
                "",
            )
        }
        assertFalse(state.promptCodingAndToolRules.contains("Count Them"))

        state.migrateLegacy()

        assertTrue(state.promptCodingAndToolRules.contains("Count Them: three reconnaissance calls"))
        // 只补一次：结尾句仍然是原来的，不能因为重复跑迁移而堆两份。
        assertEquals(1, Regex("Count Them").findAll(state.promptCodingAndToolRules).count())
    }

    /**
     * Dirty Files 已暂停注入：旧配置里对该字段的描述与示例要一起删掉。
     *
     * 不删的话模型会按提示词去找一个永远不会出现的字段；只删固定片段，
     * 相邻的 Project SDK / Build 等兄弟字段必须原样留着。
     */
    @Test
    fun `removes the retired dirty files field from saved prompts`() {
        val state = LlmSettings.State().apply {
            // 构造旧版文案：字段清单 + 示例各补回一份 Dirty Files。
            promptContextAndTokenDiscipline = promptContextAndTokenDiscipline
                .replace(
                    "`Project SDK / Build`",
                    "`Dirty Files` (indented list of modified paths, max 8), `Project SDK / Build`",
                )
                .replace(
                    "- Project SDK / Build: Java 21 (Gradle)",
                    "- Dirty Files:\n  - src/A.kt\n  - src/B.kt\n- Project SDK / Build: Java 21 (Gradle)",
                )
        }
        assertTrue(state.promptContextAndTokenDiscipline.contains("Dirty Files"))

        state.migrateLegacy()

        assertFalse(state.promptContextAndTokenDiscipline.contains("Dirty Files"))
        // 兄弟字段不能被连带删掉（示例里的子项只吃到 Dirty Files 这一节为止）。
        assertTrue(state.promptContextAndTokenDiscipline.contains("`Project SDK / Build`"))
        assertTrue(state.promptContextAndTokenDiscipline.contains("- Project SDK / Build: Java 21 (Gradle)"))
    }


    // -----------------------------------------------------------------------
    // 扫描预算与单点豁免：提示词口径必须与框架闸门一致
    // -----------------------------------------------------------------------

    /** 旧句把 `read_file` 也算成侦察，而框架的 SCAN_TOOLS 从来不数它：两边口径不一，模型会按更严的那句行事。 */
    private val legacyScanCounter =
        "Count Them: three reconnaissance calls into one turn (read_file, search_code, " +
            "list_directory, glob_files - or the same thing through `run_command`: grep, rg, find, " +
            "git log/diff) without a single `dispatch_subagent` means the next " +
            "action is one `explorer` dispatch, not a fourth read - the harness refuses the " +
            "fourth scan of that kind, shell included. If the scope is unclear, do not read to find out: cut " +
            "one directory or module, write that boundary into `task`, and let the report " +
            "tell you what else to look at."

    /** 默认值必须说清「读已定位的文件不算侦察」，否则单文件问题也会被推去派 explorer。 */
    @Test
    fun `default rules no longer count reading as reconnaissance`() {
        val rules = LlmSettings.State().promptCodingAndToolRules

        assertFalse(rules.contains("(read_file, search_code"))
        assertTrue(rules.contains("Reading a file you have already located is not"))
        assertTrue(rules.contains("`search_code`, `list_directory`, `glob_files`, `find_symbol`, `git_info`"))
    }

    /** 已经存过的旧句要整段换掉，而不是在旁边再补一句相反的。 */
    @Test
    fun `upgrades the scan counter that counted reads`() {
        val state = LlmSettings.State().apply {
            promptCodingAndToolRules = promptCodingAndToolRules.replace(
                "Count Them: three reconnaissance calls into one turn (`search_code`, `list_directory`, " +
                    "`glob_files`, `find_symbol`, `git_info` - or the same thing through `run_command`: grep, rg, " +
                    "find, ls, git log/diff) before you have dispatched an `explorer` means the next " +
                    "action is one dispatch, not a fourth scan - the harness refuses the " +
                    "fourth of that kind, shell included. Reading a file you have already located is not " +
                    "reconnaissance and does not spend that budget: read it, answer, and stop. If the scope is " +
                    "unclear, do not scan to find out: cut " +
                    "one directory or module, write that boundary into `task`, and let the report " +
                    "tell you what else to look at.",
                legacyScanCounter,
            )
        }
        assertTrue(state.promptCodingAndToolRules.contains("(read_file, search_code"))

        state.migrateLegacy()

        val rules = state.promptCodingAndToolRules
        assertFalse(rules.contains("(read_file, search_code"))
        assertEquals(1, Regex("Count Them").findAll(rules).count())
    }

    /** 单点豁免（框架判窄时不给工具）也要补进旧配置，而且只能有一份。 */
    @Test
    fun `adds the single point exemption once`() {
        val state = LlmSettings.State().apply {
            promptCodingAndToolRules = promptCodingAndToolRules.replace(
                "The other direction matters just as much: a single-point question - one class, one method, " +
                    "one file the user already pointed at, no cross-file change - is answered in this " +
                    "conversation, not delegated. That call is made for you: on a narrow turn the harness " +
                    "simply does not put `dispatch_subagent` in your tool list, so read the file and answer " +
                    "instead of sweeping the module to justify a dispatch that is not available.",
                "",
            )
        }
        assertFalse(state.promptCodingAndToolRules.contains("single-point question"))

        state.migrateLegacy()
        state.migrateLegacy()

        assertEquals(1, Regex("single-point question").findAll(state.promptCodingAndToolRules).count())
    }

    // -----------------------------------------------------------------------
    // turn_context 描述与实现对齐：折叠策略 + 诊断字段
    // -----------------------------------------------------------------------

    private val staleRetention =
        "When the context exceeds the budget, the oldest whole turns are folded away and a short omission " +
            "note is inserted right after the system prompt."

    private val currentRetention =
        "Once one request's measured usage passes 90% of the window, the earlier whole turns are compacted " +
            "into a single `<conversation_summary>` System block placed right after the static prompt, and the " +
            "two most recent turns stay verbatim (one when that is all there is) - this compaction is the only " +
            "rewrite of the history. There is no separate omission note, and the new summary replaces the " +
            "previous one instead of stacking."

    private val diagnosticFields =
        "`Diagnostics Caveat` (a note that unresolvable-symbol errors are often a stale IDE project model " +
            "rather than broken code; only when such diagnostics exist), `First Step Strategy` (what to do " +
            "first about them - check the module classpath with `project_dependencies`; only when such " +
            "diagnostics exist), "

    /** 默认值必须写实现真实的折叠策略：旧句（丢最早整轮 + 省略说明）已不成立。 */
    @Test
    fun `default context rules describe the summarizer`() {
        val rules = LlmSettings.State().promptContextAndTokenDiscipline

        assertTrue(rules.contains("passes 90% of the window"))
        assertTrue(rules.contains("<conversation_summary>"))
        assertFalse(rules.contains(staleRetention))
        // 诊断字段清单：两个只在「无法解析符号」时出现的字段不能漏。
        assertTrue(rules.contains("`Diagnostics Caveat`"))
        assertTrue(rules.contains("`First Step Strategy`"))
    }

    /** 已经保存过的旧描述要换成新描述，否则手头配置会一直按旧机制理解上下文。 */
    @Test
    fun `upgrades the stale retention description`() {
        val state = LlmSettings.State().apply {
            promptContextAndTokenDiscipline =
                promptContextAndTokenDiscipline.replace(currentRetention, staleRetention)
        }
        assertTrue(state.promptContextAndTokenDiscipline.contains(staleRetention))

        state.migrateLegacy()

        assertTrue(state.promptContextAndTokenDiscipline.contains("passes 90% of the window"))
        assertFalse(state.promptContextAndTokenDiscipline.contains("a short omission note is inserted"))
    }

    /** 旧字段清单里没有诊断两项：按锚点插入一次，重复跑迁移不会堆两份。 */
    @Test
    fun `adds the diagnostics fields to an older field list`() {
        val state = LlmSettings.State().apply {
            promptContextAndTokenDiscipline =
                promptContextAndTokenDiscipline.replace(diagnosticFields, "")
        }
        assertFalse(state.promptContextAndTokenDiscipline.contains("Diagnostics Caveat"))

        state.migrateLegacy()
        state.migrateLegacy()

        val rules = state.promptContextAndTokenDiscipline
        assertTrue(rules.contains(diagnosticFields))
        assertEquals(1, Regex("Diagnostics Caveat").findAll(rules).count())
        // 新字段插在诊断与 Selected Code 之间，顺序不能乱到清单末尾。
        assertTrue(rules.indexOf("First Step Strategy") < rules.indexOf("Selected Code"))
    }

    /** 最老一代（旧折叠策略 + 无诊断字段）要一次升到位，不能只升一半。 */
    @Test
    fun `upgrades the oldest turn context section all the way`() {
        val state = LlmSettings.State().apply {
            promptContextAndTokenDiscipline = promptContextAndTokenDiscipline
                .replace(currentRetention, staleRetention)
                .replace(diagnosticFields, "")
        }

        state.migrateLegacy()

        val rules = state.promptContextAndTokenDiscipline
        assertFalse(rules.contains(staleRetention))
        assertTrue(rules.contains("passes 90% of the window"))
        assertTrue(rules.contains(diagnosticFields))
    }

    /** 用户自己写的 turn_context 说明一字不动：锚点不在就不升级。 */
    @Test
    fun `hand written turn context notes are left untouched`() {
        val custom = "- **Retention Policy**: 我们自己只保留 6 轮，不用摘要，也别插省略说明。"
        val state = LlmSettings.State().apply { promptContextAndTokenDiscipline = custom }

        state.migrateLegacy()

        assertEquals(custom, state.promptContextAndTokenDiscipline)
    }
}
