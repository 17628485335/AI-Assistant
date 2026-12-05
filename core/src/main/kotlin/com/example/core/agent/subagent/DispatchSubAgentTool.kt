package com.example.core.agent.subagent

import com.example.core.tool.Tool
import com.example.core.tool.ToolCallScope
import com.example.core.tool.ToolFailure
import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolOutput
import com.example.core.tool.ToolParam

/** 工具名：与 `@ToolMeta(name)`、`ReActAgent` 的白名单、聊天卡片映射三处保持一致。 */
internal const val DISPATCH_SUBAGENT_TOOL = "dispatch_subagent"

/**
 * 派生子代理。
 *
 * 编排器（主 agent）用它把「探索」或「单步执行」交给独立上下文的子代理：
 * 子代理读进去的源码、跑出来的构建日志都留在它自己的上下文里，只有结论回到本对话。
 * 这样一条重构任务可以从头跑到尾而不会把主对话撑爆，也不需要在每一步之间反复重读文件。
 *
 * 工具本身只做参数校验与「类型 → 策略」的转交，执行细节在 [ExplorerSubAgent] / [ExecutorSubAgent]。
 */
@ToolMeta(
    name = DISPATCH_SUBAGENT_TOOL,
    description = "把一段独立工作交给子代理：它在独立上下文里执行，只把结论带回本轮，读过的源码与日志不会占用本对话。" +
        "type=explorer：只读探索（禁止写入），返回关键路径 / 核心类与方法 / 依赖关系 / 摘要——" +
        "重构、迁移或跨模块改动之前先用它摸清现状；" +
        "type=executor：执行计划中的**一步**（读局部代码 → 应用改动 → 跑该步的编译/测试），" +
        "返回改动摘要 / 修改文件 / 验证结果。" +
        "子代理看不到本对话，task 与 context 必须自带全部前提（查过什么、用户确认了什么）；" +
        "它也不会向你提问：需要用户决定的事仍由你在本对话里 ask_user。" +
        "一次只派一个，拿到结果再决定下一步。",
    icon = ToolIcons.SUBAGENT,
    params = [
        ToolParam(
            name = "type",
            description = "子代理类型：explorer（只读探索，缺省值）| executor（单步执行，会改文件）",
            required = true,
        ),
        ToolParam(
            name = "task",
            description = "交给子代理的具体任务：要查清/改完什么、范围与边界、产出要求",
            required = true,
        ),
        ToolParam(
            name = "context",
            description = "已知前提：explorer 的关键路径、用户的确认、上一步的报错；子代理看不到本对话",
        ),
        ToolParam(
            name = "files",
            description = "3~5 个具体入口文件，逗号/换行分隔：告诉子代理「从哪个文件开始读」，它就能直接开工。" +
                "不要只写目录或整个模块——一路的步数上限扫不完一个包，实测范围的量级就决定了它能不能收尾；" +
                "确实定位不到具体文件时才写目录，并在 task 里说明为什么只能给目录",
        ),
        ToolParam(
            name = "verify",
            description = "executor 的验证方式，如 `./gradlew :core:compileKotlin` 或具体测试类；留空由子代理选最小范围",
        ),
        ToolParam(name = "step", description = "计划步骤标识，如 `3/7 抽出 LlmClient 接口`，防止子代理扩大范围"),
    ],
)
class DispatchSubAgentTool(private val dispatcher: SubAgentDispatcher) {

