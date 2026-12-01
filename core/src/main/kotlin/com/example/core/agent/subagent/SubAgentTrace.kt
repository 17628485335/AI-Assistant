package com.example.core.agent.subagent

import com.example.core.agent.AgentStreamEvent
import com.example.core.tool.ToolFileChange
import com.google.gson.JsonParser

/**
 * 子代理执行过程的机器可读记账。
 *
 * 为什么自己记账：子代理的完整上下文（读过的源码、跑过的日志）在派发结束时就丢掉，
 * 只留下一段自述。而「改了哪些文件、验证过没有」是编排器决定下一步的唯一依据，
 * 不能只信模型的措辞——这里从工具调用的参数与回执里反解出来。
 *
 * 依赖现有工具的固定文案：`apply_edit` / `edit_lines` 成功后会给出 `位置：路径:行号`，
 * `run_tests` 的汇总行形如「结果：N 个测试，通过 P，失败 F」。
 * 改那些工具的返回文案时要同步这里，否则改动/验证会悄悄记成空。
 */
class SubAgentTrace internal constructor(val type: SubAgentType) {

    var answer: String = ""
        private set
    var steps: Int = 0
        private set

    /** 路径 → 带行号的引用；只写路径的工具（write_file）先记路径，拿到行号再原地升级。 */
    val changedFiles = LinkedHashMap<String, String>()

    /**
     * 路径 → 执行前后全文（绝对路径）。
     *
     * [changedFiles] 只够给编排器写报告；主对话要画 diff、要撤销，必须拿到改动前后的内容。
     * 子代理散场后宿主没地方再取「改之前」，所以这份快照只能在工具执行处截（见 `watchFileChanges`）。
     */
    val fileChanges = LinkedHashMap<String, ToolFileChange>()

    /** 同一目标重跑时只保留最后一次：验证结果看的是「最后过没过」。 */
    val verifications = ArrayList<SubAgentResult.Verification>()

    /**
     * 已发起、还没回执的写操作（callId → 参数里的路径）。
     *
     * 不能一见调用参数就记账：写失败（补丁不匹配、路径不存在）时文件根本没变，
     * 记进去会让编排器以为已经改完。
     */
    private val pendingWrites = HashMap<String, List<String>>()

    internal fun record(event: AgentStreamEvent) {
        when (event) {
            is AgentStreamEvent.ToolCallStarted -> markTarget(event.callId, event.name, event.arguments)
            is AgentStreamEvent.ToolExecuted -> recordResult(event)
            is AgentStreamEvent.Complete -> {
                answer = event.result.answer
                steps = event.result.steps
            }
            else -> Unit
        }
    }

    /** 写类工具调用开始：先按参数记下目标路径，等回执成功才真正入账。 */
    private fun markTarget(callId: String, name: String, arguments: String) {
        if (name !in WRITE_TOOLS) return
        val args = runCatching { JsonParser.parseString(arguments).asJsonObject }.getOrNull() ?: return
        val paths = listOf("path", "to")
            .mapNotNull { key -> args.get(key)?.takeIf { it.isJsonPrimitive }?.asString?.trim() }
            .filter { it.isNotEmpty() }
        if (paths.isNotEmpty()) pendingWrites[callId] = paths
    }

    private fun recordResult(event: AgentStreamEvent.ToolExecuted) {
        if (event.name in WRITE_TOOLS) {
            val paths = pendingWrites.remove(event.callId).orEmpty()
            if (event.ok) {
                paths.forEach { if (it !in changedFiles) changedFiles[it] = it }
                upgradePositions(event.content)
            }
        }
        // 与 changedFiles 独立：那份靠参数与回执文案反解，这份是写工具自带的前后快照。
        recordFileChanges(event.changes)
        verificationOf(event)?.let { fresh ->
            verifications.removeAll { it.target == fresh.target }
            verifications += fresh
        }
    }

    /**
     * 同一个文件改多次时压成一条：before 取最早（撤销要回到最初），after 取最新（diff 要显示最终态）。
     *
     * 不合并会让界面按每次写工具各算一遍 diff，行数越改越多，撤销还会跳过中间那次改动。
     */
    private fun recordFileChanges(incoming: List<ToolFileChange>) {
        incoming.forEach { fresh ->
            val previous = fileChanges[fresh.path]
            fileChanges[fresh.path] = if (previous == null) fresh else fresh.copy(before = previous.before)
        }
    }

