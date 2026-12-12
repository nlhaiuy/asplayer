package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.core.OnlineNode
import com.nlhaiuy.asplayer.core.Fields
import com.nlhaiuy.asplayer.core.SearchSyntax
import com.nlhaiuy.asplayer.core.CatalogItem
import com.nlhaiuy.asplayer.core.Favorite
import com.nlhaiuy.asplayer.data.JapaneseClient
import com.nlhaiuy.asplayer.data.SiteBrowse
import com.nlhaiuy.asplayer.data.Sites
import com.nlhaiuy.asplayer.core.SiteDetail
import com.nlhaiuy.asplayer.core.SiteQuery
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.data.FavoriteSync
import com.nlhaiuy.asplayer.core.Rules
import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.OnlineWorkDto
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import com.nlhaiuy.asplayer.core.OnlineFilters
import com.nlhaiuy.asplayer.data.OnlineException
import com.nlhaiuy.asplayer.core.OnlinePage
import com.nlhaiuy.asplayer.core.OnlineMarks
import com.nlhaiuy.asplayer.core.OnlinePlaylist
import kotlinx.coroutines.CancellationException
import com.nlhaiuy.asplayer.data.OnlineClient
import com.nlhaiuy.asplayer.core.OnlineTracks
import com.nlhaiuy.asplayer.core.OnlineGroup
import com.nlhaiuy.asplayer.core.OnlineWork
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.paging.cachedIn
import com.nlhaiuy.asplayer.data.decode
import androidx.paging.filter
import androidx.paging.map
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import com.nlhaiuy.asplayer.core.PROGRESS
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.nlhaiuy.asplayer.core.AudioHeader
import com.nlhaiuy.asplayer.core.Cue
import com.nlhaiuy.asplayer.core.DspSettings
import com.nlhaiuy.asplayer.core.Extra
import com.nlhaiuy.asplayer.core.ExtraKind
import com.nlhaiuy.asplayer.core.Files
import com.nlhaiuy.asplayer.core.LibraryBuilder
import com.nlhaiuy.asplayer.core.Subtitles
import com.nlhaiuy.asplayer.core.Text
import com.nlhaiuy.asplayer.core.Track
import com.nlhaiuy.asplayer.core.Work
import com.nlhaiuy.asplayer.core.WorkCode
import com.nlhaiuy.asplayer.core.WorkInfo
import com.nlhaiuy.asplayer.data.FloatingConfig
import com.nlhaiuy.asplayer.data.LibraryCatalog
import com.nlhaiuy.asplayer.data.LibraryRepository
import com.nlhaiuy.asplayer.data.Scanner
import com.nlhaiuy.asplayer.data.Storage
import com.nlhaiuy.asplayer.data.Settings
import com.nlhaiuy.asplayer.data.Snapshot
import com.nlhaiuy.asplayer.data.Store
import com.nlhaiuy.asplayer.data.WorkInfoRepository
import com.nlhaiuy.asplayer.playback.AbLoop
import com.nlhaiuy.asplayer.playback.PlaybackBus
import com.nlhaiuy.asplayer.playback.PlaybackService
import com.nlhaiuy.asplayer.playback.SleepMode
import com.nlhaiuy.asplayer.update.UpdateManager
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

/** 界面展示用的作品：本地文件加上 DLsite 资料。 */
data class WorkItem(
    val work: Work,
    val code: String?,
    val info: WorkInfo?,
    val cover: String?,
    val customCover: Boolean,
) {
    val key: String get() = work.key
    val title: String get() = info?.title ?: work.folderName
    val voices: List<String>
        get() = info?.voices?.takeIf { it.isNotEmpty() }
            ?: work.tracks.mapNotNull { it.artist }.distinct().take(4)
    val circle: String? get() = info?.circle ?: work.tracks.firstNotNullOfOrNull { it.albumArtist }
    val subtitle: String
        get() = listOfNotNull(circle, voices.joinToString("、").takeIf { it.isNotEmpty() })
            .distinct()
            .joinToString(" · ")
            .ifEmpty { "${work.tracks.size} 首" }
    val durationMs: Long get() = work.tracks.sumOf { it.durationMs }

    /** 支持多个词条（空格分隔），语法见 [SearchSyntax]。 */
    fun matches(query: String): Boolean {
        val terms = SearchSyntax.parse(query)
        if (terms.isEmpty()) return true
        return SearchSyntax.matches(
            terms,
            Fields(title, code, circle, voices, info?.tags.orEmpty(), listOfNotNull(work.folderName, info?.series)),
        )
    }
}

data class PlayerState(
    val track: Track? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val shuffle: Boolean = false,
    val speed: Float = 1f,
    val queueIndex: Int = 0,
)

/** 从正在播放的曲目回到所属作品页的目标，界面层据此入栈。 */
data class OnlineTarget(val site: String, val workId: Long? = null, val postKey: String? = null)

class PlayerViewModel(app: Application) : AndroidViewModel(app) {

    private val container = (app as AsplayerApp).container
    private val store = container.store
    val onlineClient = container.onlineClient
    val japaneseClient = container.japaneseClient
    val audioCache = container.audioCache
    val scanner = container.scanner
    private val library = container.library
    private val onlineRepo = container.online
    private val accountRepo = container.account
    private val favoritesRepo = container.favorites
    private val settingsRepo = container.settings
    private val playbackRepo = container.playback

    private var catalog by mutableStateOf(LibraryCatalog())
    val works: List<WorkItem> get() = catalog.works
    val tracks: List<Track> get() = library.snapshot.value.tracks.takeIf { catalog.works.isNotEmpty() }.orEmpty()

