@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.example.ide.chat

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.example.core.llm.LlmClients
import com.example.core.llm.LlmConfig
import com.example.core.llm.LlmUsage
import com.example.core.llm.LlmProtocol
import com.example.core.message.Message
import com.example.core.tool.ToolSpec
import com.example.core.session.ChatSessionStore
import com.example.core.context.TokenCounter
import com.example.ide.settings.LlmSettings
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ApplicationManager.getApplication
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.ui.Messages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import org.jetbrains.jewel.intui.markdown.bridge.create
import org.jetbrains.jewel.intui.markdown.bridge.styling.create

/**
 * 润色输入框里的提示词。
 *
 * 用当前模型做一次独立的、非流式请求：把草稿改写成更清晰、具体、可执行的提示词，
 * 结果直接回填输入框，用户可以在发送前继续修改。请求期间 [polishing] 为 true，
 * 按钮会显示转圈并禁止重复点击。
 */
internal fun ChatModel.polishPrompt() {
    if (polishing) return
    // 只拦当前会话：别的标签页正在生成不影响这里润色草稿，
    // 否则开着一个长任务就永远没法改下一句。
    if (activeSession.generating) {
        notify("当前会话正在生成回复，请稍后再润色")
        return
    }
    val draft = inputText.trim()
    // 图片块不进润色请求：它是占位而不是文字，模型改写它只会把块拆坏。
    val draftText = textWithoutImageChips(draft)
    if (draftText.isEmpty()) {
        notify("请先输入要润色的提示词")
        return
    }
    val settings = LlmSettings.getInstance().settings
    val profile = settings.getActiveModel()
    if (profile.apiKey.isBlank()) {
        notify("请先在设置中配置模型 API Key")
        return
    }

    polishing = true
    ProgressManager.getInstance().run(object : Task.Backgroundable(project, "润色提示词", true) {
        override fun run(indicator: ProgressIndicator) {
            try {
                val client = LlmClients.create(
                    LlmConfig(
                        baseUrl = profile.baseUrl,
                        apiKey = profile.apiKey,
                        model = profile.name,
                        temperature = POLISH_TEMPERATURE,
                        protocol = LlmProtocol.fromId(profile.protocol),
                    ),
                )
                val response = client.chat(
                    listOf(Message.system(POLISH_SYSTEM_PROMPT), Message.user(draftText)),
                )
                val polished = cleanPolishedText(response.content)
                uiLater {
                    polishing = false
                    when {
                        polished.isBlank() -> notify("润色失败：模型没有返回内容")
                        // 润色期间用户又改了草稿，就不覆盖，避免丢失正在编辑的内容。
                        inputText.trim() != draft -> notify("输入已修改，本次润色结果已丢弃")
                        // 润色只改文字：草稿里的图片块要跟着回到新文本里，否则图片会被悄悄丢掉。
                        else -> {
                            val text = appendImageChips(polished)
                            input = TextFieldValue(text, TextRange(text.length))
                        }
                    }
                }
            } catch (e: Exception) {
                val canceled = e is com.intellij.openapi.progress.ProcessCanceledException ||
                    e is CancellationException
                uiLater {
                    polishing = false
                    if (!canceled) notify("润色失败：${e.message ?: e.javaClass.simpleName}")
                }
            }
        }

        override fun onCancel() {
            polishing = false
        }
    })
}

/**
 * 记一次模型调用的用量，一行一次。
 *
 * 只在这里看得出「这一次」命中多少：最终回答上的明细是整轮累加，而轮次被取消时连累加值都不会落盘。
 *
 * 带会话短 id：多个标签页可以同时跑，只靠 `round` 归不到会话。
 * 网关没给 usage 时追加 `usage=none`：Anthropic 客户端的 usage 总是构造出来（缺字段为 0），
 * 不标一下的话 `prompt=0` 会被当成「这次请求零 token」。
 *
 * @param startedAtNanos 本次调用发出的时刻（[System.nanoTime]）；0 表示没收到开始事件。
 */
