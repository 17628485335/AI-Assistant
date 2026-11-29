package com.example.ide.tools

import com.example.core.tool.Tool
import com.example.core.tool.ToolContext
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolProvider
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem

class IdeToolContext(
    val project: Project,
    override val tavilyApiKey: String = "",
) : ToolContext