    var settings by mutableStateOf(settingsRepo.current)
        private set
    var loading by mutableStateOf(true)
        private set
    var scanning by mutableStateOf(false)
        private set
    var fetching by mutableStateOf(false)
        private set
    /** 各作品单独选择的资料语言。 */
    var locales by mutableStateOf(library.locales.value)
        private set

    fun localeOf(code: String) = library.localeOf(code, settings.infoLocale)

    // Repository 状态的 Compose 镜像（界面读这些，写入一律经 Repository）
    var roots by mutableStateOf(library.roots.value)
        private set
    var finished by mutableStateOf(library.finished.value)
        private set
    var playedAt by mutableStateOf(library.playedAt.value)
        private set
    var localFavorites by mutableStateOf(library.localFavorites.value)
        private set
    var account by mutableStateOf(accountRepo.current)
        private set
    var favorites by mutableStateOf(favoritesRepo.favorites.value)
        private set
    var seriesFavorites by mutableStateOf(favoritesRepo.seriesFavorites.value)
        private set
    var tileCovers by mutableStateOf(onlineRepo.tileCovers.value)
        private set
    private var playbackUi by mutableStateOf(PlaybackUiState())
    private var messageState by mutableStateOf<String?>(null)
    var message: String?
        get() = messageState
        set(value) { playbackRepo.setMessage(value) }
    private var fetchJob: Job? = null
    /** 系列里每一部的“哪里能看”（Repository 状态的镜像）。 */
    val seriesLookup = mutableStateMapOf<String, List<SeriesHit>>()

    init {
        // Repository 是单一数据源，这里把它们的 StateFlow 镜像成 Compose 状态供界面读。
        viewModelScope.launch { library.catalog.collect { catalog = it } }
        viewModelScope.launch { library.loading.collect { loading = it } }
        viewModelScope.launch { library.locales.collect { locales = it } }
        viewModelScope.launch { library.roots.collect { roots = it } }
        viewModelScope.launch { library.finished.collect { finished = it } }
        viewModelScope.launch { library.playedAt.collect { playedAt = it } }
        viewModelScope.launch { library.localFavorites.collect { localFavorites = it } }
        viewModelScope.launch { accountRepo.account.collect { account = it } }
        viewModelScope.launch { favoritesRepo.favorites.collect { favorites = it } }
        viewModelScope.launch { favoritesRepo.seriesFavorites.collect { seriesFavorites = it } }
        viewModelScope.launch { onlineRepo.tileCovers.collect { tileCovers = it } }
        viewModelScope.launch {
            onlineRepo.seriesLookup.collect { map ->
                seriesLookup.clear()
                map.forEach { (code, hits) -> seriesLookup[code] = hits.map { SeriesHit(it.code, it.siteKey, it.siteName, it.work, it.post) } }
            }
        }
        viewModelScope.launch { playbackRepo.uiState.collect { playbackUi = it } }
        viewModelScope.launch { playbackRepo.message.collect { messageState = it } }
        viewModelScope.launch {
            favoritesRepo.cloudRulesChanged.collect { filtersChanged ->
                if (filtersChanged) applyRulesChange()
            }
        }
        viewModelScope.launch {
            var previous: Settings? = null
            settingsRepo.settings.collect { new ->
                val old = previous
                previous = new
                settings = new
                if (old == null) return@collect
                if (new.onlineInfo != old.onlineInfo || new.infoLocale != old.infoLocale) {
                    fetchJob?.cancel()
                    fetching = false
                    launch {
                        rebuild().join()
                        fetchInfo()
                    }
                }
                if (new.autoScan && !old.autoScan && roots.isNotEmpty()) rescan()
            }
        }
    }

    // ---- 在线（asmr.one） ----

    var online by mutableStateOf(store.onlineMode)
        private set
    var onlineQuery by mutableStateOf("")
        private set
    var onlineOrder by mutableStateOf("release")
        private set
    var onlineSubtitleOnly by mutableStateOf(false)
        private set
    val onlineWorks = mutableStateListOf<OnlineWork>()
    var onlineTotal by mutableStateOf(0)
        private set
    var onlineLoading by mutableStateOf(false)
        private set
    var onlineError by mutableStateOf<String?>(null)
        private set
    /** 已打开过的在线作品缓存：详情目的地按 id 进入时先用缓存撑页面，返回上一部也不重新请求。 */
    private val onlineWorkCache = HashMap<Long, OnlineWork>()
    var onlineWork by mutableStateOf<OnlineWork?>(null)
        private set
    /** 作品文件里的插图，随文件树一起加载。 */
    var onlineImages by mutableStateOf<List<String>>(emptyList())
        private set
    var onlineGroups by mutableStateOf<List<OnlineGroup>?>(null)
        private set
    var onlineWorkError by mutableStateOf<String?>(null)
        private set

    /** 浏览来源：discover 发现 / favorites 收藏 / marks 收听标记 / lists 播放列表一览 / playlist 某个列表。 */
    var onlineSource by mutableStateOf("discover")
        private set
    var onlineFilters by mutableStateOf(OnlineFilters())
        private set
    var onlineProgress by mutableStateOf("marked")
        private set
    fun isFavorite(kind: String, name: String, id: String = "") = favoritesRepo.isFavorite(kind, name, id)
    fun toggleFavorite(kind: String, name: String, id: String = "") = favoritesRepo.toggleFavorite(kind, name, id)
    fun flushFavorites() = favoritesRepo.flushFavorites()
    private fun syncFavorites() = favoritesRepo.syncFavorites { loadCatalog() }
    private fun resolveFavorites() = favoritesRepo.resolveFavorites(onlineCatalog)

