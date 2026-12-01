package com.example.ide.ui

import androidx.compose.ui.graphics.Color
import com.intellij.ui.JBColor

/**
 * 自定义配色取深浅两套字面中的一套（传完整的 0xFFRRGGBB）。
 *
 * 为什么不写 `JBColor.namedColor("Chat.xxx", JBColor(浅, 深))`：这类键从没在任何
 * `theme.json` 里声明过，JBColor 解析时会先查主题（`getColor` → `calculateColorOrNull`
 * → `UIManager.get("*")` / `findPatternMatch`），未声明的键会命中主题的通配规则，
 * 结果落成正文色而不是这里给的默认值——实测行内代码本该是 `#B66900`，日志里拿到的
 * 却是 `Color(0,0,0)`，看起来就是「颜色配了却没生效」。
 *
 * 因此自定义颜色一律走这里：按主题明暗直接取常量，绕开主题查表。
 * 真需要主题可覆盖时，正确做法是在插件的 `*.theme.json` 里把这些键声明出来。
 */
internal fun themeColor(light: Long, dark: Long): Color = Color(if (JBColor.isBright()) light else dark)
