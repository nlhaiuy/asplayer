@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nlhaiuy.asplayer.ui

import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.foundation.lazy.LazyColumn
import com.nlhaiuy.asplayer.core.OnlinePlaylist
import com.nlhaiuy.asplayer.core.Asmr18
import com.nlhaiuy.asplayer.core.Japanese
import com.nlhaiuy.asplayer.core.PartitionNames
import com.nlhaiuy.asplayer.core.PROGRESS
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Add
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material3.Badge
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.material3.FloatingActionButton
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import com.nlhaiuy.asplayer.diagnostics.DebugLog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import com.nlhaiuy.asplayer.OnlineSearchState
import com.nlhaiuy.asplayer.OnlineViewModel
import com.nlhaiuy.asplayer.PlaybackViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.core.OnlineWork
import com.nlhaiuy.asplayer.core.OnlineFilters
import com.nlhaiuy.asplayer.core.SearchSyntax
import com.nlhaiuy.asplayer.core.OnlineKinds
import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.core.WorkCode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val ASMR_SITE = "https://asmr.one/work/"

private val TILES = listOf("discover", "marks", "lists", "history")

private val ORDERS = listOf(
    "release" to "最新",
    "popular" to "热门",
    "dl_count" to "销量",
    "rate_average_2dp" to "评分",
)

/**
 * ASMRONE 列表页的三种形态：分区根（小分区页内切换）、搜索下钻（自带搜索词）、
 * 播放列表下钻（自带列表 id）。下钻形态不读共享的根部小分区状态，
 * 上下层同时组合时各显示各的，返回不靠状态回滚。
 */
private data class OnlineListMode(
    val sourceOverride: String? = null,
    val searchId: Long? = null,
    val initialQuery: String = "",
    val playlistId: String? = null,
    val playlistLabel: String = "",
) {
    val isRoot: Boolean get() = sourceOverride == null
}

/** ASMRONE 分区根：发现/进度/列表/历史是页内小分区。 */
@Composable
internal fun OnlineHost(online: OnlineViewModel, playback: PlaybackViewModel, navigator: Navigator, onSettings: () -> Unit) {
    OnlineScreen(online, navigator, OnlineListMode(), onSettings)
}

/** ASMRONE 搜索下钻目的地。 */
@Composable
internal fun OnlineSearchHost(online: OnlineViewModel, navigator: Navigator, key: OnlineSearchKey, onSettings: () -> Unit) {
    OnlineScreen(online, navigator, OnlineListMode("discover", key.id, key.query), onSettings)
}

/** ASMRONE 播放列表下钻目的地。 */
@Composable
internal fun OnlinePlaylistHost(online: OnlineViewModel, navigator: Navigator, key: OnlinePlaylistKey, onSettings: () -> Unit) {
    OnlineScreen(online, navigator, OnlineListMode("playlist", playlistId = key.id, playlistLabel = key.label), onSettings)
}

/** 旧版目的地恢复映射：搜索/播放列表按旧字段渲染，其余按小分区对齐根部状态。 */
@Composable
internal fun OnlineLegacyHost(online: OnlineViewModel, navigator: Navigator, key: OnlineKey, onSettings: () -> Unit) {
    val state by online.uiState.collectAsStateWithLifecycle()
    when {
        key.search -> OnlineScreen(online, navigator, OnlineListMode("discover", -1L, key.query), onSettings)
        key.source == "playlist" -> OnlineScreen(
            online, navigator,
            OnlineListMode("playlist", playlistId = state.onlinePlaylist?.id, playlistLabel = state.onlinePlaylist?.label.orEmpty()),
            onSettings,
        )
        else -> {
            LaunchedEffect(key) { if (key.source != state.onlineSource) online.onlineShow(key.source) }
            OnlineScreen(online, navigator, OnlineListMode(), onSettings)
        }
    }
}

/** ASMRONE 作品详情目的地：按 id 加载，数据不匹配才请求。 */
@Composable
internal fun OnlineWorkHost(online: OnlineViewModel, playback: PlaybackViewModel, navigator: Navigator, id: Long) {
    val state by online.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(id) { online.ensureOnlineWork(id) }
    val work = state.onlineDetails[id]?.work
    if (work != null) OnlineWorkScreen(online, playback, navigator, work)
    else Box(Modifier.fillMaxSize())
}

/** 长按芯片的菜单：收藏或取消收藏，以及屏蔽（写进设置里的屏蔽关键词）。 */
private fun OnlineViewModel.pillActions(kind: String, name: String, id: String = ""): List<Pair<String, () -> Unit>> = listOf(
    favoriteActionLabel(isFavorite(kind, name, id)) to { toggleFavorite(kind, name, id) },
    "屏蔽这个${OnlineKinds.label(kind)}" to { blockWord(kind, name) },
)

private fun formatsOf(tracks: List<com.nlhaiuy.asplayer.core.Track>): String =
    tracks.map { it.fileName.substringAfterLast('.', "").uppercase() }.filter { it.isNotEmpty() }.distinct().joinToString("/").ifEmpty { "音频" }

private fun searchToken(kind: String, name: String) = "\$$kind:$name\$"

/**
 * 搜索框下面的联想：没输入（或刚输完一个词）时是收藏，输入时按正在输的最后一个词联想标签、声优、社团。
 * 点中后把那个词换成 `$类型:名称$` 并留一个空格，可以接着输入下一个词条。
 */
