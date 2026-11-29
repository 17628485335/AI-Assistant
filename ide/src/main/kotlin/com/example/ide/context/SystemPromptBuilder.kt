package com.example.ide.context

import com.example.core.message.Message
import com.example.ide.settings.LlmSettings
import com.intellij.openapi.project.Project

/**
 * 组装静态系统提示词。
 *
 * 规则：
 * - 顺序固定：role → communication_rules → coding_and_tool_rules → mode_policy →
 *   safety_and_boundaries → context_and_token_discipline → output_format；
 * - 每段用同名 XML 标签包裹（如 `<role>…</role>`），段与段之间空行分隔；
 * - 空段整段跳过，不输出空标签；
 * - 支持的占位符：`{{cwd}}`（项目根目录）、`{{os}}`、`{{shell}}`，在拼接时替换为真实值；
 *   无 project 时保留 `{{cwd}}` 原文，避免拼出空路径；
 * - 内容全部来自设置，不含任何随轮次变化的信息，因此同一次会话里前缀恒定，
 *   可被模型的前缀缓存复用（动态现场信息由 TurnContextBuilder 提供）。
 *
 * 结果按「七段原文 + cwd」缓存：命中时直接返回上次拼好的字符串，避免每轮请求重复
 * 拼接与占位符替换。设置页保存 / 应用后调用 [invalidate]，下一轮请求会用新内容重建。
 */
object SystemPromptBuilder {

    private val sections: List<Pair<String, (LlmSettings.State) -> String>> = listOf(
        "role" to { it.promptRole },
        "communication_rules" to { it.promptCommunicationRules },
        "coding_and_tool_rules" to { it.promptCodingAndToolRules },
        "mode_policy" to { it.promptModePolicy },
        "safety_and_boundaries" to { it.promptSafetyAndBoundaries },
        "context_and_token_discipline" to { it.promptContextAndTokenDiscipline },
        "output_format" to { it.promptOutputFormat },
    )

    private val cacheLock = Any()
    private var cacheKey: String? = null
    private var cacheValue: String? = null

    fun build(
        settings: LlmSettings.State = LlmSettings.getInstance().settings,
        project: Project? = null,
    ): String {
        val cwd = project?.basePath
        val key = buildKey(settings, cwd)
        synchronized(cacheLock) {
            val cached = cacheValue
            if (cached != null && cacheKey == key) return cached
        }
        val value = render(settings, cwd)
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
     * 丢弃缓存。设置页保存 / 恢复默认 / 应用之后必须调用，
     * 否则下一轮请求仍会命中旧内容。
     */
    fun invalidate() {
        synchronized(cacheLock) {
            cacheKey = null
            cacheValue = null
        }
    }

    private fun buildKey(settings: LlmSettings.State, cwd: String?): String {
        val content = sections.joinToString("\u0000") { (_, read) -> read(settings) }
        return content + "\u0001" + cwd.orEmpty()
    }

    private fun render(settings: LlmSettings.State, cwd: String?): String =
        sections.mapNotNull { (tag, read) ->
            val text = substitute(read(settings).trim(), cwd)
            if (text.isEmpty()) null else "<$tag>\n$text\n</$tag>"
        }.joinToString("\n\n")

    private fun substitute(text: String, cwd: String?): String {
        if (text.isEmpty()) return text
        var result = text
            .replace("{{os}}", EnvironmentInfo.os())
            .replace("{{shell}}", EnvironmentInfo.shell())
        if (!cwd.isNullOrBlank()) result = result.replace("{{cwd}}", cwd)
        return result
    }
}
