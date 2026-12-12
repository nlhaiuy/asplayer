package com.nlhaiuy.asplayer

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.nlhaiuy.asplayer.core.AudioHeader
import com.nlhaiuy.asplayer.core.Cue
import com.nlhaiuy.asplayer.core.Files
import com.nlhaiuy.asplayer.core.OnlineNode
import com.nlhaiuy.asplayer.core.Subtitles
import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.core.Track
import com.nlhaiuy.asplayer.core.WorkCode
import com.nlhaiuy.asplayer.data.LibraryRepository
import com.nlhaiuy.asplayer.data.OnlineClient
import com.nlhaiuy.asplayer.data.Scanner
import com.nlhaiuy.asplayer.data.Store
import com.nlhaiuy.asplayer.playback.AbLoop
import com.nlhaiuy.asplayer.playback.PlaybackBus
import com.nlhaiuy.asplayer.playback.PlaybackService
import com.nlhaiuy.asplayer.playback.SleepMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 播放状态与控制，从 PlayerViewModel 拆出的独立状态持有者：
 * MediaController 连接、播放状态/队列/歌词/音频头、传输控制与字幕。
 * 与本地库、在线浏览的联系（曲目元数据、队列恢复、已听状态刷新）通过回调注入，
 * 避免和 ViewModel 互相引用。界面仍经 PlayerViewModel 门面读这里的状态。
 */
