@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.example.ide.chat

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Size as GeometrySize
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import com.example.core.tool.ToolIcons
import com.example.ide.tools.TodoWriteTool


// ---------------------------------------------------------------------------
// 工具展示文案（与旧 Swing 面板保持一致的规则）
// ---------------------------------------------------------------------------

internal object ToolPresentation {

    fun action(name: String): String = when (name) {
        "run_command" -> "运行"
        "start_process" -> "启动"
        "read_log" -> "日志"
        "send_input" -> "输入"
        "stop_process" -> "停止"
        "write_file" -> "写入"
        "delete_path" -> "删除"
        "move_path" -> "移动"
        "apply_edit" -> "编辑"
        "apply_patch" -> "编辑"
        "read_file" -> "读取"
        "read_image" -> "图片"
        "list_directory" -> "目录"
        "web_search" -> "搜索"
        "search_code" -> "搜索"
        "glob_files" -> "查找"
        "find_symbol" -> "符号"
        "file_outline" -> "结构"
        "find_references" -> "引用"
        "call_hierarchy" -> "调用链"
        "read_diagnostics" -> "诊断"
        "run_tests" -> "测试"
        "list_tests" -> "测试清单"
        "run_configuration" -> "运行配置"
        "list_run_configurations" -> "运行配置"
        "git_info" -> "Git"
        "fetch_url" -> "抓取"
        "rename_symbol" -> "重命名"
        "library_api" -> "库 API"
        "archive_inspect" -> "归档清单"
        "project_dependencies" -> "依赖"
        "ask_user" -> "提问"
        "todo_write" -> "计划"
        "memory_write" -> "记忆"
        "dispatch_subagent" -> "子代理"
        else -> name
    }

    /** 工具自带的 SVG 源码，和 Swing 版使用的是同一套 ToolIcons。 */
    fun svg(name: String): String = when (name) {
        "start_process" -> ToolIcons.START_PROCESS
        "read_log" -> ToolIcons.PROCESS_LOG
        "send_input" -> ToolIcons.SEND_INPUT
        "stop_process" -> ToolIcons.STOP_PROCESS
        "web_search" -> ToolIcons.WEB_SEARCH
        "search_code" -> ToolIcons.SEARCH_CODE
        "read_file" -> ToolIcons.READ_FILE
        "read_image" -> ToolIcons.IMAGE
        "write_file" -> ToolIcons.WRITE_FILE
        "apply_edit" -> ToolIcons.APPLY_EDIT
        "apply_patch" -> ToolIcons.APPLY_PATCH
        "list_directory" -> ToolIcons.LIST_DIRECTORY
        "glob_files" -> ToolIcons.GLOB_FILES
        "find_symbol" -> ToolIcons.FIND_SYMBOL
        "run_command" -> ToolIcons.RUN_COMMAND
        "file_outline" -> ToolIcons.FILE_OUTLINE
        "find_references" -> ToolIcons.FIND_REFERENCES
        "call_hierarchy" -> ToolIcons.CALL_HIERARCHY
        "read_diagnostics" -> ToolIcons.READ_DIAGNOSTICS
        "run_tests" -> ToolIcons.RUN_TESTS
        "list_tests" -> ToolIcons.LIST_TESTS
        "run_configuration" -> ToolIcons.RUN_CONFIGURATION
        "list_run_configurations" -> ToolIcons.RUN_CONFIGURATION
        "git_info" -> ToolIcons.GIT
        "fetch_url" -> ToolIcons.FETCH_URL
        "rename_symbol" -> ToolIcons.RENAME
        "library_api" -> ToolIcons.LIBRARY
        "archive_inspect" -> ToolIcons.ARCHIVE
        "project_dependencies" -> ToolIcons.DEPENDENCIES
        "ask_user" -> ToolIcons.ASK_USER
        "todo_write" -> ToolIcons.TODO
        "memory_write" -> ToolIcons.MEMORY
        "dispatch_subagent" -> ToolIcons.SUBAGENT
        else -> ""
    }

