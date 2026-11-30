package com.example.core.agent

import com.example.core.context.ContextPolicy
import com.example.core.llm.LlmClient
import com.example.core.llm.LlmResponse
import com.example.core.llm.LlmStreamEvent
import com.example.core.message.AiMessage
import com.example.core.message.Message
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
            val request = if (hint != null) conversation + Message.system(hint) else conversation

            var response: LlmResponse? = null
            chatStream(fitContext(request)).collect { event ->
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
                            "同一条调用（${call.name}）已用相同参数执行了 ${times - 1} 次且结果没有变化，" +
                                "判定为无效循环并停止。请换一种方式（缩小命令范围、更换工具或参数），或直接基于已有结果回答。",
                        )
                    }
                    times >= REPEAT_SKIP_AT -> results[index] = ToolResult(
                        false,
                        "该调用与之前完全相同，结果见上一条 tool 消息，本次没有重复执行。" +
                            "请分析已有输出后再决定下一步，不要原样重试。",
                    )
                    else -> pending += index
                }
            }

            if (pending.isNotEmpty()) {
                // 只读工具之间没有先后依赖，一次调用多个时并发执行，缩短往返；
                // 写类工具仍按模型给出的顺序串行执行，避免后一个覆盖前一个的结果。
                val computed = if (pending.size > 1 && pending.all { toolCalls[it].name in READ_ONLY_TOOLS }) {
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
                conversation.add(Message.tool(toolResult.content, call.id))
                emit(
                    AgentStreamEvent.ToolExecuted(
                        name = call.name,
                        content = toolResult.content,
                        ok = toolResult.ok,
                        arguments = call.arguments,
                        callId = call.id,
                    ),
                )
                if (!toolResult.ok) {
                    answer = "工具执行失败: ${toolResult.content.take(ANSWER_FAILURE_CHARS)}"
                }
            }
            // 判定死循环后不立刻掐断：再给模型一轮，用已有结果写结论（对用户比「已取消」有用）。
            if (stalled) forceSummary = true
        }

        emit(AgentStreamEvent.Complete(AgentResult(conversation, answer, steps, finishReason)))
    }.flowOn(Dispatchers.IO)

    private fun runTool(call: ToolCall): ToolResult =
        if (readOnlyTools && call.name !in READ_ONLY_TOOLS) {
            ToolResult(
                false,
                "当前是 Chat 模式（只读），不允许调用 ${call.name}。请切换到 Craft 模式再执行修改。",
            )
        } else {
            executeTool(call)
        }

    /** 结果指纹：抹掉数字与空白，只保留结构；时间戳、端口、pid、计数因此不影响判重。 */
    private fun normalizeFingerprint(text: String): String =
        text.replace(DIGITS, "#").replace(WHITESPACE, " ").trim().take(FINGERPRINT_CHARS)

    companion object {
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

        /** 指纹比对的最短长度：过短的输出（空白、`done`）不足以证明「没有新信息」。 */
        private const val MIN_FINGERPRINT_CHARS = 12

        /** 参与指纹比对的归一化字符数：只比开头，避免大日志逐字节比较。 */
        private const val FINGERPRINT_CHARS = 240

        /** 工具失败时塞进 answer 的最大长度，避免整段日志变成最终回答。 */
        private const val ANSWER_FAILURE_CHARS = 300

        private val DIGITS = Regex("\\d+")
        private val WHITESPACE = Regex("\\s+")

        /** 无副作用、可并发的工具；不在集合里的工具一律串行执行。 */
        private val READ_ONLY_TOOLS = setOf(
            "read_file", "list_directory", "glob_files", "search_code",
            "find_symbol", "file_outline", "find_references", "read_diagnostics",
            "web_search", "fetch_url", "git_info", "library_api", "read_log",
        )
    }
}
