package com.example.core.agent.subagent

import com.example.core.agent.AgentResult
import com.example.core.agent.AgentStreamEvent
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * explorer 没有给出结论时的兜底报告。
 *
 * 步数耗尽时最后一条消息常常只剩思考：整轮判成「没有结论」会把前面十几步读到的入口全丢掉，
 * 主对话只能从零再派一次（实测白付 12 步、92 秒、两万 token）。兜底报告至少要把「扫过哪里」带回去。
 */
class ExplorerReportTest {

    private fun traceOf(records: SubAgentTrace.() -> Unit): SubAgentTrace =
        SubAgentTrace(SubAgentType.EXPLORER).apply(records)

    @Test
    fun `blank answer keeps the paths it already read`() {
        val trace = traceOf {
            record(AgentStreamEvent.ToolExecuted("read_file", "class A {}", true, """{"path":"a/A.java"}"""))
            record(AgentStreamEvent.ToolExecuted("search_code", "1 命中", true, """{"query":"AuthFilter"}"""))
            // 失败的调用不算证据：它没读到任何东西。
            record(AgentStreamEvent.ToolExecuted("read_file", "路径不存在", false, """{"path":"a/B.java"}"""))
            record(AgentStreamEvent.Token("先看接口，再看实现"))
            record(AgentStreamEvent.LlmCallFinished(3, hasToolCalls = true))
            record(AgentStreamEvent.Complete(AgentResult(messages = emptyList(), answer = "", steps = 12)))
        }

        val result = ExplorerSubAgent().report(trace)

        assertFalse(result.ok)
        assertTrue(result.failure.orEmpty().contains("已经读到的线索"))
        assertTrue(result.answer.contains("read_file: a/A.java"))
        assertTrue(result.answer.contains("search_code: AuthFilter"))
        assertTrue(result.answer.contains("先看接口，再看实现"))
        assertTrue(result.answer.contains("未确认为结论"))
        assertFalse(result.answer.contains("a/B.java"), "失败的调用不该被当成证据")
    }

    @Test
    fun `nothing observed keeps the plain failure`() {
        val trace = traceOf {
            record(AgentStreamEvent.Complete(AgentResult(messages = emptyList(), answer = "", steps = 1)))
        }

        val result = ExplorerSubAgent().report(trace)

        assertFalse(result.ok)
        assertTrue(result.answer.isEmpty())
        assertTrue(result.failure.orEmpty().contains("请缩小任务范围再派一次"))
    }

    @Test
    fun `a real answer is still reported as done`() {
        val trace = traceOf {
            record(AgentStreamEvent.Token("## 摘要\n接口在 a/A.java"))
            record(AgentStreamEvent.LlmCallFinished(2, hasToolCalls = false))
            record(
                AgentStreamEvent.Complete(
                    AgentResult(messages = emptyList(), answer = "## 摘要\n接口在 a/A.java", steps = 2),
                ),
            )
        }

        val result = ExplorerSubAgent().report(trace)

        assertTrue(result.ok)
        assertTrue(result.answer.contains("接口在 a/A.java"))
    }
}
