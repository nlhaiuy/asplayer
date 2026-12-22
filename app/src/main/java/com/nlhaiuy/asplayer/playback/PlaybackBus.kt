package com.nlhaiuy.asplayer.playback

import com.nlhaiuy.asplayer.core.DspSettings
import com.nlhaiuy.asplayer.data.FloatingConfig
import com.nlhaiuy.asplayer.data.Store
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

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

    /**
     * ASMRONE 收藏状态（我标记的系统列表）按作品 id 的共享记录：
     * 详情页加入列表、通知控件点收藏都写这里，两边订阅同一份状态，
     * 不再各存一份缓存互不同步。账号切换时由播放服务清空。
     */
    val asmrFavorite = MutableStateFlow<Map<Long, Boolean>>(emptyMap())

    fun noteAsmrFavorite(workId: Long, favorite: Boolean) {
        asmrFavorite.update { if (it[workId] == favorite) it else it + (workId to favorite) }
    }

    /** 悬浮窗和应用界面都能修改设置，统一从这里写入。 */
    fun updateFloating(store: Store, change: (FloatingConfig) -> FloatingConfig) {
        val value = change(floating.value)
        floating.value = value
        store.floating = value
    }
}
