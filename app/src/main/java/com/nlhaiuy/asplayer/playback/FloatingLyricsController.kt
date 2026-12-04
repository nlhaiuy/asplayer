package com.nlhaiuy.asplayer.playback

import android.content.Context
import android.provider.Settings
import android.widget.Toast
import androidx.media3.common.Player
import com.nlhaiuy.asplayer.data.Cue
import com.nlhaiuy.asplayer.data.Library
import com.nlhaiuy.asplayer.data.Store
import com.nlhaiuy.asplayer.data.Vtt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 决定悬浮歌词何时显示、显示什么。仅在主线程调用。 */
class FloatingLyricsController(
    private val context: Context,
    private val store: Store,
    private val player: Player,
    private val scope: CoroutineScope,
) {
    private val window = FloatingLyricsWindow(context, object : FloatingLyricsWindow.Actions {
        override fun previous() = player.seekToPrevious()
        override fun pause() = player.pause()
        override fun next() {
            player.seekToNextMediaItem()
        }

        override fun resize(delta: Int) = PlaybackControls.updateFloating(store) {
            it.copy(textSize = (it.textSize + delta).coerceIn(12, 32))
        }

        override fun color(index: Int) = PlaybackControls.updateFloating(store) { it.copy(color = index) }
        override fun moved(y: Int) = PlaybackControls.updateFloating(store) { it.copy(y = y) }

        override fun lock() {
            PlaybackControls.updateFloating(store) { it.copy(locked = true) }
            Toast.makeText(context, "歌词已锁定，可在应用的设置页解锁", Toast.LENGTH_LONG).show()
        }

        override fun close() = PlaybackControls.updateFloating(store) { it.copy(enabled = false) }
    })

    private var trackId: String? = null
    private var defaultSubtitle: String? = null
    private var loadedKey: String? = null
    private var cues: List<Cue> = emptyList()
    private var loading: Job? = null
    private var lookup: Job? = null

    fun refresh() {
        val config = PlaybackControls.floating.value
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
        val position = player.currentPosition + store.lyricOffset(item.mediaId)
        val title = item.mediaMetadata.title?.toString().orEmpty()
        val (line, next) = Vtt.floatingLines(cues, position, title)
        window.show(config, line, next)
    }

    private fun load(id: String) {
        if (id != trackId) {
            trackId = id
            defaultSubtitle = null
            loadedKey = null
            cues = emptyList()
            loading?.cancel()
            lookup?.cancel()
            lookup = scope.launch {
                defaultSubtitle = withContext(Dispatchers.IO) {
                    store.tracks.firstOrNull { it.uri == id }?.subtitleUri
                }
            }
        }
        val subtitle = store.manualSubtitle(id) ?: defaultSubtitle ?: return
        val key = "$id|$subtitle"
        if (key == loadedKey) return
        loadedKey = key
        loading?.cancel()
        loading = scope.launch {
            cues = withContext(Dispatchers.IO) { Library.readSubtitle(context, subtitle) }
        }
    }

    fun release() {
        window.hide()
    }
}
