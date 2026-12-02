package com.example.ide.context

import com.example.core.message.Message
import com.example.ide.settings.LlmSettings
import com.intellij.openapi.project.Project

/**
 * 组装静态系统提示词（请求里的第一条 `SystemMessage`）。
 *
 * ## 拼装顺序
 *
 * 各段按 [sections] 的固定顺序拼接，每段用同名 XML 标签包裹，段间空行分隔；
 * 某段 trim 后为空则整段跳过，不输出空标签。**顺序不可调换**：
 * 调换会让整段 system 前缀失效一次，也改变了模型读到的指令优先级。
 *
 * | # | 标签 | 来源 | 内容职责 |
 * |---|---|---|---|
 * | 1 | `<role>` | `promptRole` | 身份与总体定位 |
 * | 2 | `<communication_rules>` | `promptCommunicationRules` | 语气、语言、澄清方式 |
 * | 3 | `<coding_and_tool_rules>` | `promptCodingAndToolRules` | 工具使用与改码纪律 |
 * | 4 | `<mode_policy>` | `promptModePolicy` | Craft / Ask 两种模式的差异 |
 * | 5 | `<safety_and_boundaries>` | `promptSafetyAndBoundaries` | 禁止事项与边界 |
 * | 6 | `<context_and_token_discipline>` | `promptContextAndTokenDiscipline` | 上下文与 token 节约要求 |
 * | 7 | `<output_format>` | `promptOutputFormat` | 回复结构（Markdown 等） |
 * | 8 | `<citation_format>` | 常量 [CITATION_FORMAT] | 引用代码位置的格式硬约束，不进设置 |
 * | 9 | `<project_custom_rules>` | `promptCustomRulesFile` → 文件正文（[ProjectCustomRules]） | 项目自定义文档，上限 6000 字符 |
 *
 * 第 1–7 段的正文存在设置里；第 8 段是代码里的常量（格式如果可被用户改坏，
 * 所有引用就会重新变得不可读，所以不给开关）；第 9 段设置只存**路径**，正文每轮从文件读，
 * 让文档跟着工程与 git 走。占位符在每段 trim 之后替换：`{{cwd}}`（项目根目录）、
 * `{{os}}`、`{{shell}}`；无 project 时保留 `{{cwd}}` 原文，避免拼出空路径。
 *
 * ## 不在本对象里的部分
 *
 * - `<project_rules>`（AGENTS.md / CLAUDE.md / .cursorrules / copilot-instructions.md）：
 *   由 [ConversationContextBuilder.assemble] 追加在上表之后，因为它依赖 project，
 *   自动发现顺序与 4000 字符上限由 [ProjectRules] 决定；
 * - 会话摘要（`<conversation_summary>`）、用户消息里的 `<turn_context>`、
 *   以及本轮请求末尾的收尾提示（hint）都不是静态提示词，分别由
 *   `HistorySummarizer` / `TurnContextBuilder` / `ReActAgent` 负责。
 *
 * ## 缓存策略
 *
 * - 单条缓存，只保留最近一次结果；key = 各段原文以 `\u0000` 连接 + `\u0001` + cwd，
 *   所以切换项目、改任意一段设置、换掉自定义文档或它的正文都会重建；
 * - 读写都在 `cacheLock` 内，可在 EDT 与后台线程并发调用；
 * - 命中时返回同一份内容：调用方依赖这一点保证逐轮请求的 system 前缀逐字节一致，
 *   LLM 侧的前缀缓存才能命中。**不要在这里引入随轮次/时间变化的内容**
 *   （时间、当前文件、git 状态等，那些属于 `TurnContextBuilder`）；
 * - 失效点：提示词设置页保存 / 恢复默认 / 重置（[com.example.ide.settings.PromptConfigurable]），
 *   以及项目打开时的 [com.example.ide.startup.SystemPromptCacheWarmer]（先 invalidate 再预热）。
 *
 * ## 维护提示
 *
 * - 新增可编辑段：同时改 [sections]、`LlmSettings.State` 的字段与 `PromptConfigurable` 的编辑框，
 *   并追加到**末尾**（插到中间会改变 `mode_policy` / `output_format` / `project_custom_rules`
 *   的相对位置）；段名即标签名，不要带 `<` `>`；
 * - 新增常量段（如 [CITATION_FORMAT]）：只加在 [sections] 里，不要动设置页与持久化字段，
 *   否则等于给硬约束开了一个能被改坏的口子；
 * - 保持纯函数：输入相同则输出逐字节相同，否则本对象缓存与模型侧前缀缓存会同时失效；
 * - 静态前缀越长，留给历史与工具结果的预算越少，加段前先确认确有必要。
 */
