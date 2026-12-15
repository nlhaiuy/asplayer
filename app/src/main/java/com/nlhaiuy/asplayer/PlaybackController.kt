package com.nlhaiuy.asplayer

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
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
import com.nlhaiuy.asplayer.core.Playhead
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 播放状态与控制，从 PlayerViewModel 拆出的独立状态持有者：
 * MediaController 连接、播放状态/队列/歌词/音频头、传输控制与字幕。
 * 与本地库、在线浏览的联系（曲目元数据、队列恢复、已听状态刷新）通过回调注入，
 * 避免和 ViewModel 互相引用。状态以不可变 [PlaybackUiState] 经 StateFlow 暴露（UDF）。
 */

/** 播放界面的不可变状态：播放器、当前曲目状态、队列、歌词与音频头。 */
data class PlaybackUiState(
    val player: Player? = null,
    /** MediaController 已就绪且曲目状态已首次读出：迷你栏据此区分启动恢复（直接在位）与运行中曲目到来（滑入）。 */
    val resolved: Boolean = false,
    val hasVideo: Boolean = false,
    val playerState: PlayerState = PlayerState(),
    val queue: List<String> = emptyList(),
    val cues: List<Cue> = emptyList(),
    /** 纯文本歌词行（无时间轴，与 cues 互斥；Sona plain lyrics）。 */
    val plainLines: List<String> = emptyList(),
    /** 字幕状态：读取中（预览行微光占位）/ 无字幕（显示「暂无歌词」）/ 已就绪。 */
    val subtitleState: SubtitleState = SubtitleState.LOADING,
    val lyricOffset: Long = 0L,
    val header: AudioHeader? = null,
    /** 当前作品在 ASMRONE 上的字幕文件：名称（含目录）与地址；null 表示还在加载。 */
    val onlineSubtitles: List<Pair<String, String>>? = null,
    val message: String? = null,
)
/** 当前曲目字幕的加载状态，区分「还在读」与「确认没有」，预览行与歌词页据此显示。 */
enum class SubtitleState { LOADING, NONE, READY, PLAIN }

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

    private val _uiState = MutableStateFlow(PlaybackUiState())
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

    val state: PlayerState get() = _uiState.value.playerState

    fun setMessage(value: String?) = _uiState.update { it.copy(message = value) }
    val queue: List<String> get() = _uiState.value.queue

    /** seek/切歌/循环等位置跳变计数（Sona Playhead.jumps），歌词时钟据此立即跟跳。 */
    @Volatile
    private var jumps = 0

    /**
     * 歌词时钟的输入：逐帧直读 MediaController（Sona 直读服务播放器同机制；
     * asplayer 界面经 MediaController，此为最接近的读法），不走 200ms 状态刷新。
     * 控制器未就绪时退回最近一次状态采样。
     */
    fun playhead(): Playhead {
        val c = controller
        if (c == null) {
            val s = state
            return Playhead(
                positionMs = s.positionMs,
                isAdvancing = s.playing && !s.buffering && !s.ended,
                speed = s.speed,
                durationMs = s.durationMs,
                jumps = jumps,
            )
        }
        return Playhead(
            positionMs = c.currentPosition.coerceAtLeast(0),
            isAdvancing = c.isPlaying,
            speed = c.playbackParameters.speed,
            durationMs = c.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L,
            jumps = jumps,
        )
    }

    private var trackKey: String? = null
    private var subtitleKey: String? = null

    init {
        controllerFuture.addListener({
            val c = runCatching { controllerFuture.get() }.getOrNull() ?: return@addListener
            controller = c
            _uiState.update { it.copy(player = c, hasVideo = c.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) }
            c.addListener(object : Player.Listener {
                override fun onPositionDiscontinuity(
                    oldPosition: Player.PositionInfo,
                    newPosition: Player.PositionInfo,
                    reason: Int,
                ) {
                    jumps++
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    jumps++
                }

                override fun onTracksChanged(tracks: Tracks) {
                    _uiState.update { it.copy(hasVideo = tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) }
                }
            })
            c.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    setMessage(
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
        _uiState.update { it.copy(queue = List(c.mediaItemCount) { i -> c.getMediaItemAt(i).mediaId }) }
    }

    private fun refresh() {
        val c = controller ?: return
        val uri = c.currentMediaItem?.mediaId
        val track = uri?.let(library::find)
        val newState = PlayerState(
            track = track,
            playing = c.playWhenReady && c.playbackState != Player.STATE_ENDED,
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = c.duration.coerceAtLeast(0),
            repeatMode = c.repeatMode,
            shuffle = c.shuffleModeEnabled,
            buffering = c.playbackState == Player.STATE_BUFFERING,
            ended = c.playbackState == Player.STATE_ENDED,
            speed = c.playbackParameters.speed,
            queueIndex = c.currentMediaItemIndex,
        )
        _uiState.update { it.copy(playerState = newState, resolved = true) }
        if (track?.uri != trackKey) {
            trackKey = track?.uri
            onTrackChanged(track)
        }
        loadSubtitle(track)
    }

    private fun onTrackChanged(track: Track?) {
        onTrackChangedExtra()
        _uiState.update { it.copy(header = null) }
        if (track == null) return
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { scanner.header(app, track.uri) }
            if (trackKey == track.uri) _uiState.update { it.copy(header = loaded) }
        }
    }

    fun loadSubtitle(track: Track?) {
        val source = track?.let { t ->
            store.manualSubtitle(t.uri) ?: t.subtitleUri?.let { it to (t.subtitleName ?: "subtitle.vtt") }
        }
        val key = "${track?.uri}|${source?.first}"
        if (key == subtitleKey) return
        subtitleKey = key
        // 有字幕源先进入读取中（预览行微光占位），无源直接落无字幕，不会卡在读取中
        _uiState.update {
            it.copy(
                cues = emptyList(),
                plainLines = emptyList(),
                subtitleState = if (source == null) SubtitleState.NONE else SubtitleState.LOADING,
                lyricOffset = track?.let { t -> store.lyricOffset(t.uri) } ?: 0L,
            )
        }
        if (source == null) return
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                scanner.readText(app, source.first)?.let { Subtitles.parseContent(source.second, it) }
                    ?: Subtitles.Content.Empty
            }
            if (key == subtitleKey) _uiState.update {
                when (loaded) {
                    is Subtitles.Content.Synced -> it.copy(
                        cues = loaded.cues, plainLines = emptyList(),
                        subtitleState = SubtitleState.READY,
                    )
                    is Subtitles.Content.Plain -> it.copy(
                        cues = emptyList(), plainLines = loaded.lines,
                        subtitleState = SubtitleState.PLAIN,
                    )
                    Subtitles.Content.Empty -> it.copy(
                        cues = emptyList(), plainLines = emptyList(),
                        subtitleState = SubtitleState.NONE,
                    )
                }
            }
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

    /** 拖拽排序落位：移动 Media3 队列项，当前播放不中断、当前下标随之跟随，并持久化新顺序。 */
    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val c = controller ?: return
        if (fromIndex !in 0 until c.mediaItemCount || toIndex !in 0 until c.mediaItemCount) return
        if (fromIndex == toIndex) return
        c.moveMediaItem(fromIndex, toIndex)
        saveQueue()
    }

    fun removeQueueItem(index: Int) {
        val c = controller ?: return
        if (index !in 0 until c.mediaItemCount) return
        c.removeMediaItem(index)
        saveQueue()
    }

    /** 停止并清空队列（迷你栏下拖 dismiss，Sona onStopAndClearQueue）：存位置后停播、清 Media3 队列与持久化队列/恢复记录。 */
    fun stopAndClearQueue() {
        val c = controller ?: return
        c.currentMediaItem?.let { store.savePosition(it.mediaId, c.currentPosition) }
        c.stop()
        c.clearMediaItems()
        store.queue = emptyList()
        store.lastTrack = null
        store.onlineResume = null
        readQueue(c)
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

    fun loadOnlineSubtitles() {
        val track = state.track ?: return
        _uiState.update { it.copy(onlineSubtitles = null) }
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
            _uiState.update { it.copy(onlineSubtitles = found) }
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
        val offset = _uiState.value.lyricOffset + deltaMs
        _uiState.update { it.copy(lyricOffset = offset) }
        store.saveLyricOffset(track.uri, offset)
    }
}
