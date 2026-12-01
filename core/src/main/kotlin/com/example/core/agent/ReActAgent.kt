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
        // 工具显式要求结束本轮（ask_user）：把它的内容作为本轮回答，不再请求模型。
        var stopWith: String? = null
        // 本轮已附带的图片张数：图片每轮都随历史重发，不设上限时多次读图能把预算吃穿。
        var attachedImages = 0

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
                stagnated -> NO_PROGRESS_HINT
                else -> null
            }
            stagnated = false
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
                    else -> pending += index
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

            // 结果指纹：参数微调后输出仍然一模一样（换端口重启、反复 404、同一份编译日志），
            // 说明这一步没带来任何新信息。只看结构（抹掉数字与空白），空白输出（如 sleep）不计入。
            toolCalls.forEachIndexed { index, call ->
                val result = results[index] ?: return@forEachIndexed
                val signature = call.name + '|' + normalizeFingerprint(result.content)
                if (signature.length < MIN_FINGERPRINT_CHARS) return@forEachIndexed
                val times = (staleResults[signature] ?: 0) + 1
                staleResults[signature] = times
                when {
                    times >= RESULT_REPEAT_STOP_AT -> stalled = true
                    times >= RESULT_REPEAT_HINT_AT -> stagnated = true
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
                    answer = "工具执行失败: ${toolResult.content.take(ANSWER_FAILURE_CHARS)}"
                }
            }
            // ask_user 这类工具要求暂停：把问题本身当成本轮回答，等用户下一条消息再继续。
            if (stopWith != null) {
                answer = listOf(answer.takeIf { it.isNotBlank() }, stopWith)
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
        contextBudget.copy(
            maxTokens = contextBudget.maxTokens - toolSchemaTokenCost,
            reserveForAnswer = 0,
        )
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

        /** 同一份输出反复出现时的提示：当前的尝试没有带来新信息。 */
        private const val NO_PROGRESS_HINT =
            "最近几步的工具输出与之前完全相同，说明当前思路没有取得进展。" +
                "请立即更换思路（换工具、缩小范围、先检查前提），或直接基于已有信息回答。"

        /** 第 N 次完全相同的调用开始跳过执行，直接回「结果同上」。 */
        private const val REPEAT_SKIP_AT = 3

        /** 第 N 次完全相同的调用判定为死循环，本轮结束后补一轮总结。 */
        private const val REPEAT_STOP_AT = 5

        /** 同一份结果指纹出现 N 次：先提示「没有新信息」。 */
        private const val RESULT_REPEAT_HINT_AT = 3

        /** 同一份结果指纹出现 N 次：判定死循环，强制收尾。 */
        private const val RESULT_REPEAT_STOP_AT = 5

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
            "read_file", "library_api", "fetch_url" -> 12_000
            "run_command", "run_tests" -> 8_000
            else -> 8_000
        }

        private val DIGITS = Regex("\\d+")
        private val WHITESPACE = Regex("\\s+")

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
            "todo_write", "ask_user",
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
