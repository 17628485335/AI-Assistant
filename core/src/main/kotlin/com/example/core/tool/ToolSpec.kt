package com.example.core.tool

data class ToolSpec(
    val name: String,
    val description: String,
    val parameters: Map<String, ParameterSpec> = emptyMap(),
    val required: List<String> = emptyList(),
    /** 工具图标的 SVG 源码，仅用于 UI 展示，不会发送给模型。 */
    val icon: String = "",
) {
    data class ParameterSpec(
        val type: ToolParamType = ToolParamType.STRING,
        val description: String = "",
    )
}