object SystemPromptBuilder {

    // 顺序即拼装顺序，与类注释里的表格一一对应；改顺序或插入新段都会让整段前缀失效一次。
    private val sections: List<Pair<String, (LlmSettings.State) -> String>> = listOf(
        "role" to { it.promptRole },
        "communication_rules" to { it.promptCommunicationRules },
        "coding_and_tool_rules" to { it.promptCodingAndToolRules },
        "mode_policy" to { it.promptModePolicy },
        "safety_and_boundaries" to { it.promptSafetyAndBoundaries },
        "context_and_token_discipline" to { it.promptContextAndTokenDiscipline },
        "output_format" to { it.promptOutputFormat },
        // 紧跟在 output_format 之后：同属回复排版，读到这里时模型还带着上一段的行文要求。
        "citation_format" to { CITATION_FORMAT },
    )

    /**
     * 引用代码位置的格式规约（第 8 段，硬编码）。
     *
     * 模型自己会把行号写成 `符号名(:行号)`：符号名来自中文正文语境、冒号来自代码定位语境，
     * 两种排版混在同一小段里，产出的引用既不是路径也读不通。
     * 工具输出统一是 `路径:行号`（见 `FindReferencesTool`、`ToolText` 的行号前缀），
     * 所以这里把它固化成明确约束，并给一正一反两个样例供模型对齐。
     *
     * 放进常量而不是设置项：这是排版硬规范，被改坏一次，整篇引用就会重新变成不可读的碎片。
     */
    private const val CITATION_FORMAT = """引用代码位置时统一写成 `路径:行号`：路径从项目根目录开始，用半角冒号，冒号前后不加空格，不加括号，也不写成「第 N 行」。
    - 正例：`ide/src/main/kotlin/com/example/ide/chat/ChatComposePanel.kt:1916`
    - 反例：`ChatScreen（:1916）`——符号名后面跟着括号里的行号，既不是路径，也把全角括号和半角冒号混在一起。
    只在本次真的读过该位置时才写行号，没读过就不要写。"""

    /** 自定义文档的段名：正文不来自设置，而是在 [build] 里现读一次，拼在其余各段之后。 */
    private const val CUSTOM_RULES_TAG = "project_custom_rules"

    /**
     * 子代理能拿的段：与角色无关、与工具无关的那几段。
     *
     * 不能整份抄给子代理：`role` 会让它以为自己是编排器；`coding_and_tool_rules` 与
     * `mode_policy` 里写的是派发、计划、todo 这些子代理根本没有的工具有关的指令
     * （工具表被 `SubAgentContext.toolsFor` 裁过）；`output_format` 与每类子代理自己的
     * 报告结构冲突。剩下的四段 + 项目文档 + `<project_rules>` 才是它真能用的规矩。
     */
    private val sharedTags = setOf(
        "communication_rules",
        "safety_and_boundaries",
        "context_and_token_discipline",
        "citation_format",
    )

    private val cacheLock = Any()
    private var cacheKey: String? = null
    private var cacheValue: String? = null

