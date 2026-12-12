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
import com.nlhaiuy.asplayer.core.str
import com.nlhaiuy.asplayer.core.list
import com.nlhaiuy.asplayer.core.obj
import com.nlhaiuy.asplayer.core.toMap
import com.nlhaiuy.asplayer.core.Json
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

private data class Catalog(
    val works: List<WorkItem> = emptyList(),
    val workByTrack: Map<String, WorkItem> = emptyMap(),
    val trackCovers: Map<String, String> = emptyMap(),
)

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

class PlayerViewModel(app: Application) : AndroidViewModel(app) {
    private val store = (app as AsplayerApp).container.store
    private var controller: MediaController? = null
    private val controllerFuture = MediaController.Builder(
        app, SessionToken(app, ComponentName(app, PlaybackService::class.java))
    ).buildAsync()

    private var snapshot = Snapshot()
    private var catalog by mutableStateOf(Catalog())
    val works: List<WorkItem> get() = catalog.works
    val tracks: List<Track> get() = snapshot.tracks.takeIf { catalog.works.isNotEmpty() }.orEmpty()

    var settings by mutableStateOf(store.settings)
        private set
    var loading by mutableStateOf(true)
        private set
    var scanning by mutableStateOf(false)
        private set
    var fetching by mutableStateOf(false)
        private set
    /** 各作品单独选择的资料语言。 */
    var locales by mutableStateOf(store.locales())
        private set

    fun localeOf(code: String) = locales[code] ?: settings.infoLocale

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
    /** 点标签、声优等搜索之前的页面，按返回键依次回去。 */
    val onlineBackStack = mutableStateListOf<OnlineBack>()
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
    val favorites = mutableStateListOf<Favorite>().also { list ->
        runCatching {
            Json.parse(store.favorites).list().forEach { item ->
                val m = item.obj() ?: return@forEach
                list += Favorite(m.str("kind") ?: return@forEach, m.str("name").orEmpty(), m.str("id").orEmpty())
            }
        }
    }

    private fun sameFavorite(f: Favorite, kind: String, name: String, id: String) =
        f.kind == kind && if (id.isNotBlank() && f.id.isNotBlank()) f.id == id else f.name == name

    fun isFavorite(kind: String, name: String, id: String = "") = favorites.any { sameFavorite(it, kind, name, id) }

    private fun saveFavorites() {
        store.favorites = Json.write(favorites.map { mapOf("kind" to it.kind, "name" to it.name, "id" to it.id) })
    }

    /** 收藏的云端同步：本地为准，登录、启动和每次改动后对齐。 */
    private val favoriteSync = FavoriteSync(
        store, viewModelScope,
        read = { favorites.toList() },
        readRules = { Rules(settings.blockWords, settings.allowWords, seriesFavorites.toMap()) },
        replace = { list, rules ->
            rules?.let(::applyRules)
            // 云端只有编号：名字先沿用本地已有的，其余等站内目录加载后补；还没有编号的本地收藏原样留着
            val known = favorites.associateBy { it.key }
            val pending = favorites.filter { it.id.isBlank() }
            favorites.clear()
            favorites.addAll(list.map { f -> if (f.name.isBlank()) f.copy(name = known[f.key]?.name.orEmpty()) else f })
            favorites.addAll(pending)
            saveFavorites()
            resolveFavorites()
        },
    )

    private fun syncFavorites() {
        val name = account ?: return
        viewModelScope.launch {
            runCatching { favoriteSync.sync(name) }
            loadCatalog()
        }
    }

    /** 用站内目录补全收藏：只有名字的补编号（之后会同步），只有编号的补名字。目录没加载时什么也不做。 */
    private fun resolveFavorites() {
        val catalog = onlineCatalog ?: return
        var gained = false
        favorites.toList().forEachIndexed { i, f ->
            val hit = when {
                f.id.isBlank() -> catalog.firstOrNull { it.kind == f.kind && it.name == f.name && it.id.isNotBlank() }
                f.name.isBlank() -> catalog.firstOrNull { it.kind == f.kind && it.id == f.id }
                else -> null
            } ?: return@forEachIndexed
            if (f.id.isBlank()) gained = true
            favorites[i] = f.copy(name = hit.name, id = hit.id)
        }
        val unique = favorites.distinctBy { it.key }
        if (unique.size != favorites.size) { favorites.clear(); favorites.addAll(unique) }
        saveFavorites()
        if (gained) favoriteSync.changed(account)
    }

    fun toggleFavorite(kind: String, name: String, id: String = "") {
        val existing = favorites.firstOrNull { sameFavorite(it, kind, name, id) }
        val fav = existing ?: Favorite(
            kind, name,
            id.ifBlank { onlineCatalog?.firstOrNull { it.kind == kind && it.name == name }?.id.orEmpty() },
        )
        if (existing != null) favorites.remove(existing) else favorites.add(0, fav)
        saveFavorites()
        favoriteSync.changed(account)
        android.widget.Toast.makeText(getApplication(), if (existing == null) "已收藏 $name" else "已取消收藏", android.widget.Toast.LENGTH_SHORT).show()
    }

    /** 回到前台时把没传上去的改动补推一次。 */
    fun flushFavorites() {
        val name = account ?: return
        viewModelScope.launch { runCatching { favoriteSync.flush(name) } }
    }

    /** 站内标签、声优、社团目录，登录后才取得到。 */
    var onlineCatalog by mutableStateOf<List<CatalogItem>?>(null)
        private set
    private var onlineCatalogJob: Job? = null

    fun loadCatalog() {
        if (onlineCatalog != null || account == null || onlineCatalogJob?.isActive == true) return
        onlineCatalogJob = viewModelScope.launch {
            onlineCatalog = runCatching { withContext(Dispatchers.IO) { OnlineClient.catalog() } }.getOrNull()
            resolveFavorites()
        }
    }

    private fun onlineFields(work: OnlineWork) =
        Fields(work.title, work.code, work.circle, work.voices, work.tags)

