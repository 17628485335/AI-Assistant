package com.example.ide.action

import com.example.core.llm.LlmClient
import com.example.core.llm.LlmClients
import com.example.core.llm.LlmConfig
import com.example.core.llm.LlmProtocol
import com.example.core.message.Message
import com.example.ide.chat.ComposerIcons
import com.example.ide.settings.LlmSettings
import com.example.ide.tools.ProcessRunner
import com.example.ide.tools.ToolPaths
import com.example.ide.ui.SvgIcon
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.openapi.vcs.CommitMessageI
import com.intellij.openapi.vcs.VcsDataKeys
import java.nio.file.Path
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap

/**
 * 提交面板工具栏上的「生成提交信息」按钮。
 *
 * 取改动走外部 `git` 进程（与 `git_info` 工具同一套逻辑），不依赖 git4idea：
 * 插件只需要「读 diff + 回填一段文本」，没必要为此绑定 VCS 插件的内部 API。
 *
 * 优先级：暂存区 `git diff --cached` → 工作区 `git diff HEAD` → 未跟踪文件名。
 * 这样「只勾了部分文件」时生成的是勾选内容的描述，而不是整个工作区的。
 *
 * 一次进行中的生成记在 [Running] 里：按钮据此换成「停止」，再点一次就关掉响应体。
 */