    /** 站内标签、声优、社团目录，登录后才取得到。 */
    var onlineCatalog by mutableStateOf<List<CatalogItem>?>(null)
        private set
    private var onlineCatalogJob: Job? = null

    fun loadCatalog() {
        if (onlineCatalog != null || account == null || onlineCatalogJob?.isActive == true) return
        onlineCatalogJob = viewModelScope.launch {
            onlineCatalog = runCatching { withContext(Dispatchers.IO) { onlineClient.catalog() } }.getOrNull()
            resolveFavorites()
        }
    }

    private fun onlineFields(work: OnlineWork) =
        Fields(work.title, work.code, work.circle, work.voices, work.tags)

    /** 屏蔽一个标签、声优或社团：写进全局黑名单，并立刻从当前列表里去掉。 */
    fun blockWord(kind: String, name: String) {
        updateSettings { it.copy(blockWords = SearchSyntax.append(it.blockWords, kind, name)) }
        rulesChanged()
        android.widget.Toast.makeText(getApplication(), "已屏蔽 $name，可在设置里修改", android.widget.Toast.LENGTH_SHORT).show()
    }

    /** 在设置里改了黑白名单：保存、同步到账号，并让所有站点的列表按新规则刷新。 */
    fun updateFilterWords(block: String, allow: String) {
        updateSettings { it.copy(blockWords = block.trim(), allowWords = allow.trim()) }
        rulesChanged()
        applyRulesChange()
    }

    private fun rulesChanged() = favoritesRepo.rulesChanged()

    private fun applyRulesChange() {
        onlineRepo.refilterBrowses()
        onlineReload()
    }

    /** 各收听状态下的作品数，显示在“进度”页签的标题后面。 */
    val progressCounts = mutableStateMapOf<String, Int>()
    private fun noteTileCover(source: String, id: Long?) = onlineRepo.noteTileCover(source, id)

    var onlinePlaylist by mutableStateOf<OnlinePlaylist?>(null)
        private set
    var playlists by mutableStateOf<List<OnlinePlaylist>?>(null)
        private set
    var playlistsError by mutableStateOf<String?>(null)
        private set
    /** DLsite 系列编号 → 系列里的全部作品，详情页的“系列”一栏用。 */
    val seriesWorks = mutableStateMapOf<String, List<WorkInfo>>()

