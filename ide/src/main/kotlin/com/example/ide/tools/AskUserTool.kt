package com.example.ide.tools

import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolOutput
import com.example.core.tool.ToolParam

/**
 * 结构化提问。
 *
 * 这里会结束当前执行段并把问题交给用户：用户下一条消息就是答案（仍是同一轮对话，
 * 但会开启下一段执行），选项让用户点一下/回一个数字即可，避免「模型给出三个方案、
 * 用户回了个『2』、下一轮模型又忘了 2 指哪个」这类歧义。
 */
@ToolMeta(
    name = "ask_user",
    description = "向用户提问并结束这一段执行，等待回答。需求有歧义、要在几个方案里选、需要确认破坏性操作时用它。" +
        "options 传可选项（用 | 或换行分隔），用户也可以自由回答。" +
        "各选项差别明显、你确实有更优解时，用 recommended 标出你推荐的那一项（序号或选项原文）。" +
        "用户回答会作为下一条消息回到对话里，据此继续当前任务。一次只问一个问题，能自己查证的就别问。",
    icon = ToolIcons.ASK_USER,
    params = [
        ToolParam(name = "question", description = "要问的问题，一到两句话", required = true),
        ToolParam(name = "options", description = "可选答案，用 | 分隔，如 `用 A 方案|用 B 方案|先不动`"),
        ToolParam(
            name = "recommended",
            description = "你推荐的选项：序号（如 `1`）或选项原文，二选一；没有明确更优解就留空",
        ),
    ],
)
class AskUserTool {

    fun handle(args: Map<String, Any?>): ToolOutput {
        val question = (args["question"] as? String)?.trim().orEmpty()
        if (question.isEmpty()) throw IllegalArgumentException("缺少 question 参数")
        val options = optionsOf((args["options"] as? String).orEmpty())
        val recommended = recommendedIndexOf(options, args["recommended"])

        val text = buildString {
            append(question)
            if (options.isNotEmpty()) {
                appendLine()
                appendLine()
                options.forEachIndexed { index, option ->
                    append(index + 1).append(") ").append(option)
                    if (index == recommended) append(RECOMMENDED_MARK)
                    appendLine()
                }
                append("回复序号即可，也可以直接说你的想法。")
            }
        }
        return ToolOutput(text = text.trimEnd(), stop = true)
    }

    companion object {
        const val MAX_OPTIONS = 6

        /** 推荐项的文本标记：只出现在给模型看的 result 文本里，选项原文保持干净。 */
        const val RECOMMENDED_MARK = "（推荐）"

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

        /**
         * 模型给的「推荐选项」→ 下标（0-based）；认不出返回 -1。
         *
         * 模型既可能回序号（`"2"`，或 JSON 数字 `2`）也可能回选项原文，两种都认。
         * 认不出就当作没推荐：宁可少画一个徽标，也不能把推荐标到错的选项上。
         */
        fun recommendedIndexOf(options: List<String>, recommended: Any?): Int {
            val raw = when (recommended) {
                null -> return -1
                // JSON 数字经 gson 变成 Double：只接受整数序号，"1.5" 一律当没说。
                is Double -> if (recommended % 1.0 == 0.0) recommended.toLong().toString() else return -1
                else -> recommended.toString()
            }.trim().trimEnd('。', '.', ')', '）').trim()
            if (raw.isEmpty()) return -1
            val exact = options.indexOf(raw)
            if (exact >= 0) return exact
            val index = raw.toIntOrNull() ?: return -1
            return if (index in 1..options.size) index - 1 else -1
        }
    }
}
