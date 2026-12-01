package com.example.ide.tools

import com.example.core.tool.ToolFailure
import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.example.core.tool.ToolParams
import com.intellij.openapi.project.Project
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

@ToolMeta(
    name = "run_tests",
    description = "运行项目测试并只返回最终汇总：总数、通过/失败/错误/跳过，以及每个失败的类名、方法名、" +
        "源码行号与断言差异。自动识别 Maven / Gradle / npm；根目录没有构建文件时会自动下探唯一的子模块" +
        "（结果头部会写明构建目录）；可用 target 指定测试类或方法。" +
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
        val root = ToolPaths.resolveDirectory(project, cwd, ".")
        val timeoutMs = (args["timeout_ms"] as? Number)?.toLong()?.coerceIn(5_000, 900_000) ?: 300_000

        // 根目录没有构建文件时下探一层：`repo/demo-api/pom.xml` 这种单模块仓库很常见。
        // 不下探的话模型得自己猜 cwd，实测会绕道 run_command 去找 mvn，多花四五次调用。
        val plan = planFor(root, target)
            ?: singleModule(root)?.let { planFor(it, target) }
            ?: return notFoundHint(root)

        val startedAt = System.currentTimeMillis()
        // 收流上限放大到 200k：报告解析不依赖 stdout，但仍要给编译失败留出定位信息。
        val result = ProcessRunner.run(plan.dir, plan.command, timeoutMs, maxOutputChars = 200_000)
        val elapsed = (System.currentTimeMillis() - startedAt) / 1000.0

        // 优先用 JUnit XML：里面有 classname / method / 堆栈行号，且体量远小于控制台日志。
        val report = TestReportParser.collect(plan.dir, plan.framework, startedAt)
        val body = report?.render(result.exitCode, elapsed, plan.framework)
            ?: fallback(result, elapsed, plan.framework, timeoutMs)
        // 下探到了子模块就写明目录：模型据此才知道测试跑在哪、后续改哪个文件。
        return if (plan.dir != root) {
            "构建目录：${ToolPaths.relative(root, plan.dir)}（根目录没有构建文件，已自动下探）\n$body"
        } else {
            body
        }
    }

    private data class Plan(val dir: Path, val command: List<String>, val framework: String)

    /** 一个目录的测试命令；没有构建文件返回 null，有构建文件但缺可执行文件时抛 [ToolFailure]。 */
    private fun planFor(dir: Path, target: String?): Plan? {
        val spec = BuildCommands.specFor(dir) ?: return null
        val executable = BuildCommands.locate(dir, spec)
            ?: throw ToolFailure(BuildCommands.missing(spec, BuildCommands.HOWTO_RUN_TESTS))
        val command = when (spec.name) {
            "mvn" -> listOf(executable, "-q", "-B") +
                (target?.let { listOf("-Dtest=$it") } ?: emptyList()) + listOf("test")
            "gradle" -> listOf(executable, "test", "--console=plain") +
                (target?.let { listOf("--tests", it) } ?: emptyList())
            else -> listOf(executable, "test", "--silent")
        }
        return Plan(dir, command, if (spec.name == "mvn") "maven" else spec.name)
    }

    /** 根目录下唯一带构建文件的子目录；没有或有多个都返回 null（多个时只提示，不替模型选）。 */
    private fun singleModule(dir: Path): Path? = modules(dir).singleOrNull()

    /** 一层子目录里带构建文件的模块（跳过 build/target 这类目录）。 */
    private fun modules(dir: Path): List<Path> = runCatching {
        Files.list(dir).use { stream ->
            stream
                .filter { Files.isDirectory(it) }
                .filter { !ToolFiles.isSkippedBelow(dir, it) }
                .filter { BuildCommands.specFor(it) != null }
                .sorted()
                .toList()
        }
    }.getOrDefault(emptyList())

    /**
     * 识别不到构建系统时的提示。
     *
     * 只说「请用 run_command」会把模型推回「裸命令名 + PATH 不存在」的老坑：
     * 子模块目录里明明有 pom.xml，指一下 cwd 就能跑通，没必要退化成手写命令。
     */
    private fun notFoundHint(dir: Path): String = buildString {
        append("未在这个目录识别到构建系统（pom.xml / gradlew / package.json）。")
        val modules = modules(dir)
        if (modules.isNotEmpty()) {
            append("\n子目录里的模块：")
                .append(modules.joinToString("、") { ToolPaths.relative(dir, it) })
                .append("\n用 cwd=\"<上面的模块>\" 再调一次 run_tests，不要退化成手写 mvn 命令。")
        } else {
            append("\n构建文件在上层目录时请传 cwd 指向它；确实没有构建文件再用 run_command。")
        }
    }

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

}
