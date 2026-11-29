package com.example.core.tool

interface ToolProvider {
    fun provide(context: ToolContext): List<Tool>
}
