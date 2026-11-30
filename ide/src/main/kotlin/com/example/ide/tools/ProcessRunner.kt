package com.example.ide.tools

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/**
 * 子进程执行器：合并 stdout/stderr、限时、限量收集输出。
 *
 * [run_command] 与 [RunTestsTool] 共用，避免两份相同的读流/超时逻辑。
 */
internal object ProcessRunner {

    data class Result(val exitCode: Int, val output: String, val timedOut: Boolean)

    fun run(
        dir: Path,
        tokens: List<String>,
        timeoutMs: Long,
        maxOutputChars: Int = 20_000,
    ): Result {
        val process = ProcessBuilder(tokens)
            .directory(dir.toFile())
            .redirectErrorStream(true)
            .start()

        val output = StringBuilder()
        val reader = Thread {
            runCatching {
                process.inputStream.bufferedReader(UTF_8).useLines { lines ->
                    lines.forEach { line ->
                        // 超出上限后继续读流（否则子进程可能写满管道阻塞），只是不再累积。
                        if (output.length < maxOutputChars) output.append(line).append('\n')
                    }
                }
            }
        }.apply { isDaemon = true }
        reader.start()

        val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!finished) {
            process.destroyForcibly()
            reader.join(1_000)
            return Result(-1, output.toString(), true)
        }
        reader.join(2_000)
        return Result(process.exitValue(), output.toString(), false)
    }
}