class GenerateCommitMessageAction : AnAction(
    "生成提交信息",
    "读取当前改动，让模型生成 Git 提交信息并填入提交框",
    SvgIcon.of(ComposerIcons.SPARKLES, 16),
) {

    private companion object {
        /**
         * 正在生成的项目 → 当前请求的 client。
         *
         * 留着 client 是为了「停止」：取消只能靠 `cancelStream()` 关掉响应体，
         * 光标记一个布尔量的话，阻塞在 socket 读上的线程收不到任何信号。
         */
        val running: MutableMap<Project, LlmClient> = ConcurrentHashMap()

        /** 送给模型的 diff 上限：改动很大时只取开头，成本与延迟都可控。 */
        const val DIFF_MAX_CHARS = 12_000

        /** 旁路请求照样封顶：提交信息只有十几行，不该出现一次长输出。 */
        const val MAX_TOKENS = 700

        const val TEMPERATURE = 0.2

        const val SYSTEM_PROMPT = """你是 Git 提交信息生成器。
规则：
1. 第一行是标题，格式为 `type(scope): 简述`；type 用 feat/fix/refactor/docs/test/chore/build/perf，scope 取改动所在的模块或目录名，看不出明确范围时省略括号。
2. 标题用简体中文，不超过 50 个字符，结尾不加句号，不加「提交信息：」这类前缀。
3. 标题后空一行，再用 `- ` 列出 2~6 条要点，每条一句话，说明改了什么、为什么改；只写改动里能看出来的事实，不要编造。
4. 文件名、类名、方法名等技术名词保留英文原文。
5. 只输出提交信息本身：不要代码块、不要解释、不要额外前后缀。"""
    }

    // 读取提交框的数据键只能在 EDT 上取，update 也固定跑在 EDT。
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun update(e: AnActionEvent) {
        val project = e.project
        // 只在提交面板里出现：拿不到提交消息控件说明当前不在提交上下文。
        val inCommitPanel = e.getData(VcsDataKeys.COMMIT_MESSAGE_CONTROL) != null
        val generating = project != null && project in running
        e.presentation.isEnabledAndVisible = project != null && inCommitPanel
        // 生成中不再禁用按钮：此时它承担的是「停止」，禁用等于把唯一的出口也拿掉。
        e.presentation.text = if (generating) "停止生成" else "生成提交信息"
        e.presentation.description =
            if (generating) "停止本次生成，已生成的内容不会被填入提交框" else "读取当前改动，让模型生成 Git 提交信息并填入提交框"
        e.presentation.icon = SvgIcon.of(if (generating) ComposerIcons.STOP else ComposerIcons.SPARKLES, 16)
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        // 已经有一份在跑：这次点击是「停止」。只关掉响应体，不动提交框——
        // 半截的提交信息没有任何价值，写进去反而要用户自己删。
        running[project]?.let { client ->
            client.cancelStream()
            return
        }
        val control = e.getData(VcsDataKeys.COMMIT_MESSAGE_CONTROL) ?: return

        val profile = LlmSettings.getInstance().settings.getActiveModel()
        if (profile.apiKey.isBlank()) {
            notify(project, "请先在设置中配置模型 API Key", NotificationType.WARNING)
            return
        }

        val client = LlmClients.create(
            LlmConfig(
                baseUrl = profile.baseUrl,
                apiKey = profile.apiKey,
                model = profile.name,
                temperature = TEMPERATURE,
                maxTokens = MAX_TOKENS,
                protocol = LlmProtocol.fromId(profile.protocol),
            ),
        )
        // 先登记再排队：update 由 EDT 轮询，登记之后按钮下一次刷新就变成「停止」。
        running[project] = client

        object : Task.Backgroundable(project, "生成提交信息", true) {
            override fun run(indicator: ProgressIndicator) {
                val generated = runCatching { generate(project, client, indicator) }
                    .getOrElse { error ->
                        if (error is CancellationException || indicator.isCanceled) return
                        notify(
                            project,
                            "生成提交信息失败：${error.message ?: error.javaClass.simpleName}",
                            NotificationType.ERROR,
                        )
                        return
                    }
                if (generated.isBlank()) {
                    if (!indicator.isCanceled) {
                        notify(project, "生成提交信息失败：模型没有返回可用内容", NotificationType.WARNING)
                    }
                    return
                }
                // 填之前再确认一次：取消可能发生在「内容已拿到、还没回填」这一瞬。
                if (indicator.isCanceled) return
                ApplicationManager.getApplication().invokeLater {
                    // 提交框的现有内容由生成结果取代：用户点这个按钮就是要一段完整的提交信息，
                    // 追加在草稿后面会得到两份标题，提交时还得自己删。
                    control.setCommitMessage(generated)
                }
            }

            override fun onFinished() {
                running.remove(project)
            }
        }.queue()
    }

    /**
     * 取改动 → 生成 → 清理成可直接提交的纯文本。
     *
     * [client] 由调用方创建并登记：停止按钮拿到的必须是同一个实例，
     * 否则 `cancelStream()` 关不掉这里正在读的那条连接。
     */
    private fun generate(
        project: Project,
        client: LlmClient,
        indicator: ProgressIndicator,
    ): String {
        val dir = ToolPaths.root(project)
        val diff = collectChanges(dir)
        if (diff.isBlank()) throw IllegalStateException("当前没有可提交的改动")
        indicator.checkCanceled()

        // 最近几条标题只用来对齐风格（type/scope 的写法、中文还是英文），不要求照抄内容。
        val recent = git(dir, listOf("git", "--no-pager", "log", "-8", "--pretty=format:%s"))
        indicator.checkCanceled()

        val response = client.chat(
            listOf(
                Message.system(SYSTEM_PROMPT),
                Message.user(buildUserPrompt(diff, recent)),
            ),
        )
        return cleanCommitMessage(response.content)
    }

    /** 暂存区优先，其次工作区，最后至少给出未跟踪文件名。 */
    private fun collectChanges(dir: Path): String {
        val staged = git(dir, listOf("git", "--no-pager", "diff", "--cached", "--no-color", "--unified=2"))
        if (staged.isNotBlank()) return staged
        val worktree = git(dir, listOf("git", "--no-pager", "diff", "HEAD", "--no-color", "--unified=2"))
        if (worktree.isNotBlank()) return worktree
        return git(dir, listOf("git", "--no-pager", "status", "--porcelain=v1"))
    }

    private fun git(dir: Path, command: List<String>): String {
        val result = ProcessRunner.run(dir, command, 20_000, 400_000)
        if (result.exitCode != 0) {
            val reason = result.output.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
            throw IllegalStateException(reason?.ifEmpty { null } ?: "git 执行失败（exit=${result.exitCode}）")
        }
        val output = result.output
        return if (output.length > DIFF_MAX_CHARS) {
            output.take(DIFF_MAX_CHARS) + "\n... [改动过大，已截断]"
        } else {
            output
        }
    }

    private fun buildUserPrompt(diff: String, recent: String): String = buildString {
        if (recent.isNotBlank()) {
            appendLine("仓库最近的提交标题（仅用于对齐风格，不要照抄内容）：")
            appendLine(recent.trimEnd())
            appendLine()
        }
        appendLine("本次改动：")
        append(diff)
    }

    /** 模型偶尔会整段套上代码块或加前缀，这里统一收敛成可直接提交的纯文本。 */
    private fun cleanCommitMessage(raw: String): String {
        var text = raw.trim()
        if (text.startsWith("```")) {
            text = text.lineSequence().drop(1).joinToString("\n")
            if (text.trimEnd().endsWith("```")) text = text.trimEnd().removeSuffix("```")
        }
        return text.lines()
            .joinToString("\n") { it.trimEnd() }
            .trim()
            .removePrefix("提交信息：")
            .removePrefix("提交信息:")
            .trim()
    }

    private fun notify(project: Project, message: String, type: NotificationType) {
        ApplicationManager.getApplication().invokeLater {
            NotificationGroupManager.getInstance()
                .getNotificationGroup("Praxis")
                .createNotification(message, type)
                .notify(project)
        }
    }
}