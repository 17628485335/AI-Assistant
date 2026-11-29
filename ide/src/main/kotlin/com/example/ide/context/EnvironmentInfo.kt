package com.example.ide.context

/**
 * 运行环境信息。
 *
 * system 提示词里的 `{{os}}` / `{{shell}}` 占位符与 turn_context 的 `OS / Shell` 字段
 * 共用同一套取值逻辑，避免两处描述不一致。
 */
object EnvironmentInfo {

    fun os(): String {
        val name = System.getProperty("os.name").orEmpty()
        val version = System.getProperty("os.version").orEmpty()
        return when {
            name.startsWith("Mac", ignoreCase = true) -> "macOS $version"
            name.startsWith("Windows", ignoreCase = true) -> "Windows $version"
            else -> "$name $version"
        }.trim()
    }

    fun shell(): String {
        val name = System.getProperty("os.name").orEmpty()
        return when {
            name.startsWith("Windows", ignoreCase = true) -> "PowerShell"
            name.startsWith("Mac", ignoreCase = true) -> "zsh"
            else -> "bash"
        }
    }

    fun osAndShell(): String {
        val os = os()
        return if (os.isEmpty()) shell() else "$os / ${shell()}"
    }
}
