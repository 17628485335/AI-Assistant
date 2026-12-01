package com.example.core.agent

import com.example.core.context.ContextPolicy
import com.example.core.context.HistorySummarizer
import com.example.core.context.TokenCounter
import com.example.core.llm.LlmClient
import com.example.core.llm.LlmResponse
import com.example.core.llm.LlmStreamEvent
import com.example.core.llm.LlmUsage
import com.example.core.message.AiMessage
import com.example.core.message.HumanMessage
import com.example.core.message.Message
import com.example.core.message.Role
import com.example.core.message.ToolCall
import com.example.core.tool.ToolRegistry
import com.example.core.tool.ToolResult
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

class ReActAgent(
    client: LlmClient,
    registry: ToolRegistry,
    contextBudget: ContextPolicy.Budget = ContextPolicy.Budget(maxTokens = 32_000),
    /** 硬上限：到这一步只允许再要一轮总结，之后无论模型是否还想调工具都结束。null = 不限。 */
    maxSteps: Int? = null,
    /** 软上限：到这一步先注入「请收敛」提示，不强制结束；应小于等于 [maxSteps]。 */
    softSteps: Int? = null,
    /** true = Chat 模式：只读工具可用，写入/执行类工具直接拒绝，而不是靠提示词自觉。 */
    private val readOnlyTools: Boolean = false,
) : BaseAgent(client, registry.all(), contextBudget, maxSteps ?: Int.MAX_VALUE) {

    private val stepLimit: Int? = maxSteps
    private val hintStep: Int? = softSteps?.let { soft -> minOf(soft, stepLimit ?: Int.MAX_VALUE) }

    /**
     * 已执行过的写/执行类调用（key = 工具名 + 参数）。
     *
     * AgentPoolService 按配置缓存 agent 实例，所以这张表能跨请求生效：
     * 用户重试、界面重发、或模型在新请求里原样重复同一步时直接复用结果，
     * 不会把已经应用的补丁再打一次（那会直接报「找不到原文」）。
     *
     * 只记录成功的写操作：失败必须允许真正重试；只读工具不入表——
     * 文件内容会变，缓存旧结果比重复读更危险。
     */
    private val executedWrites = object : LinkedHashMap<String, ToolResult>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ToolResult>?): Boolean =
            size > EXECUTED_WRITE_CACHE
    }

    /**
     * 已见过的最多计划条目数，用于判断本轮 `todo_write` 是否带来了「新计划」。
     *
     * 与 [executedWrites] 一样是实例级状态：agent 按项目复用，跨会话时只可能把某次新计划
     * 当成旧计划而少拦一次，不会反过来误拦正在推进的已确认计划。
     */
    private var plannedItemCount = 0

    override fun run(
        userInput: String,
        initialContext: List<Message>,
        onToken: (String) -> Unit,
    ): AgentResult = run(initialContext + Message.user(userInput), onToken)

    override fun run(
        messages: List<Message>,
        onToken: (String) -> Unit,
    ): AgentResult {
        var result: AgentResult? = null
        runBlocking {
            runStream(messages).collect { event ->
                when (event) {
                    is AgentStreamEvent.Token -> onToken(event.text)
                    is AgentStreamEvent.Complete -> result = event.result
                    else -> Unit
                }
            }
        }
        return result ?: AgentResult(messages.toList(), "", 0)
    }

    override fun runStream(
        userInput: String,
        initialContext: List<Message>,
    ): Flow<AgentStreamEvent> = runStream(initialContext + Message.user(userInput))

    /** 直接消费完整消息序列，不再追加任何消息；最后一条由调用方保证是 user。 */
    override fun runStream(messages: List<Message>): Flow<AgentStreamEvent> = flow {
        val conversation = messages.toMutableList()
        var steps = 0
        var answer = ""
        var finishReason: String? = null

        // 整个请求内「工具名 + 参数」完全相同的调用次数；用于识别原样重试。
        val identicalCalls = HashMap<String, Int>()
        // 归一化后的「工具名 + 输出」指纹 → 次数；用于识别换参数重试但结果毫无变化。
        val staleResults = HashMap<String, Int>()
        // 需要补一轮「只总结、不执行工具」：到达硬上限或判定死循环时置位。
        var forceSummary = false
        // 上一轮发现「没有新信息」，下一轮请求里注入收敛提示。
        var stagnated = false
        // 连续「整轮无收获」的次数：本轮每条工具结果要么是空输出、要么与之前一字不差。
        var noInfoStreak = 0
        // 工具显式要求结束本轮（ask_user）：把它的内容作为本轮回答，不再请求模型。
        var stopWith: String? = null
        // 本轮已附带的图片张数：图片每轮都随历史重发，不设上限时多次读图能把预算吃穿。
        var attachedImages = 0
        // 工具是否已经给出过结论（如 project_dependencies 零命中 = 项目模型没同步）。
        // 一旦有结论，本请求内后续的同类取证直接拦掉，不再白付一轮请求。
        // 只记「有没有」，不存结论原文：原文已经在那条 tool 消息里，回贴一遍等于同一份证据付两次。
        var conclusionReached = false
        // 「同一目标」被取证的次数（见 targetKeyOf）：换个行范围/开关重查同一件事也算。
        val targetHits = HashMap<String, Int>()
        // 上一轮出现「同一目标反复查」：下一轮请求里注入换目标的提示。
        var repeatedTarget = false

        while (stepLimit == null || steps < stepLimit || forceSummary) {
            steps++
            emit(AgentStreamEvent.LlmCallStarted(steps))

            // 收尾轮：只允许再要一次总结，不再执行任何工具。
            // 提示只作用于本次请求，不写入对话历史。
            val finalRound = forceSummary || (stepLimit != null && steps >= stepLimit)
            val hint = when {
                forceSummary -> FORCE_SUMMARY_HINT
                finalRound -> LAST_STEP_HINT
                hintStep != null && steps >= hintStep -> SOFT_STEP_HINT
                repeatedTarget -> TARGET_REPEAT_HINT
                stagnated -> NO_PROGRESS_HINT
                else -> null
            }
            stagnated = false
            repeatedTarget = false
            // 历史不裁剪：全量随请求发送，前缀只增不减，缓存可以一路命中。
            // 唯一的瘦身手段是摘图片——整体超预算时才触发，且图片无法按文本裁剪。
            shedImagesUntilFit(conversation)
            val request = buildList {
                addAll(conversation)
                if (hint != null) add(Message.system(hint))
            }

            var response: LlmResponse? = null
            chatStream(request).collect { event ->
                when (event) {
                    is LlmStreamEvent.ThinkingToken -> emit(AgentStreamEvent.ThinkingToken(event.text))
                    is LlmStreamEvent.Token -> emit(AgentStreamEvent.Token(event.text))
                    is LlmStreamEvent.Complete -> response = event.response
                }
            }
            val current = response ?: break
            val toolCalls = current.toolCalls
            // 收尾轮即使模型还在要工具也不会执行，因此对外表现为「没有工具调用」，
            // 界面据此把它当成最终回答，而不是又一段过程说明。
            val executedTools = toolCalls.isNotEmpty() && !finalRound
            emit(AgentStreamEvent.LlmCallFinished(steps, executedTools, current.usage))
            answer = current.content
            finishReason = current.finishReason
            // 实测上下文逼近窗口：把较早轮次压成摘要，只留最近两轮原文。
            // 必须在下一步请求之前完成，否则下一步照样超长。
            summarizeIfNearLimit(conversation, current.usage)?.let { summarized ->
                // 摘要与「未摘要历史的起点」交给调用方落盘：每会话一个摘要文件，覆写。
                emit(AgentStreamEvent.HistorySummarized(summarized.summary, summarized.anchor))
            }

            if (toolCalls.isEmpty() || finalRound) {
                // 最后一轮的回复同样要进对话：否则调用方拿到的 messages 里没有这条 AIMessage，
                // 下一轮请求的历史就会缺失上一轮的回答（多轮对话丢上下文）。
                if (!current.content.isNullOrBlank()) {
                    conversation.add(AiMessage(current.content))
                }
                break
            }

            conversation.add(AiMessage(current.content, toolCalls))
            toolCalls.forEach { call ->
                emit(
                    AgentStreamEvent.ToolCallStarted(
                        name = call.name,
                        arguments = call.arguments,
                        callId = call.id,
                        icon = tools.firstOrNull { it.spec.name == call.name }?.spec?.icon.orEmpty(),
                    ),
                )
            }

            // 完全相同的调用重复出现时不再执行：第 REPEAT_SKIP_AT 次直接回「结果同上」，
            // 第 REPEAT_STOP_AT 次判定为无效循环，本轮结束后补一节总结。
            val results = arrayOfNulls<ToolResult>(toolCalls.size)
            val pending = ArrayList<Int>(toolCalls.size)
            var stalled = false
            toolCalls.forEachIndexed { index, call ->
                val key = call.name + '\u0000' + call.arguments
                val times = (identicalCalls[key] ?: 0) + 1
                identicalCalls[key] = times
                // 结论短路：这条线索已经查到底，换个参数再查只是同一份证据的第二份拷贝。
                val concluded = if (times >= REPEAT_SKIP_AT || !conclusionReached) {
                    null
                } else {
                    replyAfterConclusion(call)
                }
                when {
                    times >= REPEAT_STOP_AT -> {
                        stalled = true
                        results[index] = ToolResult(
                            false,
                            "${call.name} 已用相同参数执行 ${times - 1} 次且结果无变化，" +
                                "判定为无效循环并停止。请换一种方式或基于已有结果回答。",
                        )
                    }
                    times >= REPEAT_SKIP_AT -> results[index] = ToolResult(
                        false,
                        "与之前完全相同的调用，结果见上一条 tool 消息，本次未执行。请勿原样重试。",
                    )
                    concluded != null -> results[index] = ToolResult(false, concluded)
                    else -> pending += index
                }
            }

            // 计划闸门：本轮 todo_write 写出了更大的计划时，丢掉同一批里的写类调用。
            enforcePlanGate(toolCalls, pending, results)

            // 同一目标的重复取证：`read_file` 分两次读同一个 .iml、`mvn -q` 换成 `mvn -o -q`
            // 重跑同一条命令——参数确实不同，逐字节判重兜不住，但拿到的仍是同一件事实。
            pending.toList().forEach { index ->
                val target = targetKeyOf(toolCalls[index]) ?: return@forEach
                val times = (targetHits[target] ?: 0) + 1
                targetHits[target] = times
                when {
                    times >= TARGET_REPEAT_STOP_AT -> stalled = true
                    times >= TARGET_REPEAT_HINT_AT -> repeatedTarget = true
                }
            }

            if (pending.isNotEmpty()) {
                // 只读且互不干扰的工具之间没有先后依赖，一次调用多个时并发执行，缩短往返；
                // 写类工具仍按模型给出的顺序串行执行，避免后一个覆盖前一个的结果。
                val computed = if (pending.size > 1 && pending.all { toolCalls[it].name in PARALLEL_SAFE_TOOLS }) {
                    coroutineScope {
                        pending.map { i -> async { runTool(toolCalls[i]) } }.awaitAll()
                    }
                } else {
                    pending.map { i -> runTool(toolCalls[i]) }
                }
                pending.forEachIndexed { k, i -> results[i] = computed[k] }
            }

            // 记下本轮「线索已经查到底」：后续同类取证不再执行，直接告诉模型去回答，
            // 而不是「再查一遍确认」。
            if (!conclusionReached) {
                toolCalls.forEachIndexed { index, _ ->
                    if (results[index]?.conclusive == true) conclusionReached = true
                }
            }

            // 结果指纹：参数微调后输出仍然一模一样（换端口重启、反复 404、同一份编译日志），
            // 说明这一步没带来任何新信息。只看结构（抹掉数字与空白），空白输出（如 sleep）不计入。
            var anyNewInfo = false
            toolCalls.forEachIndexed { index, call ->
                val result = results[index] ?: return@forEachIndexed
                // 成功的写操作本身就是进展：文件/进程状态已经变了，但回执文案可能一模一样
                //（同一文件连改三处，行号被指纹抹掉后完全相同）。把写算进「无收获」
                // 会在正常修改的中段把会话掐掉，所以这些工具一律视为有新信息。
                if (result.ok && call.name in PROGRESS_TOOLS) {
                    anyNewInfo = true
                    return@forEachIndexed
                }
                val signature = call.name + '|' + normalizeFingerprint(result.content)
                // 输出太短（空白、`done`、一句「命令执行成功（exit=0，无输出）」）同样算无信息：
                // 这类结果无法证明有进展，却常常是整轮唯一的「收获」。
                if (signature.length < MIN_FINGERPRINT_CHARS) return@forEachIndexed
                val times = (staleResults[signature] ?: 0) + 1
                staleResults[signature] = times
                if (times == 1) anyNewInfo = true
                when {
                    times >= RESULT_REPEAT_STOP_AT -> stalled = true
                    times >= RESULT_REPEAT_HINT_AT -> stagnated = true
                }
            }

            // 「整轮什么都没拿到」单独计一轮。
            // 上面两道闸门的前提是「同一份输出出现 N 次」，而实测更常见的浪费是另一种形态：
            // 三次 `mvn -q` 参数各不相同、输出都是同一句无输出，单条结果短、指纹也短，
            // 重复计数兜不住，于是每轮都白付一次完整请求。这里按轮判定，连撞两轮就提示、
            // 三轮直接收尾——它比「同一份长日志出现三次」更早该被叫停。
            if (anyNewInfo) {
                noInfoStreak = 0
            } else {
                noInfoStreak++
                when {
                    noInfoStreak >= NO_INFO_STOP_AT -> stalled = true
                    noInfoStreak >= NO_INFO_HINT_AT -> stagnated = true
                }
            }

            toolCalls.forEachIndexed { index, call ->
                val toolResult = results[index] ?: ToolResult(false, "工具未执行")
                // 进历史前统一封顶：历史一旦写入就不再改（前缀缓存），所以限额只能在这里做，
                // 不能靠后面的整轮丢弃——那会把真正有用的上下文一起删掉。
                // 只裁一次：历史、界面、落盘用同一份字节，重启恢复后的前缀才与在线时逐字节一致。
                val content = capToolContent(call, toolResult.content)
                conversation.add(Message.tool(content, call.id))
                // tool 消息只能带文本：图片由 agent 补一条用户消息挂上去，模型下一轮才真能看到。
                if (toolResult.images.isNotEmpty()) {
                    if (attachedImages + toolResult.images.size > MAX_IMAGES_PER_TURN) {
                        conversation.add(
                            Message.user(
                                "（本轮附图已达 $MAX_IMAGES_PER_TURN 张上限，这张没有附上；请先基于已有图片回答）",
                                synthetic = true,
                            ),
                        )
                    } else {
                        conversation.add(
                            Message.user(
                                "（上面这张图由 ${call.name} 读取）",
                                toolResult.images,
                                synthetic = true,
                            ),
                        )
                        attachedImages += toolResult.images.size
                    }
                }
                if (toolResult.stop && stopWith == null) stopWith = toolResult.content
                emit(
                    AgentStreamEvent.ToolExecuted(
                        name = call.name,
                        content = content,
                        ok = toolResult.ok,
                        arguments = call.arguments,
                        callId = call.id,
                    ),
                )
                if (!toolResult.ok) {
                    answer = FAILURE_PREFIX + toolResult.content.take(ANSWER_FAILURE_CHARS)
                }
            }
            // ask_user 这类工具要求暂停：把问题本身当成本轮回答，等用户下一条消息再继续。
            if (stopWith != null) {
                // 失败占位不带进提问：与 ask_user 同一批的调用可能被计划闸门或重复检测拦下，
                // 把「工具执行失败」接在问题前面，用户会以为整个任务炸了。
                answer = listOf(answer.takeIf { it.isNotBlank() && !it.startsWith(FAILURE_PREFIX) }, stopWith)
                    .filterNotNull()
                    .joinToString("\n\n")
                break
            }
            // 判定死循环后不立刻掐断：再给模型一轮，用已有结果写结论（对用户比「已取消」有用）。
            if (stalled) forceSummary = true
        }

        emit(
            AgentStreamEvent.Complete(
                AgentResult(
                    conversation,
                    answer,
                    steps,
                    finishReason,
                    // ask_user 这类工具结束本轮时，问题就是本轮的全部输出，没有「最终回答」是正常的。
                    awaitingUserInput = stopWith != null,
                ),
            ),
        )
    }.flowOn(Dispatchers.IO)

    /**
     * 工具声明的固定开销（每次请求都重发，见 [Agent.toolSchemaTokens]）。
     *
     * 缓存在实例上：agent 被 AgentPoolService 复用，工具表在生命周期内不变，
     * 而估算要跑一遍三十多个工具的完整 schema，不能每步都算。
     */
    private val toolSchemaTokenCost: Int by lazy { toolSchemaTokens() }

    /**
     * 真正留给对话的预算：总预算扣掉工具声明。
     *
     * 服务端算的是 tools + messages 的总和。只按 messages 倒计时会让「看起来还在预算内」
     * 的请求其实已经超长，因此超预算判断必须把 tools 一起计入。
     */
    private val requestBudget: ContextPolicy.Budget by lazy {
        contextBudget.copy(maxTokens = contextBudget.maxTokens - toolSchemaTokenCost)
    }

    /**
     * 超预算时的最后手段：从最早的图片开始摘掉。
     *
     * 历史已不再按预算裁剪，所以请求超长时唯一能瘦身的就是图片；
     * 图片进历史后无法按文本裁剪，只能整张拿掉。
     *
     * 关键是把改写写回 [conversation]：一旦摘除就固化，后续步骤与落盘看到同一份内容，
     * 而不会每次请求都改写一次前缀。
     */
    private fun shedImagesUntilFit(conversation: MutableList<Message>) {
        val headCount = headSystemCount(conversation)
        while (overBudget(conversation)) {
            val index = (headCount until conversation.size).firstOrNull { i ->
                val message = conversation[i]
                message is HumanMessage && message.images.isNotEmpty()
            } ?: break
            val message = conversation[index] as HumanMessage
            conversation[index] = message.copy(images = emptyList())
        }
    }

    private fun overBudget(conversation: List<Message>): Boolean {
        val limit = requestBudget.tokenLimit
        if (limit <= 0) return false
        return TokenCounter.estimate(conversation, contextBudget.model) > limit
    }

    /**
     * 实测上下文超过窗口 [HistorySummarizer.TRIGGER_RATIO] 时压缩较早轮次。
     *
     * 触发点放在每次 LLM 调用结束后：服务端刚返回的 usage 是这一次请求的真实输入量，
     * 比发送前估算更准；而摘要必须赶在下一步请求之前完成，否则下一步照样超长。
     *
     * 网关不返回 usage 时退回本地估算；摘要失败（请求异常、返回空、轮次不足）
     * 一律保留原历史——压缩失败不能把对话搞坏。
     *
     * @return 发生摘要时的成果（已就地替换 [conversation]），未触发时为 null。
     */
    private fun summarizeIfNearLimit(conversation: MutableList<Message>, usage: LlmUsage?): HistorySummarizer.Result? {
        val window = contextBudget.maxTokens
        if (window <= 0) return null
        val measured = usage?.totalTokens ?: 0
        val used = if (measured > 0) {
            measured
        } else {
            TokenCounter.estimate(conversation, contextBudget.model) + toolSchemaTokenCost
        }
        if (used.toDouble() / window < HistorySummarizer.TRIGGER_RATIO) return null
        val summarized = HistorySummarizer.summarize(conversation, client) ?: return null
        // 就地替换：后续步骤、界面展示与落盘拿到的是同一份摘要后的历史。
        conversation.clear()
        conversation.addAll(summarized.messages)
        return summarized
    }

    /**
     * 头部连续的 System 消息数（静态提示词）。
     *
     * 摘图片时跳过它们：图片只会挂在用户消息上，系统提示词本身没有可摘内容。
     */
    private fun headSystemCount(conversation: List<Message>): Int =
        conversation.takeWhile { it.role == Role.SYSTEM }.size

    /**
     * 计划闸门：`todo_write` 写出更大的计划时，同一批工具调用里的写操作一律不执行。
     *
     * 为什么需要：提示词只是倾向，模型经常把 `todo_write` 和第一个 `apply_edit` 塞进同一批，
     * 计划还没等用户点头，文件已经改完——用户看到的「先列计划」只剩一句过程说明。
     *
     * 为什么按「条目变多」而不是「出现 todo_write」：确认之后每一步都会在同一批里
     * 勾掉一步再继续改文件，那属于已确认计划内的动作，拦下来只会白多一轮。
     *
     * 只拦本轮、不设跨轮锁：真要拦住后续轮次，就得在计划未确认时一律拒写，
     * 而模型不调 `ask_user` 时用户说「直接改」也无法解锁，会变成死锁。
     */
    private fun enforcePlanGate(
        toolCalls: List<ToolCall>,
        pending: MutableList<Int>,
        results: Array<ToolResult?>,
    ) {
        val planCalls = toolCalls.filter { it.name == PLAN_TOOL }
        if (planCalls.isEmpty()) return
        val itemCount = planCalls.maxOf { planItemCountOf(it.arguments) }
        if (itemCount <= plannedItemCount) return
        plannedItemCount = itemCount

        val iterator = pending.iterator()
        while (iterator.hasNext()) {
            val index = iterator.next()
            val name = toolCalls[index].name
            // 白名单里的工具（含 todo_write / ask_user）照常执行：前者是闸门本身，后者正是解锁动作。
            if (name in READ_ONLY_TOOLS) continue
            iterator.remove()
            results[index] = ToolResult(
                false,
                "计划刚更新，本轮不执行 $name：先用 ask_user 把这份计划交给用户确认，确认后再动手。",
            )
        }
    }

    /**
     * `todo_write` 参数里的计划条目数。
     *
     * 只数、不解析内容：这里要判断的是「计划是不是变大了」，条目正文怎么改无关。
     * 参数解不出就按 0 处理——拿不到计划就不设闸，宁可放过也不误拦。
     */
    private fun planItemCountOf(argumentsJson: String): Int = runCatching {
        JsonParser.parseString(argumentsJson)
            .asJsonObject.get("items")
            ?.asString
            .orEmpty()
            .lineSequence()
            .count { it.isNotBlank() }
    }.getOrDefault(0)

    private fun runTool(call: ToolCall): ToolResult {
        if (readOnlyTools && call.name !in READ_ONLY_TOOLS) {
            return ToolResult(
                false,
                "当前是 Chat 模式（只读），不允许调用 ${call.name}。请切换到 Craft 模式再执行修改。",
            )
        }
        // 白名单里的工具每次都真正执行：文件内容会变、计划每轮都要落一次，缓存结果会变成幻觉。
        if (call.name in READ_ONLY_TOOLS) return executeTool(call)

        val key = call.name + '\u0000' + call.arguments
        synchronized(executedWrites) {
            executedWrites[key]?.let { cached ->
                return ToolResult(
                    cached.ok,
                    // 结果本身同样封顶：缓存命中时再灌一次大文本，等于把同一段内容付两遍 token。
                    capToolContent(call, cached.content) +
                        "\n\n（此前已执行过，本次复用结果，未重复执行；如需重跑请调整参数。）",
                )
            }
        }
        val result = executeTool(call)
        // 只记住成功的写操作：失败重试必须真正落盘，否则模型会被永远卡在同一步。
        if (result.ok) synchronized(executedWrites) { executedWrites[key] = result }
        return result
    }

    /** 结果指纹：抹掉数字与空白，只保留结构；时间戳、端口、pid、计数因此不影响判重。 */
    private fun normalizeFingerprint(text: String): String =
        text.replace(DIGITS, "#").replace(WHITESPACE, " ").trim().take(FINGERPRINT_CHARS)

    /**
     * 结论已经出来时，这一步还该不该执行。
     *
     * 返回 null = 照常执行；返回文本 = 用它代替执行结果。
     *
     * 为什么需要：`project_dependencies` 零命中已经把「项目模型没同步」这个结论给死了，
     * 但模型会继续读 .iml、`ls ~/.m2`、换个过滤词再查一次——实测同一件事被验了七遍，
     * 占用了一半以上的工具输出。证据已足够时，再多取一份只是把同一段内容买两遍。
     *
     * 回执刻意不贴结论原文：它就在上面那条 tool 消息里，复述一遍是同一份证据付两次 token，
     * 还会给模型「再看一眼」的机会。这里只说「别重复了」和「接下来干什么」。
     */
    private fun replyAfterConclusion(call: ToolCall): String? {
        if (!isDependencyProbing(call)) return null
        return "这一步不必执行：$DEPENDENCY_TOOL 已经就这件事给出结论（见上文它的输出），" +
            "同类取证不会改变答案。请直接回答或动手改；需要用户在 IDE 里操作（如重新导入 Maven/Gradle）就说清；" +
            "不要再读 .iml、不要去 ~/.m2 找 jar，也不要换过滤词再查。"
    }

    /**
     * 是否属于「查依赖到底在不在 classpath 里」的取证。
     *
     * 只收这一类动作，不整类拦掉 read_file / run_command：它们还能做别的事，
     * 一律拦会把正常排查一起掐死。
     */
    private fun isDependencyProbing(call: ToolCall): Boolean {
        if (call.name == DEPENDENCY_TOOL) return true
        val arguments = call.arguments.lowercase()
        return when (call.name) {
            "read_file", "search_code", "glob_files", "list_directory", "run_command" ->
                DEPENDENCY_PROBE_MARKERS.any { it in arguments }
            else -> false
        }
    }

    /**
     * 「同一件事」的判定键：同工具 + 同目标，忽略范围、开关这些细节。
     *
     * 实测有两种重复绕过了逐字节判重：
     * - `read_file` 分两次读同一个文件（同一份 `.iml` 两次共 20k 字符），行范围不同；
     * - `run_command` 把 `mvn -o -q compile` 换成 `mvn -q compile` 重跑，参数不同、结论相同。
     *
     * 只收「同一目标重复调用必然拿不到新信息」的读类与命令类工具。
     * `search_code`、`glob_files` 的查询词本身就是不同的问题，不算同一目标；
     * `read_file` 带 pattern 的读取同理——它问的是「这个关键字在不在」，与整份读不是同一件事。
     */
    private fun targetKeyOf(call: ToolCall): String? = when (call.name) {
        "read_file", "read_image", "read_diagnostics", "file_outline" -> {
            val path = argString(call.arguments, "path")?.trim()?.replace('\\', '/')?.takeIf { it.isNotEmpty() }
            val pattern = argString(call.arguments, "pattern")?.trim().orEmpty()
            path?.let { call.name + '\u0001' + it + if (pattern.isEmpty()) "" else "\u0002" + pattern }
        }
        "run_command" -> commandTargetOf(call.arguments)?.let { call.name + '\u0001' + it }
        else -> null
    }

    /**
     * 命令的「目标签名」：去掉开关、抹掉数字后的 argv。
     *
     * `mvn -o -q compile` 与 `mvn -q compile` 因此归为同一条命令；
     * 全是开关（没有子命令）时返回 null，不参与判重。
     */
    private fun commandTargetOf(argumentsJson: String): String? {
        val command = argString(argumentsJson, "command")?.trim().orEmpty()
        if (command.isEmpty()) return null
        val targets = command.split(WHITESPACE).filter { it.isNotEmpty() && !it.startsWith("-") }
        if (targets.isEmpty()) return null
        return targets.joinToString(" ") { it.replace(DIGITS, "#") }
    }

    /** 从工具参数 JSON 里取一个字符串字段；取不到返回 null。 */
    private fun argString(argumentsJson: String, key: String): String? = runCatching {
        JsonParser.parseString(argumentsJson).asJsonObject.get(key)?.asString
    }.getOrNull()

    /**
     * 单条工具结果进上下文前的最后一道闸门。
     *
     * 各工具已按用途自行裁剪，这里只兜「意外超大」的结果：超出上限时保留头尾，
     * 中间内容写到临时文件，并在结果里给出路径——模型需要时再 read_file 精确取回，
     * 而不是让一段日志把上下文吃掉、逼着后面按整轮丢弃真实历史。
     */
    private fun capToolContent(call: ToolCall, content: String): String {
        val limit = toolResultLimit(call.name)
        if (content.length <= limit) return content
        val head = limit * 3 / 4
        val tail = limit - head
        val omitted = content.length - head - tail
        val spilled = spillOutput(call, content)
        return buildString(limit + 200) {
            append(content, 0, head)
            append("\n...[中间省略 $omitted 字符，")
            append(if (spilled != null) "完整输出已写入 $spilled，可用 read_file 查看" else "已截断")
            append("]...\n")
            append(content, content.length - tail, content.length)
        }
    }

    /** 把完整输出写到临时文件，返回路径；写入失败时返回 null（退化为纯截断）。 */
    private fun spillOutput(call: ToolCall, content: String): String? = runCatching {
        val dir = Path.of(System.getProperty("java.io.tmpdir"), "praxis-tool-output")
        Files.createDirectories(dir)
        // 文件名取内容指纹：同样的输出落到同一个文件，不会因重试堆出一堆临时文件。
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(content.toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(12)
        val file = dir.resolve("${call.name}-$digest.log")
        if (!Files.exists(file)) Files.writeString(file, content)
        file.toString()
    }.getOrNull()

    companion object {
        /** 跨请求复用写操作结果的容量：一条补丁结果通常很大，不保留太多。 */
        private const val EXECUTED_WRITE_CACHE = 512

        /** 步数耗尽前的收尾提示，只追加到当次请求，不进入对话历史。 */
        private const val LAST_STEP_HINT =
            "信息已经足够。请立即基于已有的观察结果给出最终回答，不要再调用任何工具。"

        /** 到达软上限后的收敛提示：先回顾已有结果，再决定是否真的还需要工具。 */
        private const val SOFT_STEP_HINT =
            "已经执行了很多步工具调用。请先回顾已有输出：如果问题已经定位，请直接给出结论；" +
                "只有确实缺少关键信息时才继续调用工具，并避免重复之前执行过的命令。"

        /** 死循环或硬上限后的收尾提示：这一轮只允许写结论。 */
        private const val FORCE_SUMMARY_HINT =
            "本轮必须结束，不会再执行任何工具。请基于已有结果直接给出最终回答，" +
                "说明：已经确认的事实、仍未解决的问题、建议用户下一步怎么做。"

        /** 同一份输出或整轮无收获时的提示：当前的尝试没有带来新信息。 */
        private const val NO_PROGRESS_HINT =
            "最近几步的工具调用没有带来任何新信息：输出要么为空，要么与之前完全相同。" +
                "请立即更换思路（换工具、缩小范围、先检查前提），或直接基于已有信息回答。" +
                "exit=0 已经说明命令成功，不要为了「看看输出」再用相近参数重跑。"

        /** 同一目标被反复取证时的提示：换范围、换开关重查拿不到新信息。 */
        private const val TARGET_REPEAT_HINT =
            "同一个目标已经查了多次（同一文件的不同行范围、同一条命令的不同开关）。" +
                "这样重复拿不到新信息：要么内容已经掌握，直接回答；要么该换目标了（换个文件、换个库），" +
                "或换用 search_code、file_outline、project_dependencies 这类一步到位的工具。"

        /** 第 N 次完全相同的调用开始跳过执行，直接回「结果同上」。 */
        private const val REPEAT_SKIP_AT = 3

        /** 第 N 次完全相同的调用判定为死循环，本轮结束后补一轮总结。 */
        private const val REPEAT_STOP_AT = 5

        /** 同一份结果指纹出现 N 次：先提示「没有新信息」。 */
        private const val RESULT_REPEAT_HINT_AT = 3

        /** 同一份结果指纹出现 N 次：判定死循环，强制收尾。 */
        private const val RESULT_REPEAT_STOP_AT = 5

        /** 连续 N 轮「没有任何一条结果带来新信息」：提示更换思路。 */
        private const val NO_INFO_HINT_AT = 2

        /** 连续 N 轮整轮无收获：判定死循环，强制收尾。 */
        private const val NO_INFO_STOP_AT = 3

        /** 同一目标第 N 次取证：提示换目标，别再换个行范围重查一遍。 */
        private const val TARGET_REPEAT_HINT_AT = 3

        /** 同一目标第 N 次取证：判定停滞，本轮结束后补一轮总结。 */
        private const val TARGET_REPEAT_STOP_AT = 5

        /** 依赖清单工具名，与 `ProjectDependenciesTool` 的 `@ToolMeta(name)` 保持一致。 */
        private const val DEPENDENCY_TOOL = "project_dependencies"

        /**
         * 「查依赖在不在 classpath 里」的取证痕迹：命中任意一条即算同类取证。
         *
         * 这些正是实测里被反复执行的命令与文件（读 .iml、`ls ~/.m2`、`mvn dependency:tree`）。
         */
        private val DEPENDENCY_PROBE_MARKERS = listOf(
            "~/.m2", "/.m2", ".iml", "dependency:tree", "dependency:list", "jar tf", "unzip -l",
        )

        /**
         * 单轮最多附带的图片张数。
         *
         * 图片不像文本，无法在进历史后裁剪（改了就是断路缓存），所以只能限制新增：
         * 每张约 800 token，且每一轮都随历史重发。与聊天框的未发送附件上限保持一致。
         */
        private const val MAX_IMAGES_PER_TURN = 4

        /** 指纹比对的最短长度：过短的输出（空白、`done`）不足以证明「没有新信息」。 */
        private const val MIN_FINGERPRINT_CHARS = 12

        /** 参与指纹比对的归一化字符数：只比开头，避免大日志逐字节比较。 */
        private const val FINGERPRINT_CHARS = 240

        /** 工具失败时塞进 answer 的最大长度，避免整段日志变成最终回答。 */
        private const val ANSWER_FAILURE_CHARS = 300

        /**
         * 单条结果进上下文的上限。
         *
         * 读文件/源码类保留细节；命令与测试类日志密度低；其余（列举、搜索、写入）更小。
         */
        private fun toolResultLimit(name: String): Int = when (name) {
            "read_file", "library_api", "fetch_url", "project_dependencies" -> 12_000
            "run_command", "run_tests" -> 8_000
            else -> 8_000
        }

        private val DIGITS = Regex("\\d+")
        private val WHITESPACE = Regex("\\s+")

        /** 计划工具名，与 `TodoWriteTool` 的 `@ToolMeta(name)` 保持一致。 */
        private const val PLAN_TOOL = "todo_write"

        /** 工具失败占位前缀：只用于识别并剔除，不进最终文案。 */
        private const val FAILURE_PREFIX = "工具执行失败: "

        /**
         * 只读工具白名单：Chat（只读）模式下只有它们能执行，且结果不进 [executedWrites] 缓存。
         *
         * 判据是「不改动工作区」，而不是「完全不产生状态」：`todo_write` 只写计划、
         * `ask_user` 只问一句就结束本轮，两者都不碰文件，所以 Chat 模式下也应该可用
         * ——否则「先列计划、等用户确认」这条流程在只读模式里第一步就断了。
         */
        private val READ_ONLY_TOOLS = setOf(
            "read_file", "list_directory", "glob_files", "search_code",
            "find_symbol", "file_outline", "find_references", "read_diagnostics",
            "web_search", "fetch_url", "git_info", "library_api", "read_log",
            "read_image", "call_hierarchy", "list_tests", "list_run_configurations",
            "project_dependencies", "todo_write", "ask_user",
        )

        /**
         * 只要成功就一定改变了状态、因而永远算「有收获」的工具。
         *
         * 不回退成「不在 [READ_ONLY_TOOLS] 里就是写」：未知/自定义工具会被当成写而
         * 永远免检，空输出就再也届不到上限。也不收录 `run_command` / `run_tests`：
         * 它们完全可能「成功但零信息」（如 `mvn -q`），那正是要计数的形态。
         * 新增写类工具时记得加到这里。
         */
        private val PROGRESS_TOOLS = setOf(
            "apply_edit", "edit_lines", "write_file", "apply_patch",
            "delete_path", "move_path", "rename_symbol", "memory_write",
            "start_process", "send_input", "stop_process", "run_configuration",
        )

        /**
         * 同一轮里可以并发执行、结果互不干扰的工具。
         *
         * 与 [READ_ONLY_TOOLS] 分开：只读只是「不改文件」，不代表并发安全。
         * `todo_write` 整份覆盖计划，同一轮并发两次谁最后落地不确定；
         * `ask_user` 本就要结束本轮，并发没有意义。两者一律串行。
         */
        private val PARALLEL_SAFE_TOOLS = READ_ONLY_TOOLS - setOf("todo_write", "ask_user")
    }
}
