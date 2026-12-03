package com.example.core.agent

/**
 * 一条需要用户点头的命令。
 *
 * 宿主在执行 `run_command` 之前给出命中原因，agent 先把 [request] 作为事件送出去画卡片，
 * 然后挂起等决定——决定回来之前命令一定没有启动。
 *
 * @param id 一次请求的唯一标识，界面点按钮时用它把决定送回来。
 * @param callId 对应的工具调用 id，卡片要与那条 `run_command` 工具卡对上。
 * @param cwd 执行目录（工具入参里的 `cwd`，未传时为 null）。
 * @param reason 命中哪条危险规则，给用户看的一句说明。
 */
data class CommandApprovalRequest(
    val id: String,
    val callId: String,
    val command: String,
    val cwd: String?,
    val reason: String,
)

/** 用户对一条危险命令的决定。 */
enum class CommandDecision {
    /** 允许执行这一条；同一轮里下一条危险命令仍要重新问。 */
    ALLOW,

    /** 不执行，把结果交给模型，让它换做法或说明做不了。 */
    SKIP,

    /** 不执行，并且中止本轮。 */
    CANCEL,
}

/**
 * 宿主把决定送回 agent 的通道。
 *
 * 每次请求前由 UI 重新安装：agent 是按会话缓存的，上一轮那张卡片对应的 continuation
 * 绝不能留到下一轮再被点一次。默认实现不存在——没有宿主时危险命令一律当作取消。
 */
fun interface CommandApprovalHandler {
    suspend fun decide(request: CommandApprovalRequest): CommandDecision
}
