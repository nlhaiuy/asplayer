package com.nlhaiuy.asplayer.playback

import com.nlhaiuy.asplayer.core.Cue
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

/**
 * 界面与播放服务处于同一进程，用共享状态传递控制项。
 * sleep/abLoop/floating/dsp/audio 是纯内存 MutableStateFlow、只随用户
 * 操作或切歌低频变化，界面用 collectAsState 收集（审计 24 试点）；
 * 播放/在线/资料库 UiState 与 rootSlice 会在后台持续发射（播放、同步、
 * 扫描），仍用 collectAsStateWithLifecycle 在后台停收集，不换。
 */
object PlaybackBus {
    val sleep = MutableStateFlow<SleepMode>(SleepMode.Off)
    val abLoop = MutableStateFlow(AbLoop())
    val floating = MutableStateFlow(FloatingConfig())
    val dsp = MutableStateFlow(DspSettings())
    val hiRes = MutableStateFlow(true)
    val audio = MutableStateFlow(AudioPath())

    /**
     * 当前曲目实际套用的字幕 cues（单源）：由 PlaybackController 套用字幕时
     * 发布，手动/站内/在线人工/本地包/在线 AI 五种来源都经同一套用路径。
     * 悬浮歌词读这一份，不再自己只查手动与站内来源（在线/本地包字幕
     * 悬浮不显示即因此）。[trackUri] 与当前曲目对不上时悬浮侧走自加载兜底
     * （界面进程未建控制器、服务单独恢复播放时）。
     */
    data class SubtitleCues(val trackUri: String? = null, val cues: List<Cue> = emptyList())

    val subtitleCues = MutableStateFlow(SubtitleCues())

    /**
     * ASMRONE 收藏状态（我标记的系统列表）按作品 id 的共享记录：
     * 详情页加入列表、通知控件点收藏都写这里，两边订阅同一份状态，
     * 不再各存一份缓存互不同步。账号切换时由播放服务清空。
     *
     * 每条记录带账号空间与序号（审计 11）：云端改动属于哪个空间就写回
     * 哪个空间的成员真源，途中换账号不串；序号让订阅方区分
     * 「同一状态重放」与「又切了一次」，不重复落盘。
     */
    data class AsmrFavorite(val favorite: Boolean, val scope: String, val seq: Long)

    val asmrFavorite = MutableStateFlow<Map<Long, AsmrFavorite>>(emptyMap())
    private var asmrFavoriteSeq = 0L

    @Synchronized
    fun noteAsmrFavorite(workId: Long, favorite: Boolean, scope: String) {
        val old = asmrFavorite.value[workId]
        if (old?.favorite == favorite && old.scope == scope) return
        asmrFavorite.update {
            it + (workId to AsmrFavorite(favorite, scope, ++asmrFavoriteSeq))
        }
    }

    /** 悬浮窗和应用界面都能修改设置，统一从这里写入。 */
    fun updateFloating(store: Store, change: (FloatingConfig) -> FloatingConfig) {
        val value = change(floating.value)
        floating.value = value
        store.floating = value
    }
}
