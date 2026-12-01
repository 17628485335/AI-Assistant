package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolOutput
import com.example.core.tool.ToolParam

/**
 * 结构化提问。
 *
 * 和「直接在回答里问一句」的区别：这里会**结束本轮**（不再继续调工具），
 * 把问题作为本轮最终回答呈现，用户下一条消息就是答案。
 * 选项让用户点一下/回一个数字即可，避免「模型给出三个方案、用户回了个『2』、
 * 下一轮模型又忘了 2 指哪个」这类歧义。
 */
@ToolMeta(
    name = "ask_user",
    description = "向用户提问并结束本轮，等待回答。需求有歧义、要在几个方案里选、需要确认破坏性操作时用它。" +
        "options 传可选项（用 | 或换行分隔），用户也可以自由回答。" +
        "一次只问一个问题，能自己查证的就别问。",
    icon = ToolIcons.ASK_USER,
    params = [
        ToolParam(name = "question", description = "要问的问题，一到两句话", required = true),
        ToolParam(name = "options", description = "可选答案，用 | 分隔，如 `用 A 方案|用 B 方案|先不动`"),
    ],
)
class AskUserTool {

    fun handle(args: Map<String, Any?>): ToolOutput {
        val question = (args["question"] as? String)?.trim().orEmpty()
        if (question.isEmpty()) throw IllegalArgumentException("缺少 question 参数")
        val options = optionsOf((args["options"] as? String).orEmpty())

        val text = buildString {
            append(question)
            if (options.isNotEmpty()) {
                appendLine()
                appendLine()
                options.forEachIndexed { index, option ->
                    append(index + 1).append(") ").append(option).appendLine()
                }
                append("回复序号即可，也可以直接说你的想法。")
            }
        }
        return ToolOutput(text = text.trimEnd(), stop = true)
    }

    companion object {
        const val MAX_OPTIONS = 6

        /**
         * 选项原文 → 列表。
         *
         * 模型经常混用 `|`、换行，并给每项加 `1)` / `- ` 之类的序号前缀；
         * 发给用户的文本与界面上的可选卡片必须拿到同一份选项，所以只留这一处解析。
         */
        fun optionsOf(raw: String): List<String> = raw
            .split('|', '\n')
            .map { it.trim().trimStart('-', '*', '1', '2', '3', '4', '5', '6', '.', ')', ' ') }
            .filter { it.isNotEmpty() }
            .take(MAX_OPTIONS)
    }
}
