package com.example.core.agent.subagent

import com.example.core.tool.ToolFileChange

/**
 * 子代理交回编排器的结果。
 *
 * [answer] 是子代理自己写的结论文本；[changedFiles] 与 [verifications] 是框架从工具流水里
 * 反解出来的**机器可读事实**，两者冲突时以事实为准：模型会说「已修复」，
 * 但只有真的落到文件、且编译/测试真的跑过了才算数。
 *
 * 这份结果就是子代理留给主对话的全部：它读过的源码、跑过的日志在派发结束时就随上下文一起丢弃，
 * 所以 [answer] 必须自包含——编排器只看这段文本就要能决定下一步。
 */
data class SubAgentResult(
    val type: SubAgentType,
    val ok: Boolean,
    val answer: String = "",
    val steps: Int = 0,
    /** 实际改动的文件（`路径` 或 `路径:行号`），按首次出现顺序。 */
    val changedFiles: List<String> = emptyList(),
    /**
     * 实际改动的前后全文（绝对路径 → 快照），给宿主画 diff / 撤销用。
     *
     * 与 [changedFiles] 的分工：前者是给编排器模型看的报告，后者是给界面看的事实。
     * 两者都**不**渲染进 [render]——全文一旦进了工具结果，下次请求就得为它付一遍 token。
     */
    val changes: List<ToolFileChange> = emptyList(),
    val verifications: List<Verification> = emptyList(),
    /** 未完成的原因（派发被拒、子代理没给结论、异常）；ok=true 时为 null。 */
    val failure: String? = null,
) {

    /** 一次验证动作：跑了什么、过没过、关键的那几行。 */
    data class Verification(val target: String, val ok: Boolean, val detail: String)

    /**
     * 交给编排器的文本。
     *
     * 头部先把「成没成、几步」说死：编排器要看的是这一步能不能接着往下走，
     * 不是子代理的执行过程。改动文件与验证单列成机器可读的清单，
     * 免得模型在自然语言里挑数字（挑错就会把「验证通过」记成另一条命令）。
     */
    fun render(): String = buildString {
        append("[子代理 ").append(type.id).append("] ")
        append(if (ok) "完成" else "未完成")
        append(" · ").append(steps).append(" 步\n")
        failure?.let { append("失败原因：").append(it).append('\n') }
        if (answer.isNotBlank()) append('\n').append(answer.trim()).append('\n')
        if (changedFiles.isNotEmpty()) {
            append("\n改动文件（").append(changedFiles.size).append("）：\n")
            changedFiles.forEach { append("- ").append(it).append('\n') }
        }
        if (verifications.isNotEmpty()) {
            append("\n验证（框架记录）：\n")
            verifications.forEach {
                append("- ").append(it.target).append(" → ").append(if (it.ok) "通过" else "未通过")
                if (it.detail.isNotBlank()) append("（").append(it.detail).append("）")
                append('\n')
            }
        }
        // 撞上步数上限：这一路的范围本身就超标了，得让编排器知道。
        // 不说这句，它只会按同样的粒度去切下一路：实测三个 explorer 全部 12/12 步、
        // 报告都是在收尾时被截断的，看着「完成」实际没扫完。
        // 上限为 null（不限）时永远不会「撞上」，这段提示不出现。
        val cap = type.maxSteps
        if (cap != null && steps >= cap) {
            append("\n注意：已达到步数上限（").append(cap).append(" 步），本轮是在收尾时被截断的，")
            append("扫描范围可能没有覆盖完。下一路请给出 3~5 个具体入口文件，或把已确认的结论写进 context，从缺口继续。\n")
        }
        if (ok && type == SubAgentType.EXECUTOR) {
            if (changedFiles.isEmpty()) append("\n注意：没有检测到文件改动。\n")
            if (verifications.isEmpty()) append("\n注意：没有检测到验证动作（未跑编译/测试），改动未经验证。\n")
        }
    }.trimEnd()

    companion object {
        fun failed(type: SubAgentType, reason: String, steps: Int = 0): SubAgentResult =
            SubAgentResult(type = type, ok = false, steps = steps, failure = reason)
    }
}