@Composable
private fun SearchAssist(online: OnlineViewModel, text: String, onText: (String) -> Unit) {
    val state by online.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state.account) { online.loadCatalog() }
    val last = if (text.endsWith(" ")) "" else text.substringAfterLast(' ')
    val items: List<Triple<String, String, String>> = if (last.isBlank()) emptyList() else {
        state.onlineCatalog?.let { OnlineKinds.suggest(it, last, 4) }.orEmpty().map { Triple(it.kind, it.name, it.id) }
    }
    if (items.isEmpty()) {
        val hint = when {
            last.isBlank() -> null
            state.account == null -> "登录后输入时会联想标签、声优、社团"
            state.onlineCatalog == null -> "正在加载联想…"
            else -> null
        }
        if (hint != null) Text(hint, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    LazyRow(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(items) { (kind, name, id) ->
            Pill(
                "${OnlineKinds.label(kind)} · $name",
                kindContainer(kind),
                actions = online.pillActions(kind, name, id),
            ) { onText(text.dropLast(last.length) + SearchSyntax.token(kind, name) + " ") }
        }
    }
}

private fun count(value: Long) = if (value >= 10_000) "%.1f万".format(value / 10_000.0) else value.toString()

@Composable
private fun OnlineScreen(online: OnlineViewModel, navigator: Navigator, mode: OnlineListMode, onSettings: () -> Unit) {
    val state by online.uiState.collectAsStateWithLifecycle()
    // 本页来源：根部读页内小分区状态，下钻目的地用自带来源，不互相覆盖
    val source = mode.sourceOverride ?: state.onlineSource
    val searching = mode.searchId != null
    val discover = source == "discover"
    // 搜索词：根部发现小分区用共享词，搜索下钻用目的地自己的词（嵌套互不覆盖）
    var committedQuery by rememberSaveable(mode.searchId) { mutableStateOf(mode.initialQuery) }
    val effectiveQuery = if (searching) committedQuery else state.onlineQuery
    // 排序/字幕/筛选：搜索下钻用目的地自己那份（首次打开以发现根部当前值快照初始化，
    // 之后改动只写自己那份并记回 ViewModel，嵌套搜索互不覆盖、返回不污染根部）；
    // 根部发现小分区用共享状态。
    var searchOrder by remember(mode.searchId) {
        mutableStateOf(mode.searchId?.let { online.peekSearchState(it)?.order } ?: state.onlineOrder)
    }
    var searchSubtitle by remember(mode.searchId) {
        mutableStateOf(mode.searchId?.let { online.peekSearchState(it)?.subtitleOnly } ?: state.onlineSubtitleOnly)
    }
    var searchFilters by remember(mode.searchId) {
        mutableStateOf(mode.searchId?.let { online.peekSearchState(it)?.filters } ?: state.onlineFilters)
    }
    val effectiveOrder = if (searching) searchOrder else state.onlineOrder
    val effectiveSubtitle = if (searching) searchSubtitle else state.onlineSubtitleOnly
    val effectiveFilters = if (searching) searchFilters else state.onlineFilters
    fun updateSearch(transform: (OnlineSearchState) -> OnlineSearchState) {
        val id = mode.searchId ?: return
        val next = online.updateSearchState(
            id,
            OnlineSearchState(searchOrder, searchSubtitle, searchFilters),
            transform,
        )
        searchOrder = next.order
        searchSubtitle = next.subtitleOnly
        searchFilters = next.filters
    }
    var text by rememberSaveable(mode.searchId) { mutableStateOf(effectiveQuery) }
    // 已经交给列表的关键字。根部外部改了关键字时输入框跟着变，
    // 否则下面的防抖会把外部设置的关键字又改回输入框里的旧内容
    var sent by remember { mutableStateOf(state.onlineQuery) }
    LaunchedEffect(state.onlineQuery) {
        if (!searching && state.onlineQuery != sent) {
            sent = state.onlineQuery
            text = state.onlineQuery
        }
    }
    var account by remember { mutableStateOf(false) }
    var filterSheet by remember { mutableStateOf(false) }
    var favSheet by remember { mutableStateOf(false) }
    // 列表内容走 Paging：Room 里的缓存是数据源，缓存没有或过期才向站内请求；历史是本地数据，不分页
    val listKey = when (source) {
        "history", "lists", "discover", "marks" -> null
        "favorites" -> "fav"
        "playlist" -> "pl|${mode.playlistId}"
        else -> null
    }
    // 发现页每种排序的 pager 已在 HorizontalPager 里收集，这里不再重复收集同一份：
    // 两处收集会各触发一份追加/刷新请求，并发写缓存正是滑着滑着作品消失的来源之一。
    val paging = listKey?.let { k -> remember(k, state.pagerEpoch) { online.onlinePager(k, source, mode.playlistId) }.collectAsLazyPagingItems() }
    val count = paging?.itemCount ?: state.onlineWorks.size
    val refresh = paging?.loadState?.refresh
    val busy = refresh is LoadState.Loading || paging?.loadState?.append is LoadState.Loading

    // 输入停顿后再搜，避免每个字都请求
    LaunchedEffect(text) {
        if (discover && text != effectiveQuery) {
            delay(450)
            if (searching) {
                committedQuery = text
                online.noteSearchQuery(mode.searchId!!, text)
            } else {
                sent = text
                online.onlineFilter(query = text)
            }
        }
    }

    val collapse = rememberCollapsingHeaderState()
    var listRef by remember { mutableStateOf<androidx.compose.foundation.gestures.ScrollableState?>(null) }
    // 发现排序/进度分类官方 PrimaryTabRow + HorizontalPager 联动，同步接线共用一套
    val pagerState = rememberSyncedPagerState(
        initialPage = ORDERS.indexOfFirst { it.first == effectiveOrder },
        pageCount = ORDERS.size,
        selectedIndex = ORDERS.indexOfFirst { it.first == effectiveOrder },
        enabled = source == "discover",
    ) {
        if (searching) updateSearch { s -> s.copy(order = ORDERS[it].first) }
        else online.onlineFilter(order = ORDERS[it].first)
    }
    val marksPagerState = rememberSyncedPagerState(
        initialPage = PROGRESS.indexOfFirst { it.first == state.onlineProgress },
        pageCount = PROGRESS.size,
        selectedIndex = PROGRESS.indexOfFirst { it.first == state.onlineProgress },
        enabled = source == "marks",
    ) {
        // 进度分类是小分区内的页内 Pager 状态：只切状态，不换目的地
        online.onlineShow("marks", PROGRESS[it].first)
    }
    val scrollTop = rememberScrollTop(collapse) { listRef }
    // 只在小分区真正切换时展开头部；从作品页返回时 effect 重启不能重置折叠状态
    var lastSource by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(source) {
        if (lastSource != null && lastSource != source) collapse.open()
        lastSource = source
    }
    // 搜索图标：根部打开搜索是叠搜索下钻目的地，搜索页关闭就是弹栈回上一层
    fun toggleSearch() {
        if (!searching) navigator.pushOnlineSearch(if (state.onlineSource == "discover") state.onlineQuery else "")
        else navigator.popTop()
    }
    Box(Modifier.fillMaxSize()) {
    CollapsingListPage(collapse, { listRef }, header = {
        Header(
            sourceLabel("asmr"),
            sources = online,
            navigator = navigator,
            actions = {
                HeaderActions(
                    busy = busy && count > 0,
                    searching = searching,
                    onSearch = { toggleSearch() },
                    onSettings = onSettings,
                    online = online,
                    navigator = navigator,
                ) { account = true }
            },
        ) {
            if (searching && discover) {
                SearchField(
                    text,
                    focus = text.isEmpty(),
                    hint = "标题、RJ 号、社团、声优、标签",
                    trailing = { IconButton({ favSheet = true }) { Icon(Icons.Outlined.BookmarkBorder, "我的标签收藏") } },
                ) { text = it }
                SearchAssist(online, text) { text = it }
            }
            ShortcutRow(
                TILES.map { source ->
                    val onTileClick = {
                        when {
                            source != "discover" && source != "history" && state.account == null -> account = true
                            else -> {
                                // 小分区同级页内切换、无转场、不产生导航历史；
                                // 在搜索/播放列表下钻页点卡片则弹回分区根再切换
                                online.onlineShow(source)
                                if (!mode.isRoot) navigator.popToPartitionRoot("asmr")
                            }
                        }
                    }
                    when (source) {
                        "discover" -> discoverTile("发现", onTileClick)
                        "marks" -> progressTile(onTileClick)
                        "lists" -> listTile(onTileClick)
                        else -> historyTile(onTileClick)
                    }
                },
                Modifier.collapsingHeader(collapse),
            )
            if (source != "lists") when (source) {
                    "discover" -> SonaTabsRow(ORDERS.map { it.second }, pagerState, onReselect = scrollTop) {
                    // 只看有字幕、筛选：固定在最右
                    val on = effectiveSubtitle
                    val toggle = {
                        if (searching) updateSearch { s -> s.copy(subtitleOnly = !on) }
                        else online.onlineFilter(subtitleOnly = !on)
                    }
                    if (on) FilledTonalIconButton(toggle, IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Subtitles, "只看有字幕（已开启）") }
                    else IconButton(toggle, IconButtonDefaults.shapes()) { Icon(Icons.Outlined.Subtitles, "只看有字幕") }
                    val n = effectiveFilters.count
                    IconButton({ filterSheet = true }, IconButtonDefaults.shapes(), Modifier.padding(end = 4.dp)) {
                        BadgedBox(badge = { if (n > 0) Badge { Text("$n") } }) {
                            Icon(
                                Icons.Outlined.FilterList,
                                "筛选",
                                tint = if (n > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    }
                    "marks" -> SonaTabsRow(
                        PROGRESS.map { (key, label) -> state.progressCounts[key]?.let { "$label $it" } ?: label },
                        marksPagerState,
                        onReselect = scrollTop,
                    )
                    else -> Row(Modifier.height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                    LazyRow(
                        Modifier.weight(1f),
                        contentPadding = PaddingValues(start = 12.dp, end = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        when (source) {
                            "playlist" -> {
                                item { SonaTab("‹ 全部列表", false) { navigator.popTop() } }
                                item { SonaTab(mode.playlistLabel.ifEmpty { state.onlinePlaylist?.label.orEmpty() }, true) { scrollTop() } }
                            }
                            "history" -> item { SonaTab("清空历史", false) { online.clearOnlineHistory() } }
                            else -> Unit
                        }
                    }
                    }
                    }
        }
    }, content = {
        if (discover) {
            // 每页独立的分页数据与网格滚动状态（按排序的 onlineKey）；下拉刷新、折叠头部
            // 都是纵向手势，与 Pager 的横向滑动不冲突
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
                val order = ORDERS[page].first
                val pageKey = online.onlineKeyForOrder(order, effectiveQuery, effectiveSubtitle, effectiveFilters)
                val pagePaging = remember(pageKey, state.pagerEpoch) {
                    online.onlinePagerForOrder(order, effectiveQuery, effectiveSubtitle, effectiveFilters)
                }
                    .collectAsLazyPagingItems()
                Box(Modifier.fillMaxSize()) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalSharedCoverEnabled provides (page == pagerState.currentPage)) {
                        WorkGrid(online, navigator, pageKey, pagePaging, collapse, active = page == pagerState.currentPage) { listRef = it }
                    }
                    val pageRefresh = pagePaging.loadState.refresh
                    when {
                        pagePaging.itemCount == 0 && pageRefresh is LoadState.Error ->
                            ErrorRetry(pageRefresh.error.message ?: "加载失败", { pagePaging.retry() }, Modifier.align(Alignment.Center))
                        pagePaging.itemCount == 0 && pageRefresh is LoadState.Loading -> Unit
                        pagePaging.itemCount == 0 -> EmptyOverlay("没有找到作品")
                        else -> Unit
                    }
                }
            }
        } else if (source == "marks") {
            HorizontalPager(state = marksPagerState, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
                val progress = PROGRESS[page].first
                val pageKey = "marks|$progress"
                val pagePaging = remember(pageKey, state.pagerEpoch) { online.onlinePagerForProgress(progress) }
                    .collectAsLazyPagingItems()
                Box(Modifier.fillMaxSize()) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalSharedCoverEnabled provides (page == marksPagerState.currentPage)) {
                        WorkGrid(online, navigator, pageKey, pagePaging, collapse, active = page == marksPagerState.currentPage) { listRef = it }
                    }
                    val pageRefresh = pagePaging.loadState.refresh
                    when {
                        pagePaging.itemCount == 0 && pageRefresh is LoadState.Error ->
                            ErrorRetry(pageRefresh.error.message ?: "加载失败", { pagePaging.retry() }, Modifier.align(Alignment.Center))
                        pagePaging.itemCount == 0 && pageRefresh is LoadState.Loading -> Unit
                        pagePaging.itemCount == 0 -> EmptyOverlay("这个状态下还没有作品")
                        else -> Unit
                    }
                }
            }
        } else if (source == "lists") {
            PlaylistList(online, navigator, collapse)
        } else {
            // 空/错误状态网格常驻、提示居中覆盖（同发现/进度页）：没作品也能下拉刷新，
            // 只剩提示文字时没有可滚动列表，橡皮筋无从触发
            Box(Modifier.fillMaxSize()) {
                WorkGrid(online, navigator, listKey, paging, collapse) { listRef = it }
                when {
                    count == 0 && refresh is LoadState.Error ->
                        ErrorRetry(refresh.error.message ?: "加载失败", { paging?.retry() }, Modifier.align(Alignment.Center))
                    count == 0 && busy -> Unit
                    count == 0 -> EmptyOverlay(
                        when (source) {
                            "favorites" -> "还没有标记，在作品页点“标记”就会出现在这里"
                            "marks" -> "这个状态下还没有作品"
                            "playlist" -> "这个列表还是空的"
                            "history" -> "还没有看过的作品，打开过的作品会记在这里"
                            else -> "没有找到作品"
                        },
                    )
                    else -> Unit
                }
            }
        }
    })
    }
    if (account) AccountSheet(online, "asmr") { account = false }
    if (filterSheet) FilterSheet(effectiveFilters, { next ->
        if (searching) updateSearch { s -> s.copy(filters = next) }
        else online.onlineFilter(filters = next)
    }) { filterSheet = false }
    if (favSheet) FavoritesSheet(online, navigator, if (discover) effectiveQuery else "") { favSheet = false }
}

