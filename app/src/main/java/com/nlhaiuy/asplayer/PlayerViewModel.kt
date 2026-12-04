package com.nlhaiuy.asplayer

import android.app.Application
import com.nlhaiuy.asplayer.update.UpdateManager
import kotlinx.coroutines.Job
import android.provider.MediaStore
import android.os.Looper
import android.os.Handler
import android.database.ContentObserver
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.nlhaiuy.asplayer.data.Cue
import com.nlhaiuy.asplayer.data.FloatingConfig
import com.nlhaiuy.asplayer.data.Library
import com.nlhaiuy.asplayer.data.OnlineCovers
import com.nlhaiuy.asplayer.data.Store
import com.nlhaiuy.asplayer.data.Track
import com.nlhaiuy.asplayer.playback.AbLoop
import com.nlhaiuy.asplayer.playback.PlaybackControls
import com.nlhaiuy.asplayer.playback.PlaybackService
import com.nlhaiuy.asplayer.playback.SleepMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PlayerState(
    val track: Track? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val shuffle: Boolean = false,
    val speed: Float = 1f,
)

class PlayerViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    private var controller: MediaController? = null
    private val controllerFuture = MediaController.Builder(
        app, SessionToken(app, ComponentName(app, PlaybackService::class.java))
    ).buildAsync()
    private var byUri: Map<String, Track> = emptyMap()
    private var subtitleKey: String? = null

    var tracks by mutableStateOf(emptyList<Track>())
        private set
    var loading by mutableStateOf(true)
        private set
    private var scanned = false
    var roots by mutableStateOf(store.roots)
        private set
    var favorites by mutableStateOf(store.favorites)
        private set
    var scanning by mutableStateOf(false)
        private set
    var state by mutableStateOf(PlayerState())
        private set
    var cues by mutableStateOf(emptyList<Cue>())
        private set
    var lyricOffset by mutableStateOf(0L)
        private set
    var error by mutableStateOf<String?>(null)

    var skipSeconds by mutableStateOf(store.skipSeconds)
        private set
    var resume by mutableStateOf(store.resume)
        private set
    var keepScreenOn by mutableStateOf(store.keepScreenOn)
        private set
    var lyricSize by mutableStateOf(store.lyricSize)
        private set

    var autoScan by mutableStateOf(store.autoScan)
        private set
    var onlineCovers by mutableStateOf(store.onlineCovers)
        private set
    private var coverJob: Job? = null
    private var scanJob: Job? = null
    private var scanAgain = false
    private var lastScan = 0L
    private var foreground = false
    private var mediaChange: Job? = null
    private val mediaObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            if (!autoScan || !foreground) return
            mediaChange?.cancel()
            mediaChange = viewModelScope.launch {
                delay(3_000)
                rescan()
            }
        }
    }

    val updates = UpdateManager(app, viewModelScope, store) { state.playing }

    init {
        runCatching {
            app.contentResolver.registerContentObserver(
                MediaStore.Files.getContentUri("external"), true, mediaObserver
            )
        }
        PlaybackControls.floating.value = store.floating
        controllerFuture.addListener({
            val c = runCatching { controllerFuture.get() }.getOrNull() ?: return@addListener
            controller = c
            c.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    this@PlayerViewModel.error = "无法播放：${error.errorCodeName}"
                }
            })
            restoreQueue(c)
        }, ContextCompat.getMainExecutor(app))

        viewModelScope.launch {
            while (isActive) {
                refresh()
                delay(200)
            }
        }
        viewModelScope.launch { loadLibrary() }
    }

    /** 先异步读缓存让界面尽快可用，目录扫描等首屏完成后再做。 */
    private suspend fun loadLibrary() {
        val cached = withContext(Dispatchers.IO) { store.tracks }
        // 读缓存期间用户可能已添加目录并完成扫描，此时不能用旧数据覆盖
        if (!scanned) {
            tracks = cached
            byUri = cached.associateBy { it.uri }
            subtitleKey = null
            controller?.let(::restoreQueue)
        }
        loading = false
        if (cached.isNotEmpty()) delay(2_000)
        if (!scanned && !scanning && roots.isNotEmpty() && (autoScan || cached.isEmpty())) rescan() else fetchCovers()
    }

    private fun refresh() {
        val c = controller ?: return
        val track = c.currentMediaItem?.mediaId?.let(byUri::get)
        state = PlayerState(
            track = track,
            playing = c.playWhenReady && c.playbackState != Player.STATE_ENDED,
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = c.duration.coerceAtLeast(0),
            repeatMode = c.repeatMode,
            shuffle = c.shuffleModeEnabled,
            speed = c.playbackParameters.speed,
        )
        loadSubtitle(track)
    }

    private fun loadSubtitle(track: Track?) {
        val subtitle = track?.let { store.manualSubtitle(it.uri) ?: it.subtitleUri }
        val key = "${track?.uri}|$subtitle"
        if (key == subtitleKey) return
        subtitleKey = key
        cues = emptyList()
        lyricOffset = track?.let { store.lyricOffset(it.uri) } ?: 0L
        if (subtitle == null) return
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { Library.readSubtitle(getApplication(), subtitle) }
            if (key == subtitleKey) cues = loaded
        }
    }

    private fun Track.toMediaItem() = MediaItem.Builder()
        .setMediaId(uri)
        .setUri(uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(folderName)
                .setArtworkUri(coverUri?.let(Uri::parse))
                .build()
        )
        .build()

    private fun startPosition(uri: String) = if (resume) store.position(uri) else 0L

    private fun restoreQueue(c: MediaController) {
        if (c.mediaItemCount > 0) return
        val queue = store.queue.mapNotNull(byUri::get)
        if (queue.isEmpty()) return
        val index = queue.indexOfFirst { it.uri == store.lastTrack }.coerceAtLeast(0)
        c.setMediaItems(queue.map { it.toMediaItem() }, index, startPosition(queue[index].uri))
        c.prepare()
    }

    fun play(list: List<Track>, index: Int) {
        val c = controller ?: return
        val track = list.getOrNull(index) ?: return
        if (c.currentMediaItem?.mediaId == track.uri && c.playbackState != Player.STATE_IDLE) {
            c.play()
            return
        }
        c.currentMediaItem?.let { store.savePosition(it.mediaId, c.currentPosition) }
        store.queue = list.map { it.uri }
        store.lastTrack = track.uri
        c.setMediaItems(list.map { it.toMediaItem() }, index, startPosition(track.uri))
        c.prepare()
        c.play()
    }

    fun toggle() {
        val c = controller ?: return
        when {
            state.playing -> c.pause()
            else -> {
                if (c.playbackState == Player.STATE_IDLE) c.prepare()
                if (c.playbackState == Player.STATE_ENDED) c.seekTo(0)
                c.play()
            }
        }
    }

    fun seekTo(ms: Long) {
        controller?.seekTo(ms.coerceAtLeast(0))
    }

    fun skip(seconds: Int) {
        val c = controller ?: return
        val end = if (c.duration > 0) c.duration else Long.MAX_VALUE
        c.seekTo((c.currentPosition + seconds * 1000L).coerceIn(0, end))
    }

    fun next() {
        controller?.seekToNextMediaItem()
    }

    fun previous() {
        controller?.seekToPrevious()
    }

    fun cycleRepeat() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun toggleShuffle() {
        val c = controller ?: return
        c.shuffleModeEnabled = !c.shuffleModeEnabled
    }

    fun setSpeed(speed: Float) {
        store.speed = speed
        controller?.setPlaybackSpeed(speed)
    }

    fun setSleepMinutes(minutes: Int) {
        PlaybackControls.sleep.value =
            SleepMode.After(SystemClock.elapsedRealtime() + minutes * 60_000L)
    }

    fun setSleep(mode: SleepMode) {
        PlaybackControls.sleep.value = mode
    }

    /** 依次设置 A 点、B 点、清除。 */
    fun cycleAbLoop() {
        val loop = PlaybackControls.abLoop.value
        val now = state.positionMs
        val start = loop.startMs
        PlaybackControls.abLoop.value = when {
            start == null -> AbLoop(startMs = now)
            loop.endMs == null && now > start + 500 -> AbLoop(start, now)
            else -> AbLoop()
        }
    }

    fun toggleFavorite(uri: String) {
        favorites = if (uri in favorites) favorites - uri else favorites + uri
        store.favorites = favorites
    }

    private fun persistRead(uri: Uri) {
        runCatching {
            getApplication<Application>().contentResolver
                .takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun addRoot(uri: Uri) {
        persistRead(uri)
        roots = roots + uri.toString()
        store.roots = roots
        rescan()
    }

    fun removeRoot(root: String) {
        runCatching {
            getApplication<Application>().contentResolver
                .releasePersistableUriPermission(Uri.parse(root), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        roots = roots - root
        store.roots = roots
        rescan()
    }

    private fun publish(list: List<Track>) {
        tracks = list
        byUri = list.associateBy { it.uri }
    }

    fun rescan() {
        if (scanJob?.isActive == true) {
            scanAgain = true
            return
        }
        scanJob = viewModelScope.launch {
            scanning = true
            do {
                scanAgain = false
                val target = roots
                val result = withContext(Dispatchers.IO) {
                    val found = Library.scan(getApplication(), target)
                    val online = if (store.onlineCovers) OnlineCovers.apply(getApplication(), found) else found
                    store.withAlbumCovers(online)
                }
                if (target != roots) {
                    scanAgain = true
                    continue
                }
                scanned = true
                if (result != tracks) {
                    publish(result)
                    withContext(Dispatchers.IO) { store.tracks = result }
                }
            } while (scanAgain)
            lastScan = SystemClock.elapsedRealtime()
            scanning = false
            controller?.let(::restoreQueue)
            fetchCovers()
        }
    }

    private fun fetchCovers() {
        if (!onlineCovers || coverJob?.isActive == true) return
        coverJob = viewModelScope.launch {
            val codes = withContext(Dispatchers.IO) { OnlineCovers.missing(getApplication(), tracks) }
            for (code in codes) {
                if (!onlineCovers) break
                if (!withContext(Dispatchers.IO) { OnlineCovers.download(getApplication(), code) }) continue
                val before = tracks
                val updated = withContext(Dispatchers.IO) {
                    store.withAlbumCovers(OnlineCovers.apply(getApplication(), before))
                }
                // 期间若重新扫描过，缓存的图片会在下次扫描时应用
                if (before === tracks) {
                    publish(updated)
                    withContext(Dispatchers.IO) { store.tracks = updated }
                }
            }
        }
    }

    fun updateOnlineCovers(value: Boolean) {
        onlineCovers = value
        store.onlineCovers = value
        rescan()
    }

    fun onForeground() {
        foreground = true
        updates.onForeground()
        // 首次扫描由启动流程负责
        if (autoScan && lastScan > 0 && SystemClock.elapsedRealtime() - lastScan > 30_000) rescan()
    }

    fun onBackground() {
        foreground = false
        updates.onBackground()
    }

    fun updateAutoScan(value: Boolean) {
        autoScan = value
        store.autoScan = value
        if (value && roots.isNotEmpty()) rescan()
    }

    /** uri 为 null 时恢复自动识别的封面。 */
    fun setAlbumCover(folderId: String, uri: Uri?) {
        uri?.let(::persistRead)
        store.saveAlbumCover(folderId, uri?.toString())
        if (uri == null) {
            rescan()
            return
        }
        publish(tracks.map { if (it.folderId == folderId) it.copy(coverUri = uri.toString()) else it })
        val snapshot = tracks
        viewModelScope.launch(Dispatchers.IO) { store.tracks = snapshot }
    }

    fun hasCustomCover(folderId: String) = store.albumCover(folderId) != null

    fun loadManualSubtitle(uri: Uri) {
        val track = state.track ?: return
        persistRead(uri)
        store.saveManualSubtitle(track.uri, uri.toString())
        subtitleKey = null
    }

    /** 正值表示字幕提前显示。 */
    fun adjustLyricOffset(deltaMs: Long) {
        val track = state.track ?: return
        lyricOffset += deltaMs
        store.saveLyricOffset(track.uri, lyricOffset)
    }

    fun updateFloating(change: (FloatingConfig) -> FloatingConfig) {
        PlaybackControls.updateFloating(store, change)
    }

    fun updateSkipSeconds(value: Int) {
        skipSeconds = value
        store.skipSeconds = value
    }

    fun updateResume(value: Boolean) {
        resume = value
        store.resume = value
    }

    fun updateKeepScreenOn(value: Boolean) {
        keepScreenOn = value
        store.keepScreenOn = value
    }

    fun updateLyricSize(value: Int) {
        lyricSize = value
        store.lyricSize = value
    }

    override fun onCleared() {
        getApplication<Application>().contentResolver.unregisterContentObserver(mediaObserver)
        updates.release()
        MediaController.releaseFuture(controllerFuture)
    }
}
