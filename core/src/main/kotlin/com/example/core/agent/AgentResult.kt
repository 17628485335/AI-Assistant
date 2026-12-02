package com.example.core.agent
import com.example.core.message.Message

data class AgentResult(
    val messages: List<Message>,
    val answer: String,
    val steps: Int,
    /** 最后一次 LLM 调用的结束原因（stop / length / tool_calls …），便于排查空回答。 */
    val finishReason: String? = null,
    /**
     * 本轮是被工具主动结束的（如 ask_user）：问题是给用户看的，不是在等模型继续。
     *
     * 这种轮次没有「最终回答」是正常现象，调用方不能当作「模型没回」去提示错误。
     */
    val awaitingUserInput: Boolean = false,
    /**
     * 本轮派出的子代理数。
     *
     * 与 [dispatchRereads] 一起构成「派发性价比」：宿主把它记进日志，
     * 用来回答「简单任务到底有没有在被误派」——不靠在提示词里猜。
     */
    val dispatches: Int = 0,
    /**
     * 本轮被框架强制收尾的原因（null = 正常结束）。
     *
     * 与 [finishReason] 分工：[finishReason] 是最后一次 LLM 调用的结束原因（stop / length …），
     * 而这里回答的是「框架为什么把工具关掉」——判定绕圈、达到步数上限。
     * 界面据此告诉用户原因；不报的话，用户只会看到模型自己写的一句「本轮工具已关闭」，
     * 既不知道是谁关的，也不知道该改什么。
     */
    val stopReason: String? = null,
    /**
     * 派发之后主对话又亲自读了子代理已报告文件的次数。
     *
     * 大于 0 就说明这一派白付了一份上下文：子代理读过的东西又重新进了主对话。
     */
    val dispatchRereads: Int = 0,
)
