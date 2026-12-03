package com.example.core.agent.orchestrator

/**
 * 图里的一个节点：做一件事，然后把控制权交回编排器。
 *
 * 节点**不**回答「下一步是谁」：路由属于图的职责（见 [Orchestrator.addConditionEdge]）。
 * 让节点自己决定去哪，等于把拓扑藏进节点内部——改一条边就要改节点代码，
 * 而同一批节点本该能被拼成不同的图。
 *
 * @param S 这张图共用的编排状态类型。
 */
abstract class Node<S : OrchestratorState> {

    /**
     * 节点名，图里的唯一标识。
     *
     * 边、条件边、起点都按它引用，所以必须稳定：用类名或固定的业务名，
     * 不要拼进步号、时间戳这类每次运行都会变的东西。
     */
    abstract val name: String

    /**
     * 执行这个节点。
     *
     * 允许耗时（模型调用、工具执行都在这里），因此是 `suspend`；
     * 取消由调用方通过协程取消传播，节点内部不必自己轮询停止标记。
     */
    abstract suspend fun run(state: S): NodeResult

    override fun toString(): String = "${this::class.simpleName}($name)"
}

/** 节点执行结果：只区分「继续」与「结束」，分支交给条件边。 */
sealed interface NodeResult {

    /**
     * 这一步做完了，按出边继续。
     *
     * [output] 是这一步的产出（正文或摘要），供编排器汇总；
     * 没有出边时它就是整张图的最终答案。
     */
    data class Continue(val output: String = "") : NodeResult

    /**
     * 整张图到此结束。
     *
     * [answer] 是交给用户的最终正文。与「走到没有出边的节点」的区别在于：
     * 结束可能发生在图的中途（例如规划阶段判定目标已经满足），这时不该为了收尾
     * 再补一条指向虚拟终点的边。
     */
    data class Finish(val answer: String) : NodeResult
}
