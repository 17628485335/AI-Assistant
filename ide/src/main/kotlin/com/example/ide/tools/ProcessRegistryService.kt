package com.example.ide.tools

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 后台进程登记表（按项目）。
 *
 * 存在的原因：`run_command` 是同步的，跑常驻服务只能 `nohup ... &` + `sleep` + `curl`，
 * 每次探测都要占一整轮，模型很容易在这里原地打转（历史上就跑过 68 轮）。
 * 把「启动 → 看日志 → 停止」拆成三个工具后，每步都有明确结果，
 * 也能在项目关闭时统一回收进程，避免遗留。
 */
@Service(Service.Level.PROJECT)
class ProcessRegistryService : Disposable {

    class ManagedProcess(
        val id: String,
        val pid: Long,
        val logPath: Path,
        val command: String,
        val startedAt: Long,
        val process: Process,
    ) {
        /** 是否已经通过 stop_process 主动停止（停止后仍保留日志，便于回看启动失败原因）。 */
        @Volatile
        var stopped: Boolean = false

        val alive: Boolean get() = process.isAlive

        fun exitCode(): Int? = runCatching { process.exitValue() }.getOrNull()
    }

    private val nextId = AtomicInteger()
    private val records = ConcurrentHashMap<String, ManagedProcess>()

    /** 启动一个后台进程，输出（含 stderr）重定向到日志文件。 */
    fun start(dir: Path, tokens: List<String>, logArg: String?): ManagedProcess {
        val id = "proc-" + nextId.incrementAndGet()
        val logPath = resolveLogPath(dir, logArg, id)
        Files.createDirectories(logPath.parent)
        val process = ProcessBuilder(tokens)
            .directory(dir.toFile())
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.to(logPath.toFile()))
            .start()
        val record = ManagedProcess(
            id = id,
            pid = process.pid(),
            logPath = logPath,
            command = tokens.joinToString(" "),
            startedAt = System.currentTimeMillis(),
            process = process,
        )
        records[id] = record
        return record
    }

    fun find(id: String?): ManagedProcess? = id?.let { records[it] }

    fun all(): List<ManagedProcess> = records.values.sortedBy { it.startedAt }

    fun ids(): String = all().joinToString(", ") { it.id }.ifBlank { "(空)" }

    /** 读取日志末尾 [lines] 行；只从文件尾部读固定窗口，长日志也不会整份进内存。 */
    fun tail(record: ManagedProcess, lines: Int): String {
        val path = record.logPath
        if (!Files.exists(path)) return ""
        val size = runCatching { Files.size(path) }.getOrDefault(0L)
        if (size == 0L) return ""
        return runCatching {
            RandomAccessFile(path.toFile(), "r").use { file ->
                val startAt = (size - TAIL_BYTES).coerceAtLeast(0)
                file.seek(startAt)
                val buffer = ByteArray((size - startAt).toInt())
                var read = 0
                while (read < buffer.size) {
                    val n = file.read(buffer, read, buffer.size - read)
                    if (n <= 0) break
                    read += n
                }
                String(buffer, 0, read, UTF_8).lines().takeLast(lines).joinToString("\n")
            }
        }.getOrElse {
            runCatching { Files.readAllLines(path, UTF_8).takeLast(lines).joinToString("\n") }.getOrDefault("")
        }
    }

    /**
     * 向进程 stdin 写一段文本（自动追加换行）。
     *
     * 写管道可能永久阻塞（子进程不读 stdin 时），所以放到独立线程执行并限时等待：
     * 超时视为「进程当前不在等输入」，返回 false 而不是把整轮卡死。
     */
    fun sendText(record: ManagedProcess, text: String, newline: Boolean): Boolean {
        if (!record.alive) return false
        val payload = if (newline) text + System.lineSeparator() else text
        val stream = record.process.outputStream
        val writer = Thread {
            runCatching {
                stream.write(payload.toByteArray(UTF_8))
                stream.flush()
            }
        }
        writer.isDaemon = true
        writer.start()
        writer.join(WRITE_TIMEOUT_MILLIS)
        return !writer.isAlive
    }

    /** 停止进程及其子进程；保留登记与日志，之后仍可用 read_log 回看。 */
    fun stop(record: ManagedProcess) {
        record.stopped = true
        val process = record.process
        runCatching { process.descendants().forEach { it.destroy() } }
        runCatching { process.destroy() }
        if (!runCatching { process.waitFor(2, TimeUnit.SECONDS) }.getOrDefault(true)) {
            runCatching { process.descendants().forEach { it.destroyForcibly() } }
            runCatching { process.destroyForcibly() }
            runCatching { process.waitFor(2, TimeUnit.SECONDS) }
        }
    }

    override fun dispose() {
        all().forEach { stop(it) }
        records.clear()
    }

    private fun resolveLogPath(dir: Path, logArg: String?, id: String): Path {
        val raw = logArg?.trim().orEmpty()
        return when {
            raw.isEmpty() -> Paths.get(System.getProperty("java.io.tmpdir"), "praxis-$id.log")
            Paths.get(raw).isAbsolute -> Paths.get(raw).normalize()
            else -> dir.resolve(raw).normalize()
        }
    }

    companion object {
        /** 从日志尾部最多读这么多字节，避免把几十 MB 的日志整份读进内存。 */
        private const val TAIL_BYTES = 256 * 1024L

        /** 写 stdin 的最长等待：超过视为阻塞（子进程没在读），交回模型先看日志。 */
        private const val WRITE_TIMEOUT_MILLIS = 2_000L

        fun getInstance(project: Project): ProcessRegistryService =
            project.getService(ProcessRegistryService::class.java)
    }
}