/** 我的标签收藏：按社团、声优、标签分类，点一下按它搜索，长按取消收藏或屏蔽。 */
@Composable
private fun FavoritesSheet(online: OnlineViewModel, navigator: Navigator, baseQuery: String, onDismiss: () -> Unit) {
    val state by online.uiState.collectAsStateWithLifecycle()
    Sheet("我的标签收藏", onDismiss) {
        val named = state.favorites.filter { it.name.isNotBlank() }
        if (named.isEmpty() && state.seriesFavorites.isEmpty()) {
            Hint("还没有收藏。长按作品页里的标签、声优、社团，选“收藏”就会出现在这里")
            return@Sheet
        }
        Text(
            "点一下按它搜索，长按可取消收藏或屏蔽",
            Modifier.padding(bottom = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.seriesFavorites.isNotEmpty()) {
            Text(
                "系列 · ${state.seriesFavorites.size}",
                Modifier.padding(top = 14.dp, bottom = 6.dp),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                state.seriesFavorites.entries.toList().forEach { (id, name) ->
                    Pill(name, kindContainer("series"), actions = listOf(favoriteActionLabel(true) to { online.toggleSeriesFavorite(id, name) })) {
                        onDismiss()
                        navigator.pushOnlineSearch(online.onlineSearchQuery(name, baseQuery))
                    }
                }
            }
        }
        listOf("circle", "va", "tag").forEach { kind ->
            val items = named.filter { it.kind == kind }
            if (items.isEmpty()) return@forEach
            Text(
                "${OnlineKinds.label(kind)} · ${items.size}",
                Modifier.padding(top = 14.dp, bottom = 6.dp),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items.forEach { fav ->
                    Pill(
                        fav.name,
                        kindContainer(kind),
                        actions = online.pillActions(kind, fav.name, fav.id),
                    ) {
                        onDismiss()
                        navigator.pushOnlineSearch(online.onlineSearchQuery(SearchSyntax.token(kind, fav.name), baseQuery))
                    }
                }
            }
        }
    }
}

/** 筛选：改一项就立即生效，列表在后面刷新；字幕、评分、销量、时长、分级都用站内搜索语法实现，可与关键字叠加。 */
@Composable
private fun FilterSheet(filters: OnlineFilters, onFiltersChange: (OnlineFilters) -> Unit, onDismiss: () -> Unit) {
    // 筛选值由调用方按目的地传入：根部是共享状态，搜索下钻是目的地自己那份
    val f = filters
    Sheet("筛选", onDismiss, titleStyle = unifiedTitleStyle(MaterialTheme.typography.titleLarge)) {
        FilterGroup(
            "评分",
            OnlineFilters.RATES.map { it to (it?.let { r -> "≥$r" } ?: "不限") },
            f.rate,
            custom = CustomInput("评分 0-5", decimal = true, parse = { it.toDoubleOrNull()?.takeIf { v -> v in 0.0..5.0 } }, show = { "≥$it" }),
        ) { onFiltersChange(f.copy(rate = it)) }
        FilterGroup(
            "销量",
            OnlineFilters.SELLS.map { it to (it?.let { n -> "≥$n" } ?: "不限") },
            f.sell,
            custom = CustomInput("销量", parse = { it.toIntOrNull()?.takeIf { v -> v > 0 } }, show = { "≥$it" }),
        ) { onFiltersChange(f.copy(sell = it)) }
        FilterGroup(
            "时长",
            OnlineFilters.DURATIONS.map { it to (it?.let { m -> durationLabel(m) } ?: "不限") },
            f.durationMin,
            custom = CustomInput("时长（分钟）", parse = { it.toIntOrNull()?.takeIf { v -> v > 0 } }, show = { durationLabel(it) }),
        ) { onFiltersChange(f.copy(durationMin = it)) }
        FilterGroup("分级", OnlineFilters.AGES, f.age) { onFiltersChange(f.copy(age = it)) }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            androidx.compose.material3.OutlinedButton(
                { onFiltersChange(OnlineFilters()) }, ButtonDefaults.shapes(),
                Modifier.weight(1f),
                enabled = f.count > 0) { Text("重置") }
            Button(onDismiss, ButtonDefaults.shapes(), Modifier.weight(1f)) { Text("完成") }
        }
    }
}

