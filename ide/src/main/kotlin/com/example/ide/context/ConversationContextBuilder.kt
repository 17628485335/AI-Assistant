package com.example.ide.context

import com.example.core.context.ContextPolicy
import com.example.core.context.InputGuard
import com.example.core.message.Message
import com.example.core.message.Role
import com.example.ide.settings.LlmSettings
import com.intellij.openapi.project.Project

/**
 * 组装一次请求的完整上下文，输出可直接喂给 [com.example.core.agent.Agent] 的消息序列。
 *
 * 结构固定，顺序不可调换：
 * 1. `SystemMessage`：静态系统提示词（[SystemPromptBuilder]，七段 XML 标签，本次会话内恒定）
 * 2. 历史消息：沿用原始角色（HumanMessage / AiMessage / ToolMessage），保持 tool_calls 与结果的配对
 * 3. `HumanMessage`：本轮用户消息，**用户原文包在 `<user_input>` 里，`<turn_context>` 排在其下方**
 *
 * 为什么把快照并入用户消息而不是单独一条 System：
 * LLM 的前缀缓存按「请求前缀逐字节相同」命中，历史必须只追加、不重写。
 * 快照如果作为夹在历史与提问之间的独立消息，下一轮一旦被剥离，前缀就会在那一条处断开，
 * 缓存只能命中到上一条 AI 回复之前。并入用户消息后，每一轮写入的内容永远原样保留，
 * 前缀可以一路增长、逐轮命中。
 *
 * 体积控制交给 [com.example.core.context.ContextPolicy]：超预算时按整轮折叠，而不是逐条裁剪。
 */
object ConversationContextBuilder {

    /**
     * @param messages 完整消息序列：静态 system + 历史 + 本轮 user（含快照）。
     * @param systemMessage 静态系统提示词；七段全空时为 null。
     * @param userMessage 本轮用户消息（`<user_input>` + 其下方的 `<turn_context>`），写入历史的就是它。
     * @param turnContext 本轮快照原文，便于界面展示或调试。
     */
    data class Assembled(
        val messages: List<Message>,
        val systemMessage: Message?,
        val userMessage: Message,
        val turnContext: String,
    ) {
        /** 本轮 assistant / tool 消息在 AgentResult.messages 中的起始下标。 */
        val prefixSize: Int get() = messages.size
    }

    fun assemble(
        project: Project?,
        userInput: String,
        history: List<Message>,
        mode: String,
        mentionedFiles: List<String> = emptyList(),
        settings: LlmSettings.State = LlmSettings.getInstance().settings,
        /** 在 EDT 上采集好的编辑器快照；为空时在调用线程重新采集。 */
        editorSnapshot: TurnContextBuilder.EditorSnapshot? = null,
        /**
         * 本轮附加的一次性提示（见 [com.example.core.context.InputGuard]）；
         * 为空表示输入已足够明确，不加任何约束。
         */
        inputNote: String? = null,
    ): Assembled {
        val options = TurnContextBuilder.Options(
            mode = normalizeMode(mode),
            mentionedFiles = mentionedFiles,
        )
        // 项目规则（AGENTS.md / CLAUDE.md / .cursorrules）拼在静态提示词之后：
        // 内容稳定时 system 前缀逐轮一致，不影响缓存；改了规则才会断开一次。
        val systemMessage = SystemPromptBuilder.buildMessage(settings, project)?.let { base ->
            val rules = ProjectRules.load(project)
            if (rules.isNullOrBlank()) {
                base
            } else {
                Message.system((base.content ?: "") + "\n\n<project_rules>\n" + rules + "\n</project_rules>")
            }
        }
        val turnContext = TurnContextBuilder.render(
            project = project,
            options = options,
            editor = editorSnapshot ?: TurnContextBuilder.captureEditor(project, options),
            git = TurnContextBuilder.captureGit(project?.basePath),
        )
        val userMessage = Message.user(withTurnContext(turnContext, withInputNote(userInput, inputNote)))
        // 历史里默认不该有 SystemMessage（静态提示词每轮重建），出现时丢弃以免重复；
        // 唯一例外是 ContextPolicy 折叠历史时插入的省略说明，它是稳定前缀的一部分，必须保留。
        // 注意：历史中的用户消息自带其轮次的快照，也必须原样保留（前缀缓存依赖逐字节一致）。
        val conversationHistory = history.filter {
            it.role != Role.SYSTEM || it.content == ContextPolicy.OMITTED_NOTE
        }

        return Assembled(
            messages = listOfNotNull(systemMessage) + conversationHistory + userMessage,
            systemMessage = systemMessage,
            userMessage = userMessage,
            turnContext = turnContext,
        )
    }

    /**
     * 组装用户消息正文：**用户输入在上，`<turn_context>` 在下**。
     *
     * ```text
     * <user_input>
     * 用户原始提问
     * </user_input>
     *
     * <turn_context>
     * …
     * </turn_context>
     * ```
     *
     * 快照为空时只输出 `<user_input>` 块，保证消息结构稳定。
     */
    fun withTurnContext(turnContext: String, userInput: String): String {
        val inputBlock = "<user_input>\n$userInput\n</user_input>"
        return if (turnContext.isBlank()) inputBlock else "$inputBlock\n\n$turnContext"
    }

    /**
     * 把兜底提示挂到用户输入尾部（仍在 `<user_input>` 块内）。
     * 提示是对本轮提问的补充约束，跟在原文之后最自然，也便于 [stripInputNote] 定位。
     */
    fun withInputNote(userInput: String, inputNote: String?): String =
        if (inputNote.isNullOrBlank()) userInput else "$userInput\n\n$inputNote"

    /** 界面上只展示原始提问：取回 `<user_input>` 块内容，并去掉尾部的兜底提示。 */
    fun stripTurnContext(content: String): String {
        val open = "<user_input>"
        val close = "</user_input>"
        val start = content.indexOf(open)
        val end = content.indexOf(close)
        if (start >= 0 && end > start) {
            return stripInputNote(content.substring(start + open.length, end).trim())
        }
        // 兼容旧格式（turn_context 在前、原文在后）。
        val legacyClose = "</turn_context>"
        val legacyEnd = content.indexOf(legacyClose)
        val body = if (legacyEnd >= 0) content.substring(legacyEnd + legacyClose.length).trimStart() else content
        return stripInputNote(body)
    }

    /** 去掉提问尾部的兜底提示块；不存在时原样返回。 */
    fun stripInputNote(text: String): String {
        val open = text.indexOf(InputGuard.NOTE_OPEN)
        return if (open < 0) text else text.substring(0, open).trimEnd()
    }

    /**
     * 从历史用户消息里取回当轮的 `<turn_context>` 原文，供界面「本轮上下文」展开查看。
     * 只从 `<user_input>` 块之后开始查找，避免用户原文里出现的同名标签造成误判。
     */
    fun extractTurnContext(content: String): String {
        val userClose = content.indexOf("</user_input>")
        val from = if (userClose >= 0) userClose else 0
        val open = content.indexOf("<turn_context>", from)
        if (open < 0) return ""
        val close = content.indexOf("</turn_context>", open)
        return if (close > open) content.substring(open, close + "</turn_context>".length) else ""
    }

    /** 界面的 Craft / Chat 映射为静态提示词 mode_policy 里的 craft / ask。 */
    fun normalizeMode(mode: String): String =
        if (mode.equals("Chat", ignoreCase = true)) "ask" else "craft"
}
