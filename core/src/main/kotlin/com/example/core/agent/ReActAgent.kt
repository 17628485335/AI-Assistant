package com.example.core.agent

import com.example.core.context.ContextPolicy
import com.example.core.llm.LlmClient
import com.example.core.llm.LlmResponse
import com.example.core.llm.LlmStreamEvent
import com.example.core.message.AiMessage
import com.example.core.message.Message
import com.example.core.tool.ToolRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runBlocking

class ReActAgent(
    client: LlmClient,
    registry: ToolRegistry,
    contextBudget: ContextPolicy.Budget = ContextPolicy.Budget(maxTokens = 32_000),
    maxSteps: Int? = null,
) : BaseAgent(client, registry.all(), contextBudget, maxSteps ?: Int.MAX_VALUE) {

    private val stepLimit: Int? = maxSteps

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

        while (stepLimit == null || steps < stepLimit) {
            steps++
            emit(AgentStreamEvent.LlmCallStarted(steps))

            // 到达步数上限时补一条收尾提示，要求模型直接总结而不是继续调工具；
            // 该提示只作用于本次请求，不写入对话历史。
            val isLastStep = stepLimit != null && steps >= stepLimit
            val request = if (isLastStep) conversation + Message.system(LAST_STEP_HINT) else conversation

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
            emit(AgentStreamEvent.LlmCallFinished(steps, toolCalls.isNotEmpty()))
            answer = current.content
            finishReason = current.finishReason

            if (toolCalls.isEmpty()) {
                // 最后一轮的回复同样要进对话：否则调用方拿到的 messages 里没有这条 AIMessage，
                // 下一轮请求的历史就会缺失上一轮的回答（多轮对话丢上下文）。
                if (!current.content.isNullOrBlank()) {
                    conversation.add(AiMessage(current.content))
                }
                break
            }

            // 最后一轮仍要求调用工具：不再执行，直接收尾，避免"轮次用完却没有答案"。
            if (isLastStep) {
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
                val toolResult = executeTool(call)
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
                if (!toolResult.ok) answer = "工具执行失败: ${toolResult.content}"
            }
        }

        emit(AgentStreamEvent.Complete(AgentResult(conversation, answer, steps, finishReason)))
    }.flowOn(Dispatchers.IO)

    companion object {
        /** 步数耗尽前的收尾提示，只追加到当次请求，不进入对话历史。 */
        private const val LAST_STEP_HINT =
            "信息已经足够。请立即基于已有的观察结果给出最终回答，不要再调用任何工具。"
    }
}
