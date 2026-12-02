package com.example.core.tool

/**
 * 当前正在执行的工具调用 id。
 *
 * 工具的 handler 只拿到参数（`Map<String, Any?>`），但有些工具需要知道「我是哪一次调用」：
 * `dispatch_subagent` 用这个 id 作为子代理会话的标识，界面据此把胶囊/卡片与实际会话对上。
 *
 * 用 ThreadLocal 而不是改 handler 签名：工具可能在并发协程里执行（互不干扰的只读工具会并行），
 * 每个线程各自一份，`execute` 进出时成对设置与还原，既不会串号，也不用动全部工具实现。
 */
object ToolCallScope {

    private val current = ThreadLocal<String?>()

    /** 当前线程正在执行的调用 id；不在工具执行期间时为 null。 */
    val callId: String? get() = current.get()

    internal fun <T> withCallId(id: String, block: () -> T): T {
        val previous = current.get()
        current.set(id)
        return try {
            block()
        } finally {
            if (previous == null) current.remove() else current.set(previous)
        }
    }
}
