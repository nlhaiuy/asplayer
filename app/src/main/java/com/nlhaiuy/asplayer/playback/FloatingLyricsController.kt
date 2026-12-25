package com.nlhaiuy.asplayer.playback

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.media3.common.Player
import com.nlhaiuy.asplayer.core.Cue
import com.nlhaiuy.asplayer.core.PlaybackClock
import com.nlhaiuy.asplayer.core.Subtitles
import com.nlhaiuy.asplayer.data.LibraryRepository
import com.nlhaiuy.asplayer.data.Scanner
import com.nlhaiuy.asplayer.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.nlhaiuy.asplayer.R

/** 决定悬浮歌词何时显示、显示什么。仅在主线程调用。 */
class FloatingLyricsController(
    private val context: Context,
    private val store: Store,
    private val library: LibraryRepository,
    private val scanner: Scanner,
    private val currentPlayer: () -> Player,
    private val scope: CoroutineScope,
    /** 悬浮配置更新走 SettingsRepository 单源（审计 16），不在这里直写 Store。 */
    private val updateFloating: ((com.nlhaiuy.asplayer.data.FloatingConfig) -> com.nlhaiuy.asplayer.data.FloatingConfig) -> Unit,
) {
    private val window = FloatingLyricsWindow(context, object : FloatingLyricsWindow.Actions {
        override fun previous() = currentPlayer().seekToPrevious()
        override fun pause() = currentPlayer().pause()
        override fun next() {
            currentPlayer().seekToNextMediaItem()
        }

        override fun resize(delta: Int) = updateFloating {
            it.copy(textSize = (it.textSize + delta).coerceIn(12, 32))
        }

        override fun color(index: Int) = updateFloating { it.copy(color = index) }
        override fun moved(y: Int) = updateFloating { it.copy(y = y) }

        override fun lock() {
            updateFloating { it.copy(locked = true) }
            Toast.makeText(context, context.getString(R.string.floating_lyrics_controller_lock_1), Toast.LENGTH_LONG).show()
        }

        override fun close() = updateFloating { it.copy(enabled = false) }
    })

    private var loadedKey: String? = null
    private var cues: List<Cue> = emptyList()
    private var loading: Job? = null

    // 按下一句边界定时唤醒（事件+边界调度，不轮询）：播放器事件经服务 onEvents
    // 调 refresh，句与句之间靠这里排的下一次唤醒；暂停/拖动/倍速/切歌都会经事件重排。
    private val handler = Handler(Looper.getMainLooper())
    private val wake = Runnable { refresh() }

    private fun scheduleNext(positionMs: Long, speed: Float, activeCues: List<Cue>) {
        handler.removeCallbacks(wake)
        val delay = PlaybackClock.nextCueDelayMs(activeCues.map { it.startMs }, positionMs, speed) ?: return
        // 边界后 30ms 再读位置，避开边界抖动读到上一句
        handler.postDelayed(wake, delay + 30)
    }

    fun refresh() {
        val config = PlaybackBus.floating.value
        val player = currentPlayer()
        val item = player.currentMediaItem
        // 暂停、播完、出错、被来电等打断时一律隐藏；曲目间缓冲时保持显示
        val active = player.playWhenReady &&
            player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
            (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
        if (!config.enabled || !active || item == null || !Settings.canDrawOverlays(context)) {
            handler.removeCallbacks(wake)
            window.hide()
            return
        }
        val track = library.find(item.mediaId)
        // 当前字幕单源：播放器已套用的 cues（含在线/本地包）经总线发布，
        // 与当前曲目对上就用它；对不上（界面未建控制器）才自加载手动/站内兜底
        val published = PlaybackBus.subtitleCues.value
        val activeCues = if (published.trackUri != null &&
            published.trackUri == (track?.uri ?: item.mediaId)
        ) {
            published.cues
        } else {
            load(item.mediaId)
            cues
        }
        val position = player.currentPosition + (track?.clipStartMs?.coerceAtLeast(0) ?: 0) +
            store.lyricOffset(track?.uri ?: item.mediaId)
        val line = Subtitles.floatingLine(activeCues, position)
        if (line == null) window.hide() else window.show(config, line)
        if (player.isPlaying) scheduleNext(position, player.playbackParameters.speed, activeCues)
        else handler.removeCallbacks(wake)
    }

    private fun load(id: String) {
        val track = library.find(id)
        val source = store.manualSubtitle(track?.uri ?: id)?.let { it.uri to it.name }
            ?: track?.subtitleUri?.let { it to (track.subtitleName ?: "subtitle.vtt") }
        val key = "$id|${source?.first}"
        if (key == loadedKey) return
        loadedKey = key
        loading?.cancel()
        cues = emptyList()
        if (source == null) return
        loading = scope.launch {
            cues = withContext(Dispatchers.IO) {
                scanner.readText(context, source.first)?.let { Subtitles.parse(source.second, it) }.orEmpty()
            }
            // 字幕刚载入：立刻按当前位置显示并排下一次唤醒，不等下一个播放器事件
            refresh()
        }
    }

    fun release() {
        handler.removeCallbacks(wake)
        window.hide()
    }
}
