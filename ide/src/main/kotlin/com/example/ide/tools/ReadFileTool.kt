package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParams
import com.intellij.openapi.project.Project
import java.nio.file.Files
import java.nio.file.Path

@ToolMeta(
    name = "read_file",
    description = "读取文件内容。先定位再读取：大文件先用 search_code / find_symbol / list_directory 找到目标，" +
        "再用 range 只读需要的行（如 range=\"120-180\"）。不带 range 且文件超过 400 行时只返回前 400 行，" +
        "并提示下一段该用哪个 range。只想知道某个类名/坐标/关键字在不在时，用 pattern 搜串，不要整份读。" +
        "正文每行都带 `L12: ` 行号，引用位置可直接照抄；整段复制给 apply_edit/edit_lines 也行，行号会自动去掉。" +
        "符号链接会在结果头注明指向，不用再读一遍目标文件。",
    icon = ToolIcons.READ_FILE,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "path", description = "文件路径", required = true),
        ToolParam(
            name = "range",
            description = "行范围，支持 \"120-180\"、\"120-\"、\"-180\"、\"42\"；省略表示从第 1 行开始读（超长会截断）；" +
                "只给单行时会自动带上前后 40 行上下文，不用担心只拿到一行",
            required = false,
        ),
        ToolParam(
            name = "pattern",
            description = "只返回包含该字符串的行（不区分大小写，可配 range 限定行段）；" +
                "多个关键字用 | 连接表示「或」。确认某个类名/坐标/关键字在不在文件里时用它，一行就够了，不要整份读",
            required = false,
        ),
    ],
)
class ReadFileTool(private val project: Project) {
    fun handle(args: Map<String, Any?>): String {
        val cwd = args[ToolParams.CWD] as? String
        val path = args["path"] as? String ?: throw IllegalArgumentException("缺少 path 参数")
        val range = args["range"] as? String
        val file = ToolPaths.resolveFile(project, cwd, path)
        // 带 pattern 只回命中的行：「有没有」这类问题不该把整个文件买一遍。
        val pattern = (args["pattern"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        if (pattern != null) return ToolText.truncate(ToolText.searchFile(file, pattern, range))
        // 符号链接说明附在 readFileRange 头部一起算预算：在外面拼接会挤掉尾部的 range 提示。
        return ToolText.truncate(ToolText.readFileRange(file, range, note = symlinkNote(file)))
    }

    /**
     * 符号链接提示：`link.sh -> run.sh` 这类文件按名字看不出是同一个。
     *
     * 实测一次会话里把 link.sh 与 run.sh 各读了一遍（6889 字逐字节相同），
     * 头部说明一句目标，模型就不会再去读第二份。
     */
    private fun symlinkNote(file: Path): String? = runCatching {
        if (!Files.isSymbolicLink(file)) return@runCatching null
        val link = Files.readSymbolicLink(file)
        val target = if (link.isAbsolute) link.normalize() else file.parent.resolve(link).normalize()
        val root = ToolPaths.root(project)
        val targetLabel = if (target.startsWith(root)) ToolPaths.relative(root, target) else target.toString()
        "[${ToolPaths.relative(root, file)} 是符号链接，指向 $targetLabel：内容与目标文件完全相同，不必再单独读它]\n"
    }.getOrNull()
}
