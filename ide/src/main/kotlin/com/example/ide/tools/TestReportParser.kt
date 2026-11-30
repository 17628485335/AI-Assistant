package com.example.ide.tools

import org.w3c.dom.Element
import java.io.File
import java.nio.file.Path
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/** 单个失败的测试：类名/方法名/源码位置/断言差异。 */
internal data class TestFailure(
    val className: String,
    val methodName: String,
    val location: String?,
    val expected: String?,
    val actual: String?,
    val message: String,
)

/** 一次测试运行的汇总，只保留可定位问题的信息，不保存完整日志。 */
internal data class TestReport(
    val total: Int,
    val passed: Int,
    val failed: Int,
    val errors: Int,
    val skipped: Int,
    val failures: List<TestFailure>,
) {
    fun render(exitCode: Int, seconds: Double, framework: String): String = buildString {
        // exit=0 但报告里仍有失败（多模块只跑了部分模块）同样不能算通过。
        val ok = exitCode == 0 && failed == 0 && errors == 0
        val status = if (ok) "PASSED" else "FAILED"
        appendLine(
            "结果：$total 个测试，通过 $passed，失败 $failed，错误 $errors，跳过 $skipped" +
                "（${String.format(Locale.ROOT, "%.1f", seconds)}s，$framework，exit=$exitCode，$status）",
        )
        if (total == 0) {
            // 报告文件存在但 tests=0：常见于测试被跳过、模块未配测试插件、或被 -DskipTests 过滤。
            // 不能返回空结果——调用方会把「没解析到报告」当成编译失败，这里反过来把
            // 「一个测试都没跑」当成通过，两种误判都会让模型误以为代码已被验证。
            append("未收集到任何用例：确认测试类是否被扫描到、是否被跳过；" + "构建若失败（exit=$exitCode），用 run_command 看编译错误。不要据此认为代码没问题。")
            return@buildString
        }
        // 失败明细是截断后的列表，标题必须用真实失败数（failed+errors），
        // 否则「失败 1 个」下面列出 20 条会自相矛盾。
        val problem = failed + errors
        // 通过时不额外占一行「失败详情：无」：总数那行已经说清楚了。
        if (problem == 0) return@buildString
        if (failures.isEmpty()) {
            append("失败 $problem 个，但报告里没有可解析的失败详情（可能来自其他格式的报告）。")
            return@buildString
        }
        val omitted = problem - failures.size
        appendLine("失败 $problem 个，明细列出 ${failures.size} 个${if (omitted > 0) "（其余 $omitted 个省略）" else ""}：")
        failures.forEachIndexed { index, failure ->
            appendLine("${index + 1}. ${failure.className}#${failure.methodName}")
            failure.location?.let { appendLine("   位置：$it") }
            if (failure.expected != null && failure.actual != null) {
                appendLine("   断言：期望 <${failure.expected}>，实际 <${failure.actual}>")
            }
            if (failure.message.isNotBlank()) {
                appendLine("   详情：${failure.message.lineSequence().first().take(300)}")
            }
            mojibakeHint(failure.expected, failure.actual, failure.message)?.let {
                appendLine("   ⚠ $it")
            }
        }
    }.trimEnd()

    /**
     * 乱码识别：UTF-8 字节被按 ISO-8859-1 解码时，中文会变成 `çäº` 这种连续的 Latin-1 字符。
     * 命中时给出明确的排查方向，避免模型把时间花在猜断言逻辑上。
     */
    private fun mojibakeHint(expected: String?, actual: String?, message: String): String? {
        val sample = listOfNotNull(actual, expected, message).joinToString(" ")
        val looksMojibake = MOJIBAKE.containsMatchIn(sample)
        val hasCjk = sample.any { it in '\u4E00'..'\u9FFF' }
        if (!looksMojibake || hasCjk) return null
        return "疑似字符编码不一致（UTF-8 字节被按 Latin-1/GBK 解码，典型形态如 \"çäº\"）：" +
            "检查响应 Content-Type 的 charset、String 与 byte[] 互转是否显式使用 UTF-8。"
    }

    private companion object {
        val MOJIBAKE = Regex("""[\u00C0-\u00FF]{2,}""")
    }
}

/**
 * 从 JUnit XML 报告（surefire / Gradle）里提取汇总与失败详情。
 *
 * 相比解析 stdout，XML 里天然带 `classname`、`name` 与堆栈，行号和断言信息都更准；
 * 同时避免把几万行测试日志塞进模型上下文。
 */
internal object TestReportParser {

