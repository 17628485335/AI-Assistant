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

    fun agent(settings: LlmSettings.State, readOnly: Boolean = false): Agent {
        val profile = settings.getActiveModel()
        val key = listOf(
            profile.displayName, profile.name, profile.baseUrl, profile.apiKey,
            settings.temperature.toString(), settings.contextLength.toString(),
            settings.reserveForAnswer.toString(), settings.charsPerToken.toString(),
            settings.tavilyApiKey, readOnly.toString(),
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
                // 两级步数上限：软上限先要求收敛，硬上限强制收尾。
                maxSteps = MAX_AGENT_STEPS,
                softSteps = SOFT_AGENT_STEPS,
                // Chat 模式在工具层面只读，不依赖提示词约束。
                readOnlyTools = readOnly,
            )
        }
    }

    fun invalidate() = pool.clear()

    override fun dispose() {
        pool.clear()
    }

    companion object {
        /**
         * 软上限：到这一步先注入「请收敛」提示，模型通常会在下一轮直接给结论。
         */
        private const val SOFT_AGENT_STEPS = 15

        /**
         * 硬上限：到这一步只允许再要一轮总结，之后不再执行工具。
         *
         * 必须保留：模型陷入「改参数重试」的循环（例如反复 kill → 启动 → curl 探活）时，
         * 单轮可以跑到几十轮，既烧 token 也不会自己停下来，只有硬上限能保证终止。
         */
        private const val MAX_AGENT_STEPS = 25

        fun getInstance(project: Project): AgentPoolService =
            project.getService(AgentPoolService::class.java)
    }
}
