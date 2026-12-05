package com.example.core.agent.subagent

/** 只读子代理唯一放开的命令工具：命令级只读判定由宿主提供（见 [SubAgentContext]）。 */
internal const val RUN_COMMAND_TOOL = "run_command"

/**
 * 子代理类型：一次派发能拿到哪些工具、能跑多少步、能不能改文件、要交回什么产出。
 *
 * 选型即策略：编排器只传一个 `type`，具体行为由 [SubAgentDispatcher] 里的映射表决定。
 * 新增一类子代理（如 planner）只需在这里加一个枚举项并登记对应策略，工具表与提示词一并就位。
 *
 * 各类型工具名单的共同取舍：
 * - 不含 `dispatch_subagent`：子代理不能再派子代理，否则一次派发就能递归出无限工作；
 * - 不含 `ask_user`：子代理看不到用户，提问必须由编排器发起——它结束的是编排器的那一轮；
 * - 不含 `todo_write`：计划是编排器的进度锚点，子代理改它会让两边的计划互相覆盖；
 * - 不含 `memory_write`：值不值得写进长期记忆要看跨会话上下文，子代理只看到一步。
 */
enum class SubAgentType(
    val id: String,
    val label: String,
    /** 一句话说明，拼进 `dispatch_subagent` 的 type 参数说明里，供编排器选型。 */
    val hint: String,
    val allowedTools: Set<String>,
    /** 硬上限：null = 不限（步数只由软上限的收敛提示约束）。 */
    val maxSteps: Int?,
    val softSteps: Int,
    /** true = 只读：即使工具名单被配置改宽，[com.example.core.agent.ReActAgent] 也会在工具层拒掉写操作。 */
    val readOnly: Boolean,
) {

    /** 只读探索：摸清现状，不做任何修改；`run_command` 只放行只读命令（守卫由宿主提供）。 */
    EXPLORER(
        id = "explorer",
        label = "探索",
        hint = "只读探索：关键路径、核心类/方法、依赖关系与摘要",
        allowedTools = setOf(
            "read_file", "list_directory", "glob_files", "search_code",
            "find_symbol", "file_outline", "find_references", "call_hierarchy",
            "read_diagnostics", "list_tests", "project_dependencies", "library_api",
            "archive_inspect", "git_info", "read_log", "read_image", "web_search", "fetch_url",
            // 只读命令：不放开它，大范围扫描就只能退回主对话里自己 grep，
            // 子代理反而省不下上下文。逐步判定见宿主的只读命令守卫。
            RUN_COMMAND_TOOL,
        ),
        maxSteps = null,
        softSteps = 8,
        readOnly = true,
    ),

    /** 单步执行：读局部代码 → 应用改动 → 跑这一步相关的编译/测试。 */
    EXECUTOR(
        id = "executor",
        label = "执行",
        hint = "单步执行：读局部代码 → 应用改动 → 验证，返回改动摘要/修改文件/验证结果",
        allowedTools = setOf(
            "read_file", "list_directory", "glob_files", "search_code",
            "find_symbol", "file_outline", "find_references", "call_hierarchy",
            "read_diagnostics", "list_tests", "project_dependencies", "library_api",
            "archive_inspect",
            "apply_edit", "edit_lines", "write_file", "apply_patch",
            "delete_path", "move_path", "rename_symbol",
            "run_command", "run_tests", "list_run_configurations", "run_configuration",
        ),
        maxSteps = null,
        softSteps = 12,
        readOnly = false,
    ),
    ;

    companion object {
        /** 参数里的 type 值：大小写不敏感、忽略前后空白；认不出时返回 null，由调用方给可选值。 */
        fun fromId(raw: String?): SubAgentType? =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) }

        /**
         * 参数里的 type → 实际类型；缺省或空白一律按 [EXPLORER] 处理。
         *
         * 必须是「缺省即 explore」而不是「缺省即报错」：模型会漏传这个唯一必填的选型参数，
         * 而一次漏传就让整轮派发作废的代价是白烧一轮（它还常常自认为传了 type，只会原样重试）。
         * 兜底选只读探索：最坏结果是「多探索一次」，不会变成「没确认就改动工作区」。
         *
         * 认不出非空的 type 时仍返回 null——写错值要报错给人（和模型）看，不能悄悄换类型。
         */
        fun resolve(raw: String?): SubAgentType? =
            if (raw.isNullOrBlank()) EXPLORER else fromId(raw)

        /** 报错/说明文案里的可选值，如 `explorer|executor`。 */
        val ids: String get() = entries.joinToString("|") { it.id }

        /** 拼进工具说明的选型提示。 */
        fun describe(): String = entries.joinToString("；") { "${it.id}：${it.hint}" }
    }
}
