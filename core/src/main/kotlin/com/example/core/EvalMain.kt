package com.example.core
import com.example.core.agent.Agent
import com.example.core.agent.ReActAgent
import com.example.core.llm.LlmConfig
import com.example.core.llm.OpenAiLlmClient
import com.example.core.tool.ToolRegistry

fun main(args: Array<String>) {
    val prompt = args.firstOrNull() ?: run {
        println("用法: EvalMain <prompt>")
        return
    }

    val apiKey = System.getenv("LLM_API_KEY")
    if (apiKey.isNullOrBlank()) {
        println("请先设置环境变量 LLM_API_KEY")
        return
    }
    val baseUrl = System.getenv("LLM_BASE_URL") ?: "https://api.openai.com/v1"
    val model = System.getenv("LLM_MODEL") ?: "gpt-4o-mini"

    val client = OpenAiLlmClient(LlmConfig(baseUrl, apiKey, model))
    val agent: Agent = ReActAgent(client, ToolRegistry())

    println("> $prompt")
    val result = agent.run(prompt, onToken = { print(it) })
    println("\n\n[steps=${result.steps}]")
}
