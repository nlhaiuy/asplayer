package com.nlhaiuy.asplayer.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.nlhaiuy.asplayer.MainActivity
import com.nlhaiuy.asplayer.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val FADE_MS = 30_000L

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var store: Store
    private var lyrics: FloatingLyricsController? = null

    override fun onCreate() {
        super.onCreate()
        store = Store(this)
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.setPlaybackSpeed(store.speed)
        PlaybackControls.floating.value = store.floating
        lyrics = FloatingLyricsController(this, store, player, scope)

        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                lyrics?.refresh()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                PlaybackControls.abLoop.value = AbLoop()
                mediaItem?.let { store.lastTrack = it.mediaId }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                    PlaybackControls.sleep.value = SleepMode.Off
                }
                if (!playWhenReady) savePosition(player)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    player.currentMediaItem?.let { store.savePosition(it.mediaId, 0L) }
                    PlaybackControls.sleep.value = SleepMode.Off
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                // 自然播完的曲目下次从头开始
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                    oldPosition.mediaItem?.let { store.savePosition(it.mediaId, 0L) }
                }
            }
        })

        val activity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(activity)
            .setCallback(object : MediaSession.Callback {
                // 跨进程传递时 URI 会被剥离，这里用 mediaId 还原
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>,
                ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(
                    mediaItems.map { it.buildUpon().setUri(it.mediaId).build() }.toMutableList()
                )
            })
            .build()

        scope.launch { monitor(player) }
    }

    /** 定时关闭（带淡出）、A-B 循环和进度保存都在服务内执行，熄屏后依然有效。 */
    private suspend fun monitor(player: ExoPlayer) {
        var ticks = 0
        while (scope.isActive) {
            val sleep = PlaybackControls.sleep.value
            player.pauseAtEndOfMediaItems = sleep == SleepMode.EndOfTrack
            if (sleep is SleepMode.After) {
                val left = sleep.deadlineElapsedMs - SystemClock.elapsedRealtime()
                if (left <= 0) {
                    player.pause()
                    player.volume = 1f
                    PlaybackControls.sleep.value = SleepMode.Off
                } else {
                    player.volume = (left.toFloat() / FADE_MS).coerceIn(0f, 1f)
                }
            } else {
                player.volume = 1f
            }

            val loop = PlaybackControls.abLoop.value
            val start = loop.startMs
            val end = loop.endMs
            if (start != null && end != null && player.currentPosition >= end) player.seekTo(start)

            lyrics?.refresh()

            if (++ticks % 25 == 0 && player.isPlaying) savePosition(player)
            delay(200)
        }
    }

    private fun savePosition(player: Player) {
        val item = player.currentMediaItem ?: return
        if (player.playbackState != Player.STATE_READY) return
        val position = player.currentPosition
        // 距结尾不足 10 秒视为已听完，下次从头开始
        val finished = player.duration != C.TIME_UNSET && player.duration - position < 10_000
        store.savePosition(item.mediaId, if (finished) 0L else position)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player ?: return stopSelf()
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        lyrics?.release()
        lyrics = null
        session?.run {
            savePosition(player)
            player.release()
            release()
        }
        session = null
        PlaybackControls.sleep.value = SleepMode.Off
        super.onDestroy()
    }
}
