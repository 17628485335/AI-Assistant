package com.example.core.tool

@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class ToolMeta(
    val name: String,
    val description: String,
    /**
     * 工具图标的 SVG 源码，约定 24×24 viewBox、颜色使用 currentColor，
     * 便于 UI 在浅色/深色主题下跟随前景色渲染。留空时回退到默认图标。
     */
    val icon: String = "",
    val params: Array<ToolParam> = [],
)
