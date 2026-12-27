package com.nlhaiuy.asplayer

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.filter
import com.nlhaiuy.asplayer.core.AccountScope
import com.nlhaiuy.asplayer.core.CatalogItem
import com.nlhaiuy.asplayer.core.Favorite
import com.nlhaiuy.asplayer.core.LruMap
import com.nlhaiuy.asplayer.core.OnlineFilters
import com.nlhaiuy.asplayer.core.OnlineGroup
import com.nlhaiuy.asplayer.core.OnlineMarks
import com.nlhaiuy.asplayer.core.OnlinePage
import com.nlhaiuy.asplayer.core.OnlinePlaylist
import com.nlhaiuy.asplayer.core.OnlineTracks
import com.nlhaiuy.asplayer.core.OnlineWork
import com.nlhaiuy.asplayer.core.PROGRESS
import com.nlhaiuy.asplayer.core.RuleTerm
import com.nlhaiuy.asplayer.core.RuleTerms
import com.nlhaiuy.asplayer.core.SearchSyntax
import com.nlhaiuy.asplayer.core.SiteDetail
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.core.WorkInfo
import com.nlhaiuy.asplayer.core.putBounded
import com.nlhaiuy.asplayer.core.mergedPrice
import com.nlhaiuy.asplayer.data.AccountRepository
import com.nlhaiuy.asplayer.data.EmoeAccountRepository
import com.nlhaiuy.asplayer.data.AppContainer
import com.nlhaiuy.asplayer.data.FavoritesRepository
import com.nlhaiuy.asplayer.data.LibraryRepository
import com.nlhaiuy.asplayer.data.MemberChange
import com.nlhaiuy.asplayer.data.OnlineException
import com.nlhaiuy.asplayer.data.OnlineRepository
import com.nlhaiuy.asplayer.data.PlaybackRepository
import com.nlhaiuy.asplayer.data.SeriesHit
import com.nlhaiuy.asplayer.data.SeriesLookupResult
import com.nlhaiuy.asplayer.data.SettingsRepository
import com.nlhaiuy.asplayer.data.SiteBrowse
import com.nlhaiuy.asplayer.playback.PlaybackBus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 系列查找进行中：[code] 是在查的 RJ 号，[fromCode] 是发起查找的详情作品（指示只显示在来源详情）。 */
data class SeriesSearching(val code: String, val fromCode: String)

/** 系列查找结果弹窗：绑定来源详情 [fromCode]，只在来源详情的系列栏显示，不悬空到别的作品。 */
sealed interface SeriesDialog {
    val code: String
    val fromCode: String
    data class Unsure(
        override val code: String,
        override val fromCode: String,
        val result: SeriesLookupResult.Unsure,
    ) : SeriesDialog
    data class NotFound(override val code: String, override val fromCode: String) : SeriesDialog
    data class Offline(override val code: String, override val fromCode: String) : SeriesDialog
}

/** 一个成员列表此刻的同步状态：刷新与追加互斥，失败分开记（重试动作不同）。 */
data class MemberListSync(
    // 默认刷新中：进列表先确保同步，本地有数据直接显示，不先闪空状态
    val refreshing: Boolean = true,
    val appending: Boolean = false,
    val refreshError: String? = null,
    val appendError: String? = null,
    val end: Boolean = false,
)

/**
 * 在线浏览的不可变界面状态（官方 UDF：单一 UiState + StateFlow）。
 * 账号、收藏、快捷卡片封面、系列查找结果来自 Repository 的共享状态，
 * 这里镜像进 UiState；其余是在线页自己的浏览状态。
 */
data class OnlineUiState(
    /** 是否停留在在线（ASMRONE/网页站点）模式。 */
    val online: Boolean = false,
    /** 在线页的站点：asmr（ASMRONE）或 jp、a18。 */
    val site: String = "asmr",
    val account: String? = null,
    /** EMOE 账号用户名（与 ASMRONE 账号分开）；null 表示未登录 EMOE。 */
    val emoeAccount: String? = null,
    val favorites: List<Favorite> = emptyList(),
    val tileCovers: Map<String, Long> = emptyMap(),
    val seriesLookup: Map<String, List<SeriesHit>> = emptyMap(),
    /** 浏览来源：discover 发现 / favorites 收藏 / marks 收听标记 / lists 播放列表一览 / playlist 某个列表。 */
    val onlineSource: String = "discover",
    val onlineQuery: String = "",
    val onlineOrder: String = "release",
    val onlineSubtitleOnly: Boolean = false,
    val onlineFilters: OnlineFilters = OnlineFilters(),
    val onlineProgress: String = "marked",
    val onlinePlaylist: OnlinePlaylist? = null,
    /** 不分页的列表（历史）内容。 */
    val onlineWorks: List<OnlineWork> = emptyList(),
    val onlineLoading: Boolean = false,
    val onlineError: String? = null,
    /** 详情页数据按作品 id 持有：每个目的地读自己那份，系列跳转/退场动画中
     *  旧页面不被新作品覆盖、也不被提前清理成空白。 */
    val onlineDetails: Map<Long, OnlineWorkDetail> = emptyMap(),
    /** 站内标签、声优、社团目录，登录后才取得到。 */
    val onlineCatalog: List<CatalogItem>? = null,
    val playlists: List<OnlinePlaylist>? = null,
    val playlistsError: String? = null,
    /** 播放列表正在拉取（下拉刷新指示器与加载状态共用）。 */
    val playlistsRefreshing: Boolean = false,
    /** 列表封面：列表编号 → 封面作品的站内编号。 */
    val playlistCovers: Map<String, Long> = emptyMap(),
    /**
     * 标记（进度/收藏/加入列表）的单一数据源：作品 id → 标记状态。
     * 详情页、列表卡片、通知控件都读这一份；改标记更新这里并乐观同步云端，
     * 同时把成员增删落到本地库（见 MemberLists.kt），成员列表只读本地查询，
     * 只动那一条，杀进程重启也在。
     */
    val marksByWork: Map<Long, OnlineMarks> = emptyMap(),
    /** 当前账号空间各成员列表的计数（列表键 → 总数），由本地库查询派生。 */
    val memberTotals: Map<String, Int> = emptyMap(),
    /** 各成员列表的同步状态（账号空间缓存键 → 状态）：刷新/追加中与失败提示。 */
    val memberSync: Map<String, MemberListSync> = emptyMap(),
    /** DLsite 系列编号 → 系列里的全部作品，详情页的“系列”一栏用。 */
    val seriesWorks: Map<String, List<WorkInfo>> = emptyMap(),
    /** 站点详情按 RJ 号取的 DLsite 资料（系列栏用）：code → 资料，null 表示查过没有。 */
    val siteInfos: Map<String, WorkInfo?> = emptyMap(),
    /** 正在加载系列作品的系列编号：界面据此显示一次骨架占位，不先闪系列标签再闪作品。 */
    val seriesLoading: Set<String> = emptySet(),
    /** 系列查找进行中（非模态指示，不挡操作）。 */
    val seriesSearching: SeriesSearching? = null,
    /** 系列查找结果弹窗（没查准/没有收录/无网络），绑定来源详情显示。 */
    val seriesDialog: SeriesDialog? = null,
    /** 账号数据空间切换时加一，界面据此换用新空间的分页数据流（旧空间数据保留）。 */
    val pagerEpoch: Int = 0,
    val onlineHost: String = "",
    /** 已听完的曲目 uri 集合（与本地库同一份记录），目录行打勾用。 */
    val finishedTracks: Set<String> = emptySet(),
) {
    /** 当前所在的库：local（本地）、asmr、jp 或 a18。 */
    val currentSource: String get() = if (!online) "local" else site

    /** 不分页列表的总数：就是 [onlineWorks] 的条数，派生不存（审计 18）。 */
    val onlineTotal: Int get() = onlineWorks.size

    /**
     * 各收听状态下的作品数（进度页签标题用）：由 [memberTotals] 派生不存
     * （审计 18，旧实现每次计数变化都另算一份存进状态）。
     */
    val progressCounts: Map<String, Int>
        get() = PROGRESS.mapNotNull { (tier, _) ->
            memberTotals["marks|$tier"]?.let { tier to it }
        }.toMap()

    /**
     * 分区根当前小分区列表的缓存键：来源加上决定内容的条件（搜索词、排序、筛选、进度、屏蔽词）。
     * 条件相同就命中同一份缓存。历史（本地）和列表（目录）不分页，返回 null。
     * 搜索/播放列表下钻目的地自带参数，键由界面按目的地算，不走这里。
     */
    val onlineKey: String?
        get() = when (onlineSource) {
            "history", "lists" -> null
            "favorites" -> "fav"
            "marks" -> "marks|$onlineProgress"
            // 黑白名单不进缓存键：作品全量进缓存，过滤是本地查询条件，
            // 规则变化时数据流原地重新过滤，不换键、不重取网络。
            else -> "d|$onlineQuery|$onlineOrder|$onlineSubtitleOnly|${onlineFilters.tokens()}"
        }
}

/** 从正在播放的曲目回到所属作品页的目标，界面层据此入栈。 */
/** 一部在线作品的详情页数据（文件树、插图、DLsite 资料、标记），按作品 id 存放在 UiState。 */
data class OnlineWorkDetail(
    val work: OnlineWork,
    val groups: List<OnlineGroup>? = null,
    val images: List<String> = emptyList(),
    /** 图片按文件夹分组（多图时分组进网格，少图横滑）。 */
    val imageGroups: List<com.nlhaiuy.asplayer.core.FileTree.ImageGroup> = emptyList(),
    /** 台本与说明（txt/pdf，带所在文件夹），与本地详情同一节，默认折叠。 */
    val texts: List<com.nlhaiuy.asplayer.core.Extra> = emptyList(),
    val info: WorkInfo? = null,
    val error: String? = null,
)

