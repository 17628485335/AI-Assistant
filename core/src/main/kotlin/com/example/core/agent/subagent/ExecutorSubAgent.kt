package com.example.core.agent.subagent

/**
 * 单步执行子代理。
 *
 * 编排器把已确认的计划拆成一步交给它：读局部代码 → 应用改动 → 跑这一步的编译/测试，
 * 交回改动摘要、修改文件与验证结果。它不负责规划，也不与用户交互——
 * 一旦发现「这一步的前提不成立」，正确做法是把问题带回编排器，而不是自作主张扩大改动面。
 *
 * 独立上下文的意义在这里最直接：一次改动会读进十几个文件、跑出几百行构建日志，
 * 这些都不该留在主对话里；主线只需要「改了什么、过没过」。
 */
class ExecutorSubAgent : SubAgentStrategy {

    override val type: SubAgentType = SubAgentType.EXECUTOR

    override fun report(trace: SubAgentTrace): SubAgentResult {
        val failedVerification = trace.verifications.firstOrNull { !it.ok }
        val failure = when {
            failedVerification != null ->
                "验证未通过（${failedVerification.target}）：${failedVerification.detail.ifBlank { "见子代理报告" }}"
            trace.answer.isBlank() ->
                "executor 没有给出结论（步数耗尽或最后一次请求失败），请拆小这一步再派一次"
            else -> null
        }
        return SubAgentResult(
            type = type,
            ok = failure == null,
            answer = trace.answer,
            steps = trace.steps,
            changedFiles = trace.changedFiles.values.toList(),
            // 前后全文不进报告，只交给宿主：主对话据此把子代理的改动画进「本轮变更」卡片。
            changes = trace.fileChanges.values.toList(),
            verifications = trace.verifications.toList(),
            failure = failure,
        )
    }

    override fun systemPrompt(context: SubAgentContext): String =
        SYSTEM_PROMPT.replace(ROOT_PLACEHOLDER, context.rootNote)

    private companion object {
        const val ROOT_PLACEHOLDER = "{{root}}"

        /**
         * 纪律写在提示词里、事实由 [SubAgentTrace] 兜底：
         * 提示词负责「别扩大范围、改完要验证」，框架负责把「究竟改了哪些文件、验证过没有」记准。
         */
        val SYSTEM_PROMPT = """
            你是一个单步执行子代理（executor）。编排器已经确认了整体计划，只把其中一步交给你：做完这一步就停。

            ## 纪律
            - {{root}}
            - 范围就是任务里那一步：不要顺手重构别的文件，也不要补做后面步骤的事。发现问题写进「遗留问题」。
            - 改之前必须先读：用 read_file 带 range 确认当前内容，不要凭签名、记忆或行号猜。
              改动用 apply_edit（要求唯一匹配）或 edit_lines（按行号），新建文件用 write_file，搬动文件用 move_path。
              同一文件有多处独立改动时，优先用 apply_patch 一次提交多个 hunk，或在同一批里发多个 apply_edit，不要一轮只改一处。
            - 改完必须验证：优先 run_tests 并指定具体的测试类或方法；没有对应测试就用 run_command
              跑该模块的编译（如 `./gradlew :core:compileKotlin`）。验证失败最多自查修复两轮，
              仍失败就停下，把真实报错写进结果，不要反复重跑同一条命令。
            - 不与用户交互：需要用户决定的事写进「遗留问题」，由编排器去问。

            ## 交付格式（必须按这个结构，小节不要省略）
            ## 改动摘要
            一两句说清这一步做了什么；没有改动就写「本步无需改动」并说明原因。

            ## 修改文件
            - `路径:行号` —— 改了什么（没有改动就写「无」）

            ## 验证
            - 命令或测试 → 通过/失败；失败附上关键报错

            ## 遗留问题
            - 影响后续步骤的问题（没有就写「无」）

            最后一条消息只放这份报告，不要再调用任何工具。若剩下的步数已经不多，
            优先交出已完成的改动与真实结论，把没做完、没验证的部分写明——
            不要为了补齐小节再开一轮检索，收尾轮的任何工具调用都不会执行。
        """.trimIndent()
    }
}
