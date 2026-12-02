package com.example.ide.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 收藏夹的语义：一段文本只存一条、再点一次取消、最新的排最前、超出上限淘汰最旧的。
 *
 * 直接 new 一个实例来测：这里全是纯列表操作，只有 [FavoriteStore.getInstance] 才碰平台服务，
 * 不需要 Application/Project 就能跑。
 */
class FavoriteStoreTest {

    @Test
    fun `toggle stars and unstars the same text`() {
        val store = FavoriteStore()

        assertTrue(store.toggle("第一段回答"), "第一次点星标应该是「收藏」")
        assertTrue(store.isFavorite("第一段回答"))

        assertFalse(store.toggle("第一段回答"), "再点一次应该是「取消」")
        assertFalse(store.isFavorite("第一段回答"))
        assertTrue(store.favorites.isEmpty())
    }

    @Test
    fun `whitespace differences do not create a second entry`() {
        val store = FavoriteStore()

        store.toggle("一段回答")

        // 选中时多带一个换行、或者从别处复制过来首尾有空格，都算同一条。
        assertTrue(store.isFavorite("\n  一段回答 \n"))
        store.toggle("  一段回答  ")
        assertTrue(store.favorites.isEmpty(), "同一段文本反复点星标必须是收藏/取消交替，而不是堆积重复项")
    }

    @Test
    fun `newest favorite comes first`() {
        val store = FavoriteStore()

        store.toggle("先收藏的")
        store.toggle("后收藏的")

        assertEquals(listOf("后收藏的", "先收藏的"), store.favorites.map { it.text })
    }

    @Test
    fun `remove drops the entry by id`() {
        val store = FavoriteStore()
        store.toggle("留下")
        store.toggle("删掉")

        val target = store.favorites.first { it.text == "删掉" }
        store.remove(target.id)

        assertEquals(listOf("留下"), store.favorites.map { it.text })
        assertFalse(store.isFavorite("删掉"))
    }

    @Test
    fun `oldest entries are dropped beyond the cap`() {
        val store = FavoriteStore()

        repeat(FavoriteStore.MAX_ITEMS + 5) { index -> store.toggle("第 $index 段") }

        assertEquals(FavoriteStore.MAX_ITEMS, store.favorites.size)
        // 最新的在最前，最早的几条已经被淘汰。
        assertEquals("第 ${FavoriteStore.MAX_ITEMS + 4} 段", store.favorites.first().text)
        assertFalse(store.isFavorite("第 0 段"))
    }

    @Test
    fun `loading a saved state publishes it to the compose mirror`() {
        val store = FavoriteStore()
        val saved = FavoriteStore.State().apply {
            items.add(FavoriteItem().apply { id = "a"; text = "上次收藏的"; createdAt = 1L })
        }

        store.loadState(saved)

        assertEquals(listOf("上次收藏的"), store.favorites.map { it.text })
        assertTrue(store.isFavorite("上次收藏的"))
    }

    @Test
    fun `loading entries without id assigns unique ones`() {
        val store = FavoriteStore()
        // 手改配置或将来增减字段，都可能读出没有 id 的条目。
        val saved = FavoriteStore.State().apply {
            items.add(FavoriteItem().apply { text = "第一条"; createdAt = 1L })
            items.add(FavoriteItem().apply { text = "第二条"; createdAt = 2L })
        }

        store.loadState(saved)

        val ids = store.favorites.map { it.id }
        assertTrue(ids.all { it.isNotBlank() }, "空 id 会在收藏列表里变成重复 key，整个浮层渲不出来")
        assertEquals(ids.size, ids.distinct().size)
    }
}
