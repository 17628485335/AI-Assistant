package com.example.ide.context

import java.io.File

/**
 * 读取设置里指定的「项目自定义文档」，作为静态规约的最后一段注入。
 *
 * 与 [ProjectRules] 的分工：
 * - [ProjectRules] 认约定文件名（AGENTS.md / CLAUDE.md / .cursorrules），自动发现，不需要配置；
 * - 本类只认设置页里用系统文件选择框挑中的那一个路径，由用户明确指定。
 *
 * 为什么存路径而不是存正文：文档本来就该躺在工程里跟着 git 走，
 * 设置里只记住位置，改文件下一轮请求就是新内容（[SystemPromptBuilder] 的缓存键含正文）。
 *
 * 读盘做了二级缓存：每轮先 stat（`absolutePath + lastModified + size`），签名没变就直接
 * 返回上次处理好的正文，只有真的改了文件才重新读、重新裁剪。这样「改文件立刻生效」的代价
 * 从「每轮读一次全文」降到「每轮两次元数据查询」，大文档也不心疼。
 *
 * 任何异常都返回 null 而不是抛出：路径失效、文件被删、编码异常都不该让整段提示词消失，
 * 调用方按「这段为空」处理即可。
 */
object ProjectCustomRules {

    /** 单份文档的上限：静态前缀越长，留给历史消息的预算越少。 */
    private const val MAX_CHARS = 6_000

    /**
     * 缓存条目：只认签名，不认时间。
     *
     * `text` 允许为 null（文件存在但读失败 / 全空白），这样「读不出内容」也能被缓存，
     * 不会每轮都对同一个坏文件重复读盘。
     */
    private class Snapshot(
        val path: String,
        val lastModified: Long,
        val size: Long,
        val text: String?,
    )

    /** 只缓存一份：设置里同时只可能有一个自定义文档。 */
    @Volatile
    private var snapshot: Snapshot? = null

    fun load(path: String?): String? {
        val trimmed = path?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val file = File(trimmed)
        if (!file.isFile) return null

        val absolute = file.absolutePath
        val lastModified = file.lastModified()
        val size = file.length()
        snapshot?.let { cached ->
            if (cached.path == absolute && cached.lastModified == lastModified && cached.size == size) {
                return cached.text
            }
        }

        val text = runCatching { file.readText() }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let(::truncate)
        snapshot = Snapshot(absolute, lastModified, size, text)
        return text
    }

    private fun truncate(text: String): String =
        if (text.length <= MAX_CHARS) text else text.take(MAX_CHARS) + "\n\n... [已截断：文档超过 $MAX_CHARS 字符]"
}
