package com.example.core.llm

import java.util.Locale

/**
 * 一次「即将重试」的通知，只给界面显示进度用，不参与请求逻辑。
 *
 * 在每一次退避等待**开始之前**发出：界面收到它，就意味着这次请求已经失败过一次，
 * 并且接下来会等 [delayMillis] 再重发。首个请求就成功时不会产生任何通知。
 */
data class LlmRetryNotice(
    /** 第几次重试（1 起）。 */
    val attempt: Int,
    /** 这一轮最多重试几次，用于显示「（2/4）」。 */
    val maxAttempts: Int,
    /** 即将等待的时间；服务端给了 Retry-After 时是它的值。 */
    val delayMillis: Long,
    /** 一句话原因，如「连接失败」「请求被限流（HTTP 429）」。 */
    val reason: String,
) {
    /** 状态行文案：「连接失败，2 秒后重试（2/4）」。 */
    fun describe(): String = "$reason，${waitText()}后重试（$attempt/$maxAttempts）"

    /** 500ms 这种短等待说「毫秒」比「0.5 秒」更好读。 */
    private fun waitText(): String =
        if (delayMillis < 1_000) {
            "$delayMillis 毫秒"
        } else {
            val seconds = delayMillis / 1000.0
            val text = if (seconds % 1.0 == 0.0) {
                seconds.toInt().toString()
            } else {
                String.format(Locale.ROOT, "%.1f", seconds)
            }
            "$text 秒"
        }
}
