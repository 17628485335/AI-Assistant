@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.example.ide.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Size as GeometrySize
import com.intellij.openapi.diagnostic.Logger


/** 标题生成用的低温度：同一个问题每次都收敛到相近的概括，而不是随机发挥。 */
internal const val TITLE_TEMPERATURE = 0.2

/** 标签页标题的字符上限（按字符数，不是字节）。 */
private const val TITLE_MAX_CHARS = 15

/** 送给标题模型的最大输入长度：标题只需要开头这句诉求。 */
internal const val TITLE_INPUT_CHARS = 600

internal const val TITLE_SYSTEM_PROMPT = """你是对话标签页的标题生成器。
规则：
1. 根据用户的第一条提问，概括这段对话要解决的问题或要做的事。
2. 不超过 $TITLE_MAX_CHARS 个字符（中文按字计），不要句号、引号、序号，也不要"标题："这类前缀。
3. 使用简体中文；涉及文件名、类名等技术名词时保留英文原文。
4. 只输出标题本身：不要解释、不要换行、不要代码块。"""

/**
 * 清洗模型返回的标题：取第一行、去掉引号/常见前缀/句末标点，并压到 [TITLE_MAX_CHARS] 以内。
 * 模型偶尔会返回整句或带引号的短语，这里统一收敛成可直接显示在标签页上的短标题。
 */
internal fun cleanSessionTitle(raw: String): String {
    val line = raw.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
    return line
        .trim('"', '\'', '“', '”', '‘', '’', '「', '」', '『', '』', '`', '#', '*', '《', '》')
        .removePrefix("标题：")
        .removePrefix("标题:")
        .removePrefix("Title:")
        .removePrefix("title:")
        .trim()
        .trimEnd('。', '，', '、', '！', '？', '.', ',', '!', '?')
        .trim()
        .take(TITLE_MAX_CHARS)
        .trim()
}

/** 润色用的低温度：稳定地改写提示词，而不是自由发挥。 */
internal const val POLISH_TEMPERATURE = 0.3

internal const val POLISH_SYSTEM_PROMPT = """你是提示词润色助手。把用户给出的草稿改写为清晰、具体、可执行的提示词。
规则：
1. 保留原意、技术细节、文件路径、报错信息与约束条件，不要臆造不存在的事实。
2. 补齐必要的上下文与验收标准，用短段落或分点组织，便于阅读。
3. 使用简体中文，专业术语保留英文原文。
4. 只输出润色后的提示词正文：不要解释、不要写"以下是"之类的引导语、不要加代码块围栏。"""

/** 去掉模型偶尔包上的代码块围栏和多余首尾空白。 */
internal fun cleanPolishedText(raw: String): String {
    var text = raw.trim()
    if (text.startsWith("```")) {
        val firstLineEnd = text.indexOf('\n')
        if (firstLineEnd >= 0) text = text.substring(firstLineEnd + 1)
        if (text.endsWith("```")) text = text.dropLast(3)
    }
    return text.trim()
}

/**
 * 轮末预测的开头（临时关掉时改这里：false = 不发旁路请求，也不出候选）。
 *
 * 关掉的理由不限于效果：它是每轮结束后的第二次请求，会在 `Praxis.Request` 旁边多出一串
 * `Praxis.PredictInput` 日志，排查主请求缓存命中时算干扰项。改回 true 即恢复，其余代码不用动。
 */
internal const val SUGGESTIONS_ENABLED = false

/** 轮末预测的候选条数：显示只用第一条，其余留给后续的前缀补全。 */
private const val SUGGEST_COUNT = 3

/**
 * 单条候选的字符上限。
 *
 * 这里要的是「一句能直接发送的话」：短了（“继续”“好的”）没有信息量，用户还得自己补全；
 * 长了占位符会截断。40 字差不多是中文一句完整指令的长度（带上文件或函数名）。
 */
private const val SUGGEST_MAX_CHARS = 40

/** 预测温度略高：三条候选要覆盖不同方向，而不是同一句话的三种说法。 */
internal const val SUGGEST_TEMPERATURE = 0.8

/** 预测的输出上限：三条 40 字候选 + 换行 ≈ 180 token，留出余量免得第三句被截断。 */
internal const val SUGGEST_MAX_TOKENS = 240

/** 预测的网络超时：它只是锦上添花，卡住就放弃，绝不能拖住下一轮发送。 */
internal const val SUGGEST_TIMEOUT_SECONDS = 30L

/** 预测请求的日志：前缀逐条对比与 usage 只在这里可见，排查缓存先看它。 */
internal val PREDICT_LOG = Logger.getInstance("Praxis.PredictInput")

/** 主请求的日志：带图的提问记一行张数与体积；每次模型调用记一行用量与耗时。
 *
 * 排查前缀缓存看后者：`cached` 接近 `prompt` 才是真的命中了，`miss` 突然变大就是这一整段重算。
 */
internal val REQUEST_LOG = Logger.getInstance("Praxis.Request")

internal const val SUGGEST_SYSTEM_PROMPT = """你是输入补全器。读上面的对话，写出提问者接下来最可能输入的三句话。
规则：
1. 每行一句，共三行。不要编号、引号、项目符号、解释或代码块。
2. 每句最多 $SUGGEST_MAX_CHARS 个字，写成可以直接发送的完整一句：说清对象和动作（哪个文件、哪个符号、什么现象要改成什么），不要只写「继续」「好的」这类没有信息量的短句。
3. 三句覆盖不同方向：一句追问细节，一句要求继续或执行，一句纠正或补充约束。
4. 不要复述用户已经说过的内容，不要替助手回答，不要调用任何工具。"""

/** 行首编号（`1.` / `1、` / `1)`）与列表符号，解析时统一剥掉。 */
private val SUGGEST_INDEX_PREFIX = Regex("^\\d+\\s*[.、)）,，:：]\\s*")

/**
 * 从模型输出里取候选：一行一句，剥掉编号/引号/列表符号，丢掉解释性长句与空行。
 *
 * 模型偶尔会加上「用户：」前缀或整段分析，这里一律收敛成能直接放进输入框的短句。
 */
internal fun parseSuggestions(raw: String): List<String> =
    raw.lineSequence()
        .map { it.trim() }
        .map { SUGGEST_INDEX_PREFIX.replace(it, "") }
        .map { it.removePrefix("- ").removePrefix("* ").removePrefix("用户：").removePrefix("用户:") }
        .map { it.trim('"', '\'', '“', '”', '‘', '’', '「', '」', '『', '』', '`', ' ') }
        .filter { it.isNotEmpty() && it.length <= SUGGEST_MAX_CHARS }
        .distinct()
        .take(SUGGEST_COUNT)
        .toList()
