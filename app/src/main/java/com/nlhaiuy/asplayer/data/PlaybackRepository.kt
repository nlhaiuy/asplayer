package com.nlhaiuy.asplayer.data

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.session.MediaController
import com.nlhaiuy.asplayer.PlaybackController
import com.nlhaiuy.asplayer.PlaybackUiState
import com.nlhaiuy.asplayer.PlayerState
import com.nlhaiuy.asplayer.WorkItem
import com.nlhaiuy.asplayer.core.OnlineGroup
import com.nlhaiuy.asplayer.core.Resume
import com.nlhaiuy.asplayer.core.OnlineTracks
import com.nlhaiuy.asplayer.core.OnlineWork
import com.nlhaiuy.asplayer.core.SiteDetail
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.core.Track
import com.nlhaiuy.asplayer.core.WorkCode
import com.nlhaiuy.asplayer.playback.SleepMode
import com.nlhaiuy.asplayer.update.ReleaseClient
import com.nlhaiuy.asplayer.update.UpdateManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 播放的单一数据源：MediaController 状态、队列恢复（本地/在线）、
 * 从各浏览页面发起播放的入口，以及应用更新。PlaybackViewModel 只转发事件，
 * Online/LibraryViewModel 经这里播放，不互相引用。
 */
class PlaybackRepository(
    private val app: Application,
    private val store: Store,
    private val library: LibraryRepository,
    private val online: OnlineRepository,
    private val settings: SettingsRepository,
    scanner: Scanner,
    releaseClient: ReleaseClient,
    private val scope: CoroutineScope,
    private val subpacks: SubpackRepository,
) {
    /** 本地字幕包状态与操作（设置页用）。 */
    val subpackState get() = subpacks.state
    fun importSubpacks(files: List<java.io.File>) = subpacks.import(files)
    fun deleteSubpack(id: Long) = subpacks.deletePack(id)
    fun deleteAllSubpacks() = subpacks.deleteAllPacks()
    fun subpackSources(code: String) = subpacks.sourcesFor(code)

    /** 在线字幕源状态与操作（设置页/徽标/筛选/详情预下载用）。 */
    val onlineSubState get() = subpacks.onlineState
    fun setOnlineSubtitlesEnabled(enabled: Boolean) =
        settings.update { it.copy(onlineSubtitles = enabled) }
    fun refreshOnlineSubs() = subpacks.refreshOnlineNow()
    fun clearOnlineSubCache() = subpacks.clearOnlineCache()
    fun ensureOnlineSubsFresh() = subpacks.ensureOnlineFresh()
    fun prefetchOnlineSub(code: String, siteHasSubtitle: Boolean) =
        subpacks.prefetchOnline(code, siteHasSubtitle)

    fun setMessage(value: String?) = controller.setMessage(value)

    private fun isAsmrTrack(track: Track): Boolean =
        library.sitePost(track.uri) == null && track.uri.startsWith("http")

    private val controller = PlaybackController(
        app, scope, store, library, scanner, online.client,
        mediaItem = ::mediaItem,
        onTrackChangedExtra = { library.refreshProgress() },
        onControllerReady = { restoreQueue() },
        persistRead = ::persistRead,
        // 字幕包与在线字幕源只在 ASMRONE 分区生效：站点曲目（sitePost 有记录）不查
        subpackLookup = { track ->
            if (isAsmrTrack(track)) subpacks.bestCached(track) else null
        },
        subpackChoices = { track ->
            if (isAsmrTrack(track)) {
                subpacks.choices(track)
            } else {
                emptyList<com.nlhaiuy.asplayer.core.SubpackChoice>() to null
            }
        },
        onlineSubChoices = { track ->
            if (isAsmrTrack(track)) subpacks.onlineChoices(track) else emptyList()
        },
        pendingOnlineKind = { track ->
            if (isAsmrTrack(track)) subpacks.pendingOnlineKind(track) else null
        },
        downloadOnline = { track, kind, force ->
            val code = track.code
            code != null && subpacks.ensureOnline(code, kind, force)
        },
        onlineLookup = { track, kind ->
            if (isAsmrTrack(track)) subpacks.cachedOnlineLookup(track, kind) else null
        },
    )

    val uiState: StateFlow<PlaybackUiState> = controller.uiState
    val state: PlayerState get() = controller.state

    val updates = UpdateManager(releaseClient, app, scope, store) { state.playing }

    /** 文件换地址后待搬的队列：扫描完成、新快照就绪后再搬一次。 */
    private var pendingMoved: Map<String, String> = emptyMap()

    init {
        scope.launch {
            library.queueRelocations.collect {
                pendingMoved = it
                if (relocateQueue(it)) pendingMoved = emptyMap()
            }
        }
    }

    /** 扫描完成后调用：把队列搬到文件的新地址。 */
    fun relocatePending() {
        if (pendingMoved.isNotEmpty() && relocateQueue(pendingMoved)) pendingMoved = emptyMap()
    }

    fun onForeground() {
        library.refreshProgress()
        updates.onForeground()
    }

    fun onBackground() {
        updates.onBackground()
    }

    private fun persistRead(uri: Uri) {
        runCatching {
            app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    // ---- MediaItem 组装与队列恢复 ----

    private fun mediaItem(track: Track): MediaItem {
        val item = library.workOf(track.uri)
        return MediaItem.Builder()
            .setMediaId(track.mediaId)
            .setUri(track.uri)
            // EMOE 的 HLS 端点 /api/online/hls/{id}/{序号} 没有 .m3u8 后缀，
            // 不显式给 mime 会被当普通文件解析而播不了（ASMR18 来源）
            .apply {
                if (track.uri.contains(".m3u8") || track.uri.contains("/api/online/hls/")) {
                    setMimeType(MimeTypes.APPLICATION_M3U8)
                }
            }
            .apply {
                if (track.clipStartMs >= 0) {
                    setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(track.clipStartMs)
                            .apply { if (track.clipEndMs > track.clipStartMs) setEndPositionMs(track.clipEndMs) }
                            .build()
                    )
                }
            }
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(item?.voices?.joinToString("、")?.takeIf { it.isNotEmpty() } ?: item?.circle ?: track.artist)
                    .setAlbumTitle(item?.title ?: track.album)
                    .setArtworkUri(library.coverOf(track.uri)?.let(Uri::parse))
                    .build()
            )
            .build()
    }

    private fun startPosition(uri: String) = controller.startPosition(uri)

    /** 同一批文件换了地址后，把正在播放的队列搬过去。 */
    private fun relocateQueue(moved: Map<String, String>): Boolean {
        val c = controller.controller ?: return false
        if (moved.isEmpty() || c.mediaItemCount == 0) return true
        val ids = List(c.mediaItemCount) { c.getMediaItemAt(it).mediaId }
        if (ids.none { it in moved }) return true
        val current = c.currentMediaItem?.mediaId?.let { moved[it] ?: it }
        val position = c.currentPosition
        val list = ids.mapNotNull { library.snapshot.value.byUri[moved[it] ?: it] }
        if (list.isEmpty()) return false
        c.setMediaItems(list.map(::mediaItem), list.indexOfFirst { it.uri == current }.coerceAtLeast(0), position)
        c.prepare()
        return true
    }

    /** 启动后恢复上次队列：本地文件直接接上，在线作品重新取目录。 */
    fun restoreQueue() {
        val c = controller.controller ?: return
        // 播放状态未载入时位置是空镜像：等载入后重试，不以 0 起播覆盖旧进度
        if (!store.playbackState.loaded) {
            scope.launch {
                store.playbackState.awaitLoaded()
                restoreQueue()
            }
            return
        }
        if (c.mediaItemCount > 0) {
            controller.markRestoreSettled(c.currentMediaItem?.mediaId)
            return
        }
        // 本地库还没载入：队列是否可恢复未知，不落定，等载入后再次调用
        if (library.loading.value) return
        val list = store.queue.mapNotNull { library.snapshot.value.byUri[it] }
        if (list.isEmpty()) {
            restoreOnline()
            return
        }
        // 权限被收回时先不恢复队列，否则一启动就报错；本进程确认无恢复队列，落定
        if (list.any { it.uri.startsWith("file:") } && !Storage.hasAccess(app)) {
            controller.markRestoreSettled()
            return
        }
        val found = list.indexOfFirst { it.uri == store.lastTrack }
        val index = found.coerceAtLeast(0)
        // 上次曲目已删：从第一首开头播，不带它的旧进度
        c.setMediaItems(list.map(::mediaItem), index, if (found >= 0) startPosition(list[index].uri) else 0L)
        c.setPlaybackSpeed(store.speed)
        c.prepare()
        controller.markRestoreSettled(list[index].mediaId)
    }

    private var restoreJob: Job? = null

    /** 上次听的是在线作品：重新取一次目录，把队列接回上次的曲目与位置。 */
    private fun restoreOnline() {
        if (restoreJob?.isActive == true) return
        if (!online.hasOnlineQueue()) {
            controller.markRestoreSettled()
            return
        }
        val resume = online.resume()
        if (resume == null) {
            controller.markRestoreSettled()
            return
        }
        val (work, path) = resume
        restoreJob = scope.launch {
            store.playbackState.awaitLoaded()
            var restoredMediaId: String? = null
            try {
                val groups = withContext(Dispatchers.IO) {
                    OnlineTracks.groups(work, online.client.tracks(work.id), online.client.cover(work.id))
                }
                val group = groups.firstOrNull { it.path == path } ?: return@launch
                val c: MediaController = controller.controller ?: return@launch
                if (c.mediaItemCount > 0) return@launch
                library.register(group.tracks)
                val found = group.tracks.indexOfFirst { it.uri == store.lastTrack }
                val index = found.coerceAtLeast(0)
                store.queue = group.tracks.map { it.uri }
                c.setMediaItems(group.tracks.map(::mediaItem), index, if (found >= 0) startPosition(group.tracks[index].uri) else 0L)
                c.setPlaybackSpeed(store.speed)
                c.prepare()
                restoredMediaId = group.tracks[index].mediaId
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            } finally {
                // 在线恢复成功/无此组/失败都落定：成功等曲目快照确认后发布，
                // 失败曲目仍空即确认无播放，冷启动持久化封面色此时才允许回退
                controller.markRestoreSettled(restoredMediaId)
            }
        }
    }

    // ---- 从浏览页面发起播放 ----

    fun play(list: List<Track>, index: Int, startMs: Long? = null) = controller.play(list, index, startMs)

    fun shufflePlay(list: List<Track>) = controller.shufflePlay(list)

    /**
     * 继续收听本地作品：按该作品自己的上次曲目记录选曲（多文件夹时定版本），
     * 无记录才以全局上次曲目（在组内时）为种子，再回退有进度/未听完的第一首。
     * 记录所在版本全听完则从该版本第一首重播（进度归零起播）。
     */
    fun resumeWork(item: WorkItem) {
        if (!store.playbackState.loaded) {
            scope.launch {
                store.playbackState.awaitLoaded()
                resumeWork(item)
            }
            return
        }
        val list = item.work.tracks
        val finished = store.finishedSet()
        val index = Resume.resumeIndex(
            list, store.workLastTrack(item.key) ?: store.lastTrack, store::position, finished,
        )
        if (index < 0) return
        // 只排当前版本目录，避免 mp3 / wav 两版接连播放；
        // 同文件夹多格式同名混排时再按格式拆，只排当前格式那组
        val sameFolder = list.filter { it.folderPath == list[index].folderPath }
        val split = com.nlhaiuy.asplayer.core.FileTree.formatSplit(sameFolder.map { it.fileName })
        val folder = if (split == null) sameFolder else {
            val ext = list[index].fileName.substringAfterLast('.', "").lowercase()
            split[ext]?.map { sameFolder[it] } ?: sameFolder
        }
        val replay = folder.all { it.uri in finished }
        play(folder, folder.indexOf(list[index]), if (replay) 0L else null)
    }

    fun playOnline(work: OnlineWork?, group: OnlineGroup, index: Int) {
        library.register(group.tracks)
        work?.let { online.saveResume(it, group.path) }
        play(group.tracks, index)
    }

    /**
     * 播放网页站点的作品。单音频带章节时队列就是章节目录：一章一个队列项，
     * 同一地址按 Media3 ClippingConfiguration 裁剪起止，下一首/上一首即下一章/上一章；
     * [startSeconds] 落在哪章就从哪章开头播。没有可播放音频返回 false。
     */
    fun playSite(siteKey: String, post: SitePost, detail: SiteDetail, startSeconds: Int = 0, chinese: Boolean = false, startIndex: Int = 0): Boolean {
        if (detail.streams.isEmpty()) return false
        val folder = detail.code ?: post.key
        detail.streams.forEach { library.registerSiteTrack(it.url, detail.cover, siteKey, post) }
        if (detail.streams.size == 1 && detail.chapters.isNotEmpty()) {
            val stream = detail.streams.single()
            val chapters = detail.chapters.sortedBy { it.startSeconds }
            val tracks = chapters.mapIndexed { i, chapter ->
                Track(
                    uri = stream.url,
                    fileName = stream.url.substringAfterLast('/'),
                    folderPath = folder,
                    title = if (chinese) chapter.titleAlt ?: chapter.title else chapter.title,
                    artist = detail.artist,
                    album = detail.title,
                    trackNo = i + 1,
                    clipStartMs = chapter.startSeconds * 1000L,
                    clipEndMs = chapters.getOrNull(i + 1)?.let { it.startSeconds * 1000L } ?: -1,
                    subtitleUri = stream.subtitleUrl,
                    subtitleName = stream.subtitleName,
                )
            }
            library.register(tracks)
            val index = chapters.indexOfLast { it.startSeconds <= startSeconds }.coerceAtLeast(0)
            play(tracks, index, startMs = 0)
            return true
        }
        // 文件树站点（EMOE）每套版本独立队列：只排起点所在文件夹，不把 mp3/wav/SEcut 串播；
        // 章节型站点 streams 同夹或无夹，队列仍是全部。
        val start = startIndex.coerceIn(0, detail.streams.lastIndex)
        val queueStreams = if (detail.streams.map { it.folder }.distinct().size > 1) {
            detail.streams.filter { it.folder == detail.streams[start].folder }
        } else detail.streams
        val queueIndex = queueStreams.indexOf(detail.streams[start]).coerceAtLeast(0)
        val tracks = queueStreams.mapIndexed { i, stream ->
            val suffix = stream.label.ifEmpty { "${i + 1}" }
            Track(
                uri = stream.url,
                fileName = stream.url.substringAfterLast('/'),
                folderPath = folder,
                title = if (detail.streams.size == 1) detail.title else "${detail.title} $suffix",
                artist = detail.artist,
                album = detail.title,
                trackNo = i + 1,
                subtitleUri = stream.subtitleUrl,
                subtitleName = stream.subtitleName,
            )
        }
        library.register(tracks)
        play(tracks, queueIndex)
        if (startSeconds > 0) seekTo(startSeconds * 1000L)
        return true
    }

    /** 从正在播放的曲目回到所属作品页的目标：站点与作品标识，找不到返回 null。 */
    class OnlineTarget(val site: String, val workId: Long? = null, val postKey: String? = null, val post: SitePost? = null)

    fun onlineTargetOf(uri: String): OnlineTarget? {
        library.sitePost(uri)?.let { (key, post) ->
            return OnlineTarget(key, postKey = post.key, post = post)
        }
        val code = library.find(uri)?.let { WorkCode.find(it.folderPath) } ?: return null
        val id = code.filter { it.isDigit() }.toLongOrNull() ?: return null
        return OnlineTarget("asmr", workId = id)
    }

    // ---- 传输控制与字幕（转发 PlaybackController） ----

    fun playNext(track: Track) = controller.playNext(track)
    fun addToQueue(track: Track) = controller.addToQueue(track)
    fun playQueueItem(index: Int) = controller.playQueueItem(index)
    fun moveQueueItem(fromIndex: Int, toIndex: Int) = controller.moveQueueItem(fromIndex, toIndex)

    fun removeQueueItem(index: Int) = controller.removeQueueItem(index)
    fun stopAndClearQueue() = controller.stopAndClearQueue()
    fun trackByUri(uri: String): Track? = library.find(uri)
    fun toggle() = controller.toggle()
    fun seekTo(ms: Long) = controller.seekTo(ms)
    fun skip(seconds: Int) = controller.skip(seconds)
    fun next() = controller.next()
    fun previous() = controller.previous()
    fun cycleRepeat() = controller.cycleRepeat()
    fun toggleShuffle() = controller.toggleShuffle()
    fun setSpeed(speed: Float) = controller.setSpeed(speed)
    fun setSleepMinutes(minutes: Int) = controller.setSleepMinutes(minutes)
    fun setSleep(mode: SleepMode) = controller.setSleep(mode)
    fun cycleAbLoop() = controller.cycleAbLoop()
    fun loadOnlineSubtitles() = controller.loadOnlineSubtitles()
    fun loadSubtitleChoices() = controller.loadSubtitleChoices()
    fun useOnlineSubSource(choice: com.nlhaiuy.asplayer.core.SubpackChoice) =
        controller.useOnlineSubSource(choice)
    fun useOnlineSubtitle(name: String, url: String) = controller.useOnlineSubtitle(name, url)
    fun loadManualSubtitle(uri: Uri) = controller.loadManualSubtitle(uri)
    fun useSubpackSubtitle(choice: com.nlhaiuy.asplayer.core.SubpackChoice) =
        controller.useSubpackSubtitle(choice)
    fun adjustLyricOffset(deltaMs: Long) = controller.adjustLyricOffset(deltaMs)
}