    /** 成功时返回 [ToolOutput]：正文是报告，[ToolOutput.changes] 是子代理改动的前后快照。 */
    fun handle(args: Map<String, Any?>): Any {
        val rawType = (args["type"] as? String)?.trim().orEmpty()
        // 缺省按 explorer 派发（见 SubAgentType.resolve）：漏传一个字段不该让整轮派发作废。
        val type = SubAgentType.resolve(rawType)
            ?: throw ToolFailure("type 只能是 ${SubAgentType.ids}（${SubAgentType.describe()}），收到：$rawType")
        // 兜底派发时要在报告里留痕：否则模型会以为它派的是 executor，把「没改动」读成「改动失败」。
        val fallbackNote = if (rawType.isEmpty()) {
            "（本次调用未指定 type，已按只读 explorer 派发；需要改文件请显式传 type=executor）\n\n"
        } else {
            ""
        }
        val task = (args["task"] as? String)?.trim().orEmpty()
        if (task.isEmpty()) throw ToolFailure("task 不能为空：写清这一步要查清/改完什么。")
        // 反编译类取证一律不接：命令守卫本来就会拒掉 javap / unzip -p / jar tf，
        // 环境规则也明写「不要为了看 jar 里有什么而反编译」。写进 task 只会让子代理
        // 花掉几步撞在拒执上，最后带着「未能确认」回来——本次实测就占了两步。
        val forbidden = DECOMPILE_MARKERS.firstOrNull { it in task.lowercase() }
        if (forbidden != null) {
            throw ToolFailure(
                "task 里包含反编译取证（$forbidden）：这类命令会被只读守卫拒绝，子代理跑不出结果。" +
                    "要看库里的类就用 library_api（只传全限定类名），或改成读项目内的调用方与用法。",
            )
        }

        val request = SubAgentRequest(
            type = type,
            // 验收标准由框架补在 task 末尾，而不是指望模型每次自己写：
            // 没有它，explorer 会把 12 步全花在扩范围上，最后在软/硬上限被截断。
            task = task + ACCEPTANCE_APPENDIX,
            context = (args["context"] as? String)?.trim().orEmpty(),
            files = splitPaths(args["files"] as? String),
            verify = (args["verify"] as? String)?.trim().orEmpty(),
            step = (args["step"] as? String)?.trim().orEmpty(),
        )
        val result = dispatcher.dispatch(request, sessionId())
        // 失败走 ToolFailure：编排器侧的 ok=false 会进入它的终止与收敛判断，
        // 而把它当普通结果返回，模型容易读成「这一步做完了」继续往下走。
        // 已经落地的改动仍要随失败一起交回：子代理可能改了两个文件才被第三步卡住。
        if (!result.ok) throw ToolFailure(fallbackNote + result.render(), result.changes)
        // 改动全文不进正文（下一次请求要重付一遍 token），只走结构化输出交给宿主画 diff。
        return ToolOutput(fallbackNote + result.render(), changes = result.changes)
    }

    companion object {
        /**
         * 子代理会话 id：复用本次工具调用的 callId。
         *
         * 界面上的胶囊/卡片就是按这个 id 找会话文件的；拿不到调用 id 时（测试直接调 handler）
         * 退回一个随机 id——会话仍能跑，只是不会和任何卡片对应。
         */
        private fun sessionId(): String =
            ToolCallScope.callId?.takeIf { it.isNotBlank() } ?: java.util.UUID.randomUUID().toString()

        /** 注册入口：工具需要运行期的 dispatcher（持有 client 与工具表），不能走无参构造。 */
        fun tool(dispatcher: SubAgentDispatcher): Tool =
            Tool.of<DispatchSubAgentTool> { DispatchSubAgentTool(dispatcher).handle(it) }

        /** `a, b\nc` → 三个路径；去重、限长，避免一次派发把整份文件清单灌进提示词。 */
        private fun splitPaths(raw: String?): List<String> = raw.orEmpty()
            .split(',', '，', ';', '；', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_PATHS)

        private const val MAX_PATHS = 20

        /** 反编译取证的特征词：命中即拒（大小写不敏感）。 */
        private val DECOMPILE_MARKERS = listOf(
            "javap", "unzip -p", "jar tf", "jar -tf", "decompil", "反编译",
        )

        /** 派发时统一附在 task 末尾的验收标准。 */
        private const val ACCEPTANCE_APPENDIX =
            "\n\n【验收标准】只回答上面列出的问题；答完立即按交付格式输出报告，" +
                "不要为补充证据扩大范围；读不到的内容写「未能确认」，不要猜。"
    }
}
