package com.example.ide.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import kotlin.math.round

/**
 * 通用设置：与具体模型、提示词无关的界面偏好。
 *
 * 单独存一份配置而不是塞进 [LlmSettings]：换模型、改提示词都不该把界面偏好一起换掉，
 * 两者也不共享同一次「应用」。
 */
@Service(Service.Level.APP)
@State(name = "CodeAssistant.GeneralSettings", storages = [Storage("code-assistant-general.xml")])
class GeneralSettings : PersistentStateComponent<GeneralSettings.State> {

    private var currentState: State = State()

    /**
     * 对话页面字号系数，供 Compose 直接订阅。
     *
     * [PersistentStateComponent] 不是 Compose 状态：只更新 [currentState] 的话，
     * 已经建好的对话面板不会重组，用户调完字号要重启才看得到。
     * 这里留一份同源镜像，[updateChatFontScale] 两处一起写。
     */
    var chatFontScale by mutableStateOf(DEFAULT_CHAT_FONT_SCALE)
        private set

    override fun getState(): State = currentState

    override fun loadState(state: State) {
        currentState = state
        // 手改过 XML 或旧版本写入越界值时收敛到可用区间，否则字号会小到看不清或大到撑破布局。
        currentState.chatFontScale = normalizeChatFontScale(currentState.chatFontScale)
        chatFontScale = currentState.chatFontScale
    }

    /** 设置页调字号时调用：先落配置，再通知已打开的对话面板重组。 */
    fun updateChatFontScale(value: Float) {
        val normalized = normalizeChatFontScale(value)
        currentState.chatFontScale = normalized
        chatFontScale = normalized
    }

    class State {
        /**
         * 对话页面整体字号系数，1.0 为默认值。
         *
         * 只作用于 sp（文字与行高）：dp 尺寸（间距、卡片宽度、图标大小）保持不变，
         * 所以放大字号不会把布局一起撑变形。
         */
        var chatFontScale: Float = DEFAULT_CHAT_FONT_SCALE
    }

    companion object {
        /** 下限压到 0.8：再小中文笔画就糊在一起了。 */
        const val MIN_CHAT_FONT_SCALE = 0.8f

        /** 上限 1.4：对话面板最窄只有几百像素，再大一行放不下几个字。 */
        const val MAX_CHAT_FONT_SCALE = 1.4f

        const val CHAT_FONT_SCALE_STEP = 0.05f

        const val DEFAULT_CHAT_FONT_SCALE = 1.0f

        /**
         * 收敛到可用区间并抹掉浮点误差。
         *
         * 连点加减是在上一个值上累加的，不取整会攒出 1.0500001 这种数，
         * 界面上显示成 105% 但存下来的值与 105% 不相等，`isModified` 就会一直为真。
         */
        fun normalizeChatFontScale(value: Float): Float {
            val clamped = if (value.isNaN()) DEFAULT_CHAT_FONT_SCALE else value.coerceIn(MIN_CHAT_FONT_SCALE, MAX_CHAT_FONT_SCALE)
            return round(clamped * 100f) / 100f
        }

        fun getInstance(): GeneralSettings =
            ApplicationManager.getApplication().getService(GeneralSettings::class.java)
    }
}