class PlaybackController(
    private val app: Application,
    private val scope: CoroutineScope,
    private val store: Store,
    private val library: LibraryRepository,
    private val scanner: Scanner,
    private val onlineClient: OnlineClient,
    /** 曲目 → MediaItem（标题/声优/封面来自本地库与站点缓存，由 ViewModel 组装）。 */
    val mediaItem: (Track) -> MediaItem,
    /** 是否记住播放位置（设置项）。 */
    private val resumeEnabled: () -> Boolean,
    private val onMessage: (String?) -> Unit,
    /** 换曲时刷新已听/最近播放等本地库状态。 */
    private val onTrackChangedExtra: () -> Unit,
    /** MediaController 就绪后恢复上次队列（本地/在线恢复逻辑在 ViewModel）。 */
    private val onControllerReady: () -> Unit,
    private val persistRead: (Uri) -> Unit,
) {
    var controller: MediaController? = null
        private set
    private val controllerFuture = MediaController.Builder(
        app, SessionToken(app, ComponentName(app, PlaybackService::class.java))
    ).buildAsync()

    /** 播放器本身，视频画面直接挂在它上面。 */
    var player by mutableStateOf<Player?>(null)
        private set

    /** 当前播放的内容有没有视频轨：有就在播放页显示画面，不看扩展名。 */
    var hasVideo by mutableStateOf(false)
        private set

    var state by mutableStateOf(PlayerState())
        private set
    var queue by mutableStateOf(emptyList<String>())
        private set
    var cues by mutableStateOf(emptyList<Cue>())
        private set
    var lyricOffset by mutableStateOf(0L)
        private set
    var header by mutableStateOf<AudioHeader?>(null)
        private set

    private var trackKey: String? = null
    private var subtitleKey: String? = null

    init {
        controllerFuture.addListener({
            val c = runCatching { controllerFuture.get() }.getOrNull() ?: return@addListener
            controller = c
            player = c
            hasVideo = c.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
            c.addListener(object : Player.Listener {
                override fun onTracksChanged(tracks: Tracks) {
                    hasVideo = tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
                }
            })
            c.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    onMessage(
                        if (error.errorCode == PlaybackException.ERROR_CODE_IO_NO_PERMISSION) {
                            "没有访问这个文件的权限，请到设置里重新授权"
                        } else {
                            "无法播放：${error.errorCodeName}"
                        }
                    )
                }

                override fun onTimelineChanged(timeline: Timeline, reason: Int) = readQueue(c)
            })
            readQueue(c)
            onControllerReady()
        }, ContextCompat.getMainExecutor(app))

        scope.launch {
            while (isActive) {
                refresh()
                delay(200)
            }
        }
    }

    fun release() {
        MediaController.releaseFuture(controllerFuture)
    }

    fun readQueue(c: MediaController) {
        queue = List(c.mediaItemCount) { c.getMediaItemAt(it).mediaId }
    }

    private fun refresh() {
        val c = controller ?: return
        val uri = c.currentMediaItem?.mediaId
        val track = uri?.let(library::find)
        state = PlayerState(
            track = track,
            playing = c.playWhenReady && c.playbackState != Player.STATE_ENDED,
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = c.duration.coerceAtLeast(0),
            repeatMode = c.repeatMode,
            shuffle = c.shuffleModeEnabled,
            speed = c.playbackParameters.speed,
            queueIndex = c.currentMediaItemIndex,
        )
        if (track?.uri != trackKey) {
            trackKey = track?.uri
            onTrackChanged(track)
        }
        loadSubtitle(track)
    }

    private fun onTrackChanged(track: Track?) {
        onTrackChangedExtra()
        header = null
        if (track == null) return
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { scanner.header(app, track.uri) }
            if (trackKey == track.uri) header = loaded
        }
    }

    fun loadSubtitle(track: Track?) {
        val source = track?.let { t ->
            store.manualSubtitle(t.uri) ?: t.subtitleUri?.let { it to (t.subtitleName ?: "subtitle.vtt") }
        }
        val key = "${track?.uri}|${source?.first}"
        if (key == subtitleKey) return
        subtitleKey = key
        cues = emptyList()
        lyricOffset = track?.let { store.lyricOffset(it.uri) } ?: 0L
        if (source == null) return
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                scanner.readText(app, source.first)?.let { Subtitles.parse(source.second, it) }.orEmpty()
            }
            if (key == subtitleKey) cues = loaded
        }
    }

    fun startPosition(uri: String) = if (resumeEnabled()) store.position(uri) else 0L

    fun play(list: List<Track>, index: Int) {
        val c = controller ?: return
        val track = list.getOrNull(index) ?: return
        if (c.currentMediaItem?.mediaId == track.uri && queue == list.map { it.uri } &&
            c.playbackState != Player.STATE_IDLE
        ) {
            c.play()
            return
        }
        c.currentMediaItem?.let { store.savePosition(it.mediaId, c.currentPosition) }
        store.queue = list.map { it.uri }
        store.lastTrack = track.uri
        c.setMediaItems(list.map(mediaItem), index, startPosition(track.uri))
        c.prepare()
        c.play()
    }

    /** 随机播放整组曲目。 */
    fun shufflePlay(list: List<Track>) {
        val c = controller ?: return
        if (list.isEmpty()) return
        c.shuffleModeEnabled = true
        play(list, list.indices.random())
    }

    private fun saveQueue() {
        val c = controller ?: return
        readQueue(c)
        store.queue = queue
    }

    fun playNext(track: Track) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return play(listOf(track), 0)
        c.addMediaItem(c.currentMediaItemIndex + 1, mediaItem(track))
        saveQueue()
    }

    fun addToQueue(track: Track) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return play(listOf(track), 0)
        c.addMediaItem(mediaItem(track))
        saveQueue()
    }

    fun playQueueItem(index: Int) {
        val c = controller ?: return
        if (index !in 0 until c.mediaItemCount) return
        c.seekTo(index, startPosition(c.getMediaItemAt(index).mediaId))
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
        c.play()
    }

    fun removeQueueItem(index: Int) {
        val c = controller ?: return
        if (index !in 0 until c.mediaItemCount) return
        c.removeMediaItem(index)
        saveQueue()
    }

    fun toggle() {
        val c = controller ?: return
        if (state.playing) {
            c.pause()
        } else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekTo(0)
            c.play()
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
        val duration = minutes * 60_000L
        PlaybackBus.sleep.value = SleepMode.After(SystemClock.elapsedRealtime() + duration, duration)
    }

    fun setSleep(mode: SleepMode) {
        PlaybackBus.sleep.value = mode
    }

    /** 依次设置 A 点、B 点、清除。 */
    fun cycleAbLoop() {
        val loop = PlaybackBus.abLoop.value
        val now = state.positionMs
        val start = loop.startMs
        PlaybackBus.abLoop.value = when {
            start == null -> AbLoop(startMs = now)
            loop.endMs == null && now > start + 500 -> AbLoop(start, now)
            else -> AbLoop()
        }
    }

    // ---- 字幕 ----

    /** 当前作品在 asmr.one 上的字幕文件：名称（含目录）与地址；null 表示还在加载。 */
    var onlineSubtitles by mutableStateOf<List<Pair<String, String>>?>(null)
        private set

    fun loadOnlineSubtitles() {
        val track = state.track ?: return
        onlineSubtitles = null
        scope.launch {
            val found = try {
                withContext(Dispatchers.IO) {
                    val id = WorkCode.find(track.folderPath)?.takeIf { it.startsWith("RJ", true) }
                        ?.filter { it.isDigit() }?.toLongOrNull() ?: return@withContext emptyList()
                    val list = ArrayList<Pair<String, String>>()
                    fun walk(nodes: List<OnlineNode>, path: String) {
                        for (node in nodes) when (node) {
                            is OnlineNode.Folder -> walk(node.children, if (path.isEmpty()) node.title else "$path/${node.title}")
                            is OnlineNode.File -> if (Files.isSubtitle(node.title)) {
                                list += (if (path.isEmpty()) node.title else "$path/${node.title}") to node.url
                            }
                        }
                    }
                    walk(onlineClient.tracks(id), "")
                    // 与当前曲目同名的排前面
                    val base = Files.base(track.fileName)
                    list.sortedWith(
                        compareByDescending<Pair<String, String>> { Files.base(it.first.substringAfterLast('/')) == base }
                            .thenComparator { a, b -> TextRules.naturalOrder.compare(a.first, b.first) },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            onlineSubtitles = found
        }
    }

    /** 使用在线字幕。 */
    fun useOnlineSubtitle(name: String, url: String) {
        val track = state.track ?: return
        store.saveManualSubtitle(track.uri, url, name.substringAfterLast('/'))
        subtitleKey = null
        loadSubtitle(track)
    }

    fun loadManualSubtitle(uri: Uri) {
        val track = state.track ?: return
        persistRead(uri)
        val name = runCatching {
            app.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: "subtitle.vtt"
        store.saveManualSubtitle(track.uri, uri.toString(), name)
        subtitleKey = null
    }

    /** 正值表示字幕提前显示。 */
    fun adjustLyricOffset(deltaMs: Long) {
        val track = state.track ?: return
        lyricOffset += deltaMs
        store.saveLyricOffset(track.uri, lyricOffset)
    }
}
