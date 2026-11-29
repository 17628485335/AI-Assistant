package com.example.ide.startup

import com.example.ide.context.SystemPromptBuilder
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity

/**
 * IDE 启动 / 项目打开后重建静态提示词缓存。
 *
 * 场景：插件热重载、配置在启动过程中被迁移改写、或上一次进程残留的旧内容，
 * 都可能在首次请求时命中过期缓存。这里显式失效并预热一次，
 * 保证打开项目后第一次对话就用最新的七段提示词。
 */
class SystemPromptCacheWarmer : ProjectActivity {

    override suspend fun execute(project: Project) {
        SystemPromptBuilder.invalidate()
        // 预热：把第一次拼接的开销提前到启动阶段，之后请求直接命中缓存。
        SystemPromptBuilder.build(project = project)
    }
}
