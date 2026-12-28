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
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.nlhaiuy.asplayer.core.AppliedSubtitleSource
import com.nlhaiuy.asplayer.core.AudioHeader
import com.nlhaiuy.asplayer.core.Cue
import com.nlhaiuy.asplayer.core.Files
import com.nlhaiuy.asplayer.core.OnlineNode
import com.nlhaiuy.asplayer.core.Resume
import com.nlhaiuy.asplayer.core.Subtitles
import com.nlhaiuy.asplayer.core.SubtitleLoadGate
import com.nlhaiuy.asplayer.core.SubtitleSelection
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
import kotlinx.coroutines.Job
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
    /** MediaController 已就绪且曲目状态已首次读出。不表示队列恢复落定，迷你栏落位/封面色回退看 [restoreSettled]。 */
    val resolved: Boolean = false,
    /**
     * 上次队列恢复已落定（恢复成功、确认无可恢复队列、在线恢复结束或用户清队列）。
     * 与 [resolved] 分开：控制器连接后、恢复前曲目暂空只是未知，不能据此
     * 清掉冷启动持久化封面色或判定无播放。
     */
    val restoreSettled: Boolean = false,
    val hasVideo: Boolean = false,
    val playerState: PlayerState = PlayerState(),
    val queue: List<String> = emptyList(),
    val cues: List<Cue> = emptyList(),
    /** 字幕状态：读取中（预览行微光占位）/ 无字幕（显示「暂无歌词」）/ 已就绪。 */
    val subtitleState: SubtitleState = SubtitleState.NONE,
    /**
     * 当前实际套用字幕的来源身份（菜单选中态用）：身份键/地址/文件名。
     * 无字幕时全 null。身份随每次套用更新，自动优先级与手动点选一致，
     * 下载失败回退时落在实际套用的来源上。
     */
    val appliedSubtitleKey: String? = null,
    val appliedSubtitleUri: String? = null,
    val appliedSubtitleName: String? = null,
    val lyricOffset: Long = 0L,
    val header: AudioHeader? = null,
    /** 当前作品在 ASMRONE 上的字幕文件：名称（含目录）与地址；null 表示还在加载。 */
    val onlineSubtitles: List<Pair<String, String>>? = null,
    /** 本地字幕包选项：各来源匹配文件，或没匹配上时的候选（诊断手动选）。 */
    val subpackChoices: List<com.nlhaiuy.asplayer.core.SubpackChoice> = emptyList(),
    /** 在线字幕源选项：人工/AI，已缓存的给文件，未下载的给占位（点选下载）。 */
    val onlineSubChoices: List<com.nlhaiuy.asplayer.core.SubpackChoice> = emptyList(),
    /** 字幕包匹配诊断文案（包里有这部但音轨没匹配上时），否则 null。 */
    val subpackDiagnosis: String? = null,
)
/** 当前曲目字幕的加载状态，区分「还在读」与「确认没有」，预览行与歌词页据此显示。 */
enum class SubtitleState { LOADING, NONE, READY }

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
    /** 换曲时刷新已听/最近播放等本地库状态。 */
    private val onTrackChangedExtra: () -> Unit,
    /** MediaController 就绪后恢复上次队列（本地/在线恢复逻辑在 ViewModel）。 */
    private val onControllerReady: () -> Unit,
    private val persistRead: (Uri) -> Unit,
    /** 已落盘来源默认选择（在线人工 > 本地包 > 在线AI，不触发下载），带来源身份键。 */
    private val subpackLookup: (Track) -> AppliedSubtitleSource? = { null },
    /** 本地字幕包多源选项与诊断（字幕菜单用）。 */
    private val subpackChoices: (Track) -> Pair<List<com.nlhaiuy.asplayer.core.SubpackChoice>, String?> =
        { emptyList<com.nlhaiuy.asplayer.core.SubpackChoice>() to null },
    /** 在线字幕源选项（字幕菜单用，含未下载占位）。 */
    private val onlineSubChoices: (Track) -> List<com.nlhaiuy.asplayer.core.SubpackChoice> =
        { emptyList() },
    /** 播放时需要后台下载的在线 kind（手动/站内已决定时不问），无则 null。 */
    private val pendingOnlineKind: suspend (Track) -> com.nlhaiuy.asplayer.core.OnlineSubRules.Kind? =
        { null },
    /** 下载在线字幕到缓存（force 绕过失败冷却），返回是否已缓存可用。 */
    private val downloadOnline: suspend (
        Track, com.nlhaiuy.asplayer.core.OnlineSubRules.Kind, Boolean,
    ) -> Boolean = { _, _, _ -> false },
    /** 已缓存的在线字幕文件（某 kind），菜单点选下载后取用。 */
    private val onlineLookup: (
        Track, com.nlhaiuy.asplayer.core.OnlineSubRules.Kind,
    ) -> AppliedSubtitleSource? = { _, _ -> null },
) {
    var controller: MediaController? = null
        private set
    private val controllerFuture = MediaController.Builder(
        app, SessionToken(app, ComponentName(app, PlaybackService::class.java))
    ).buildAsync()

    private val _uiState = MutableStateFlow(PlaybackUiState())
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

    val state: PlayerState get() = _uiState.value.playerState

    /** 短消息走 AppMessages 通道进官方 Snackbar 队列，不再占 UiState 单槽弹弹窗。 */
    fun setMessage(value: String?) {
        value?.let { com.nlhaiuy.asplayer.core.AppMessages.show(it) }
    }
    val queue: List<String> get() = _uiState.value.queue

    private var trackKey: String? = null
    private var subtitleKey: String? = null

    init {
        controllerFuture.addListener({
            val c = runCatching { controllerFuture.get() }.getOrNull() ?: return@addListener
            controller = c
            _uiState.update { it.copy(player = c, hasVideo = c.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) }
            c.addListener(object : Player.Listener {
                // 播放器事件驱动状态刷新（播放/暂停/拖动/倍速/切歌/缓冲都经 onEvents），
                // 位置只记锚点，界面按帧时钟推算，不再定时轮询采样
                override fun onEvents(player: Player, events: Player.Events) {
                    _uiState.update { it.copy(hasVideo = player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) }
                    refresh()
                }
            })
            c.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    setMessage(
                        if (error.errorCode == PlaybackException.ERROR_CODE_IO_NO_PERMISSION) {
                            app.getString(R.string.playback_controller_on_player_error_1)
                        } else {
                            app.getString(R.string.playback_controller_on_player_error_2, error.errorCodeName)
                        }
                    )
                }

                override fun onTimelineChanged(timeline: Timeline, reason: Int) = readQueue(c)
            })
            readQueue(c)
            refresh()
            onControllerReady()
        }, ContextCompat.getMainExecutor(app))
    }

    fun release() {
        MediaController.releaseFuture(controllerFuture)
    }

    // 恢复已发出但曲目快照还没经 MediaController 回调刷新回来时，期望的当前曲目。
    // 落定信号必须与曲目快照同帧发布：先发布落定、曲目随后才到，迷你栏会先
    // 落空位再整栏滑入，封面色也会先回退再切回（同一时序竞态）。
    private var pendingSettledMediaId: String? = null

    /**
     * 队列恢复落定：此后曲目为空才是确认无播放（见 PlaybackUiState.restoreSettled）。
     * 恢复出曲目时传 [expectedMediaId]：当前曲目快照确认到该曲目才发布落定；
     * 确认无队列/用户选曲/清队列不传，立即落定并取消待确认的恢复。
     */
    fun markRestoreSettled(expectedMediaId: String? = null) {
        if (_uiState.value.restoreSettled) return
        // 先同步读一次当前快照：库载入后曲目可能已可解析，只是还没等到播放事件
        if (expectedMediaId != null && state.track?.mediaId != expectedMediaId) refresh()
        if (_uiState.value.restoreSettled) return
        if (expectedMediaId != null && state.track?.mediaId != expectedMediaId) {
            pendingSettledMediaId = expectedMediaId
            return
        }
        pendingSettledMediaId = null
        _uiState.update { if (it.restoreSettled) it else it.copy(restoreSettled = true) }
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
            anchorElapsedMs = SystemClock.elapsedRealtime(),
            anchorPlaying = c.isPlaying,
            durationMs = c.duration.coerceAtLeast(0),
            repeatMode = c.repeatMode,
            shuffle = c.shuffleModeEnabled,
            buffering = c.playbackState == Player.STATE_BUFFERING,
            ended = c.playbackState == Player.STATE_ENDED,
            speed = c.playbackParameters.speed,
            queueIndex = c.currentMediaItemIndex,
            clipStartMs = track?.clipStartMs?.coerceAtLeast(0) ?: 0,
        )
        _uiState.update { it.copy(playerState = newState, resolved = true) }
        if (pendingSettledMediaId != null && track?.mediaId == pendingSettledMediaId) {
            pendingSettledMediaId = null
            _uiState.update { if (it.restoreSettled) it else it.copy(restoreSettled = true) }
        }
        if (track?.uri != trackKey) {
            trackKey = track?.uri
            onTrackChanged(track)
        }
        loadSubtitle(track)
    }

    private fun onTrackChanged(track: Track?) {
        // 本地曲目一到当前位就记为该作品的上次曲目（暂停切歌/队列恢复也算），继续收听据此选曲
        track?.let { library.snapshot.value.byUri[it.uri] }
            ?.let { store.saveWorkLastTrack(it.workKey, it.uri) }
        onTrackChangedExtra()
        _uiState.update { it.copy(header = null) }
        if (track == null) return
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { scanner.header(app, track.uri) }
            if (trackKey == track.uri) _uiState.update { it.copy(header = loaded) }
        }
    }

    /**
     * 手动选的字幕；指向的本地文件已被删（删字幕包/清在线缓存）时视为没选，
     * 回到自动优先级，不让失效记录堵住站内/在线字幕。
     */
    private fun manualSubtitleOf(track: Track): AppliedSubtitleSource? {
        val manual = store.manualSubtitle(track.uri) ?: return null
        if (manual.uri.startsWith("file:")) {
            val path = runCatching { Uri.parse(manual.uri).path }.getOrNull()
            if (path == null || !java.io.File(path).isFile) return null
        }
        // 旧记录无身份键：以 manual: 地址兜底，菜单按唯一地址匹配标行
        return AppliedSubtitleSource(
            manual.uri, manual.name,
            manual.sourceKey ?: SubtitleSelection.manualKey(manual.uri),
        )
    }

    /**
     * 字幕加载单飞与代次（审计 14）：播放事件对同一曲目反复触发只真正
     * 加载一次，换曲/手动改选开启新代次并取消旧 Job，旧代次慢返回
     * （查库/在线下载）套用前校验代次与当前曲目，不盖新曲目的 cues。
     * 取消等待下载的协程不取消仓库里的下载本身（单飞在仓库作用域），
     * 下载照常落缓存，只是回来后不再套用到已切走的曲目。
     */
    private val subtitleGate = SubtitleLoadGate()
    private var subtitleLoadJob: Job? = null
    private var subtitleApplyJob: Job? = null
    private val onlineSubsGate = SubtitleLoadGate()
    private var onlineSubsJob: Job? = null
    private var subtitleChoicesJob: Job? = null

    fun loadSubtitle(track: Track?, force: Boolean = false) {
        val gen = subtitleGate.begin(track?.uri, force) ?: return
        subtitleLoadJob?.cancel()
        // 字幕包查找查库走 IO：主线程同步查库会被导入/补算写锁堵住触发 ANR
        subtitleLoadJob = scope.launch {
            try {
                // 优先级：手动选 > 站内自带 > 在线人工 > 本地字幕包 > 在线AI。
                // 先套已落盘的最佳来源不阻塞播放；更高优先级的在线源未下载时
                // 后台拉取，就绪后切换，失败保持当前来源（回退下一优先级）。
                val manualOrSite = withContext(Dispatchers.IO) {
                    track?.let { t ->
                        val manual = manualSubtitleOf(t)
                        val site = t.subtitleUri?.let {
                            AppliedSubtitleSource(
                                it, t.subtitleName ?: "subtitle.vtt",
                                SubtitleSelection.siteKey(it),
                            )
                        }
                        when (com.nlhaiuy.asplayer.core.SubtitlePriority.decide(
                            manual = manual != null, site = site != null,
                            onlineManual = false, local = false, onlineAi = false,
                        )) {
                            com.nlhaiuy.asplayer.core.SubtitlePriority.Tier.MANUAL -> manual
                            com.nlhaiuy.asplayer.core.SubtitlePriority.Tier.SITE -> site
                            else -> null
                        }
                    }
                }
                val interim = manualOrSite ?: withContext(Dispatchers.IO) {
                    track?.let { subpackLookup(it) }
                }
                if (!subtitleGate.isCurrent(gen, track?.uri)) return@launch
                applySubtitle(track, interim, gen)
                if (track == null || manualOrSite != null) return@launch
                val kind = withContext(Dispatchers.IO) { pendingOnlineKind(track) }
                    ?: return@launch
                val ok = downloadOnline(track, kind, false)
                if (!ok) return@launch
                // 下载期间切歌或手动选了别的字幕：不覆盖
                if (!subtitleGate.isCurrent(gen, track.uri) || trackKey != track.uri) {
                    return@launch
                }
                val manualNow = withContext(Dispatchers.IO) { manualSubtitleOf(track) }
                if (manualNow != null) return@launch
                val resolved = withContext(Dispatchers.IO) { subpackLookup(track) }
                if (!subtitleGate.isCurrent(gen, track.uri)) return@launch
                applySubtitle(track, resolved, gen)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 查库等异常不堵死这首曲目：清去重记录，下次播放事件重试
                subtitleGate.fail(gen)
                if (state.track?.uri == track?.uri &&
                    _uiState.value.subtitleState == SubtitleState.LOADING
                ) {
                    _uiState.update {
                        if (it.subtitleState == SubtitleState.LOADING) {
                            it.copy(subtitleState = SubtitleState.NONE)
                        } else {
                            it
                        }
                    }
                }
            }
        }
    }

    /**
     * 套用一份字幕源（null=无字幕）：同一来源不重复读，读取走 IO。
     * 去重键含来源身份：本地包与在线源共享同一文件时切换来源也要
     * 更新套用身份，菜单选中行随之移动。
     */
    private fun applySubtitle(track: Track?, source: AppliedSubtitleSource?, gen: Long) {
        // 代次与当前曲目双校验：旧曲目的慢返回绝不套用到新曲目
        if (!subtitleGate.isCurrent(gen, track?.uri)) return
        if (state.track?.uri != track?.uri) return
        val key = "${track?.uri}|${source?.selectionKey}|${source?.uri}"
        if (key == subtitleKey) return
        subtitleKey = key
        // 同步发布到总线单源：悬浮歌词读同一份已套用 cues，来源切换随之同步
        PlaybackBus.subtitleCues.value = PlaybackBus.SubtitleCues(track?.uri, emptyList())
        // 有字幕源先进入读取中（预览行微光占位），无源直接落无字幕，不会卡在读取中
        _uiState.update {
            it.copy(
                cues = emptyList(),
                subtitleState = if (source == null) SubtitleState.NONE else SubtitleState.LOADING,
                appliedSubtitleKey = source?.selectionKey,
                appliedSubtitleUri = source?.uri,
                appliedSubtitleName = source?.fileName,
                lyricOffset = track?.let { t -> store.lyricOffset(t.uri) } ?: 0L,
            )
        }
        if (source == null) {
            subtitleApplyJob?.cancel()
            return
        }
        subtitleApplyJob?.cancel()
        subtitleApplyJob = scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                scanner.readText(app, source.uri)?.let { Subtitles.parse(source.fileName, it) }.orEmpty()
            }
            if (key == subtitleKey && subtitleGate.isCurrent(gen, track?.uri)) {
                PlaybackBus.subtitleCues.value = PlaybackBus.SubtitleCues(track?.uri, loaded)
                _uiState.update {
                it.copy(
                    cues = loaded,
                    subtitleState = if (loaded.isEmpty()) SubtitleState.NONE else SubtitleState.READY,
                )
                }
            }
        }
    }

    fun startPosition(uri: String) = store.position(uri)

    /** 存当前曲目进度：近结尾算听完（清进度+标记已听），与服务层 savePosition 同一判断。 */
    private fun saveCurrentPosition(c: MediaController) {
        val item = c.currentMediaItem ?: return
        val duration = c.duration
        if (duration != C.TIME_UNSET && Resume.nearEnd(c.currentPosition, duration)) {
            store.savePosition(item.mediaId, 0L)
            store.markFinished(item.mediaId)
        } else {
            store.savePosition(item.mediaId, c.currentPosition)
        }
    }

    fun play(list: List<Track>, index: Int, startMs: Long? = null) {
        val c = controller ?: return
        // 起播位置未载入时等真值，不以 0 起播再存回覆盖旧进度
        if (startMs == null && !store.playbackState.loaded) {
            scope.launch {
                store.playbackState.awaitLoaded()
                play(list, index, startMs)
            }
            return
        }
        val track = list.getOrNull(index) ?: return
        // 用户已明确选曲：队列状态已知，恢复落定（之后清队列能正常回退壁纸色）
        markRestoreSettled()
        if (startMs == null && c.currentMediaItem?.mediaId == track.mediaId && queue == list.map { it.mediaId } &&
            c.playbackState != Player.STATE_IDLE
        ) {
            c.play()
            return
        }
        saveCurrentPosition(c)
        store.queue = list.map { it.mediaId }
        store.lastTrack = track.mediaId
        c.setMediaItems(list.map(mediaItem), index, startMs ?: startPosition(track.mediaId))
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
        if (!store.playbackState.loaded) {
            scope.launch {
                store.playbackState.awaitLoaded()
                playQueueItem(index)
            }
            return
        }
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
        saveCurrentPosition(c)
        c.stop()
        c.clearMediaItems()
        store.queue = emptyList()
        store.lastTrack = null
        store.clearOnlineResumeAll()
        // 用户明确清队列：持久化封面色一并清，下次冷启动首帧直接壁纸色，不闪旧封面色
        store.lastCoverSeed = 0
        markRestoreSettled()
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
        val now = controller?.currentPosition?.coerceAtLeast(0) ?: state.positionMs
        val start = loop.startMs
        PlaybackBus.abLoop.value = when {
            start == null -> AbLoop(startMs = now)
            loop.endMs == null && now > start + 500 -> AbLoop(start, now)
            else -> AbLoop()
        }
    }

    // ---- 字幕 ----

    /** 字幕菜单的本地包/在线源选项（查库走 IO）；在线下载状态变化时界面重调刷新。 */
    fun loadSubtitleChoices() {
        val track = state.track ?: return
        subtitleChoicesJob?.cancel()
        subtitleChoicesJob = scope.launch {
            val (choices, diagnosis, onlineChoices) = withContext(Dispatchers.IO) {
                val local = runCatching { subpackChoices(track) }
                    .getOrElse { emptyList<com.nlhaiuy.asplayer.core.SubpackChoice>() to null }
                val online = runCatching { onlineSubChoices(track) }.getOrDefault(emptyList())
                Triple(local.first, local.second, online)
            }
            if (state.track?.uri == track.uri) {
                _uiState.update {
                    it.copy(
                        subpackChoices = choices,
                        subpackDiagnosis = diagnosis,
                        onlineSubChoices = onlineChoices,
                    )
                }
            }
        }
    }

    fun loadOnlineSubtitles() {
        val track = state.track ?: return
        loadSubtitleChoices()
        // 单飞+代次（审计 14）：菜单反复打开只跑最新一次，旧曲目慢返回不写状态
        val gen = onlineSubsGate.begin(track.uri, force = true) ?: return
        onlineSubsJob?.cancel()
        onlineSubsJob = scope.launch {
            _uiState.update { it.copy(onlineSubtitles = null) }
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
            if (onlineSubsGate.isCurrent(gen, track.uri) && state.track?.uri == track.uri) {
                _uiState.update { it.copy(onlineSubtitles = found) }
            }
        }
    }

    /** 使用在线字幕。手动选择是关键写（审计 7）：等落盘再套用，被杀不丢。 */
    fun useOnlineSubtitle(name: String, url: String) {
        val track = state.track ?: return
        scope.launch {
            store.saveManualSubtitleNow(
                track.uri, url, name.substringAfterLast('/'),
                SubtitleSelection.siteKey(url),
            )
            subtitleKey = null
            if (state.track?.uri == track.uri) loadSubtitle(track, force = true)
        }
    }

    /** 选一份本地字幕包字幕（切换来源/诊断手动选）：按手动字幕记住，优先级最高。 */
    fun useSubpackSubtitle(choice: com.nlhaiuy.asplayer.core.SubpackChoice) {
        val track = state.track ?: return
        scope.launch {
            store.saveManualSubtitleNow(
                track.uri, choice.uri, choice.fileName,
                choice.selectionKey.ifEmpty { null },
            )
            subtitleKey = null
            if (state.track?.uri == track.uri) loadSubtitle(track, force = true)
        }
    }

    /**
     * 点选未下载的在线来源：强制下载（绕过失败冷却），就绪后按手动字幕
     * 记住并套用；失败提示一次，菜单里保留失败原因可重试。
     */
    fun useOnlineSubSource(choice: com.nlhaiuy.asplayer.core.SubpackChoice) {
        val track = state.track ?: return
        val kind = choice.onlineKind ?: return
        val appliedKeyAtClick = subtitleKey
        scope.launch {
            val ok = downloadOnline(track, kind, true)
            val found = if (ok) {
                withContext(Dispatchers.IO) { onlineLookup(track, kind) }
            } else {
                null
            }
            if (found == null) {
                setMessage(app.getString(R.string.playback_controller_found_1, app.getString(kind.labelRes)))
                loadSubtitleChoices()
                return@launch
            }
            if (state.track?.uri != track.uri) return@launch
            // 下载期间用户改选了别的字幕：不覆盖他的选择（下载已落缓存，菜单可选）
            if (subtitleKey != appliedKeyAtClick) return@launch
            store.saveManualSubtitleNow(track.uri, found.uri, found.fileName, found.selectionKey)
            subtitleKey = null
            loadSubtitle(track, force = true)
        }
    }

    fun loadManualSubtitle(uri: Uri) {
        val track = state.track ?: return
        persistRead(uri)
        val name = runCatching {
            app.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: "subtitle.vtt"
        scope.launch {
            store.saveManualSubtitleNow(
                track.uri, uri.toString(), name,
                SubtitleSelection.manualKey(uri.toString()),
            )
            subtitleKey = null
            if (state.track?.uri == track.uri) loadSubtitle(track, force = true)
        }
    }

    /** 正值表示字幕提前显示。 */
    fun adjustLyricOffset(deltaMs: Long) {
        val track = state.track ?: return
        val offset = _uiState.value.lyricOffset + deltaMs
        _uiState.update { it.copy(lyricOffset = offset) }
        store.saveLyricOffset(track.uri, offset)
    }
}
