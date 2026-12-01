package com.example.ide.tools

import com.intellij.openapi.project.Project
import java.io.File
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.nio.file.Paths

object ToolPaths {

    fun root(project: Project): Path =
        project.basePath?.let { Paths.get(it).toAbsolutePath().normalize() }
            ?: Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize()

    fun resolveDirectory(project: Project, cwd: Any?, path: Any?): Path {
        val root = root(project)
        val base = resolveCwd(root, cwd)
        val target = resolve(root, base, path ?: ".")
        require(Files.isDirectory(target)) { "不是目录: $target" }
        return target
    }

    fun resolveFile(project: Project, cwd: Any?, path: Any?, mustExist: Boolean = true): Path {
        val root = root(project)
        val base = resolveCwd(root, cwd)
        val raw = path as? String ?: throw IllegalArgumentException("缺少 path 参数")
        val target = resolve(root, base, raw)
        if (!mustExist) return target

        // 区分「不存在」「是目录」「非常规文件」：模型只有拿到准确原因才能自我纠正。
        if (Files.isDirectory(target)) {
            throw IllegalArgumentException("是目录，不是文件: $target（读取目录请用 list_directory）")
        }
        if (!Files.exists(target)) {
            throw IllegalArgumentException(missingFileMessage(target))
        }
        require(Files.isRegularFile(target)) { "不是普通文件: $target" }
        return target
    }

    /** 文件不存在时附带同目录条目，避免模型反复猜测 pom.xml / build.gradle 之类的约定路径。 */
    private fun missingFileMessage(target: Path, limit: Int = 12): String = buildString {
        append("文件不存在: ").append(target)
        val entries = siblingEntries(target.parent, limit)
        if (entries.isNotEmpty()) {
            append("；同目录可用条目: ").append(entries.joinToString(", "))
        }
    }

    private fun siblingEntries(dir: Path?, limit: Int): List<String> {
        if (dir == null || !Files.isDirectory(dir)) return emptyList()
        return dir.toFile().listFiles()
            ?.sortedBy { it.name }
            ?.take(limit)
            ?.map { if (it.isDirectory) it.name + "/" else it.name }
            .orEmpty()
    }

    fun resolveTarget(project: Project, cwd: Any?, path: Any?): Path =
        resolveFile(project, cwd, path, mustExist = false)

    fun relative(base: Path, target: Path): String =
        base.toAbsolutePath().normalize()
            .relativize(target.toAbsolutePath().normalize())
            .toString()
            .replace(File.separatorChar, '/')

    /**
     * agent 把超大工具结果溢出到的目录（见 ReActAgent.capToolContent）。
     *
     * 它在项目之外，但必须读得回来：工具结果里会写「完整输出已写入 …，可用 read_file 查看」，
     * 范围校验如果把它拦下来，模型只能反复碰壁。只放行这一个子目录，其余项目外路径仍拒绕。
     */
    private val spillDirectory: Path by lazy {
        Paths.get(System.getProperty("java.io.tmpdir"), "praxis-tool-output")
            .toAbsolutePath()
            .normalize()
    }

    private fun resolveCwd(root: Path, cwd: Any?): Path {
        val raw = cwd as? String ?: return root
        if (raw.isBlank()) return root
        val target = resolve(root, root, raw)
        require(Files.isDirectory(target)) { "执行目录不存在或不是目录: $target" }
        return target
    }

    private fun resolve(root: Path, base: Path, path: Any): Path {
        val raw = path as? String ?: throw IllegalArgumentException("路径参数必须是字符串")
        if (raw.isBlank()) throw IllegalArgumentException("路径不能为空")

        val candidate = try {
            Paths.get(raw)
        } catch (e: InvalidPathException) {
            throw IllegalArgumentException("非法路径: $raw")
        }

        val target = if (candidate.isAbsolute) {
            candidate.normalize()
        } else {
            base.resolve(candidate).normalize()
        }

        require(target.startsWith(root) || target.startsWith(spillDirectory)) {
            // 只说「超出范围」模型只能反复碰壁：run_command 能把东西写到任何地方（-DoutputFile=/tmp/x），
            // 而读又被拦下来，下一步它只能再猜。这里直接给出能走通的那条路。
            "路径超出项目范围: $target。只能访问项目内文件，或工具输出目录 $spillDirectory；" +
                "项目外的内容请用 run_command 读取（例如 cat $target）。"
        }
        return target
    }
}
