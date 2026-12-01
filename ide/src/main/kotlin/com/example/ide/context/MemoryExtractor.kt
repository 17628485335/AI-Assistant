package com.example.ide.context

import com.example.core.llm.LlmClients
import com.example.core.llm.LlmConfig
import com.example.core.llm.LlmProtocol
import com.example.core.message.Message
import com.example.ide.settings.LlmSettings
import com.example.ide.settings.MemoryItem
import com.example.ide.settings.MemorySettings
import com.intellij.openapi.application.ApplicationManager
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 摘要之后的长期记忆提炼。
 *
 * 触发点选在「滑动窗口摘要刚刚发生」的时刻（[com.example.core.agent.AgentStreamEvent.HistorySummarized]）：
 * 那正是较早轮次永久离开上下文的一刻，能活到这一步的信息才值得跨会话保留。
 *
 * 三个刻意的取舍：
 * - **只用摘要正文做输入**，不重发被折叠的原文：摘要本身已被要求保留结论、关键文件与失败原因，
 *   条数与字符上限只有 20 条 / 4000 字符，输入规模要和产出规模相称；
 * - **独立的小请求**：不占用主对话的 token，也不改主对话历史，因此不破坏前缀缓存；
 * - **失败静默**：提炼是增益功能，任何异常都不能影响当轮回答，写入走 [MemorySettings.upsert] 去重合并。
 */
object MemoryExtractor {

    /** 单次最多沉淀几条：摘要通常只够支撑 1~2 条，多出来的多是复述。 */
    private const val MAX_ITEMS_PER_RUN = 3

    /** 输入上限：摘要正常不超过 800 字，超长说明格式异常，截断即可。 */
    private const val MAX_INPUT_CHARS = 4_000

    private const val MAX_TITLE_CHARS = 24
    private const val MAX_CONTENT_CHARS = 120
    private const val MAX_KEYWORDS = 4

    /** 旁路请求必须封顶输出，避免偶发长输出把成本放大。 */
    private const val MAX_TOKENS = 400

    /** 模型认为本轮没有可长期保留的内容时输出的标记。 */
    private const val EMPTY_MARK = "无"

    private const val SUMMARY_OPEN = "<conversation_summary>"
    private const val SUMMARY_CLOSE = "</conversation_summary>"

    /** 同一时刻只跑一份：摘要本身很少触发，并发提炼只会互相覆盖同一批标题。 */
    private val running = AtomicBoolean(false)

    private val SYSTEM_PROMPT = """
        You maintain a project's long-term memory. Read the conversation summary and output 0-3 memory entries.
        Output format: one entry per line, `title|keywords|content`, no bullets, no numbering, no extra text.
        - title: <= 20 chars, names the topic; reuse the same title for the same topic.
        - keywords: space separated, at most 4, used for retrieval.
        - content: <= 80 chars, the conclusion only - no process, no "the user asked".
        Keep: project conventions and architecture decisions, durable user preferences, pitfalls with their causes, stable environment facts (commands, path rules).
        Drop: one-off task progress, temporary files, unverified guesses, greetings.
        If nothing is worth keeping, output exactly: $EMPTY_MARK
    """.trimIndent()

