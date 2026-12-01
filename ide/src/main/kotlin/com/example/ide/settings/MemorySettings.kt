package com.example.ide.settings

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import java.util.UUID

/** 单条记忆正文的上限：注入时压成一行，太长只会挤占历史预算。 */
private const val MAX_CONTENT_CHARS = 500

/** 单条记忆的关键词上限：再多会挤掉标题，检索收益也很小。 */
private const val MAX_KEYWORDS = 6

/** 合并后保留的子句数：记忆只表达「当前状态」，留最新的两条即可，不带历史。 */
private const val MAX_CLAUSES = 2

/**
 * 一条长期记忆的不可变视图。
 *
 * 界面与提示词注入都只读这个快照，避免直接读到可变的持久化 bean：
 * Compose 不会订阅 bean 的字段变化，改完统一走 [MemorySettings] 里的写入方法。
 */
data class MemoryItem(
    val id: String,
    val title: String,
    /** 正文：会被原样拼进提示词，尽量一句话说清结论。 */
    val content: String = "",
    val keywords: List<String> = emptyList(),
    /** 归属项目的根路径；空串表示全局记忆。项目删了或换了路径，这条记忆就不再注入。 */
    val projectBasePath: String = "",
    val updatedAt: Long = 0L,
) {
    /** 是否应注入到 [basePath] 对应的项目：全局记忆对所有项目生效，项目记忆只认自己的根路径。 */
    fun appliesTo(basePath: String?): Boolean =
        projectBasePath.isBlank() || projectBasePath == basePath
}

/**
 * [MemorySettings.update] 的结果：写入成功、条目已不存在、期间被别人改过。
 *
 * 用返回值而不是异常表达冲突：设置页需要分别处理「按新增重存」和「刷新后重新编辑」，
 * 两种情况都不能静默当成保存成功。
 */
sealed interface MemoryUpdate {
    data class Saved(val item: MemoryItem) : MemoryUpdate

    /** 条目在编辑期间被自动提炼合并（或另一个窗口改过），[current] 是最新内容。 */
    data class Conflict(val current: MemoryItem) : MemoryUpdate

    /** 条目已被删除（另一个窗口删除 / 清空）。 */
    object Missing : MemoryUpdate
}

/**
 * 长期记忆的持久化。
 *
 * 单独的 XML 存储（`praxis-memory.xml`），与模型 / 提示词设置解耦：
 * 记忆是「对话产出的数据」，读写频率和生命周期都跟设置项不同，混在一起会让每次改模型都重写整份记忆。
 *
 * 写入分两条路径：设置页的即时编辑（[setEnabled] / [update] / [remove] / [clearAll]），
 * 与摘要后的自动提炼（[upsert] / [upsertAll]）。
 *
 * **并发约定**：同一个 state 会被三类线程同时访问——设置页在 EDT、提炼在后台池、
 * 平台自动保存在自己的线程、请求组装在线程池。所有读写都在 [lock] 内完成，
 * 且日常改动一律「按 id / 字段」就地修改，不做「读整表快照 → 写回整表」，
 * 否则会互相覆盖（提炼刚写入的记忆被设置页手里的旧快照抹掉）。
 * [getState] 交给平台的是深拷贝，序列化期间提炼可以继续追加。
 */
@Service(Service.Level.APP)
@State(name = "Praxis.Memory", storages = [Storage("praxis-memory.xml")])
class MemorySettings : PersistentStateComponent<MemorySettings.State> {

    /** 所有读写共用一把锁：临界区只做内存操作，不会阻塞到值得用更细粒度锁的程度。 */
    private val lock = Any()

    private var currentState: State = State()

    /** 交给平台序列化的是快照：遍历列表的同时，提炼可能正在追加条目。 */
    override fun getState(): State = synchronized(lock) { currentState.copyOf() }

    override fun loadState(state: State) {
        synchronized(lock) { currentState = state }
    }

