package com.nlhaiuy.asplayer

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.media3.common.Player
import com.nlhaiuy.asplayer.core.DspSettings
import com.nlhaiuy.asplayer.core.Track
import com.nlhaiuy.asplayer.data.AppContainer
import com.nlhaiuy.asplayer.data.FloatingConfig
import com.nlhaiuy.asplayer.data.PlaybackRepository
import com.nlhaiuy.asplayer.data.SettingsRepository
import com.nlhaiuy.asplayer.playback.SleepMode
import com.nlhaiuy.asplayer.update.UpdateManager
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** 正在播放的曲目状态（位置是事件锚点，界面帧时钟推算，不轮询）。 */
data class PlayerState(
    val track: Track? = null,
    val playing: Boolean = false,
    /** 锚点位置：播放器事件到达时的位置，界面按帧时钟从锚点推算（见 PlaybackClock）。 */
    val positionMs: Long = 0,
    /** 锚点对应的单调时钟（elapsedRealtime）。 */
    val anchorElapsedMs: Long = 0,
    /** 锚点时是否真在播（缓冲/暂停不推算）。 */
    val anchorPlaying: Boolean = false,
    val durationMs: Long = 0,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val shuffle: Boolean = false,
    /** Media3 STATE_BUFFERING：播放键显示波浪转圈（Sona isBuffering）。 */
    val buffering: Boolean = false,
    /** Media3 STATE_ENDED：播放键显示重播图标（Sona hasEnded）。 */
    val ended: Boolean = false,
    val speed: Float = 1f,
    val queueIndex: Int = 0,
    /** 章节裁剪起点：歌词同步位置 = positionMs + clipStartMs。 */
    val clipStartMs: Long = 0,
)

/**
 * 播放 ViewModel（官方 UDF）：只保留播放门面——UiState（[PlaybackUiState]）经
 * StateFlow 暴露，传输控制/队列/字幕事件从这里进入，状态与队列恢复在
 * [PlaybackRepository]。在线浏览与本地库分别在 OnlineViewModel/LibraryViewModel。
 */
class PlaybackViewModel(
    private val playbackRepo: PlaybackRepository,
    private val settingsRepo: SettingsRepository,
) : ViewModel() {

    val uiState: StateFlow<PlaybackUiState> = playbackRepo.uiState

    /**
     * 根部（MainActivity/AppRoot）只需要的切片（审计 18）：整份 UiState 的
     * 任一字段变化（字幕、队列、位置锚点）不再让根部整树重组，
     * 只有曲目/恢复/视频/消息变化才发射。页面内部仍订整份 uiState。
     */
    data class RootSlice(
        val track: Track?,
        val resolved: Boolean,
        val restoreSettled: Boolean,
        val hasVideo: Boolean,
    )

    val rootSlice: StateFlow<RootSlice> = uiState
        .map { RootSlice(it.playerState.track, it.resolved, it.restoreSettled, it.hasVideo) }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope, SharingStarted.Eagerly,
            uiState.value.let { RootSlice(it.playerState.track, it.resolved, it.restoreSettled, it.hasVideo) },
        )

    val updates: UpdateManager get() = playbackRepo.updates

    /** 本地字幕包（设置页）：状态、导入、删除。 */
    val subpackState get() = playbackRepo.subpackState
    fun importSubpacks(files: List<java.io.File>) = playbackRepo.importSubpacks(files)
    fun deleteSubpack(id: Long) = playbackRepo.deleteSubpack(id)
    fun deleteAllSubpacks() = playbackRepo.deleteAllSubpacks()
    fun subpackSources(code: String) = playbackRepo.subpackSources(code)

    /** 在线字幕源（设置页/详情）：状态、开关、刷新、清缓存、预下载。 */
    val onlineSubState get() = playbackRepo.onlineSubState
    fun setOnlineSubtitlesEnabled(enabled: Boolean) = playbackRepo.setOnlineSubtitlesEnabled(enabled)
    fun refreshOnlineSubs() = playbackRepo.refreshOnlineSubs()
    fun clearOnlineSubCache() = playbackRepo.clearOnlineSubCache()
    fun ensureOnlineSubsFresh() = playbackRepo.ensureOnlineSubsFresh()
    fun prefetchOnlineSub(code: String, siteHasSubtitle: Boolean) =
        playbackRepo.prefetchOnlineSub(code, siteHasSubtitle)


    // ---- 播放事件 ----

    fun play(list: List<Track>, index: Int) = playbackRepo.play(list, index)

    fun shufflePlay(list: List<Track>) = playbackRepo.shufflePlay(list)

    fun resumeWork(item: WorkItem) = playbackRepo.resumeWork(item)

    fun playNext(track: Track) = playbackRepo.playNext(track)

    fun addToQueue(track: Track) = playbackRepo.addToQueue(track)

    fun playQueueItem(index: Int) = playbackRepo.playQueueItem(index)

    fun moveQueueItem(fromIndex: Int, toIndex: Int) = playbackRepo.moveQueueItem(fromIndex, toIndex)

    fun removeQueueItem(index: Int) = playbackRepo.removeQueueItem(index)

    fun trackByUri(uri: String): Track? = playbackRepo.trackByUri(uri)

    fun stopAndClearQueue() = playbackRepo.stopAndClearQueue()

    fun toggle() = playbackRepo.toggle()

    fun seekTo(ms: Long) = playbackRepo.seekTo(ms)

    fun skip(seconds: Int) = playbackRepo.skip(seconds)

    fun next() = playbackRepo.next()

    fun previous() = playbackRepo.previous()

    fun cycleRepeat() = playbackRepo.cycleRepeat()

    fun toggleShuffle() = playbackRepo.toggleShuffle()

    fun setSpeed(speed: Float) = playbackRepo.setSpeed(speed)

    fun setSleepMinutes(minutes: Int) = playbackRepo.setSleepMinutes(minutes)

    fun setSleep(mode: SleepMode) = playbackRepo.setSleep(mode)

    fun cycleAbLoop() = playbackRepo.cycleAbLoop()

    // ---- 字幕事件 ----

    fun loadOnlineSubtitles() = playbackRepo.loadOnlineSubtitles()

    fun loadSubtitleChoices() = playbackRepo.loadSubtitleChoices()

    fun useOnlineSubSource(choice: com.nlhaiuy.asplayer.core.SubpackChoice) =
        playbackRepo.useOnlineSubSource(choice)

    fun useOnlineSubtitle(name: String, url: String) = playbackRepo.useOnlineSubtitle(name, url)

    fun loadManualSubtitle(uri: Uri) = playbackRepo.loadManualSubtitle(uri)

    fun useSubpackSubtitle(choice: com.nlhaiuy.asplayer.core.SubpackChoice) =
        playbackRepo.useSubpackSubtitle(choice)

    fun adjustLyricOffset(deltaMs: Long) = playbackRepo.adjustLyricOffset(deltaMs)

    // ---- 播放相关设置 ----

    fun updateDsp(change: (DspSettings) -> DspSettings) = settingsRepo.updateDsp(change)

    fun updateFloating(change: (FloatingConfig) -> FloatingConfig) = settingsRepo.updateFloating(change)

    // ---- 前后台 ----

    fun onForeground() = playbackRepo.onForeground()

    fun onBackground() = playbackRepo.onBackground()

    companion object {
        /** 手动 DI 的 ViewModel factory（官方推荐的轻量方案）。 */
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { PlaybackViewModel(container.playback, container.settings) }
        }
    }
}
