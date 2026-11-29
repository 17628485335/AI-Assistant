package com.example.core.tool

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

data class Tool(
    val spec: ToolSpec,
    val handler: (Map<String, Any?>) -> String,
) {
    fun execute(argumentsJson: String): ToolResult = try {
        val args = gson.fromJson<Map<String, Any?>>(argumentsJson, MAP_TYPE) ?: emptyMap()
        ToolResult(true, handler(args))
    } catch (e: Exception) {
        ToolResult(false, "Tool '${spec.name}' failed: ${e.message}")
    }

    companion object {
        private val gson = Gson()
        private val MAP_TYPE = object : TypeToken<Map<String, Any?>>() {}.type

        inline fun <reified C : Any> of(
            noinline handler: (Map<String, Any?>) -> String,
        ): Tool {
            val meta = C::class.java.getAnnotation(ToolMeta::class.java)
                ?: error("${C::class.java.simpleName} 缺少 @ToolMeta 注解")
            val spec = ToolSpec(
                name = meta.name,
                description = meta.description,
                parameters = meta.params.associate { param ->
                    param.name to ToolSpec.ParameterSpec(param.type, param.description)
                },
                required = meta.params.filter { it.required }.map { it.name },
                icon = meta.icon,
            )
            return Tool(spec, handler)
        }
    }
}