    /**
     * 摘要之后调用；自己不阻塞调用线程，条件不满足时直接跳过。
     *
     * @param projectBasePath 本轮所属项目，提炼出的记忆只注入这个项目。
     * @param summary 刚写入的摘要正文（[com.example.core.context.HistorySummarizer.Result.summary]）。
     */
    fun extractAsync(projectBasePath: String?, summary: String) {
        // 没有项目根路径就不提炼：写下去只能落到「全局」，会把一个项目的结论带给所有项目。
        if (projectBasePath.isNullOrBlank()) return
        val store = MemorySettings.getInstance()
        if (!store.enabled() || !store.autoExtract()) return
        if (summary.isBlank()) return
        val profile = LlmSettings.getInstance().settings.getActiveModel()
        if (profile.apiKey.isBlank()) return
        if (!running.compareAndSet(false, true)) return
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                extract(projectBasePath, summary, profile)
            } catch (_: Exception) {
                // 提炼失败不影响对话：下摘要还会再试。
            } finally {
                running.set(false)
            }
        }
    }

    /**
     * 同步提炼并写入，返回写入（或合并）的条数。
     *
     * 独立成可调用函数，便于单测与手动触发；[extractAsync] 只负责线程与开关。
     */
    fun extract(projectBasePath: String?, summary: String, profile: LlmSettings.ModelProfile): Int {
        val client = LlmClients.create(
            LlmConfig(
                baseUrl = profile.baseUrl,
                apiKey = profile.apiKey,
                model = profile.name,
                temperature = EXTRACT_TEMPERATURE,
                maxTokens = MAX_TOKENS,
                protocol = LlmProtocol.fromId(profile.protocol),
            ),
        )
        val reply = client.chat(
            listOf(
                Message.system(SYSTEM_PROMPT),
                Message.user("$SUMMARY_OPEN\n${summary.take(MAX_INPUT_CHARS)}\n$SUMMARY_CLOSE"),
            ),
        ).content.orEmpty()
        val drafts = parse(reply)
        if (drafts.isEmpty()) return 0
        val store = MemorySettings.getInstance()
        // 请求在飞的过程中用户可能关掉了开关或关了总开关：写入前再确认一次。
        if (!store.enabled() || !store.autoExtract()) return 0
        val now = System.currentTimeMillis()
        // 一次锁内写完：中途被设置页读到的是「全有或全无」，不会看到半批结果。
        return store.upsertAll(
            drafts.map { draft ->
                MemoryItem(
                    id = MemorySettings.newId(),
                    title = draft.title,
                    content = draft.content,
                    keywords = draft.keywords,
                    projectBasePath = projectBasePath.orEmpty(),
                    updatedAt = now,
                )
            },
        )
    }

    /** 解析模型输出：容忍项目符号、编号与中英文竖线，其余行直接丢弃。 */
    fun parse(reply: String): List<Draft> {
        val drafts = mutableListOf<Draft>()
        for (raw in reply.lines()) {
            if (drafts.size >= MAX_ITEMS_PER_RUN) break
            val line = raw.trim().removePrefix("- ").removePrefix("* ")
                .replace(LEADING_NUMBER, "")
                .trim()
            if (line.isEmpty() || line == EMPTY_MARK) continue
            val parts = line.split(FIELD_SEPARATOR).map { it.trim() }
            if (parts.size < 3) continue
            // 模型有时会把格式说明的表头原样回显：那不是一条记忆。
            if (parts[0] in HEADER_TITLES || parts[1] in HEADER_KEYWORDS) continue
            val title = parts[0].take(MAX_TITLE_CHARS)
            // 纯标点的标题归一化后会变成空串，会与所有同类条目碰撞，直接丢弃。
            if (MemorySettings.normalizeTitle(title).isEmpty()) continue
            val keywords = parts[1].split(KEYWORD_SEPARATOR)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(MAX_KEYWORDS)
            val content = parts.drop(2).joinToString("|").trim().take(MAX_CONTENT_CHARS)
            if (title.isEmpty() || content.isEmpty()) continue
            drafts += Draft(title, keywords, content)
        }
        return drafts
    }

    /** 一条待写入的记忆（还没分配 id 与时间戳）。 */
    data class Draft(val title: String, val keywords: List<String>, val content: String)

    private const val EXTRACT_TEMPERATURE = 0.2

    /** 表头回显的常见写法；不含内容字段，命中即跳过。 */
    private val HEADER_TITLES = setOf("标题", "title")
    private val HEADER_KEYWORDS = setOf("关键词", "keywords", "keyword")

    private val FIELD_SEPARATOR = Regex("[|｜]")
    private val KEYWORD_SEPARATOR = Regex("[\\s,，、;；]+")
    private val LEADING_NUMBER = Regex("^\\d+[.、)]\\s*")
}
