package com.example.ide.tools

import com.example.core.tool.Tool
import com.example.core.tool.ToolFileChange
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.intellij.openapi.project.Project
import java.io.File

/**
 * 会产生文件变更的工具：执行前后各读一次内容，据此算 diff。
 *
 * delete_path / move_path 也必须算在内：它们同样改动工作区，
 * 漏掉就会让「本轮变更」里少一行，保留/撤销也拿不到还原依据。
 * `rename_symbol` 不在名单里：它走 PSI 改名，一次可能改到十几个文件，参数里只有符号名，
 * 无法在列表里确定目标（要覆盖它得反过来从 PSI 收集改动，那是另一件事）。
 */
internal val WRITE_FILE_TOOLS = setOf(
    "write_file", "apply_edit", "edit_lines", "apply_patch", "delete_path", "move_path",
)

/** 无描述性的临时文件名：单独一个词就是探针/草稿。 */
private val THROWAWAY_PROBE_NAMES = setOf("scratch", "repro", "temp", "tmp")

/** 目录名就是 probe / scratch 的（如 target/probe/），整棵子树都算临时的。 */
private val PROBE_DIR_SEGMENTS = setOf("probe", ".probe", "scratch")

/**
 * 临时探针不计入变更列表。
 *
 * 模型验证一个假设时常新建 `Probe*.java`、`Scratch.kt` 或 `target/probe/` 下的复现文件，
 * 这些不是需求产物：放进工具卡与「本轮变更」后，保留/撤销会指向不该确认的东西，
 * 归档后「本轮变更 · N 个文件」也会长期偏大。只看路径与文件名，不读内容。
 */
internal fun isThrowawayProbe(path: String): Boolean {
    val file = File(path)
    val absolute = runCatching { file.absolutePath }.getOrDefault(path)
    // 系统临时目录里的复现脚本本来就不属于工程。
    val tmp = System.getProperty("java.io.tmpdir")?.trimEnd(File.separatorChar).orEmpty()
    if (tmp.isNotEmpty() && absolute.startsWith(tmp + File.separator)) return true
    // 目录名就是 probe / scratch 的（如 target/probe/），整棵子树都算临时的。
    if (absolute.split(File.separatorChar).any { it.lowercase() in PROBE_DIR_SEGMENTS }) return true
    val base = file.name.substringBeforeLast('.', file.name)
    // Probe、Probe2、ProbeValidationBodyTest 都算；ProblemSolver 这类正常类名不受影响。
    if (base.startsWith("probe", ignoreCase = true)) return true
    return base.lowercase() in THROWAWAY_PROBE_NAMES
}

/** `*** Update File: path` 形式的补丁路径。 */
private val PATCH_FILE_PATTERN = Regex("""(?m)^\*\*\* (?:Update|Add|Delete) File:\s*(.+?)\s*$""")

/** `--- a/path` 形式的补丁路径（`/dev/null` 与非路径行会被排除）。 */
private val DIFF_FILE_PATTERN = Regex("""(?m)^--- (?:a/)?([^/\s][^\s]*)\s*$""")

private val SNAPSHOT_GSON = Gson()
private val SNAPSHOT_MAP_TYPE = object : TypeToken<Map<String, Any?>>() {}.type

/**
 * 工具参数（JSON 文本）→ 写文件类工具会触碰的文件及其旧内容。
 *
 * 事件流里给的是原始 JSON；工具 handler 里拿到的是解析好的 Map，两者最终走同一套判定。
 */
internal fun writableFiles(project: Project, name: String, arguments: String): Map<String, String?> {
    if (name !in WRITE_FILE_TOOLS || arguments.isBlank()) return emptyMap()
    val args = runCatching {
        SNAPSHOT_GSON.fromJson<Map<String, Any?>>(arguments, SNAPSHOT_MAP_TYPE)
    }.getOrNull() ?: return emptyMap()
    return writableFiles(project, name, args)
}

