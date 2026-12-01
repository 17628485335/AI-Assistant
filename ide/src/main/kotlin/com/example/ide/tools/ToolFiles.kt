package com.example.ide.tools

import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.PathMatcher

object ToolFiles {
    /**
     * 第三方依赖的落地目录：几乎全部是别人写的代码，搜到也没用。
     *
     * 刻意不收 `tools/`：不少仓库把真正要维护的脚本/子模块放在那里，一律跳过会把代码隐起来。
     * 这类目录里的安装脚本噪声改由 search_code 的「命中来自脚本文件」提示与
     * list_directory 的产物过滤处理。
     */
    private val VENDORED_DIRS = setOf("vendor", "third_party", "thirdparty", "3rdparty", "external")

    private val SKIP_DIRS = setOf(
        ".git", ".idea", ".gradle", ".intellijplatform",
        "build", "out", "node_modules", "dist", "target", "coverage",
        ".venv", "venv", "__pycache__", ".tox",
    ) + VENDORED_DIRS

    private val BINARY_EXTENSIONS = setOf(
        // svg 是文本（XML），不列入；其余按扩展名直接判二进制。
        "png", "jpg", "jpeg", "gif", "webp", "ico",
        "zip", "jar", "class", "bin", "dat", "pdf",
        "woff", "woff2", "ttf", "eot",
    )

    /**
     * 路径中任意一段命中构建/依赖目录就跳过。
     * 只比较文件名不够：`demo-api/target/classes/x.properties` 的文件名是 `x.properties`，
     * 但整棵目录都应该排除（里面常有 GBK/ISO-8859-1 编码的构建产物）。
     */
    fun isSkipped(path: Path): Boolean = containsSkippedSegment(path)

    /**
     * 只检查 [root] 之下的路径段，根目录自身不进判断。
     *
     * 用于显式列举：用户点名要看 `.idea` / `.git` 时，被列出的目录本身不该把它自己过滤掉，
     * 否则返回的是「(空目录)」——与实际不符，还会让模型误以为目录是空的。
     * 根目录中「再往下」的构建/依赖子目录仍然跳过。
     */
    fun isSkippedBelow(root: Path, path: Path): Boolean {
        val relative = runCatching { root.relativize(path) }.getOrNull() ?: return isSkipped(path)
        return containsSkippedSegment(relative)
    }

    private fun containsSkippedSegment(path: Path): Boolean {
        for (segment in path) {
            val name = segment.fileName?.toString()?.lowercase() ?: continue
            if (name in SKIP_DIRS) return true
        }
        return false
    }

    fun isProbablyText(path: Path): Boolean {
        if (!Files.isRegularFile(path)) return false
        val name = path.fileName.toString()
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext !in BINARY_EXTENSIONS
    }

    /**
     * 编译 glob，并让开头的双星前缀也能匹配零层目录。
     *
     * Java 的 PathMatcher 在模式以「双星 + 斜杠」开头时，要求路径里至少还有一层目录，
     * 所以根目录下的 `Demo.kt` 匹配不到（这里不能把那个写法原样写出来，斜杠会让文档注释提前结束）。
     * 而工具说明、模型和 rg/git 都按「任意深度、含当前层」理解——实测这类模式因此对根目录的
     * README 报零命中，还被直接写成了「项目里没有这类文件」的结论。
     */
    fun globMatcher(pattern: String): PathMatcher {
        val fs = FileSystems.getDefault()
        val anyDepth = fs.getPathMatcher("glob:$pattern")
        val shallow = pattern.removePrefix("**/").takeIf { it != pattern }
            ?.let { fs.getPathMatcher("glob:$it") }
        return PathMatcher { path -> anyDepth.matches(path) || shallow?.matches(path) == true }
    }

    /**
     * 目标是不是「IDE 或构建工具生成的文件」。命中时返回一句告警，否则返回 null。
     *
     * 为什么要告警：实测一次「Cannot resolve symbol」的修法是往 `demo-api.iml` 里插 jar 路径。
     * 那样确实能让红波浪线消失，但 `.iml` 是 Maven 导入的产物，下一次 Reload 就被整份覆盖，
     * 问题原样复发；真正该动的是项目模型同步。工具不拦（改与不改由模型定），
     * 但必须把「这样改会在什么时候失效、正确做法是什么」写进结果，否则它下次还会这么干。
     */
    fun generatedNote(root: Path, target: Path): String? {
        val name = target.fileName?.toString().orEmpty()
        val relative = runCatching { root.relativize(target).toString() }.getOrNull() ?: name
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext == "iml") {
            return "[$relative 是 IntelliJ 模块文件（$name）：内容由 Maven/Gradle 导入生成，" +
                "下次 Reload 会被整份覆盖。要永久生效请同步项目模型（或用 project_dependencies " +
                "先确认依赖是否已在 classpath 上）。]"
        }
        // 用路径段而不是切字符串：子模块的 `sub/.idea` 同样算配置目录。
        val segments = runCatching {
            root.relativize(target).map { it.toString().lowercase() }
        }.getOrDefault(emptyList())
        if (".idea" in segments) {
            return "[$relative 属于 .idea 配置目录（IDE 生成，改完可能被覆盖或引发工作区冲突）；" +
                "属于项目设置时请提醒用户手动改。]"
        }
        val dir = segments.firstOrNull { it in BUILD_OUTPUT_DIRS }
        if (dir != null) {
            return "[$relative 在构建产物目录 $dir/ 下：重新构建即被覆盖，改动不会保留。" +
                "要改的是 src 下的源文件。]"
        }
        return null
    }

    /** 构建/依赖目录：写进去的改动活不过一次构建。 */
    private val BUILD_OUTPUT_DIRS = setOf("build", "target", "out", "dist", ".gradle", "node_modules")
}
