package com.example.core.agent.orchestrator

import com.example.core.agent.PlanApproval
import com.example.core.agent.PlanSnapshot
import com.example.core.message.Message
import com.example.core.message.Role

/**
 * 计划编排的阶段。
 *
 * 只描述「这一轮走到哪一步」，不描述「用什么工具」。取值由 [PlanAndExecuteState] 从计划与
 * 探索标记现算，不单独落盘——派生值与源数据一旦对不上，闸门就会判错。
 */
enum class PlanPhase(val id: String) {
    /** 没有计划，也没有待消化的探索结论。 */
    IDLE("idle"),

    /** explorer 已返回、结论还没写成计划：下一步该规划，而不是动手。 */
    PLANNING("planning"),

    /** 计划已写出、用户还没回应：这段时间里任何写操作都不执行。 */
    AWAITING_APPROVAL("awaiting_approval"),

    /** 计划已批准，还有条目停在 `[ ]` / `[~]`。 */
    EXECUTING("executing"),

    /** 计划全部勾完（或清空）：这项任务收尾，下一个任务重新走「探索 → 计划 → 确认」。 */
    DONE("done"),
    ;

    companion object {
        /** 认不出的值一律当 [IDLE]：旧数据或手改过的文件不能把闸门锁死。 */
        fun fromId(raw: String?): PlanPhase =
            entries.firstOrNull { it.id == raw?.trim() } ?: IDLE
    }
}

/** 单个计划条目的执行状态，由条目行首的标记 `[ ] / [~] / [x] / [-]` 解析而来。 */
enum class StepStatus(val mark: String) {
    /** `[ ]`：还没开始。 */
    PENDING("[ ]"),

    /** `[~]`：正在执行。 */
    RUNNING("[~]"),

    /** `[x]` / `[✓]`：已完成。 */
    DONE("[x]"),

    /** `[-]`：已取消，不再执行。 */
    SKIPPED("[-]"),
    ;

    companion object {
        /** 从已清洗过的条目行解析状态；认不出的标记一律当 [PENDING]。 */
        fun of(line: String): StepStatus = when {
            line.startsWith("[~]") -> RUNNING
            line.startsWith("[x]", ignoreCase = true) || line.startsWith("[✓]") -> DONE
            line.startsWith("[-]") -> SKIPPED
            else -> PENDING
        }
    }
}

/** 计划里的一个条目：序号 + 正文 + 状态。 */
data class PlanStep(
    /** 0-based 序号，与 `todo_write` 的条目顺序一致。 */
    val index: Int,
    /** 去掉状态标记后的正文。 */
    val text: String,
    val status: StepStatus,
) {
    /** 这一条还需要执行。 */
    val isOpen: Boolean get() = status == StepStatus.PENDING || status == StepStatus.RUNNING
}

/**
 * 「先规划、再逐步执行」的编排状态。
 *
 * 计划语义全部住在这里：计划原文、审批状态、探索标记、步进游标、每步结论与消息。
 * 基类 [OrchestratorState] 只是一个空标记——图机制不关心状态里有什么，
 * 别的编排（评审、调试）可以自己定义一份状态，不必背上一堆用不到的字段。
 *
 * [steps] 故意做成派生属性而不是独立字段：条目就是 [planItems]，另存一份
 * 迟早与原文对不上（勾了进度但列表没变），而闸门与进度卡读的正是这两处。
 *
 * 注意：不要在子类里覆写 [restore]。`init` 会调用它，此时子类字段尚未初始化，
 * 覆写里写下的值随后会被属性初始化语句覆盖——要恢复任务级状态，由调用方在构造之后
 * 显式调用 [restoreTask]。
 */
