package com.nlhaiuy.asplayer.data

import android.content.Context
import com.nlhaiuy.asplayer.WorkItem
import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.AudioHeader
import com.nlhaiuy.asplayer.core.Extra
import com.nlhaiuy.asplayer.core.ExtraKind
import com.nlhaiuy.asplayer.core.Files
import com.nlhaiuy.asplayer.core.LibraryBuilder
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.core.Track
import com.nlhaiuy.asplayer.core.WorkInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import java.io.File

data class Snapshot(val tracks: List<Track> = emptyList(), val extras: List<Extra> = emptyList()) {
    val byUri: Map<String, Track> by lazy { tracks.associateBy { it.uri } }
}

/** 本地库增量写入的纯逻辑：只写变化行、删失效行，单测直接覆盖。 */
object LocalSnapshotDiff {
    fun changedTracks(old: List<LocalTrackRow>, new: List<LocalTrackRow>): List<LocalTrackRow> {
        val byUri = old.associateBy { it.uri }
        return new.filter { byUri[it.uri] != it }
    }
    fun deletedTracks(old: List<LocalTrackRow>, new: List<LocalTrackRow>): List<String> {
        val keep = new.mapTo(HashSet()) { it.uri }
        return old.map { it.uri }.filter { it !in keep }
    }
    fun changedExtras(old: List<LocalExtraRow>, new: List<LocalExtraRow>): List<LocalExtraRow> {
        val byUri = old.associateBy { it.uri }
        return new.filter { byUri[it.uri] != it }
    }
    fun deletedExtras(old: List<LocalExtraRow>, new: List<LocalExtraRow>): List<String> {
        val keep = new.mapTo(HashSet()) { it.uri }
        return old.map { it.uri }.filter { it !in keep }
    }
}

/** 本地文件、手动设置和联网资料合成的界面目录。 */
data class LibraryCatalog(
    val works: List<WorkItem> = emptyList(),
    val workByTrack: Map<String, WorkItem> = emptyMap(),
    val trackCovers: Map<String, String> = emptyMap(),
)

/**
 * 本地库的单一数据源：扫描快照、作品目录、根目录、已听/最近播放、本地收藏、
 * 各作品的资料语言。界面和播放服务共享同一份状态（StateFlow）。
 * 正在播放的在线曲目也登记在这里，通知栏/播放页据此找封面与所属作品。
 */