    /** 是否启用长期记忆（关闭后既不注入提示词，也不显示在对话里）。 */
    fun enabled(): Boolean = synchronized(lock) { currentState.enabled }

    /** 是否在对话历史被压缩后自动提炼记忆。 */
    fun autoExtract(): Boolean = synchronized(lock) { currentState.autoExtract }

    /** 全部记忆（所有项目），按更新时间倒序：最近沉淀的排在最前，与设置页的列表顺序一致。 */
    fun items(): List<MemoryItem> = synchronized(lock) { snapshot() }

    /** 某个项目实际生效的记忆：全局记忆 + 归属该项目的记忆。 */
    fun itemsFor(basePath: String?): List<MemoryItem> = synchronized(lock) {
        snapshot().filter { it.appliesTo(basePath) }
    }

    fun setEnabled(value: Boolean) {
        synchronized(lock) { currentState.enabled = value }
    }

    fun setAutoExtract(value: Boolean) {
        synchronized(lock) { currentState.autoExtract = value }
    }

    /**
     * 按「同项目 + 同标题」去重写入，返回最终落库的那条。
     *
     * 自动提炼会反复看到同一主题（同一份摘要、相近的轮次），直接 append 很快就会把 20 条的注入上限吃满；
     * 命中已有标题时就地合并正文与关键词，而不是新增一条。
     */
    fun upsert(item: MemoryItem): MemoryItem = synchronized(lock) { upsertLocked(item) }

    /** 批量 upsert：三条提炼结果一次写完，避免中间被别的写入插进来看见半成品。 */
    fun upsertAll(items: List<MemoryItem>): Int = synchronized(lock) {
        items.forEach { upsertLocked(it) }
        items.size
    }

    /**
     * 按 id 原地更新；带乐观锁：[expectedUpdatedAt] 与条目当前值不一致说明
     * 编辑期间已被自动提炼合并过，此时**不覆盖**，返回 [MemoryUpdate.Conflict]。
     *
     * 早先的实现是无条件整条覆写：用户在设置页里开着编辑器，期间提炼把同一标题的
     * 正文合并了，一点保存就会把合并结果写回旧内容。
     */
    fun update(item: MemoryItem, expectedUpdatedAt: Long = item.updatedAt): MemoryUpdate =
        synchronized(lock) {
            val entry = currentState.entries.firstOrNull { it.id == item.id }
                ?: return@synchronized MemoryUpdate.Missing
            if (entry.updatedAt > expectedUpdatedAt) {
                return@synchronized MemoryUpdate.Conflict(entry.toItem())
            }
            entry.title = item.title
            entry.content = item.content
            entry.projectBasePath = item.projectBasePath
            entry.keywords = item.keywords.toMutableList()
            entry.updatedAt = item.updatedAt
            MemoryUpdate.Saved(entry.toItem())
        }

    /** 按 id 删除，返回是否命中：页面手里的列表可能已经过期，用返回值判断是否需要重读。 */
    fun remove(id: String): Boolean = synchronized(lock) {
        currentState.entries.removeAll { it.id == id }
    }

    fun clearAll() {
        synchronized(lock) { currentState.entries.clear() }
    }

    // -----------------------------------------------------------------------
    // 锁内辅助：调用方必须已持有 lock
    // -----------------------------------------------------------------------

    private fun snapshot(): List<MemoryItem> =
        currentState.entries.map { it.toItem() }.sortedByDescending { it.updatedAt }

    private fun upsertLocked(item: MemoryItem): MemoryItem {
        val entries = currentState.entries
        val key = titleKey(item.title)
        val hit = entries.firstOrNull {
            it.projectBasePath == item.projectBasePath && titleKey(it.title) == key
        }
        if (hit == null) {
            entries += item.toEntry()
            return item
        }
        hit.content = mergeContent(hit.content, item.content)
        hit.keywords = (hit.keywords + item.keywords).distinct().take(MAX_KEYWORDS).toMutableList()
        hit.updatedAt = item.updatedAt
        return hit.toItem()
    }

