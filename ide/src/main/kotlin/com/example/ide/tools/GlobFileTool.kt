package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolOutput
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.example.core.tool.ToolParams
import com.intellij.openapi.project.Project
import java.nio.file.Files
import java.nio.file.Path
import java.util.stream.Stream

@ToolMeta(
    name = "glob_files",
    description = "按 glob 模式查找文件，如 **/*.kt、src/**/*.java。",
    icon = ToolIcons.GLOB_FILES,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "pattern", description = "glob 模式", required = true),
        ToolParam(name = "max_results", type = ToolParamType.INTEGER, description = "最多返回数量，默认 50"),
    ],
)
class GlobFileTool(private val project: Project) {
    /** 返回 String 或 [ToolOutput]：零匹配要额外带一个「没有新信息」的控制位。 */
    fun handle(args: Map<String, Any?>): Any {
        val cwd = args[ToolParams.CWD] as? String
        val pattern = args["pattern"] as? String ?: throw IllegalArgumentException("缺少 pattern 参数")
        val maxResults = (args["max_results"] as? Number)?.toInt()?.coerceIn(1, 500) ?: 50
        val base = ToolPaths.resolveDirectory(project, cwd, ".")
        val matcher = try {
            ToolFiles.globMatcher(pattern)
        } catch (_: Exception) {
            return "非法 glob 模式: $pattern"
        }

        val files = Files.walk(base).use { stream: Stream<Path> ->
            stream
                .filter { Files.isRegularFile(it) }
                .filter { !ToolFiles.isSkippedBelow(base, it) }
                .filter { matcher.matches(base.relativize(it)) }
                .map { ToolPaths.relative(base, it) }
                .sorted()
                .limit((maxResults + 1).toLong())
                .toList()
        }

        if (files.isEmpty()) {
            // 零匹配就是结论，不是「还没找到」。实测模型会换个相近的 pattern 反复试
            //（`**/*.md` → `*.md` → `*.MD`），每次都拿一个空结果、每轮都当成一步进展。
            // 把话说死，并用 noNewInfo 告诉 agent 这一步没有收获。
            return ToolOutput("(没有匹配的文件)$GLOB_ZERO_NOTE", noNewInfo = true)
        }
        // `**/README*` 这类不带路径约束的模式会把随仓库附带的工具链（tools/apache-maven-3.9.9/…）
        // 一起拉进来。不隐藏——不少仓库把真实脚本放在 tools/ 下——但把它们排到末尾并说明，
        // 否则模型会以为第一屏就是项目自身的文件（实测据此去读了安装包的 README）。
        val (projectFiles, toolchainFiles) = files.take(maxResults)
            .partition { it.substringBefore('/') !in TOOLCHAIN_DIRS }
        val shown = projectFiles + toolchainFiles
        val more = if (files.size > maxResults) "\n... [只显示前 $maxResults 个，用更精确的 pattern 缩小范围]" else ""
        val note = if (toolchainFiles.isEmpty()) "" else {
            "\n\n[其中 ${toolchainFiles.size} 个在 tools/、bin/ 等工具链目录下（多是随仓库带的安装包），已排在末尾]"
        }
        return ToolText.truncate(shown.joinToString("\n") + more + note, ToolText.LIST_MAX_CHARS)
    }

    /** 随仓库附带的工具链/安装包目录：命中后排到末尾并标注，不进 [ToolFiles] 的全局跳过名单。 */
    private val TOOLCHAIN_DIRS = setOf("tools", "toolchain", "bin", "sbin", "ext")

    /** 零匹配的结论语气：封死「换个近义 pattern 再试」，只留「模式写错了」这一种重试理由。 */
    private val GLOB_ZERO_NOTE = "\n（零匹配就是结论：这个目录下没有符合该模式的文件——" +
        "不要换个相近的 pattern 反复试；只有怀疑模式本身写错时（模式是相对执行目录匹配的）才改一次再试。）"
}
