package com.example.ide.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * 对话字号系数的取值收敛。
 *
 * 回归的是「连点几次加减之后百分比显示 105% 但存的是 1.0500001」这类问题：
 * 界面上看不出差别，但设置页会一直认为有未保存改动。
 */
class GeneralSettingsTest {

    @Test
    fun `scale is clamped into the usable range`() {
        assertEquals(GeneralSettings.MIN_CHAT_FONT_SCALE, GeneralSettings.normalizeChatFontScale(0.1f))
        assertEquals(GeneralSettings.MAX_CHAT_FONT_SCALE, GeneralSettings.normalizeChatFontScale(9f))
    }

    @Test
    fun `accumulated float error is rounded away`() {
        // 0.05 在二进制里是无限循环小数，累加几次就会带上尾差。
        assertEquals(1.05f, GeneralSettings.normalizeChatFontScale(1.0500001f))
        assertEquals(1.15f, GeneralSettings.normalizeChatFontScale(1.1499999f))
    }

    @Test
    fun `not a number falls back to the default`() {
        // XML 被手改成非法值时不能让字号变成 NaN，否则整页文字都量不出来。
        assertEquals(GeneralSettings.DEFAULT_CHAT_FONT_SCALE, GeneralSettings.normalizeChatFontScale(Float.NaN))
    }
}
