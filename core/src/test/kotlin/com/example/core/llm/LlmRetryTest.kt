package com.example.core.llm

import com.example.core.message.Message
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.CancellationException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * 指数退避重试的闸门。
 *
 * 退避基数在用例里压到 1ms：这里验的是「该不该重试、重试几次」，不是「真的等了多久」。
 */
class LlmRetryTest {

    @Test
    fun `server error is retried then succeeds`() = withFastRetry {
        val hits = AtomicInteger()
        withServer { server ->
            server.createContext("/v1/chat/completions") { exchange ->
                exchange.requestBody.close()
                if (hits.incrementAndGet() == 1) {
                    exchange.sendResponseHeaders(503, -1)
                    exchange.close()
                } else {
                    exchange.reply(200, OK_SSE)
                }
            }
            val client = clientFor(server)

            val response = client.chat(listOf(Message.user("hi")))

            assertEquals("ok", response.content)
            assertEquals(2, hits.get())
        }
    }

    @Test
    fun `rate limit is retried`() = withFastRetry {
        val hits = AtomicInteger()
        withServer { server ->
            server.createContext("/v1/chat/completions") { exchange ->
                exchange.requestBody.close()
                if (hits.incrementAndGet() == 1) {
                    // 秒数形式的 Retry-After 会被直接采用，所以给 0 让它回落到指数退避。
                    exchange.responseHeaders.add("Retry-After", "0")
                    exchange.sendResponseHeaders(429, -1)
                    exchange.close()
                } else {
                    exchange.reply(200, OK_SSE)
                }
            }
            val client = clientFor(server)

            assertEquals("ok", client.chat(listOf(Message.user("hi"))).content)
            assertEquals(2, hits.get())
        }
    }

    @Test
    fun `client error is not retried`() = withFastRetry {
        val hits = AtomicInteger()
        withServer { server ->
            server.createContext("/v1/chat/completions") { exchange ->
                exchange.requestBody.close()
                hits.incrementAndGet()
                exchange.reply(401, """{"error":{"message":"invalid api key"}}""")
            }
            val client = clientFor(server)

            val error = assertThrows<RuntimeException> { client.chat(listOf(Message.user("hi"))) }

            // 鉴权写错时重发一百次也是一样的结果，只会让用户多等十几秒。
            assertEquals(1, hits.get())
            assertTrue(error.message.orEmpty().contains("401"), error.message)
        }
    }

    @Test
    fun `network failure exhausts the retry budget`() = withFastRetry(maxRetries = 2) {
        // 连上来就把 socket 关掉：客户端拿到的是「一个字节都没收到」的 EOF，正是重试该覆盖的场景，
        // 又不用干等 120s 的连接超时（用一个不存在的端口在 macOS 上会挂住）。
        val server = ServerSocket(0)
        val attempts = AtomicInteger()
        thread(isDaemon = true, name = "dropping-server") {
            while (!server.isClosed) {
                runCatching { server.accept().use { attempts.incrementAndGet() } }
            }
        }
        try {
            val client = OpenAiLlmClient(
                LlmConfig("http://localhost:${server.localPort}/v1", "k", "m", timeoutSeconds = 5),
            )

            val error = assertThrows<IllegalStateException> { client.chat(listOf(Message.user("hi"))) }

            assertEquals(3, attempts.get())
            assertTrue(error.message.orEmpty().contains("已重试 2 次"), error.message)
        } finally {
            server.close()
        }
    }

    @Test
    fun `retry progress is reported before each backoff`() = withFastRetry {
        val notices = CopyOnWriteArrayList<LlmRetryNotice>()
        val cleared = AtomicInteger()
        val hits = AtomicInteger()
        withServer { server ->
            server.createContext("/v1/chat/completions") { exchange ->
                exchange.requestBody.close()
                if (hits.incrementAndGet() <= 2) {
                    exchange.sendResponseHeaders(503, -1)
                    exchange.close()
                } else {
                    exchange.reply(200, OK_SSE)
                }
            }
            val client = clientFor(server)
            client.setRetryListener { notice ->
                if (notice == null) cleared.incrementAndGet() else notices += notice
            }

            assertEquals("ok", client.chat(listOf(Message.user("hi"))).content)
        }

        // 每次退避前一条：界面靠它把状态行换成「N 秒后重试」。
        assertEquals(listOf(1, 2), notices.map { it.attempt })
        assertEquals(2, cleared.get())
        assertTrue(
            notices.all { it.maxAttempts == 4 && it.reason.contains("503") && it.delayMillis > 0 },
            notices.toString(),
        )
    }

