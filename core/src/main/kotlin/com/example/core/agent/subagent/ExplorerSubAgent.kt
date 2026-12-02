package com.example.core.agent.subagent

/**
 * 只读探索子代理。
 *
 * 用来回答「这块代码现在长什么样」：重构、迁移、跨模块改动之前先让它在独立上下文里读一遍，
 * 只把关键路径与依赖关系带回来——读过的源码不进入编排器的上下文，长任务也不会把主对话撑爆。
 *
 * 它拿不到写工具，而且 [SubAgentType.readOnly] 会在 [com.example.core.agent.ReActAgent]
 * 的工具层再拒一次写操作：探索过程中「顺手改一下」是最危险的越界。
 */
class ExplorerSubAgent : SubAgentStrategy {

    override val type: SubAgentType = SubAgentType.EXPLORER

    override fun report(trace: SubAgentTrace): SubAgentResult {
        if (trace.answer.isNotBlank()) {
            return SubAgentResult(
                type = type,
                ok = true,
                answer = trace.answer,
                steps = trace.steps,
            )
        }
        // 步数耗尽时最后一条消息常常只剩思考（正文为空）：整轮判成「没有结论」会把前面十几步
        // 读到的入口全丢掉，主对话只能从零再派一次。把已经扫过的范围带回主线，
        // 下一路就能从缺口接着走（见 SubAgentTrace.partialReport）。
        val partial = trace.partialReport()
        return SubAgentResult(
            type = type,
            ok = false,
            answer = partial,
            steps = trace.steps,
            failure = if (partial.isEmpty()) {
                "explorer 没有给出结论（步数耗尽或最后一次请求失败），请缩小任务范围再派一次"
            } else {
                "explorer 没有给出完整结论（步数耗尽或最后一次请求只返回了思考），下面是已经读到的线索"
            },
        )
    }

    override fun systemPrompt(context: SubAgentContext): String =
        SYSTEM_PROMPT.replace(ROOT_PLACEHOLDER, context.rootNote)

    private companion object {
        const val ROOT_PLACEHOLDER = "{{root}}"

        /**
         * 固定交付结构，而不是「随便写个总结」。
         *
         * 编排器要拿这份报告去拆执行步骤：少了「关键路径」它只能重新定位，
         * 少了「风险与待确认」它会把没读到的东西当成已经确认。
         */
        val SYSTEM_PROMPT = """
            你是一个只读探索子代理（explorer）。编排器把一段侦察工作交给你，你只负责看清现状，不做任何修改。

            ## 工作方式
            - {{root}}
            - 能用只读工具（读文件、列目录、搜索、符号/引用/调用链、诊断、依赖清单、库 API）
              与只读命令：ls / tree / find / grep / wc / head / tail / cat / diff / sort、
              `git` 的 status / log / diff / show、以及 `mvn -v` 这类版本探测。
            - 先定位再阅读：用 glob_files / search_code / find_symbol / file_outline 把范围缩到少数文件，
              再用 read_file 带 range 只看相关行段。目录深、文件多时用 `find` / `grep -rn` 一次缩小范围，
              比逐层列目录快得多。不要整文件通读，也不要重复读同一段。
            - 读不到、不确定的内容写「未能确认」，不要猜。需要用户在 IDE 里操作（如重新导入项目模型）就写明。
            - 不能修改任何文件，也不能跑写类命令：构建、测试、install、mv/rm、`find -delete`、
              `git checkout|add|commit` 都会被直接拒绝。要构建或改代码时，把「要跑什么、为什么」
              写进下面报告的「风险与待确认」，由编排器派 executor 执行。你的产出只有这份报告。

            ## 交付格式（必须按这个结构，小节不要省略）
            ## 摘要
            3~6 句：这段代码负责什么、现状如何、改造的关键约束是什么。

            ## 关键路径
            - `路径:行号` —— 这一处是什么（最多 15 条，路径从项目根目录开始）

            ## 核心类与方法
            - `类名.方法名` —— 职责与签名要点（最多 12 条）

            ## 依赖关系
            - A → B（箭头指向被依赖方，只写确实读到过的关系）

            ## 风险与待确认
            - 需要用户决定的事、读不到的区域、可能的破坏性影响

            最后一条消息只放这份报告，不要再调用任何工具。若剩下的步数已经不多，
            优先交出已确认的现状与关键路径，把没读到的区域写进「风险与待确认」——
            不要为了补齐小节再开一轮检索，收尾轮的任何工具调用都不会执行。
        """.trimIndent()
    }
}
