package com.example.core.agent.subagent

/**
 * 一次派发的输入。
 *
 * 子代理拿不到编排器的对话历史：查过什么、改过什么、用户确认了什么，**一概不会传下去**。
 * 所以 [context] 与 [files] 不是润色用的可选信息，而是唯一的前提来源——
 * 省掉它们，子代理只能从项目根目录重新摸索一遍，等于把已经付过的探索成本再付一次。
 */
data class SubAgentRequest(
    val type: SubAgentType,
    /** 这一步要做完什么：范围、边界、产出要求。 */
    val task: String,
    /** 已确认的结论：explorer 的关键路径、用户的确认、上一轮的报错。 */
    val context: String = "",
    /** 相关文件/目录：子代理从这里开始定位，省去整项目搜索。 */
    val files: List<String> = emptyList(),
    /** 验证方式（executor）：如 `./gradlew :core:compileKotlin` 或具体的测试类名。 */
    val verify: String = "",
    /** 计划步骤标识（executor）：如 `3/7 抽出 LlmClient 接口`，写进提示词防止越界。 */
    val step: String = "",
) {

    /** 子代理的首条 user 消息：把上述前提拼成一段自包含的任务说明。 */
    fun prompt(): String = buildString {
        append("## 任务\n").append(task.trim()).append('\n')
        if (step.isNotBlank()) append("\n## 计划位置\n").append(step.trim()).append('\n')
        if (context.isNotBlank()) append("\n## 已知结论\n").append(context.trim()).append('\n')
        if (files.isNotEmpty()) {
            append("\n## 相关文件\n")
            files.forEach { append("- ").append(it).append('\n') }
        }
        if (verify.isNotBlank()) append("\n## 验证要求\n").append(verify.trim()).append('\n')
    }.trimEnd()
}
