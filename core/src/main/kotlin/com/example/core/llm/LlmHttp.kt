package com.example.core.llm

import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.http.HttpClient
import java.net.http.HttpConnectTimeoutException
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.random.Random

private val LOG = Logger.getLogger("Praxis.Core")

/**
 * 所有 LLM 请求的统一出口：负责发送，并对「等一会儿也许就好了」的失败做指数退避重试。
 *
 * 只重试**拿到响应之前**的失败：连不上、连接/读取超时、429 限流、5xx。流式响应一旦开始
 * 读正文（token 已经吐给界面），重试就会把前面那截内容再发一遍，所以那之后的 IO 异常
 * 原样抛给上层。
 *
 * 4xx（408/429 除外）不重试：参数、鉴权、路径写错时重发多少次结果都一样，只会让用户
 * 多等十几秒才看到同一句报错。400/422 的字段退化由各客户端自己处理，不占重试额度。
 */
internal object LlmHttp {

    private val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(10)

    /** 429 是限流，5xx/408 是服务端临时状况，都值得等一会儿再来。 */
    private val RETRYABLE_STATUS = setOf(408, 429, 500, 502, 503, 504, 529)

    private const val DEFAULT_MAX_RETRIES = 4
    private const val DEFAULT_BASE_DELAY_MILLIS = 500L

    /** 指数退避的封顶：再久用户就该看到报错，而不是对着转圈干等。 */
    private const val MAX_DELAY_MILLIS = 8_000L

    private const val MAX_RETRY_AFTER_MILLIS = 30_000L

    /** 退避期间的取消轮询粒度：一次退避最长 8 秒，分片睡才能及时响应停止。 */
    private const val CANCEL_POLL_MILLIS = 100L

    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(CONNECT_TIMEOUT)
        .build()

    /** 最多重试几轮（不含首次请求）；测试里调小以免拖慢用例。 */
    internal var maxRetries: Int = DEFAULT_MAX_RETRIES

    /** 退避基数：第 n 轮等待 base * 2^n 再加抖动；测试里调小以免拖慢用例。 */
    internal var baseDelayMillis: Long = DEFAULT_BASE_DELAY_MILLIS

