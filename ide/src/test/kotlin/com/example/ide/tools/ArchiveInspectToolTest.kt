package com.example.ide.tools

import com.example.core.tool.ToolOutput
import com.intellij.openapi.project.Project
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * `archive_inspect` 的存在理由：确认「打包产物里到底有什么」必须一次问完。
 *
 * 实测一次打包任务为这件事连开了六七轮请求：`unzip -l` 被拦、`jar tf` 被拦、
 * 换成脚本再看、路径写错重来。这些断言盯的就是「一次调用能不能给出可读的结论」。
 */
class ArchiveInspectToolTest {

    @Test
    fun `lists archive contents grouped by directory`(@TempDir dir: Path) {
        writeZip(
            dir.resolve("demo.zip"),
            "META-INF/MANIFEST.MF" to "x",
            "com/example/Demo.class" to "x".repeat(2048),
            "com/example/DemoKt.class" to "y".repeat(1024),
            "com/example/util/Helper.class" to "z",
        )

        val text = ArchiveInspectTool(projectAt(dir))
            .handle(mapOf("path" to "demo.zip")).toString()

        assertTrue(text.contains("4 项"), "条目数要直接报出来：$text")
        // 条目少于一页时直接全列：聚合反而把要看的东西藏起来。
        assertTrue(text.contains("com/example/util/Helper.class"), "条目少时必须逐条列出：$text")
        assertTrue(text.contains("class×3"), "扩展名统计要能回答「打进了几个类」：$text")
    }

    @Test
    fun `glob narrows to matching entries`(@TempDir dir: Path) {
        writeZip(
            dir.resolve("demo.jar"),
            "META-INF/plugin.xml" to "x",
            "META-INF/services/com.example.Tool" to "y",
            "com/example/Demo.class" to "z",
        )

        val text = ArchiveInspectTool(projectAt(dir))
            .handle(mapOf("path" to "demo.jar", "glob" to "META-INF/**")).toString()

        assertTrue(text.contains("命中 2 项"), "glob 命中数要写明：$text")
        assertTrue(text.contains("plugin.xml"))
        assertFalse(text.contains("Demo.class"), "被 glob 滤掉的条目不该出现：$text")
    }

    @Test
    fun `glob with no match reports no new info`(@TempDir dir: Path) {
        writeZip(dir.resolve("demo.jar"), "com/example/Demo.class" to "z")

        val output = ArchiveInspectTool(projectAt(dir))
            .handle(mapOf("path" to "demo.jar", "glob" to "**/*.properties"))

        val zero = output as? ToolOutput ?: error("零命中必须带控制位，而不是一段普通文本")
        assertTrue(zero.noNewInfo)
        assertTrue(zero.text.contains("没有匹配 `**/*.properties` 的条目"), zero.text)
        // 「换个 glob 再查一次通常也查不到」——否则模型会把零命中当成一次进展反复重试。
        assertTrue(zero.text.contains("换个 glob 再查一次通常也查不到"), zero.text)
    }

    @Test
    fun `non zip file fails with the real cause`(@TempDir dir: Path) {
        Files.writeString(dir.resolve("not-a-zip.zip"), "plain text")

        val error = runCatching {
            ArchiveInspectTool(projectAt(dir)).handle(mapOf("path" to "not-a-zip.zip"))
        }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException, "错误类型要能被 agent 当业务失败处理")
        assertTrue(error!!.message!!.contains("无法作为 zip/jar 打开"), error.message!!)
    }

    @Test
    fun `missing archive fails instead of returning empty`(@TempDir dir: Path) {
        val error = runCatching {
            ArchiveInspectTool(projectAt(dir)).handle(mapOf("path" to "nope.zip"))
        }.exceptionOrNull()

        assertEquals(IllegalArgumentException::class.java, error?.javaClass)
        assertTrue(error!!.message!!.contains("文件不存在"), error.message!!)
    }

    private fun writeZip(target: Path, vararg entries: Pair<String, String>) {
        ZipOutputStream(Files.newOutputStream(target)).use { zip ->
            entries.forEach { (name, body) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(body.toByteArray())
                zip.closeEntry()
            }
        }
    }

    /** 只提供 `basePath` 的 Project 替身：路径解析只通过它定位项目根目录。 */
    private fun projectAt(dir: Path): Project {
        val loader = Project::class.java.classLoader
        return Proxy.newProxyInstance(loader, arrayOf(Project::class.java)) { proxy, method, args ->
            when (method.name) {
                "getBasePath", "basePath" -> dir.toString()
                "toString" -> "project@${dir.fileName}"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    else -> null
                }
            }
        } as Project
    }
}