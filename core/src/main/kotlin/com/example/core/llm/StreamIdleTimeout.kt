package com.example.core.llm

import java.io.IOException
import java.io.InputStream
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** 流式响应超过 [seconds] 秒没有任何数据时抛出，界面直接显示超时提示。 */
class LlmStreamTimeoutException(val seconds: Long) :
    IOException("模型响应超时（${seconds} 秒未收到数据）")

/**
 * SSE 响应体的空闲看门狗。
 *
 * `HttpRequest.timeout()` 只管到响应头；拿到 [InputStream] 之后，`readLine()` 可以无限期阻塞。
 * 这里定期看最近一次读到的行时间，超过空闲阈值就回调调用方关流，
 * 让阻塞在 socket 读上的线程以 [LlmStreamTimeoutException] 收尾。
 */
internal object StreamIdleTimeout {

    private const val CHECK_INTERVAL_MILLIS = 1_000L
    private val scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "praxis-llm-idle-watchdog").apply { isDaemon = true }
    }

    fun watch(
        stream: InputStream,
        timeoutSeconds: Long,
        lastProgress: AtomicLong,
        onTimeout: () -> Unit,
    ): ScheduledFuture<*> {
        val timeoutNanos = TimeUnit.SECONDS.toNanos(timeoutSeconds.coerceAtLeast(1L))
        return scheduler.scheduleWithFixedDelay(
            {
                runCatching {
                    if (System.nanoTime() - lastProgress.get() >= timeoutNanos) onTimeout()
                }
            },
            CHECK_INTERVAL_MILLIS,
            CHECK_INTERVAL_MILLIS,
            TimeUnit.MILLISECONDS,
        )
    }
}
