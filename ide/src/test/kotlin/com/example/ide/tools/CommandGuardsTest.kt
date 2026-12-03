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
            // shell 包装：统计项目规模的常见写法，内部命令逐条判定后可以放行。
            "bash -lc \"find . -name '*.java' | wc -l\"",
            "sh -c \"git status -s\"",
            "zsh -lc \"grep -rn foo src | head -20\"",
        ).forEach { command ->
            assertNull(CommandGuards.readOnlyViolation(command), "应放行：$command")
        }
    }

    /** shell 包装不能成为后门：里面每一条命令都要过同一套白名单。 */
    @Test
    fun `shell wrappers with unsafe scripts are refused`() {
        listOf(
            "bash -c \"rm -rf .\"",
            "bash -lc \"find . -delete\"",
            "bash -lc \"git checkout .\"",
            "bash -lc \"ls; rm -rf build\"",
            // 重定向、命令替换、后台执行无法逐条判定。
            "bash -c \"cat a > b\"",
            "bash -c \"echo " + '$' + "(whoami)\"",
            "bash -c \"ls &\"",
            // 只允许 -c / -lc；交互与读 stdin 不可静态判定。
            "bash -ic \"ls\"",
            "bash",
            // 套娃没有正当用途。
            "bash -lc \"bash -lc 'rm -rf .'\"",
        ).forEach { command ->
            assertNotNull(CommandGuards.readOnlyViolation(command), "应拒绝：$command")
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

    /**
     * 只读管道要能真正执行：`find ... | wc -l` 是 explorer 量项目规模的唯一手段。
     *
     * 不包装时 `run_command` 会因「不支持 `|`」整条拒掉，模型连各目录有多少文件都拿不到。
     */
    @Test
    fun `read only pipelines wrap into a shell script`() {
        val wrapped = CommandGuards.readOnlyShellWrap(
            "find thgplatform-upms-biz/src -name \"*.java\" | wc -l",
        )
        assertNotNull(wrapped)
        assertTrue(wrapped!!.startsWith("sh -c "))
        // 包装后的命令必须仍能通过 run_command 的两道静态检查，否则等于没放行。
        assertNull(CommandGuards.shellSyntaxError(wrapped))
        assertNull(CommandGuards.readOnlyViolation(wrapped))
        // 没有管道就不包装：保持原来的 argv 执行路径。
        assertNull(CommandGuards.readOnlyShellWrap("ls -la"))
    }

    /** 包装只是换执行方式，不能成为绕过白名单的后门。 */
    @Test
    fun `unsafe pipelines are not wrapped`() {
        listOf(
            "find . -delete | wc -l",
            "cat a > b | wc -l",
            "ls | rm -rf build",
            "ls | sh",
            "git checkout . | wc -l",
            "echo " + '$' + "HOME | wc -l",
            "ls; rm -rf build",
        ).forEach { command ->
            assertNull(CommandGuards.readOnlyShellWrap(command), "不应包装：$command")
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

    /**
     * 危险命令要先问用户。判据看参数而不是只看程序名：
     * `git status` / `./gradlew test` 直接跑，`git reset --hard` / `clean` 必须弹卡。
     */
    @Test
    fun `dangerous commands ask for approval`() {
        listOf(
            "rm -rf build",
            "rmdir old",
            "kill 1234",
            "find . -delete",
            "git clean -fd",
            "git reset --hard HEAD~1",
            "git checkout -- src/Main.java",
            "git push --force origin main",
            "npm uninstall lodash",
            "./gradlew clean build",
            "unzip -o dist.zip -d out",
            "bash -lc \"rm -rf build\"",
        ).forEach { command ->
            assertNotNull(CommandGuards.dangerousReason(command), "应先确认：$command")
        }
    }

    @Test
    fun `safe and hard blocked commands do not show an approval card`() {
        listOf(
            "ls -la",
            "git status -s",
            "git log --oneline -5",
            "./gradlew test",
            "mvn -q compile",
            "grep -rn TODO src",
            // 硬禁命令直接失败，画一张「允许就能跑」的卡会误导用户。
            "sudo rm -rf /",
            "shutdown -h now",
        ).forEach { command ->
            assertNull(CommandGuards.dangerousReason(command), "不应弹审批卡：$command")
        }
    }
}
