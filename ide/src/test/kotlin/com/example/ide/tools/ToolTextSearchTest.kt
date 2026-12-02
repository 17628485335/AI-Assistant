package com.example.ide.tools

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/**
 * `read_file` 的 pattern 搜串：字面优先，`A|B` 在整体没命中时按「或」拆开重搜。
 *
 * 回归的是实测里最贵的一次假阴性：89 行的配置类里有 `PUBLIC_PATHS`，
 * 模型用 `演示用接口|PUBLIC_PATHS|anyRequest` 去问，工具回「没有匹配」，
 * 随后又白读了两轮文件来确认。
 */
class ToolTextSearchTest {

    @TempDir
    lateinit var dir: Path

    private fun file(name: String, body: String): Path =
        dir.resolve(name).also { Files.writeString(it, body) }

    @Test
    fun `alternation pattern falls back to or-semantics`() {
        val target = file(
            "SecurityConfig.java",
            """
            class SecurityConfig {
                // 公开接口：登录、注册、演示用接口
                private static final String[] PUBLIC_PATHS = {"/api/auth/login"};
                http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated());
            }
            """.trimIndent() + "\n",
        )

        val text = ToolText.searchFile(target, "演示用接口|PUBLIC_PATHS|anyRequest")

        // 三个关键字各命中一行；同时说明「| 已按或拆开」，模型不必再复核。
        assertTrue(text.contains("L2:"), text)
        assertTrue(text.contains("L3:"), text)
        assertTrue(text.contains("L4:"), text)
        assertTrue(text.contains("按「或」拆成"), text)
    }

    @Test
    fun `literal pipe still matches without splitting`() {
        val target = file("Pipe.kt", "val ok = a || b\nval other = c\n")

        val text = ToolText.searchFile(target, "a || b")

        // 整体字面命中时不该走拆分分支：一旦拆开，`c` 那行也会被当成命中。
        assertTrue(text.contains("L1:"), text)
        assertFalse(text.contains("L2:"), text)
        assertFalse(text.contains("按「或」拆成"), text)
    }

    @Test
    fun `zero hit does not claim the content is absent`() {
        val target = file("Empty.java", "class A {}\n")

        val text = ToolText.searchFile(target, "NotThere")

        // 旧文案断言「这就是结论——不存在」，把「关键字没写对」说成了「文件里没有」。
        assertFalse(text.contains("这就是结论"), text)
        assertTrue(text.contains("search_code"), text)
        assertTrue(text.contains("regex=true"), text)
    }

    @Test
    fun `zero hit names the keywords it actually searched`() {
        val target = file("Config.java", "class A {}")

        val text = ToolText.searchFile(target, "NotHere|AlsoGone")

        // 已经按「或」拆开逐个搜过：回执必须点名这两个关键字，
        // 否则模型会以为 `|` 没被当成分隔符，又去白读一轮。
        assertTrue(text.contains("NotHere"), text)
        assertTrue(text.contains("AlsoGone"), text)
        assertTrue(text.contains("拆成 2 个关键字"), text)
    }

    @Test
    fun `escaped pattern explains why it was not split`() {
        val target = file("Escaped.kt", "class A {}")

        val text = ToolText.searchFile(target, """Foo\(|Bar\(""")

        // 带反斜杠转义本就不拆：必须说明「没拆」并指出字面量搜不到正则写法。
        assertTrue(text.contains("未按 | 拆分"), text)
        assertTrue(text.contains("regex=true"), text)
    }
}
