package com.example.core.agent

/**
 * 本轮是否授予 `dispatch_subagent`。
 *
 * 为什么由框架决定、而不是让模型自己判断：判据一旦写成提示词，模型就得自己解释「这次算不算宽范围」，
 * 而它总能合理化。实测「这个类有什么 bug」这种单文件任务，模型在读了一个文件之后就派了 explorer，
 * 理由是它会数到「三次侦察」——可 `read_file` 本来就不该算侦察；子代理跑满 12 步回来仍是
 * 「未能确认」，主对话只好把同一批文件再读一遍，一份上下文付了两遍。
 *
 * 所以分工是：「要不要派」由代码按可测信号给，「什么时候派」才留给模型。
 */
enum class DispatchPolicy {
    /** 本轮不提供派发工具：单文件 / 单点问题在主对话里读完即可。 */
    FORBIDDEN,

    /** 本轮提供派发工具：跨文件改动、宽范围扫描、入口还没定位。 */
    ALLOWED,
}

/**
 * 判定「这一轮该不该派子代理」所需的现场信号。
 *
 * 全部取自发送那一刻已经掌握的东西（用户正文、@ 引用、编辑器快照），不反向解析 `<turn_context>`：
 * 那是写给模型看的渲染结果，按它反推既脆弱又晚一步，而发送路径手上本来就有原始值。
 *
 * @param request 用户这一轮的原文（不含 turn_context 与系统提示）。
 * @param entryFiles 已经定位到的入口文件（Active File、@ 引用的文件、选区所在文件），已去重。
 * @param selectedRanges 选区段数：>0 说明用户把范围指到了具体几行。
 * @param mentionedDirectories @ 引用的目录个数：引用了目录，范围天然是宽的。
 */
data class TaskShape(
    val request: String,
    val entryFiles: List<String> = emptyList(),
    val selectedRanges: Int = 0,
    val mentionedDirectories: Int = 0,
)

/**
 * 任务形状 → 派发策略。
 *
 * 只有两个出口，且默认允许：误禁的代价是复杂任务退回主对话自己扫二十步（上下文被源码撑满，
 * 正是子代理要解决的问题）；误派的代价只是多付一份上下文。所以判据刻意「窄而硬」——
 * 只有当入口唯一、且用户自己把范围指到了具体文件 / 行 / 类名时才禁派。
 */
object TaskShapePolicy {

    /** 入口文件到这个数，说明用户已经在圈定多个位置：允许派。 */
    private const val MULTI_ENTRY = 2

    /** 文件名短于这个长度时只按完整路径匹配：`a.ts`、`R.java` 按名字匹配等于全命中。 */
    private const val MIN_STEM = 4

    /** 用户自己在说「范围很大」：这类表述下即使只开着一个文件也允许派。 */
    private val BROAD_MARKERS = listOf(
        "全项目", "整个项目", "所有", "全部", "哪些地方", "哪里用到", "哪里调用", "谁调用",
        "梳理", "审计", "排查一遍", "整体", "架构", "依赖链", "重构", "迁移", "每个文件",
        "whole project", "entire project", "all usages", "all references", "where is", "where are",
        "find all", "call hierarchy", "across the codebase", "audit", "refactor", "migrate",
        "every file", "throughout",
    )

    /** 用户把范围指到了单点：这类表述下列出再多文件也只是「看这一个」。 */
    private val FOCUS_MARKERS = listOf(
        "这个类", "这个方法", "这个函数", "这个文件", "这个接口", "这一行", "这几行",
        "这段代码", "这段逻辑", "此处", "该文件", "该类", "该方法", "该接口",
        "this class", "this method", "this function", "this file", "this interface",
        "this line", "these lines", "this snippet", "this code",
    )

    /**
     * 判定顺序即优先级：
     * 1. 目录 / 多入口 / 全局措辞 → 允许（用户已经说明范围大）；
     * 2. 一个入口都没有 → 允许（连从哪开始读都不知道，本来就要探索）；
     * 3. 仅剩一个入口 → 有选区、有单点措辞、或正文点名了这个文件时不派。
     */
    fun decide(shape: TaskShape): DispatchPolicy {
        if (shape.mentionedDirectories > 0) return DispatchPolicy.ALLOWED
        if (shape.entryFiles.size >= MULTI_ENTRY) return DispatchPolicy.ALLOWED

        val text = shape.request.lowercase()
        if (BROAD_MARKERS.any { text.contains(it) }) return DispatchPolicy.ALLOWED

        val entry = shape.entryFiles.firstOrNull() ?: return DispatchPolicy.ALLOWED
        if (shape.selectedRanges > 0) return DispatchPolicy.FORBIDDEN
        if (FOCUS_MARKERS.any { text.contains(it) }) return DispatchPolicy.FORBIDDEN
        if (mentionsEntry(text, entry)) return DispatchPolicy.FORBIDDEN
        return DispatchPolicy.ALLOWED
    }

    /** 正文里是否点名了这个入口：认类名（去扩展名）或完整路径，短名只认路径。 */
    private fun mentionsEntry(loweredText: String, entry: String): Boolean {
        val path = entry.replace('\\', '/').lowercase()
        if (loweredText.contains(path)) return true
        val stem = path.substringAfterLast('/').substringBeforeLast('.')
        return stem.length >= MIN_STEM && loweredText.contains(stem)
    }
}