    /** 站点列表里的作品是否被全局黑白名单挡掉：列表里只有标题、编号、社团、声优，没有标签。 */
    private fun isHidden(post: SitePost): Boolean {
        val block = SearchSyntax.parse(settings.blockWords)
        if (block.isEmpty()) return false
        val fields = Fields(post.title, post.code, post.circle, listOfNotNull(post.cv), emptyList())
        return SearchSyntax.blocked(block, SearchSyntax.parse(settings.allowWords), fields)
    }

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

    /** 云端来的黑白名单和系列收藏。 */
    private fun applyRules(rules: Rules) {
        val filtersChanged = rules.block != settings.blockWords || rules.allow != settings.allowWords
        updateSettings { it.copy(blockWords = rules.block, allowWords = rules.allow) }
        seriesFavorites.clear()
        seriesFavorites.putAll(rules.series)
        store.seriesFavorites = Json.write(rules.series)
        if (filtersChanged) applyRulesChange()
    }

    private fun rulesChanged() = favoriteSync.changed(account)

    private fun applyRulesChange() {
        browses.values.forEach { it.refilter() }
        onlineReload()
    }

    /** 各收听状态下的作品数，显示在“进度”页签的标题后面。 */
    val progressCounts = mutableStateMapOf<String, Int>()
    /**
     * 在线页快捷卡片的封面：来源 → 作品编号。状态在这里，由各来源加载数据时更新并存盘，
     * 界面只读、不再自己写入；下次启动直接用存下来的，不用先进一遍对应页面。
     */
    val tileCovers = mutableStateMapOf<String, Long>().also { it.putAll(store.tileCovers()) }