data class OnlineTarget(val site: String, val workId: Long? = null, val postKey: String? = null)

/** 一个 ASMRONE 搜索下钻目的地的排序/字幕/筛选：与发现根部、其他搜索目的地互不覆盖。 */
data class OnlineSearchState(
    val order: String = "release",
    val subtitleOnly: Boolean = false,
    val filters: OnlineFilters = OnlineFilters(),
)

/**
 * 搜索目的地筛选状态的持有者（纯逻辑，可测）：按目的地 id 各一份，
 * 首次打开时以调用方给的默认值（发现根部当前值快照）初始化，
 * 之后改动只写自己那份，返回根部不污染发现排序/筛选。目的地移除后清理。
 */
/**
 * 黑白名单本地过滤：规则变化时对同一份 PagingData 重新过滤、原地增减条目。
 * cachedIn 必须在 combine 之前：combine 在规则变化时会把同一份 PagingData
 * 再次交给界面收集，cachedIn 在 combine 之后时底层 pageEventFlow 会被
 * 收集第二次而崩溃（Attempt to collect twice from pageEventFlow）；
 * cachedIn 在前时它共享并重放页事件，重新过滤的副本可反复收集。
 */
internal fun <T : Any> Flow<PagingData<T>>.filterWithRules(
    rules: Flow<Pair<String, String>>,
    scope: CoroutineScope,
    visible: (T, String, String) -> Boolean,
): Flow<PagingData<T>> =
    cachedIn(scope).combine(rules) { data, (block, allow) ->
        data.filter { work -> visible(work, block, allow) }
    }

/** 同上，规则为任意一份状态（黑白名单 + 本地字幕包编号集等合并条件）。 */
internal fun <T : Any, R> Flow<PagingData<T>>.filterWithRules(
    rules: Flow<R>,
    scope: CoroutineScope,
    visible: (T, R) -> Boolean,
): Flow<PagingData<T>> =
    cachedIn(scope).combine(rules) { data, rule ->
        data.filter { work -> visible(work, rule) }
    }

/**
 * 一次标记变化对某个快捷卡片列表的成员影响：[key] 是列表缓存键
 * （marks|<档位> 进度、fav 收藏、pl|<列表编号> 播放列表），[member] 为加入还是移除。
 * 本地成员行与计数都由这一份变更落盘派生，不各算各的。纯逻辑，可测。
 */
internal data class ListMembershipChange(val key: String, val member: Boolean)

/** 进度改档的成员变更：旧档列表移除、新档列表加入；同档不变。 */
internal fun progressMembershipChanges(old: String?, new: String?): List<ListMembershipChange> =
    if (old == new) emptyList() else buildList {
        old?.let { add(ListMembershipChange("marks|$it", member = false)) }
        new?.let { add(ListMembershipChange("marks|$it", member = true)) }
    }

/** 加入/移出某个播放列表的成员变更；收藏（系统标记列表）另有一份 fav 缓存，一并增删。 */
internal fun listMembershipChanges(list: OnlinePlaylist, member: Boolean): List<ListMembershipChange> =
    buildList {
        add(ListMembershipChange("pl|${list.id}", member))
        if (list.name == "__SYS_PLAYLIST_MARKED") add(ListMembershipChange("fav", member))
    }

/** 一部作品标记新旧两份之间的全部成员变更（进度改档 + 各列表加入/移出）。 */
internal fun membershipChanges(old: OnlineMarks, new: OnlineMarks): List<ListMembershipChange> {
    val changes = progressMembershipChanges(old.progress, new.progress).toMutableList()
    val oldLists = old.lists.associate { it.first.id to it }
    val newLists = new.lists.associate { it.first.id to it }
    (oldLists.keys + newLists.keys).forEach { id ->
        val was = oldLists[id]?.second == true
        val now = newLists[id]?.second == true
        if (was != now) {
            val list = (newLists[id] ?: oldLists[id])!!.first
            changes += listMembershipChanges(list, now)
        }
    }
    return changes
}

class OnlineSearchStates {
    private val states = mutableMapOf<Long, OnlineSearchState>()

    fun peek(id: Long): OnlineSearchState? = states[id]

    fun stateOf(id: Long, default: OnlineSearchState): OnlineSearchState =
        states.getOrPut(id) { default }

    fun update(id: Long, default: OnlineSearchState, transform: (OnlineSearchState) -> OnlineSearchState): OnlineSearchState {
        val next = transform(stateOf(id, default))
        states[id] = next
        return next
    }

    fun close(id: Long) { states.remove(id) }
}

/**
 * 在线浏览 ViewModel（官方 UDF）：UiState 经 StateFlow 暴露，
 * 界面事件从这里的函数进入，数据与共享状态都在 Repository 层。
 * 系列跨站跳转归这里；导航本身由界面层 Navigator 操作，这里只准备状态并回调目标。
 */
