package com.example.core.tool

/**
 * 一次工具调用造成的单个文件变更，带执行前后的完整文本。
 *
 * 为什么带全文而不是行数：子代理跑在独立上下文里，它改完就散场，
 * 宿主事后只剩「改完之后」的那份文件——既画不出 diff，也还原不回去。
 * 快照必须由工具执行处（`watchFileChanges`）在前后各留一份，随 [ToolResult] 一起带回来。
 *
 * [before] 为 null 表示新建，[after] 为 null 表示删除，两者不会同时为 null。
 * [path] 是绝对路径：宿主按它与已有的变更列表合并同一个文件的多次改动。
 */
data class ToolFileChange(
    val path: String,
    val before: String?,
    val after: String?,
)