    private fun noteTileCover(source: String, id: Long?) {
        if (tileCovers[source] == id) return
        if (id == null) tileCovers.remove(source) else tileCovers[source] = id
        store.saveTileCover(source, id)
    }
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
            val list = withContext(Dispatchers.IO) { WorkInfoRepository.series(getApplication(), titleId, localeOf(code)) }
            if (list.isNotEmpty()) seriesWorks[titleId] = list
        }
    }

    /** 当前在线作品的 DLsite 资料，用来补剧本、插画等站内没有的信息。 */
    var onlineInfo by mutableStateOf<WorkInfo?>(null)
        private set
    var workMarks by mutableStateOf<OnlineMarks?>(null)
        private set
    private var favoriteId: String? = null
    var account by mutableStateOf(store.onlineUser)
        private set
    private var workJob: Job? = null

    init {
        noteTileCover("history", historyWorks().firstOrNull()?.id)
        OnlineClient.token = store.onlineToken
        OnlineClient.preferred = store.onlineHost
        JapaneseClient.init(getApplication())
        syncFavorites()
    }

    /** 在线页的站点：asmr（asmr.one）或 [Sites] 里的 jp、a18。 */
    var site by mutableStateOf(store.onlineSite)
        private set
    private val browses = Sites.all.associate { it.key to SiteBrowse(it, viewModelScope, store, hide = ::isHidden) }

    /** 网页抓取站点的浏览状态；asmr.one 没有。 */
    fun browse(key: String): SiteBrowse? = browses[key]
    init {
        browses[site]?.show()
    }

    /** 网页站点的曲目地址 → 封面，通知栏和播放页用。 */
    private val siteCovers = mutableMapOf<String, String>()
    /** 网页站点的曲目地址 → 所属站点与作品，播放页的“作品页”按钮用。 */
    private val sitePosts = mutableMapOf<String, Pair<String, SitePost>>()

    /** 播放器本身，视频画面直接挂在它上面。 */
    var player by mutableStateOf<Player?>(null)
        private set

    /** 当前播放的内容有没有视频轨：有就在播放页显示画面，不看扩展名。 */
    var hasVideo by mutableStateOf(false)
        private set

    /** 账号图标下拉切换站点后，新页面的账号图标要从上方滑入，接上手势的动画。 */
    var switchEnter = false

    /** 下拉账号图标：只在在线站点之间换（asmr.one → japaneseasmr → asmr18 → 回到 asmr.one）；在本地时进入上次用的站点。 */
    fun switchToNextWebsite() {
        val sites = listOf("asmr", "jp", "a18")
        val next = if (!online) site else sites[(sites.indexOf(site) + 1) % sites.size]
        switchEnter = true
        selectSource(next)
    }

    /** 当前所在的库：local（本地）、asmr、jp 或 a18。 */
    val currentSource: String get() = if (!online) "local" else site

    fun selectSource(source: String, keepSeriesReturn: Boolean = false) {
        // 手动切站点是离开当前浏览上下文，系列跳转的返回栈作废；系列跳转本身切站点时保留
        if (!keepSeriesReturn) {
            seriesReturns.clear()
            seriesOrigin = null
        }
        if (source == "local") {
            switchOnline(false)
            return
        }
        site = source
        store.onlineSite = source
        online = true
        store.onlineMode = true
        val browse = browses[source]
        if (browse != null) {
            if (browse.items.isEmpty() && !browse.loading) browse.show()
        }
    }

    /** 播放网页站点的作品；一个音频带章节时，[startSeconds] 跳到该章节。 */
    fun playSite(siteKey: String, post: SitePost, detail: SiteDetail, startSeconds: Int = 0) {
        val folder = detail.code ?: post.key
        val tracks = detail.streams.mapIndexed { i, stream ->
            detail.cover?.let { siteCovers[stream.url] = it }
            val suffix = stream.label.ifEmpty { "${i + 1}" }
            Track(
                uri = stream.url,
                fileName = stream.url.substringAfterLast('/'),
                folderPath = folder,
                title = if (detail.streams.size == 1) detail.title else "${detail.title} $suffix",
                artist = detail.artist,
                album = detail.title,
                trackNo = i + 1,
            )
        }
        if (tracks.isEmpty()) {
            message = "这部作品没有可播放的音频"
            return
        }
        LibraryRepository.register(tracks)
        tracks.forEach { sitePosts[it.uri] = siteKey to post }
        play(tracks, 0)
        if (startSeconds > 0) seekTo(startSeconds * 1000L)
    }

    val onlineHost: String get() = OnlineClient.preferred ?: OnlineClient.defaults.first()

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

    /** 搜索站内关键字，同时回到列表。 */
    /** 记下现在所在的页面（含列表内容、打开着的作品和滚动位置），返回键或关闭搜索时原样回到这里。 */
    private fun pushBack() {
        onlineBackStack += OnlineBack(
            onlineSource, onlineProgress, onlinePlaylist, onlineQuery, onlineOrder, onlineSubtitleOnly, onlineFilters,
            onlineWork, onlineWorkScroll, onlineSearchOpen,
        )
        if (onlineBackStack.size > 20) onlineBackStack.removeAt(0)
    }

    /**
     * 点搜索按钮：搜索只有站内搜索一种，在发现页展开搜索框。从收藏、进度、历史、列表页点的话，
     * 先记下当前页面再跳到发现页，关闭搜索时不刷新直接回到原来那一页。
     */
    fun openOnlineSearch() {
        pushBack()
        if (onlineSource != "discover") {
            closeOnlineWork()
            onlineSource = "discover"
            onlinePlaylist = null
        }
        onlineSearchOpen = true
    }

    /** 搜索框是否展开：点标签搜索时展开，让人看到条件并能继续叠加。 */
    var onlineSearchOpen by mutableStateOf(false)

    /** 点标签、声优、社团：和发现页里已有的搜索条件叠加（同时满足），已经有就不重复。 */
    fun onlineSearch(token: String) {
        val base = if (onlineSource == "discover") onlineQuery.trim() else ""
        val query = if (base.split(Regex("\\s+")).contains(token)) base else "$base $token".trim()
        pushBack()
        closeOnlineWork()
        onlineSource = "discover"
        onlinePlaylist = null
        onlineSearchOpen = true
        onlineFilter(query = query)
    }

    /** 当前作品页的滚动位置（第几项、项内偏移），返回时用来还原。 */
    var onlineWorkScroll: Pair<Int, Int> = 0 to 0

    /**
     * 作品网格的滚动状态按列表分别放在这里：进作品页再回来、切换页面时状态对象一直在，
     * 列表内容又来自缓存、条目 key 稳定，位置就自然停在原处。
     */
    private val grids = HashMap<String, androidx.compose.foundation.lazy.grid.LazyGridState>()

    fun gridState(key: String?): androidx.compose.foundation.lazy.grid.LazyGridState =
        grids.getOrPut(key ?: "history") { androidx.compose.foundation.lazy.grid.LazyGridState() }

    /** 返回到点标签搜索之前的页面：列表内容、滚动位置和作品页位置都原样还原，不重新加载。 */
    fun onlineBack() {
        val s = onlineBackStack.removeLastOrNull() ?: return
        closeOnlineWork()
        onlineSource = s.source
        onlineProgress = s.progress
        onlinePlaylist = s.playlist
        onlineQuery = s.query
        onlineOrder = s.order
        onlineSubtitleOnly = s.subtitleOnly
        onlineFilters = s.filters
        if (s.source == "history") showHistory()
        onlineSearchOpen = s.searchOpen
        s.work?.let {
            openOnlineWork(it, record = false)
            onlineWorkScroll = s.scroll
        }
    }

    /** 当前列表重新取：旧内容先留着，新的第一页回来再替换。 */
    fun onlineReload() {
        onlineKey?.let { expireOnline(it) }
    }

    /** 让某类缓存过期（[prefix] 为空是全部）：下次显示时重新取第一页，内容在新数据回来之前继续显示。 */
    private fun expireOnline(prefix: String? = null) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { if (prefix == null) cache.dao().expireAll() else cache.dao().expire(prefix) }
            if (prefix == null) pagers.clear() else pagers.keys.removeAll { it.startsWith(prefix) }
            pagerEpoch++
        }
    }

    /** 账号相关的列表（标记、进度、目录）连内容一起清掉：换账号或退出登录时不能留给下一个人看。 */
    private fun forgetAccountLists() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                listOf("fav", "marks|", "pl|").forEach { cache.dao().expire(it); cache.dao().clearPrefix(it) }
            }
            pagers.keys.removeAll { it == "fav" || it.startsWith("marks|") || it.startsWith("pl|") }
            pagerEpoch++
        }
    }

    private val cache get() = (getApplication<Application>() as AsplayerApp).container.onlineDb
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

    fun onlineTotalFlow(key: String): kotlinx.coroutines.flow.Flow<Int?> = cache.dao().total(key)

    @OptIn(androidx.paging.ExperimentalPagingApi::class)
    private fun buildPager(key: String): kotlinx.coroutines.flow.Flow<androidx.paging.PagingData<OnlineWork>> {
        val source = onlineSource
        val (query, order, subtitle) = Triple(onlineQuery, onlineOrder, onlineSubtitleOnly)
        val filters = onlineFilters
        val (progress, list) = onlineProgress to onlinePlaylist
        // 屏蔽只作用于发现页的搜索结果，自己标记、收藏的作品不隐藏
        val blocked = if (source == "discover") SearchSyntax.parse(settings.blockWords) else emptyList()
        val allowed = SearchSyntax.parse(settings.allowWords)
        val mediator = com.nlhaiuy.asplayer.data.OnlineMediator(
            db = cache,
            key = key,
            ttlMs = 5 * 60_000L,
            keep = { work -> blocked.isEmpty() || !SearchSyntax.blocked(blocked, allowed, onlineFields(work)) },
            // 每个来源的第一页第一部作品当作快捷卡片封面；发现页只取没带搜索条件的默认列表；目录里的作品不用来当封面
            onFirstPage = { kept ->
                if (source != "playlist" && (source != "discover" || (query.isBlank() && filters.tokens().isBlank()))) {
                    kept.firstOrNull()?.let { noteTileCover(source, it.id) }
                }
            },
            fetch = { page ->
                when (source) {
                    "favorites" -> OnlineClient.playlistWorks(favoriteList(), page)
                    "marks" -> OnlineClient.reviews(page, progress)
                    "playlist" -> OnlineClient.playlistWorks(list?.id ?: return@OnlineMediator OnlinePage(emptyList(), 0), page)
                    else -> OnlineClient.works(page, order, subtitle, "$query ${filters.tokens()}".trim())
                }.also { store.onlineHost = OnlineClient.preferred }
            },
        )
        return androidx.paging.Pager(
            androidx.paging.PagingConfig(pageSize = 20, prefetchDistance = 6, enablePlaceholders = false, initialLoadSize = 40),
            remoteMediator = mediator,
            pagingSourceFactory = { cache.dao().pagingSource(key) },
        ).flow
            .map { data -> data.filter { row -> row.decode() != null }.map { row -> row.decode()!! } }
            .cachedIn(viewModelScope)
    }

    /** 切换浏览来源。需要账号的来源在未登录时不会生效。 */
    fun onlineShow(source: String, progress: String = onlineProgress, playlist: OnlinePlaylist? = null) {
        onlineBackStack.clear()
        seriesReturns.clear()
        seriesOrigin = null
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
                    runCatching { withContext(Dispatchers.IO) { OnlineClient.reviews(1, key).total } }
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
                val loaded = withContext(Dispatchers.IO) { OnlineClient.playlists() }
                playlists = loaded
                val shown = loaded.filter { !it.system && it.count > 0 }
                shown.forEach { list ->
                    if (list.coverWork > 0) playlistCovers[list.id] = list.coverWork
                    else if (list.id !in playlistCovers) launch {
                        runCatching { withContext(Dispatchers.IO) { OnlineClient.playlistWorks(list.id, 1) } }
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
    private fun favoriteList(): String = favoriteId ?: OnlineClient.playlists()
        .firstOrNull { it.name == "__SYS_PLAYLIST_MARKED" }?.id?.also { favoriteId = it }
        ?: throw OnlineException("找不到收藏夹")

    private fun historyWorks(): List<OnlineWork> =
        runCatching { Json.parse(store.onlineHistory).list().mapNotNull { it.obj()?.let(OnlineWork::fromMap) } }
            .getOrDefault(emptyList())

    private fun recordHistory(work: OnlineWork) {
        val list = (listOf(work) + historyWorks().filter { it.id != work.id }).take(100)
        store.onlineHistory = Json.write(list.map { it.toMap() })
        noteTileCover("history", list.firstOrNull()?.id)
        if (onlineSource == "history") showHistory()
    }

    private fun showHistory() {
        onlineLoading = false
        onlineError = null
        val list = historyWorks()
        onlineWorks.clear()
        onlineWorks += list
        onlineTotal = list.size
        noteTileCover("history", list.firstOrNull()?.id)
    }

    fun clearOnlineHistory() {
        store.onlineHistory = "[]"
        showHistory()
    }

    /** 从正在播放的在线曲目回到它所属的作品页。 */
    fun openOnlineFromTrack(uri: String) {
        sitePosts[uri]?.let { (key, post) ->
            selectSource(key)
            browses[key]?.open(post)
            return
        }
        val code = LibraryRepository.find(uri)?.let { WorkCode.find(it.folderPath) } ?: return
        val id = code.filter { it.isDigit() }.toLongOrNull() ?: return
        if (!online) switchOnline(true)
        openOnlineById(id)
    }

    fun openOnlineWork(work: OnlineWork, record: Boolean = true) {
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
                WorkInfoRepository.info(getApplication(), work.code, localeOf(work.code))
            }
            if (onlineWork?.id == work.id) onlineInfo = info
        }
    }

    private fun loadOnlineTracks(work: OnlineWork) {
        workJob?.cancel()
        workJob = viewModelScope.launch {
            try {
                val nodes = withContext(Dispatchers.IO) { OnlineClient.tracks(work.id) }
                if (onlineWork?.id != work.id) return@launch
                onlineGroups = OnlineTracks.groups(work, nodes, OnlineClient.cover(work.id))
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
                val work = withContext(Dispatchers.IO) { OnlineClient.work(id) }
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

    /**
     * 系列跳转前的位置：从哪个库的哪部作品跳出去的，返回时原样恢复，
     * 不停留在跳转后的站点。连续跳几部就逐层入栈、逐层返回。
     */
    private class SeriesReturn(
        /** 跳转前所在的库：local 或 asmr。 */
        val source: String,
        /** 跳转前记住的在线站点，回到本地时恢复，免得下次进在线页落在跳转后的站点。 */
        val site: String,
        val localWorks: List<String>,
        val work: OnlineWork?,
        val groups: List<OnlineGroup>?,
        val images: List<String>,
        val info: WorkInfo?,
        val marks: OnlineMarks?,
        val workError: String?,
        val scroll: Pair<Int, Int>,
    ) {
        /** 跳到的站点与作品，真正跳转时才填；返回时核对当前打开的正是它，才恢复。 */
        var destination: String = ""
        var destinationWorkId: Long? = null
        var destinationPostKey: String? = null
    }

    private val seriesReturns = mutableStateListOf<SeriesReturn>()

    /** 点系列作品那一刻的位置：查找和弹窗选站点期间先放这里，真正跳转时入栈。 */
    private var seriesOrigin: SeriesReturn? = null

    private fun seriesSnapshot() = SeriesReturn(
        currentSource, site, openWorks.toList(),
        onlineWork, onlineGroups, onlineImages, onlineInfo, workMarks, onlineWorkError, onlineWorkScroll,
    )

    /** 系列里每一部的“哪里能看”：RJ 号 → 收录它的站点（asmr.one 有就只记它；都没有是空列表）。封面上的标记读这个。 */
    val seriesLookup = mutableStateMapOf<String, List<SeriesHit>>()
    private val lookupAt = mutableMapOf<String, Long>()
    /** 结果为 null 表示这次没查准（站点出错或超时），不缓存。 */
    private val lookupJobs = mutableMapOf<String, Deferred<List<SeriesHit>?>>()

    /** 提前查的并发上限：系列一栏只在后台查看得到的几部，不一口气全发出去。 */
    private val lookupGate = kotlinx.coroutines.sync.Semaphore(3)

    private companion object {
        const val FOUND_TTL_MS = 24 * 60 * 60 * 1000L
        const val MISSING_TTL_MS = 60 * 60 * 1000L
        const val SITE_TIMEOUT_MS = 4_000L
        const val ASMR_TIMEOUT_MS = 6_000L
    }

    /** 查一部作品在哪些站点有：先 asmr.one，有就不再往下；没有才并发查各网页站点，每个站点有超时。结果缓存。 */
    private suspend fun lookupSeries(code: String): List<SeriesHit> {
        val id = code.filter { it.isDigit() }.toLongOrNull() ?: return emptyList()
        val now = System.currentTimeMillis()
        seriesLookup[code]?.let { cached ->
            val ttl = if (cached.isEmpty()) MISSING_TTL_MS else FOUND_TTL_MS
            if (now - (lookupAt[code] ?: 0L) < ttl) return cached
        }
        val job = lookupJobs.getOrPut(code) {
            viewModelScope.async {
                val asmr = withContext(Dispatchers.IO) {
                    kotlinx.coroutines.withTimeoutOrNull(ASMR_TIMEOUT_MS) { runCatching { OnlineClient.work(id) }.getOrNull() }
                }
                if (asmr != null) return@async listOf(SeriesHit(code, "asmr", "asmr.one", work = asmr))
                // 各站点的错误和超时只当作“这次没查到”，不缓存成“没有”，下次还会再查
                var unsure = false
                val found = kotlinx.coroutines.coroutineScope {
                    Sites.all.map { site ->
                        async {
                            val result = kotlinx.coroutines.withTimeoutOrNull(SITE_TIMEOUT_MS) {
                                runCatching { site.list(SiteQuery.Search(code), site.tabs.first(), 1).items }
                            }
                            if (result == null || result.isFailure) unsure = true
                            result?.getOrNull()?.firstOrNull { it.code.equals(code, true) }
                                ?.let { SeriesHit(code, site.key, site.name, post = it) }
                        }
                    }.awaitAll().filterNotNull()
                }
                if (found.isEmpty() && unsure) null else found
            }
        }
        return try {
            val result = job.await()
            if (result != null) {
                seriesLookup[code] = result
                lookupAt[code] = System.currentTimeMillis()
            }
            result.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        } finally {
            if (job.isCompleted) lookupJobs.remove(code)
        }
    }

    /** 系列一栏里看得到的几部，后台提前查好并缓存，点的时候就是现成的。 */
    fun prefetchSeries(codes: List<String>) {
        codes.forEach { code ->
            if (code in seriesLookup || code in lookupJobs) return@forEach
            viewModelScope.launch { lookupGate.withPermit { runCatching { lookupSeries(code) } } }
        }
    }

    /**
     * 打开系列里的一部：asmr.one 有就直接打开；没有才看别的站点——只有一个就直接跳过去，
     * 有多个弹窗让人选，一个都没有就提示。查过的有缓存，提前查过的点了就是现成的。
     */
    fun openSeriesWork(code: String) {
        // 先记下现在这部作品：查找要花时间，期间页面可能已经变了，返回仍要回到点的时候这部
        seriesOrigin = seriesSnapshot()
        workJob?.cancel()
        workJob = viewModelScope.launch {
            val cached = seriesLookup[code]
            if (cached == null) message = "正在查找 $code …"
            val hits = lookupSeries(code)
            message = null
            when (hits.size) {
                0 -> {
                    seriesOrigin = null
                    message = "没有站点收录 $code，可以在 DLsite 打开"
                }
                1 -> openSeriesHit(hits.first())
                else -> seriesHits = hits
            }
        }
    }

    fun openSeriesHit(hit: SeriesHit) {
        if (hit.work == null && hit.post == null) return
        seriesHits = null
        message = null
        val back = seriesOrigin ?: seriesSnapshot()
        seriesOrigin = null
        back.destination = hit.siteKey
        back.destinationWorkId = hit.work?.id
        back.destinationPostKey = hit.post?.key
        seriesReturns += back
        if (seriesReturns.size > 20) seriesReturns.removeAt(0)
        if (hit.work != null) {
            if (!online || site != "asmr") selectSource("asmr", keepSeriesReturn = true)
            openOnlineWork(hit.work)
        } else if (hit.post != null) {
            selectSource(hit.siteKey, keepSeriesReturn = true)
            browses[hit.siteKey]?.open(hit.post)
        }
    }

    /** 从 asmr.one 作品页返回：这部是点系列跳过来的，就回到跳转前的站点与作品页。 */
    fun backFromOnlineWork() {
        val back = seriesReturns.lastOrNull()
        if (back != null && back.destination == "asmr" && onlineWork?.id == back.destinationWorkId) {
            seriesReturns.removeAt(seriesReturns.lastIndex)
            restoreSeriesReturn(back)
        } else {
            closeOnlineWork()
        }
    }

    /** 从网页站点作品页返回：这部是点系列跳过来的，就回到跳转前的站点与作品页。 */
    fun backFromSiteWork(browse: SiteBrowse) {
        val back = seriesReturns.lastOrNull()
        if (back != null && back.destination == browse.site.key && browse.post?.key == back.destinationPostKey) {
            seriesReturns.removeAt(seriesReturns.lastIndex)
            restoreSeriesReturn(back)
        } else {
            browse.close()
        }
    }

    private fun restoreSeriesReturn(back: SeriesReturn) {
        browses[back.destination]?.close()
        if (back.source == "local") {
            closeOnlineWork()
            site = back.site
            store.onlineSite = back.site
            switchOnline(false)
            openWorks.clear()
            openWorks.addAll(back.localWorks)
            return
        }
        selectSource(back.source, keepSeriesReturn = true)
        val work = back.work ?: return
        if (back.source != "asmr") return
        workJob?.cancel()
        onlineWork = work
        onlineGroups = back.groups
        onlineImages = back.images
        onlineInfo = back.info
        workMarks = back.marks
        onlineWorkError = back.workError
        onlineWorkScroll = back.scroll
        // 跳走时还没加载完的部分，回来接着加载
        if (back.groups == null && back.workError == null) loadOnlineTracks(work)
        if (back.info == null) loadOnlineInfo(work)
        if (account != null && back.marks == null) loadMarks(work)
    }

    private fun loadMarks(work: OnlineWork) {
        viewModelScope.launch {
            try {
                val marks = withContext(Dispatchers.IO) { OnlineClient.marks(work.id) }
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
        mutateMarks(work, { it.copy(progress = progress) }) { OnlineClient.setProgress(work.id, progress) }

    fun toggleList(work: OnlineWork, list: OnlinePlaylist) {
        val has = workMarks?.lists?.firstOrNull { it.first.id == list.id }?.second == true
        mutateMarks(
            work,
            { marks -> marks.copy(lists = marks.lists.map { if (it.first.id == list.id) it.first to !has else it }) },
        ) {
            if (has) OnlineClient.removeFromPlaylist(list.id, work.id) else OnlineClient.addToPlaylist(list.id, work.code)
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
                    OnlineClient.createPlaylist(name.trim()).also { if (work != null) OnlineClient.addToPlaylist(it.id, work.code) }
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
                withContext(Dispatchers.IO) { OnlineClient.deletePlaylist(list.id) }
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

    fun playOnline(group: OnlineGroup, index: Int) {
        LibraryRepository.register(group.tracks)
        onlineWork?.let { store.onlineResume = Json.write(mapOf("work" to it.toMap(), "group" to group.path)) }
        play(group.tracks, index)
    }

    /** 返回错误提示，成功时为 null。 */
    suspend fun login(name: String, password: String): String? = try {
        val result = withContext(Dispatchers.IO) { OnlineClient.login(name.trim(), password) }
        OnlineClient.token = result.token
        store.onlineToken = result.token
        store.onlineUser = result.name
        account = result.name
        favoriteId = null
        playlists = null
        forgetAccountLists()
        onlineWork?.let(::loadMarks)
        syncFavorites()
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.message ?: "登录失败"
    }

    fun logout() {
        OnlineClient.token = null
        store.onlineToken = null
        store.onlineUser = null
        account = null
        favoriteId = null
        playlists = null
        workMarks = null
        progressCounts.clear()
        forgetAccountLists()
        if (onlineSource != "discover") onlineShow("discover")
    }

    fun setOnlineHost(address: String) {
        val value = address.trim().trimEnd('/').takeIf { it.startsWith("http") }
        OnlineClient.preferred = value
        store.onlineHost = value
        expireOnline()
    }

    var roots by mutableStateOf(store.roots)
        private set
    var finished by mutableStateOf(store.finishedSet())
        private set
    /** 收藏的本地作品 key。 */
    var localFavorites by mutableStateOf(
        runCatching { Json.parse(store.localFavorites).list().filterIsInstance<String>().toSet() }.getOrDefault(emptySet())
    )
        private set

    /** 收藏的作品系列：系列编号 → 系列名。 */
    val seriesFavorites = mutableStateMapOf<String, String>().also { map ->
        runCatching { Json.parse(store.seriesFavorites).obj()?.forEach { (k, v) -> if (k is String && v is String) map[k] = v } }
    }

    fun toggleSeriesFavorite(id: String, name: String) {
        if (id in seriesFavorites) seriesFavorites.remove(id) else seriesFavorites[id] = name
        store.seriesFavorites = Json.write(seriesFavorites.toMap())
        rulesChanged()
    }

    fun toggleLocalFavorite(key: String) {
        localFavorites = if (key in localFavorites) localFavorites - key else localFavorites + key
        store.localFavorites = Json.write(localFavorites.toList())
    }

    var playedAt by mutableStateOf(store.playedTimes())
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
    var message by mutableStateOf<String?>(null)

    /** 作品页的返回栈。 */
    val openWorks = mutableStateListOf<String>()
    var query by mutableStateOf("")

    /** 点标签、声优等搜索之前的本地页面（搜索词和打开着的作品），按返回键依次回去。 */
    val localBackStack = mutableStateListOf<Pair<String, List<String>>>()

    fun localSearch(text: String) {
        localBackStack += query to openWorks.toList()
        if (localBackStack.size > 20) localBackStack.removeAt(0)
        query = text
        openWorks.clear()
    }

    fun localBack() {
        val (previous, works) = localBackStack.removeLastOrNull() ?: return
        query = previous
        openWorks.clear()
        openWorks.addAll(works)
    }

    private var trackKey: String? = null
    private var subtitleKey: String? = null
    private var catalogJob: Job? = null
    private var fetchJob: Job? = null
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

    val updates = UpdateManager(app, viewModelScope, store) { state.playing }

    init {
        runCatching {
            app.contentResolver.registerContentObserver(MediaStore.Files.getContentUri("external"), true, mediaObserver)
        }
        PlaybackBus.floating.value = store.floating
        PlaybackBus.dsp.value = store.dsp
        PlaybackBus.hiRes.value = settings.hiRes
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
                    message = if (error.errorCode == PlaybackException.ERROR_CODE_IO_NO_PERMISSION) {
                        "没有访问这个文件的权限，请到设置里重新授权"
                    } else {
                        "无法播放：${error.errorCodeName}"
                    }
                }

                override fun onTimelineChanged(timeline: Timeline, reason: Int) = readQueue(c)
            })
            readQueue(c)
            restoreQueue()
        }, ContextCompat.getMainExecutor(app))

        viewModelScope.launch {
            while (isActive) {
                refresh()
                delay(200)
            }
        }
        viewModelScope.launch { loadLibrary() }
    }

    /** 先读缓存让界面尽快可用，目录扫描等首屏完成后再做。 */
    private suspend fun loadLibrary() {
        val cached = withContext(Dispatchers.IO) { LibraryRepository.load(getApplication()) }
        snapshot = cached
        rebuild().join()
        loading = false
        restoreQueue()
        if (cached.tracks.isNotEmpty()) delay(2_000)
        if (roots.isNotEmpty() && (settings.autoScan || cached.tracks.isEmpty())) rescan() else fetchInfo()
    }

    /** 把本地文件、手动设置和联网资料合成界面数据。 */
    private fun rebuild(): Job {
        catalogJob?.cancel()
        val source = snapshot
        val default = settings.infoLocale
        val chosen = locales
        val online = settings.onlineInfo
        val job = viewModelScope.launch {
            catalog = withContext(Dispatchers.IO) { buildCatalog(source, { chosen[it] ?: default }, online) }
            trackKey = null
        }
        catalogJob = job
        return job
    }

    private fun buildCatalog(source: Snapshot, locale: (String) -> String, online: Boolean): Catalog {
        val context = getApplication<Application>()
        val built = LibraryBuilder.works(source.tracks, source.extras)
        val codes = built.associate { it.key to (store.boundCode(it.key) ?: it.code) }
        val known = codes.values.filterNotNull().distinct()
        val infos = if (online) WorkInfoRepository.cachedAll(context, known, locale) else emptyMap()
        val onlineCovers = if (online) WorkInfoRepository.covers(context, known) else emptyMap()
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
        return Catalog(items, byTrack, covers)
    }

    fun workOf(uri: String): WorkItem? = catalog.workByTrack[uri]
    fun coverOf(uri: String): String? = catalog.trackCovers[uri] ?: siteCovers[uri] ?: LibraryRepository.find(uri)?.takeIf { it.uri.startsWith("http") }?.embeddedCover
    fun work(key: String): WorkItem? = works.firstOrNull { it.key == key }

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
                val previous = snapshot
                val result = withContext(Dispatchers.IO) { Scanner.scan(getApplication(), target, previous) }
                if (target != roots) {
                    scanAgain = true
                    continue
                }
                if (result != snapshot) {
                    snapshot = result
                    withContext(Dispatchers.IO) { LibraryRepository.save(getApplication(), result) }
                    rebuild().join()
                }
            } while (scanAgain)
            lastScan = SystemClock.elapsedRealtime()
            scanning = false
            relocateQueue()
            restoreQueue()
            fetchInfo()
        }
    }

    private fun fetchInfo() {
        if (!settings.onlineInfo || fetchJob?.isActive == true) return
        fetchJob = viewModelScope.launch {
            val context = getApplication<Application>()
            val codes = works.mapNotNull { it.code }.distinct()
            val pending = withContext(Dispatchers.IO) {
                codes.filter { WorkInfoRepository.needsFetch(context, it, localeOf(it)) }
            }
            if (pending.isEmpty()) return@launch
            fetching = true
            var failures = 0
            var fetched = 0
            for (code in pending) {
                when (withContext(Dispatchers.IO) { WorkInfoRepository.fetch(context, code, localeOf(code)) }) {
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
                WorkInfoRepository.forget(getApplication(), code)
                WorkInfoRepository.fetch(getApplication(), code, locale)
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
        store.saveLocale(code, locale)
        locales = store.locales()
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
        store.saveBoundCode(item.key, code)
        viewModelScope.launch {
            rebuild().join()
            work(item.key)?.let { if (code != null) refreshInfo(it) }
        }
    }

    fun setCover(item: WorkItem, uri: Uri?) {
        uri?.let(::persistRead)
        store.saveCustomCover(item.key, uri?.toString())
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
        roots = roots + uri.toString()
        store.roots = roots
        rescan()
    }

    /** 刚换过地址的曲目，扫描完成后用来更新正在播放的队列。 */
    private var movedUris = emptyMap<String, String>()

    var pickerDir: String?
        get() = store.pickerDir
        set(value) { store.pickerDir = value }

    /** 应用内选择器添加的目录。同一位置原先经系统选择器添加的记录会被它替换。 */
    fun addFolder(dir: File) {
        val path = dir.absolutePath
        fun inside(other: String) = other == path || other.startsWith("$path/")
        val replaced = roots.filter { root -> Storage.pathOf(root)?.let(::inside) == true }.toSet()
        val moved = snapshot.tracks.filter { !it.uri.startsWith("file:") }.mapNotNull { track ->
            val file = Storage.pathOf(track.uri)?.takeIf(::inside) ?: return@mapNotNull null
            track.uri to Uri.fromFile(File(file)).toString()
        }.toMap()
        store.migrate(moved)
        movedUris = moved
        finished = store.finishedSet()
        roots = roots - replaced + path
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

    suspend fun readText(uri: String): String? =
        withContext(Dispatchers.IO) { Scanner.readText(getApplication(), uri) }

    // ---- 播放 ----

    private fun readQueue(c: MediaController) {
        queue = List(c.mediaItemCount) { c.getMediaItemAt(it).mediaId }
    }

    private fun refresh() {
        val c = controller ?: return
        val uri = c.currentMediaItem?.mediaId
        val track = uri?.let(LibraryRepository::find)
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
        finished = store.finishedSet()
        playedAt = store.playedTimes()
        header = null
        if (track == null) return
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { Scanner.header(getApplication(), track.uri) }
            if (trackKey == track.uri) header = loaded
        }
    }

    private fun loadSubtitle(track: Track?) {
        val source = track?.let { t ->
            store.manualSubtitle(t.uri) ?: t.subtitleUri?.let { it to (t.subtitleName ?: "subtitle.vtt") }
        }
        val key = "${track?.uri}|${source?.first}"
        if (key == subtitleKey) return
        subtitleKey = key
        cues = emptyList()
        lyricOffset = track?.let { store.lyricOffset(it.uri) } ?: 0L
        if (source == null) return
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                Scanner.readText(getApplication(), source.first)?.let { Subtitles.parse(source.second, it) }.orEmpty()
            }
            if (key == subtitleKey) cues = loaded
        }
    }

    private fun mediaItem(track: Track): MediaItem {
        val item = workOf(track.uri)
        return MediaItem.Builder()
            .setMediaId(track.uri)
            .setUri(track.uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(item?.voices?.joinToString("、")?.takeIf { it.isNotEmpty() } ?: item?.circle ?: track.artist)
                    .setAlbumTitle(item?.title ?: track.album)
                    .setArtworkUri(coverOf(track.uri)?.let(Uri::parse))
                    .build()
            )
            .build()
    }

    private fun startPosition(uri: String) = if (settings.resume) store.position(uri) else 0L

    private fun relocateQueue() {
        val moved = movedUris
        movedUris = emptyMap()
        val c = controller ?: return
        if (moved.isEmpty() || c.mediaItemCount == 0) return
        val ids = List(c.mediaItemCount) { c.getMediaItemAt(it).mediaId }
        if (ids.none { it in moved }) return
        val current = c.currentMediaItem?.mediaId?.let { moved[it] ?: it }
        val position = c.currentPosition
        val list = ids.mapNotNull { snapshot.byUri[moved[it] ?: it] }
        if (list.isEmpty()) return
        c.setMediaItems(list.map(::mediaItem), list.indexOfFirst { it.uri == current }.coerceAtLeast(0), position)
        c.prepare()
    }

    private fun restoreQueue() {
        val c = controller ?: return
        if (c.mediaItemCount > 0 || loading) return
        val list = store.queue.mapNotNull { snapshot.byUri[it] }
        if (list.isEmpty()) {
            restoreOnline()
            return
        }
        // 权限被收回时先不恢复队列，否则一启动就报错
        if (list.any { it.uri.startsWith("file:") } && !Storage.hasAccess(getApplication())) return
        val index = list.indexOfFirst { it.uri == store.lastTrack }.coerceAtLeast(0)
        c.setMediaItems(list.map(::mediaItem), index, startPosition(list[index].uri))
        c.setPlaybackSpeed(store.speed)
        c.prepare()
    }

    private var restoreJob: Job? = null

    /** 上次听的是在线作品：重新取一次目录，把队列接回上次的曲目与位置。 */
    private fun restoreOnline() {
        if (restoreJob?.isActive == true || store.queue.none { it.startsWith("http") }) return
        val saved = store.onlineResume?.let { runCatching { Json.parse(it).obj() }.getOrNull() } ?: return
        val work = saved["work"].obj()?.let(OnlineWork::fromMap) ?: return
        val path = saved.str("group").orEmpty()
        restoreJob = viewModelScope.launch {
            try {
                val groups = withContext(Dispatchers.IO) {
                    OnlineTracks.groups(work, OnlineClient.tracks(work.id), OnlineClient.cover(work.id))
                }
                val group = groups.firstOrNull { it.path == path } ?: return@launch
                val c = controller ?: return@launch
                if (c.mediaItemCount > 0) return@launch
                LibraryRepository.register(group.tracks)
                val index = group.tracks.indexOfFirst { it.uri == store.lastTrack }.coerceAtLeast(0)
                store.queue = group.tracks.map { it.uri }
                c.setMediaItems(group.tracks.map(::mediaItem), index, startPosition(group.tracks[index].uri))
                c.setPlaybackSpeed(store.speed)
                c.prepare()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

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
        c.setMediaItems(list.map(::mediaItem), index, startPosition(track.uri))
        c.prepare()
        c.play()
    }

    /** 从上次听到的曲目接着听。 */
    /** 随机播放整组曲目。 */
    fun shufflePlay(list: List<Track>) {
        val c = controller ?: return
        if (list.isEmpty()) return
        c.shuffleModeEnabled = true
        play(list, list.indices.random())
    }

    fun resumeWork(item: WorkItem) {
        val list = item.work.tracks
        val index = list.indexOfFirst { store.position(it.uri) > 0 }
            .takeIf { it >= 0 }
            ?: list.indexOfFirst { it.uri !in store.finishedSet() }.coerceAtLeast(0)
        // 只排当前版本目录，避免 mp3 / wav 两版接连播放
        val folder = list.filter { it.folderPath == list[index].folderPath }
        play(folder, folder.indexOf(list[index]))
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

    fun trackByUri(uri: String): Track? = LibraryRepository.find(uri)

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
        viewModelScope.launch {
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
                    walk(OnlineClient.tracks(id), "")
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
            getApplication<Application>().contentResolver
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

    // ---- 设置 ----

    fun updateSettings(change: (Settings) -> Settings) {
        val old = settings
        val new = change(old)
        settings = new
        store.settings = new
        PlaybackBus.hiRes.value = new.hiRes
        if (new.onlineInfo != old.onlineInfo || new.infoLocale != old.infoLocale) {
            fetchJob?.cancel()
            fetching = false
            viewModelScope.launch {
                rebuild().join()
                fetchInfo()
            }
        }
        if (new.autoScan && !old.autoScan && roots.isNotEmpty()) rescan()
    }

    fun updateDsp(change: (DspSettings) -> DspSettings) {
        val new = change(PlaybackBus.dsp.value)
        PlaybackBus.dsp.value = new
        store.dsp = new
    }

    fun updateFloating(change: (FloatingConfig) -> FloatingConfig) {
        PlaybackBus.updateFloating(store, change)
    }

    fun onForeground() {
        foreground = true
        finished = store.finishedSet()
        playedAt = store.playedTimes()
        updates.onForeground()
        // 首次扫描由启动流程负责
        if (settings.autoScan && lastScan > 0 && SystemClock.elapsedRealtime() - lastScan > 30_000) rescan()
    }

    fun onBackground() {
        foreground = false
        updates.onBackground()
    }

    override fun onCleared() {
        getApplication<Application>().contentResolver.unregisterContentObserver(mediaObserver)
        updates.release()
        MediaController.releaseFuture(controllerFuture)
    }
}

/** 在线页的一个可返回位置：来源、关键字，以及当时打开的作品（没有则为 null）。 */
class OnlineBack(
    val source: String,
    val progress: String,
    val playlist: OnlinePlaylist?,
    val query: String,
    val order: String,
    val subtitleOnly: Boolean,
    val filters: OnlineFilters,
    val work: OnlineWork?,
    val scroll: Pair<Int, Int>,
    val searchOpen: Boolean,
)