    fun loadSeries(titleId: String, code: String) {
        if (titleId in seriesWorks) return
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { onlineRepo.seriesWorks(titleId, localeOf(code)) }
            if (list.isNotEmpty()) seriesWorks[titleId] = list
        }
    }

    /** 当前在线作品的 DLsite 资料，用来补剧本、插画等站内没有的信息。 */
    var onlineInfo by mutableStateOf<WorkInfo?>(null)
        private set
    var workMarks by mutableStateOf<OnlineMarks?>(null)
        private set
    private var favoriteId: String? = null
    private var workJob: Job? = null

    init {
        noteTileCover("history", onlineRepo.historyWorks().firstOrNull()?.id)
        syncFavorites()
    }

    /** 在线页的站点：asmr（asmr.one）或 [Sites] 里的 jp、a18。 */
    var site by mutableStateOf(store.onlineSite)
        private set
    /** 网页抓取站点的浏览状态；asmr.one 没有。 */
    fun browse(key: String): SiteBrowse? = onlineRepo.browse(key)
    init {
        onlineRepo.browse(site)?.show()
    }

    val player: Player? get() = playbackUi.player
    val hasVideo: Boolean get() = playbackUi.hasVideo

    /** 账号图标下拉切换站点后，新页面的账号图标要从上方滑入，接上手势的动画。 */
    var switchEnter = false

    /** 下拉账号图标：只在在线站点之间换（asmr.one → japaneseasmr → asmr18 → 回到 asmr.one）；在本地时进入上次用的站点。 */
    /** 切到下一个站点，返回目标站点，界面层据此 showOnline。 */
    fun switchToNextWebsite(): String {
        val sites = listOf("asmr", "jp", "a18")
        val next = if (!online) site else sites[(sites.indexOf(site) + 1) % sites.size]
        switchEnter = true
        selectSource(next)
        return next
    }

    /** 当前所在的库：local（本地）、asmr、jp 或 a18。 */
    val currentSource: String get() = if (!online) "local" else site

    fun selectSource(source: String) {
        if (source == "local") {
            switchOnline(false)
            return
        }
        site = source
        store.onlineSite = source
        switchOnline(true)
        val browse = onlineRepo.browse(source)
        if (browse != null) {
            if (browse.items.isEmpty() && !browse.loading) browse.show()
        }
    }

    /** 播放网页站点的作品；一个音频带章节时，[startSeconds] 跳到该章节。 */
    fun playSite(siteKey: String, post: SitePost, detail: SiteDetail, startSeconds: Int = 0) {
        if (!playbackRepo.playSite(siteKey, post, detail, startSeconds)) {
            message = "这部作品没有可播放的音频"
        }
    }

    val onlineHost: String get() = accountRepo.host

    fun switchOnline(value: Boolean) {
        online = value
        store.onlineMode = value
    }

    fun onlineFilter(
        query: String = onlineQuery,
        order: String = onlineOrder,
        subtitleOnly: Boolean = onlineSubtitleOnly,
        filters: OnlineFilters = onlineFilters,
    ) {
        onlineQuery = query
        onlineOrder = order
        onlineSubtitleOnly = subtitleOnly
        onlineFilters = filters
    }

    /** 搜索框是否展开：点标签搜索时展开，让人看到条件并能继续叠加。 */
    var onlineSearchOpen by mutableStateOf(false)

    /**
     * 点标签、声优、社团：和发现页里已有的搜索条件叠加（同时满足），已经有就不重复。
     * 返回叠加后的搜索词，界面层据此叠一个搜索目的地，返回弹栈即恢复上一列表。
     */
    fun onlineSearchQuery(token: String): String {
        val base = if (onlineSource == "discover") onlineQuery.trim() else ""
        return if (base.split(Regex("\\s+")).contains(token)) base else "$base $token".trim()
    }

    /** 当前作品页的滚动位置（第几项、项内偏移），返回时用来还原。 */
    var onlineWorkScroll: Pair<Int, Int> = 0 to 0

    /**
     * 作品网格的滚动状态按列表分别放在这里：进作品页再回来、切换页面时状态对象一直在，
     * 列表内容又来自缓存、条目 key 稳定，位置就自然停在原处。
     */
    private val grids = HashMap<String, androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState>()

    fun gridState(key: String?): androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState =
        grids.getOrPut(key ?: "history") { androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState() }

    /** 在线列表目的地进入时按参数对齐状态（来源、搜索词、进度、搜索框）。 */
    fun applyOnlineList(source: String, query: String, progress: String, search: Boolean) {
        if (onlineSource != source || onlineProgress != progress) {
            onlineShow(source, progress, playlist = if (source == "playlist") onlinePlaylist else null)
        }
        if (onlineQuery != query) onlineFilter(query = query)
        onlineSearchOpen = search
        if (source == "history") showHistory()
    }

    /** 当前列表重新取：旧内容先留着，新的第一页回来再替换。 */
    fun onlineReload() {
        onlineKey?.let { expireOnline(it) }
    }

    /** 让某类缓存过期（[prefix] 为空是全部）：下次显示时重新取第一页，内容在新数据回来之前继续显示。 */
    private fun expireOnline(prefix: String? = null) {
        viewModelScope.launch {
            onlineRepo.expire(prefix)
            if (prefix == null) pagers.clear() else pagers.keys.removeAll { it.startsWith(prefix) }
            pagerEpoch++
        }
    }

    /** 账号相关的列表（标记、进度、目录）连内容一起清掉：换账号或退出登录时不能留给下一个人看。 */
    private fun forgetAccountLists() {
        viewModelScope.launch {
            onlineRepo.clearAccountLists()
            pagers.keys.removeAll { it == "fav" || it.startsWith("marks|") || it.startsWith("pl|") }
            pagerEpoch++
        }
    }

    private val pagers = HashMap<String, kotlinx.coroutines.flow.Flow<androidx.paging.PagingData<OnlineWork>>>()

    /** 缓存被清掉、要重新取时加一，界面据此换用新的分页数据流。 */
    var pagerEpoch by mutableStateOf(0)
        private set

    /**
     * 当前列表的缓存键：来源加上决定内容的条件（搜索词、排序、筛选、进度、目录、屏蔽词）。
     * 条件相同就命中同一份缓存。历史（本地）和列表（目录）不分页，返回 null。
     */
    val onlineKey: String?
        get() = when (onlineSource) {
            "history", "lists" -> null
            "favorites" -> "fav"
            "marks" -> "marks|$onlineProgress"
            "playlist" -> "pl|${onlinePlaylist?.id}"
            else -> "d|$onlineQuery|$onlineOrder|$onlineSubtitleOnly|${onlineFilters.tokens()}|${settings.blockWords.hashCode()}|${settings.allowWords.hashCode()}"
        }

    /** 当前列表某个键对应的分页数据：Paging 从 Room 读，缓存过期时由 [OnlineMediator] 向站内取。 */
    fun onlinePager(key: String): kotlinx.coroutines.flow.Flow<androidx.paging.PagingData<OnlineWork>> = pagers.getOrPut(key) { buildPager(key) }

    fun onlineTotalFlow(key: String): kotlinx.coroutines.flow.Flow<Int?> = onlineRepo.totalFlow(key)

    private fun buildPager(key: String): kotlinx.coroutines.flow.Flow<androidx.paging.PagingData<OnlineWork>> {
        val source = onlineSource
        val (query, order, subtitle) = Triple(onlineQuery, onlineOrder, onlineSubtitleOnly)
        val filters = onlineFilters
        val (progress, list) = onlineProgress to onlinePlaylist
        // 屏蔽只作用于发现页的搜索结果，自己标记、收藏的作品不隐藏
        val blocked = if (source == "discover") SearchSyntax.parse(settings.blockWords) else emptyList()
        val allowed = SearchSyntax.parse(settings.allowWords)
        return onlineRepo.pager(
            key = key,
            keep = { work -> blocked.isEmpty() || !SearchSyntax.blocked(blocked, allowed, onlineFields(work)) },
            // 每个来源的第一页第一部作品当作快捷卡片封面；发现页只取没带搜索条件的默认列表；目录里的作品不用来当封面
            onFirstPage = { kept ->
                if (source != "playlist" && (source != "discover" || (query.isBlank() && filters.tokens().isBlank()))) {
                    kept.firstOrNull()?.let { noteTileCover(source, it.id) }
                }
            },
            fetch = { page ->
                when (source) {
                    "favorites" -> onlineClient.playlistWorks(favoriteList(), page)
                    "marks" -> onlineClient.reviews(page, progress)
                    "playlist" -> onlineClient.playlistWorks(list?.id ?: return@pager OnlinePage(emptyList(), 0), page)
                    else -> onlineClient.works(page, order, subtitle, "$query ${filters.tokens()}".trim())
                }.also { accountRepo.rememberHost() }
            },
        ).cachedIn(viewModelScope)
    }

    /** 切换浏览来源。需要账号的来源在未登录时不会生效。 */
    fun onlineShow(source: String, progress: String = onlineProgress, playlist: OnlinePlaylist? = null) {
        onlineSearchOpen = false
        onlineSource = source
        onlineProgress = progress
        onlinePlaylist = playlist
        // 点进某个目录，“列表”卡片的封面马上换成这个目录的封面
        playlist?.let { p -> (p.coverWork.takeIf { it > 0 } ?: playlistCovers[p.id])?.let { noteTileCover("lists", it) } }
        closeOnlineWork()
        when (source) {
            "history" -> showHistory()
            "lists" -> {
                onlineWorks.clear()
                onlineLoading = false
                onlineError = null
                loadPlaylists()
            }
            // 其余来源由界面按缓存键显示：缓存里有就直接用，没有或过期才请求
            else -> Unit
        }
        if (source == "marks") loadProgressCounts()
    }

    private fun loadProgressCounts() {
        if (account == null) return
        viewModelScope.launch {
            PROGRESS.forEach { (key, _) ->
                launch {
                    runCatching { withContext(Dispatchers.IO) { onlineClient.reviews(1, key).total } }
                        .onSuccess { progressCounts[key] = it }
                }
            }
        }
    }

    /** 列表封面：列表编号 → 封面作品的站内编号。 */
    val playlistCovers = mutableStateMapOf<String, Long>()

    fun loadPlaylists() {
        playlistsError = null
        viewModelScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) { onlineClient.playlists() }
                playlists = loaded
                val shown = loaded.filter { !it.system && it.count > 0 }
                shown.forEach { list ->
                    if (list.coverWork > 0) playlistCovers[list.id] = list.coverWork
                    else if (list.id !in playlistCovers) launch {
                        runCatching { withContext(Dispatchers.IO) { onlineClient.playlistWorks(list.id, 1) } }
                            .getOrNull()?.works?.firstOrNull()?.let {
                                playlistCovers[list.id] = it.id
                                // 目录里的封面慢一步才取到：正好是当前打开的目录，就把卡片封面换成它
                                if (list.id == onlinePlaylist?.id) noteTileCover("lists", it.id)
                            }
                    }
                }
                // 还没打开过任何目录时，列表卡片先用第一个目录的封面；打开过的以最近打开的为准
                if ("lists" !in tileCovers) shown.firstOrNull()?.let { first -> playlistCovers[first.id]?.let { noteTileCover("lists", it) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                playlistsError = e.message ?: "加载失败"
            }
        }
    }

    /** 默认收藏夹（站内的“标记”列表）。 */
    private fun favoriteList(): String = favoriteId ?: onlineClient.playlists()
        .firstOrNull { it.name == "__SYS_PLAYLIST_MARKED" }?.id?.also { favoriteId = it }
        ?: throw OnlineException("找不到收藏夹")

    private fun recordHistory(work: OnlineWork) {
        onlineRepo.recordHistory(work)
        if (onlineSource == "history") showHistory()
    }

    private fun showHistory() {
        onlineLoading = false
        onlineError = null
        val list = onlineRepo.historyWorks()
        onlineWorks.clear()
        onlineWorks += list
        onlineTotal = list.size
        noteTileCover("history", list.firstOrNull()?.id)
    }

    fun clearOnlineHistory() {
        onlineRepo.clearHistory()
        showHistory()
    }

    /** 从正在播放的在线曲目回到它所属的作品页；返回目标供界面层入栈，找不到返回 null。 */
    fun openOnlineFromTrack(uri: String): OnlineTarget? {
        val target = playbackRepo.onlineTargetOf(uri) ?: return null
        if (target.postKey != null) {
            selectSource(target.site)
            library.sitePost(uri)?.let { (key, post) -> onlineRepo.browse(key)?.open(post) }
        } else if (!online) {
            switchOnline(true)
        }
        return OnlineTarget(target.site, target.workId, target.postKey)
    }

    /** 详情目的地进入时确保数据对得上：已是这部就不动，有缓存用缓存，没有才按 id 请求。 */
    fun ensureOnlineWork(id: Long) {
        if (onlineWork?.id == id) return
        val cached = onlineWorkCache[id]
        if (cached != null) openOnlineWork(cached, record = false) else openOnlineById(id)
    }

    fun openOnlineWork(work: OnlineWork, record: Boolean = true) {
        onlineWorkCache[work.id] = work
        if (record) recordHistory(work)
        onlineWorkScroll = 0 to 0
        onlineWork = work
        onlineGroups = null
        onlineImages = emptyList()
        onlineWorkError = null
        workMarks = null
        onlineInfo = null
        if (account != null) loadMarks(work)
        loadOnlineInfo(work)
        loadOnlineTracks(work)
    }

    /** 补 DLsite 资料（系列、剧本、插画等），回来时资料还没到就再补一次。 */
    private fun loadOnlineInfo(work: OnlineWork) {
        if (!settings.onlineInfo) return
        viewModelScope.launch {
            val info = withContext(Dispatchers.IO) {
                onlineRepo.workInfo(work.code, localeOf(work.code))
            }
            if (onlineWork?.id == work.id) onlineInfo = info
        }
    }

    private fun loadOnlineTracks(work: OnlineWork) {
        workJob?.cancel()
        workJob = viewModelScope.launch {
            try {
                val nodes = withContext(Dispatchers.IO) { onlineClient.tracks(work.id) }
                if (onlineWork?.id != work.id) return@launch
                onlineGroups = OnlineTracks.groups(work, nodes, onlineClient.cover(work.id))
                onlineImages = OnlineTracks.images(nodes).map { it.url }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (onlineWork?.id == work.id) onlineWorkError = e.message ?: "加载失败"
            }
        }
    }

    /** 通过其他语言版本的站内编号打开。 */
    fun openOnlineById(id: Long) {
        workJob?.cancel()
        workJob = viewModelScope.launch {
            try {
                val work = withContext(Dispatchers.IO) { onlineClient.work(id) }
                if (work != null) openOnlineWork(work) else message = "站内没有这个版本"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.message
            }
        }
    }

    /** 系列里的一部在多个站点都找到了：弹窗让人选去哪个。 */
    class SeriesHit(val code: String, val siteKey: String, val siteName: String, val work: OnlineWork? = null, val post: SitePost? = null)

    var seriesHits by mutableStateOf<List<SeriesHit>?>(null)

    private suspend fun lookupSeries(code: String): List<SeriesHit> =
        onlineRepo.lookupSeries(code).map { SeriesHit(it.code, it.siteKey, it.siteName, it.work, it.post) }

    /** 系列一栏里看得到的几部，后台提前查好并缓存，点的时候就是现成的。 */
    fun prefetchSeries(codes: List<String>) = onlineRepo.prefetchSeries(codes)

    /**
     * 打开系列里的一部：asmr.one 有就直接打开；没有才看别的站点——只有一个就直接跳过去，
     * 有多个弹窗让人选，一个都没有就提示。查过的有缓存，提前查过的点了就是现成的。
     * 跳转是自然入栈：[onHit] 由界面层把详情目的地叠到当前页面上，返回逐层弹回。
     */
    fun openSeriesWork(code: String, onHit: (SeriesHit) -> Unit) {
        workJob?.cancel()
        workJob = viewModelScope.launch {
            val cached = seriesLookup[code]
            if (cached == null) message = "正在查找 $code …"
            val hits = lookupSeries(code)
            message = null
            when (hits.size) {
                0 -> message = "没有站点收录 $code，可以在 DLsite 打开"
                1 -> openSeriesHit(hits.first(), onHit)
                else -> seriesHits = hits
            }
        }
    }

    fun openSeriesHit(hit: SeriesHit, onHit: (SeriesHit) -> Unit) {
        if (hit.work == null && hit.post == null) return
        seriesHits = null
        message = null
        if (hit.work != null) {
            if (!online || site != "asmr") selectSource("asmr")
            openOnlineWork(hit.work)
        } else if (hit.post != null) {
            selectSource(hit.siteKey)
            onlineRepo.browse(hit.siteKey)?.open(hit.post)
        }
        onHit(hit)
    }

    private fun loadMarks(work: OnlineWork) {
        viewModelScope.launch {
            try {
                val marks = withContext(Dispatchers.IO) { onlineClient.marks(work.id) }
                if (onlineWork?.id == work.id) workMarks = marks
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    /** 在后台执行账号操作，成功后更新本作品的状态；失败时提示原因。 */
    private fun mutateMarks(work: OnlineWork, change: (OnlineMarks) -> OnlineMarks, request: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { request() }
                workMarks = workMarks?.let(change)
                // 收藏、标记列表里的内容已变化
                // 收藏、标记列表里的内容已变化：缓存过期，下次显示时重新取
                listOf("fav", "marks|", "pl|").forEach { expireOnline(it) }
                playlists = null
                loadProgressCounts()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.message ?: "操作失败"
            }
        }
    }

    fun setProgress(work: OnlineWork, progress: String?) =
        mutateMarks(work, { it.copy(progress = progress) }) { onlineClient.setProgress(work.id, progress) }

    fun toggleList(work: OnlineWork, list: OnlinePlaylist) {
        val has = workMarks?.lists?.firstOrNull { it.first.id == list.id }?.second == true
        mutateMarks(
            work,
            { marks -> marks.copy(lists = marks.lists.map { if (it.first.id == list.id) it.first to !has else it }) },
        ) {
            if (has) onlineClient.removeFromPlaylist(list.id, work.id) else onlineClient.addToPlaylist(list.id, work.code)
        }
    }

    /** 切换系统列表：收藏为 __SYS_PLAYLIST_MARKED，喜欢为 __SYS_PLAYLIST_LIKED。 */
    fun toggleSystemList(work: OnlineWork, name: String) {
        val list = workMarks?.lists?.firstOrNull { it.first.name == name }?.first ?: return
        toggleList(work, list)
    }

    /** 新建播放列表并把当前作品放进去。 */
    fun createPlaylist(name: String, work: OnlineWork?) {
        viewModelScope.launch {
            try {
                val created = withContext(Dispatchers.IO) {
                    onlineClient.createPlaylist(name.trim()).also { if (work != null) onlineClient.addToPlaylist(it.id, work.code) }
                }
                if (work != null) workMarks = workMarks?.let { it.copy(lists = it.lists + (created to true)) }
                playlists = null
                loadPlaylists()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.message ?: "创建失败"
            }
        }
    }

    fun deletePlaylist(list: OnlinePlaylist) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { onlineClient.deletePlaylist(list.id) }
                playlists = playlists?.filter { it.id != list.id }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.message ?: "删除失败"
            }
        }
    }

    fun closeOnlineWork() {
        workJob?.cancel()
        onlineWork = null
        onlineGroups = null
    }

    fun playOnline(group: OnlineGroup, index: Int) = playbackRepo.playOnline(onlineWork, group, index)

    /** 返回错误提示，成功时为 null。 */
    suspend fun login(name: String, password: String): String? {
        val error = accountRepo.login(name, password)
        if (error != null) return error
        favoriteId = null
        playlists = null
        forgetAccountLists()
        onlineWork?.let(::loadMarks)
        syncFavorites()
        return null
    }

    fun logout() {
        accountRepo.logout()
        favoriteId = null
        playlists = null
        workMarks = null
        progressCounts.clear()
        forgetAccountLists()
        if (onlineSource != "discover") onlineShow("discover")
    }

    fun setOnlineHost(address: String) {
        accountRepo.setHost(address)
        expireOnline()
    }

    fun toggleSeriesFavorite(id: String, name: String) = favoritesRepo.toggleSeriesFavorite(id, name)

    fun toggleLocalFavorite(key: String) = library.toggleLocalFavorite(key)

    val state: PlayerState get() = playbackUi.playerState
    val queue: List<String> get() = playbackUi.queue
    val cues: List<Cue> get() = playbackUi.cues
    val lyricOffset: Long get() = playbackUi.lyricOffset
    val header: AudioHeader? get() = playbackUi.header

    /** 作品页的返回栈。 */
    val openWorks = mutableStateListOf<String>()
    var query by mutableStateOf("")

    private var catalogJob: Job? = null
    private var scanJob: Job? = null
    private var scanAgain = false
    private var lastScan = 0L
    private var foreground = false
    private var mediaChange: Job? = null
    private val mediaObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            if (!settings.autoScan || !foreground) return
            mediaChange?.cancel()
            mediaChange = viewModelScope.launch {
                delay(3_000)
                rescan()
            }
        }
    }

    val updates get() = playbackRepo.updates

    init {
        runCatching {
            app.contentResolver.registerContentObserver(MediaStore.Files.getContentUri("external"), true, mediaObserver)
        }
        settingsRepo.restorePlaybackBus()
        viewModelScope.launch { loadLibrary() }
    }

    /** 先读缓存让界面尽快可用，目录扫描等首屏完成后再做。 */
    private suspend fun loadLibrary() {
        val cached = withContext(Dispatchers.IO) { library.load() }
        rebuild().join()
        library.setLoading(false)
        playbackRepo.restoreQueue()
        if (cached.tracks.isNotEmpty()) delay(2_000)
        if (roots.isNotEmpty() && (settings.autoScan || cached.tracks.isEmpty())) rescan() else fetchInfo()
    }

    /** 把本地文件、手动设置和联网资料合成界面数据。 */
    private fun rebuild(): Job {
        catalogJob?.cancel()
        val source = library.snapshot.value
        val default = settings.infoLocale
        val chosen = locales
        val online = settings.onlineInfo
        val job = viewModelScope.launch {
            catalog = withContext(Dispatchers.IO) { library.buildCatalog(source, { chosen[it] ?: default }, online) }
        }
        catalogJob = job
        return job
    }

    fun workOf(uri: String): WorkItem? = catalog.workByTrack[uri]
    fun coverOf(uri: String): String? = catalog.trackCovers[uri] ?: library.coverOf(uri)
    fun work(key: String): WorkItem? = works.firstOrNull { it.key == key }

    /** 只维护 openWorks 镜像（系列快照、本地搜索返回要用）；顶层导航由界面层 Navigator 操作。 */
    fun openWork(key: String) {
        openWorks.remove(key)
        openWorks.add(key)
    }

    fun closeWork() {
        if (openWorks.isNotEmpty()) openWorks.removeAt(openWorks.lastIndex)
    }

    // ---- 扫描与联网资料 ----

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
                val previous = library.snapshot.value
                val result = withContext(Dispatchers.IO) { library.scan(target, previous) }
                if (target != roots) {
                    scanAgain = true
                    continue
                }
                if (result != library.snapshot.value) {
                    withContext(Dispatchers.IO) { library.save(result) }
                    rebuild().join()
                }
            } while (scanAgain)
            lastScan = SystemClock.elapsedRealtime()
            scanning = false
            playbackRepo.relocatePending()
            playbackRepo.restoreQueue()
            fetchInfo()
        }
    }

    private fun fetchInfo() {
        if (!settings.onlineInfo || fetchJob?.isActive == true) return
        fetchJob = viewModelScope.launch {
            val codes = works.mapNotNull { it.code }.distinct()
            val pending = withContext(Dispatchers.IO) {
                codes.filter { library.needsFetch(it, localeOf(it)) }
            }
            if (pending.isEmpty()) return@launch
            fetching = true
            var failures = 0
            var fetched = 0
            for (code in pending) {
                when (withContext(Dispatchers.IO) { library.fetchInfo(code, localeOf(code)) }) {
                    WorkInfoRepository.Result.OK -> {
                        failures = 0
                        // 分批刷新界面，避免大量作品时反复重建
                        if (++fetched % 4 == 1) rebuild().join()
                    }
                    WorkInfoRepository.Result.NOT_FOUND -> failures = 0
                    // 连续失败多半是连不上，下次再试
                    WorkInfoRepository.Result.FAILED -> if (++failures >= 3) break
                }
                delay(300)
            }
            if (fetched > 0) rebuild()
            if (failures >= 3) message = "无法连接 DLsite，请检查网络或代理后在设置中重新扫描"
            fetching = false
        }
    }

    fun refreshInfo(item: WorkItem) {
        val code = item.code ?: return
        val locale = localeOf(code)
        viewModelScope.launch {
            fetching = true
            val result = withContext(Dispatchers.IO) {
                library.forgetInfo(code)
                library.fetchInfo(code, locale)
            }
            rebuild()
            fetching = false
            message = when (result) {
                WorkInfoRepository.Result.OK -> null
                WorkInfoRepository.Result.NOT_FOUND -> "DLsite 上找不到 $code"
                WorkInfoRepository.Result.FAILED -> "无法连接 DLsite"
            }
        }
    }

    /** 切换某个作品的资料语言；该语言没有缓存时联网获取。 */
    fun setLocale(item: WorkItem, locale: String) {
        val code = item.code ?: return
        if (localeOf(code) == locale) return
        library.saveLocale(code, locale)
        viewModelScope.launch {
            rebuild().join()
            fetchInfo()
        }
    }

    /** 输入为空时解除绑定。 */
    fun bindCode(item: WorkItem, input: String) {
        val code = if (input.isBlank()) null else WorkCode.fromInput(input)
        if (input.isNotBlank() && code == null) {
            message = "请输入 RJ / VJ / BJ 编号"
            return
        }
        library.saveBoundCode(item.key, code)
        viewModelScope.launch {
            rebuild().join()
            work(item.key)?.let { if (code != null) refreshInfo(it) }
        }
    }

    fun setCover(item: WorkItem, uri: Uri?) {
        uri?.let(::persistRead)
        library.saveCustomCover(item.key, uri?.toString())
        rebuild()
    }

    private fun persistRead(uri: Uri) {
        runCatching {
            getApplication<Application>().contentResolver
                .takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun addRoot(uri: Uri) {
        persistRead(uri)
        library.setRoots(roots + uri.toString())
        rescan()
    }

    var pickerDir: String?
        get() = library.pickerDir
        set(value) { library.pickerDir = value }

    /** 应用内选择器添加的目录。同一位置原先经系统选择器添加的记录会被它替换。 */
    fun addFolder(dir: File) {
        val path = dir.absolutePath
        fun inside(other: String) = other == path || other.startsWith("$path/")
        val replaced = roots.filter { root -> Storage.pathOf(root)?.let(::inside) == true }.toSet()
        val moved = library.snapshot.value.tracks.filter { !it.uri.startsWith("file:") }.mapNotNull { track ->
            val file = Storage.pathOf(track.uri)?.takeIf(::inside) ?: return@mapNotNull null
            track.uri to Uri.fromFile(File(file)).toString()
        }.toMap()
        library.migrate(moved)
        library.setRoots(roots - replaced + path)
        rescan()
    }

    fun removeRoot(root: String) {
        runCatching {
            getApplication<Application>().contentResolver
                .releasePersistableUriPermission(Uri.parse(root), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        library.setRoots(roots - root)
        rescan()
    }

    suspend fun readText(uri: String): String? =
        withContext(Dispatchers.IO) { library.readText(uri) }

    // ---- 播放（状态与控制在 PlaybackRepository，这里只转发事件） ----

    fun play(list: List<Track>, index: Int) = playbackRepo.play(list, index)

    fun shufflePlay(list: List<Track>) = playbackRepo.shufflePlay(list)

    fun resumeWork(item: WorkItem) = playbackRepo.resumeWork(item)

    fun playNext(track: Track) = playbackRepo.playNext(track)

    fun addToQueue(track: Track) = playbackRepo.addToQueue(track)

    fun playQueueItem(index: Int) = playbackRepo.playQueueItem(index)

    fun removeQueueItem(index: Int) = playbackRepo.removeQueueItem(index)

    fun trackByUri(uri: String): Track? = library.find(uri)

    fun toggle() = playbackRepo.toggle()

    fun seekTo(ms: Long) = playbackRepo.seekTo(ms)

    fun skip(seconds: Int) = playbackRepo.skip(seconds)

    fun next() = playbackRepo.next()

    fun previous() = playbackRepo.previous()

    fun cycleRepeat() = playbackRepo.cycleRepeat()

    fun toggleShuffle() = playbackRepo.toggleShuffle()

    fun setSpeed(speed: Float) = playbackRepo.setSpeed(speed)

    fun setSleepMinutes(minutes: Int) = playbackRepo.setSleepMinutes(minutes)

    fun setSleep(mode: SleepMode) = playbackRepo.setSleep(mode)

    fun cycleAbLoop() = playbackRepo.cycleAbLoop()

    // ---- 字幕（状态在 PlaybackController） ----

    val onlineSubtitles: List<Pair<String, String>>? get() = playbackUi.onlineSubtitles

    fun loadOnlineSubtitles() = playbackRepo.loadOnlineSubtitles()

    fun useOnlineSubtitle(name: String, url: String) = playbackRepo.useOnlineSubtitle(name, url)

    fun loadManualSubtitle(uri: Uri) = playbackRepo.loadManualSubtitle(uri)

    fun adjustLyricOffset(deltaMs: Long) = playbackRepo.adjustLyricOffset(deltaMs)

    // ---- 设置 ----

    fun updateSettings(change: (Settings) -> Settings) = settingsRepo.update(change)

    fun updateDsp(change: (DspSettings) -> DspSettings) = settingsRepo.updateDsp(change)

    fun updateFloating(change: (FloatingConfig) -> FloatingConfig) = settingsRepo.updateFloating(change)

    fun onForeground() {
        foreground = true
        playbackRepo.onForeground()
        // 首次扫描由启动流程负责
        if (settings.autoScan && lastScan > 0 && SystemClock.elapsedRealtime() - lastScan > 30_000) rescan()
    }

    fun onBackground() {
        foreground = false
        playbackRepo.onBackground()
    }

    override fun onCleared() {
        getApplication<Application>().contentResolver.unregisterContentObserver(mediaObserver)
    }
}

