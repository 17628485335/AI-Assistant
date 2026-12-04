package com.example.core.agent

import com.example.core.llm.CANCELED_MESSAGE
import com.example.core.llm.LlmClient
import com.example.core.llm.LlmResponse
import com.example.core.llm.LlmStreamEvent
import com.example.core.message.Message
import com.example.core.message.ToolCall
import com.example.core.tool.ToolSpec
import com.example.core.tool.ToolRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * 用户点停止必须立刻生效。
 *
 * 这两条用例锁的是「停止按钮无响应」的两个成因：
 * 1. 请求已经发出、一个 token 都还没回——此时没有任何事件可检查，只能靠取消时关流；
 * 2. 工具刚跑完——循环的下一步不能再发一次请求。
 */
class ReActAgentCancelTest {

    /**
     * 模拟「发出请求后卡住」的客户端。
     *
     * 真实客户端靠关掉响应体把自己从 socket 读上叫醒，这里用闸门代替：
     * [cancelStream] 放行闸门，随后按真实行为抛取消异常。
     */
    private class StallingClient : LlmClient {
        val started = CountDownLatch(1)
        private val released = CountDownLatch(1)
        @Volatile
        private var canceled = false
        var callCount = 0

        override fun cancelStream() {
            canceled = true
            released.countDown()
        }

        override fun chat(
            messages: List<Message>,
            tools: List<ToolSpec>,
            onToken: (String) -> Unit,
        ): LlmResponse = error("ReActAgent 应走 chatStream")

        override fun chatStream(messages: List<Message>, tools: List<ToolSpec>): Flow<LlmStreamEvent> = flow {
            callCount++
            started.countDown()
            // 一个 token 都不吐：等首个 token 的那几十秒，界面上没有任何事件可轮询取消。
            released.await(10, TimeUnit.SECONDS)
            if (canceled) throw CancellationException(CANCELED_MESSAGE)
            emit(LlmStreamEvent.Token("迟到的 token"))
            emit(LlmStreamEvent.Complete(LlmResponse("迟到的 token")))
        }
    }

    /** 工具执行期间被取消：本轮不再继续，也不该再发下一次请求。 */
    private class ToolThenAnswerClient : LlmClient {
        var callCount = 0

        override fun chat(
            messages: List<Message>,
            tools: List<ToolSpec>,
            onToken: (String) -> Unit,
        ): LlmResponse = error("ReActAgent 应走 chatStream")

        override fun chatStream(messages: List<Message>, tools: List<ToolSpec>): Flow<LlmStreamEvent> = flow {
            callCount++
            emit(
                LlmStreamEvent.Complete(
                    LlmResponse("", listOf(ToolCall("1", "stop_here", "{}"))),
                ),
            )
        }
    }

    @Test
    fun `cancel interrupts a request that has not produced any token`() {
        val client = StallingClient()
        val agent = ReActAgent(client, ToolRegistry())
        val failure = AtomicReference<Throwable?>()

        val worker = thread {
            failure.set(runCatching { runBlocking { agent.runStream("问题").toList() } }.exceptionOrNull())
        }
        assertTrue(client.started.await(5, TimeUnit.SECONDS), "请求应当已经开始")

        val began = System.nanoTime()
        agent.cancel()
        worker.join(3_000)
        val elapsedMillis = (System.nanoTime() - began) / 1_000_000

        assertFalse(worker.isAlive, "取消后收集端仍阻塞在等 token 上")
        assertTrue(failure.get() is CancellationException, "应当以取消收尾，实际：${failure.get()}")
        assertTrue(elapsedMillis < 3_000, "取消耗时 ${elapsedMillis}ms")
    }

    @Test
    fun `cancel during a tool stops before the next request`() {
        val client = ToolThenAnswerClient()
        val registry = ToolRegistry()
        // 工具执行期间点停止：这是最常见的一段「没有事件」的时间。
        lateinit var agent: ReActAgent
        registry.register(ToolSpec("stop_here", "先停一下", emptyMap())) {
            agent.cancel()
            "已请求停止"
        }
        agent = ReActAgent(client, registry)

        val failure = AtomicReference<Throwable?>()
        failure.set(runCatching { runBlocking { agent.runStream("问题").toList() } }.exceptionOrNull())

        assertTrue(failure.get() is CancellationException, "应当以取消收尾，实际：${failure.get()}")
        assertEquals(1, client.callCount, "取消后不应再发下一次请求")
    }

    @Test
    fun `cancel before the flow starts is not cleared by runStream`() {
        val client = StallingClient()
        val agent = ReActAgent(client, ToolRegistry())
        // 宿主挂停止句柄时开启新一轮；此后立即点停止，runStream 启动不能再把它清掉。
        agent.beginTurn()
        agent.cancel()

        val failure = runCatching { runBlocking { agent.runStream("问题").toList() } }.exceptionOrNull()

        assertTrue(failure is CancellationException, "应当以取消收尾，实际：$failure")
        assertEquals(0, client.callCount, "已经停止就不该再发请求")
    }
}
