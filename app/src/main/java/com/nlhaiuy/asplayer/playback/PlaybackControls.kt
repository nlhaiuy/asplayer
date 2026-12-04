package com.nlhaiuy.asplayer.playback

import com.nlhaiuy.asplayer.data.FloatingConfig
import com.nlhaiuy.asplayer.data.Store
import kotlinx.coroutines.flow.MutableStateFlow

sealed interface SleepMode {
    data object Off : SleepMode
    data class After(val deadlineElapsedMs: Long) : SleepMode
    data object EndOfTrack : SleepMode
}

data class AbLoop(val startMs: Long? = null, val endMs: Long? = null)

/** 界面与播放服务处于同一进程，用共享状态传递定时关闭和 A-B 循环。 */
object PlaybackControls {
    val sleep = MutableStateFlow<SleepMode>(SleepMode.Off)
    val abLoop = MutableStateFlow(AbLoop())
    val floating = MutableStateFlow(FloatingConfig())

    /** 悬浮窗和应用界面都能修改设置，统一从这里写入。 */
    fun updateFloating(store: Store, change: (FloatingConfig) -> FloatingConfig) {
        val value = change(floating.value)
        floating.value = value
        store.floating = value
    }
}
