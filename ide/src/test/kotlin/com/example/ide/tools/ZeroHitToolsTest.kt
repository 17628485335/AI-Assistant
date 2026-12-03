package com.example.ide.tools

import com.example.core.tool.ToolOutput
import com.intellij.openapi.project.Project
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.nio.file.Path

/**
 * 零命中 / 空目录的结果必须自己声明「没有新信息」。
 *
 * 为什么单测这一条：这类结果长度够长、每次又都不同，agent 的指纹判重永远抓不到，
 * 只要没有这个控制位，「搜不到 → 换个词再搜」每轮都会被当成一步进展（实测白跑了六轮）。
 * 工具侧没有 Project 也能跑——路径解析只用到 `basePath`，用动态代理给一个临时目录即可。
 */
class ZeroHitToolsTest {

    @Test
    fun `glob with no match reports no new info`(@TempDir dir: Path) {
        Files.writeString(dir.resolve("Demo.kt"), "class Demo")

        val output = GlobFileTool(projectAt(dir)).handle(mapOf("pattern" to "**/*.md"))

        assertTrue(output is ToolOutput, "零匹配必须带控制位，而不是一段普通文本")
        val zero = output as ToolOutput
        assertTrue(zero.noNewInfo)
        // 结论语气而不是「没找到」：否则模型会换个相近的 pattern 再试一次。
        assertTrue(zero.text.contains("零匹配就是结论"))
    }

    @Test
    fun `glob with a match stays an ordinary result`(@TempDir dir: Path) {
        // 文件直接在根目录：`**/*.kt` 按 rg/git 语义应该能匹配到它（Java 原生 glob 不能），
        // 否则「项目里有 .kt 吗」会被零命中直接答成「没有」。
        Files.writeString(dir.resolve("Demo.kt"), "class Demo")

        val output = GlobFileTool(projectAt(dir)).handle(mapOf("pattern" to "**/*.kt"))

        assertFalse(output is ToolOutput, "有命中是正常结果，不该被当成「没有收获」")
        assertTrue(output.toString().contains("Demo.kt"))
    }

    @Test
    fun `empty directory reports no new info`(@TempDir dir: Path) {
        val output = ListDirectoryTool(projectAt(dir)).handle(mapOf("path" to "."))

        val empty = output as? ToolOutput ?: error("空目录必须带控制位，而不是一段普通文本")
        assertTrue(empty.noNewInfo)
        assertTrue(empty.text.contains("(空目录)"))
        assertTrue(empty.text.contains("没有条目就是结论"))
    }

    @Test
    fun `listing filtered out by glob says so instead of claiming the directory is empty`(@TempDir dir: Path) {
        Files.writeString(dir.resolve("Demo.kt"), "class Demo")

        val output = ListDirectoryTool(projectAt(dir)).handle(mapOf("path" to ".", "glob" to "**/*.md"))

        val filtered = output as? ToolOutput ?: error("零命中必须带控制位")
        assertTrue(filtered.noNewInfo)
        // 目录里是有文件的，说「空目录」会让模型按错误的前提继续。
        assertFalse(filtered.text.contains("(空目录)"))
        assertTrue(filtered.text.contains("(没有符合 glob 的条目)"))
    }

    @Test
    fun `glob limited by explicit max_depth says deeper files were not searched`(@TempDir dir: Path) {
        Files.createDirectories(dir.resolve("a/b/c"))
        Files.writeString(dir.resolve("a/b/c/Deep.kt"), "class Deep")

        val output = ListDirectoryTool(projectAt(dir)).handle(
            mapOf("path" to ".", "glob" to "**/*.kt", "max_depth" to 2),
        )

        val limited = output as? ToolOutput ?: error("零命中必须带控制位")
        // 深度受限时「换个更深的范围再试」是正确动作，不能被标成没有新信息而去重掉。
        assertFalse(limited.noNewInfo)
        assertTrue(limited.text.contains("只遍历到 max_depth=2"))
        assertTrue(limited.text.contains("glob_files"))
    }

    @Test
    fun `non-empty listing stays an ordinary result`(@TempDir dir: Path) {
        Files.writeString(dir.resolve("Demo.kt"), "class Demo")

        val output = ListDirectoryTool(projectAt(dir)).handle(mapOf("path" to "."))

        assertFalse(output is ToolOutput, "列到了东西就是正常结果")
        assertTrue(output.toString().contains("Demo.kt"))
    }

    /** 只提供 `basePath` 的 Project 替身：这些工具只通过它定位项目根目录。 */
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
