package com.example.core.session

/**
 * 会话摘要：每个会话一份、可覆写，与 history 分开存放。
 *
 * 拼接提示词时它排在静态规约之后、未摘要历史之前；
 * [anchor] 用来定位「未被摘要的历史」从哪条开始（见 com.example.core.context.HistorySummarizer.cutIndex）。
 */
data class SessionSummary(
    /** 摘要正文；空串表示还没有摘要过。 */
    val summary: String = "",
    /** 未摘要历史的起点指纹；空串表示历史一条都没摘要。 */
    val anchor: String = "",
    val updatedAt: Long = 0L,
)

/**
 * 会话最近一次的上下文用量快照。
 *
 * 只存数字、不存历史：分母 [budgetTokens] 与 [encoding] 在恢复时要按**当前**设置重算——
 * 换了模型或改了上下文窗口，旧的分母就是错的；而 [estimatedTokens] / [measuredTokens]
 * 是按当时那份历史算出来的，历史没变，重启后仍然成立。
 */
data class SessionUsage(
    /** 当前完整上下文（system + 历史 + tools 声明）的本地估算。 */
    val estimatedTokens: Int = 0,
    /** 服务端最后一次 LLM 调用的 prompt_tokens。 */
    val measuredTokens: Int = 0,
    /** 那次调用的 completion_tokens：输出会原样进入历史，属于本轮结束后的上下文。 */
    val measuredCompletionTokens: Int = 0,
    /** 那次请求发出前的估算，用于计算「实测 / 估算」偏差。 */
    val measuredAgainstEstimate: Int = 0,
    /** 当时可用预算，仅在设置读不到时兜底，正常恢复按当前设置重算。 */
    val budgetTokens: Int = 0,
    val encoding: String = "",
    val updatedAt: Long = 0L,
) {
    /** 全零快照等同于「没有量过」：清理历史时写入它，读取时当作 null。 */
    val isEmpty: Boolean get() = estimatedTokens <= 0 && measuredTokens <= 0
}

/**
 * 会话最近一轮的文件变更处理结论（只服务输入框上方那张变更卡片）。
 *
 * 只存「某轮某个文件是保留还是撤销」：待确认列表本身不落盘（撤销要靠改动前的全文，
 * 重启后本来就做不了），但结论落了盘，重开会话时卡片上的「已保留 / 已撤销」不会丢。
 * [round] 用来防止旧结论套到新改动上：轮次对不上时整份当作过期。
 */
data class SessionChangeState(
    /** 结论属于第几轮（1-based 提问序号）；与当前轮对不上就视为过期，不参与渲染。 */
    val round: Int = 0,
    /** 本轮已处理文件：绝对路径 → 是否保留（false = 已撤销）。 */
    val settled: Map<String, Boolean> = emptyMap(),
    val updatedAt: Long = 0L,
) {
    /** 没有任何结论：与「从未处理过」同义。 */
    val isEmpty: Boolean get() = settled.isEmpty()
}

/** 会话存储：消息历史、摘要、用量与界面侧结论各一份，生命周期跟会话走。 */
interface ChatSessionStore : AutoCloseable {
    fun listSessions(): List<SessionMeta>
    fun getActiveSessionId(): String?
    fun setActiveSessionId(sessionId: String?)

    /**
     * 标签栏上处于打开状态的会话 id（顺序即标签顺序）；null 表示从未记录过。
     *
     * 关闭标签只是「收起」，会话还在历史里，重启后要恢复哪些标签就靠这份清单。
     * null 与空列表的区别必须保留：老数据没有这份清单，只能按「全部打开」处理；
     * 空列表表示用户确实一个都不留（实际上至少会留一个空会话，不会真的读到空）。
     */
    fun readOpenSessionIds(): List<String>?

    /** 覆写打开清单：每次增删标签整份覆盖，内容只有几十个 id。 */
    fun writeOpenSessionIds(ids: List<String>)

    fun loadMessages(sessionId: String): List<StoredMessage>
    fun createSession(title: String): SessionMeta

    /**
     * 重命名会话：索引与会话文件头一起更新，
     * 保证索引丢失后按文件重建时标题不会退回旧值。
     */
    fun renameSession(sessionId: String, title: String)

    fun appendMessages(sessionId: String, messages: List<StoredMessage>)
    fun replaceMessages(sessionId: String, messages: List<StoredMessage>)
    fun clearMessages(sessionId: String)
    fun deleteSession(sessionId: String)

    /**
     * 把本轮图片写进会话的图片目录，返回落盘文件名（与 [dataUrls] 一一对应）。
     *
     * 图片不写进 jsonl：一张截图的 base64 就有上百 KB，会话文件会被撑大几倍，
     * 而启动时要把全部会话文件整体解析。文件名取内容指纹，同一张图不会存两份。
     * 写不进去时对应位置为空串，读回时跳过。
     */
    fun saveImages(sessionId: String, dataUrls: List<String>): List<String>

    /**
     * 按 [names] 读回 data URL；文件缺失或认不出的后缀直接跳过。
     *
     * 返回列表可能比入参短：宁可在气泡上少一张图，也不能因为一张坏图把整段历史读不出来。
     */
    fun loadImages(sessionId: String, names: List<String>): List<String>

    /** 读取会话摘要；文件缺失或从未摘要时返回 null。 */
    fun readSummary(sessionId: String): SessionSummary?

    /** 覆写会话摘要：摘要只有一份，后一次压缩会吸进前一份。 */
    fun writeSummary(sessionId: String, summary: SessionSummary)

    /** 读取会话最近一次的上下文用量；从未发过请求（或历史已清空）时返回 null。 */
    fun readUsage(sessionId: String): SessionUsage?

    /** 覆写上下文用量：每个会话只留最近一次，重启后进度环靠它恢复。 */
    fun writeUsage(sessionId: String, usage: SessionUsage)

    /** 读取会话最近一轮的变更处理结论；从未处理过（或轮次已过期）时返回 null。 */
    fun readChangeState(sessionId: String): SessionChangeState?

    /** 覆写变更处理结论：每个会话只留最近一轮，重启后卡片的行状态靠它恢复。 */
    fun writeChangeState(sessionId: String, state: SessionChangeState)

    override fun close() = Unit

    companion object {
        /**
         * 新会话的默认标题。
         *
         * 只在「新建标签页」这一处定义，界面（标签页标题）、持久化（会话头/索引）与
         * 初始化兜底都引用它，避免各处文案不一致。
         */
        const val DEFAULT_TITLE: String = "Empty Chat"
    }
}
