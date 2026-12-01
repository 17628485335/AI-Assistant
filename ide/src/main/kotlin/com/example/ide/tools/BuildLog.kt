package com.example.ide.tools

/**
 * 构建/测试命令（mvn、gradle…）的控制台日志压缩：只留结论，丢掉编译与启动过程。
 *
 * 一次 `mvn test` 的输出里绝大部分是「正在跑哪个 goal」「Spring 启动到第几毫秒」这类进度，
 * 以及被测试捕获后照样打印的框架 WARN 堆栈。它们对判断「这次到底跑通没有」零帮助，
 * 却会在后续每一轮里重新计费，还会把真正的失败原因挤出截断窗口。
 */
internal object BuildLog {

    /**
     * 压缩控制台日志；不是构建日志时原样返回（`git log`、`ls` 的输出本身就是结果）。
     *
     * [exitCode] 决定保留力度：成功时只留摘要与编译警告；失败时额外保留全部诊断、堆栈与末尾若干行
     * ——各构建工具真正的失败结论都写在最后，中间的过程行才是可以丢的。
     */
    fun condense(text: String, exitCode: Int): String {
        if (text.length < MIN_CONDENSE_CHARS) return text
        if (MARKERS.none { text.contains(it) }) return text

        val lines = text.lines()
        val tailStart = (lines.size - FAILURE_TAIL_LINES).coerceAtLeast(0)
        val kept = lines.filterIndexed { index, line ->
            when {
                line.isBlank() -> false
                isSummary(line) || isWarning(line) -> true
                exitCode == 0 -> false
                index >= tailStart -> true
                else -> isDiagnostic(line) || isStackFrame(line)
            }
        }
        // 一行都不剩说明判定失误（把整段输出误认成构建日志），宁可不压缩。
        if (kept.isEmpty()) return text

        val omitted = lines.count { it.isNotBlank() } - kept.size
        return buildString(text.length / 8) {
            append("[已省略 $omitted 行编译/启动过程输出，只保留结论；要细节请缩小命令范围重跑]\n")
            kept.joinTo(this, "\n")
        }.trimEnd()
    }

    /** 构建工具的最终摘要：跑了几条测试、成功与否、耗时、各模块结果。 */
    private fun isSummary(line: String): Boolean {
        val t = line.trim()
        return t.contains("Tests run:") ||
            t.contains("tests completed") ||
            t.contains("actionable task") ||
            t.contains(" SUCCESS [") || t.contains(" FAILURE [") || t.contains(" SKIPPED [") ||
            SUMMARY_PREFIXES.any { t.startsWith(it) }
    }

    /** 编译警告本身是结论的一部分，成功构建也要留住（去重由上层负责）。 */
    private fun isWarning(line: String): Boolean {
        val t = line.trim()
        return t.startsWith("[WARNING]") || t.startsWith("warning:") || t.startsWith("w: ")
    }

    /** 失败原因：Maven 的 [ERROR] 段、编译错误、Gradle 的 What went wrong 段。 */
    private fun isDiagnostic(line: String): Boolean {
        val t = line.trim()
        return t.startsWith("[ERROR]") ||
            t.startsWith("ERROR") ||
            t.startsWith("error:") ||
            t.startsWith("e: ") ||
            t.startsWith("FAILURE:") ||
            t.startsWith("FAILED") ||
            t.startsWith("Caused by:") ||
            t.contains("<<< FAILURE") ||
            t.contains("<<< ERROR") ||
            t.contains("There are test failures") ||
            t.contains("Failed to execute goal") ||
            t.contains("What went wrong")
    }

    /** 堆栈帧（`\tat com.example.FooTest.bar(FooTest.java:42)`）：定位到行号靠的就是它们。 */
    private fun isStackFrame(line: String): Boolean = line.trim().startsWith("at ")

    /** 小于该长度的输出不压：噪音还没多到值得多一行说明。 */
    private const val MIN_CONDENSE_CHARS = 2_000

    /** 失败时无条件保留的末尾行数：构建工具的失败摘要总在最后。 */
    private const val FAILURE_TAIL_LINES = 40

    /** 只有出现在构建日志里的特征串，避免把普通命令输出误判成日志。 */
    private val MARKERS = listOf(
        "BUILD SUCCESS",
        "BUILD FAIL",
        "[INFO] Scanning for projects",
        "Apache Maven",
    )

    private val SUMMARY_PREFIXES = listOf(
        "[INFO] BUILD",
        "[INFO] Total time",
        "[INFO] Finished at",
        "[INFO] Building ",
        "[INFO] Results:",
        "BUILD SUCCESS",
        "BUILD FAILURE",
        "BUILD FAILED",
    )
}
