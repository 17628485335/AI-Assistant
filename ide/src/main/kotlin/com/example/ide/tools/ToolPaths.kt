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
        if (mustExist) require(Files.isRegularFile(target)) { "文件不存在或不是普通文件: $target" }
        return target
    }

    fun resolveTarget(project: Project, cwd: Any?, path: Any?): Path =
        resolveFile(project, cwd, path, mustExist = false)

    fun relative(base: Path, target: Path): String =
        base.toAbsolutePath().normalize()
            .relativize(target.toAbsolutePath().normalize())
            .toString()
            .replace(File.separatorChar, '/')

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

        require(target.startsWith(root)) { "路径超出项目范围: $target" }
        return target
    }
}
