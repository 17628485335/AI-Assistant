package com.example.ide.cleanup

import com.example.core.util.TempFileCleaner
import com.example.ide.tools.ProcessRegistryService
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.PathManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.ProjectManager
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * 应用级临时文件清理。
 *
 * 插件会把超大工具结果、反编译源码和后台进程日志写到系统临时目录，
 * 并用 `<file>.tmp` 做原子写中转；这些文件过去只会累积。这里在后台按保留期清理：
 * 正在运行的进程日志无论多旧都跳过，避免 read_log 突然失效。
 */
@Service(Service.Level.APP)
class TempFileCleanupService : Disposable {

    private val scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "praxis-temp-cleanup").apply { isDaemon = true }
    }

    @Volatile
    private var task: ScheduledFuture<*>? = null

    init {
        task = scheduler.scheduleWithFixedDelay(
            {
                runCatching { sweep() }
                    .onFailure { LOG.warn("temp file cleanup failed", it) }
            },
            INITIAL_DELAY_MINUTES,
            INTERVAL_MINUTES,
            TimeUnit.MINUTES,
        )
    }

    override fun dispose() {
        task?.cancel(false)
        scheduler.shutdownNow()
    }

    private fun sweep() {
        val now = System.currentTimeMillis()
        val tmpDir = Paths.get(System.getProperty("java.io.tmpdir"))
        val spill = TempFileCleaner.deleteExpired(
            root = spillDirectory(tmpDir),
            retainedUntil = now - TimeUnit.DAYS.toMillis(SPILL_RETAIN_DAYS),
        )
        val processLogs = TempFileCleaner.deleteExpired(
            root = tmpDir,
            retainedUntil = now - TimeUnit.DAYS.toMillis(PROCESS_LOG_RETAIN_DAYS),
            nameMatches = { it.startsWith("praxis-") && it.endsWith(".log") },
            protected = activeProcessLogs(),
            maxDepth = 1,
        )
        val atomicWriteTemps = TempFileCleaner.deleteExpired(
            root = Paths.get(PathManager.getSystemPath(), "code-assistant"),
            retainedUntil = now - TimeUnit.DAYS.toMillis(TMP_RETAIN_DAYS),
            nameMatches = { it.endsWith(".tmp") },
        )

        val deleted = spill.deleted + processLogs.deleted + atomicWriteTemps.deleted
        val failed = spill.failed + processLogs.failed + atomicWriteTemps.failed
        if (deleted > 0) {
            LOG.info(
                "removed $deleted expired temp files " +
                    "(spill=${spill.deleted}, processLog=${processLogs.deleted}, atomicWrite=${atomicWriteTemps.deleted})",
            )
        }
        if (failed > 0) LOG.warn("$failed temp files could not be removed")
    }

    /**
     * 只保护仍活着的进程日志。已停止进程的日志保留 [PROCESS_LOG_RETAIN_DAYS] 天供 read_log 回看，
     * 过期后再随清理删除。
     */
    private fun activeProcessLogs(): Set<Path> = runCatching {
        ProjectManager.getInstance().openProjects.asSequence()
            .flatMap { project ->
                runCatching { ProcessRegistryService.getInstance(project).all() }
                    .getOrDefault(emptyList())
                    .asSequence()
            }
            .filter { it.alive }
            .map { it.logPath.toAbsolutePath().normalize() }
            .toSet()
    }.getOrDefault(emptySet())

    private fun spillDirectory(tmpDir: Path): Path = tmpDir.resolve("praxis-tool-output")

    companion object {
        private val LOG = Logger.getInstance("Praxis.TempCleanup")

        /** 启动后稍等再清，避免和项目启动/热重载时的写入竞争。 */
        private const val INITIAL_DELAY_MINUTES = 1L
        private const val INTERVAL_MINUTES = 6L * 60

        /** 工具结果溢出文件和库源码仍可能被历史会话引用，多留几天。 */
        private const val SPILL_RETAIN_DAYS = 7L
        private const val PROCESS_LOG_RETAIN_DAYS = 7L

        /** `.tmp` 正常情况下写入后立即转正，超过一天基本可判定为崩溃残留。 */
        private const val TMP_RETAIN_DAYS = 1L

        fun getInstance(): TempFileCleanupService =
            ApplicationManager.getApplication().getService(TempFileCleanupService::class.java)
    }
}
