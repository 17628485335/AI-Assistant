package com.example.core.tool

/**
 * 工具元信息可用的 SVG 矢量图标。
 *
 * 约定：24×24 viewBox、`fill="none"`、描边色 `currentColor`，
 * 这样 UI 渲染时可以染色并自动适配浅色/深色主题。
 */
object ToolIcons {

    const val WEB_SEARCH: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <circle cx="11" cy="11" r="7"/>
  <path d="M20.5 20.5 16 16"/>
</svg>"""

    const val SEARCH_CODE: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <path d="m8 7-5 5 5 5"/>
  <path d="m16 7 5 5-5 5"/>
  <path d="M13.5 4l-3 16"/>
</svg>"""

    const val READ_FILE: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <path d="M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z"/>
  <path d="M14 3v5h5"/>
</svg>"""

    const val WRITE_FILE: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <path d="M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z"/>
  <path d="M14 3v5h5"/>
  <path d="M12 11v6"/>
  <path d="M9 14h6"/>
</svg>"""

    const val APPLY_EDIT: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <path d="M12 20h9"/>
  <path d="M16.5 3.5a2.12 2.12 0 0 1 3 3L7 19l-4 1 1-4z"/>
</svg>"""

    const val APPLY_PATCH: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <path d="M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z"/>
  <path d="M14 3v5h5"/>
  <path d="M9 12h6"/>
  <path d="M9 16h4"/>
</svg>"""

    const val LIST_DIRECTORY: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/>
</svg>"""

    const val GLOB_FILES: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <path d="M9 3h6l4 4v10a2 2 0 0 1-2 2H9a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z"/>
  <path d="M15 3v4h4"/>
  <path d="M5 7v12a2 2 0 0 0 2 2h8"/>
</svg>"""

    const val FIND_SYMBOL: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <circle cx="12" cy="12" r="8"/>
  <circle cx="12" cy="12" r="3"/>
  <path d="M12 2v3"/>
  <path d="M12 19v3"/>
  <path d="M2 12h3"/>
  <path d="M19 12h3"/>
</svg>"""

    const val RUN_COMMAND: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <rect x="3" y="4" width="18" height="16" rx="2"/>
  <path d="m7 10 3 3-3 3"/>
  <path d="M13 16h4"/>
</svg>"""

    const val READ_DIAGNOSTICS: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <path d="M12 3.5 2.5 20.5h19z"/>
  <path d="M12 9.5v4.5"/>
  <path d="M12 17.6h.01"/>
</svg>"""

    /** 后台启动进程：播放三角。 */
    const val START_PROCESS: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <circle cx="12" cy="12" r="9"/>
  <path d="m10 8.5 6 3.5-6 3.5z"/>
</svg>"""

    /** 停止进程：实心方块外加圆环，与「启动」区分开。 */
    const val STOP_PROCESS: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <circle cx="12" cy="12" r="9"/>
  <rect x="9" y="9" width="6" height="6" rx="1"/>
</svg>"""

    /** 进程日志：文档 + 若干行。 */
    const val PROCESS_LOG: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <path d="M6 3h9l4 4v14a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z"/>
  <path d="M14.5 3v4.5H19"/>
  <path d="M8.5 12h7"/>
  <path d="M8.5 16h4.5"/>
</svg>"""

    const val RUN_TESTS: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <path d="M9 3h6"/>
  <path d="M10 3v6.2L5.3 18a2 2 0 0 0 1.7 3h10a2 2 0 0 0 1.7-3L14 9.2V3"/>
  <path d="M7.4 15h9.2"/>
</svg>"""

    const val FILE_OUTLINE: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <path d="M9 6h11"/>
  <path d="M9 12h11"/>
  <path d="M9 18h11"/>
  <circle cx="4" cy="6" r="1.2"/>
  <circle cx="4" cy="12" r="1.2"/>
  <circle cx="4" cy="18" r="1.2"/>
</svg>"""

    const val FIND_REFERENCES: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <circle cx="7" cy="7" r="2.4"/>
  <circle cx="17" cy="17" r="2.4"/>
  <path d="M9.4 7H14a3 3 0 0 1 0 6h-4"/>
  <path d="M14.6 17H10a3 3 0 0 1 0-6h4"/>
</svg>"""

    const val FETCH_URL: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <circle cx="12" cy="12" r="8.5"/>
  <path d="M3.5 12h17"/>
  <path d="M12 3.5c2.6 2.5 2.6 14.5 0 17"/>
  <path d="M12 3.5c-2.6 2.5-2.6 14.5 0 17"/>
</svg>"""

    const val GIT: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <circle cx="18" cy="6" r="2.4"/>
  <circle cx="6" cy="18" r="2.4"/>
  <path d="M6 15.6V7.5a2 2 0 0 1 2-2h6.2"/>
  <path d="m11.5 2.8 3.3 2.7-3.3 2.7"/>
</svg>"""

    const val RENAME: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <path d="M4 20h4L20 8a2.8 2.8 0 0 0-4-4L4 16z"/>
  <path d="m14.5 5.5 4 4"/>
</svg>"""

    const val LIBRARY: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <path d="M4 5.5A2.5 2.5 0 0 1 6.5 3H19v15.5H6.5A2.5 2.5 0 0 0 4 21z"/>
  <path d="M19 18.5V21H6.5"/>
  <path d="M8.5 7.5h7"/>
</svg>"""
}
