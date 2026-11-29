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
    ): AgentResult {
        var result: AgentResult? = null
        runBlocking {
            runStream(userInput, initialContext).collect { event ->
                when (event) {
                    is AgentStreamEvent.Token -> onToken(event.text)
                    is AgentStreamEvent.Complete -> result = event.result
                    else -> Unit
                }
            }
        }
        return result ?: AgentResult(initialContext + Message.user(userInput), "", 0)
    }

    override fun runStream(
        userInput: String,
        initialContext: List<Message>,
    ): Flow<AgentStreamEvent> = flow {
        val messages = (initialContext + Message.user(userInput)).toMutableList()
        var steps = 0
        var answer = ""

        while (stepLimit == null || steps < stepLimit) {
            steps++
            emit(AgentStreamEvent.LlmCallStarted(steps))

            var response: LlmResponse? = null
            chatStream(fitContext(messages)).collect { event ->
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

            if (toolCalls.isEmpty()) break

            messages.add(AiMessage(current.content, toolCalls))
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
                messages.add(Message.tool(toolResult.content, call.id))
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

        emit(AgentStreamEvent.Complete(AgentResult(messages, answer, steps)))
    }.flowOn(Dispatchers.IO)
}