/**
 * 执行前记录写文件类工具会触碰的文件及其旧内容：
 * - `write_file` / `apply_edit` / `edit_lines` / `delete_path` 只有单个 `path`；
 * - `move_path` 是 `path` + `to`（源文件消失 = 删除，目标出现 = 新建）；
 * - `apply_patch` 从补丁文本里解析出全部目标文件。
 */
internal fun writableFiles(project: Project, name: String, args: Map<String, Any?>): Map<String, String?> {
    if (name !in WRITE_FILE_TOOLS) return emptyMap()
    val cwd = args["cwd"] as? String
    val rawPaths = when (name) {
        "apply_patch" -> patchPaths((args["patch"] as? String).orEmpty())
        "move_path" -> listOfNotNull(args["path"] as? String, args["to"] as? String)
        else -> listOfNotNull(args["path"] as? String)
    }
    return rawPaths.mapNotNull { raw ->
        val absolute = runCatching { ToolPaths.resolveTarget(project, cwd, raw).toString() }.getOrNull()
            ?: return@mapNotNull null
        // 源头过滤：探针不读旧内容、不算 diff，也就不进工具卡片与待确认列表。
        if (isThrowawayProbe(absolute)) return@mapNotNull null
        absolute to readFileText(absolute)
    }.toMap()
}

private fun patchPaths(patch: String): List<String> {
    if (patch.isBlank()) return emptyList()
    val result = LinkedHashSet<String>()
    PATCH_FILE_PATTERN.findAll(patch).forEach { result += it.groupValues[1] }
    DIFF_FILE_PATTERN.findAll(patch).forEach { match ->
        val path = match.groupValues[1].trim()
        if (path.isNotEmpty() && path != "/dev/null") result += path
    }
    return result.toList()
}

/**
 * 读取文件文本；不存在、超过 [ToolText.MAX_FILE_BYTES] 或读失败时返回 null。
 *
 * 超限不读的原因：
 * 1. 旧内容在工具执行期间要常驻内存（`pendingFiles`），执行后还要再读一份新内容做 diff，
 *    两个 2MB+ 的字符串会同时占堆，多文件 patch 时叠加更明显；
 * 2. 行级切分与 diff 拼接在大文件上会阻塞工具调用线程；
 * 3. IDE Diff 打开超大纯文本内容会让 UI 卡顿，反而失去「查看变更」的意义。
 * 与 `ToolText.MAX_FILE_BYTES`（read_file / readLines 的既有上限）保持一致。
 */
internal fun readFileText(path: String): String? {
    return try {
        val file = File(path)
        if (!file.isFile || file.length() > ToolText.MAX_FILE_BYTES) null else file.readText()
    } catch (_: Exception) {
        null
    }
}

/**
 * 给写文件类工具套一层「执行前后快照」，把改动挂到工具结果的 [ToolFileChange] 上。
 *
 * 主对话自己能在工具执行前记旧内容（`pendingFiles`），但子代理是在独立上下文里调工具的：
 * 它散场之后宿主只剩改完的文件，既画不出 diff、也撤销不了。快照必须在这里截——
 * 这是唯一同时拿得到「执行前」与「执行后」的地方。
 */
internal fun watchFileChanges(project: Project, tool: Tool): Tool {
    if (tool.spec.name !in WRITE_FILE_TOOLS) return tool
    val name = tool.spec.name
    // 重新登记一份 spec 相同的工具：handler 无状态，包一层不会影响父 agent 的那一份。
    return Tool(tool.spec) { args ->
        val before = writableFiles(project, name, args)
        // 参数里解析不出任何路径：让工具自己报错，不必白读一遍文件。
        if (before.isEmpty()) return@Tool tool.handler(args)
        tool.handler(args).copy(changes = snapshotOf(before))
    }
}

/** 执行后的那一半快照；前后完全一致（空操作、写失败）的文件不算改动。 */
internal fun snapshotOf(before: Map<String, String?>): List<ToolFileChange> =
    before.mapNotNull { (path, old) ->
        val now = readFileText(path)
        when {
            old == null && now == null -> null
            old == now -> null
            else -> ToolFileChange(path, old, now)
        }
    }
