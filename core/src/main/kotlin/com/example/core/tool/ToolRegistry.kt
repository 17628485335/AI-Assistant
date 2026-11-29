package com.example.core.tool

import java.util.ServiceLoader

class ToolRegistry {

    private val tools = linkedMapOf<String, Tool>()

    fun register(spec: ToolSpec, handler: (Map<String, Any?>) -> String) {
        tools[spec.name] = Tool(spec, handler)
    }

    fun register(tool: Tool) {
        tools[tool.spec.name] = tool
    }

    fun autoRegister(context: ToolContext) {
        ServiceLoader.load(ToolProvider::class.java, ToolProvider::class.java.classLoader)
            .flatMap { it.provide(context) }
            .forEach { register(it) }
    }

    fun specs(): List<ToolSpec> = tools.values.map { it.spec }

    fun all(): List<Tool> = tools.values.toList()

    fun execute(name: String, argumentsJson: String): ToolResult =
        tools[name]?.execute(argumentsJson) ?: ToolResult(false, "Unknown tool: $name")
}
