package com.example.ide.tools

import com.example.core.tool.ToolFailure
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

/**
 * 构建工具可执行文件的解析：wrapper → 项目内 tools/<发行包>/bin → 环境变量 → PATH。
 *
 * 沙箱 IDE 的 PATH 通常不带 mvn / gradle（用 Homebrew 或专目录安装时尤其如此），
 * 直接写裸命令名会得到 exit=2 “command not found”，模型会把它当成测试失败。
 *
 * 这套顺序原先只服务于 run_tests，而 run_command 里裸写 mvn 一样会失败——
 * 两个工具共用一份，才不会出现「run_tests 找不到就退化成 run_command、
 * run_command 里同样找不到」的来回折腾。
 */
internal object BuildCommands {

    /** 构建工具的坐标：wrapper 脚本名、命令名、可指向安装目录的环境变量。 */
    data class Spec(val wrapper: String, val name: String, val envKeys: List<String>)

    val MAVEN = Spec(wrapper = "mvnw", name = "mvn", envKeys = listOf("MAVEN_HOME", "M2_HOME"))
    val GRADLE = Spec(wrapper = "gradlew", name = "gradle", envKeys = listOf("GRADLE_HOME"))
    val NPM = Spec(wrapper = "", name = "npm", envKeys = emptyList())

    /** 目录里有哪个构建文件；多模块仓库中的模块目录同样适用。 */
    fun specFor(dir: Path): Spec? = when {
        Files.isRegularFile(dir.resolve("pom.xml")) -> MAVEN
        Files.isRegularFile(dir.resolve("build.gradle.kts")) ||
            Files.isRegularFile(dir.resolve("build.gradle")) -> GRADLE
        Files.isRegularFile(dir.resolve("package.json")) -> NPM
        else -> null
    }

    /** 命令行首段对应的构建工具；不是构建命令时返回 null。 */
    fun specOf(command: String): Spec? = when (command) {
        "mvn" -> MAVEN
        "gradle" -> GRADLE
        "npm" -> NPM
        else -> null
    }

    /**
     * 把 run_command 里的裸构建命令换成可执行文件的真实路径。
     *
     * 只在 PATH 里确实找不到时才替换：已经能解析的命令保持原样，
     * 模型传的参数与界面上回显的命令都不变。
     */
    fun rewrite(dir: Path, tokens: List<String>): List<String> {
        val first = tokens.firstOrNull() ?: return tokens
        // 已经带路径（./gradlew、tools/apache-maven-3.9.9/bin/mvn）：那是模型指定的位置，不动。
        if (first.contains('/') || first.contains(File.separatorChar)) return tokens
        val spec = specOf(first)
        if (spec == null) {
            // 裸写 wrapper 名也常见：就地能找到就用绝对路径，省掉一次「command not found」。
            val local = dir.resolve(first)
            return if (first in WRAPPER_NAMES && Files.isExecutable(local)) {
                listOf(local.toString()) + tokens.drop(1)
            } else {
                tokens
            }
        }
        if (pathExecutable(spec.name)) return tokens
        val executable = locate(dir, spec) ?: throw ToolFailure(missing(spec, HOWTO_RUN_COMMAND))
        return listOf(executable) + tokens.drop(1)
    }

    /**
     * 按顺序找构建工具，全都没有时返回 null。
     *
     * 命中 PATH 时返回裸命令名（执行结果与用户预期一致）；其余情况返回绝对路径，
     * 因为它不在 PATH 里，裸名字根本执行不了。
     */
    fun locate(dir: Path, spec: Spec): String? {
        if (spec.wrapper.isNotEmpty()) {
            val wrapper = dir.resolve(spec.wrapper)
            if (Files.isExecutable(wrapper)) return wrapper.toString()
        }
        findInTools(dir, spec.name)?.let { return it.toString() }
        spec.envKeys.firstNotNullOfOrNull { key ->
            System.getenv(key)
                ?.takeIf { it.isNotBlank() }
                ?.let { Path.of(it).resolve("bin").resolve(spec.name) }
                ?.takeIf { Files.isExecutable(it) }
        }?.let { return it.toString() }
        if (pathExecutable(spec.name)) return spec.name
        return null
    }

    /** 找不到时的提示：写清查过哪些位置，并给出下一步能照做的写法。 */
    fun missing(spec: Spec, howTo: String): String = buildString {
        append("找不到 ").append(spec.name).append("（已查：wrapper / tools/**/bin")
        if (spec.envKeys.isNotEmpty()) append(" / ").append(spec.envKeys.joinToString("/"))
        append(" / PATH）。\n").append(howTo)
    }

    /** PATH 里是否真的存在该可执行文件；避免返回裸命令名后得到 exit=2。 */
    fun pathExecutable(name: String): Boolean = System.getenv("PATH").orEmpty()
        .split(File.pathSeparatorChar)
        .asSequence()
        .filter { it.isNotBlank() }
        .any { Files.isExecutable(Path.of(it, name)) }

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

    /** 不带路径的 wrapper 命令名：就地（执行目录下）探测一次就够。 */
    private val WRAPPER_NAMES = setOf("mvnw", "gradlew")

    /** 向上查找 tools 目录的最大层数：多模块仓库常见 2-3 层。 */
    private const val MAX_UPWARD_LEVELS = 6

    /** tools 目录内的最大搜索深度：tools/apache-maven-3.9.9/bin/mvn 是 3 层。 */
    private const val TOOLS_MAX_DEPTH = 4

    /** run_command 场景的下一步：它自己就能带绝对路径，不必转去别的工具。 */
    const val HOWTO_RUN_COMMAND = "如果它装在别处，请直接传绝对路径；也可以用 list_directory 找 tools/ 下的 bin。"

    /** run_tests 场景的下一步：兜底是手写一条能跑的命令。 */
    const val HOWTO_RUN_TESTS = "改用 run_command 并给出绝对路径，如 `…/mvn -q -B test`。"
}