    fun detail(name: String, arguments: String): String {
        if (arguments.isBlank()) return ""
        val text = runCatching {
            com.google.gson.JsonParser.parseString(arguments).asJsonObject
        }.getOrNull() ?: return arguments.replace(Regex("\\s+"), " ").take(80)

        fun str(key: String): String =
            text.get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

        val path = str("path")
        val range = str("range")
        return when (name) {
            "read_file" -> {
                val file = path.substringAfterLast('/').substringAfterLast('\\')
                // 带 pattern 是「搜串」而不是「读行段」：卡片上要能看出问的是哪个关键字。
                val pattern = str("pattern")
                when {
                    file.isBlank() -> ""
                    pattern.isNotBlank() -> "$file · \"${pattern.take(40)}\""
                    else -> "$file " + if (range.isBlank()) "L1-End" else "L$range"
                }
            }
            "list_directory" -> path.trimEnd('/', '\\').substringAfterLast('/').ifBlank { path }
            "run_command" -> str("command").replace('\n', ' ')
            // 后台进程：启动显示命令，读日志/停止显示进程 id。
            "start_process" -> str("command").replace('\n', ' ')
            "read_log", "stop_process" -> str("id")
            "web_search", "search_code" -> str("query")
            "glob_files" -> str("pattern")
            "find_symbol", "find_references" -> str("symbol")
            "file_outline" -> path.substringAfterLast('/').substringAfterLast('\\')
            "read_diagnostics" -> path.substringAfterLast('/').substringAfterLast('\\').ifBlank { "全部文件" }
            "run_tests" -> str("target").ifBlank { "全量" }
            "git_info" -> listOf(str("action").ifBlank { "status" }, path).filter { it.isNotBlank() }.joinToString(" ")
            "fetch_url" -> str("url").removePrefix("https://").removePrefix("http://").take(60)
            "rename_symbol" -> "${str("symbol")} → ${str("new_name")}"
            "library_api" -> listOf(
                str("jar").substringAfterLast('/'),
                str("class").ifBlank { str("filter") },
            ).filter { it.isNotBlank() }.joinToString(" · ").take(70)
            // 归档清单：文件 + glob 才是这次调用真正问的问题。
            "archive_inspect" -> listOf(
                path.substringAfterLast('/').substringAfterLast('\\'),
                str("glob"),
            ).filter { it.isNotBlank() }.joinToString(" · ")
            // 依赖清单：默认是全部模块，带过滤词/模块名时直接把限定条件写出来。
            "project_dependencies" -> listOf(
                str("module"),
                str("filter"),
            ).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "全部模块" }
            "call_hierarchy" -> str("symbol") + str("depth").let { if (it.isBlank()) "" else " · $it 层" }
            "run_configuration" -> str("name")
            "memory_write" -> str("title").take(24)
            // 子代理：先报类型（explorer / executor），再报交给它的任务，卡片上一眼能看出这一轮在干什么。
            "dispatch_subagent" -> listOf(str("type"), str("task").replace('\n', ' ').take(40))
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            "read_image" -> path.substringAfterLast('/').substringAfterLast('\\')
            "send_input" -> str("id") + " ← " + str("text").replace('\n', ' ').ifBlank { "回车" }
            "ask_user" -> str("question")
            // 计划：只报份量（「10 步」）。进度（0/10 · 现在做到哪）是输入框上方那张卡的职责，
            // 这张卡是静态的那一份，把实时数字写在它头上会过时。
            "todo_write" -> {
                val items = TodoWriteTool.itemsOf(str("items"))
                if (items.isEmpty()) "已清空" else "${items.size} 步"
            }
            else -> path.ifBlank { arguments.replace(Regex("\\s+"), " ").take(80) }
        }
    }
}