internal fun ChatModel.logCallUsage(sessionId: String, usage: LlmUsage?, round: Int, startedAtNanos: Long) {
    // 量耗时用单调时钟：墙钟会被校时拉一下，算出负数或跳变。
    val elapsedMs = if (startedAtNanos > 0) (System.nanoTime() - startedAtNanos) / 1_000_000 else -1L
    val unknown = usage == null || usage.promptTokens <= 0
    REQUEST_LOG.info(
        "llm call: session=${sessionId.take(8)} round=$round prompt=${usage?.promptTokens ?: 0} " +
            "cached=${usage?.cachedTokens ?: 0} miss=${usage?.resolvedCacheMissTokens ?: 0} " +
            "write=${usage?.cacheWriteTokens ?: 0} completion=${usage?.completionTokens ?: 0} " +
            "reasoning=${usage?.reasoningTokens ?: 0} ms=$elapsedMs" +
            (if (unknown) " usage=none" else ""),
    )
}

/**
 * 轮末预测用户下一句可能输入什么。
 *
 * 这是旁路请求：不写 session.messages、不写 usageBySession、不碰 agent 的切点，
 * 唯一目的是在缓存最热的时候（主请求刚结束）多打一次前缀，把候选留给输入框。
 *
 * 请求的 messages 直接以主请求那一份（[mainMessages]，同一个 List 对象）为底，
 * 尾部只追加本轮新增的工具/助手消息和一条常量指令：前面的字节一个都不重建，
 * 所以前缀与主请求必然一致，服务端缓存首次就能命中。
 */
internal fun ChatModel.requestSuggestions(
    session: UiSession,
    profile: LlmSettings.ModelProfile,
    tools: List<ToolSpec>,
    mainMessages: List<Message>,
    userMessage: Message,
) {
    // 临时关掉：开发期排查主请求的缓存命中时，少一条每轮必发的旁路请求。
    if (!SUGGESTIONS_ENABLED) return
    // 用户已经在写自己的下一句了，再猜一遍既无用也打扰。
    if (inputText.isNotBlank()) return
    // 队列里还有下一条：用户已经决定了下一句是什么，不必猜。
    if (session.queue.isNotEmpty()) return
    // 已经切到别的会话：这次结果注定会被丢弃，不必为没人看的对话付钱。
    if (session.id != activeSession.id) return
    val generation = ++suggestionGeneration
    // 本轮新增：主请求发出时它们还不存在，预测必须看到，否则是在半个对话上猜「下一句」。
    // 本轮起点按对象身份定位，不用下标：摘要/系统消息的过滤会让下标漂移，
    // 而这里要的恰好是「本轮 user 之后恰好追加了什么」。
    val roundStart = session.messages.indexOfFirst { it === userMessage }
    val tail = if (roundStart >= 0) session.messages.drop(roundStart + 1) else emptyList()
    ApplicationManager.getApplication().executeOnPooledThread {
        val messages = mainMessages + tail + Message.system(SUGGEST_SYSTEM_PROMPT)
        PREDICT_LOG.info(
            "predict request: main=${mainMessages.size} msgs, tail=${tail.size} msgs, " +
                "tokens=${TokenCounter.estimate(messages, profile.name)}, " +
                "tools=${TokenCounter.estimateTools(tools, profile.name)}",
        )
        val response = runCatching {
            LlmClients.create(
                LlmConfig(
                    baseUrl = profile.baseUrl,
                    apiKey = profile.apiKey,
                    model = profile.name,
                    temperature = SUGGEST_TEMPERATURE,
                    timeoutSeconds = SUGGEST_TIMEOUT_SECONDS,
                    maxTokens = SUGGEST_MAX_TOKENS,
                    protocol = LlmProtocol.fromId(profile.protocol),
                ),
            ).chat(messages, tools)
        }.getOrNull()
        val candidates = parseSuggestions(response?.content.orEmpty())
        // 候选原文只在这里可见：准确率的事后评估全靠这一行，网关不返回 usage 时也要打。
        PREDICT_LOG.info("predict candidates: $candidates")
        response?.usage?.let { usage ->
            // 缓存命中率只看这两行：cached 接近 prompt 就说明前缀真的吃到了。
            PREDICT_LOG.info(
                "predict result: prompt=${usage.promptTokens} cached=${usage.cachedTokens} " +
                    "completion=${usage.completionTokens} candidates=${candidates.size}",
            )
        }
        uiLater {
            if (generation != suggestionGeneration) return@uiLater
            if (session.id != activeSession.id) return@uiLater
            if (inputText.isNotBlank()) return@uiLater
            suggestions = candidates
            suggestionSessionId = session.id
        }
    }
}

/**
 * 首次提问后为当前标签页自动生成标题（不超过 15 字）。
 *
 * 只针对「标题仍是默认值 + 本会话只有一条用户消息」的情况，并且每个会话只请求一次。
 * 请求走独立后台线程、不占用 [UiSession.generating]；失败或缺 API Key 时静默保留默认标题，
 * 不影响正在进行的对话。结果回来时若标题已被改动（用户手动切换会话等），不再覆盖。
 */
