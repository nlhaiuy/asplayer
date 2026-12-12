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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.io.File

data class Snapshot(val tracks: List<Track> = emptyList(), val extras: List<Extra> = emptyList()) {
    val byUri: Map<String, Track> by lazy { tracks.associateBy { it.uri } }
}

/** library.json 的存档结构（与旧版字段一致，旧缓存可直接读）。 */
@Serializable
private data class SnapshotDto(val tracks: List<Track> = emptyList(), val extras: List<Extra> = emptyList())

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

    private val _finished = MutableStateFlow(store.finishedSet())
    val finished: StateFlow<Set<String>> = _finished.asStateFlow()

    private val _playedAt = MutableStateFlow(store.playedTimes())
    val playedAt: StateFlow<Map<String, Long>> = _playedAt.asStateFlow()

    /** 换曲、回前台时刷新已听与最近播放。 */
    fun refreshProgress() {
        _finished.value = store.finishedSet()
        _playedAt.value = store.playedTimes()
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

    fun register(tracks: List<Track>) = tracks.forEach { online[it.uri] = it }

    fun registerSiteTrack(uri: String, cover: String?, siteKey: String, post: SitePost) {
        cover?.let { siteCovers[uri] = it }
        sitePosts[uri] = siteKey to post
    }

    fun sitePost(uri: String): Pair<String, SitePost>? = sitePosts[uri]

    fun find(uri: String): Track? = snapshot.value.byUri[uri] ?: online[uri]

    fun workOf(uri: String): WorkItem? = _catalog.value.workByTrack[uri]

    fun coverOf(uri: String): String? =
        _catalog.value.trackCovers[uri] ?: siteCovers[uri]
            ?: find(uri)?.takeIf { it.uri.startsWith("http") }?.embeddedCover

    fun work(key: String): WorkItem? = _catalog.value.works.firstOrNull { it.key == key }

    // ---- 快照存取与扫描 ----

    private var loaded = false

    private fun file() = File(context.filesDir, "library.json")

    /** 读缓存快照；须在后台线程调用。 */
    @Synchronized
    fun load(): Snapshot {
        if (loaded) return snapshot.value
        val result = runCatching {
            val dto = AppJson.decodeFromString<SnapshotDto>(file().readText())
            Snapshot(dto.tracks.filter { it.uri.isNotBlank() }, dto.extras.filter { it.uri.isNotBlank() })
        }.getOrDefault(Snapshot())
        loaded = true
        snapshot.value = result
        return result
    }

    /** 保存快照；须在后台线程调用。 */
    @Synchronized
    fun save(value: Snapshot) {
        loaded = true
        snapshot.value = value
        runCatching {
            val text = AppJson.encodeToString(SnapshotDto.serializer(), SnapshotDto(value.tracks, value.extras))
            // 先写临时文件，避免中途被杀导致缓存损坏
            val temp = File(context.filesDir, "library.tmp")
            temp.writeText(text)
            temp.renameTo(file())
        }
    }

    /** 扫描根目录；须在后台线程调用。 */
    fun scan(roots: Collection<String>, previous: Snapshot): Snapshot =
        scanner.scan(context, roots, previous)

    fun readText(uri: String): String? = scanner.readText(context, uri)

    fun header(uri: String): AudioHeader? = scanner.header(context, uri)

    // ---- 目录合成与联网资料 ----

    /** 把本地文件、手动设置和联网资料合成界面目录；须在后台线程调用。 */
    fun buildCatalog(source: Snapshot, locale: (String) -> String, onlineInfo: Boolean): LibraryCatalog {
        val built = LibraryBuilder.works(source.tracks, source.extras)
        val codes = built.associate { it.key to (store.boundCode(it.key) ?: it.code) }
        val known = codes.values.filterNotNull().distinct()
        val infos = if (onlineInfo) workInfo.cachedAll(context, known, locale) else emptyMap()
        val onlineCovers = if (onlineInfo) workInfo.covers(context, known) else emptyMap()
        val images = source.extras.filter { it.kind == ExtraKind.IMAGE }.groupBy { it.folderPath }
        val byTrack = HashMap<String, WorkItem>()
        val covers = HashMap<String, String>()
        val items = built.map { work ->
            val code = codes[work.key]
            val local: List<Extra> = work.images.ifEmpty {
                // 音频在子目录、图片在上级目录的常见结构
                images[work.tracks.first().folderPath.substringBeforeLast('/', "")].orEmpty()
            }
            val custom = store.customCover(work.key)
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

    fun fetchInfo(code: String, locale: String): WorkInfoRepository.Result =
        workInfo.fetch(context, code, locale)

    fun forgetInfo(code: String) = workInfo.forget(context, code)

    fun saveBoundCode(workKey: String, code: String?) = store.saveBoundCode(workKey, code)

    fun saveCustomCover(workKey: String, uri: String?) = store.saveCustomCover(workKey, uri)
}
