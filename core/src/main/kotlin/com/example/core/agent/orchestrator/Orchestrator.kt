package com.example.core.agent.orchestrator

/**
 * 编排器基类：持有一张有向图（节点 + 边），按图推进共享状态。
 *
 * 与 [OrchestratorState] 的分工：状态回答「现在到哪一步」，编排器回答「下一步去哪」。
 * 两者分开是因为同一张图要能被不同任务复用（Plan 模式、Craft 模式各拼一张），
 * 而状态是每次运行独有的。
 *
 * 边的优先级：节点返回 [NodeResult.Continue] 后，先按登记顺序逐条试条件边，
 * 第一条命中的胜出；都不命中才走普通边；连普通边也没有就结束这张图。
 * 先条件后普通，是为了让「异常分支」不必挤掉默认路径——默认路径只有一条，
 * 条件分支却可能有若干条，混在一个列表里会逼调用方自己排顺序。
 *
 * 图允许成环（重新规划 → 再执行是正常流程），所以推进靠 [run] 的步数上限兜底，
 * 而不是在 [addEdge] 时拒绝成环。
 *
 * @param S 这张图共用的编排状态类型，所有节点都读写同一份。
 */
abstract class Orchestrator<S : OrchestratorState>(
    /** 本次运行共享的状态。 */
    protected val state: S,
) {

    private val nodes = LinkedHashMap<String, Node<S>>()
    private val edges = LinkedHashMap<String, String>()
    private val conditionEdges = LinkedHashMap<String, MutableList<ConditionEdge<S>>>()

    /** 起点节点名；null = 还没设。 */
    var startNode: String? = null
        private set

    /** 已登记的节点名，按登记顺序。 */
    val nodeNames: List<String>
        get() = nodes.keys.toList()

    /** 按名字取节点；没登记过返回 null。 */
    fun node(name: String): Node<S>? = nodes[name]

    /**
     * 登记一个节点。
     *
     * 重名直接抛异常：图按名字引用节点，两个同名节点会让所有指向它的边
     * 静默地只连到其中一个，运行起来像是「某些分支不生效」，极难排查。
     *
     * 第一个登记的节点自动成为起点，省掉只跑单链时的 [setStart] 调用。
     */
    fun addNode(node: Node<S>): Orchestrator<S> {
        require(node.name.isNotBlank()) { "节点名不能为空：${node::class.simpleName}" }
        require(!nodes.containsKey(node.name)) { "节点重名：${node.name}" }
        nodes[node.name] = node
        if (startNode == null) startNode = node.name
        return this
    }

    /**
     * 加一条普通边：`from` 执行完且没有条件边命中时，转向 `to`。
     *
     * 同一个 `from` 只能有一条普通边：多条默认路径没有「该走哪条」的依据，
     * 与其让后加的静默覆盖前一条，不如在登记时就报错。
     */
    fun addEdge(from: String, to: String): Orchestrator<S> {
        require(from != to) { "普通边不能指向自己（$from）：无条件自环会空转到步数上限" }
        val existing = edges[from]
        require(existing == null || existing == to) {
            "节点 $from 已有普通边指向 $existing，不能再指向 $to；多分支请用 addConditionEdge"
        }
        edges[from] = to
        return this
    }

    /**
     * 加一条条件边：`from` 执行完后，用 [condition] 从状态算出一个路由键，再按 [to] 查目标节点。
     *
     * 为什么是「键 → 节点」而不是「布尔 → 节点」：一个节点常常有两条以上的分支
     * （继续执行 / 重新规划 / 收尾），用布尔就得登记多条边、每条各写一遍判定，
     * 而这些判定本该是同一个函数的不同返回值。布尔只是它的特例：
     * `addConditionEdge("plan") { it.unfinished } mapOf(true to "execute", false to "answer")`。
     *
     * 判定顺序就是登记顺序，第一条算出非空目标的生效——所以「更特殊的分支先加」。
     * [condition] 拿到的是节点执行完之后的共享状态，不是节点返回值：
     * 分支依据应当是「状态变成什么样」，而不是某个节点自己的局部产出。
     *
     * [condition] 返回的键不在 [to] 里时，这条边不生效，落到下一条条件边或普通边；
     * 键集是否穷尽无法静态校验，所以别把「兜底」指望在条件边上，兜底交给 [addEdge]。
     */
    fun <K> addConditionEdge(from: String, condition: (S) -> K, to: Map<K, String>): Orchestrator<S> {
        require(to.isNotEmpty()) { "条件边 $from 的目标表为空" }
        conditionEdges.getOrPut(from) { mutableListOf() } +=
            ConditionEdge(targets = to.values.toList(), route = { s -> to[condition(s)] })
        return this
    }

    /** 指定起点；不指定时用第一个登记的节点。 */
    fun setStart(name: String): Orchestrator<S> {
        startNode = name
        return this
    }

    /**
     * 检查图是否可运行：起点存在、每条边两端都有节点。
     *
     * 在 [run] 开头调用而不是在登记时：登记顺序是先节点后边、还是先边后节点，
     * 调用方不该被约束，能一次性校验的只有开跑这一刻。
     */
    fun validate() {
        val start = requireNotNull(startNode) { "图里没有任何节点" }
        require(nodes.containsKey(start)) { "起点 $start 不在图里" }
        edges.forEach { (from, to) ->
            require(nodes.containsKey(from)) { "边 $from → $to：起点 $from 不在图里" }
            require(nodes.containsKey(to)) { "边 $from → $to：终点 $to 不在图里" }
        }
        conditionEdges.forEach { (from, list) ->
            require(nodes.containsKey(from)) { "条件边起点 $from 不在图里" }
            list.forEach { edge ->
                edge.targets.forEach { to ->
                    require(nodes.containsKey(to)) { "条件边 $from → $to：终点不在图里" }
                }
            }
        }
    }

    /**
     * 按图跑到底。
     *
     * 返回最后一条产出作为答案的时机有两种：节点显式 [NodeResult.Finish]，
     * 或者走到一个既没有条件边命中、也没有普通边的节点。前者用于中途收尾，
     * 后者是链尾的自然结束。
     *
     * [maxSteps] 兜底成环：命中上限时返回已收集的产出并标记 [OrchestratorResult.truncated]，
     * 而不是抛异常——跑满上限通常意味着模型在原地打转，此时把已有结论交给用户
     * 比让整轮对话失败有用。
     */
    suspend fun run(maxSteps: Int = DEFAULT_MAX_STEPS): OrchestratorResult {
        validate()
        val trace = mutableListOf<String>()
        var current = requireNotNull(startNode)
        var lastOutput = ""

        repeat(maxSteps) {
            val node = nodes.getValue(current)
            trace += current
            when (val result = node.run(state)) {
                is NodeResult.Finish -> return OrchestratorResult(result.answer, trace, truncated = false)
                is NodeResult.Continue -> {
                    lastOutput = result.output
                    current = nextOf(current) ?: return OrchestratorResult(lastOutput, trace, truncated = false)
                }
            }
        }
        return OrchestratorResult(lastOutput, trace, truncated = true)
    }

    /** 算出 `from` 的下一站：先条件边（按登记顺序），再普通边。 */
    private fun nextOf(from: String): String? {
        conditionEdges[from]?.firstNotNullOfOrNull { it.route(state) }?.let { return it }
        return edges[from]
    }

    /**
     * 一条条件边：路由函数 + 它可能指向的全部节点。
     *
     * [targets] 单独留着是为了 [validate] 能检查每个可能的目标都真实存在——
     * 路由函数是黑盒，只有登记时把值集抄一份，校验期才不用执行它。
     */
    private data class ConditionEdge<S : OrchestratorState>(
        val targets: List<String>,
        val route: (S) -> String?,
    )

    companion object {
        /** 默认步数上限：够跑完十几步的真实流程，又能拦住原地打转。 */
        const val DEFAULT_MAX_STEPS: Int = 50
    }
}

/**
 * 一次图运行的结果。
 *
 * @property answer 最终交给用户的正文（最后一个节点的产出或显式 Finish 的内容）。
 * @property trace 实际走过的节点名，按执行顺序；排查「为什么走了这条分支」时看它。
 * @property truncated 是否因为跑满步数上限被截断（见 [Orchestrator.run]）。
 */
data class OrchestratorResult(
    val answer: String,
    val trace: List<String>,
    val truncated: Boolean,
)