internal fun ChatModel.generateSessionTitle(session: UiSession, firstUserText: String) {
    requestSessionTitle(session, firstUserText, manual = false)
}

// -----------------------------------------------------------------------
// 标签页标题：手动重命名 / 重新生成
// -----------------------------------------------------------------------

/** 双击标签页或右键菜单「重命名…」：弹输入框，确认后同时更新界面与持久化。 */
internal fun ChatModel.promptRenameSession(index: Int) {
    val session = sessions.getOrNull(index) ?: return
    val input = Messages.showInputDialog(
        project,
        "标签页名称（留空或取消则不修改）",
        "重命名标签页",
        Messages.getInformationIcon(),
        session.title,
        null,
    )?.trim().orEmpty()
    if (input.isEmpty()) return
    renameSessionTitle(session, input)
}

/** 右键菜单「重新生成标题」：拿本会话的第一条提问再请求一次模型。 */
internal fun ChatModel.regenerateSessionTitle(index: Int) {
    val session = sessions.getOrNull(index) ?: return
    val firstText = session.items.filterIsInstance<UiItem.User>().firstOrNull()?.text
    if (firstText.isNullOrBlank()) {
        notify("这个标签页还没有提问记录，先发一条消息再生成标题")
        return
    }
    requestSessionTitle(session, firstText, manual = true)
}

/** 标题写回：先更新界面（立即生效），再持久化；持久化失败时提示但不回滚界面。 */
internal fun ChatModel.renameSessionTitle(session: UiSession, title: String) {
    val newTitle = title.trim()
    if (newTitle.isEmpty() || newTitle == session.title) return
    session.title = newTitle
    runCatching { store.renameSession(session.id, newTitle) }
        .onFailure { notify("标题保存失败：${it.message ?: it.javaClass.simpleName}") }
}

/**
 * 请求模型生成标题。
 *
 * @param manual true = 用户主动触发（右键「重新生成标题」）：不做「必须是默认标题/首轮」的限制，
 *   失败时给出提示；false = 首轮自动触发：条件不满足或失败时静默返回。
 */
internal fun ChatModel.requestSessionTitle(session: UiSession, firstUserText: String, manual: Boolean) {
    if (!manual) {
        if (session.title != ChatSessionStore.DEFAULT_TITLE) return
        // 只在「第一条提问」时自动起名：回答也是一次发送，同样计入。
        if (session.items.count { it is UiItem.User } != 1) return
        if (!autoTitleRequested.add(session.id)) return
    }
    // 同一会话同一时间只允许一个标题请求，避免连点/自动与手动撞车。
    if (!titleRequestInFlight.add(session.id)) return
    val profile = LlmSettings.getInstance().settings.getActiveModel()
    if (profile.apiKey.isBlank()) {
        titleRequestInFlight.remove(session.id)
        if (manual) notify("请先在设置中配置模型 API Key")
        return
    }
    ApplicationManager.getApplication().executeOnPooledThread {
        val title = runCatching {
            val client = LlmClients.create(
                LlmConfig(
                    baseUrl = profile.baseUrl,
                    apiKey = profile.apiKey,
                    model = profile.name,
                    temperature = TITLE_TEMPERATURE,
                    protocol = LlmProtocol.fromId(profile.protocol),
                ),
            )
            cleanSessionTitle(
                client.chat(
                    listOf(
                        Message.system(TITLE_SYSTEM_PROMPT),
                        // 引用块是上一轮的原文：标题要概括的是用户问的什么，别把标签带进去。
                        Message.user(
                            splitQuotedAnswers(firstUserText).first.take(TITLE_INPUT_CHARS)
                                .ifBlank { firstUserText.take(TITLE_INPUT_CHARS) },
                        ),
                    ),
                ).content,
            )
        }.getOrNull()
        uiLater {
            titleRequestInFlight.remove(session.id)
            val target = sessions.firstOrNull { it.id == session.id }
            when {
                target == null -> Unit
                title.isNullOrBlank() ->
                    if (manual) notify("标题生成失败：模型没有返回可用内容")
                // 自动触发时，期间标题被改过（用户重命名）就放弃本次结果。
                !manual && target.title != ChatSessionStore.DEFAULT_TITLE -> Unit
                else -> renameSessionTitle(target, title)
            }
        }
    }
}
