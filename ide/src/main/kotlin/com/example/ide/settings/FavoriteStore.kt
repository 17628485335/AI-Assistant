package com.example.ide.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import java.util.UUID

/**
 * 一条收藏：整段回答的 Markdown 原文加上自己的 id。
 *
 * 字段全部可变 + 无参构造：XML 反序列化交给平台的 bean 序列化器，
 * 它只认 setter / 无参构造，不会调带参构造。
 */
class FavoriteItem {
    var id: String = ""
    var text: String = ""
    var createdAt: Long = 0L
}

/**
 * 收藏夹：用户从最终回答底部加星标收进来的原文，跨会话、跨工程共用。
 *
 * 与设置分开存（见 [GeneralSettings]、[LlmSettings]）：收藏是内容而不是偏好，
 * 换模型、改提示词都不该把它清掉；体积也比一页配置大一个量级。
 *
 * **并发约定**：与 [MemorySettings] 相同——点星标在 EDT，读盘/存盘在平台线程。
 * 所有对 [currentState] 的读写都在 [lock] 内完成，[getState] 交给平台的是快照：
 * 否则存盘线程遍历 `items` 时会撞上 EDT 上的 `add(0, …)` / `removeAll { … }`，
 * 轻则本次存盘抛 ConcurrentModificationException（自上次存盘起的收藏全丢），
 * 重则写出一份内容不一致的配置。
 */
@Service(Service.Level.APP)
@State(name = "Praxis.Favorites", storages = [Storage("praxis-favorites.xml")])
class FavoriteStore : PersistentStateComponent<FavoriteStore.State> {

    private var currentState = State()

    /** [currentState] 的读写保护：点星标在 EDT，存盘/读盘走平台线程。 */
    private val lock = Any()

    /**
     * 收藏列表，供 Compose 直接订阅。
     *
     * [PersistentStateComponent] 不是 Compose 状态：只改 [currentState] 的话，
     * 已经建好的对话面板不会重组，点了星标界面不会亮。每次改动都同步一份镜像。
     */
    var favorites by mutableStateOf<List<FavoriteItem>>(emptyList())
        private set

    /**
     * 交给平台序列化的是快照：存盘线程遍历列表的同时，用户可能正在点星标。
     *
     * 项对象是浅拷贝：它的字段创建后不再变，拷一份列表就足以让序列化不被结构性修改打断。
     */
    override fun getState(): State = synchronized(lock) {
        State().apply { items = currentState.items.toMutableList() }
    }

    override fun loadState(state: State) {
        synchronized(lock) {
            // 手改过 XML（或将来新增字段）时 id 可能缺失：空 id 在 LazyColumn 里就是重复 key，
            // 两条空 id 会让整个浮层抛 IllegalArgumentException，这里统一补齐。
            state.items.forEach { if (it.id.isBlank()) it.id = UUID.randomUUID().toString() }
            currentState = state
            publish()
        }
    }

    /**
     * 这段原文是否已收藏。
     *
     * 读的是 Compose 镜像而不是 [currentState]：星标的亮灭要随列表一起重组。
     */
    fun isFavorite(text: String): Boolean {
        val snippet = text.trim()
        if (snippet.isEmpty()) return false
        return favorites.any { it.text.trim() == snippet }
    }

    /**
     * 加星标 / 取消星标：同一个文本只留一条，再点一次就是取消。
     *
     * @return 操作之后是否处于收藏状态（true = 新收藏）。
     */
    fun toggle(text: String): Boolean {
        val snippet = text.trim()
        if (snippet.isEmpty()) return false
        synchronized(lock) {
            val existing = currentState.items.firstOrNull { it.text.trim() == snippet }
            if (existing != null) {
                currentState.items.remove(existing)
                publish()
                return false
            }
            // 新的排在最前：最近收藏的通常最想再用一次。
            currentState.items.add(
                0,
                FavoriteItem().apply {
                    id = UUID.randomUUID().toString()
                    this.text = snippet
                    createdAt = System.currentTimeMillis()
                },
            )
            // 超出上限时淘汰最旧的：收藏是「可能还要用」的东西，不是归档。
            while (currentState.items.size > MAX_ITEMS) {
                currentState.items.removeAt(currentState.items.lastIndex)
            }
            publish()
            return true
        }
    }

    /** 按 id 移除，供收藏列表里的删除按钮使用。 */
    fun remove(id: String) {
        synchronized(lock) {
            if (currentState.items.removeAll { it.id == id }) publish()
        }
    }

    /** 把配置里的列表复制成 Compose 镜像；调用方已持有 [lock]。 */
    private fun publish() {
        favorites = currentState.items.toList()
    }

    class State {
        var items: MutableList<FavoriteItem> = ArrayList()
    }

    companion object {
        /** 上限按「够用」定：再多也只是翻不到的历史，反让弹层难找。 */
        const val MAX_ITEMS = 200

        fun getInstance(): FavoriteStore =
            ApplicationManager.getApplication().getService(FavoriteStore::class.java)
    }
}