    /** 回执里的 `位置：路径:行号` 用来把「只有路径」的条目升级成可跳转的引用。 */
    private fun upgradePositions(content: String) {
        POSITION.findAll(content).forEach { match ->
            val path = match.groupValues[1]
            val line = match.groupValues[2]
            val keys = changedFiles.keys.filter { it == path || it.endsWith("/$path") }
            if (keys.isEmpty()) changedFiles[path] = "$path:$line"
            keys.forEach { changedFiles[it] = "$path:$line" }
        }
    }

    /**
     * 这次调用是不是一次「验证」。
     *
     * 只收两类：`run_tests`，以及命令里带构建/测试工具名的 `run_command`。
     * 其余命令（ls、cat、curl）执行成功也不足以证明改动是对的，记进来反而会误导编排器。
     */
    private fun verificationOf(event: AgentStreamEvent.ToolExecuted): SubAgentResult.Verification? {
        val args = runCatching { JsonParser.parseString(event.arguments).asJsonObject }.getOrNull()
        fun arg(key: String): String =
            args?.get(key)?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()

        return when (event.name) {
            "run_tests" -> {
                val target = arg("target").ifBlank { "全量测试" }
                // run_tests 无论成败都以成功返回（结果正文里带汇总），所以这里还要读正文。
                SubAgentResult.Verification(target, event.ok && testsPassed(event.content), excerpt(event.content, event.ok))
            }
            "run_command" -> {
                val command = arg("command").lineSequence().firstOrNull()?.trim().orEmpty()
                if (BUILD_MARKERS.none { it in command.lowercase() }) {
                    null
                } else {
                    SubAgentResult.Verification(
                        command.ifBlank { "命令" },
                        event.ok,
                        excerpt(event.content, event.ok),
                    )
                }
            }
            else -> null
        }
    }

    /** 测试是否通过：run_tests 即使有失败用例也返回 ok=true，失败信息只写在正文里。 */
    private fun testsPassed(content: String): Boolean =
        !TEST_FAILURE.containsMatchIn(content) &&
            "没有解析到测试报告" !in content &&
            "未收集到任何用例" !in content

    /**
     * 验证结果的关键几行。
     *
     * 通过时取开头（通常是汇总行），失败时优先挑报错行——失败日志的有用信息在结尾，
     * 而整段贴回来会和子代理自己的回答重复计费。
     */
    private fun excerpt(content: String, ok: Boolean): String {
        val lines = content.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.isEmpty()) return if (ok) "无输出" else ""
        val picked = if (ok) {
            lines.take(2)
        } else {
            lines.filter { line -> ERROR_MARKERS.any { it in line.lowercase() } }.ifEmpty { lines.takeLast(4) }
        }
        return picked.joinToString(" / ").take(DETAIL_CHARS)
    }

    private companion object {
        /** 会改动工作区的工具：只有它们才可能让 changedFiles 变长。 */
        val WRITE_TOOLS = setOf(
            "apply_edit", "edit_lines", "write_file", "apply_patch",
            "delete_path", "move_path", "rename_symbol",
        )

        /** 构建/测试命令的特征词：命中才算一次验证。 */
        val BUILD_MARKERS = listOf(
            "gradlew", "gradle", "mvn", "mvnw", "javac", "go build", "go test",
            "npm test", "pnpm test", "yarn test", "pytest", "tsc", "cargo test", "dotnet test",
        )

        /** 失败日志里值得带回来的行。 */
        val ERROR_MARKERS = listOf("error", "failed", "failure", "exception", "失败", "错误", "cannot")

        /** 汇总行里的失败计数，如「失败 2」「错误 1」。 */
        val TEST_FAILURE = Regex("""(失败|错误)\s*[1-9]\d*""")

        /** 回执里的机器可读位置（见 `ApplyEditTool.position`）。 */
        val POSITION = Regex("""位置：(\S+):(\d+)""")

        private const val DETAIL_CHARS = 240
    }
}