class LibraryRepository(
    private val context: Context,
    private val store: Store,
    private val scanner: Scanner,
    private val workInfo: WorkInfoRepository,
    private val db: OnlineDb,
) {
    val snapshot = MutableStateFlow(Snapshot())

    private val _catalog = MutableStateFlow(LibraryCatalog())
    val catalog: StateFlow<LibraryCatalog> = _catalog.asStateFlow()

    /** 启动加载中：先读缓存让界面尽快可用，扫描随后进行。 */
    private val _loading = MutableStateFlow(true)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    fun setLoading(value: Boolean) {
        _loading.value = value
    }

    private val _roots = MutableStateFlow(store.roots)
    val roots: StateFlow<Set<String>> = _roots.asStateFlow()

    fun setRoots(value: Set<String>) {
        _roots.value = value
        store.roots = value
    }

    // 进度/已听/最近播放来自 PlaybackStateStore 镜像（冷启动治本）：
    // 后台载入完成即整份刷新，写操作经镜像立即反映，不再靠 refreshProgress 重读
    private val _finished = MutableStateFlow(store.finishedSet())
    val finished: StateFlow<Set<String>> = _finished.asStateFlow()

    private val _playedAt = MutableStateFlow(store.playedTimes())
    val playedAt: StateFlow<Map<String, Long>> = _playedAt.asStateFlow()

    private val _positions = MutableStateFlow(store.positions())
    val positions: StateFlow<Map<String, Long>> = _positions.asStateFlow()

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            store.playbackState.state.collect { state ->
                _finished.value = state.finished
                _playedAt.value = state.played
                _positions.value = state.positions
            }
        }
    }

    private val _lastTrack = MutableStateFlow(store.lastTrack)
    val lastTrack: StateFlow<String?> = _lastTrack.asStateFlow()

    /** 每部作品自己的上次曲目（作品 key → 曲目 uri），继续收听按它选曲。 */
    private val _workLastTracks = MutableStateFlow(store.workLastTracks())
    val workLastTracks: StateFlow<Map<String, String>> = _workLastTracks.asStateFlow()

    /** 换曲、回前台时刷新上次曲目（进度/已听/最近播放经镜像流自动跟随）。 */
    fun refreshProgress() {
        _lastTrack.value = store.lastTrack
        _workLastTracks.value = store.workLastTracks()
    }

    /** 清历史：最近播放、进度、已听一并清，界面状态当场归零。 */
    fun clearHistory() {
        store.clearHistory()
        _playedAt.value = emptyMap()
        _positions.value = emptyMap()
        _finished.value = emptySet()
        _workLastTracks.value = emptyMap()
    }

    /** 收藏的本地作品 key。 */
    private val _localFavorites = MutableStateFlow(
        runCatching { AppJson.decodeFromString<List<String>>(store.localFavorites).toSet() }
            .getOrDefault(emptySet())
    )
    val localFavorites: StateFlow<Set<String>> = _localFavorites.asStateFlow()

    fun toggleLocalFavorite(key: String) {
        _localFavorites.update { if (key in it) it - key else it + key }
        store.localFavorites = AppJson.encodeToString(_localFavorites.value.toList())
    }

    /** 各作品单独选择的资料语言。 */
    private val _locales = MutableStateFlow(store.locales())
    val locales: StateFlow<Map<String, String>> = _locales.asStateFlow()

    fun localeOf(code: String, default: String): String = _locales.value[code] ?: default

    fun saveLocale(code: String, locale: String) {
        store.saveLocale(code, locale)
        _locales.value = store.locales()
    }

    /** 文件夹选择器上次停留的位置。 */
    var pickerDir: String?
        get() = store.pickerDir
        set(value) { store.pickerDir = value }

    /** 字幕文件选择器上次停留的位置。 */
    var subtitlePickerDir: String?
        get() = store.subtitlePickerDir
        set(value) { store.subtitlePickerDir = value }

    /** 同一批文件换了地址（旧地址 → 新地址）：播放队列据此搬家。 */
    private val _queueRelocations = MutableSharedFlow<Map<String, String>>(extraBufferCapacity = 1)
    val queueRelocations: SharedFlow<Map<String, String>> = _queueRelocations.asSharedFlow()

    /** 把进度、已听、字幕设置和队列带到新地址，并通知播放层更新队列。 */
    fun migrate(moved: Map<String, String>) {
        store.migrate(moved)
        refreshProgress()
        if (moved.isNotEmpty()) _queueRelocations.tryEmit(moved)
    }

    // ---- 曲目登记（本地 + 在线） ----

    /** 正在播放或排队的在线曲目，不写入资料库。 */
    private val online = java.util.concurrent.ConcurrentHashMap<String, Track>()

    /** 网页站点的曲目地址 → 封面，通知栏和播放页用。 */
    private val siteCovers = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** 网页站点的曲目地址 → 所属站点与作品，播放页的“作品页”按钮用。 */
    private val sitePosts = java.util.concurrent.ConcurrentHashMap<String, Pair<String, SitePost>>()

    fun register(tracks: List<Track>) = tracks.forEach {
        online[it.mediaId] = it
        if (it.clipStartMs < 0) online[it.uri] = it
    }

    fun registerSiteTrack(uri: String, cover: String?, siteKey: String, post: SitePost) {
        cover?.let { siteCovers[uri] = it }
        sitePosts[uri] = siteKey to post
    }

    fun sitePost(uri: String): Pair<String, SitePost>? = sitePosts[uri] ?: sitePosts[uri.substringBefore("#chapter=")]

    fun find(uri: String): Track? = snapshot.value.byUri[uri] ?: online[uri]

    fun workOf(uri: String): WorkItem? = _catalog.value.workByTrack[uri]

    fun coverOf(uri: String): String? =
        _catalog.value.trackCovers[uri] ?: siteCovers[uri] ?: siteCovers[uri.substringBefore("#chapter=")]
            ?: find(uri)?.takeIf { it.uri.startsWith("http") }?.embeddedCover

    fun work(key: String): WorkItem? = _catalog.value.works.firstOrNull { it.key == key }

    // ---- 快照存取与扫描 ----

    private var loaded = false

    /** 旧版扫描快照文件：不再读取，Room 有数据或扫描成功后删除。 */
    private fun legacyFiles() = listOf(File(context.filesDir, "library.json"), File(context.filesDir, "library.tmp"))

    private fun deleteLegacy() = legacyFiles().forEach { runCatching { it.delete() } }

    /**
     * 从 Room 读本地库。旧 library.json 不导入：Room 为空时返回空快照，
     * 由启动流程按已保存文件夹自动重扫填充。
     */
    suspend fun load(): Snapshot {
        if (loaded) return snapshot.value
        val dao = db.localDao()
        val result = Snapshot(
            dao.tracks().mapNotNull { it.toTrack() }.filter { it.uri.isNotBlank() },
            dao.extras().mapNotNull { it.toExtra() }.filter { it.uri.isNotBlank() },
        )
        loaded = true
        snapshot.value = result
        if (result.tracks.isNotEmpty()) deleteLegacy()
        return result
    }

    /** 增量写入 Room：只写变化行、删失效行；成功后删除旧快照文件。 */
    suspend fun save(value: Snapshot) {
        val dao = db.localDao()
        val newTracks = value.tracks.filter { it.uri.isNotBlank() }.distinctBy { it.uri }.map(LocalTrackRow::of)
        val newExtras = value.extras.filter { it.uri.isNotBlank() }.distinctBy { it.uri }.map(LocalExtraRow::of)
        db.useWriterConnection { it.immediateTransaction {
            val oldTracks = dao.tracks()
            val oldExtras = dao.extras()
            LocalSnapshotDiff.changedTracks(oldTracks, newTracks).chunked(400).forEach { dao.putTracks(it) }
            LocalSnapshotDiff.changedExtras(oldExtras, newExtras).chunked(400).forEach { dao.putExtras(it) }
            LocalSnapshotDiff.deletedTracks(oldTracks, newTracks).chunked(400).forEach { dao.deleteTracks(it) }
            LocalSnapshotDiff.deletedExtras(oldExtras, newExtras).chunked(400).forEach { dao.deleteExtras(it) }
        } }
        loaded = true
        snapshot.value = value
        deleteLegacy()
        // 扫描落库后回收失效记录（搬移迁移在扫描前已完成，不会误删新地址）
        val validUris = value.tracks.map { it.uri }.toSet()
        val validWorkKeys = value.tracks.map { it.workKey }.toSet()
        store.pruneStale(validUris, validWorkKeys)
        _positions.value = _positions.value.filterKeys {
            !(it.startsWith("file:") || it.startsWith("content:")) || it in validUris
        }
        _finished.value = _finished.value.filter {
            !(it.startsWith("file:") || it.startsWith("content:")) || it in validUris
        }.toSet()
        _playedAt.value = _playedAt.value.filterKeys { it in validWorkKeys }
        _workLastTracks.value = _workLastTracks.value.filter { (workKey, uri) ->
            workKey in validWorkKeys &&
                (!(uri.startsWith("file:") || uri.startsWith("content:")) || uri in validUris)
        }
    }

    /** 扫描根目录；须在后台线程调用。 */
    fun scan(roots: Collection<String>, previous: Snapshot): ScanResult =
        scanner.scan(context, roots, previous)

    fun readText(uri: String): String? = scanner.readText(context, uri)

    /** pdf 备成本地文件（PdfRenderer 用），须在后台线程调用。 */
    fun pdfFile(uri: String): java.io.File? = scanner.pdfFile(context, uri)

    fun header(uri: String): AudioHeader? = scanner.header(context, uri)

    // ---- 目录合成与联网资料 ----

    /** 把本地文件、手动设置和联网资料合成界面目录；须在后台线程调用。 */
    fun buildCatalog(source: Snapshot, locale: (String) -> String): LibraryCatalog {
        val built = LibraryBuilder.works(source.tracks, source.extras)
        // 手动绑定/封面一次读出（审计 19）：逐作品查 prefs 是 O(作品×键数) 线性扫描
        val boundCodes = store.boundCodes()
        val customCovers = store.customCovers()
        val codes = built.associate { it.key to (boundCodes[it.key] ?: it.code) }
        val known = codes.values.filterNotNull().distinct()
        val infos = workInfo.cachedAll(context, known, locale)
        val onlineCovers = workInfo.covers(context, known)
        val images = source.extras.filter { it.kind == ExtraKind.IMAGE }.groupBy { it.folderPath }
        val byTrack = HashMap<String, WorkItem>()
        val covers = HashMap<String, String>()
        val items = built.map { work ->
            val code = codes[work.key]
            val local: List<Extra> = work.images.ifEmpty {
                // 音频在子目录、图片在上级目录的常见结构
                images[work.tracks.first().folderPath.substringBeforeLast('/', "")].orEmpty()
            }
            val custom = customCovers[work.key]
            val chosen = custom
                ?: local.firstOrNull { Files.isNamedCover(it.name) }?.uri
                ?: code?.let(onlineCovers::get)
            val cover = chosen
                ?: Files.pickCover(local.map { it.name })?.let { name -> local.first { it.name == name }.uri }
                ?: work.tracks.firstNotNullOfOrNull { it.embeddedCover }
            val item = WorkItem(work, code, code?.let(infos::get), cover, custom != null)
            work.tracks.forEach { track ->
                byTrack[track.uri] = item
                (chosen ?: track.embeddedCover ?: cover)?.let { covers[track.uri] = it }
            }
            item
        }
        val catalog = LibraryCatalog(items, byTrack, covers)
        _catalog.value = catalog
        return catalog
    }

    fun needsFetch(code: String, locale: String): Boolean = workInfo.needsFetch(context, code, locale)

    /** 批量判定待补资料的 code（审计 19，一次 IN 查询 + 一次目录列举）。 */
    fun needsFetchAll(codes: Collection<String>, localeOf: (String) -> String): List<String> =
        workInfo.needsFetchAll(context, codes, localeOf)

    fun fetchInfo(code: String, locale: String): WorkInfoRepository.Result =
        workInfo.fetch(context, code, locale)

    fun forgetInfo(code: String) = workInfo.forget(context, code)

    fun saveBoundCode(workKey: String, code: String?) = store.saveBoundCode(workKey, code)

    fun saveCustomCover(workKey: String, uri: String?) = store.saveCustomCover(workKey, uri)
}
