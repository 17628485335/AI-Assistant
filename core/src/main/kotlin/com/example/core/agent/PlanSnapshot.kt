package com.example.core.agent

/**
 * 计划的审批状态。
 *
 * 从 [ReActAgent] 内部提升成公开类型，是为了让它能被落盘：会话层只认 [id] 字符串，
 * 重启后按同一套取值还原。两侧各写一份 "pending" 字面量迟早会漂移，
 * 而闸门判错只会往两个方向出错——要么白问一遍，要么放过抢跑。
 */
enum class PlanApproval(val id: String) {
    /** 没有计划，或计划已跑完：闸门不介入，用户随口一句「改个 typo」不会被拦。 */
    NONE("none"),

    /** 计划刚写出、用户还没回应：这段时间里任何写操作都不执行。 */
    PENDING("pending"),

    /** 用户已回应过这份计划：写操作放行，勾进度继续执行仍属于同一份计划。 */
    APPROVED("approved"),
    ;

    companion object {
        /** 认不出的值一律当「没有计划」：旧数据或手改过的文件不能把闸门锁死。 */
        fun fromId(raw: String?): PlanApproval = entries.firstOrNull { it.id == raw?.trim() } ?: NONE
    }
}

/**
 * 编排器状态的可恢复快照：计划正文 + 审批状态 + 探索标记。
 *
 * 由会话层落盘（见 `SessionPlan`），重建 agent 时传回 [ReActAgent]，让「待确认」
 * 「已确认」「探索完还没规划」这三个跨请求事实不再随实例消失。
 *
 * step 进度就在 [items] 里（`[ ] / [~] / [x] / [-]`）：条目数与去掉标记的正文都由它现算，
 * 不另存派生值——两份数据一旦对不上，恢复后的闸门就会判错。
 */
data class PlanSnapshot(
    /** `todo_write` 的原始 items（每行一项，含状态标记）；空串 = 没有计划。 */
    val items: String = "",
    val approval: PlanApproval = PlanApproval.NONE,
    /** explorer 已返回、结论还没写成计划。 */
    val exploredSincePlan: Boolean = false,
) {
    /** 什么都不用恢复：与「全新的 agent」同义。 */
    val isEmpty: Boolean
        get() = items.isBlank() && approval == PlanApproval.NONE && !exploredSincePlan
}