    /**
     * 发送请求，内部按需重试。
     *
     * 返回值可能是 2xx，也可能是重试用尽后仍失败的那份响应——错误正文留给调用方读，
     * 各协议的报错文案不同，不该在这里统一。
     *
     * @param onRetry 每次退避等待**开始前**回调一次（跑在当前请求线程上，实现需自行切 UI 线程）。
     *   界面靠它把状态行从「等待模型响应」变成「连接失败，2 秒后重试（2/4）」。
     * @param onRetryFinished 每次退避等待**结束后**回调一次，界面据此撤掉过期提示；
     *   等待期间取消时不回调，取消路径自己清提示。
     * @param isCanceled 用户是否已点过停止。退避等待按片轮询它：一次退避可能长达 8 秒，
     *   睡完才发现取消会让停止按钮在这段时间里完全没反应。
     * @param onRequest 每次发出请求时把 future 交给调用方登记。等响应头阶段还没有响应体可关，
     *   只有 cancel 这个 future 才能立刻打断同步等待。
     */
    fun send(
        request: HttpRequest,
        onRetry: (LlmRetryNotice) -> Unit = {},
        onRetryFinished: () -> Unit = {},
        isCanceled: () -> Boolean = { false },
        onRequest: (CompletableFuture<HttpResponse<InputStream>>) -> Unit = {},
    ): HttpResponse<InputStream> {
        var attempt = 0
        while (true) {
            if (isCanceled()) throw CancellationException(CANCELED_MESSAGE)
            // 用 sendAsync + get 代替同步 send：前者返回可取消的句柄，
            // 用户点停止时不必干等服务端返回响应头或请求自己的超时。
            val future = client.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream())
            onRequest(future)
            val response = try {
                future.get()
            } catch (e: CancellationException) {
                throw CancellationException(CANCELED_MESSAGE)
            } catch (e: ExecutionException) {
                val cause = e.cause
                if (cause is IOException) {
                    // HttpTimeoutException / ConnectException 都是 IOException：一个字节都没收到，
                    // 重发不会产生重复内容。
                    if (attempt >= maxRetries) throw networkFailure(attempt, cause)
                    pause(attempt++, null, networkReason(cause), onRetry, isCanceled)
                    runCatching { onRetryFinished() }
                        .onFailure { LOG.log(Level.WARNING, "retry notice cleanup failed", it) }
                    continue
                }
                throw cause ?: e
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw CancellationException(CANCELED_MESSAGE)
            }
            if (response.statusCode() !in RETRYABLE_STATUS) return response
            // 重试前必须把这份响应的流关掉，否则连接会一直挂在服务端这边。
            if (attempt >= maxRetries) return response
            runCatching { response.body().close() }
            pause(attempt++, retryAfterMillis(response), statusReason(response.statusCode()), onRetry, isCanceled)
            runCatching { onRetryFinished() }
                .onFailure { LOG.log(Level.WARNING, "retry notice cleanup failed", it) }
        }
    }

    /**
     * 退避等待。
     *
     * 服务端给了 `Retry-After` 就听它的（但封顶 [MAX_RETRY_AFTER_MILLIS]，别让一个
     * 夸张的头把界面卡住几分钟）；没给就按 base * 2^n 走，再叠加半档随机抖动，
     * 避免多标签页同时被限流后又一齐撞上来。
     *
     * @param attempt 已经重试过几轮（0 = 刚失败的是首次请求）。
     */
    private fun pause(
        attempt: Int,
        retryAfterMillis: Long?,
        reason: String,
        onRetry: (LlmRetryNotice) -> Unit,
        isCanceled: () -> Boolean,
    ) {
        val exponential = baseDelayMillis shl attempt
        val jittered = exponential + Random.nextLong(0, baseDelayMillis + 1)
        val delay = retryAfterMillis
            ?.coerceAtMost(MAX_RETRY_AFTER_MILLIS)
            ?: jittered.coerceAtMost(MAX_DELAY_MILLIS)
        // 先通知再睡：用户看到的应该是「N 秒后重试」，而不是等完了才被告知。
        // 回调包一层 runCatching——状态行报错不该把整轮请求带下去。
        runCatching { onRetry(LlmRetryNotice(attempt + 1, maxRetries, delay, reason)) }
        val deadline = System.nanoTime() + delay * 1_000_000
        while (true) {
            if (isCanceled()) throw CancellationException(CANCELED_MESSAGE)
            val left = (deadline - System.nanoTime()) / 1_000_000
            if (left <= 0) return
            try {
                Thread.sleep(minOf(left, CANCEL_POLL_MILLIS))
            } catch (e: InterruptedException) {
                // 线程被要求停下（用户取消/退出）：恢复中断标记后往上抛，不要吞掉。
                Thread.currentThread().interrupt()
                throw e
            }
        }
    }

    /** 网络层失败的中文说法：区分「连不上」与「连上了但不回」对用户排查有用。 */
    private fun networkReason(e: IOException): String = when (e) {
        is HttpConnectTimeoutException -> "连接超时"
        is HttpTimeoutException -> "等待响应超时"
        is ConnectException -> "连接失败"
        is NoRouteToHostException -> "网络不可达"
        else -> "网络错误"
    }

    private fun statusReason(status: Int): String = when (status) {
        408 -> "服务端等待超时（HTTP 408）"
        429 -> "请求被限流（HTTP 429）"
        else -> "服务暂时不可用（HTTP $status）"
    }

    /** `Retry-After` 只认秒数形式；HTTP-date 形式在网关里几乎见不到，认不出来就走指数退避。 */
    private fun retryAfterMillis(response: HttpResponse<*>): Long? =
        response.headers().firstValue("Retry-After").orElse(null)
            ?.trim()
            ?.toLongOrNull()
            ?.takeIf { it > 0 }
            ?.times(1000)

    private fun networkFailure(attempt: Int, cause: IOException): RuntimeException {
        val detail = cause.message ?: cause.javaClass.simpleName
        val suffix = if (attempt == 0) "" else "（已重试 $attempt 次）"
        return IllegalStateException("LLM 请求失败$suffix：$detail", cause)
    }
}
