package com.example.ide.tools

import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 只读子代理的命令闸门。
 *
 * 每一条「允许」都对应一次实测里真用上的扫描手段（find / grep -rn / wc / git diff），
 * 每一条「拒绝」都是一次写能力泄漏：`find . -delete`、`git checkout .`、`mvn clean`
 * 与只读命令用的是同一个 `run_command`，只按程序名判定等于没判。
 */
class CommandGuardsTest {

    @Test
    fun `read only commands pass`() {
        listOf(
            "grep -rn --include=*.java System.getenv src",
            "find . -name *.java -type f",
            "ls -la",
            "wc -l a.java b.java",
            "head -20 pom.xml",
            "git status -s",
            "git log --oneline -5",
            "git diff --stat",
            // 无副作用的全局开关可以跳过，子命令仍要在白名单里。
            "git --no-pager diff --stat",
            "go version",
            "mvn -v",
            "gradle --version",
        ).forEach { command ->
            assertNull(CommandGuards.readOnlyViolation(command), "应放行：$command")
        }
    }

    @Test
    fun `write commands are refused`() {
        listOf(
            "rm -rf build",
            "mv a b",
            "mvn clean package",
            "./gradlew test",
            "git checkout .",
            "git add .",
            "git commit -m done",
            // 全局选项会被当成子命令之外的写法，一律拒掉而不是正则式放行。
            "git -C /tmp status",
            "git --no-pager checkout .",
            // `python -v` 不是打印版本而是进交互模式，会卡到超时。
            "python3 -v",
        ).forEach { command ->
            assertNotNull(CommandGuards.readOnlyViolation(command), "应拒绝：$command")
        }
    }

    @Test
    fun `read only programs with write arguments are refused`() {
        listOf(
            "find . -delete",
            "find . -name x -exec rm {} +",
            "sort -o out.txt in.txt",
            "tree -o tree.txt",
            "git log --output=x.txt",
            "git diff --output x.txt",
        ).forEach { command ->
            assertNotNull(CommandGuards.readOnlyViolation(command), "应拒绝：$command")
        }
    }

    /** 拒绝文案要指路：子代理不知道能跑什么、也不知道该找谁，就会反复换写法重试。 */
    @Test
    fun `refusal explains what to run instead`() {
        val message = CommandGuards.readOnlyViolation("mvn clean package")
        assertNotNull(message)
        assertTrue(message!!.contains("explorer"))
        assertTrue(message.contains("executor"))
        assertTrue(message.contains("mvn clean package"))
    }
}
