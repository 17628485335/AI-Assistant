package com.example.ide.tools

import com.example.core.agent.subagent.SubAgentDispatcher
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
    override val searchApiKey: String = "",
    /**
     * 子代理派发器：只有真的装配了模型客户端的 agent 才有。
     *
     * 工具表按 agent 实例静态注册（见 `AgentPoolService`），它必须在构造工具时就绪；
     * 为 null 时不注册 `dispatch_subagent`，避免出现「工具在、却永远执行不了」的坑。
     */
    val subAgents: SubAgentDispatcher? = null,
) : ToolContext
