package com.example.ide.tools

import com.example.core.tool.ToolFailure
import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.example.core.tool.ToolParams
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import java.io.IOException
import java.nio.file.Files

/**
 * 文件系统写操作：删除与移动。
 *
 * 为什么要专门做工具：模型清理自己造的探测文件、搬测试文件时只能用 `run_command rm/mv`，
 * 那条路既不受项目边界约束（ToolPaths 的范围校验管不到），也不会同步 IDE 的 VFS：
 * 删/搬之后打开的编辑器、搜索索引、补全缓存都可能指向已经不存在的路径。
 * 走 VFS 写命令则一步到位，撤销（Ctrl+Z）也能还原。
 */
@ToolMeta(
    name = "delete_path",
    description = "删除项目内的文件或目录。删除目录必须传 recursive=true，且需要 confirm=true。" +
        "清理临时探测文件、废弃源码时用它，不要用 run_command rm。" +
        "成功后会像写文件一样出现在「本轮变更」里，可撤销恢复。",
    icon = ToolIcons.DELETE,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "path", description = "要删除的文件或目录", required = true),
        ToolParam(
            name = "recursive",
            type = ToolParamType.BOOLEAN,
            description = "目标是目录时必须为 true：连同其内容一起删除",
        ),
        ToolParam(
            name = "confirm",
            type = ToolParamType.BOOLEAN,
            description = "删除目录时必须为 true：明确确认不可逆操作",
        ),
    ],
)
class DeletePathTool(private val project: Project) {

    fun handle(args: Map<String, Any?>): String {
        val target = ToolPaths.resolveTarget(project, args[ToolParams.CWD], args["path"])
        if (!Files.exists(target)) throw ToolFailure("路径不存在: $target")

        val relative = ToolPaths.relative(ToolPaths.root(project), target)
        if (relative.isBlank() || relative == ".") throw ToolFailure("不能删除项目根目录")
        val top = relative.substringBefore('/')
        if (top in PROTECTED) {
            throw ToolFailure("$top 是受保护目录，禁止通过工具删除；需要时请手动处理。")
        }

        val isDirectory = Files.isDirectory(target)
        val recursive = args["recursive"] as? Boolean ?: false
        val confirm = args["confirm"] as? Boolean ?: false
        // 目录是批量删除，误删的代价远大于一个文件：要求两个标记都显式给出。
        if (isDirectory && !recursive) throw ToolFailure("$relative 是目录：连同内容删除请传 recursive=true")
        if (isDirectory && !confirm) throw ToolFailure("删除目录不可撤销：确认请同时传 confirm=true")

        val requestor = this
        var deleted = 0
        ApplicationManager.getApplication().invokeAndWait {
            WriteCommandAction.runWriteCommandAction(project) {
                val file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(target)
                if (file != null) deleted = deleteRecursively(file, requestor)
            }
        }
        if (deleted == 0) throw ToolFailure("删除失败（文件可能已被其他进程移走）: $relative")
        return "已删除 $relative" + if (isDirectory) "（$deleted 项）" else ""
    }

    private companion object {
        /** 这些目录一删就是灾难（git 历史、IDE 配置），交给用户手动处理。 */
        val PROTECTED = setOf(".git", ".idea", ".gradle")
    }
}

@ToolMeta(
    name = "move_path",
    description = "移动或重命名项目内的文件/目录，自动创建目标父目录。" +
        "改包路径、搬测试文件时用它，不要用 run_command mv。只改符号名请用 rename_symbol。",
    icon = ToolIcons.MOVE,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "path", description = "源文件或目录", required = true),
        ToolParam(name = "to", description = "目标路径（含新文件名）；目录不同即移动，名字不同即重命名", required = true),
        ToolParam(
            name = "overwrite",
            type = ToolParamType.BOOLEAN,
            description = "目标已存在时是否覆盖，默认 false",
        ),
    ],
)
class MovePathTool(private val project: Project) {

    fun handle(args: Map<String, Any?>): String {
        val cwd = args[ToolParams.CWD]
        val from = ToolPaths.resolveTarget(project, cwd, args["path"])
        val to = ToolPaths.resolveTarget(project, cwd, args["to"])
        if (from == to) throw ToolFailure("目标与源相同: $to")
        if (!Files.exists(from)) throw ToolFailure("源路径不存在: $from")
        // 把目录搬进自己的子目录会无限递归，VFS 也会报错，提前拦下更清楚。
        if (Files.isDirectory(from) && to.startsWith(from)) {
            throw ToolFailure("不能把目录移动到它自己的子目录: $from → $to")
        }
        val overwrite = args["overwrite"] as? Boolean ?: false

        val requestor = this
        var failure: String? = null
        ApplicationManager.getApplication().invokeAndWait {
            WriteCommandAction.runWriteCommandAction(project) {
                val vfs = LocalFileSystem.getInstance()
                val source = vfs.refreshAndFindFileByNioFile(from)
                if (source == null) {
                    failure = "源路径不存在: $from"
                    return@runWriteCommandAction
                }
                val existing = vfs.refreshAndFindFileByNioFile(to)
                if (existing != null) {
                    if (!overwrite) {
                        failure = "目标已存在: $to（确需覆盖请传 overwrite=true）"
                        return@runWriteCommandAction
                    }
                    deleteRecursively(existing, requestor)
                }
                val targetName = to.fileName?.toString().orEmpty()
                val parent = to.parent?.let { VfsUtil.createDirectoryIfMissing(it.toString()) }
                if (parent == null || targetName.isEmpty()) {
                    failure = "无法创建目标目录: ${to.parent}"
                    return@runWriteCommandAction
                }
                // 2025.2 起 rename/move 返回 void，失败以 IOException 抛出，不能再拿返回值当布尔判断。
                if (source.name != targetName) {
                    try {
                        source.rename(requestor, targetName)
                    } catch (e: IOException) {
                        failure = "重命名失败: ${source.name} → $targetName（${e.message}）"
                        return@runWriteCommandAction
                    }
                }
                if (source.parent != parent) {
                    try {
                        source.move(requestor, parent)
                    } catch (e: IOException) {
                        failure = "移动失败: $from → $to（${e.message}）"
                    }
                }
            }
        }
        failure?.let { throw ToolFailure(it) }

        val root = ToolPaths.root(project)
        return "已移动 ${ToolPaths.relative(root, from)} → ${ToolPaths.relative(root, to)}"
    }
}

/** 递归删除 VFS 节点并返回删除项数；单个节点失败不影响其余节点。 */
private fun deleteRecursively(file: VirtualFile, requestor: Any): Int {
    var count = 0
    if (file.isDirectory) file.children.forEach { count += deleteRecursively(it, requestor) }
    return if (runCatching { file.delete(requestor) }.isSuccess) count + 1 else count
}