    private val LOCATION = Regex("""\(([\w$]+\.(?:java|kt|groovy)):(\d+)\)""")
    private val EXPECTED_ANGLE = Regex("""expected:\s*<([^>]*)>\s*but was:\s*<([^>]*)>""", RegexOption.IGNORE_CASE)
    private val EXPECTED_QUOTED = Regex("""expected:\s*"([^"]*)"\s*but was:\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
    // 不能跳过 target/build：测试报告本身就在这两个目录里。
    private val SKIP_DIRS = setOf("node_modules", ".git", ".gradle", "out", "dist")

    fun collect(baseDir: Path, framework: String, sinceMillis: Long): TestReport? {
        val since = sinceMillis - 2_000
        val files = reportDirs(baseDir.toFile(), framework)
            .flatMap { dir ->
                dir.walkTopDown()
                    .maxDepth(3)
                    .filter { it.isFile && it.extension.equals("xml", ignoreCase = true) }
                    .filter { it.lastModified() >= since }
            }
        if (files.isEmpty()) return null

        var total = 0
        var failed = 0
        var errors = 0
        var skipped = 0
        val failures = ArrayList<TestFailure>()

        files.forEach { file ->
            val root = runCatching { parse(file) }.getOrNull() ?: return@forEach
            suitesOf(root).forEach { suite ->
                total += intAttr(suite, "tests")
                failed += intAttr(suite, "failures")
                errors += intAttr(suite, "errors")
                skipped += intAttr(suite, "skipped")
                failures += failuresOf(suite)
            }
        }
        // total=0 也返回报告：XML 存在却没解析出用例，本身就是需要告诉模型的事实。
        // 直接返回 null 会被调用方当成「没有报告 → 编译失败」，掩盖真正原因。
        val passed = (total - failed - errors - skipped).coerceAtLeast(0)
        return TestReport(total, passed, failed, errors, skipped, failures.take(20))
    }

    private fun reportDirs(root: File, framework: String): List<File> = root.walkTopDown()
        .maxDepth(5)
        .onEnter { it.name !in SKIP_DIRS || it == root }
        .filter { it.isDirectory }
        .filter { dir ->
            when (framework) {
                "maven" -> dir.name == "surefire-reports" && dir.parentFile?.name == "target"
                "gradle" -> dir.name == "test" && dir.parentFile?.name == "test-results"
                else -> false
            }
        }
        .toList()

    private fun parse(file: File): Element = DocumentBuilderFactory.newInstance().apply {
        // 只读本地可信报告，仍关闭 DTD 与外部实体，避免 XML 注入。
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        isExpandEntityReferences = false
        isNamespaceAware = false
    }.newDocumentBuilder().parse(file).documentElement

    /** 报告根可能是 `<testsuite>`，也可能外面套一层 `<testsuites>`。 */
    private fun suitesOf(root: Element): List<Element> {
        if (root.tagName != "testsuites") return listOf(root)
        val result = ArrayList<Element>()
        for (i in 0 until root.childNodes.length) {
            val child = root.childNodes.item(i) as? Element ?: continue
            if (child.tagName == "testsuite") result += child
        }
        return result
    }

    private fun failuresOf(suite: Element): List<TestFailure> {
        val result = ArrayList<TestFailure>()
        val cases = suite.getElementsByTagName("testcase")
        for (i in 0 until cases.length) {
            val case = cases.item(i) as? Element ?: continue
            val node = firstChild(case, "failure") ?: firstChild(case, "error") ?: continue
            val className = case.getAttribute("classname").ifBlank { "(unknown)" }
            val methodName = case.getAttribute("name").substringBefore('(').ifBlank { "(unknown)" }
            val text = node.textContent.orEmpty()
            val message = node.getAttribute("message").takeIf { it.isNotBlank() }
                ?: text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
            val location = LOCATION.find(text)?.let { "${it.groupValues[1]}:${it.groupValues[2]}" }
            val (expected, actual) = assertions(message) ?: assertions(text) ?: (null to null)
            result += TestFailure(className, methodName, location, expected, actual, message)
        }
        return result
    }

    private fun firstChild(parent: Element, tag: String): Element? {
        val nodes = parent.getElementsByTagName(tag)
        return nodes.item(0) as? Element
    }

    private fun assertions(text: String): Pair<String?, String?>? {
        EXPECTED_ANGLE.find(text)?.let { return it.groupValues[1] to it.groupValues[2] }
        EXPECTED_QUOTED.find(text)?.let { return it.groupValues[1] to it.groupValues[2] }
        return null
    }

    private fun intAttr(element: Element, name: String): Int =
        element.getAttribute(name).toIntOrNull() ?: 0
}
