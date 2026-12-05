package com.example.ide.tools

import com.example.core.agent.orchestrator.PlanText
import com.example.core.agent.orchestrator.StepStatus
import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolParam

/**
 * 计划清单。
 *
 * 为什么需要：多步任务里 agent 唯一的「进度锚点」是上下文里最近几条工具结果，
 * 一旦被折叠或截断，就会出现「已经做完的第一步又做一遍」。把计划写进工具结果，
 * 每轮都能看到「完成了什么、下一步是什么」，同时用户在卡片里也能直观看进度。
 *
 * 设计成整份覆盖而不是增删改单条：模型只需要维护一个字符串，
 * 不会出现「忘了删掉已完成项」导致的计划漂移。
 */
@ToolMeta(
    name = "todo_write",
    description = "维护任务计划（整份覆盖）。多步任务开始时先写一遍，每完成一步更新一次。" +
        "items 每行一项，格式 `[ ] 待办` / `[~] 进行中` / `[x] 已完成` / `[-] 已取消`。" +
        "传空字符串表示清空计划。短任务（一两步）不必用。",
    icon = ToolIcons.TODO,
    params = [
        ToolParam(
            name = "items",
            description = "整份计划，每行一项，如 `[x] 读现有实现`\\n`[~] 修 apply_edit`\\n`[ ] 跑测试`",
            required = true,
        ),
    ],
)
class TodoWriteTool {

    fun handle(args: Map<String, Any?>): String {
        val raw = args["items"] as? String ?: throw IllegalArgumentException("缺少 items 参数")
        if (raw.isBlank()) return "已清空计划。"

        val items = itemsOf(raw)
        if (items.isEmpty()) return "计划为空：items 需要每行一项，如 `[ ] 跑测试`。"

        val done = items.count { it.state == State.DONE }
        val active = items.count { it.state == State.ACTIVE }
        val pending = items.count { it.state == State.PENDING }
        // 取消是主动放弃，不在完成数里；收尾那句同样不能把它算成「全部完成」。
        val cancelled = items.count { it.state == State.CANCELLED }
        val next = items.firstOrNull { it.state == State.ACTIVE || it.state == State.PENDING }

        return buildString {
            append("计划（完成 ").append(done).append('/').append(items.size)
            if (active > 0) append("，进行中 ").append(active)
            if (pending > 0) append("，待办 ").append(pending)
            appendLine("）：")
            items.forEach { item ->
                append(item.state.marker).append(' ').append(item.text).appendLine()
            }
            if (next != null) {
                append("下一步：").append(next.text)
            } else if (cancelled > 0) {
                // 有取消项就不说「全部完成」：那会被读成整份计划都做完了。
                append("已取消 ").append(cancelled).append(" 项（完成 ").append(done)
                    .append(" 项）：请先核对结果，再给出最终结论。")
            } else {
                append("全部完成：请先核对结果，再给出最终结论。")
            }
        }
    }

    /** 计划里的一项。 */
    data class Item(val state: State, val text: String)

    /** 一项的状态；[marker] 是写回工具结果里的形式，界面上另用符号表示。 */
    enum class State(val marker: String) {
        DONE("[x]"),
        ACTIVE("[~]"),
        PENDING("[ ]"),
        CANCELLED("[-]"),
    }

    companion object {
        const val MAX_ITEMS = 20
        const val MAX_ITEM_CHARS = 120

        /**
         * 计划原文 → 条目列表。
         *
         * 解析交给 core 的 [PlanText]：计划文本的标记、编号、行尾完成标记只在一个地方认，
         * 界面这边只把状态映射成显示用的四态，不再自己数一遍方括号。
         *
         * [maxItemChars] 是「进上下文」的长度上限（工具结果要逐轮重发），界面展示应传
         * `Int.MAX_VALUE`：plan 模式的计划不在工具结果里，截到 120 字会让用户看到半句话。
         */
        fun itemsOf(raw: String, maxItemChars: Int = MAX_ITEM_CHARS): List<Item> =
            PlanText.items(raw)
                .take(MAX_ITEMS)
                .map { Item(displayState(it.status), it.text.take(maxItemChars).ifBlank { "(空)" }) }

        /** 内部状态 → 展示状态：两边名称不同（进行中 / 已取消），语义一一对应。 */
        private fun displayState(status: StepStatus): State = when (status) {
            StepStatus.DONE -> State.DONE
            StepStatus.RUNNING -> State.ACTIVE
            StepStatus.SKIPPED -> State.CANCELLED
            StepStatus.PENDING -> State.PENDING
        }
    }
}
