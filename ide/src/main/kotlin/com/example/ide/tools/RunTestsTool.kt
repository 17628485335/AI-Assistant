package com.example.ide.tools

import com.example.core.tool.ToolFailure
import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.example.core.tool.ToolParams
import com.intellij.openapi.project.Project
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

@ToolMeta(
    name = "run_tests",
    description = "运行项目测试并只返回最终汇总：总数、通过/失败/错误/跳过，以及每个失败的类名、方法名、" +
        "源码行号与断言差异。自动识别 Maven / Gradle / npm；可用 target 指定测试类或方法。" +
        "改完代码后应优先用它验证，而不是手写 run_command。",
    icon = ToolIcons.RUN_TESTS,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "target", description = "测试类或方法；留空表示运行全量测试"),
        ToolParam(name = "timeout_ms", type = ToolParamType.INTEGER, description = "超时毫秒数，默认 300000"),
    ],
)
class RunTestsTool(private val project: Project) {

    fun handle(args: Map<String, Any?>): String {
        val cwd = args[ToolParams.CWD] as? String
        val target = (args["target"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val dir = ToolPaths.resolveDirectory(project, cwd, ".")
        val timeoutMs = (args["timeout_ms"] as? Number)?.toLong()?.coerceIn(5_000, 900_000) ?: 300_000

        val plan = buildPlan(dir, target)
            ?: return "未在这个目录识别到构建系统（pom.xml / gradlew / package.json），请用 run_command 指定测试命令。"

        val startedAt = System.currentTimeMillis()
        // 收流上限放大到 200k：报告解析不依赖 stdout，但仍要给编译失败留出定位信息。
        val result = ProcessRunner.run(dir, plan.command, timeoutMs, maxOutputChars = 200_000)
        val elapsed = (System.currentTimeMillis() - startedAt) / 1000.0

        // 优先用 JUnit XML：里面有 classname / method / 堆栈行号，且体量远小于控制台日志。
        val report = TestReportParser.collect(dir, plan.framework, startedAt)
        if (report != null) return report.render(result.exitCode, elapsed, plan.framework)

        return fallback(result, elapsed, plan.framework, timeoutMs)
    }

    private data class Plan(val command: List<String>, val framework: String)

    private fun buildPlan(dir: Path, target: String?): Plan? {
        return when {
            Files.isRegularFile(dir.resolve("pom.xml")) -> {
                val mvn = buildCommand(dir, wrapper = "mvnw", name = "mvn", envKeys = listOf("MAVEN_HOME", "M2_HOME"))
                val t = target?.let { listOf("-Dtest=$it") } ?: emptyList()
                Plan(mvn + listOf("-q", "-B") + t + listOf("test"), "maven")
            }
            Files.isRegularFile(dir.resolve("build.gradle.kts")) || Files.isRegularFile(dir.resolve("build.gradle")) -> {
                val gradle = buildCommand(dir, wrapper = "gradlew", name = "gradle", envKeys = listOf("GRADLE_HOME"))
                val t = target?.let { listOf("--tests", it) } ?: emptyList()
                Plan(gradle + listOf("test", "--console=plain") + t, "gradle")
            }
            Files.isRegularFile(dir.resolve("package.json")) -> {
                val npm = buildCommand(dir, wrapper = "", name = "npm", envKeys = emptyList())
                Plan(npm + listOf("test", "--silent"), "npm")
            }
            else -> null
        }
    }

    /**
     * 解析构建可执行文件：wrapper → 项目内 tools/**/bin → 环境变量 → PATH。
     *
     * 沙箱 IDE 的 PATH 通常不带 mvn / gradle（用 Homebrew 或专目录安装时尤其如此），
     * 直接写裸命令名会得到 exit=2 “command not found”，模型会当成测试失败。
     * 找不到时抛 [ToolFailure] 并给出可复制的绝对路径写法，而不是悄悄失败。
     */
    private fun buildCommand(dir: Path, wrapper: String, name: String, envKeys: List<String>): List<String> {
        if (wrapper.isNotEmpty() && Files.isExecutable(dir.resolve(wrapper))) {
            return listOf("./$wrapper")
        }
        findInTools(dir, name)?.let { return listOf(it.toString()) }
        envKeys.firstNotNullOfOrNull { key ->
            System.getenv(key)
                ?.takeIf { it.isNotBlank() }
                ?.let { Path.of(it).resolve("bin").resolve(name) }
                ?.takeIf { Files.isExecutable(it) }
        }?.let { return listOf(it.toString()) }
        if (pathExecutable(name)) return listOf(name)

        val searched = buildString {
            append("wrapper / tools/**/bin")
            if (envKeys.isNotEmpty()) append(" / ${envKeys.joinToString("/")}")
            append(" / PATH")
        }
        throw ToolFailure(
            "找不到 $name（已查：$searched）。\n" +
                "改用 run_command 并给出绝对路径，如 `…/$name -q -B test`。",
        )
    }

    /** 在项目内（含上层目录）的 `tools` 目录里找 `<name>`：只认 `bin/` 下的可执行文件。 */
    private fun findInTools(dir: Path, name: String): Path? {
        var current: Path? = dir.toAbsolutePath().normalize()
        var levels = 0
        while (current != null && levels <= MAX_UPWARD_LEVELS) {
            val tools = current.resolve("tools")
            if (Files.isDirectory(tools)) {
                val hit = runCatching {
                    Files.walk(tools, TOOLS_MAX_DEPTH).use { stream ->
                        stream.filter { Files.isRegularFile(it) }
                            .filter { it.fileName.toString() == name }
                            .filter { it.parent?.fileName?.toString() == "bin" }
                            .findFirst()
                            .orElse(null)
                    }
                }.getOrNull()
                if (hit != null && Files.isExecutable(hit)) return hit
            }
            current = current.parent
            levels++
        }
        return null
    }

    /** PATH 里是否真的存在该可执行文件；避免返回裸命令名后得到 exit=2。 */
    private fun pathExecutable(name: String): Boolean =
        System.getenv("PATH").orEmpty()
            .split(File.pathSeparatorChar)
            .asSequence()
            .filter { it.isNotBlank() }
            .any { Files.isExecutable(Path.of(it, name)) }

    /**
     * 没有 XML 报告时的兜底：通常意味着编译失败。
     * 只摘出可定位的行（错误/失败/异常原因），不返回完整日志。
     */
    private fun fallback(
        result: ProcessRunner.Result,
        elapsed: Double,
        framework: String,
        timeoutMs: Long,
    ): String = buildString {
        if (result.timedOut) {
            appendLine("结果：运行超时（${timeoutMs}ms，$framework），未产出测试报告。")
            return@buildString
        }
        appendLine(
            "结果：没有解析到测试报告（$framework，exit=${result.exitCode}，" +
                "${String.format(Locale.ROOT, "%.1f", elapsed)}s）；通常是编译/构建失败，或该框架不输出 JUnit XML。",
        )

        val summary = parseSummary(result.output)
        if (summary != null) {
            append("summary: $summary")
            return@buildString
        }

        val lines = result.output.lineSequence().filter { it.isNotBlank() }.toList()
        val keyLines = lines.filter {
            val t = it.trim()
            t.startsWith("ERROR") || t.startsWith("[ERROR]") || t.startsWith("FAILED") ||
                t.contains(" error:") || t.contains("error: ") || t.contains("Caused by:")
        }.take(15)
        val shown = keyLines.ifEmpty { lines.take(10) }
        if (shown.isNotEmpty()) {
            appendLine(if (keyLines.isEmpty()) "输出摘录（前 10 行）：" else "关键错误（前 15 行）：")
            shown.forEach { appendLine("  ${it.trim().take(240)}") }
        }
    }.trimEnd()

    /** surefire / gradle / jest 的汇总行，取最后一条（多模块时通常是总计）。 */
    private fun parseSummary(output: String): String? {
        Regex("""Tests run:\s*(\d+),\s*Failures:\s*(\d+),\s*Errors:\s*(\d+),\s*Skipped:\s*(\d+)""")
            .findAll(output).lastOrNull()?.let { match ->
                val (run, failures, errors, skipped) = match.destructured
                return "tests=$run failures=$failures errors=$errors skipped=$skipped"
            }
        Regex("""(\d+)\s+tests?\s+completed(?:,\s*(\d+)\s+failed)?""")
            .findAll(output).lastOrNull()?.let { match ->
                val failed = match.groupValues.getOrNull(2)?.ifBlank { "0" } ?: "0"
                return "tests=${match.groupValues[1]} failed=$failed"
            }
        Regex("""Tests:\s*(\d+)\s+failed,\s*(\d+)\s+passed,\s*(\d+)\s+total""")
            .find(output)?.let { match ->
                return "tests=${match.groupValues[3]} failed=${match.groupValues[1]} passed=${match.groupValues[2]}"
            }
        return null
    }

    private companion object {
        /** 向上查找 tools 目录的最大层数：多模块仓库常见 2-3 层。 */
        const val MAX_UPWARD_LEVELS = 6

        /** tools 目录内的最大搜索深度：tools/apache-maven-3.9.9/bin/mvn 是 3 层。 */
        const val TOOLS_MAX_DEPTH = 4
    }
}