/** 作品页信息行里的一项：图标和文字间距、字号统一。 */
@Composable
private fun MetaItem(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, text: String, suffix: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, null, Modifier.size(16.dp), tint = tint)
        Text(text, style = MaterialTheme.typography.labelLarge, color = tint)
        // 用半角括号：全角括号自带半个字宽的空白，会让这一项后面的间距显得更大
        if (suffix != null) Text(suffix, Modifier.padding(start = 0.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun durationLabel(minutes: Int) = if (minutes < 60 || minutes % 60 != 0) "≥${minutes}分" else "≥${minutes / 60}小时"

/** 自定义数值：parse 把输入转成数值（不合法返回 null），show 是选中后芯片上的文字。 */
private class CustomInput<T : Any>(
    val label: String,
    val decimal: Boolean = false,
    val parse: (String) -> T?,
    val show: (T) -> String,
)

/** 筛选的一组：标题加一行连接式按钮组（预设值、当前自定义值、“自定义”），点“自定义”才出现输入框。 */
@Composable
private fun <T : Any> FilterGroup(
    title: String,
    options: List<Pair<T?, String>>,
    selected: T?,
    custom: CustomInput<T>,
    onSelect: (T?) -> Unit,
) {
    val extra = selected?.takeIf { s -> options.none { it.first == s } }
    var editing by remember(selected) { mutableStateOf(false) }
    var input by remember(selected) { mutableStateOf("") }
    val parsed = custom.parse(input.trim())
    // 键：0 起是预设项，-2 是当前的自定义值，-1 是“自定义”开关
    val keys = options.mapIndexed { i, o -> i to o.second } +
        listOfNotNull(extra?.let { -2 to custom.show(it) }) + (-1 to "自定义")
    Column(Modifier.padding(top = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.width(40.dp), style = MaterialTheme.typography.titleSmall)
            ConnectedTabs(
                keys,
                { k -> if (k >= 0) options[k].first == selected else if (k == -2) true else editing },
                Modifier.weight(1f),
            ) { k ->
                when {
                    k >= 0 -> onSelect(options[k].first)
                    k == -2 -> onSelect(null)
                    else -> editing = !editing
                }
            }
        }
        if (editing) {
            val requester = remember { androidx.compose.ui.focus.FocusRequester() }
            LaunchedEffect(Unit) { requester.requestFocus() }
            androidx.compose.foundation.text.BasicTextField(
                input,
                { input = it },
                Modifier.padding(start = 40.dp, top = 6.dp).width(160.dp).height(36.dp).focusRequester(requester),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = if (input.isNotBlank() && parsed == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (custom.decimal) KeyboardType.Decimal else KeyboardType.Number,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                ),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { parsed?.let(onSelect) ?: run { editing = false } }),
                decorationBox = { inner ->
                    Box(
                        Modifier.fillMaxSize().clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 14.dp),
                        Alignment.CenterStart,
                    ) {
                        if (input.isEmpty()) Text("输入${custom.label}，回车确定", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        inner()
                    }
                },
            )
        }
    }
}

