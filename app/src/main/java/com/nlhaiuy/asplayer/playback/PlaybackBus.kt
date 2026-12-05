package com.nlhaiuy.asplayer.playback

import com.nlhaiuy.asplayer.core.DspSettings
import com.nlhaiuy.asplayer.data.FloatingConfig
import com.nlhaiuy.asplayer.data.Store
import kotlinx.coroutines.flow.MutableStateFlow

sealed interface SleepMode {
    data object Off : SleepMode
    data class After(val deadlineElapsedMs: Long, val durationMs: Long) : SleepMode
    data object EndOfTrack : SleepMode
}

data class AbLoop(val startMs: Long? = null, val endMs: Long? = null)

/** 播放链路的实际参数，供音频信息面板展示。 */
data class AudioPath(
    val mimeType: String? = null,
    val codecs: String? = null,
    val sampleRate: Int = 0,
    val channels: Int = 0,
    val bitrate: Int = 0,
    val decoder: String? = null,
    val outputEncoding: Int = 0,
    val outputSampleRate: Int = 0,
    val bufferBytes: Int = 0,
)

/** 界面与播放服务处于同一进程，用共享状态传递控制项。 */
object PlaybackBus {
    val sleep = MutableStateFlow<SleepMode>(SleepMode.Off)
    val abLoop = MutableStateFlow(AbLoop())
    val floating = MutableStateFlow(FloatingConfig())
    val dsp = MutableStateFlow(DspSettings())
    val hiRes = MutableStateFlow(true)
    val audio = MutableStateFlow(AudioPath())

    /** 悬浮窗和应用界面都能修改设置，统一从这里写入。 */
    fun updateFloating(store: Store, change: (FloatingConfig) -> FloatingConfig) {
        val value = change(floating.value)
        floating.value = value
        store.floating = value
    }
}