class OnlineViewModel(
    private val app: android.app.Application,
    private val onlineRepo: OnlineRepository,
    private val accountRepo: AccountRepository,
    private val emoeAccountRepo: EmoeAccountRepository,
    private val favoritesRepo: FavoritesRepository,
    private val settingsRepo: SettingsRepository,
    private val playbackRepo: PlaybackRepository,
    private val library: LibraryRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        OnlineUiState(
            online = onlineRepo.onlineMode,
            site = onlineRepo.onlineSite,
            account = accountRepo.current,
            emoeAccount = emoeAccountRepo.current,
            favorites = favoritesRepo.favorites.value,
            tileCovers = onlineRepo.tileCovers.value,
            onlineHost = accountRepo.host,
            finishedTracks = library.finished.value,
        )
    )
    val uiState: StateFlow<OnlineUiState> = _uiState.asStateFlow()

    /**
     * 根部只需要的切片（审计 18）：启动分区与消息。约 40 字段的整份状态
     * 任一变化（标记、成员同步、详情）不再让 AppRoot 整树重组。
     */
    data class RootSlice(val online: Boolean, val site: String)

    val rootSlice: StateFlow<RootSlice> = _uiState
        .map { RootSlice(it.online, it.site) }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope, SharingStarted.Eagerly,
            RootSlice(_uiState.value.online, _uiState.value.site),
        )

    private fun update(transform: (OnlineUiState) -> OnlineUiState) = _uiState.update(transform)

    private val state: OnlineUiState get() = _uiState.value

    /** 账号图标下拉切换站点后，新页面的账号图标要从上方滑入，接上手势的动画。 */
    var switchEnter = false
    /** 切站后图标入场方向：-1 从上方滑下（下拉切下一个），+1 从下方滑上（上滑切上一个）。 */
    var switchEnterDir = -1f

    /**
     * 作品网格的滚动状态按列表分别放在这里：进作品页再回来、切换页面时状态对象一直在，
     * 列表内容又来自缓存、条目 key 稳定，位置就自然停在原处。
     */
    // 缓存上限（审计 17，参照 SiteBrowse 详情缓存 60 先例）：网格/详情/成员流 60，
    // 分页流每份保留已加载页更重，取 24（约 6 个搜索词 × 4 种排序）。
    // 淘汰只摘引用，正在显示的页面自己持有对象不受影响，回来未命中才重建。
    private val grids = LruMap<String, LazyGridState>(60)

    fun gridState(key: String?): LazyGridState =
        grids.getOrPut(AccountScope.cacheKey(currentScope, key ?: "history")) { LazyGridState() }

    /** 已打开过的在线作品缓存：详情目的地按 id 进入时先用缓存撑页面，返回上一部也不重新请求。 */
    private val onlineWorkCache = LruMap<Long, OnlineWork>(60)

    /** 详情页状态按作品保留：从系列作品返回上一部时，资料/文件树/插图直接命中，不重载。 */
    private val onlineInfoCache = LruMap<Long, WorkInfo?>(60)
    private val onlineGroupsCache = LruMap<Long, List<OnlineGroup>>(60)
    private val onlineImagesCache = LruMap<Long, List<com.nlhaiuy.asplayer.core.FileTree.ImageGroup>>(60)
    private val onlineTextsCache = LruMap<Long, List<com.nlhaiuy.asplayer.core.Extra>>(60)
    private var favoriteId: String? = null
    private var workJob: Job? = null

    // 在途请求合并：阻塞式 HTTP 不响应协程取消，重复调用若各发一次就会在日志里
    // 同一秒出现两次 work/{id}、播放列表状态。同一作品只保留一份在途请求，
    // 后来的调用等同一份结果；离开页面不取消，结果进缓存，返回直接命中不重发。
    private val workInFlight = HashMap<Long, Deferred<OnlineWork?>>()
    /** 在途标记拉取按账号空间+作品占位（审计 11）：换账号后同作品可立即重拉，旧结果丢弃。 */
    private val marksInFlight = HashSet<String>()
    private val handledFavoriteSeq = HashMap<Long, Long>()
    private val infoInFlight = HashSet<Long>()
    private val tracksInFlight = HashSet<Long>()
    private val priceInFlight = HashSet<Long>()
    /** 正在等待打开的作品 id；离开作品页后清掉，请求回来只进缓存不再打开。 */
    private var pendingWorkId: Long? = null
    private var catalogJob: Job? = null
    // 进度计数按分类分别记在途与时间：旧实现全有全无缓存，任一分类失败/
    // 未齐就整批重发 5 次，且当前分类与列表分页的 review 重复请求同一份数据
    private val progressCountsInFlight = HashSet<String>()
    private val progressCountsAt = HashMap<String, Long>()
    private var playlistsJob: Job? = null
    private var playlistsAt = 0L
    private val pagers = LruMap<String, Flow<PagingData<OnlineWork>>>(24)

    /**
     * 当前黑白名单的预解析缓存（审计 42）：分页取数在 IO 线程逐作品判定，
     * 规则文本没变就复用同一份 RuleFilter，变了才重新解析一次。
     */
    @Volatile
    private var ruleFilterCache: Pair<Pair<String, String>, SearchSyntax.RuleFilter>? = null

    private fun currentRuleFilter(): SearchSyntax.RuleFilter {
        val key = settingsRepo.current.blockWords to settingsRepo.current.allowWords
        ruleFilterCache?.takeIf { it.first == key }?.let { return it.second }
        val created = SearchSyntax.RuleFilter(key.first, key.second)
        ruleFilterCache = key to created
        return created
    }
    /** 成员列表同步的在途任务（账号空间缓存键 → 任务），同一列表刷新/追加不并发。 */
    private val memberJobs = HashMap<String, Job>()

    /**
     * 成员列表作品流按账号空间+列表稳定持有（StateFlow）：界面离开组合（进详情）
     * 再回来读到的还是上一份列表，不以空列表重新起步。空列表先挂载会把网格
     * 恢复的滚动索引钳到顶部，正是成员列表跳顶的根源；null 表示还没读到第一份。
     */
    private val memberWorkFlows = LruMap<String, StateFlow<List<OnlineWork>?>>(60)
    /** 同一作品的标记变更串行：乐观更新、云端请求、确认/回滚不与下一次变更交错。 */
    private val workLocks = HashMap<Long, Mutex>()
    private fun workLock(workId: Long): Mutex = workLocks.getOrPut(workId) { Mutex() }
    private var memberCountsJob: Job? = null

    /**
     * 账号数据空间：列表缓存键、标记、播放列表、进度计数按「站点地址 + 账号」分空间。
     * 登录/退出/换接口地址只切换空间，不删数据；切回原账号原样还在。
     */
    private data class AccountSpaceState(
        val marksByWork: Map<Long, OnlineMarks> = emptyMap(),
        val playlists: List<OnlinePlaylist>? = null,
        val playlistCovers: Map<String, Long> = emptyMap(),
        val favoriteId: String? = null,
        val playlistsAt: Long = 0L,
        val progressCountsAt: Map<String, Long> = emptyMap(),
    )

    private var currentScope: String = AccountScope.of(accountRepo.host, accountRepo.current)
    private val accountSpaces = HashMap<String, AccountSpaceState>()

    /** 切到新账号空间：存下当前空间的账号相关状态，恢复目标空间的（没有则空白）。 */
    private fun switchAccountScope() {
        val target = AccountScope.of(accountRepo.host, accountRepo.current)
        if (target == currentScope) return
        accountSpaces[currentScope] = AccountSpaceState(
            marksByWork = state.marksByWork,
            playlists = state.playlists,
            playlistCovers = state.playlistCovers,
            favoriteId = favoriteId,
            playlistsAt = playlistsAt,
            progressCountsAt = progressCountsAt.toMap(),
        )
        currentScope = target
        val restored = accountSpaces[target] ?: AccountSpaceState()
        favoriteId = restored.favoriteId
        playlistsAt = restored.playlistsAt
        progressCountsAt.clear()
        progressCountsAt.putAll(restored.progressCountsAt)
        update {
            it.copy(
                marksByWork = restored.marksByWork,
                playlists = restored.playlists,
                playlistCovers = restored.playlistCovers,
                // 计数由本地库按空间派生：先清空旧空间的，新空间的随查询流到达
                memberTotals = emptyMap(),
                playlistsError = null,
                playlistsRefreshing = false,
                pagerEpoch = it.pagerEpoch + 1,
            )
        }
        collectMemberCounts()
        // 历史与快捷封面按空间隔离（审计 12）：切空间即换成该空间的数据
        onlineRepo.refreshTileCovers()
        if (state.onlineSource == "history") showHistory()
        // 账号绑定的在途拉取作废：旧结果回来会因空间校验被丢弃，
        // 先取消占位，新空间进页能立刻重拉，不被旧任务堵住
        playlistsJob?.cancel()
        catalogJob?.cancel()
    }

    /**
     * 收集当前账号空间的成员计数（本地库查询派生）：进度页签、播放列表一览与
     * 加入列表弹窗的作品数都读这一份，改标记落盘后自动跟上，不在内存里加减。
     */
    private fun collectMemberCounts() {
        memberCountsJob?.cancel()
        val scope = currentScope
        memberCountsJob = viewModelScope.launch {
            onlineRepo.members.totalsFlow(scope).collect { totals ->
                if (scope != currentScope) return@collect
                update { s ->
                    s.copy(
                        memberTotals = totals,
                        playlists = s.playlists?.map { pl ->
                            totals["pl|${pl.id}"]?.let { pl.copy(count = it) } ?: pl
                        },
                        marksByWork = s.marksByWork.mapValues { (_, marks) ->
                            marks.copy(lists = marks.lists.map { (pl, exist) ->
                                (totals["pl|${pl.id}"]?.let { pl.copy(count = it) } ?: pl) to exist
                            })
                        },
                    )
                }
            }
        }
    }

    private fun scopedKey(key: String): String = AccountScope.cacheKey(currentScope, key)

    init {
        viewModelScope.launch { accountRepo.account.collect { a -> update { it.copy(account = a) } } }
        viewModelScope.launch { emoeAccountRepo.account.collect { a -> update { it.copy(emoeAccount = a) } } }
        viewModelScope.launch { favoritesRepo.favorites.collect { f -> update { it.copy(favorites = f) } } }
        viewModelScope.launch { onlineRepo.tileCovers.collect { c -> update { it.copy(tileCovers = c) } } }
        viewModelScope.launch { onlineRepo.seriesLookup.collect { l -> update { it.copy(seriesLookup = l) } } }
        viewModelScope.launch { library.finished.collect { v -> update { it.copy(finishedTracks = v) } } }
        // 成员计数读本地库；上个进程留下的未确认操作先对账（本地成员原样显示，
        // 之后第一次刷新以站内为准），再开始收集
        collectMemberCounts()
        viewModelScope.launch { runCatching { onlineRepo.members.reconcilePendingOnStart() } }
        // 通知控件点收藏已先改完云端再写共享记录（带账号空间与序号，审计 11）：
        // 同步进标记单一数据源，详情与卡片跟着变；成员真源按事件所属空间落盘。
        // marks 还没加载（重启后未开详情就从通知收藏）也不能跳过：
        // 现取标记拿到系统列表 id 后照样落 fav+pl 成员行与计数。
        viewModelScope.launch {
            PlaybackBus.asmrFavorite.collect { favorites ->
                favorites.forEach { (workId, event) ->
                    if ((handledFavoriteSeq[workId] ?: 0L) >= event.seq) return@forEach
                    handledFavoriteSeq[workId] = event.seq
                    viewModelScope.launch {
                        workLock(workId).withLock {
                            // 已被更新的收藏事件取代（详情页刚改过）：旧事件不回滚新状态
                            val latest = PlaybackBus.asmrFavorite.value[workId]
                            if (latest != null && latest.seq > event.seq) return@withLock
                            val scope = event.scope
                            val favorite = event.favorite
                            val current = if (scope == currentScope) state.marksByWork[workId] else null
                            // 详情页路径已先改标记并落成员行，事件只是回声，不重复落盘
                            if (current != null && current.favorite == favorite) return@withLock
                            val changes: List<MemberChange>
                            var progress: String? = current?.progress
                            if (current != null) {
                                val new = current.copy(
                                    lists = current.lists.map {
                                        if (it.first.name == "__SYS_PLAYLIST_MARKED") it.first to favorite else it
                                    }
                                )
                                putMarks(workId, new)
                                changes = membershipChanges(current, new)
                                    .map { MemberChange(it.key, it.member) }
                            } else if (scope == currentScope) {
                                // marks 未加载：现取（云端已改完，取回即新状态）拿系统列表 id
                                val marks = withContext(Dispatchers.IO) {
                                    runCatching { onlineRepo.client.marks(workId) }.getOrNull()
                                }
                                if (marks != null && scope == currentScope) putMarks(workId, marks)
                                progress = marks?.progress
                                val sys = marks?.lists
                                    ?.firstOrNull { it.first.name == "__SYS_PLAYLIST_MARKED" }?.first
                                changes = if (sys != null) {
                                    listMembershipChanges(sys, favorite)
                                        .map { MemberChange(it.key, it.member) }
                                } else {
                                    listOf(MemberChange("fav", favorite))
                                }
                            } else {
                                // 事件属于旧空间且令牌已换：不能现取（会取到新账号的标记），
                                // 先落 fav 成员真源，pl 行等切回该空间同步时对账
                                changes = listOf(MemberChange("fav", favorite))
                            }
                            val work = onlineWorkCache[workId] ?: state.onlineDetails[workId]?.work
                                ?: if (changes.any { it.member }) {
                                    // 加入需要作品数据造本地行，手头没有就现取一次再增删
                                    withContext(Dispatchers.IO) {
                                        runCatching { onlineRepo.client.work(workId) }.getOrNull()
                                    }
                                } else null
                            runCatching {
                                onlineRepo.members.applyLocal(
                                    scope, work?.copy(progress = progress ?: work?.progress), workId,
                                    changes, confirmed = true,
                                )
                            }.onFailure { setMessage(it.message ?: app.getString(R.string.online_view_model_work_1)) }
                        }
                    }
                }
            }
        }
        // 黑白名单（含云端同步到达的）是本地过滤条件：规则流变化时发现/搜索
        // 数据流原地重新过滤，只动被挡/放行的条目，不重取网络、不整表重载。
        // 启动恢复防御：历史/同步/站点预加载任一异常都不应闪退，界面先起来再说
        runCatching { onlineRepo.noteTileCover("history", onlineRepo.historyWorks().firstOrNull()?.id) }
        runCatching { syncFavorites() }
        runCatching { onlineRepo.browse(state.site)?.show() }
    }

    /** 短消息走 AppMessages 通道进官方 Snackbar 队列，不再占 UiState 单槽弹弹窗。 */
    private fun setMessage(value: String?) {
        value?.let { com.nlhaiuy.asplayer.core.AppMessages.show(it) }
    }

    private fun setMessage(value: String, retry: () -> Unit) {
        com.nlhaiuy.asplayer.core.AppMessages.show(
            value, app.getString(R.string.app_message_retry), retry,
        )
    }

    // ---- 站点与来源切换 ----

    /** 网页抓取站点的浏览状态；ASMRONE 没有。 */
    fun browse(key: String): SiteBrowse? = onlineRepo.browse(key)

    /** 只看已建的站点浏览状态（关闭清理用，不触发建站，审计 45）。 */
    fun browseIfCreated(key: String): SiteBrowse? = onlineRepo.browseIfCreated(key)

    fun cover(id: Long): String = onlineRepo.cover(id)

    fun japaneseUserAgent(): String = onlineRepo.japaneseUserAgent()

    fun switchOnline(value: Boolean) {
        onlineRepo.onlineMode = value
        update { it.copy(online = value) }
    }

    fun selectSource(source: String) {
        if (source == "local") {
            switchOnline(false)
            return
        }
        onlineRepo.onlineSite = source
        update { it.copy(site = source) }
        switchOnline(true)
        val browse = onlineRepo.browse(source)
        if (browse != null && browse.shelf == "home" && browse.items.isEmpty() && !browse.loading) browse.show()
    }

    /** 下拉账号图标只在在线站点之间换；切到下一个站点，返回目标站点，界面层据此 showOnline。 */
    fun switchToNextWebsite(): String = switchWebsite(1)

    fun switchToPreviousWebsite(): String = switchWebsite(-1)

    private fun switchWebsite(step: Int): String {
        val sites = listOf("asmr", "jp", "a18", "jasmr", "emoe")
        val next = if (!state.online) state.site
            else sites[(sites.indexOf(state.site) + step).mod(sites.size)]
        switchEnter = true
        switchEnterDir = if (step > 0) -1f else 1f
        selectSource(next)
        return next
    }

    // ---- 收藏与黑白名单 ----

    fun isFavorite(kind: String, name: String, id: String = "") = favoritesRepo.isFavorite(kind, name, id)

    fun toggleFavorite(kind: String, name: String, id: String = "") =
        favoritesRepo.toggleFavorite(kind, name, id)


    fun flushFavorites() = favoritesRepo.flushFavorites()

    private fun syncFavorites() = favoritesRepo.syncFavorites { loadCatalog() }

    fun loadCatalog() {
        if (state.onlineCatalog != null || state.account == null || catalogJob?.isActive == true) return
        val scopeAtStart = currentScope
        catalogJob = viewModelScope.launch {
            val catalog = runCatching {
                withContext(Dispatchers.IO) { onlineRepo.client.catalog() }
            }.getOrNull()?.takeIf { it.isNotEmpty() }
            // 拉取途中换了账号/地址：旧目录不回填、不拿去解析新账号收藏
            if (currentScope != scopeAtStart) return@launch
            update { it.copy(onlineCatalog = catalog) }
            favoritesRepo.resolveFavorites(catalog)
        }
    }

    /** 这个标签、声优或社团是否已在黑名单里（芯片长按菜单区分屏蔽状态用）。 */
    fun isBlocked(kind: String, name: String, id: String = ""): Boolean =
        SearchSyntax.hasRuleTerm(settingsRepo.current.blockWords, kind, name, id)

    /** 屏蔽/取消屏蔽一个标签、声优或社团：写黑名单（带 id 同步），只在 ASMRONE 生效。 */
    fun toggleBlockWord(kind: String, name: String, id: String = "") {
        val blocked = isBlocked(kind, name, id)
        if (!blocked && id.isBlank()) {
            // 芯片没带 id 又解析不到：不留本地兜底，直接不屏蔽
            val resolved = state.onlineCatalog?.firstOrNull {
                it.kind == kind && it.name.equals(name, true) && it.id.isNotBlank()
            }?.id
            if (resolved == null) {
                onlineRepo.toast(app.getString(R.string.online_view_model_resolved_1, name))
                return
            }
            settingsRepo.update {
                it.copy(blockWords = SearchSyntax.append(it.blockWords, kind, name, resolved))
            }
        } else {
            settingsRepo.update {
                it.copy(
                    blockWords = if (blocked) SearchSyntax.removeTerm(it.blockWords, kind, name)
                    else SearchSyntax.append(it.blockWords, kind, name, id),
                )
            }
        }
        favoritesRepo.rulesChanged()
        onlineRepo.toast(if (blocked) app.getString(R.string.online_view_model_resolved_2, name) else app.getString(R.string.online_view_model_resolved_3, name))
    }

    /**
     * 在设置里改了黑/白名单：草稿是条目集合（id 跟条目走，不再按名称解析），
     * 保存时与打开弹窗时的基线做增删合并，再写回已存词条文本并同步到账号。
     * 编辑期间云端改过同一名单，只套草稿增删，不整段覆盖复活云端已删条目。
     */
    fun saveFilterWords(isBlock: Boolean, draft: List<RuleTerm>, base: List<RuleTerm>) {
        settingsRepo.update { current ->
            val stored = if (isBlock) current.blockWords else current.allowWords
            val merged = RuleTerms.encode(RuleTerms.merge(base, draft, RuleTerms.parseStored(stored)))
            if (isBlock) current.copy(blockWords = merged) else current.copy(allowWords = merged)
        }
        favoritesRepo.rulesChanged()
    }

    /** 同步状态与设置页手动同步/修复入口。 */
    val syncStatus get() = favoritesRepo.syncStatus
    fun manualSync() = favoritesRepo.manualSync()
    fun repairSync() = favoritesRepo.repairSync()

    /** 本地字幕包已导入编号集（卡片徽标、字幕筛选参与用）。 */
    // WhileSubscribed（审计 45）：没人看徽标时不常驻收集，编号集只在仓库里留一份
    val subpackCodes: StateFlow<Set<String>> =
        playbackRepo.subpackState.map { it.codes }.stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet(),
        )

    /** 进入 ASMRONE 时索引过期则后台刷新（仓库内单飞+1 小时节流）。 */
    fun ensureOnlineSubsFresh() = playbackRepo.ensureOnlineSubsFresh()

    /** 在线字幕源索引编号集（卡片「在线」徽标、字幕筛选参与用）；开关关时为空。 */
    val onlineSubCodes: StateFlow<Set<String>> =
        playbackRepo.onlineSubState.map { if (it.enabled) it.codes else emptySet() }.stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet(),
        )

    // ---- 列表 ----

    fun onlineFilter(
        query: String = state.onlineQuery,
        order: String = state.onlineOrder,
        subtitleOnly: Boolean = state.onlineSubtitleOnly,
        filters: OnlineFilters = state.onlineFilters,
    ) = update {
        it.copy(
            onlineQuery = query,
            onlineOrder = order,
            onlineSubtitleOnly = subtitleOnly,
            onlineFilters = filters,
        )
    }

    /**
     * 点标签、声优、社团：和基准搜索条件叠加（同时满足），已经有就不重复。
     * 基准词由界面按导航栈算（最近一层搜索的当前词，或根部发现小分区的词），
     * 返回叠加后的搜索词，界面层据此叠一个搜索下钻目的地。
     */
    fun onlineSearchQuery(token: String, base: String): String {
        val trimmed = base.trim()
        return if (trimmed.split(Regex("\\s+")).contains(token)) trimmed else "$trimmed $token".trim()
    }

    // 搜索下钻目的地各自的当前词（输入防抖提交后更新）：详情页叠加搜索时
    // 按目的地 id 取基准词，嵌套搜索互不覆盖。目的地移除后清理。
    private val searchQueries = mutableMapOf<Long, String>()

    fun noteSearchQuery(id: Long, query: String) { searchQueries[id] = query }
    fun searchQueryOf(id: Long, fallback: String): String = searchQueries[id] ?: fallback

    // 搜索下钻目的地各自的排序/字幕/筛选（见 OnlineSearchStates）
    private val searchStates = OnlineSearchStates()

    fun peekSearchState(id: Long): OnlineSearchState? = searchStates.peek(id)

    fun updateSearchState(id: Long, default: OnlineSearchState, transform: (OnlineSearchState) -> OnlineSearchState) =
        searchStates.update(id, default, transform)

    fun closeSearch(id: Long) {
        searchQueries.remove(id)
        searchStates.close(id)
    }

    /**
     * 发现/搜索某个排序的缓存键：搜索词、字幕、筛选都是目的地自己的
     * （搜索下钻传自己那份，不读发现根部共享状态），排序换成 [order]。
     */
    fun onlineKeyForOrder(
        order: String,
        query: String,
        subtitleOnly: Boolean = state.onlineSubtitleOnly,
        filters: OnlineFilters = state.onlineFilters,
    ): String = "d|$query|$order|$subtitleOnly|${filters.tokens()}"

    /** 发现/搜索某个排序的分页数据：HorizontalPager 每页一份，互不影响。成员列表不走分页，见下方。 */
    fun onlinePagerForOrder(
        order: String,
        query: String,
        subtitleOnly: Boolean = state.onlineSubtitleOnly,
        filters: OnlineFilters = state.onlineFilters,
    ): Flow<PagingData<OnlineWork>> {
        val key = scopedKey(onlineKeyForOrder(order, query, subtitleOnly, filters))
        return pagers.getOrPut(key) { buildPager(key, order, query, subtitleOnly, filters) }
    }

    fun onlineTotalFlow(key: String): Flow<Int?> = onlineRepo.totalFlow(scopedKey(key))

    private fun buildPager(
        key: String,
        order: String,
        query: String,
        subtitle: Boolean,
        filters: OnlineFilters,
    ): Flow<PagingData<OnlineWork>> {
        val scopeAtBuild = currentScope
        // 黑白名单是本地查询条件：作品全量进缓存，规则流变化时原地重新过滤，
        // 只动被挡/放行的条目，不重取网络。只过滤 ASMRONE 发现/搜索，
        // 按标签/社团 id、声优 uuid 精确匹配；自己标记、收藏的作品不隐藏。
        // 规则预解析一次复用（审计 42）：逐作品只做 id 集合判定，不再重跑正则。
        // 过滤语义不变（白名单优先、只认带 id 词条，见 SearchSyntax.RuleFilter）。
        fun visible(work: OnlineWork, rules: SearchSyntax.RuleFilter): Boolean =
            !rules.blocked(work.tagIds.values, work.circleId, work.voiceIds.values)
        // 只看有字幕含本地字幕包与在线字幕源：服务端字幕参数只认站内字幕，
        // 开启时改拉全量、本地按「站内有字幕或编号在本地包/在线索引」过滤
        fun subtitleVisible(
            work: OnlineWork,
            codes: Set<String>,
            onlineCodes: Set<String>,
        ): Boolean = !subtitle || com.nlhaiuy.asplayer.core.OnlineSubRules.subtitleVisible(
            work.hasSubtitle, work.code, codes, onlineCodes,
        )
        val pager = onlineRepo.pager(
            key = key,
            visible = { work ->
                visible(work, currentRuleFilter()) &&
                    subtitleVisible(
                        work,
                        playbackRepo.subpackState.value.codes,
                        playbackRepo.onlineSubState.value.let {
                            if (it.enabled) it.codes else emptySet()
                        },
                    )
            },
            // 发现页第一页第一部作品当作快捷卡片封面；只取没带搜索条件的默认列表
            onFirstPage = { kept ->
                if (query.isBlank() && filters.tokens().isBlank()) {
                    // 分页流按空间建：封面写回建流时的空间，换账号后旧流不污染新空间
                    kept.firstOrNull()?.let {
                        onlineRepo.noteTileCover("discover", it.id, scopeAtBuild)
                    }
                }
            },
            fetch = { page ->
                onlineRepo.client.works(page, order, false, "$query ${filters.tokens()}".trim())
                    .also { accountRepo.rememberHost() }
            },
        )
        return pager.filterWithRules(
            combine(
                // 规则变化时才重新解析一次，整页作品共用同一份 RuleFilter
                settingsRepo.settings
                    .map { it.blockWords to it.allowWords }
                    .distinctUntilChanged()
                    .map { (block, allow) -> SearchSyntax.RuleFilter(block, allow) },
                playbackRepo.subpackState.map { it.codes }.distinctUntilChanged(),
                playbackRepo.onlineSubState
                    .map { if (it.enabled) it.codes else emptySet() }
                    .distinctUntilChanged(),
            ) { rules, codes, onlineCodes -> Triple(rules, codes, onlineCodes) },
            viewModelScope,
        ) { work, (rules, codes, onlineCodes) ->
            visible(work, rules) &&
                subtitleVisible(work, codes, onlineCodes)
        }
    }

    // ---- 成员列表（进度/收藏/播放列表）：本地库真源，网络只同步进库 ----

    /**
     * 某个成员列表的作品流：只读本地关系查询（当前账号空间），不分页。
     * 流本身按列表稳定持有并保留最后一份（见 [memberWorkFlows]），
     * 界面重进不闪空、不丢滚动位置；null 是尚未读到第一份，与空列表分开。
     */
    fun memberWorks(key: String): StateFlow<List<OnlineWork>?> =
        memberWorkFlows.getOrPut(scopedKey(key)) {
            onlineRepo.members.worksFlow(currentScope, key)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
        }

    /** 某个成员列表此刻的同步状态（当前账号空间）。 */
    fun memberSync(key: String): MemberListSync =
        state.memberSync[scopedKey(key)] ?: MemberListSync()

    /**
     * 进成员列表时确保同步过：本地已有同步结果就直接显示（不自动刷新，
     * 与旧分页缓存语义一致），从没同步过才拉第一页进库。
     */
    fun ensureMemberList(key: String, source: String, playlistId: String? = null) {
        val scoped = scopedKey(key)
        if (memberJobs[scoped]?.isActive == true) return
        val scope = currentScope
        viewModelScope.launch {
            val row = runCatching { onlineRepo.members.state(scope, key) }.getOrNull()
            if (row?.synced == true) {
                updateMemberSync(scoped) { it.copy(refreshing = false, end = row.end) }
            } else {
                syncMemberList(key, source, playlistId, refresh = true)
            }
        }
    }

    /** 下拉刷新成员列表：拉第一页与本地合并，本地未确认变更优先，不被覆盖。 */
    fun refreshMemberList(key: String, source: String, playlistId: String? = null) =
        syncMemberList(key, source, playlistId, refresh = true)

    /** 滚近末尾追加下一页站内成员进库；已到底或同步中直接返回。 */
    fun appendMemberList(key: String, source: String, playlistId: String? = null) {
        val sync = memberSync(key)
        if (sync.end || sync.appending || sync.refreshing) return
        syncMemberList(key, source, playlistId, refresh = false)
    }

    /** 成员列表失败重试：追加失败重试追加，其余重试刷新。 */
    fun retryMemberList(key: String, source: String, playlistId: String? = null) {
        if (memberSync(key).appendError != null) appendMemberList(key, source, playlistId)
        else refreshMemberList(key, source, playlistId)
    }

    private fun updateMemberSync(scoped: String, transform: (MemberListSync) -> MemberListSync) =
        update { s ->
            s.copy(memberSync = s.memberSync + (scoped to transform(s.memberSync[scoped] ?: MemberListSync())))
        }

    private fun syncMemberList(key: String, source: String, playlistId: String?, refresh: Boolean) {
        val scoped = scopedKey(key)
        if (memberJobs[scoped]?.isActive == true) return
        val scope = currentScope
        memberJobs[scoped] = viewModelScope.launch {
            updateMemberSync(scoped) {
                if (refresh) it.copy(refreshing = true, refreshError = null)
                else it.copy(appending = true, appendError = null)
            }
            try {
                val row = onlineRepo.members.state(scope, key)
                if (!refresh && row?.synced == true && row.end) {
                    updateMemberSync(scoped) { it.copy(appending = false, end = true) }
                    return@launch
                }
                // 还没同步过就追加：按刷新拉第一页，不跳页
                val effectiveRefresh = refresh || row?.synced != true
                val page = if (effectiveRefresh) 1 else row.nextPage
                val fetchStartedAt = System.currentTimeMillis()
                val result = withContext(Dispatchers.IO) {
                    fetchMemberPage(source, key, playlistId, page)
                }
                accountRepo.rememberHost()
                val merged = onlineRepo.members.syncPage(scope, key, effectiveRefresh, fetchStartedAt, result)
                if (effectiveRefresh && source != "playlist") {
                    result.works.firstOrNull()?.let { onlineRepo.noteTileCover(source, it.id, scope) }
                }
                if (source == "marks") {
                    progressCountsAt[key.removePrefix("marks|")] = System.currentTimeMillis()
                }
                updateMemberSync(scoped) {
                    it.copy(refreshing = false, appending = false, end = merged.end)
                }
            } catch (e: CancellationException) {
                updateMemberSync(scoped) { it.copy(refreshing = false, appending = false) }
                throw e
            } catch (e: Exception) {
                updateMemberSync(scoped) {
                    if (refresh) it.copy(refreshing = false, refreshError = e.message ?: app.getString(R.string.online_view_model_merged_1))
                    else it.copy(appending = false, appendError = e.message ?: app.getString(R.string.online_view_model_merged_1))
                }
            } finally {
                memberJobs.remove(scoped)
            }
        }
    }

    /** 按来源取一页站内成员；须在后台线程调用（收藏夹编号可能现查）。 */
    private fun fetchMemberPage(source: String, key: String, playlistId: String?, page: Int): OnlinePage =
        when (source) {
            "favorites" -> onlineRepo.client.playlistWorks(favoriteList(), page)
            "marks" -> onlineRepo.client.reviews(page, key.removePrefix("marks|"))
            "playlist" -> onlineRepo.client.playlistWorks(
                playlistId ?: key.removePrefix("pl|"), page,
            )
            else -> OnlinePage(emptyList(), 0)
        }

    /**
     * 切换分区根的小分区（发现/进度/列表/历史）：页内状态，不换导航目的地、
     * 不产生导航历史，返回直接退出。进度分类各自保留，不被切换重置。
     */
    fun onlineShow(source: String, progress: String = state.onlineProgress) {
        update {
            it.copy(
                onlineSource = source,
                onlineProgress = progress,
            )
        }
        when (source) {
            "history" -> showHistory()
            "lists" -> {
                update { it.copy(onlineWorks = emptyList(), onlineLoading = false, onlineError = null) }
                loadPlaylists()
            }
            // 其余来源由界面按缓存键显示：缓存里有就直接用，没有或过期才请求
            else -> Unit
        }
        if (source == "marks") loadProgressCounts()
    }

    /** 点进某个播放列表（下钻目的地）：记住列表对象供标题/封面用，根部小分区仍是列表。 */
    fun selectPlaylist(playlist: OnlinePlaylist) {
        update { it.copy(onlinePlaylist = playlist) }
        // “列表”卡片的封面马上换成这个目录的封面
        (playlist.coverWork.takeIf { it > 0 } ?: state.playlistCovers[playlist.id])
            ?.let { onlineRepo.noteTileCover("lists", it) }
    }

    private fun loadProgressCounts(force: Boolean = false) {
        if (state.account == null) return
        val now = System.currentTimeMillis()
        PROGRESS.forEach { (key, _) ->
            // 当前分类总数由成员列表同步回填本地计数，进页时不重复请求
            if (!force && key == state.onlineProgress) return@forEach
            if ("$currentScope|$key" in progressCountsInFlight) return@forEach
            if (!force && key in state.progressCounts &&
                now - (progressCountsAt[key] ?: 0L) < 300_000
            ) return@forEach
            val scopeAtStart = currentScope
            progressCountsInFlight += "$scopeAtStart|$key"
            viewModelScope.launch {
                try {
                    val fetchStartedAt = System.currentTimeMillis()
                    val total = runCatching {
                        withContext(Dispatchers.IO) { onlineRepo.client.reviews(1, key).total }
                    }.getOrNull() ?: return@launch
                    // 站内总数并进本地计数（本地未确认变更优先，不覆盖）；
                    // 期间切了账号也写回操作时那个空间，计数按空间隔离
                    onlineRepo.members.seedCount(scopeAtStart, "marks|$key", total, fetchStartedAt)
                    if (currentScope == scopeAtStart) {
                        progressCountsAt[key] = System.currentTimeMillis()
                    }
                } finally {
                    progressCountsInFlight -= "$scopeAtStart|$key"
                }
            }
        }
    }

    fun loadPlaylists(force: Boolean = false) {
        // 在途合并 + 5 分钟缓存：进列表页的多个入口不再重复发 get-playlists；
        // 增删改后 playlists 置 null，缓存自然失效。下拉刷新 force 绕过缓存真拉一次
        if (playlistsJob?.isActive == true) return
        if (!force && state.playlists != null && System.currentTimeMillis() - playlistsAt < 300_000) return
        update { it.copy(playlistsError = null, playlistsRefreshing = true) }
        val scopeAtStart = currentScope
        playlistsJob = viewModelScope.launch {
            try {
                val fetchStartedAt = System.currentTimeMillis()
                val loaded = withContext(Dispatchers.IO) { onlineRepo.client.playlists() }
                if (currentScope != scopeAtStart) return@launch
                playlistsAt = System.currentTimeMillis()
                // 计数以本地库为准：先按本地计数修正一览，再把站内总数并进本地
                // （本地未确认变更优先），之后计数变化由本地查询流派生
                update { s ->
                    s.copy(playlists = loaded.map { pl ->
                        s.memberTotals["pl|${pl.id}"]?.let { pl.copy(count = it) } ?: pl
                    })
                }
                loaded.firstOrNull { it.name == "__SYS_PLAYLIST_MARKED" }?.let { marked ->
                    favoriteId = marked.id
                    onlineRepo.members.seedCount(scopeAtStart, "fav", marked.count, fetchStartedAt)
                }
                loaded.forEach { pl ->
                    onlineRepo.members.seedCount(scopeAtStart, "pl|${pl.id}", pl.count, fetchStartedAt)
                }
                val shown = loaded.filter { !it.system && it.count > 0 }
                shown.forEach { list ->
                    if (list.coverWork > 0) {
                        update { it.copy(playlistCovers = it.playlistCovers + (list.id to list.coverWork)) }
                    } else if (list.id !in state.playlistCovers) launch {
                        runCatching { withContext(Dispatchers.IO) { onlineRepo.client.playlistWorks(list.id, 1) } }
                            .getOrNull()?.works?.firstOrNull()?.let { first ->
                                if (currentScope == scopeAtStart) {
                                    update { it.copy(playlistCovers = it.playlistCovers + (list.id to first.id)) }
                                }
                                // 目录里的封面慢一步才取到：正好是当前打开的目录，就把卡片封面换成它
                                if (list.id == state.onlinePlaylist?.id) {
                                    onlineRepo.noteTileCover("lists", first.id, scopeAtStart)
                                }
                            }
                    }
                }
                // 还没打开过任何目录时，列表卡片先用第一个目录的封面；打开过的以最近打开的为准
                if ("lists" !in state.tileCovers) {
                    shown.firstOrNull()?.let { first ->
                        state.playlistCovers[first.id]?.let {
                            onlineRepo.noteTileCover("lists", it, scopeAtStart)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                update { it.copy(playlistsError = e.message ?: app.getString(R.string.online_view_model_merged_1)) }
            } finally {
                update { it.copy(playlistsRefreshing = false) }
            }
        }
    }

    /** 默认收藏夹（站内的“标记”列表）。 */
    private fun favoriteList(): String = favoriteId
        ?: state.playlists?.firstOrNull { it.name == "__SYS_PLAYLIST_MARKED" }?.id?.also { favoriteId = it }
        ?: onlineRepo.client.playlists()
        .firstOrNull { it.name == "__SYS_PLAYLIST_MARKED" }?.id?.also { favoriteId = it }
        ?: throw OnlineException(app.getString(R.string.online_view_model_favorite_list_1))

    private fun showHistory() {
        val list = onlineRepo.historyWorks()
        update {
            it.copy(onlineLoading = false, onlineError = null, onlineWorks = list)
        }
        onlineRepo.noteTileCover("history", list.firstOrNull()?.id)
    }

    /** 历史是本地数据：下拉刷新重新读一遍，返回读到的作品数。 */
    fun refreshHistory(): Int {
        showHistory()
        return state.onlineWorks.size
    }

    fun clearOnlineHistory() {
        onlineRepo.clearHistory()
        showHistory()
    }

    // ---- 作品详情 ----

    /** 详情目的地进入时确保数据对得上：已是这部就不动，有缓存用缓存，没有才按 id 请求。 */
    fun ensureOnlineWork(id: Long) {
        if (id in state.onlineDetails) return
        val cached = onlineWorkCache[id]
        if (cached != null) openOnlineWork(cached, record = false) else openOnlineById(id)
    }

    fun openOnlineWork(work: OnlineWork, record: Boolean = true) {
        onlineWorkCache[work.id] = work
        if (record) {
            onlineRepo.recordHistory(work)
            if (state.onlineSource == "history") showHistory()
        }
        update { s ->
            val old = s.onlineDetails[work.id]
            s.copy(onlineDetails = s.onlineDetails + (work.id to OnlineWorkDetail(
                work = work,
                groups = old?.groups ?: onlineGroupsCache[work.id],
                images = old?.images?.takeIf { it.isNotEmpty() }
                    ?: onlineImagesCache[work.id].orEmpty().flatMap { it.urls },
                imageGroups = old?.imageGroups?.takeIf { it.isNotEmpty() }
                    ?: onlineImagesCache[work.id].orEmpty(),
                texts = old?.texts?.takeIf { it.isNotEmpty() } ?: onlineTextsCache[work.id].orEmpty(),
                info = old?.info ?: onlineInfoCache[work.id],
                error = null,
            )))
        }
        if (state.account != null) loadMarks(work)
        loadOnlineInfo(work)
        loadOnlineTracks(work)
        if (work.price < 0) loadOnlinePrice(work)
    }

    /**
     * 旧缓存作品没有价格字段（price=-1）：详情打开时按 id 补取一次作品资料
     * 只并价格回来。无论从最新/热门/搜索/系列/收藏/历史哪个入口进详情都走
     * openOnlineWork，这一条覆盖全部入口；补取失败保持未知、不显示。
     */
    private fun loadOnlinePrice(work: OnlineWork) {
        if (!priceInFlight.add(work.id)) return
        viewModelScope.launch {
            try {
                val fetched = withContext(Dispatchers.IO) {
                    runCatching { onlineRepo.client.work(work.id) }.getOrNull()
                }
                val merged = (onlineWorkCache[work.id] ?: work).mergedPrice(fetched)
                if (merged.price >= 0) {
                    onlineWorkCache[work.id] = merged
                    updateDetail(work.id) { it.copy(work = it.work.mergedPrice(fetched)) }
                    // 历史行也更新成带价格的，下次从历史进不再补取
                    if (state.onlineDetails.containsKey(work.id)) onlineRepo.recordHistory(merged)
                }
            } finally {
                priceInFlight.remove(work.id)
            }
        }
    }

    /** 读在线台本/说明文本（与本地共用读取，含编码探测与大小上限）。 */
    suspend fun readOnlineText(url: String): String? =
        withContext(Dispatchers.IO) { library.readText(url) }

    /** 在线 pdf 备成本地文件给内置查看器。 */
    suspend fun readOnlinePdf(url: String): java.io.File? =
        withContext(Dispatchers.IO) { library.pdfFile(url) }

    /** 补 DLsite 资料（系列、剧本、插画等），回来时资料还没到就再补一次。 */
    private fun loadOnlineInfo(work: OnlineWork) {
        if (work.id in onlineInfoCache || !infoInFlight.add(work.id)) return
        viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) {
                    onlineRepo.workInfo(work.code, library.localeOf(work.code, settingsRepo.current.infoLocale))
                }
                // 失败（null）不进缓存，下次进页可重试；成功才缓存复用
                if (info != null) onlineInfoCache[work.id] = info
                updateDetail(work.id) { it.copy(info = info) }
            } finally {
                infoInFlight.remove(work.id)
            }
        }
    }

    private fun loadOnlineTracks(work: OnlineWork) {
        if (work.id in onlineGroupsCache || !tracksInFlight.add(work.id)) return
        workJob = viewModelScope.launch {
            try {
                val nodes = withContext(Dispatchers.IO) { onlineRepo.client.tracks(work.id) }
                // 分组/图片/台本整理在后台算：大作品上千文件时不在主线程卡详情页
                val (groups, imageGroups, texts) = withContext(Dispatchers.Default) {
                    Triple(
                        OnlineTracks.groups(work, nodes, onlineRepo.cover(work.id)),
                        OnlineTracks.imageGroups(nodes),
                        OnlineTracks.documents(nodes),
                    )
                }
                onlineGroupsCache[work.id] = groups
                onlineImagesCache[work.id] = imageGroups
                onlineTextsCache[work.id] = texts
                updateDetail(work.id) {
                    it.copy(
                        groups = groups,
                        images = imageGroups.flatMap { g -> g.urls },
                        imageGroups = imageGroups,
                        texts = texts,
                        error = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateDetail(work.id) { it.copy(error = e.message ?: app.getString(R.string.online_view_model_merged_1)) }
            } finally {
                tracksInFlight.remove(work.id)
            }
        }
    }

    /** 通过其他语言版本的站内编号打开。同一 id 的在途请求只发一次，后来的调用等同一份。 */
    fun openOnlineById(id: Long) {
        pendingWorkId = id
        val deferred = workInFlight.getOrPut(id) {
            viewModelScope.async(Dispatchers.IO) {
                try {
                    onlineRepo.client.work(id)
                } finally {
                    // 完成即移出在途表；结果进作品缓存，离开再回来直接命中不重发
                    withContext(Dispatchers.Main) { workInFlight.remove(id) }
                }
            }
        }
        viewModelScope.launch {
            try {
                val work = deferred.await()
                if (work != null) {
                    onlineWorkCache[work.id] = work
                    // 已离开作品页就只留缓存，不把页面重新打开
                    if (pendingWorkId == id) openOnlineWork(work)
                } else if (pendingWorkId == id) {
                    setMessage(app.getString(R.string.online_view_model_work_2)) { openOnlineById(id) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (pendingWorkId == id) setMessage(e.message ?: app.getString(R.string.online_view_model_work_1)) { openOnlineById(id) }
            }
        }
    }

    /** 更新某部作品的详情数据；目的地已移除（条目不在）时不复活，结果只进缓存。 */
    private fun updateDetail(id: Long, transform: (OnlineWorkDetail) -> OnlineWorkDetail) =
        update { s -> s.onlineDetails[id]?.let { s.copy(onlineDetails = s.onlineDetails + (id to transform(it))) } ?: s }

    /**
     * 详情目的地真正移除后（Navigation 3 onPop）才清理该 id 的详情数据：
     * 退场动画期间页面仍读自己那份数据，不会变空白。
     * 不取消在途请求：阻塞式 HTTP 取消不掉，结果回来进缓存复用。
     */
    fun closeOnlineWork(id: Long) {
        if (pendingWorkId == id) pendingWorkId = null
        update { it.copy(onlineDetails = it.onlineDetails - id) }
    }

    private val siteInfoLoading = HashSet<String>()

    /** 站点详情补 DLsite 资料（系列栏与本地/ASMRONE 统一）：按 RJ 号取，查过（含没有）不重复取。 */
    fun loadSiteInfo(code: String) {
        if (code in state.siteInfos || code in siteInfoLoading) return
        siteInfoLoading += code
        viewModelScope.launch {
            val info = runCatching {
                withContext(Dispatchers.IO) {
                    onlineRepo.workInfo(code, library.localeOf(code, settingsRepo.current.infoLocale))
                }
            }.getOrNull()
            siteInfoLoading -= code
            update { it.copy(siteInfos = it.siteInfos.putBounded(code, info, 60)) }
        }
    }

    /** DLsite 系列作品列表，详情页的“系列”一栏用。 */
    fun loadSeries(titleId: String, code: String) {
        // 已有结果（含空结果）或正在加载就不再取：从系列作品返回时直接命中，不重载。
        // 底层 WorkInfoRepository 还有 Room 缓存（24 小时），进程重启后也不必联网。
        if (titleId in state.seriesWorks || titleId in state.seriesLoading) return
        update { it.copy(seriesLoading = it.seriesLoading + titleId) }
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) {
                onlineRepo.seriesWorks(titleId, library.localeOf(code, settingsRepo.current.infoLocale))
            }
            update {
                it.copy(
                    seriesWorks = it.seriesWorks.putBounded(titleId, list, 60),
                    seriesLoading = it.seriesLoading - titleId,
                )
            }
        }
    }

    // ---- 系列跨站跳转 ----

    /** 系列一栏里看得到的几部，后台提前查好并缓存，点的时候就是现成的。 */
    fun prefetchSeries(codes: List<String>) = onlineRepo.prefetchSeries(codes)

    /**
     * 全站搜索一轮会话：五在线站搜一个 RJ 号，先预填系列缓存与上次每站结果、
     * 只现查没查准/未知站；[onlyKeys] 单站/全部重试，[forceAll] 下拉强制全查。
     * 返回会话 Job，离开页面取消只停回调、不误取消共享查询（见 OnlineRepository）。
     */
    fun searchAllSites(
        code: String,
        forceAll: Boolean = false,
        onlyKeys: Set<String>? = null,
        onUpdate: (com.nlhaiuy.asplayer.data.AllSitesUpdate) -> Unit,
    ): kotlinx.coroutines.Job = onlineRepo.searchAllSites(code, forceAll, onlyKeys, onUpdate)

    /**
     * 打开系列里的一部：五站并行查、等 ASMRONE 定案（见 OnlineRepository.lookupSeries），
     * 找到直接跳，没查准/没有收录/无网络弹绑定来源详情的弹窗。[retry] 是弹窗重试，
     * 只重查上次没查准的站。查找中显示非模态指示，不挡操作。
     */
    fun openSeriesWork(code: String, fromCode: String, retry: Boolean = false, onHit: (SeriesHit) -> Unit) {
        workJob?.cancel()
        workJob = viewModelScope.launch {
            val uncached = state.seriesLookup[code] == null
            if (uncached) {
                update { it.copy(seriesSearching = SeriesSearching(code, fromCode), seriesDialog = null) }
            }
            val result = onlineRepo.lookupSeries(code, retryOnlyUnsure = retry)
            update { it.copy(seriesSearching = null) }
            // 预查未命中就点按：查找结果刚写进缓存，系列卡要先重组注册共享元素，
            // 等几帧再入栈，否则目标详情进场时源卡还没注册、没有飞行。
            if (uncached && result is SeriesLookupResult.Found) kotlinx.coroutines.delay(64)
            when (result) {
                is SeriesLookupResult.Found -> openSeriesHit(result.hit, onHit)
                SeriesLookupResult.NotFound ->
                    update { it.copy(seriesDialog = SeriesDialog.NotFound(code, fromCode)) }
                is SeriesLookupResult.Unsure ->
                    update { it.copy(seriesDialog = SeriesDialog.Unsure(code, fromCode, result)) }
                SeriesLookupResult.Offline ->
                    update { it.copy(seriesDialog = SeriesDialog.Offline(code, fromCode)) }
            }
        }
    }

    fun openSeriesHit(hit: SeriesHit, onHit: (SeriesHit) -> Unit) {
        if (hit.work == null && hit.post == null) return
        update { it.copy(seriesDialog = null, seriesSearching = null) }
        // 详情按 id / site+postKey 加载，不切 source：selectSource 会持久化在线站点，
        // 返回原分区后列表状态与下次启动分区都会被污染。
        if (hit.work != null) {
            openOnlineWork(hit.work)
        } else if (hit.post != null) {
            onlineRepo.browse(hit.siteKey)?.open(hit.post)
        }
        onHit(hit)
    }

    fun dismissSeriesDialog() = update { it.copy(seriesDialog = null) }

    /** 切到别的作品详情时清掉不属于它的待弹弹窗，堵悬空错位。 */
    fun clearSeriesDialogIfFromOther(fromCode: String) {
        if (state.seriesDialog?.fromCode != null && state.seriesDialog?.fromCode != fromCode) {
            update { it.copy(seriesDialog = null) }
        }
    }

    /** 从正在播放的在线曲目回到它所属的作品页；返回目标供界面层入栈，找不到返回 null。 */
    fun openOnlineFromTrack(uri: String): OnlineTarget? {
        val target = playbackRepo.onlineTargetOf(uri) ?: return null
        // 同系列跳转：详情按 id / site+postKey 加载，不切 source 污染原分区状态。
        if (target.postKey != null) {
            target.post?.let { onlineRepo.browse(target.site)?.open(it) }
        }
        return OnlineTarget(target.site, target.workId, target.postKey)
    }

    // ---- 播放 ----

    fun playOnline(work: OnlineWork, group: OnlineGroup, index: Int) =
        playbackRepo.playOnline(work, group, index)

    /** 播放网页站点的作品；一个音频带章节时，[startSeconds] 跳到该章节。 */
    fun playSite(siteKey: String, post: SitePost, detail: SiteDetail, startSeconds: Int = 0, chinese: Boolean = false, startIndex: Int = 0) {
        if (!playbackRepo.playSite(siteKey, post, detail, startSeconds, chinese, startIndex)) {
            setMessage(app.getString(R.string.online_view_model_play_site_1))
        } else {
            // EMOE 登录后把这次播放上报云端历史（其他站点 browse 无 cloud，内部直接返回）
            browse(siteKey)?.reportPlayed(post, detail.streams.map { it.label }, startIndex, startSeconds)
        }
    }

    // ---- 账号操作（标记、进度、播放列表） ----

    /**
     * 写标记单一数据源。只写标记本身：计数与列表成员由本地库成员变更派生，
     * 首次拉到标记（loadMarks）不算成员变化、
     * 不动计数，免得与站内已含这部作品的计数重复计算。
     */
    private fun putMarks(workId: Long, marks: OnlineMarks) {
        update { s -> s.copy(marksByWork = s.marksByWork + (workId to marks)) }
    }

    private fun loadMarks(work: OnlineWork) {
        // 在途占位绑账号空间（审计 11）：换账号后同作品可立即重拉，
        // 旧空间慢返回的结果丢弃、不回填新空间标记
        val scopeAtStart = currentScope
        if (work.id in state.marksByWork || !marksInFlight.add("$scopeAtStart|${work.id}")) return
        viewModelScope.launch {
            try {
                val marks = withContext(Dispatchers.IO) { onlineRepo.client.marks(work.id) }
                if (currentScope != scopeAtStart) return@launch
                putMarks(work.id, marks)
                // 详情拉到的收藏状态同步给通知控件，不等它自己切歌时再拉
                PlaybackBus.noteAsmrFavorite(work.id, marks.favorite, scopeAtStart)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            } finally {
                marksInFlight.remove("$scopeAtStart|${work.id}")
            }
        }
    }

    /**
     * 乐观更新标记（调用方已持同一作品的锁）：先写单一数据源（详情/卡片/通知
     * 立刻变）并把成员增删落到本地行（列表只动那一条、计数随查询派生），
     * 再同步云端；成功确认本地操作，失败把标记与本地行一起回滚并提示。
     * [changes] 由调用方按改前状态算好：标记还没拉到时（卡片长按想听）
     * 改前进度以作品行上的为准，成员照样立刻增删，不等标记拉回。
     * 本地落盘完成才发云端请求，确认不会跑到落盘前面。
     */
    private suspend fun mutateMarks(
        work: OnlineWork,
        change: (OnlineMarks) -> OnlineMarks,
        changes: List<ListMembershipChange>,
        request: suspend () -> Unit,
    ) {
        val scopeAtStart = currentScope
        val memberChanges = changes.map { MemberChange(it.key, it.member) }
        val before = state.marksByWork[work.id]
        val after = before?.let(change)
        if (before != null && after != null) {
            putMarks(work.id, after)
            PlaybackBus.noteAsmrFavorite(work.id, after.favorite, scopeAtStart)
        }
        // 本地行里的进度字段写改后值：标记还没拉到时卡片先读行上的进度
        val afterProgress = change(before ?: OnlineMarks(work.progress, emptyList())).progress
        try {
            onlineRepo.members.applyLocal(
                scopeAtStart, work.copy(progress = afterProgress), work.id,
                memberChanges, confirmed = false,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 本地落盘失败就不发云端请求，标记恢复原样并提示，不让两边不一致
            if (before != null && currentScope == scopeAtStart) {
                putMarks(work.id, before)
                PlaybackBus.noteAsmrFavorite(work.id, before.favorite, scopeAtStart)
            }
            setMessage(e.message ?: app.getString(R.string.online_view_model_work_1))
            return
        }
        try {
            // 发云端请求前账号已切换：令牌已是新账号的，不能拿它改旧空间的标记，
            // 本地乐观行回滚、操作取消（审计 11 同类）
            if (currentScope != scopeAtStart) {
                onlineRepo.members.rollback(
                    scopeAtStart,
                    work.copy(progress = before?.progress ?: work.progress),
                    work.id, memberChanges,
                )
                setMessage(app.getString(R.string.online_view_model_after_progress_1))
                return
            }
            withContext(Dispatchers.IO) { request() }
            onlineRepo.members.confirm(scopeAtStart, work.id, memberChanges)
            if (before == null) loadMarks(work)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (before != null && currentScope == scopeAtStart) {
                putMarks(work.id, before)
                PlaybackBus.noteAsmrFavorite(work.id, before.favorite, scopeAtStart)
            }
            // 成员回滚按操作时的账号空间落盘，期间切了账号也写回原空间
            onlineRepo.members.rollback(
                scopeAtStart,
                work.copy(progress = before?.progress ?: work.progress),
                work.id, memberChanges,
            )
            setMessage(e.message ?: app.getString(R.string.online_view_model_work_1))
        }
    }

    fun setProgress(work: OnlineWork, progress: String?) {
        viewModelScope.launch {
            workLock(work.id).withLock {
                val old = state.marksByWork[work.id]?.progress ?: work.progress
                mutateMarks(
                    work,
                    { it.copy(progress = progress) },
                    progressMembershipChanges(old, progress),
                ) {
                    onlineRepo.client.setProgress(work.id, progress)
                }
            }
        }
    }

    fun toggleList(work: OnlineWork, list: OnlinePlaylist) {
        viewModelScope.launch {
            workLock(work.id).withLock {
                val has = state.marksByWork[work.id]?.lists
                    ?.firstOrNull { it.first.id == list.id }?.second == true
                mutateMarks(
                    work,
                    { marks ->
                        marks.copy(lists = marks.lists.map {
                            if (it.first.id == list.id) it.first to !has else it
                        })
                    },
                    listMembershipChanges(list, member = !has),
                ) {
                    if (has) onlineRepo.client.removeFromPlaylist(list.id, work.id)
                    else onlineRepo.client.addToPlaylist(list.id, work.code)
                }
            }
        }
    }

    /** 新建播放列表并把当前作品放进去。 */
    fun createPlaylist(name: String, work: OnlineWork?) {
        val scopeAtStart = currentScope
        viewModelScope.launch {
            try {
                val created = withContext(Dispatchers.IO) {
                    onlineRepo.client.createPlaylist(name.trim())
                        .also { if (work != null) onlineRepo.client.addToPlaylist(it.id, work.code) }
                }
                // 云端已建好并加入：本地成员与计数按已确认落盘
                if (work != null) {
                    workLock(work.id).withLock {
                        state.marksByWork[work.id]?.let {
                            putMarks(work.id, it.copy(lists = it.lists + (created.copy(count = 1) to true)))
                        }
                        onlineRepo.members.applyLocal(
                            scopeAtStart,
                            work.copy(progress = state.marksByWork[work.id]?.progress ?: work.progress),
                            work.id,
                            listMembershipChanges(created, member = true)
                                .map { MemberChange(it.key, it.member) },
                            confirmed = true,
                        )
                    }
                }
                onlineRepo.members.seedNewList(
                    scopeAtStart, "pl|${created.id}", if (work != null) 1 else created.count,
                )
                // 新列表原地插入一览，不整表重拉
                update { s -> s.copy(playlists = s.playlists?.let { list ->
                    if (list.any { it.id == created.id }) list else list + created.copy(count = if (work != null) 1 else created.count)
                }) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setMessage(e.message ?: app.getString(R.string.online_view_model_created_1)) { createPlaylist(name, work) }
            }
        }
    }

    fun editPlaylist(list: OnlinePlaylist, name: String, description: String) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { onlineRepo.client.editPlaylist(list.id, name.trim(), description) }
                update {
                    it.copy(playlists = it.playlists?.map { p ->
                        if (p.id == list.id) p.copy(name = name.trim(), description = description) else p
                    })
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setMessage(e.message ?: app.getString(R.string.online_view_model_edit_playlist_1)) { editPlaylist(list, name, description) }
            }
        }
    }

    fun deletePlaylist(list: OnlinePlaylist) {
        val scopeAtStart = currentScope
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { onlineRepo.client.deletePlaylist(list.id) }
                // 本地成员关系、计数与操作一并删，不留残留
                onlineRepo.members.deleteList(scopeAtStart, "pl|${list.id}")
                update { it.copy(playlists = it.playlists?.filter { p -> p.id != list.id }) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setMessage(e.message ?: app.getString(R.string.online_view_model_scope_at_start_1)) { deletePlaylist(list) }
            }
        }
    }

    /** 返回错误提示，成功时为 null。 */
    suspend fun login(name: String, password: String): String? {
        val error = accountRepo.login(name, password)
        if (error != null) return error
        // 切到该账号的数据空间（旧空间保留，切回来还在）
        switchAccountScope()
        state.onlineDetails.values.forEach { loadMarks(it.work) }
        syncFavorites()
        return null
    }

    fun logout() {
        favoritesRepo.onLogout()
        viewModelScope.launch {
            accountRepo.logout()
            // 切回未登录空间：账号数据留在原空间，不删
            switchAccountScope()
            if (state.onlineSource != "discover") onlineShow("discover")
        }
    }

    /** EMOE 登录：成功后立刻拉云端与本地架合并。返回错误提示，成功时为 null。 */
    suspend fun emoeLogin(name: String, password: String): String? {
        val error = emoeAccountRepo.login(name, password)
        if (error != null) return error
        viewModelScope.launch { onlineRepo.browse("emoe")?.syncCloud(force = true) }
        return null
    }

    /** EMOE 退出：只清令牌，本地架保留最后同步的快照继续用。 */
    fun emoeLogout() {
        viewModelScope.launch { emoeAccountRepo.logout() }
    }

    /**
     * 设置接口地址（空串=恢复默认，审计 23）：校验 https，换来源先清旧令牌退出登录。
     * 返回结果供输入框回显与提示；校验失败不改任何状态。
     */
    suspend fun setOnlineHost(address: String): AccountRepository.HostChange {
        // 换来源将清令牌：先按旧账号把同步快照归入未登录桶，再改址清登录
        if (hostChangeClearsLogin(address)) favoritesRepo.onLogout()
        val result = accountRepo.setHost(address)
        if (result.error != null) return result
        update { it.copy(onlineHost = accountRepo.host) }
        // 接口地址也是空间的一部分：换地址切空间，旧地址数据保留
        switchAccountScope()
        return result
    }

    /** 当前是否登录且改到 [address] 会换来源（界面据此先提示将退出登录）。 */
    fun hostChangeClearsLogin(address: String): Boolean {
        if (accountRepo.current == null) return false
        val target = when (val parsed = com.nlhaiuy.asplayer.core.HostAddress.parse(address)) {
            is com.nlhaiuy.asplayer.core.HostAddress.Result.Valid -> parsed.address
            is com.nlhaiuy.asplayer.core.HostAddress.Result.Default ->
                onlineRepo.client.defaults.first()
            is com.nlhaiuy.asplayer.core.HostAddress.Result.Invalid -> return false
        }
        return !com.nlhaiuy.asplayer.core.HostAddress.sameOrigin(accountRepo.host, target)
    }

    companion object {
        /** 手动 DI 的 ViewModel factory（官方推荐的轻量方案）。 */
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                OnlineViewModel(
                    container.application,
                    container.online,
                    container.account,
                    container.emoeAccount,
                    container.favorites,
                    container.settings,
                    container.playback,
                    container.library,
                )
            }
        }
    }
}
