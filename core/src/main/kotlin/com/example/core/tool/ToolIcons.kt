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

    /** 模块依赖：一个方块用折线连到两个子方块（依赖关系图）。 */
    const val DEPENDENCIES: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <rect x="2.5" y="8.5" width="6.5" height="7" rx="1.5"/>
  <rect x="15" y="2.5" width="6.5" height="6.5" rx="1.5"/>
  <rect x="15" y="15" width="6.5" height="6.5" rx="1.5"/>
  <path d="M9 12h3V5.75h3"/>
  <path d="M12 12v6.25h3"/>
</svg>"""

    /** 删除：垃圾桶。 */
    const val DELETE: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <path d="M4 7h16"/>
  <path d="M9 7V4.5h6V7"/>
  <path d="M6.5 7l1 13h9l1-13"/>
  <path d="M10.5 11v5"/>
  <path d="M13.5 11v5"/>
</svg>"""

    /** 移动/重命名：文件夹加箭头。 */
    const val MOVE: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <path d="M3 8a2 2 0 0 1 2-2h4l2 2h4"/>
  <path d="M3 8v10a2 2 0 0 0 2 2h8"/>
  <path d="M14 14h7"/>
  <path d="m18 11 3 3-3 3"/>
</svg>"""

    /** 写进程 stdin：终端 + 回车箭头。 */
    const val SEND_INPUT: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <rect x="3" y="4" width="18" height="16" rx="2"/>
  <path d="m7 10 3 2.5-3 2.5"/>
  <path d="M12.5 15h4.5"/>
  <path d="M17 8.5v3"/>
</svg>"""

    /** 调用链：自上而下的分支。 */
    const val CALL_HIERARCHY: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <rect x="9" y="2.5" width="6" height="5" rx="1"/>
  <rect x="2.5" y="16.5" width="6" height="5" rx="1"/>
  <rect x="15.5" y="16.5" width="6" height="5" rx="1"/>
  <path d="M12 7.5v4"/>
  <path d="M5.5 16.5v-2.5h13v2.5"/>
</svg>"""

    /** 计划清单：勾选框列表。 */
    const val TODO: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <rect x="3.5" y="4" width="5" height="5" rx="1"/>
  <path d="m4.8 6.4 1.3 1.3 2-2.2"/>
  <rect x="3.5" y="15" width="5" height="5" rx="1"/>
  <path d="M11.5 6.5h9"/>
  <path d="M11.5 17.5h9"/>
</svg>"""

    /**
     * 向用户提问：圆圈里一个问号。
     *
     * 不用对话气泡：气泡外壳是大半径圆弧（`A`），插件自带的 SvgIcon 在圆弧转贝塞尔时
     * 会在接缝处画出缺口，缩到 14dp 就是一个带豁口的方块；圆圈走 `Ellipse2D`，任何尺寸都干净。
     */
    const val ASK_USER: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <circle cx="12" cy="12" r="9.2"/>
  <path d="M9.12 9.22C9.46 8.01 10.53 7.15 11.79 7.06C13.05 6.97 14.23 7.68 14.74 8.83C15.25 9.98 14.99 11.33 14.08 12.21C13.9 13.05 12.45 12.95 12.45 13.55"/>
  <path d="M12.45 16.55h.01"/>
</svg>"""

    /** 测试清单：放大镜 + 对钩。 */
    const val LIST_TESTS: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <circle cx="10.5" cy="10.5" r="6.5"/>
  <path d="m15.5 15.5 5 5"/>
  <path d="m7.8 10.4 1.9 1.9 3.4-3.6"/>
</svg>"""

    /** 读取图片：相框 + 山峦。 */
    const val IMAGE: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <rect x="3" y="4.5" width="18" height="15" rx="2"/>
  <circle cx="8.5" cy="9.5" r="1.6"/>
  <path d="m3.5 17 5-5 4 4 3-2.5 5 4.5"/>
</svg>"""

    /** 运行配置：播放按钮 + 下拉列表。 */
    const val RUN_CONFIGURATION: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <circle cx="9.5" cy="9.5" r="6.5"/>
  <path d="m8 7 4.2 2.5L8 12z"/>
  <path d="M18 12.5V21"/>
  <path d="m15 18 3 3 3-3"/>
</svg>"""

    /** 派生子代理：上面一个编排节点，向下分出两个子任务。 */
    const val SUBAGENT: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <rect x="8.5" y="2.5" width="7" height="5.5" rx="1.5"/>
  <rect x="2.5" y="16" width="7" height="5.5" rx="1.5"/>
  <rect x="14.5" y="16" width="7" height="5.5" rx="1.5"/>
  <path d="M12 8v4"/>
  <path d="M6 16v-4h12v4"/>
</svg>"""

    /** 归档包：拉链式封口的长方体，表示「一个打包好的 jar / zip」。 */
    const val ARCHIVE: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <rect x="3.5" y="4.5" width="17" height="15" rx="2"/>
  <path d="M10 4.5v15"/>
  <path d="M12 8h2.5"/>
  <path d="M12 11.5h2.5"/>
  <path d="M12 15h2.5"/>
</svg>"""

    /** 长期记忆：芯片形状，外圈引脚表示「可被取回」。 */
    const val MEMORY: String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"
    fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round">
  <rect x="6" y="6" width="12" height="12" rx="2"/>
  <path d="M9.5 3v3"/>
  <path d="M14.5 3v3"/>
  <path d="M9.5 18v3"/>
  <path d="M14.5 18v3"/>
  <path d="M3 9.5h3"/>
  <path d="M3 14.5h3"/>
  <path d="M18 9.5h3"/>
  <path d="M18 14.5h3"/>
  <path d="M9.5 12h5"/>
</svg>"""
}
