package com.example.ide.context

import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * 项目结构摘要：turn_context 里唯一能说明「项目有多大」的字段。
 *
 * 没有它时，模型只看得到「N modified files」，会把全项目审查收窄成只审那几个改动文件。
 */
class TurnContextBuilderLayoutTest {

    @Test
    fun `reports modules and source files, skipping build output`(@TempDir dir: File) {
        File(dir, "service-a").apply { mkdirs() }.let { File(it, "pom.xml").writeText("<project/>") }
        File(dir, "service-b").apply { mkdirs() }.let { File(it, "build.gradle.kts").writeText("") }
        File(dir, "service-a/src").mkdirs()
        File(dir, "service-a/src/A.java").writeText("class A {}")
        File(dir, "service-b/B.kt").writeText("class B")
        // 构建产物不算源码，也不该参与模块识别。
        File(dir, "target").mkdirs()
        File(dir, "target/Ignored.java").writeText("class X {}")

        val label = TurnContextBuilder.computeLayout(dir)

        assertNotNull(label)
        assertTrue(label!!.contains("2 modules (service-a, service-b)"), label)
        assertTrue(label.contains("~2 source files"), label)
    }

    @Test
    fun `single module project reports source files only`(@TempDir dir: File) {
        File(dir, "src").mkdirs()
        File(dir, "src/Main.java").writeText("class Main {}")

        val label = TurnContextBuilder.computeLayout(dir)

        assertNotNull(label)
        // 根目录没有构建文件：不谎报模块数，只给量级。
        assertTrue(label!!.contains("source files"), label)
        assertTrue(!label.contains("modules"), label)
    }

    @Test
    fun `counts sources nested deep inside a maven module`(@TempDir dir: File) {
        // 真实 Maven 布局：模块/src/main/java/com/example/... 的源码在第 9 层以上。
        // 按深度截断（旧实现 maxDepth=8）会把它们全部漏掉——实测 1105 个 Java 只报出 ~11。
        File(dir, "upms-biz").apply { mkdirs() }.let { File(it, "pom.xml").writeText("<project/>") }
        val pkg = File(dir, "upms-biz/src/main/java/com/example/upms/admin/service/impl").apply { mkdirs() }
        repeat(3) { index -> File(pkg, "Service$index.java").writeText("class Service$index {}") }

        val label = TurnContextBuilder.computeLayout(dir)

        assertNotNull(label)
        assertTrue(label!!.contains("1 modules (upms-biz)"), label)
        assertTrue(label.contains("~3 source files"), label)
    }
}