    fun build(
        settings: LlmSettings.State = LlmSettings.getInstance().settings,
        project: Project? = null,
    ): String {
        val cwd = project?.basePath
        // 只读一次：缓存键和正文用同一份，避免同一轮里把文件 stat 两遍。
        val customRules = ProjectCustomRules.load(settings.promptCustomRulesFile).orEmpty()
        val key = buildKey(settings, cwd, customRules)
        synchronized(cacheLock) {
            val cached = cacheValue
            if (cached != null && cacheKey == key) return cached
        }
        val value = render(settings, cwd, customRules)
        synchronized(cacheLock) {
            cacheKey = key
            cacheValue = value
        }
        return value
    }

    /** 包装成单条 SystemMessage；所有段落都为空时返回 null。 */
    fun buildMessage(
        settings: LlmSettings.State = LlmSettings.getInstance().settings,
        project: Project? = null,
    ): Message? = build(settings, project).takeIf { it.isNotBlank() }?.let { Message.system(it) }

    /**
     * 子代理的共享段（不含角色专属内容）。
     *
     * 子代理看不到主对话的 system：用户在设置里写的语气要求、项目自定义文档、
     * AGENTS.md 里的命令约定，不从这里补就只能靠任务描述复述，漏一句就猜一次。
     *
     * 与 [build] 的区别只有两处：只取 [sharedTags] 那几段；不进单条缓存——
     * 它只在子代理开工时算一次，读两个小文件比维护第二份缓存（还要记得一起失效）便宜，
     * 也避免出现「设置改了、子代理还在用旧规矩」。
     */
    fun buildSharedRules(
        project: Project? = null,
        settings: LlmSettings.State = LlmSettings.getInstance().settings,
    ): String {
        val sectionsWithRules = sections.filter { it.first in sharedTags } +
            (CUSTOM_RULES_TAG to { _: LlmSettings.State ->
                ProjectCustomRules.load(settings.promptCustomRulesFile).orEmpty()
            })
        val rendered = sectionsWithRules.mapNotNull { (tag, read) ->
            val text = substitute(read(settings).trim(), project?.basePath)
            if (text.isEmpty()) null else "<$tag>\n$text\n</$tag>"
        }.joinToString("\n\n")
        // 项目规则和主对话一样放在最后：它是项目自己的约定，优先级高于通用规矩。
        val rules = ProjectRules.load(project)?.takeIf { it.isNotBlank() } ?: return rendered
        val block = "<project_rules>\n$rules\n</project_rules>"
        return if (rendered.isEmpty()) block else "$rendered\n\n$block"
    }

    /**
     * 丢弃缓存。设置页保存 / 恢复默认 / 应用之后必须调用，
     * 否则下一轮请求仍会命中旧内容。
     */
    fun invalidate() {
        synchronized(cacheLock) {
            cacheKey = null
            cacheValue = null
        }
    }

    private fun buildKey(settings: LlmSettings.State, cwd: String?, customRules: String): String {
        val content = sections.joinToString("\u0000") { (_, read) -> read(settings) }
        return content + "\u0001" + customRules + "\u0001" + cwd.orEmpty()
    }

    private fun render(settings: LlmSettings.State, cwd: String?, customRules: String): String {
        // 自定义文档作为最后一段参与同样的包裹/占位符/空段跳过逻辑。
        val all = sections + (CUSTOM_RULES_TAG to { _: LlmSettings.State -> customRules })
        return all.mapNotNull { (tag, read) ->
            val text = substitute(read(settings).trim(), cwd)
            if (text.isEmpty()) null else "<$tag>\n$text\n</$tag>"
        }.joinToString("\n\n")
    }

    private fun substitute(text: String, cwd: String?): String {
        if (text.isEmpty()) return text
        var result = text
            .replace("{{os}}", EnvironmentInfo.os())
            .replace("{{shell}}", EnvironmentInfo.shell())
        if (!cwd.isNullOrBlank()) result = result.replace("{{cwd}}", cwd)
        return result
    }
}