    /** 持久化的记忆条目：字段全部可变，供 XML 序列化器直接读写。 */
    class Entry {
        var id: String = ""
        var title: String = ""
        var content: String = ""
        var projectBasePath: String = ""
        var keywords: MutableList<String> = mutableListOf()
        var updatedAt: Long = 0L
    }

    class State {
        var enabled: Boolean = true
        var autoExtract: Boolean = true
        var entries: MutableList<Entry> = mutableListOf()
    }

    companion object {
        fun getInstance(): MemorySettings =
            ApplicationManager.getApplication().getService(MemorySettings::class.java)

        /** 新记忆的稳定标识：跨重启保持同一条，编辑时才能原地替换。 */
        fun newId(): String = UUID.randomUUID().toString()

        /** 标题归一化：大小写、空白与标点都不参与判重，避免「前缀缓存」与「前缀缓存。」算两条。 */
        fun normalizeTitle(title: String): String =
            title.lowercase().replace(NON_WORD, "")

        private val NON_WORD = Regex("[\\s\\p{Punct}，。、；：！？（）【】「」《》“”‘’]+")
    }
}

/**
 * 正文合并：同一标题视为「同一件事的当前状态」，只留最新 [MAX_CLAUSES] 条子句。
 *
 * 早先的实现是「旧；新」直接拼接再截断，溢出时被裁掉的正是新内容，
 * 而且不同轮次给出的矛盾结论会一直累积（「使用 Java 17；使用 Java 21」）。
 * 现在按子句去重后取末尾，新结论天然排在后面，既不会膨胀也不会被截断掉。
 */
private fun mergeContent(old: String, new: String): String {
    val a = old.trim()
    val b = new.trim()
    return when {
        b.isEmpty() -> a
        a.isEmpty() -> b.take(MAX_CONTENT_CHARS)
        a.contains(b) -> a
        b.contains(a) -> b.take(MAX_CONTENT_CHARS)
        else -> (a.split(CLAUSE_SEPARATOR) + b.split(CLAUSE_SEPARATOR))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .takeLast(MAX_CLAUSES)
            .joinToString("；")
            .take(MAX_CONTENT_CHARS)
    }
}

private val CLAUSE_SEPARATOR = Regex("[；;]")

/**
 * 判重用的标题键：归一化后为空的（纯标点标题）退回原文比对，
 * 否则所有这类条目的 key 都是空串，会互相合并成一条。
 */
private fun titleKey(title: String): String = MemorySettings.normalizeTitle(title).ifEmpty { title.trim() }

private fun MemoryItem.toEntry(): MemorySettings.Entry = MemorySettings.Entry().apply {
    id = this@toEntry.id
    title = this@toEntry.title
    content = this@toEntry.content
    projectBasePath = this@toEntry.projectBasePath
    keywords = this@toEntry.keywords.toMutableList()
    updatedAt = this@toEntry.updatedAt
}

private fun MemorySettings.Entry.toItem(): MemoryItem =
    MemoryItem(
        id = id,
        title = title,
        content = content,
        keywords = keywords.toList(),
        projectBasePath = projectBasePath,
        updatedAt = updatedAt,
    )

/** `getState` 用的深拷贝：字段逐个复制，避免把活对象交给序列化线程。 */
private fun MemorySettings.State.copyOf(): MemorySettings.State = MemorySettings.State().also { copy ->
    copy.enabled = enabled
    copy.autoExtract = autoExtract
    copy.entries = entries.map { it.copyOf() }.toMutableList()
}

private fun MemorySettings.Entry.copyOf(): MemorySettings.Entry = MemorySettings.Entry().apply {
    id = this@copyOf.id
    title = this@copyOf.title
    content = this@copyOf.content
    projectBasePath = this@copyOf.projectBasePath
    keywords = this@copyOf.keywords.toMutableList()
    updatedAt = this@copyOf.updatedAt
}
