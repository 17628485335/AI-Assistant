package com.example.core.tool

import java.util.ServiceLoader

class ToolRegistry {

    private val tools = linkedMapOf<String, Tool>()

    /**
     * 简化注册：handler 返回 `String` 或 [ToolOutput] 均可，与 [Tool.of] 的约定一致。
     * 需要带图或结束本轮的注册方仍可直接构造 [Tool]。
     */
    fun register(spec: ToolSpec, handler: (Map<String, Any?>) -> Any) {
        tools[spec.name] = Tool(spec) { args ->
            when (val output = handler(args)) {
                is ToolOutput -> output
                else -> ToolOutput(output.toString())
            }
        }
    }

    fun register(tool: Tool) {
        tools[tool.spec.name] = tool
    }

    /**
     * 按名字移除工具：只给「注册后按模式裁剪」用。
     *
     * 典型场景是只读模式不暴露写记忆——留在工具列表里它也会被 runTool 拦，
     * 白白多一条工具声明的 token，还可能诱发模型「换个参数再试」。
     */
    fun unregister(name: String) {
        tools.remove(name)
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