@Composable
private fun <T> FilterGroup(title: String, options: List<Pair<T?, String>>, selected: T?, onSelect: (T?) -> Unit) {
    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.width(40.dp), style = MaterialTheme.typography.titleSmall)
        ConnectedTabs(options.mapIndexed { i, o -> i to o.second }, { options[it].first == selected }, Modifier.weight(1f)) {
            onSelect(options[it].first)
        }
    }
}

@Composable
private fun WorkGrid(
    online: OnlineViewModel,
    navigator: Navigator,
    key: String?,
    paging: LazyPagingItems<OnlineWork>?,
    collapse: CollapsingHeaderState,
    active: Boolean = true,
    onList: (androidx.compose.foundation.gestures.ScrollableState?) -> Unit,
) {
    val state by online.uiState.collectAsStateWithLifecycle()
    // 滚动状态按目的地保存（Navigation 3 entry saved state）：rememberSaveable + LazyGridState.Saver，
    // 叠上作品页/搜索页再弹栈回来，SaveableStateHolder 恢复原位置；key 区分排序/搜索列表。
    val grid = rememberSaveable(key, saver = LazyGridState.Saver) { online.gridState(key) }
    // 分页重新收集的瞬间 itemCount 可能为 0：此时若组合空网格，LazyGridState 会把
    // firstVisibleItemIndex 钳到 0，数据回来就回顶部。记住位置，数据足够时恢复。
    var savedIndex by rememberSaveable(key) { mutableIntStateOf(grid.firstVisibleItemIndex) }
    var savedOffset by rememberSaveable(key) { mutableIntStateOf(grid.firstVisibleItemScrollOffset) }
    LaunchedEffect(grid) {
        snapshotFlow { grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset }.collect { (i, o) ->
            if ((paging?.itemCount ?: 1) > 0 && paging?.loadState?.refresh !is LoadState.Loading) { savedIndex = i; savedOffset = o }
        }
    }
    LaunchedEffect(paging?.itemCount) {
        val count = paging?.itemCount ?: 0
        if (count > savedIndex && savedIndex > 0 && grid.firstVisibleItemIndex == 0) {
            grid.scrollToItem(savedIndex, savedOffset)
        }
    }
    // 空状态/刷新中网格也常驻：卸载会连下拉刷新壳一起消失，空列表拉不动、指示器也断。
    // 空网格把 firstVisibleItemIndex 钳到 0 的问题由上面 savedIndex 恢复逻辑兜底
    // （snapshotFlow 在刷新中不覆盖 saved，数据回来 count > savedIndex 时 scrollToItem 恢复）。
    // Pager 里相邻页也会被预先组合：只有当前页把滚动状态报给折叠头部
    LaunchedEffect(active, grid) { if (active) onList(grid) }
    androidx.compose.runtime.DisposableEffect(grid) {
        onDispose { if (active) onList(null) }
    }
    // 历史是本地数据，直接用列表；其余走分页，滚到哪、加载到哪
    val local: List<OnlineWork>? = if (paging == null) state.onlineWorks else null
    val total by remember(key) { online.onlineTotalFlow(key ?: "") }.collectAsState(null)

    val scope = androidx.compose.runtime.rememberCoroutineScope()
    RubberBandPullToRefreshBox(
        isRefreshing = paging?.loadState?.refresh is LoadState.Loading,
        // 历史是本地列表没有分页，下拉重读历史（此前 paging 为 null，拉了也没反应）
        onRefresh = { if (paging != null) paging.refresh() else online.refreshHistory() },
        modifier = Modifier.fillMaxSize(),
        // 空状态网格两向不能滚、拿不到下拉量：壳层兜底接拖拽，先展开折叠头再拉橡皮筋
        fallbackPull = (local?.size ?: paging?.itemCount ?: 0) == 0,
        headerDrag = { collapse.collapseBy(it) },
        headerDragEnd = { collapse.settle() },
    ) { overscroll ->
    WorkLazyGrid(
        state = grid,
        overscrollEffect = overscroll,
        // 下拉先展开快捷行，完全展开后再下拉才触发刷新（见 CollapsingHeaderState.expandFirstConnection）
        modifier = Modifier.nestedScroll(
            remember(collapse, grid) {
                collapse.expandFirstConnection {
                    grid.firstVisibleItemIndex == 0 && grid.firstVisibleItemScrollOffset == 0
                }
            },
        ),
    ) {
        val keyOf: (Int) -> Any = if (local != null) { i -> local[i].id } else paging!!.itemKey { it.id }
        items(local?.size ?: paging!!.itemCount, key = keyOf, contentType = { "work" }) { index ->
            val work = if (local != null) local[index] else paging!![index]
            if (work == null) {
                // placeholders 开启后的未加载占位：同尺寸空卡片，索引和行高都不动
                WorkCard(cover = null, title = "", subtitle = "", modifier = Modifier.animateItem(), onClick = {})
                return@items
            }
            WorkCard(
                cover = online.cover(work.id),
                coverKey = onlineCoverKey(work.id),
                title = work.title,
                subtitle = work.circle.orEmpty(),
                trailingSubtitle = work.voices.joinToString("、").takeIf { it.isNotEmpty() },
                modifier = Modifier.animateItem(),
                onClick = { online.openOnlineWork(work); navigator.openOnlineWork(work.id) },
            ) {
                work.ageLabel?.let { CoverTag(it, Modifier.align(Alignment.TopStart).padding(8.dp)) }
                // 字幕图标在右上角，与左上角年龄分级分开；编号在左下，销量和评分不在封面上显示
                if (work.hasSubtitle) CoverTag(null, Modifier.align(Alignment.TopEnd).padding(8.dp), icon = Icons.Rounded.Subtitles)
                CoverTag(work.code, Modifier.align(Alignment.BottomStart).padding(8.dp))
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }, contentType = "footer") {
            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), Alignment.Center) {
                val load = paging?.loadState
                when {
                    load?.append is LoadState.Error ->
                        ErrorRetry((load.append as LoadState.Error).error.message ?: "加载失败", { paging.retry() })
                    load != null && (load.append is LoadState.Loading || load.refresh is LoadState.Loading) -> LoadingIndicator(Modifier.size(40.dp))
                    paging == null || load?.append?.endOfPaginationReached == true -> Text(
                        "共 ${if (paging == null) state.onlineWorks.size else total ?: paging.itemCount} 部",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun OnlineWorkScreen(online: OnlineViewModel, playback: PlaybackViewModel, navigator: Navigator, work: OnlineWork) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val state by online.uiState.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    var menu by remember { mutableStateOf(false) }
    val collapsed = remember(work.id) { mutableStateMapOf<String, Boolean>() }
    val detail = state.onlineDetails[work.id]
    val groups = detail?.groups
    val current = playbackState.playerState.track?.uri

    // 返回时回到离开时的滚动位置
    val listState = remember(work.id) { androidx.compose.foundation.lazy.LazyListState(online.onlineWorkScroll.first, online.onlineWorkScroll.second) }
    LaunchedEffect(listState) {
        androidx.compose.runtime.snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { online.onlineWorkScroll = it }
    }

    // 点标签/社团/声优/系列搜索：叠搜索下钻目的地，基准词取栈里最近一层搜索的当前词
    val ifResumed = rememberIfResumed()
    fun search(token: String) = ifResumed {
        val base = navigator.onlineSearchBase(state.onlineSource, state.onlineQuery, online::searchQueryOf)
        navigator.pushOnlineSearch(online.onlineSearchQuery(token, base))
    }

    Page(
        work.code,
        onBack = { navigator.popTop() },
        titleStyle = unifiedTitleStyle(MaterialTheme.typography.titleLarge),
        listState = listState,
        actions = {
            Box {
                IconButton({ menu = true }, IconButtonDefaults.shapes()) { Icon(Icons.Rounded.MoreVert, "作品选项") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(
                        { Text("在 ${PartitionNames.ASMR} 打开") },
                        { menu = false; runCatching { uriHandler.openUri(ASMR_SITE + work.code) } },
                    )
                    DropdownMenuItem(
                        { Text("在 DLsite 打开") },
                        { menu = false; runCatching { uriHandler.openUri(WorkCode.pageUrl(work.code)) } },
                    )
                }
            }
        },
    ) {
        item {
            DetailCover(online.cover(work.id), onlineCoverKey(work.id), Modifier.fillMaxWidth().padding(top = 4.dp))
        }
        item {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DetailTitleRow(work.title, onlineCoverKey(work.id)) {
                    IconButton({ runCatching { uriHandler.openUri(ASMR_SITE + work.code) } }, IconButtonDefaults.shapes(), Modifier.size(32.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, "在 ${PartitionNames.ASMR} 打开", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    if (work.rating > 0) MetaItem(Icons.Rounded.Star, Color(0xFFF2A100), "%.1f".format(work.rating), "(${work.ratingCount})")
                    if (work.durationSec > 0) MetaItem(Icons.Rounded.Schedule, Color(0xFF1E88E5), TextRules.time(work.durationSec * 1000))
                    if (work.downloads > 0) MetaItem(Icons.Rounded.ShoppingCart, Color(0xFF8E4FC9), count(work.downloads))
                    work.ageLabel?.let { label ->
                        // 分级用不同颜色：全年龄绿、R15 橙、R18 红
                        val color = when (label) {
                            "全年龄" -> Color(0xFF2E9E5B)
                            "R15" -> Color(0xFFF08C00)
                            "R18" -> Color(0xFFE53935)
                            else -> MaterialTheme.colorScheme.tertiary
                        }
                        Text(
                            label,
                            Modifier.clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = 0.16f)).padding(horizontal = 6.dp, vertical = 1.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = color,
                        )
                    }
                    work.release?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                DetailPlayButton(enabled = !groups.isNullOrEmpty()) {
                    groups?.firstOrNull()?.let { online.playOnline(work, it, 0) }
                }
                AccountActions(online, work)
                // 系列来自 DLsite 的作品资料（后台加载），没有系列的作品不显示
                DetailChipsSection("社团 | 声优", buildList {
                    work.circle?.let { c ->
                        add(DetailChip(c, "circle", actions = online.pillActions("circle", c, work.circleId.orEmpty())) { search("\$circle:$c\$") })
                    }
                    work.voices.forEach { v ->
                        add(DetailChip(v, "va", actions = online.pillActions("va", v, work.voiceIds[v].orEmpty())) { search("\$va:$v\$") })
                    }
                    detail?.info?.let { i ->
                        i.series?.takeIf { state.seriesWorks[i.seriesId]?.let { w -> w.size < 2 } == true }?.let { s ->
                            add(DetailChip("系列 $s", "series", actions = seriesActions(online, state, i) { runCatching { uriHandler.openUri(it) } }) { search(s) })
                        }
                    }
                })
                detail?.info?.let { i ->
                    SeriesSection(online, i, navigator, onSearch = { search(it) }) { other -> ifResumed { openSeries(online, navigator, other) } }
                }
                DetailChipsSection("其他语言", work.editions.map { (label, id) ->
                    DetailChip(label) { ifResumed { navigator.openOnlineWork(id) } }
                })
                DetailChipsSection(DetailTitles.TAG, work.tags.map { tag ->
                    DetailChip(
                        tag,
                        dim = tag in work.lowTags,
                        actions = online.pillActions("tag", work.tagKeys[tag] ?: tag, work.tagIds[work.tagKeys[tag] ?: tag].orEmpty()),
                    ) { search("\$tag:${work.tagKeys[tag] ?: tag}\$") }
                })
                // 插画：作者名在上，作品文件里的插画缩略图在下；站内没有作者数据，点作者改去 DLsite 按创作者搜索
                val illustrators = detail?.info?.illust.orEmpty()
                val images = detail?.images.orEmpty()
                if (illustrators.isNotEmpty() || images.isNotEmpty()) {
                    var viewer by remember(work.id) { mutableStateOf<Int?>(null) }
                    IllustSection(
                        DetailTitles.illust(images.size),
                        illustrators,
                        { runCatching { uriHandler.openUri("https://www.dlsite.com/maniax/fsr/=/keyword_creater/" + android.net.Uri.encode(it)) } },
                    ) {
                        if (images.isNotEmpty()) ImageStrip(images) { viewer = it }
                    }
                    viewer?.let { ImageViewer(images, it) { viewer = null } }
                }
            }
        }
        when {
            detail?.error != null -> item {
                DetailErrorRetry(detail.error.orEmpty()) { online.openOnlineWork(work) }
            }
            groups == null -> Unit
            groups.isEmpty() -> item { DetailEmptyHint("这部作品没有可播放的音频") }
            else -> groups.forEach { group ->
                val closed = collapsed[group.path] != false
                item(key = "h:${group.path}") {
                    DirectoryGroupHeader(
                        group.path.ifEmpty { if (group.video) "视频" else "音频" }.replace("/", " / ") + " · ${group.tracks.size}",
                        open = !closed,
                    ) { collapsed[group.path] = !closed }
                }
                if (!closed) {
                    items(group.tracks.size, key = { "t:${group.tracks[it].uri}" }) { index ->
                        val track = group.tracks[index]
                        val playing = track.uri == current
                        val finished = !playing && track.uri in state.finishedTracks
                        val line = listOfNotNull(
                            track.fileName.substringAfterLast('.', "").uppercase().takeIf { it.isNotEmpty() },
                            track.durationMs.takeIf { it > 0 }?.let(TextRules::time),
                            "%.1f MB".format(track.size / 1_048_576.0).takeIf { track.size > 0 },
                        ).joinToString(" · ")
                        DirectoryTrackRow(
                            title = track.title,
                            subtitle = line.ifEmpty { null },
                            titleStyle = MaterialTheme.typography.bodyLarge,
                            // 已听标题变灰，右侧只留字幕图标
                            titleColor = if (finished) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            containerColor = if (playing) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                            leading = {
                                // 已听标记占左侧图标位（打勾替代音符），不与字幕图标挤在一起
                                Icon(
                                    when {
                                        playing -> Icons.Rounded.GraphicEq
                                        finished -> Icons.Rounded.CheckCircle
                                        group.video -> Icons.Rounded.PlayArrow
                                        else -> Icons.Rounded.MusicNote
                                    },
                                    if (finished) "已听" else null,
                                    tint = if (playing || finished) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            trailing = {
                                if (track.subtitleUri != null) {
                                    Icon(
                                        Icons.Rounded.Subtitles, "有字幕",
                                        Modifier.padding(start = 8.dp).size(20.dp),
                                        tint = MaterialTheme.colorScheme.tertiary,
                                    )
                                }
                            },
                        ) { online.playOnline(work, group, index) }
                    }
                }
            }
        }
    }
}

/**
 * 账号面板。[partitionKey] 是打开面板时所在分区：在线分区显示跳该站点主页的按钮，
 * 本地音声库没有网页，不显示。
 */
@Composable
internal fun AccountSheet(online: OnlineViewModel, partitionKey: String, onDismiss: () -> Unit) {
    val state by online.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var host by remember { mutableStateOf(state.onlineHost) }

    val uriHandler = LocalUriHandler.current
    Sheet(
        if (state.account == null) "登录 ${PartitionNames.ASMR}" else "账号",
        onDismiss,
        headerActions = {
            if (partitionKey != "local") {
                val webUrl = when (partitionKey) {
                    "jp" -> Japanese.BASE
                    "a18" -> Asmr18.BASE
                    else -> ASMR_SITE.removeSuffix("work/")
                }
                IconButton({ runCatching { uriHandler.openUri(webUrl) } }, IconButtonDefaults.shapes()) {
                    Icon(Icons.Outlined.Public, "在浏览器打开 ${PartitionNames.label(partitionKey)} 网页")
                }
            }
        },
    ) {
        val user = state.account
        if (user != null) {
            Text("已登录为 $user", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 8.dp))
            OutlinedButton({ online.logout() }, ButtonDefaults.shapes(), Modifier.fillMaxWidth().height(52.dp)) { Text("退出登录") }
        } else {
            Text(
                "登录后可使用账号功能；不登录也能浏览和收听。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            OutlinedTextField(
                name, { name = it }, Modifier.fillMaxWidth(), label = { Text("用户名") }, singleLine = true,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                password, { password = it }, Modifier.fillMaxWidth(), label = { Text("密码") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            error?.let { Text(it, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Button(
                {
                    busy = true
                    error = null
                    scope.launch {
                        error = online.login(name, password)
                        busy = false
                        if (error == null) onDismiss()
                    }
                }, ButtonDefaults.shapes(),
                Modifier.fillMaxWidth().padding(top = 16.dp).height(52.dp),
                enabled = !busy && name.isNotBlank() && password.isNotEmpty()) { Text(if (busy) "登录中…" else "登录") }
        }
        Text(
            "接口地址",
            Modifier.padding(top = 24.dp, bottom = 8.dp),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        OutlinedTextField(
            host, { host = it }, Modifier.fillMaxWidth(), singleLine = true,
            supportingText = { Text("默认自动选用可用的镜像；无法连接时可手动填写") },
        )
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
            TextButton({ online.setOnlineHost(""); host = state.onlineHost }, ButtonDefaults.shapes()) { Text("恢复默认") }
            TextButton({ online.setOnlineHost(host) }, ButtonDefaults.shapes()) { Text("应用") }
        }
    }
}


@Composable
private fun ActionPill(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, active: Boolean, onClick: () -> Unit) {
    // 官方 FilterChip：开启时带勾选底色；去掉 48dp 最小触控高度，行与行之间不再多出空白
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalMinimumInteractiveComponentSize provides androidx.compose.ui.unit.Dp.Unspecified,
    ) {
        androidx.compose.material3.FilterChip(
            selected = active,
            onClick = onClick,
            label = { Text(text, style = TabTokens.labelStyle) },
            modifier = Modifier.height(TabTokens.height),
            shape = TabTokens.shape,
            colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                containerColor = TabTokens.unselectedContainer,
                labelColor = TabTokens.unselectedContent,
                selectedContainerColor = TabTokens.selectedContainer,
                selectedLabelColor = TabTokens.selectedContent,
            ),
            border = null,
            leadingIcon = { Icon(icon, null, Modifier.size(androidx.compose.material3.FilterChipDefaults.IconSize)) },
        )
    }
}

/** 收藏、收听标记、加入播放列表；未登录时给出登录入口。 */
@Composable
private fun AccountActions(online: OnlineViewModel, work: OnlineWork) {
    val state by online.uiState.collectAsStateWithLifecycle()
    var account by remember { mutableStateOf(false) }
    var lists by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val marks = state.onlineDetails[work.id]?.marks
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.account == null) {
            ActionPill(Icons.Rounded.AccountCircle, "登录后可标记、记录进度", false) { account = true }
        } else if (marks == null) {
            // 状态还在加载：先摆出占位，免得这一行突然冒出来
            Box(Modifier.alpha(0.5f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionPill(Icons.Rounded.BookmarkBorder, "标记", false) {}
                    ActionPill(Icons.Rounded.Flag, "进度", false) {}
                    ActionPill(Icons.Rounded.PlaylistAdd, "加入列表", false) {}
                }
            }
        } else {
            ActionPill(
                if (marks.favorite) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                if (marks.favorite) "已标记" else "标记",
                marks.favorite,
            ) { online.toggleSystemList(work, "__SYS_PLAYLIST_MARKED") }
            Box {
                ActionPill(
                    Icons.Rounded.Flag,
                    PROGRESS.firstOrNull { it.first == marks.progress }?.second ?: "进度",
                    marks.progress != null,
                ) { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    PROGRESS.forEach { (key, label) ->
                        DropdownMenuItem(
                            { Text(label) },
                            { menu = false; online.setProgress(work, key) },
                            trailingIcon = { if (marks.progress == key) Icon(Icons.Rounded.Check, null) },
                        )
                    }
                    if (marks.progress != null) {
                        DropdownMenuItem({ Text("清除进度") }, { menu = false; online.setProgress(work, null) })
                    }
                }
            }
            ActionPill(Icons.Rounded.PlaylistAdd, "加入列表", marks.lists.any { !it.first.system && it.second }) { lists = true }
        }
    }
    if (account) AccountSheet(online, "asmr") { account = false }
    if (lists) ListsSheet(online, work) { lists = false }
}

@Composable
private fun ListsSheet(online: OnlineViewModel, work: OnlineWork, onDismiss: () -> Unit) {
    val state by online.uiState.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    Sheet("加入播放列表", onDismiss) {
        state.onlineDetails[work.id]?.marks?.lists.orEmpty().forEach { (list, exist) ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { online.toggleList(work, list) }
                    .heightIn(min = 52.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(exist, { online.toggleList(work, list) })
                Text(list.label, Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.bodyLarge)
                Text("${list.count}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
        OutlinedTextField(
            name, { name = it }, Modifier.fillMaxWidth().padding(top = 12.dp), singleLine = true,
            label = { Text("新建播放列表") },
            trailingIcon = {
                IconButton({ online.createPlaylist(name, work); name = "" }, IconButtonDefaults.shapes(), enabled = name.isNotBlank()) {
                    Icon(Icons.Rounded.Add, "创建并加入")
                }
            },
        )
    }
}

@Composable
private fun PlaylistList(online: OnlineViewModel, navigator: Navigator, collapse: CollapsingHeaderState) {
    val state by online.uiState.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    var delete by remember { mutableStateOf<OnlinePlaylist?>(null) }
    LaunchedEffect(state.account) { if (state.playlists == null && state.account != null) online.loadPlaylists() }
    val lists = state.playlists
    // 列表常驻 + 下拉刷新壳：空/错误/加载中也能下拉重新加载（空状态壳层兜底拖拽）
    Box(Modifier.fillMaxSize()) {
    RubberBandPullToRefreshBox(
        isRefreshing = lists == null && state.playlistsError == null && state.account != null,
        onRefresh = { online.loadPlaylists(force = true) },
        modifier = Modifier.fillMaxSize(),
        fallbackPull = lists.isNullOrEmpty(),
        headerDrag = { collapse.collapseBy(it) },
        headerDragEnd = { collapse.settle() },
    ) { overscroll ->
        LazyColumn(
            Modifier.fillMaxSize(),
            overscrollEffect = overscroll,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = LocalBottomInset.current + 16.dp),
        ) {
            items(lists.orEmpty(), key = { it.id }) { list ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                        .clickable { online.selectPlaylist(list); navigator.pushOnlinePlaylist(list.id, list.label) }
                        .heightIn(min = 68.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val coverId = if (list.system) null else state.playlistCovers[list.id]
                    if (coverId != null) {
                        Cover(online.cover(coverId), Modifier.size(48.dp), corner = 16.dp)
                    } else Box(
                        Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.secondaryContainer),
                        Alignment.Center,
                    ) {
                        Icon(
                            when (list.name) {
                                "__SYS_PLAYLIST_MARKED" -> Icons.Rounded.Bookmark
                                "__SYS_PLAYLIST_LIKED" -> Icons.Rounded.Favorite
                                else -> Icons.Rounded.PlaylistAdd
                            },
                            null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(list.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${list.count} 部作品", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!list.system) IconButton({ delete = list }, IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Delete, "删除列表") }
                }
            }
            if (lists != null) item {
                OutlinedTextField(
                    name, { name = it }, Modifier.fillMaxWidth().padding(top = 12.dp), singleLine = true,
                    label = { Text("新建播放列表") },
                    trailingIcon = {
                        IconButton({ online.createPlaylist(name, null); name = "" }, IconButtonDefaults.shapes(), enabled = name.isNotBlank()) {
                            Icon(Icons.Rounded.Add, "创建")
                        }
                    },
                )
            }
        }
    }
    if (lists == null && state.playlistsError != null) Column(
        Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Hint(state.playlistsError.orEmpty())
        RetryButton { online.loadPlaylists() }
    }
    }
    delete?.let { list ->
        AlertDialog(
            onDismissRequest = { delete = null },
            title = { Text("删除“${list.name}”？") },
            text = { Text("列表里的作品不会被删除。") },
            confirmButton = { TextButton({ online.deletePlaylist(list); delete = null }, ButtonDefaults.shapes()) { Text("删除") } },
            dismissButton = { TextButton({ delete = null }, ButtonDefaults.shapes()) { Text("取消") } },
        )
    }
}
