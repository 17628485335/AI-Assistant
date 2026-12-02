package com.example.core.agent

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * 派发策略：简单任务不派、复杂任务才派。
 *
 * 这份判据的失效方式很安静：判宽了就是「简单问题也派一个 explorer」，一份上下文付两遍；
 * 判窄了就是复杂任务退回主对话自己扫二十步，上下文被源码撑满。两边都看不出报错，
 * 所以每条分支都用发送现场的原始值钉住。
 */
class DispatchPolicyTest {

    @Test
    fun `single file named in the request is not delegated`() {
        // 沙箱里那次误派的原样：Active File 是 JushuitanAuthController.java，用户点了这个类，
        // 正文也只问这个类。框架本该直接不给 dispatch_subagent。
        val shape = TaskShape(
            request = "JushuitanAuthController这个类有什么bug",
            entryFiles = listOf("gmcs-upms/src/main/java/com/auth/controller/JushuitanAuthController.java"),
        )
        assertEquals(DispatchPolicy.FORBIDDEN, TaskShapePolicy.decide(shape))
    }

    @Test
    fun `a selected range means the scope is already pinpointed`() {
        val shape = TaskShape(
            request = "这段逻辑为什么会在并发下丢数据",
            entryFiles = listOf("core/src/main/kotlin/com/example/core/agent/ReActAgent.kt"),
            selectedRanges = 1,
        )
        assertEquals(DispatchPolicy.FORBIDDEN, TaskShapePolicy.decide(shape))
    }

    @Test
    fun `focus wording is enough even without a selection`() {
        val shape = TaskShape(
            request = "这个方法在什么情况下会返回 null",
            entryFiles = listOf("ide/src/main/kotlin/com/example/ide/chat/ChatComposePanel.kt"),
        )
        assertEquals(DispatchPolicy.FORBIDDEN, TaskShapePolicy.decide(shape))
    }

    @Test
    fun `two entry files are delegated`() {
        val shape = TaskShape(
            request = "这两处实现为什么不一致",
            entryFiles = listOf("a/OldClient.kt", "b/NewClient.kt"),
        )
        assertEquals(DispatchPolicy.ALLOWED, TaskShapePolicy.decide(shape))
    }

    @Test
    fun `no entry file at all is delegated`() {
        // 连从哪开始读都不知道，本来就要探索。
        assertEquals(DispatchPolicy.ALLOWED, TaskShapePolicy.decide(TaskShape(request = "找一下认证流程在哪")))
    }

    @Test
    fun `broad wording wins over a single open file`() {
        val shape = TaskShape(
            request = "全项目排查一下哪些地方调用了这个接口",
            entryFiles = listOf("ide/src/main/kotlin/com/example/ide/chat/ChatComposePanel.kt"),
            selectedRanges = 1,
        )
        assertEquals(DispatchPolicy.ALLOWED, TaskShapePolicy.decide(shape))
    }

    @Test
    fun `a mentioned directory is delegated`() {
        val shape = TaskShape(
            request = "看看这个目录里有没有重复实现",
            entryFiles = listOf("core/src/main/kotlin/com/example/core/agent/ReActAgent.kt"),
            mentionedDirectories = 1,
        )
        assertEquals(DispatchPolicy.ALLOWED, TaskShapePolicy.decide(shape))
    }

    @Test
    fun `short file stem is not matched by name`() {
        // `R.java`、`a.ts` 这种短名按名字匹配等于全命中：只认完整路径。
        val shape = TaskShape(request = "R.java 里的字段有什么问题", entryFiles = listOf("app/src/main/R.java"))
        assertEquals(DispatchPolicy.ALLOWED, TaskShapePolicy.decide(shape))
    }

    @Test
    fun `english focus wording is recognised too`() {
        val shape = TaskShape(
            request = "why does this method swallow the exception",
            entryFiles = listOf("core/src/main/kotlin/com/example/core/agent/BaseAgent.kt"),
        )
        assertEquals(DispatchPolicy.FORBIDDEN, TaskShapePolicy.decide(shape))
    }

    @Test
    fun `entry mentioned by relative path is not delegated`() {
        val shape = TaskShape(
            request = "core/agent/ReActAgent.kt 的步数上限是怎么算的",
            entryFiles = listOf("core/src/main/kotlin/com/example/core/agent/ReActAgent.kt"),
        )
        assertEquals(DispatchPolicy.FORBIDDEN, TaskShapePolicy.decide(shape))
    }
}