    @Test
    fun `cancel interrupts a request still waiting for response headers`() = withFastRetry {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress(0), 0)
        // 默认 executor 是单线程：handler 故意卡住等响应头，得让它和客户端各走各的线程。
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/v1/chat/completions") { exchange ->
            exchange.requestBody.close()
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
            exchange.reply(200, OK_SSE)
        }
        server.start()
        val client = OpenAiLlmClient(
            LlmConfig("http://localhost:${server.address.port}/v1", "k", "m", timeoutSeconds = 10),
        )
        val failure = AtomicReference<Throwable?>()
        val worker = thread(isDaemon = true) {
            failure.set(runCatching { client.chat(listOf(Message.user("hi"))) }.exceptionOrNull())
        }
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS), "服务端应当已经收到请求")

            val began = System.nanoTime()
            client.cancelStream()
            worker.join(3_000)
            val elapsedMillis = (System.nanoTime() - began) / 1_000_000

            assertFalse(worker.isAlive, "等响应头时点停止应立刻返回，实际耗时 ${elapsedMillis}ms")
            assertTrue(failure.get() is CancellationException, "应当以取消收尾，实际：${failure.get()}")
            assertTrue(elapsedMillis < 3_000, "取消耗时 ${elapsedMillis}ms")
        } finally {
            release.countDown()
            worker.interrupt()
            server.stop(0)
        }
    }

    @Test
    fun `silent stream times out instead of hanging forever`() = withFastRetry {
        val release = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress(0), 0)
        // 服务端连上后一条数据都不发，模拟网关挂起；handler 不能占住默认单线程 executor。
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/v1/chat/completions") { exchange ->
            exchange.requestBody.close()
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            try {
                release.await(5, TimeUnit.SECONDS)
            } finally {
                runCatching { exchange.close() }
            }
        }
        server.start()
        try {
            val client = OpenAiLlmClient(
                LlmConfig(
                    "http://localhost:${server.address.port}/v1",
                    "k",
                    "m",
                    streamIdleTimeoutSeconds = 1,
                ),
            )
            val failure = assertThrows<LlmStreamTimeoutException> {
                client.chat(listOf(Message.user("hi")))
            }
            assertEquals("模型响应超时（1 秒未收到数据）", failure.message)
        } finally {
            release.countDown()
            server.stop(0)
        }
    }

    @Test
    fun `notice text uses seconds and milliseconds`() {
        assertEquals("连接失败，2 秒后重试（2/4）", LlmRetryNotice(2, 4, 2_000, "连接失败").describe())
        assertEquals("网络错误，500 毫秒后重试（1/4）", LlmRetryNotice(1, 4, 500, "网络错误").describe())
    }

    private fun clientFor(server: HttpServer) =
        OpenAiLlmClient(LlmConfig("http://localhost:${server.address.port}/v1", "k", "m"))

    private fun withServer(block: (HttpServer) -> Unit) {
        val server = HttpServer.create(InetSocketAddress(0), 0)
        server.start()
        try {
            block(server)
        } finally {
            server.stop(0)
        }
    }

    private fun HttpExchange.reply(status: Int, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        if (status == 200) responseHeaders.add("Content-Type", "text/event-stream")
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    private fun withFastRetry(maxRetries: Int = 4, block: () -> Unit) {
        val previousRetries = LlmHttp.maxRetries
        val previousBaseDelay = LlmHttp.baseDelayMillis
        LlmHttp.maxRetries = maxRetries
        LlmHttp.baseDelayMillis = 1
        try {
            block()
        } finally {
            LlmHttp.maxRetries = previousRetries
            LlmHttp.baseDelayMillis = previousBaseDelay
        }
    }

    private companion object {
        const val OK_SSE = "data: {\"choices\":[{\"delta\":{\"content\":\"ok\"}}]}\n\ndata: [DONE]\n\n"
    }
}