open class PlanAndExecuteState(
    /**
     * 上次会话结束时的编排状态，由会话层落盘、重建时传回。
     *
     * 少了它，「计划待确认」只活到实例销毁为止：改一次设置或重启一次 IDE，
     * 闸门就当从来没有过计划，模型可以直接开干。
     */
    initial: PlanSnapshot? = null,
    /** 用户这一轮要达成的目标，原话即可，不做改写。 */
    userGoal: String = "",
) : OrchestratorState {

    /** `todo_write` 的原始 items（每行一项，含状态标记）；空串 = 没有计划。 */
    var planItems: String = ""
        protected set

    /** 当前计划的审批状态，跨请求保留（取值见 [PlanApproval]）。 */
    var approval: PlanApproval = PlanApproval.NONE
        protected set

    /** explorer 已返回、结论还没写成计划。计划已确认时不置位：那时探索只是补细节。 */
    var exploredSincePlan: Boolean = false
        protected set

    /**
     * 已见过的最多计划条目数，用于判断本轮 `todo_write` 是否带来了「新计划」。
     *
     * 峰值没有落盘：恢复时取当前条目数，偏小只会让下一份计划更容易被判成新计划，
     * 也就是多确认一次——恢复只能往「多问」的方向错。
     */
    var plannedItemCount: Int = 0
        protected set

    /**
     * 用户确认过的那份计划正文（已去掉状态标记），用来识别「计划被换成了另一份」。
     *
     * 只在计划需要重新确认时更新：勾进度、措辞润色都不动它，比对基准才稳定。
     */
    var lastPlanBody: String = ""
        protected set

    init {
        // 必须放在字段声明之后：初始化语句按书写顺序执行，写在前面会被初值覆盖。
        initial?.takeUnless { it.isEmpty }?.let { restore(it) }
    }

    /** 当前阶段，由 [planItems] / [approval] / [exploredSincePlan] 现算。 */
    val phase: PlanPhase
        get() = when {
            approval == PlanApproval.PENDING -> PlanPhase.AWAITING_APPROVAL
            !hasPlan -> if (exploredSincePlan) PlanPhase.PLANNING else PlanPhase.IDLE
            isFinished(planItems) -> PlanPhase.DONE
            else -> PlanPhase.EXECUTING
        }

    /** 手上有没有一份计划。 */
    val hasPlan: Boolean
        get() = planItems.isNotBlank()

    /**
     * 计划还没走完：还有条目停在 `[ ]` / `[~]`。
     *
     * 只看「全部完成」不够——空计划也被判成全部完成（空集的 `all{}` 恒为真），
     * 所以先要求计划非空。
     */
    val unfinished: Boolean
        get() = hasPlan && !isFinished(planItems)

    /** 计划刚写出、正等用户点头。 */
    val awaitingApproval: Boolean
        get() = approval == PlanApproval.PENDING

    /**
     * 计划刚写出：置为待确认，执行节点在这之前不放行。
     *
     * 与 Chat 模式同一套语义：写计划是一回事，动工作区是另一回事。
     * 用户下一轮开口即视为回应（见 [approvePending]）。
     */
    open fun requestApproval() {
        approval = PlanApproval.PENDING
        lastPlanBody = bodyOf(planItems)
    }

    /**
     * 规划节点交回一份计划：正文变了就重新请求确认，没变就沿用现有审批状态。
     *
     * 为什么按正文判断而不是「每轮都确认」：用户对计划说「开始」后本轮已批准，
     * 模型重新规划通常会原样输出；再确认一次就变成每轮都要点一遍。
     * 而用户提出修改时正文必然变化，闸门重新合上，改动不会被静默执行。
     *
     * 勾进度不走这里（见 [markStep]）：那只是标记变化，正文没变，不该重新确认。
     */
    open fun applyPlan(items: String) {
        val changed = bodyOf(items) != lastPlanBody
        updatePlan(items)
        // 没有审批记录的计划一律要确认：旧数据或手改过的快照可能只有条目、
        // approval 却是 none，按「没变」放行就等于让一份没人看过的计划直接开工。
        if (changed || approval == PlanApproval.NONE) requestApproval()
    }

    /**
     * 用户对上一条计划的回应（原话）。
     *
     * 只活在本轮：规划节点据此判断「同意原样执行」还是「按反馈改写」。
     * 不落盘——下一轮用户还没开口时，这条回应已经用完了，留着只会被当成新指令。
     */
    var userFeedback: String = ""
        protected set

    /** 记下本轮用户对计划的回应；[start] 会清掉它。 */
    open fun acceptFeedback(text: String) {
        userFeedback = text.trim()
    }

    /**
     * 用户开口了：把待确认的计划放行。
     *
     * 框架读不出「同意 / 不同意」的语义，只保证「用户开口之前不许动工作区」；
     * 不同意时用户的话会作为新输入被模型读到，它据此改写计划，状态又回到待确认。
     *
     * @return 这次调用是否真的解锁了一份计划（供调用方决定要不要发状态事件）。
     */
    open fun approvePending(): Boolean {
        if (approval != PlanApproval.PENDING) return false
        approval = PlanApproval.APPROVED
        return true
    }

    /** 当前状态的可落盘快照。 */
    fun snapshot(): PlanSnapshot = PlanSnapshot(planItems, approval, exploredSincePlan)

    /**
     * 从快照恢复。
     *
     * [plannedItemCount] 取当前计划的条目数（理由见该字段注释）；
     * [lastPlanBody] 取去掉标记后的正文，让「计划被改写」有稳定的比对基准。
     */
    open fun restore(snapshot: PlanSnapshot) {
        planItems = snapshot.items
        approval = snapshot.approval
        exploredSincePlan = snapshot.exploredSincePlan
        plannedItemCount = countOf(snapshot.items)
        lastPlanBody = bodyOf(snapshot.items)
    }

    /**
     * 只改计划原文与进度峰值，不动审批状态与 [lastPlanBody]。
     *
     * 勾进度不能走 [restore]：那会把 [lastPlanBody] 重算成当前正文，
     * 「计划被改写」的比对基准就跟着漂移——已确认的计划每勾一步都会被判成新计划，
     * 于是每一步都要重新确认一次。
     */
    protected fun updatePlanItems(items: String) {
        planItems = items
        plannedItemCount = maxOf(plannedItemCount, countOf(items))
    }

    /** 用户的目标原话。空串 = 还没有明确目标。 */
    var userGoal: String = userGoal
        protected set

    /**
     * 当前执行到第几条（0-based）；-1 = 还没开始。
     *
     * 与 [steps] 里的 `[~]` 标记是两回事：标记是给用户看的进度，这个字段是
     * 编排器自己的游标，允许「游标指向的条目已经勾完」这种中间态。
     */
    var currentStep: Int = -1
        protected set

    /** 每一步执行完的结论，key = [PlanStep.index]。只增不改，供收尾时汇总。 */
    val stepSummaries: MutableMap<Int, String> = LinkedHashMap()

    /**
     * 每一步被执行的次数（含失败重试），key = [PlanStep.index]。
     *
     * 用来识别「同一步反复失败」：replan 原样返回计划是健康情况（它可能判断不需要调整），
     * 不能因此就跳过这一步；但同一步失败到第三次，再派一次只会原样再失败，
     * 该把它标 `[-]` 交给收尾，而不是耗到图的步数上限。
     */
    private val attemptCounts: MutableMap<Int, Int> = HashMap()

    /**
     * 每一步的完整对话往返，key = [PlanStep.index]。
     *
     * 与 [stepSummaries] 的分工：摘要是给模型看的压缩结论（进下一步的提示词），
     * 这里是该步的原始消息（user 任务 + assistant 工具调用 + tool 结果），供回放与排查。
     * 追加而不是覆盖：重试同一步时，第一次为什么失败也要留着。
     */
    val stepMessages: MutableMap<Int, MutableList<Message>> = LinkedHashMap()

    /** 最终答案；null = 还没收尾。 */
    var finalAnswer: String? = null
        protected set

    /**
     * 规划节点交回的正文（计划为空时它就是用户唯一能看到的解释）。
     *
     * 为什么不直接丢给 `Orchestrator.run` 的 lastOutput：那条路径只在图被截断时才用，
     * 而「模型没按格式写计划」是正常结束，会走到收尾节点，正文就被 `defaultAnswer`
     * 那句「没有需要执行的步骤」覆盖掉了。
     */
    var planNarrative: String = ""
        protected set

    /** 记下规划节点的正文，供收尾时在无计划的情况下透传。 */
    open fun recordPlanNarrative(text: String) {
        planNarrative = text.trim()
    }

    /** 计划条目，从 [planItems] 现算（理由见类注释）。 */
    val steps: List<PlanStep>
        get() = linesOf(planItems).mapIndexed { index, line ->
            PlanStep(index = index, text = line.substringAfter(']', line).trim(), status = StepStatus.of(line))
        }

    /** 游标指向的条目；越界或还没开始时为 null。 */
    val step: PlanStep?
        get() = steps.getOrNull(currentStep)

    /** 下一条待执行的条目；全部做完时为 null。 */
    val nextStep: PlanStep?
        get() = steps.firstOrNull { it.isOpen }

    /** 全部条目都已完成或取消。空计划也算——调用方要判断「有没有活」请先看 [hasPlan]。 */
    val allStepsDone: Boolean
        get() = steps.all { !it.isOpen }

    /**
     * 开始一个新任务：清空上一任务的计划与进度，只保留 [goal]。
     *
     * 计划也要清：agent 实例按配置缓存复用，同一个实例会连着服务多条任务。
     * 只清任务级字段的话，下一轮若规划节点没按格式输出（解析失败 → 不更新计划），
     * 就会拿着上一轮的计划继续执行——用户看到的是「新任务在改旧任务的文件」。
     */
    open fun start(goal: String) {
        reset()
        clearPlan()
        userGoal = goal
    }

    /** 清空计划本身及其审批/探索状态；与 [reset] 分开，后者只管任务级进度。 */
    protected fun clearPlan() {
        updatePlanItems("")
        plannedItemCount = 0
        approval = PlanApproval.NONE
        exploredSincePlan = false
        lastPlanBody = ""
    }

    /** 把游标推进到下一条待执行的条目；没有剩余条目时置 -1。 */
    open fun advance() {
        currentStep = nextStep?.index ?: -1
    }

    /**
     * 从当前游标之后找下一条待执行条目。
     *
     * 与 [advance] 的区别：`advance` 取的是「全局第一条 open」，当前面还留着失败条目
     * （`[~]`）时会把游标拉回去，已经推进的步被回退。执行成功后的推进必须用这个版本。
     */
    open fun advanceFromCurrent() {
        val from = currentStep + 1
        currentStep = steps.drop(from).firstOrNull { it.isOpen }?.index ?: -1
    }

    /**
     * 本步是否已经尝试过（用于识别「同一步反复执行」）。
     *
     * 只看 [stepSummaries]：失败也会写一条结论，所以「有结论」= 这一条跑过至少一次。
     */
    fun attempted(index: Int): Boolean = index >= 0 && stepSummaries.containsKey(index)

    /** 某一步被执行的次数（含失败重试）。 */
    fun attempts(index: Int): Int = attemptCounts[index] ?: 0

    /** 记一次执行尝试；重试上限由 [RePlanNode] 用它判定是否放弃这一条。 */
    open fun recordAttempt(index: Int) {
        if (index < 0) return
        attemptCounts[index] = attempts(index) + 1
    }

    /** 记下某一步的结论；同一序号后写的覆盖先写的（重试时只留最后一次）。 */
    open fun recordStepSummary(index: Int, summary: String) {
        if (index < 0) return
        stepSummaries[index] = summary
    }

    /** 追加一条属于某一步的消息；[index] 为负时丢弃（没有归属的步骤）。 */
    open fun recordStepMessage(index: Int, message: Message) {
        if (index < 0) return
        stepMessages.getOrPut(index) { mutableListOf() } += message
    }

    /**
     * 追加一整段属于某一步的对话。
     *
     * 重试同一步时追加而不是覆盖：第一次为什么失败也是这一步的一部分，
     * 覆盖掉就只剩最后一次，排查时看不到「试过什么、错在哪」。
     *
     * 但 system 提示词只留第一条：每次重试的 system 都带着当时的计划快照，
     * 全留下会让这一步的消息无限膨胀，而且旧快照与当前计划对不上，回放时极易误读。
     */
    open fun recordStepMessages(index: Int, messages: List<Message>) {
        if (index < 0 || messages.isEmpty()) return
        val target = stepMessages.getOrPut(index) { mutableListOf() }
        val hasSystem = target.any { it.role == Role.SYSTEM }
        target += if (hasSystem) messages.filterNot { it.role == Role.SYSTEM } else messages
    }

    /** 某一步的完整消息往返；没有记录时为空表。 */
    fun messagesOf(index: Int): List<Message> = stepMessages[index].orEmpty()

    /**
     * 用一份新计划替换当前计划（`todo_write` 的原始 items）。
     *
     * 只改原文与进度峰值，审批状态由调用方决定：写计划的是编排器，
     * 「这份计划要不要用户点头」属于闸门判断，不该藏在状态对象里。
     *
     * 改写前先按正文把 [stepSummaries] / [stepMessages] 对齐到新下标：
     * rePlan 允许中途插入或删除条目，下标一变，旧摘要就会挂到别的步骤上，
     * 下一步的提示词与进度卡都会张冠李戴。
     */
    open fun updatePlan(items: String) {
        val remapped = remapByText(items)
        updatePlanItems(items)
        stepSummaries.clear()
        stepSummaries.putAll(remapped.summaries)
        stepMessages.clear()
        stepMessages.putAll(remapped.messages)
        // 游标跟着同一条正文走；找不到（条目被删）就交给 advance() 重新定位。
        currentStep = remapped.currentStep
    }

    /**
     * 把旧下标上的进度按「条目正文」搬到新计划的下标上。
     *
     * 为什么按正文而不是按位置：rePlan 的典型改动是「在第 2 步前插一条」，
     * 位置全变而正文不变；按位置搬会把第 2 步的结论记到新插入的那条上。
     * 正文比对前先去掉状态标记并压掉空白——模型重写计划时常顺手改措辞的空白。
     *
     * 同一正文出现多次时按出现顺序依次消耗，避免两条相同描述共用一份结论。
     */
    private fun remapByText(items: String): Remap {
        val newSteps = linesOf(items)
        val oldSteps = linesOf(planItems)
        val used = HashSet<Int>()
        val indexMap = HashMap<Int, Int>()

        oldSteps.forEachIndexed { oldIndex, oldLine ->
            val key = normalize(oldLine)
            val newIndex = newSteps.indices.firstOrNull { it !in used && normalize(newSteps[it]) == key }
            if (newIndex != null) {
                used += newIndex
                indexMap[oldIndex] = newIndex
            }
        }

        val summaries = LinkedHashMap<Int, String>()
        stepSummaries.forEach { (oldIndex, summary) ->
            indexMap[oldIndex]?.let { summaries[it] = summary }
        }
        val messages = LinkedHashMap<Int, MutableList<Message>>()
        stepMessages.forEach { (oldIndex, list) ->
            indexMap[oldIndex]?.let { messages[it] = list.toMutableList() }
        }
        return Remap(summaries, messages, indexMap[currentStep] ?: -1)
    }

    /** 条目正文的比较键：去掉状态标记与列表符号，压掉所有空白。 */
    private fun normalize(line: String): String =
        line.substringAfter(']', line)
            .trim()
            .trimStart('-', '*', '•', ' ')
            .filterNot { it.isWhitespace() }

    private data class Remap(
        val summaries: Map<Int, String>,
        val messages: Map<Int, MutableList<Message>>,
        val currentStep: Int,
    )

    /**
     * 把第 [index] 条勾成指定状态，写回 [planItems]。
     *
     * 为什么不提供「直接改 [steps]」：条目是 [planItems] 的派生视图，
     * 改视图不会回流到原文，进度卡与闸门读到的仍是旧值。
     * 越界或计划为空时什么都不做——宁可少勾一步，也不把下标算错的行写进计划。
     */
    open fun markStep(index: Int, status: StepStatus) {
        if (index < 0 || !hasPlan) return
        val lines = linesOf(planItems)
        if (index >= lines.size) return
        val updated = lines.toMutableList()
        updated[index] = "${status.mark} ${updated[index].substringAfter(']', updated[index]).trim()}"
        updatePlanItems(updated.joinToString("\n"))
    }

    /** 收尾：记下最终答案，游标归位。 */
    open fun complete(answer: String) {
        finalAnswer = answer
        currentStep = -1
    }

    /**
     * 清空任务级状态。
     *
     * 不动基类的计划字段：那部分由 `todo_write` 与审批闸门推进，清空它等于
     * 凭空撤销用户已经确认过的计划。任务结束时的清空走基类的计划收尾逻辑。
     */
    open fun reset() {
        userGoal = ""
        userFeedback = ""
        currentStep = -1
        stepSummaries.clear()
        stepMessages.clear()
        finalAnswer = null
    }

    /**
     * 恢复任务级状态（目标、游标、每步结论、最终答案）。
     *
     * 由调用方在构造之后显式调用：基类 `init` 里的 [restore] 早于子类字段初始化，
     * 在那里恢复会被初值覆盖（见类注释）。
     */
    open fun restoreTask(
        goal: String,
        currentStep: Int,
        summaries: Map<Int, String>,
        messages: Map<Int, List<Message>> = emptyMap(),
        finalAnswer: String?,
    ) {
        userGoal = goal
        this.currentStep = currentStep.coerceIn(-1, steps.lastIndex)
        stepSummaries.clear()
        stepSummaries.putAll(summaries)
        stepMessages.clear()
        messages.forEach { (index, list) -> stepMessages[index] = list.toMutableList() }
        this.finalAnswer = finalAnswer
    }

    companion object {
        /**
         * 计划原文 → 条目数。
         *
         * 只看行数：`[ ] / [~] / [x] / [-]` 都是条目，进度就在标记里。
         */
        fun countOf(items: String): Int = linesOf(items).size

        /**
         * 计划原文 → 去掉状态标记的正文，用来判断「计划是不是被改写了」。
         *
         * 只做去标记，不做归一化：中文措辞的「更具体」与「换成另一件事」
         * 在字面上分不开，归一化只会制造假阳性。
         */
        fun bodyOf(items: String): String =
            linesOf(items).joinToString("\n") { it.substringAfter(']', it).trim() }

        /**
         * 计划是否全部完成/取消。
         *
         * 空计划也算 true（空集的 `all{}` 恒为真），判断「还有没有活没干完」时
         * 必须先用 [hasPlan] 排除空计划。
         */
        fun isFinished(items: String): Boolean =
            linesOf(items).all { line ->
                line.startsWith("[x]", true) || line.startsWith("[✓]") || line.startsWith("[-]")
            }

        /** 逐行清洗：去掉列表符号与前导空白，空行不计。 */
        fun linesOf(items: String): List<String> =
            items.lineSequence()
                .map { it.trim().trimStart('-', '*', '•', ' ').trim() }
                .filter { it.isNotEmpty() }
                .toList()
    }
}
