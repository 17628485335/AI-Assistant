package com.example.ide.agent

import com.example.core.agent.Agent
import com.example.core.agent.AgentPool
import com.example.core.agent.ReActAgent
import com.example.core.context.ContextPolicy
import com.example.core.llm.LlmClient
import com.example.core.llm.LlmConfig
import com.example.core.llm.OpenAiLlmClient
import com.example.core.tool.ToolRegistry
import com.example.ide.settings.LlmSettings
import com.example.ide.tools.IdeToolContext
import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project

@Service(Service.Level.PROJECT)
class AgentPoolService(private val project: Project) : Disposable {

    private val pool = AgentPool<Agent>(maxSize = 6)

    fun agent(settings: LlmSettings.State): Agent {
        val profile = settings.getActiveModel()
        val key = listOf(
            profile.displayName, profile.name, profile.baseUrl, profile.apiKey,
            settings.temperature.toString(), settings.contextLength.toString(),
            settings.reserveForAnswer.toString(), settings.charsPerToken.toString(),
            settings.tavilyApiKey,
        ).joinToString("|")

        return pool.getOrCreate(key) {
            val client: LlmClient = OpenAiLlmClient(
                LlmConfig(profile.baseUrl, profile.apiKey, profile.name, settings.temperature)
            )
            val registry = ToolRegistry().also {
                it.autoRegister(IdeToolContext(project, settings.tavilyApiKey))
            }
            ReActAgent(
                client, registry,
                ContextPolicy.Budget(
                    maxTokens = settings.contextLength,
                    reserveForAnswer = settings.reserveForAnswer,
                    charsPerToken = settings.charsPerToken,
                ),
                // 给 ReAct 一个上限：防止模型无限调工具；最后一轮会自动改为"要求总结"。
                maxSteps = MAX_AGENT_STEPS,
            )
        }
    }

    fun invalidate() = pool.clear()

    override fun dispose() {
        pool.clear()
    }

    companion object {
        private const val MAX_AGENT_STEPS = 20

        fun getInstance(project: Project): AgentPoolService =
            project.getService(AgentPoolService::class.java)
    }
}
