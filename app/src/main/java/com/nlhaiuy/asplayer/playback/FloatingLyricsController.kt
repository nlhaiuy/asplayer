package com.nlhaiuy.asplayer.playback

import android.content.Context
import android.provider.Settings
import android.widget.Toast
import androidx.media3.common.Player
import com.nlhaiuy.asplayer.core.Cue
import com.nlhaiuy.asplayer.core.Subtitles
import com.nlhaiuy.asplayer.data.LibraryRepository
import com.nlhaiuy.asplayer.data.Scanner
import com.nlhaiuy.asplayer.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 决定悬浮歌词何时显示、显示什么。仅在主线程调用。 */
class FloatingLyricsController(
    private val context: Context,
    private val store: Store,
    private val library: LibraryRepository,
    private val scanner: Scanner,
    private val currentPlayer: () -> Player,
    private val scope: CoroutineScope,
) {
    private val window = FloatingLyricsWindow(context, object : FloatingLyricsWindow.Actions {
        override fun previous() = currentPlayer().seekToPrevious()
        override fun pause() = currentPlayer().pause()
        override fun next() {
            currentPlayer().seekToNextMediaItem()
        }

        override fun resize(delta: Int) = PlaybackBus.updateFloating(store) {
            it.copy(textSize = (it.textSize + delta).coerceIn(12, 32))
        }

        override fun color(index: Int) = PlaybackBus.updateFloating(store) { it.copy(color = index) }
        override fun moved(y: Int) = PlaybackBus.updateFloating(store) { it.copy(y = y) }

        override fun lock() {
            PlaybackBus.updateFloating(store) { it.copy(locked = true) }
            Toast.makeText(context, "歌词已锁定，可在应用的设置页解锁", Toast.LENGTH_LONG).show()
        }

        override fun close() = PlaybackBus.updateFloating(store) { it.copy(enabled = false) }
    })

    private var loadedKey: String? = null
    private var cues: List<Cue> = emptyList()
    private var loading: Job? = null

    fun refresh() {
        val config = PlaybackBus.floating.value
        val player = currentPlayer()
        val item = player.currentMediaItem
        // 暂停、播完、出错、被来电等打断时一律隐藏；曲目间缓冲时保持显示
        val active = player.playWhenReady &&
            player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
            (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
        if (!config.enabled || !active || item == null || !Settings.canDrawOverlays(context)) {
            window.hide()
            return
        }
        load(item.mediaId)
        val track = library.find(item.mediaId)
        val position = player.currentPosition + (track?.clipStartMs?.coerceAtLeast(0) ?: 0) +
            store.lyricOffset(track?.uri ?: item.mediaId)
        val line = Subtitles.floatingLine(cues, position)
        if (line == null) window.hide() else window.show(config, line)
    }

    private fun load(id: String) {
        val track = library.find(id)
        val source = store.manualSubtitle(track?.uri ?: id)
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
        }
    }

    fun release() {
        window.hide()
    }
}
