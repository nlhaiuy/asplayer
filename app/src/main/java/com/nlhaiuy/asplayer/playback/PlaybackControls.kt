package com.nlhaiuy.asplayer.playback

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
}
