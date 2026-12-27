@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nlhaiuy.asplayer.ui

import androidx.compose.ui.res.painterResource
import com.nlhaiuy.asplayer.R
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import com.nlhaiuy.asplayer.core.OnlinePlaylist
import com.nlhaiuy.asplayer.core.Asmr18
import com.nlhaiuy.asplayer.core.Japanese
import com.nlhaiuy.asplayer.core.PartitionNames
import com.nlhaiuy.asplayer.core.CoverMetricKind
import com.nlhaiuy.asplayer.core.CoverMetrics
import com.nlhaiuy.asplayer.core.PROGRESS
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.key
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
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Badge
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.material3.FloatingActionButton
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import com.nlhaiuy.asplayer.diagnostics.DebugLog
import androidx.compose.runtime.getValue
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import com.nlhaiuy.asplayer.OnlineSearchState
import com.nlhaiuy.asplayer.OnlineViewModel
import com.nlhaiuy.asplayer.PlaybackViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.core.OnlineWork
import com.nlhaiuy.asplayer.core.OnlineFilters
import com.nlhaiuy.asplayer.core.OnlineOrders
import com.nlhaiuy.asplayer.core.PriceRange
import com.nlhaiuy.asplayer.core.SearchSyntax
import com.nlhaiuy.asplayer.core.OnlineKinds
import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.core.WorkCode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource

/** ASMRONE 作品页地址前缀：列表卡与全站搜索卡的「在 ASMRONE 打开」共用。 */
internal const val ASMR_SITE = "https://asmr.one/work/"

private val TILES = listOf("discover", "marks", "lists", "history")

private val ORDERS = listOf(
    "release" to R.string.sort_latest,
    "popular" to R.string.online_orders_2,
    "dl_count" to R.string.sort_sales,
    "rate_average_2dp" to R.string.sort_rating,
    // 价格页签：默认高→低，页签行右侧方向按钮切低→高（price_asc 共用同一页）
    OnlineOrders.PRICE to R.string.sort_price,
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
            OnlineListMode("playlist", playlistId = state.onlinePlaylist?.id, playlistLabel = state.onlinePlaylist?.label?.text().orEmpty()),
            onSettings,
        )
        else -> {
            SideEffect(key) { if (key.source != state.onlineSource) online.onlineShow(key.source) }
            OnlineScreen(online, navigator, OnlineListMode(), onSettings)
        }
    }
}

/** ASMRONE 作品详情目的地：按 id 加载，数据不匹配才请求。 */
@Composable
internal fun OnlineWorkHost(online: OnlineViewModel, playback: PlaybackViewModel, navigator: Navigator, id: Long) {
    val state by online.uiState.collectAsStateWithLifecycle()
    SideEffect(id) { online.ensureOnlineWork(id) }
    val work = state.onlineDetails[id]?.work
    if (work != null) OnlineWorkScreen(online, playback, navigator, work)
    else Box(Modifier.fillMaxSize())
}

/** 长按芯片的菜单：收藏/取消收藏、屏蔽/取消屏蔽，文案按当前状态区分。 */
@Composable
internal fun OnlineViewModel.pillActions(kind: String, name: String, id: String = ""): List<Pair<String, () -> Unit>> = listOf(
    favoriteActionLabel(isFavorite(kind, name, id)) to { toggleFavorite(kind, name, id) },
    (if (isBlocked(kind, name, id)) stringResource(R.string.detail_components_menu_1) else stringResource(R.string.detail_components_menu_2)) to { toggleBlockWord(kind, name, id) },
)

/**
 * 搜索框下面的联想：没输入（或刚输完一个词）时是收藏，输入时按正在输的最后一个词联想标签、声优、社团。
 * 点中后把那个词换成 `$类型:名称$` 并留一个空格，可以接着输入下一个词条。
 */
@Composable
private fun SearchAssist(online: OnlineViewModel, text: String, onText: (String) -> Unit) {
    val state by online.uiState.collectAsStateWithLifecycle()
    SideEffect(state.account) { online.loadCatalog() }
    val last = if (text.endsWith(" ")) "" else text.substringAfterLast(' ')
    // 联想全目录扫描只在目录/输入变化时跑，整份 uiState 其他字段变化不重扫
    val items: List<Triple<String, String, String>> = remember(state.onlineCatalog, last) {
        if (last.isBlank()) emptyList()
        else state.onlineCatalog?.let { OnlineKinds.suggest(it, last, 4) }.orEmpty()
            .map { Triple(it.kind, it.name, it.id) }
    }
    if (items.isEmpty()) {
        val hint = when {
            last.isBlank() -> null
            state.account == null -> stringResource(R.string.online_hint_1)
            state.onlineCatalog == null -> stringResource(R.string.online_hint_2)
            else -> null
        }
        if (hint != null) Text(hint, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    SuggestChipsRow(
        items,
        actionsFor = { kind, name, id -> online.pillActions(kind, name, id) },
    ) { kind, name, _ -> onText(text.dropLast(last.length) + SearchSyntax.token(kind, name) + " ") }
}

/**
 * 目录联想芯片行：搜索与黑白名单编辑器共用同一行（同一 catalog/suggest/Pill）。
 * [items] 为 (kind, name, id)；[actionsFor] 给长按菜单动作，空列表时只留复制。
 */
@Composable
internal fun SuggestChipsRow(
    items: List<Triple<String, String, String>>,
    contentPadding: PaddingValues = PaddingValues(start = 16.dp, end = 16.dp, bottom = 8.dp),
    actionsFor: @Composable (kind: String, name: String, id: String) -> List<Pair<String, () -> Unit>> = { _, _, _ -> emptyList() },
    onPick: (kind: String, name: String, id: String) -> Unit,
) {
    // 联想至多 12 项（每类 4）：Row + horizontalScroll 代替 LazyRow（审计 22），
    // 边距取 contentPadding 的左右下（上边距调用方均为 0），间距不变。
    val layoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(
            start = contentPadding.calculateStartPadding(layoutDirection),
            end = contentPadding.calculateEndPadding(layoutDirection),
            bottom = contentPadding.calculateBottomPadding(),
        ),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items.forEach { (kind, name, id) ->
            key("$kind:$id:$name") {
                Pill(
                    "${kindLabel(kind)} · $name",
                    kindContainer(kind),
                    actions = actionsFor(kind, name, id),
                ) { onPick(kind, name, id) }
            }
        }
    }
}

@Composable
private fun OnlineScreen(online: OnlineViewModel, navigator: Navigator, mode: OnlineListMode, onSettings: () -> Unit) {
    val state by online.uiState.collectAsStateWithLifecycle()
    // 本页来源：根部读页内小分区状态，下钻目的地用自带来源，不互相覆盖
    // 列表详情原地展开：页内状态，不压栈；顶栏与快捷卡片不动，只换页签条与内容
    var openPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
    var openPlaylistLabel by rememberSaveable { mutableStateOf("") }
    Nav3Back(enabled = openPlaylistId != null && mode.sourceOverride == null) { openPlaylistId = null }
    val source = mode.sourceOverride ?: if (openPlaylistId != null) "playlist" else state.onlineSource
    // 根部搜索照 Sona 原地展开：页内状态，关键词走共享 onlineQuery；下钻目的地仍独立
    var localSearch by rememberSaveable { mutableStateOf(false) }
    val searching = mode.searchId != null || localSearch
    Nav3Back(enabled = localSearch) { localSearch = false }
    val discover = source == "discover"
    // 搜索词：根部发现小分区用共享词，搜索下钻用目的地自己的词（嵌套互不覆盖）
    var committedQuery by rememberSaveable(mode.searchId) { mutableStateOf(mode.initialQuery) }
    val effectiveQuery = if (mode.searchId != null) committedQuery else state.onlineQuery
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
    val effectiveOrder = if (mode.searchId != null) searchOrder else state.onlineOrder
    val effectiveSubtitle = if (mode.searchId != null) searchSubtitle else state.onlineSubtitleOnly
    val effectiveFilters = if (mode.searchId != null) searchFilters else state.onlineFilters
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
    SideEffect(state.onlineQuery) {
        if (mode.searchId == null && state.onlineQuery != sent) {
            sent = state.onlineQuery
            text = state.onlineQuery
        }
    }
    var filterSheet by remember { mutableStateOf(false) }
    var createListSheet by remember { mutableStateOf(false) }
    var favSheet by remember { mutableStateOf(false) }
    // 成员列表（收藏/播放列表）的本地键；发现走分页、进度每档一份、历史是本地数据
    val listKey = when (source) {
        "favorites" -> "fav"
        "playlist" -> "pl|${mode.playlistId ?: openPlaylistId}"
        else -> null
    }

    // 输入停顿后再搜，避免每个字都请求
    LaunchedEffect(text) {
        if (discover && text != effectiveQuery) {
            // 清空（点叉/删光）立即回未搜索态，不等防抖
            if (text.isNotEmpty()) delay(450)
            if (mode.searchId != null) {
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
        initialPage = ORDERS.indexOfFirst { it.first == OnlineOrders.pageKey(effectiveOrder) },
        pageCount = ORDERS.size,
        selectedIndex = ORDERS.indexOfFirst { it.first == OnlineOrders.pageKey(effectiveOrder) },
        enabled = source == "discover",
    ) {
        if (mode.searchId != null) updateSearch { s -> s.copy(order = ORDERS[it].first) }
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
    SideEffect(source) {
        if (lastSource != null && lastSource != source) collapse.open()
        lastSource = source
    }
    // 搜索图标：根部打开搜索是叠搜索下钻目的地，搜索页关闭就是弹栈回上一层
    fun toggleSearch() {
        when {
            mode.searchId != null -> navigator.popTop()
            localSearch -> localSearch = false
            else -> {
                // 列表详情里点搜索：先退出详情再进发现搜索，避免顶栏无输入框、返回落点错位
                openPlaylistId = null
                if (!discover) online.onlineShow("discover")
                text = state.onlineQuery
                localSearch = true
            }
        }
    }
    PartitionPage(
        partitionKey = "asmr",
        online = online,
        navigator = navigator,
        onSettings = onSettings,
        collapse = collapse,
        list = { listRef },
        searching = searching,
        onSearch = { toggleSearch() },
        drilled = !mode.isRoot,
        searchField = {
            if (discover) SearchField(
                text,
                focus = text.isEmpty(),
                hint = stringResource(R.string.search_hint_full),
                onClose = {
                    // 下钻目的地先把已提交词清掉再弹栈，防 effect 随页面销毁被取消、旧词残留
                    if (mode.searchId != null) {
                        committedQuery = ""
                        online.noteSearchQuery(mode.searchId!!, "")
                        navigator.popTop()
                    } else localSearch = false
                },
                trailing = { IconButton({ favSheet = true }) { Icon(painterResource(R.drawable.ic_bookmark_rounded_fill0), stringResource(R.string.library_list_padding_1)) } },
            ) { text = it }
        },
        searchArea = {
            if (searching && discover) {
                AllSitesSearchAssist(text, navigator)
                SearchAssist(online, text) { text = it }
            }
        },
        tiles = TILES.map { source ->
            PartitionTile(
                tile = { onClick ->
                    when (source) {
                        "discover" -> discoverTile(com.nlhaiuy.asplayer.core.UiText.Res(R.string.library_suggestions_1), onClick)
                        "marks" -> progressTile(onClick)
                        "lists" -> listTile(onClick)
                        else -> historyTile(onClick)
                    }
                },
                needsAccount = source != "discover" && source != "history",
            ) { openPlaylistId = null; localSearch = false; online.onlineShow(source) }
        },
        tabs = {
            if (source == "lists") ScrollTopArrowStrip(collapse, scrollTop) {
                SonaTab(stringResource(R.string.online_toggle_search_1), false) { createListSheet = true }
            } else when (source) {
                    "discover" -> SonaTabsRow(ORDERS.map { stringResource(it.second) }, pagerState, onReselect = scrollTop) {
                    // 价格方向：只在价格页签出现，点按在高→低/低→高之间切换
                    if (OnlineOrders.isPrice(effectiveOrder)) {
                        val asc = effectiveOrder == OnlineOrders.PRICE_ASC
                        val toggleOrder = {
                            val next = OnlineOrders.togglePrice(effectiveOrder)
                            if (mode.searchId != null) updateSearch { s -> s.copy(order = next) }
                            else online.onlineFilter(order = next)
                        }
                        val desc = stringResource(if (asc) R.string.sort_price_asc else R.string.sort_price_desc)
                        if (asc) FilledTonalIconButton(toggleOrder, IconButtonDefaults.shapes()) {
                            Icon(painterResource(R.drawable.ic_sort_rounded_fill0_automirrored), desc)
                        } else IconButton(toggleOrder, IconButtonDefaults.shapes()) {
                            Icon(painterResource(R.drawable.ic_sort_rounded_fill0_automirrored), desc)
                        }
                    }
                    // 只看有字幕、筛选：固定在最右
                    val on = effectiveSubtitle
                    val toggle = {
                        if (mode.searchId != null) updateSearch { s -> s.copy(subtitleOnly = !on) }
                        else online.onlineFilter(subtitleOnly = !on)
                    }
                    if (on) FilledTonalIconButton(toggle, IconButtonDefaults.shapes()) { Icon(painterResource(R.drawable.ic_subtitles_rounded_fill1), stringResource(R.string.online_toggle_1)) }
                    else IconButton(toggle, IconButtonDefaults.shapes()) { Icon(painterResource(R.drawable.ic_subtitles_rounded_fill0), stringResource(R.string.online_toggle_2)) }
                    val n = effectiveFilters.count
                    IconButton({ filterSheet = true }, IconButtonDefaults.shapes(), Modifier.padding(end = 4.dp)) {
                        BadgedBox(badge = { if (n > 0) Badge { Text("$n") } }) {
                            Icon(
                                painterResource(R.drawable.ic_filter_list_rounded_fill0),
                                stringResource(R.string.online_n_1),
                                tint = if (n > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    }
                    "marks" -> SonaTabsRow(
                        PROGRESS.map { (key, labelRes) -> state.progressCounts[key]?.let { "${stringResource(labelRes)} $it" } ?: stringResource(labelRes) },
                        marksPagerState,
                        onReselect = scrollTop,
                    )
                    "playlist" -> SonaTabStrip {
                        SonaTab(stringResource(R.string.online_n_2), false) {
                            if (mode.sourceOverride != null) navigator.popTop() else openPlaylistId = null
                        }
                        SonaTab(
                            mode.playlistLabel.ifEmpty { openPlaylistLabel.ifEmpty { null } ?: state.onlinePlaylist?.label?.text().orEmpty() },
                            true,
                        ) { scrollTop() }
                    }
                    "history" -> ScrollTopArrowStrip(collapse, scrollTop) {
                        SonaTab(stringResource(R.string.common_clear_history), false) { online.clearOnlineHistory() }
                    }
                    "favorites" -> ScrollTopArrowStrip(collapse, scrollTop)
                    else -> Unit
                    }
        },
    ) {
        if (discover) {
            // 每页独立的分页数据与网格滚动状态（按排序的 onlineKey）；下拉刷新、折叠头部
            // 都是纵向手势，与 Pager 的横向滑动不冲突
            TabPager(pagerState) { page ->
                // 价格页按当前方向取数（price/price_asc），其余页就是页签自己的排序键
                val order = if (ORDERS[page].first == OnlineOrders.PRICE && OnlineOrders.isPrice(effectiveOrder)) {
                    effectiveOrder
                } else {
                    ORDERS[page].first
                }
                val pageKey = online.onlineKeyForOrder(order, effectiveQuery, effectiveSubtitle, effectiveFilters)
                val pagePaging = remember(pageKey, state.pagerEpoch) {
                    online.onlinePagerForOrder(order, effectiveQuery, effectiveSubtitle, effectiveFilters)
                }
                    .collectAsLazyPagingItems()
                PagingWorkGrid(online, navigator, pageKey, pagePaging, collapse, order = order, stringResource(R.string.online_page_paging_1), active = page == pagerState.currentPage) { listRef = it }
            }
        } else if (source == "marks") {
            TabPager(marksPagerState) { page ->
                val progress = PROGRESS[page].first
                MemberWorkGrid(
                    online, navigator, "marks|$progress", "marks", null, collapse,
                    stringResource(R.string.online_progress_1), active = page == marksPagerState.currentPage,
                ) { listRef = it }
            }
        } else when {
            source == "lists" -> PlaylistList(online, navigator, collapse, onOpen = { openPlaylistId = it.first; openPlaylistLabel = it.second }) { listRef = it }
            source == "history" -> HistoryWorkGrid(online, navigator, collapse) { listRef = it }
            else -> MemberWorkGrid(
                online, navigator, listKey ?: "fav", source, mode.playlistId ?: openPlaylistId, collapse,
                when (source) {
                    "favorites" -> stringResource(R.string.online_progress_2)
                    "playlist" -> stringResource(R.string.online_progress_3)
                    else -> stringResource(R.string.online_page_paging_1)
                },
            ) { listRef = it }
        }
    }
    if (filterSheet) FilterSheet(effectiveFilters, { next ->
        if (mode.searchId != null) updateSearch { s -> s.copy(filters = next) }
        else online.onlineFilter(filters = next)
    }) { filterSheet = false }
    if (favSheet) FavoritesSheet(online, navigator, if (discover) effectiveQuery else "", onDismiss = { favSheet = false })
    if (createListSheet) CreatePlaylistSheet(online) { createListSheet = false }
}

/** 我的标签收藏：按社团、声优、标签分类，点一下按它搜索，长按取消收藏或屏蔽。 */
@Composable
internal fun FavoritesSheet(
    online: OnlineViewModel,
    navigator: Navigator,
    baseQuery: String,
    onDismiss: () -> Unit,
    /** 点中一项的搜索动作；默认去 ASMRONE 搜索，站点/本地分区传入本分区搜索。 */
    onPick: ((String) -> Unit)? = null,
) {
    val state by online.uiState.collectAsStateWithLifecycle()
    Sheet(stringResource(R.string.library_list_padding_1), onDismiss) {
        val named = state.favorites.filter { it.name.isNotBlank() }
        if (named.isEmpty()) {
            Hint(stringResource(R.string.online_named_1))
            return@Sheet
        }
        Text(
            stringResource(R.string.online_named_2),
            Modifier.padding(bottom = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        listOf("circle", "va", "tag").forEach { kind ->
            val items = named.filter { it.kind == kind }
            if (items.isEmpty()) return@forEach
            Text(
                "${kindLabel(kind)} · ${items.size}",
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
                        if (onPick != null) onPick(fav.name)
                        else navigator.pushOnlineSearch(online.onlineSearchQuery(SearchSyntax.token(kind, fav.name), baseQuery))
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
    Sheet(stringResource(R.string.online_n_1), onDismiss) {
        FilterGroup(
            stringResource(R.string.sort_rating),
            OnlineFilters.RATES.map { it to (it?.let { r -> "≥$r" } ?: stringResource(R.string.filter_unlimited)) },
            f.rate,
            custom = CustomInput(stringResource(R.string.online_f_2), decimal = true, parse = { it.toDoubleOrNull()?.takeIf { v -> v in 0.0..5.0 } }, show = { "≥$it" }),
        ) { onFiltersChange(f.copy(rate = it)) }
        FilterGroup(
            stringResource(R.string.sort_sales),
            OnlineFilters.SELLS.map { it to (it?.let { n -> "≥$n" } ?: stringResource(R.string.filter_unlimited)) },
            f.sell,
            custom = CustomInput(stringResource(R.string.sort_sales), parse = { it.toIntOrNull()?.takeIf { v -> v > 0 } }, show = { "≥$it" }),
        ) { onFiltersChange(f.copy(sell = it)) }
        FilterGroup(
            stringResource(R.string.sort_price),
            OnlineFilters.PRICES.map { it to priceRangeLabel(it) },
            f.price,
            custom = CustomInput(
                stringResource(R.string.filter_price_custom),
                ascii = true,
                parse = { PriceRange.parse(it) },
                show = { priceRangeLabel(it) },
            ),
        ) { onFiltersChange(f.copy(price = it)) }
        FilterGroup(
            stringResource(R.string.audio_info_file_section_5),
            OnlineFilters.DURATIONS.map { it to (it?.let { m -> durationLabel(m) } ?: stringResource(R.string.filter_unlimited)) },
            f.durationMin,
            custom = CustomInput(stringResource(R.string.online_f_3), parse = { it.toIntOrNull()?.takeIf { v -> v > 0 } }, show = { durationLabel(it) }),
        ) { onFiltersChange(f.copy(durationMin = it)) }
        FilterGroup(stringResource(R.string.online_f_4), OnlineFilters.AGES.map { (k, res) -> k to stringResource(res) }, f.age) { onFiltersChange(f.copy(age = it)) }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            androidx.compose.material3.OutlinedButton(
                { onFiltersChange(OnlineFilters()) }, ButtonDefaults.shapes(),
                Modifier.weight(1f),
                enabled = f.count > 0) { Text(stringResource(R.string.online_f_5)) }
            Button(onDismiss, ButtonDefaults.shapes(), Modifier.weight(1f)) { Text(stringResource(R.string.online_f_6)) }
        }
    }
}

/** 作品页信息行里的一项：图标和文字间距、字号统一。 */
@Composable
private fun durationLabel(minutes: Int) = if (minutes < 60 || minutes % 60 != 0) stringResource(R.string.online_duration_label_1, minutes) else stringResource(R.string.online_duration_label_2, minutes / 60)

/** 价格区间芯片文字：免费/≤上限/下限–上限/≥下限（上限内部不含，显示时减一回到含端）。 */
@Composable
private fun priceRangeLabel(range: PriceRange?): String = when {
    range == null -> stringResource(R.string.filter_unlimited)
    range.min == null && range.maxExclusive == 1 -> stringResource(R.string.filter_price_free)
    range.min == null -> "≤${(range.maxExclusive ?: 1) - 1}"
    range.maxExclusive == null -> "≥${range.min}"
    else -> "${range.min}–${range.maxExclusive - 1}"
}

/** 自定义数值：parse 把输入转成数值（不合法返回 null），show 是选中后芯片上的文字。 */
private class CustomInput<T : Any>(
    val label: String,
    val decimal: Boolean = false,
    /** 区间输入要打连字符，数字键盘不保证有，改 ASCII 键盘。 */
    val ascii: Boolean = false,
    val parse: (String) -> T?,
    val show: @Composable (T) -> String,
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
    // 用 remember 而非 rememberTextFieldState：后者 saveable，筛选弹窗重开会恢复上次自定义输入，改变原行为
    val input = remember(selected) { TextFieldState("") }
    val parsed = custom.parse(input.text.toString().trim())
    // 键：0 起是预设项，-2 是当前的自定义值，-1 是“自定义”开关
    val keys = options.mapIndexed { i, o -> i to o.second } +
        listOfNotNull(extra?.let { -2 to custom.show(it) }) + (-1 to stringResource(R.string.online_keys_1))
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
                state = input,
                modifier = Modifier.padding(start = 40.dp, top = 6.dp).width(160.dp).height(36.dp).focusRequester(requester),
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = if (input.text.isNotBlank() && parsed == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(
                    keyboardType = when {
                        custom.ascii -> KeyboardType.Ascii
                        custom.decimal -> KeyboardType.Decimal
                        else -> KeyboardType.Number
                    },
                    imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                ),
                // 不调 performDefaultAction：同旧 KeyboardActions(onDone) 覆盖默认（不自动收键盘/移焦点）
                onKeyboardAction = { parsed?.let(onSelect) ?: run { editing = false } },
                decorator = { inner ->
                    Box(
                        Modifier.fillMaxSize().clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 14.dp),
                        Alignment.CenterStart,
                    ) {
                        if (input.text.isEmpty()) Text(stringResource(R.string.online_requester_1, custom.label), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

/**
 * ASMRONE 发现/搜索的作品网格：数据来自分页，网格本身交给共用的 [WorksGrid]，
 * 这里只翻译数据、加载状态和卡片。成员列表（进度/收藏/播放列表）不走分页，
 * 见 [MemberWorkGrid]；历史见 [HistoryWorkGrid]。
 */
@Composable
private fun PagingWorkGrid(
    online: OnlineViewModel,
    navigator: Navigator,
    key: String,
    paging: LazyPagingItems<OnlineWork>,
    collapse: CollapsingHeaderState,
    // 当前排序条件：封面右下指标按它显示（最新→日期/销量→销量/评分→评分；热门无数值字段不写）
    order: String,
    emptyText: String,
    active: Boolean = true,
    onList: (androidx.compose.foundation.gestures.ScrollableState?) -> Unit,
) {
    // 滚动状态按目的地保存（Navigation 3 entry saved state）：rememberSaveable + LazyGridState.Saver，
    // 叠上作品页/搜索页再弹栈回来，SaveableStateHolder 恢复原位置；key 区分排序/搜索列表。
    val grid = rememberSaveable(key, saver = LazyGridState.Saver) { online.gridState(key) }
    val total by remember(key) { online.onlineTotalFlow(key) }
        .collectAsStateWithLifecycle(null)
    val loadState = paging.loadState
    // 网格索引必须与分页索引同一坐标系：条数用 itemCount（含未加载占位），
    // 取项用 paging[index]（顺带按 prefetchDistance 触发追加/回填）。
    // 不能用 itemSnapshotList.items：它只含已加载窗口，Room 分页源失效重载后
    // 窗口从锚点附近开始、placeholdersBefore 被丢掉，网格 0 号就不再是最新
    // 第一部，滑一段后点回顶部落到窗口首项而非最新。
    WorkGridContent(
        online, navigator, grid, key, paging.itemCount, { paging[it] }, emptyList(),
        collapse, emptyText, active, onList,
        metricKind = CoverMetrics.onlineKind(order),
        load = WorksGridLoad(
            refreshing = loadState.refresh is LoadState.Loading,
            appending = loadState.append is LoadState.Loading,
            refreshError = (loadState.refresh as? LoadState.Error)?.let { it.error.message ?: stringResource(R.string.online_view_model_merged_1) },
            appendError = (loadState.append as? LoadState.Error)?.let { it.error.message ?: stringResource(R.string.online_view_model_merged_1) },
            endReached = loadState.append.endOfPaginationReached,
            total = total,
        ),
        onRefresh = { paging.refresh() },
        onRetry = { paging.retry() },
    )
}

/**
 * 成员列表是否按刷新中显示：第一份本地列表还没读到（worksLoaded 为假）时也算，
 * 界面走首次加载分支不挂空网格，滚动索引不会被钳到顶部。
 */
internal fun memberListRefreshing(worksLoaded: Boolean, syncRefreshing: Boolean): Boolean =
    !worksLoaded || syncRefreshing

/**
 * ASMRONE 成员列表（进度各档、收藏、播放列表）的作品网格：只读本地库关系查询，
 * 网络只把站内成员同步进库。作品流由 ViewModel 按列表稳定持有并保留最后一份，
 * 重进不以空列表起步（空网格先挂载会把滚动索引钳到顶部）；改标记只增删本地
 * 那一条，画面按首个可见作品身份锚定（见 [WorkGridContent] 的 anchorByIdentity），
 * 视口上方增删不跳位。LazyGridState 本身只记索引，不按 key 锚定。
 */
@Composable
private fun MemberWorkGrid(
    online: OnlineViewModel,
    navigator: Navigator,
    key: String,
    source: String,
    playlistId: String?,
    collapse: CollapsingHeaderState,
    emptyText: String,
    active: Boolean = true,
    onList: (androidx.compose.foundation.gestures.ScrollableState?) -> Unit,
) {
    val state by online.uiState.collectAsStateWithLifecycle()
    val grid = rememberSaveable(key, saver = LazyGridState.Saver) { online.gridState(key) }
    // null = 还没读到第一份（与空列表分开）：此时按首次加载显示，不挂空网格钳滚动索引
    val works by remember(key, state.pagerEpoch) { online.memberWorks(key) }
        .collectAsStateWithLifecycle()
    val sync = online.memberSync(key)
    // 进列表确保同步过站内成员；账号空间切换（pagerEpoch）后按新空间重新确保
    SideEffect(key, state.pagerEpoch) { online.ensureMemberList(key, source, playlistId) }
    // 滚近已同步末尾时追加下一页站内成员进库
    LaunchedEffect(key, works?.size, sync.end) {
        snapshotFlow { grid.firstVisibleItemIndex }.collect { first ->
            val size = works?.size ?: 0
            if (size > 0 && first + 12 >= size) {
                online.appendMemberList(key, source, playlistId)
            }
        }
    }
    WorkGridContent(
        online, navigator, grid, key, works.orEmpty().size, { works.orEmpty().getOrNull(it) },
        works.orEmpty().map { it.id }, collapse, emptyText, active, onList,
        anchorByIdentity = true,
        load = WorksGridLoad(
            refreshing = memberListRefreshing(works != null, sync.refreshing),
            appending = sync.appending,
            refreshError = sync.refreshError,
            appendError = sync.appendError,
            endReached = sync.end,
            total = state.memberTotals[key],
        ),
        onRefresh = { online.refreshMemberList(key, source, playlistId) },
        onRetry = { online.retryMemberList(key, source, playlistId) },
    )
}

/** ASMRONE 历史的作品网格：本地数据直接用列表，下拉重新读一遍。 */
@Composable
private fun HistoryWorkGrid(
    online: OnlineViewModel,
    navigator: Navigator,
    collapse: CollapsingHeaderState,
    onList: (androidx.compose.foundation.gestures.ScrollableState?) -> Unit,
) {
    val state by online.uiState.collectAsStateWithLifecycle()
    val grid = rememberSaveable(saver = LazyGridState.Saver) { online.gridState(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    WorkGridContent(
        online, navigator, grid, null, state.onlineWorks.size, { state.onlineWorks.getOrNull(it) },
        state.onlineWorks.map { it.id }, collapse,
        stringResource(R.string.online_context_1), active = true, onList = onList,
        anchorByIdentity = true,
        load = WorksGridLoad(endReached = true, total = state.onlineWorks.size),
        onRefresh = {
            val count = online.refreshHistory()
            com.nlhaiuy.asplayer.core.AppMessages.show(resources.getString(R.string.online_count_1, count))
        },
        onRetry = {},
    )
}

/** 三种 ASMRONE 作品网格共用的内容：条目 key 是作品 id，未加载占位（null）画空卡。 */
@Composable
private fun WorkGridContent(
    online: OnlineViewModel,
    navigator: Navigator,
    grid: LazyGridState,
    key: String?,
    count: Int,
    itemAt: (Int) -> OnlineWork?,
    anchorIds: List<Long?>,
    collapse: CollapsingHeaderState,
    emptyText: String,
    active: Boolean,
    onList: (androidx.compose.foundation.gestures.ScrollableState?) -> Unit,
    // 成员/历史列表：条目增删后按首个可见作品身份对齐画面（LazyGridState 只记索引，
    // 视口上方插入/移除会让同一索引换成别的作品）；发现分页刷新语义不同，不锚定
    anchorByIdentity: Boolean = false,
    // 封面指标种类：发现按排序条件（热门为 null 不画角标），成员/历史无排序条件不写（默认 null）
    metricKind: CoverMetricKind? = null,
    load: WorksGridLoad,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
) {
    val state by online.uiState.collectAsStateWithLifecycle()
    val wanSuffix = stringResource(R.string.cover_metric_wan_suffix)
    val subpackCodes by online.subpackCodes.collectAsStateWithLifecycle()
    val onlineSubCodes by online.onlineSubCodes.collectAsStateWithLifecycle()
    SideEffect(Unit) { online.ensureOnlineSubsFresh() }
    // 身份锚定：记上一份条目 id，增删让锚点（首个可见作品）下标变了就按新下标对齐，
    // 插入/移除在视口上方时画面不动；锚点本身被移除则下一张自然顶上，不做位置恢复
    var prevIds by remember(key) { mutableStateOf<List<Long?>>(emptyList()) }
    LaunchedEffect(anchorIds, anchorByIdentity) {
        if (!anchorByIdentity) return@LaunchedEffect
        val anchorId = prevIds.getOrNull(grid.firstVisibleItemIndex)
        val ids = anchorIds
        val newIndex = anchorIndexOf(ids, anchorId)
        if (newIndex >= 0 && newIndex != grid.firstVisibleItemIndex) {
            grid.scrollToItem(newIndex, grid.firstVisibleItemScrollOffset)
        }
        prevIds = ids
    }
    WorksGrid(
        state = grid,
        count = count,
        itemKey = { i -> itemAt(i)?.id ?: "ph:$i" },
        itemAt = itemAt,
        collapse = collapse,
        onRefresh = onRefresh,
        load = load,
        scrollKey = key,
        active = active,
        onList = onList,
        onRetry = onRetry,
        endLabel = { stringResource(R.string.online_new_index_1, it) },
        // 空状态下手动下拉的刷新中：留空（指示器在顶端），其余显示提示
        empty = { if (!load.refreshing) Hint(emptyText) },
    ) { work ->
        // 卡片长按菜单与站点分区统一：想听/全站搜索/浏览器/DLsite
        var cardMenu by remember(work.id) { mutableStateOf(false) }
        var account by remember(work.id) { mutableStateOf(false) }
        val uriHandler = LocalUriHandler.current
        // 进度读标记单一数据源：详情/长按改过立刻反映，不再本地记一份覆盖
        val progress = state.marksByWork[work.id]?.progress ?: work.progress
        // 指标文本预计算：只在条件/数值变化时重算，不逐卡逐重组格式化
        val yenPrefix = stringResource(R.string.cover_metric_yen_prefix)
        val metric = remember(work.id, metricKind, work.release, work.downloads, work.rating, work.price, wanSuffix, yenPrefix) {
            metricKind?.let {
                CoverMetrics.of(
                    it, dateRaw = work.release, downloads = work.downloads, rating = work.rating,
                    wanSuffix = wanSuffix, price = work.price, yenPrefix = yenPrefix,
                )
            }
        }
        Box {
            WorkCard(
                WorkCardModel(
                    coverKey = onlineCoverKey(work.id),
                    cover = online.cover(work.id),
                    title = work.title,
                    subtitle = work.circle.orEmpty(),
                    trailingSubtitle = work.voices.joinToString("、").takeIf { it.isNotEmpty() },
                    ageTag = work.ageLabel,
                    hasSubtitle = work.hasSubtitle,
                    localSubtitle = work.code.uppercase() in subpackCodes,
                    onlineSubtitle = work.code.uppercase() in onlineSubCodes,
                    code = work.code,
                    metric = metric,
                    onLongClick = { cardMenu = true },
                    onClick = { online.openOnlineWork(work); navigator.openOnlineWork(work.id) },
                ),
                Modifier.animateItem(),
            )
            AppDropdownMenu(cardMenu, { cardMenu = false }) {
                AppMenuItem(
                    if (progress == "marked") stringResource(R.string.all_sites_search_progress_1) else stringResource(R.string.progress_marked),
                    {
                        cardMenu = false
                        if (state.account == null) account = true else {
                            val next = if (progress == "marked") null else "marked"
                            online.setProgress(work, next)
                        }
                    },
                    icon = R.drawable.ic_headphones_rounded_fill1,
                )
                AppMenuItem(
                    stringResource(R.string.common_all_sites_search),
                    { cardMenu = false; navigator.pushAllSitesSearch(work.code) },
                    icon = R.drawable.ic_search_rounded_fill0,
                )
                AppMenuItem(
                    stringResource(R.string.all_sites_search_next_1, PartitionNames.ASMR),
                    { cardMenu = false; runCatching { uriHandler.openUri(ASMR_SITE + work.code) } },
                    icon = R.drawable.ic_public_rounded_fill0,
                )
                AppMenuItem(
                    stringResource(R.string.common_open_dlsite),
                    { cardMenu = false; runCatching { uriHandler.openUri(WorkCode.pageUrl(work.code)) } },
                    icon = R.drawable.ic_public_rounded_fill0,
                )
            }
        }
        if (account) AccountSheet(online, "asmr") { account = false }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun OnlineWorkScreen(online: OnlineViewModel, playback: PlaybackViewModel, navigator: Navigator, work: OnlineWork) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val state by online.uiState.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    var menu by remember { mutableStateOf(false) }
    var document by remember(work.id) { mutableStateOf<com.nlhaiuy.asplayer.core.Extra?>(null) }
    val opened = remember(work.id) { mutableStateMapOf<String, Boolean>() }
    val detail = state.onlineDetails[work.id]
    val groups = detail?.groups
    // 按文件树分节（子作品/特典两级折叠）；普通作品全是单组节，平铺与旧版一致
    val sections = remember(groups) {
        groups?.let { com.nlhaiuy.asplayer.core.FileTree.sections(it.map { g -> com.nlhaiuy.asplayer.core.OnlineTracks.groupInfo(g) }) }
            .orEmpty()
    }
    val current = playbackState.playerState.track?.uri
    // 打开详情预下载需要的在线字幕（有在线人工且站内无字幕，或本地包没有且有在线AI），后台进行
    SideEffect(work.code) {
        playback.ensureOnlineSubsFresh()
        playback.prefetchOnlineSub(work.code, work.hasSubtitle)
    }
    // 字幕来源（本地包 + 已缓存在线，各来源文件名）：音轨行字幕标识按与播放相同的匹配判定，
    // 在线未下载的不算（不假报逐轨匹配），下载就绪后 cachedWorks 变化自动重查
    val subpackState by playback.subpackState.collectAsStateWithLifecycle()
    val onlineSubState by playback.onlineSubState.collectAsStateWithLifecycle()
    // 查库走 IO：组合在主线程，同步查库会被导入/补算的写锁堵住触发 ANR
    val subpackSources by produceState(
        emptyList<com.nlhaiuy.asplayer.core.SubpackRules.SourceFiles>(),
        work.code, subpackState.codes, subpackState.packs,
        onlineSubState.cachedWorks, onlineSubState.enabled,
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            playback.subpackSources(work.code.uppercase())
        }
    }

    // 滚动状态按目的地保存（Navigation 3 entry saved state）：系列跳转压入新详情后，
    // 原详情离开组合，其位置由 saveable 状态持有者保留，返回时还原，不被新详情覆盖。
    val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }

    // 点标签/社团/声优/系列搜索：叠搜索下钻目的地，基准词取栈里最近一层搜索的当前词
    val ifResumed = rememberIfResumed()
    val sharedLocals = LocalSharedLocals.current
    val cardOrigins = sharedLocals?.origins
    val pageId = sharedLocals?.pageIdState?.value
    fun search(token: String) = ifResumed {
        val base = navigator.onlineSearchBase(state.onlineSource, state.onlineQuery, online::searchQueryOf)
        navigator.pushOnlineSearch(online.onlineSearchQuery(token, base))
    }

    WorkDetailPage(
        topTitle = work.code,
        partitionKey = "asmr",
        onOpenPartition = { key ->
            selectSource(online, navigator, key)
            navigator.popToPartitionRoot(key)
        },
        onBack = { navigator.popTop() },
        cover = online.cover(work.id),
        coverKey = onlineCoverKey(work.id),
        title = work.title,
        onPlay = { groups?.firstOrNull()?.let { online.playOnline(work, it, 0) } },
        playEnabled = !groups.isNullOrEmpty(),
        listState = listState,
        link = DetailLink(stringResource(R.string.all_sites_search_next_1, PartitionNames.ASMR), ASMR_SITE + work.code),
        meta = DetailMeta(
            rating = work.rating,
            ratingCount = work.ratingCount,
            durationSec = work.durationSec,
            downloads = work.downloads,
            price = work.price.takeIf { it >= 0 },
            age = work.ageLabel,
            release = work.release,
        ),
        actions = {
            AccountActions(online, work)
        },
        moreAction = {
            Box {
                MorePill { menu = true }
                AppDropdownMenu(menu, { menu = false }) {
                    AppMenuItem(
                        stringResource(R.string.all_sites_search_next_1, PartitionNames.ASMR),
                        { menu = false; runCatching { uriHandler.openUri(ASMR_SITE + work.code) } },
                        icon = R.drawable.ic_public_rounded_fill0,
                    )
                    AppMenuItem(
                        stringResource(R.string.common_open_dlsite),
                        { menu = false; runCatching { uriHandler.openUri(WorkCode.pageUrl(work.code)) } },
                        icon = R.drawable.ic_public_rounded_fill0,
                    )
                    AppMenuItem(
                        stringResource(R.string.common_all_sites_search),
                        { menu = false; navigator.pushAllSitesSearch(work.code) },
                        icon = R.drawable.ic_search_rounded_fill0,
                    )
                }
            }
        },
        // 系列来自 DLsite 的作品资料（后台加载），没有系列的作品不显示
        people = buildList {
            work.circle?.let { c ->
                add(DetailChip(c, "circle", actions = online.pillActions("circle", c, work.circleId.orEmpty())) { search("\$circle:$c\$") })
            }
            work.voices.forEach { v ->
                add(DetailChip(v, "va", actions = online.pillActions("va", v, work.voiceIds[v].orEmpty())) { search("\$va:$v\$") })
            }
            detail?.info?.let { i ->
                i.series?.takeIf { state.seriesWorks[i.seriesId]?.let { w -> w.size < 2 } == true }?.let { s ->
                    add(DetailChip(stringResource(R.string.online_base_1, s), "series", actions = seriesActions(i) { runCatching { uriHandler.openUri(it) } }) { search(s) })
                }
            }
        },
        series = {
            detail?.info?.let { i ->
                SeriesSection(online, i, navigator, onSearch = { search(it) }) { other, from -> ifResumed { openSeries(online, navigator, other, from, cardOrigins, pageId) } }
            }
        },
        editions = work.editions.map { (label, id) -> DetailChip(label) { ifResumed { navigator.openOnlineWork(id) } } },
        tags = work.tags.map { tag ->
            DetailChip(
                tag,
                dim = tag in work.lowTags,
                actions = online.pillActions("tag", work.tagKeys[tag] ?: tag, work.tagIds[work.tagKeys[tag] ?: tag].orEmpty()),
            ) { search("\$tag:${work.tagKeys[tag] ?: tag}\$") }
        },
        // 插画：作者名在上，作品文件里的插画缩略图在下；站内没有作者数据，点作者改去 DLsite 按创作者搜索
        illust = DetailIllust(
            names = detail?.info?.illust.orEmpty(),
            onName = { runCatching { uriHandler.openUri("https://www.dlsite.com/maniax/fsr/=/keyword_creater/" + android.net.Uri.encode(it)) } },
            images = detail?.images.orEmpty(),
            imageGroups = detail?.imageGroups.orEmpty(),
        ),
    ) {
        // 台本与说明：与本地详情同一节，默认折叠，在音频目录上方；按子作品节分组
        textsGroup(resources, detail?.texts.orEmpty(), opened, sections.map { it.label }.toSet()) { document = it }
        when {
            detail?.error != null -> item(key = "error", contentType = "error") {
                DetailErrorRetry(detail.error.orEmpty()) { online.openOnlineWork(work) }
            }
            groups == null -> Unit
            groups.isEmpty() -> item(key = "empty", contentType = "empty") { DetailEmptyHint(stringResource(R.string.online_view_model_play_site_1)) }
            else -> trackSections(
                sections,
                groups.associate { group ->
                    val sectionLabel = sections.firstOrNull { group.path in it.groupPaths }?.label.orEmpty()
                    val title = if (sections.sectioned()) {
                        val label = com.nlhaiuy.asplayer.core.FileTree.groupLabel(
                            group.path, sectionLabel, group.video, groups.map { it.path },
                        )
                        listOf(resources.text(label), formatsOf(group.tracks.map { it.fileName }), group.tracks.size.toString())
                            .filter { it.isNotEmpty() }.joinToString(" · ")
                    } else {
                        trackGroupTitle(group.path, group.tracks.size, group.video, formatsOf(group.tracks.map { it.fileName }), audioLabel = resources.getString(R.string.file_audio), videoLabel = resources.getString(R.string.file_video))
                    }
                    group.path to TrackGroup(key = group.path, title = title) {
                        val strip = groupTitlesStripNumbers(group.tracks.map { it.title })
                        items(group.tracks.size, key = { "t:${group.tracks[it].uri}" }, contentType = { "track" }) { index ->
                        val track = group.tracks[index]
                        val playing = track.uri == current
                        val finished = !playing && track.uri in state.finishedTracks
                        val line = listOfNotNull(
                            track.fileName.substringAfterLast('.', "").uppercase().takeIf { it.isNotEmpty() },
                            track.durationMs.takeIf { it > 0 }?.let(TextRules::time),
                            "%.1f MB".format(track.size / 1_048_576.0).takeIf { track.size > 0 },
                        ).joinToString(" · ")
                        var menu by remember(track.uri) { mutableStateOf(false) }
                        Box {
                            TrackRow(
                                title = if (strip) stripLeadingTrackNumber(track.title) else track.title,
                                subtitle = line.ifEmpty { null },
                                state = trackStateOf(playing, finished),
                                video = group.video,
                                // 站内自带、本地字幕包或已缓存在线字幕能匹配到该音轨，行尾显示字幕标识（同一图标，不重复）
                                hasSubtitle = track.subtitleUri != null ||
                                    com.nlhaiuy.asplayer.core.SubpackRules.pickSource(track.fileName, subpackSources) != null,
                                number = index + 1,
                                onLongClick = { menu = true },
                            ) { online.playOnline(work, group, index) }
                            var trackInfo by remember(track.uri) { mutableStateOf(false) }
                            AppDropdownMenu(menu, { menu = false }) {
                                TrackQueueMenuItems(playback, track) { menu = false }
                                AppMenuItem(stringResource(R.string.audio_info_header_1), { trackInfo = true; menu = false }, icon = R.drawable.ic_info_rounded_fill0)
                            }
                            if (trackInfo) TrackInfoSheet(track, work.code) { trackInfo = false }
                        }
                    }
                    }
                },
                opened,
            )
        }
    }
    document?.let { extra ->
        DocumentViewer(extra, { document = null }, { online.readOnlineText(extra.uri) }) {
            online.readOnlinePdf(extra.uri)
        }
    }
}

/**
 * 账号面板。[partitionKey] 是打开面板时所在分区：在线分区显示跳该站点主页的按钮，
 * 本地音声库没有网页，不显示。
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun AccountSheet(online: OnlineViewModel, partitionKey: String, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val state by online.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    // 用 remember 而非 rememberTextFieldState：后者 saveable，账号弹窗重开会恢复用户名/密码/旧接口地址，改变原行为（密码尤其不能恢复）
    val name = remember { TextFieldState("") }
    val password = remember { TextFieldState("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var hostError by remember { mutableStateOf<String?>(null) }
    // 改地址即清错误提示：旧 onValueChange 的副作用走 onTextChanged（程序化回显也会触发，此时错误本就已清）
    val host = remember { TextFieldState(state.onlineHost, onTextChanged = { hostError = null }) }
    var showPassword by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val canLogin = !busy && name.text.isNotBlank() && password.text.isNotEmpty()

    // 键盘回车、点按钮走同一条提交路径；提交时先收键盘，免得错误提示和按钮被挡住
    fun login() {
        if (!canLogin) return
        // 先快照成字符串再进协程：登录途中框内文字变化不影响本次提交
        val userName = name.text.toString()
        val userPassword = password.text.toString()
        keyboard?.hide()
        focus.clearFocus()
        busy = true
        error = null
        scope.launch {
            error = online.login(userName, userPassword)
            busy = false
            if (error == null) onDismiss()
        }
    }

    // 接口地址校验（审计 23）：只接受 https，密码与令牌会发往这个地址；
    // 换到不同主机将退出登录（旧令牌不发往新主机），先弹窗确认
    var pendingHost by remember { mutableStateOf<String?>(null) }
    fun applyHostValue(value: String) {
        scope.launch {
            val result = online.setOnlineHost(value)
            if (result.error != null) {
                hostError = result.error
            } else {
                hostError = null
                host.setTextAndPlaceCursorAtEnd(result.effective)
            }
        }
    }
    fun applyHost() {
        val value = host.text.toString().trim()
        when (val parsed = com.nlhaiuy.asplayer.core.HostAddress.parse(value)) {
            is com.nlhaiuy.asplayer.core.HostAddress.Result.Invalid -> {
                hostError = resources.getString(parsed.reasonRes)
                return
            }
            else -> Unit
        }
        hostError = null
        keyboard?.hide()
        focus.clearFocus()
        if (online.hostChangeClearsLogin(value)) pendingHost = value
        else applyHostValue(value)
    }

    val uriHandler = LocalUriHandler.current
    Sheet(
        if (state.account == null) stringResource(R.string.online_uri_handler_1, PartitionNames.ASMR) else stringResource(R.string.components_logged_in_2),
        onDismiss,
        // 含输入框：不要半展开。半展开时表单只露出下半屏，键盘一弹，输入框落在键盘后面
        skipPartiallyExpanded = true,
        headerActions = {
            if (partitionKey != "local") {
                val webUrl = when (partitionKey) {
                    "jp" -> Japanese.BASE
                    "a18" -> Asmr18.BASE
                    "jasmr" -> "https://www.jasmr.net"
                    "emoe" -> "https://asmr.emoe.top"
                    else -> ASMR_SITE.removeSuffix("work/")
                }
                IconButton({ runCatching { uriHandler.openUri(webUrl) } }, IconButtonDefaults.shapes()) {
                    Icon(painterResource(R.drawable.ic_public_rounded_fill0), stringResource(R.string.online_web_url_1, PartitionNames.label(partitionKey) ?: partitionKey))
                }
            }
        },
    ) {
        val user = state.account
        if (user != null) {
            Text(stringResource(R.string.online_user_1, user), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 8.dp))
            OutlinedButton({ online.logout() }, ButtonDefaults.shapes(), Modifier.fillMaxWidth().height(52.dp)) { Text(stringResource(R.string.online_user_2)) }
        } else {
            Text(
                stringResource(R.string.online_user_3),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            OutlinedTextField(
                state = name,
                modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Username },
                enabled = !busy,
                label = { Text(stringResource(R.string.online_user_4)) },
                lineLimits = TextFieldLineLimits.SingleLine,
                // 账号名不要自动更正/联想；回车跳到密码框
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Next,
                ),
            )
            Spacer(Modifier.height(8.dp))
            // 官方安全输入框恒单行、默认遮罩 •；用 Hidden 不用 System：System 可能短暂露出末位字符，
            // 旧 PasswordVisualTransformation 恒全遮罩，Hidden 才与原观感一致，眼睛图标切 Visible
            OutlinedSecureTextField(
                state = password,
                modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Password },
                enabled = !busy,
                label = { Text(stringResource(R.string.online_user_5)) },
                textObfuscationMode = if (showPassword) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
                trailingIcon = {
                    IconButton({ showPassword = !showPassword }, IconButtonDefaults.shapes()) {
                        Icon(
                            painterResource(if (showPassword) R.drawable.ic_visibility_off_rounded_fill1 else R.drawable.ic_visibility_rounded_fill1),
                            if (showPassword) stringResource(R.string.online_user_6) else stringResource(R.string.online_user_7),
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                // 不调 performDefaultAction：同旧 KeyboardActions(onDone) 覆盖默认，login 内自己收键盘
                onKeyboardAction = { login() },
            )
            error?.let { Text(it, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Button(
                { login() }, ButtonDefaults.shapes(),
                Modifier.fillMaxWidth().padding(top = 16.dp).height(52.dp),
                enabled = canLogin) { Text(if (busy) stringResource(R.string.online_user_8) else stringResource(R.string.components_logged_in_1)) }
        }
        Text(
            stringResource(R.string.online_user_9),
            Modifier.padding(top = 24.dp, bottom = 8.dp),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        OutlinedTextField(
            state = host, modifier = Modifier.fillMaxWidth(),
            lineLimits = TextFieldLineLimits.SingleLine,
            isError = hostError != null,
            supportingText = { Text(hostError ?: stringResource(R.string.online_user_10)) },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Done,
            ),
            // 不调 performDefaultAction：同旧 KeyboardActions(onDone) 覆盖默认，applyHost 内自己收键盘
            onKeyboardAction = { applyHost() },
        )
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
            // 先设置、再用返回的实际地址回显：state 要等下一次重组才更新，直接读会拿到旧地址
            TextButton({
                hostError = null
                if (online.hostChangeClearsLogin("")) pendingHost = "" else applyHostValue("")
            }, ButtonDefaults.shapes()) { Text(stringResource(R.string.online_user_11)) }
            TextButton({ applyHost() }, ButtonDefaults.shapes()) { Text(stringResource(R.string.online_user_12)) }
        }
    }
    pendingHost?.let { value ->
        AlertDialog(
            onDismissRequest = { pendingHost = null },
            title = { Text(stringResource(R.string.online_user_13)) },
            text = { Text(stringResource(R.string.online_user_14)) },
            confirmButton = {
                TextButton({
                    pendingHost = null
                    applyHostValue(value)
                }, ButtonDefaults.shapes()) { Text(stringResource(R.string.online_user_15)) }
            },
            dismissButton = {
                TextButton({ pendingHost = null }, ButtonDefaults.shapes()) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}


/**
 * EMOE 账号面板（只在 EMOE 分区打开）：样式照 ASMRONE 账号面板。
 * 无自助注册，账号由站长创建；登录后收藏/进度/历史与云端同步。
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun EmoeAccountSheet(online: OnlineViewModel, onDismiss: () -> Unit) {
    val state by online.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    // 用 remember 而非 rememberTextFieldState：后者 saveable，账号弹窗重开会恢复用户名/密码，改变原行为（密码尤其不能恢复）
    val name = remember { TextFieldState("") }
    val password = remember { TextFieldState("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showPassword by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val uriHandler = LocalUriHandler.current
    val canLogin = !busy && name.text.isNotBlank() && password.text.isNotEmpty()

    fun login() {
        if (!canLogin) return
        // 先快照成字符串再进协程：登录途中框内文字变化不影响本次提交
        val userName = name.text.toString()
        val userPassword = password.text.toString()
        keyboard?.hide()
        focus.clearFocus()
        busy = true
        error = null
        scope.launch {
            error = online.emoeLogin(userName, userPassword)
            busy = false
            if (error == null) onDismiss()
        }
    }

    Sheet(
        if (state.emoeAccount == null) stringResource(R.string.online_uri_handler_1, PartitionNames.EMOE) else stringResource(R.string.components_logged_in_2),
        onDismiss,
        skipPartiallyExpanded = true,
        headerActions = {
            IconButton(
                { runCatching { uriHandler.openUri("https://asmr.emoe.top") } },
                IconButtonDefaults.shapes(),
            ) {
                Icon(painterResource(R.drawable.ic_public_rounded_fill0), stringResource(R.string.online_web_url_1, PartitionNames.EMOE))
            }
        },
    ) {
        val user = state.emoeAccount
        if (user != null) {
            Text(stringResource(R.string.online_user_1, user), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 8.dp))
            Text(
                stringResource(R.string.online_user_16),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            OutlinedButton({ online.emoeLogout() }, ButtonDefaults.shapes(), Modifier.fillMaxWidth().height(52.dp)) { Text(stringResource(R.string.online_user_2)) }
        } else {
            Text(
                stringResource(R.string.online_user_17),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            OutlinedTextField(
                state = name,
                modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Username },
                enabled = !busy,
                label = { Text(stringResource(R.string.online_user_4)) },
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Next,
                ),
            )
            Spacer(Modifier.height(8.dp))
            // 官方安全输入框恒单行、默认遮罩 •；用 Hidden 不用 System：System 可能短暂露出末位字符，
            // 旧 PasswordVisualTransformation 恒全遮罩，Hidden 才与原观感一致，眼睛图标切 Visible
            OutlinedSecureTextField(
                state = password,
                modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Password },
                enabled = !busy,
                label = { Text(stringResource(R.string.online_user_5)) },
                textObfuscationMode = if (showPassword) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
                trailingIcon = {
                    IconButton({ showPassword = !showPassword }, IconButtonDefaults.shapes()) {
                        Icon(
                            painterResource(if (showPassword) R.drawable.ic_visibility_off_rounded_fill1 else R.drawable.ic_visibility_rounded_fill1),
                            if (showPassword) stringResource(R.string.online_user_6) else stringResource(R.string.online_user_7),
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                // 不调 performDefaultAction：同旧 KeyboardActions(onDone) 覆盖默认，login 内自己收键盘
                onKeyboardAction = { login() },
            )
            error?.let { Text(it, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Button(
                { login() }, ButtonDefaults.shapes(),
                Modifier.fillMaxWidth().padding(top = 16.dp).height(52.dp),
                enabled = canLogin) { Text(if (busy) stringResource(R.string.online_user_8) else stringResource(R.string.components_logged_in_1)) }
        }
    }
}

/** 收藏、收听标记、加入播放列表；未登录时给出登录入口。 */
@Composable
private fun AccountActions(online: OnlineViewModel, work: OnlineWork) {
    val state by online.uiState.collectAsStateWithLifecycle()
    var account by remember { mutableStateOf(false) }
    var lists by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val marks = state.marksByWork[work.id]
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.account == null) {
            ActionPill(R.drawable.ic_account_circle_rounded_fill1, stringResource(R.string.online_marks_1), false) { account = true }
        } else if (marks == null) {
            // 状态还在加载：先摆出占位，免得这一行突然冒出来
            Box(Modifier.alpha(0.5f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionPill(R.drawable.ic_headphones_rounded_fill0, stringResource(R.string.progress_marked), false) {}
                    ActionPill(R.drawable.ic_flag_rounded_fill0, stringResource(R.string.collapsing_progress_tile_1), false) {}
                    ActionPill(R.drawable.ic_playlist_add_rounded_fill1, stringResource(R.string.online_marks_2), false) {}
                }
            }
        } else {
            val want = marks.progress == "marked"
            ActionPill(
                if (want) R.drawable.ic_headphones_rounded_fill1 else R.drawable.ic_headphones_rounded_fill0,
                stringResource(R.string.progress_marked),
                want,
            ) { online.setProgress(work, if (want) null else "marked") }
            Box {
                ActionPill(
                    if (marks.progress != null) R.drawable.ic_flag_rounded_fill1 else R.drawable.ic_flag_rounded_fill0,
                    // 想听已有独立按钮，进度按钮不再重复显示「想听」
                    if (want) stringResource(R.string.collapsing_progress_tile_1) else PROGRESS.firstOrNull { it.first == marks.progress }?.second?.let { stringResource(it) } ?: stringResource(R.string.collapsing_progress_tile_1),
                    marks.progress != null,
                ) { menu = true }
                AppDropdownMenu(menu, { menu = false }) {
                    PROGRESS.forEach { (key, labelRes) ->
                        AppMenuItem(stringResource(labelRes), { menu = false; online.setProgress(work, key) }, checked = marks.progress == key)
                    }
                    if (marks.progress != null) {
                        AppMenuItem(
                            stringResource(R.string.online_want_1),
                            { menu = false; online.setProgress(work, null) },
                            checked = false,
                        )
                    }
                }
            }
            val inList = marks.lists.any { it.second }
            ActionPill(if (inList) R.drawable.ic_playlist_add_check_rounded_fill1_automirrored else R.drawable.ic_playlist_add_rounded_fill1, stringResource(R.string.online_marks_2), inList) { lists = true }
        }
    }
    if (account) AccountSheet(online, "asmr") { account = false }
    if (lists) ListsSheet(online, work) { lists = false }
}

@Composable
private fun ListsSheet(online: OnlineViewModel, work: OnlineWork, onDismiss: () -> Unit) {
    val state by online.uiState.collectAsStateWithLifecycle()
    // 用 remember 而非 rememberTextFieldState：后者 saveable，弹窗重开会恢复上次新建名，改变原行为
    val name = remember { TextFieldState("") }
    val keyboard = LocalSoftwareKeyboardController.current
    fun create() {
        val text = name.text.toString()
        if (text.isBlank()) return
        keyboard?.hide()
        online.createPlaylist(text, work)
        name.clearText()
    }
    // 含输入框：不要半展开（半展开时键盘会盖住输入框）
    Sheet(stringResource(R.string.online_text_1), onDismiss, skipPartiallyExpanded = true) {
        state.marksByWork[work.id]?.lists.orEmpty().forEach { (list, exist) ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { online.toggleList(work, list) }
                    .heightIn(min = 52.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(exist, { online.toggleList(work, list) })
                Text(list.label.text(), Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.bodyLarge)
                Text("${list.count}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
        OutlinedTextField(
            state = name, modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            lineLimits = TextFieldLineLimits.SingleLine,
            label = { Text(stringResource(R.string.online_text_2)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            // 不调 performDefaultAction：同旧 KeyboardActions(onDone) 覆盖默认，create 内自己收键盘
            onKeyboardAction = { create() },
            trailingIcon = {
                IconButton({ create() }, IconButtonDefaults.shapes(), enabled = name.text.isNotBlank()) {
                    Icon(painterResource(R.drawable.ic_add_rounded_fill1), stringResource(R.string.online_text_3))
                }
            },
        )
    }
}

@Composable
private fun PlaylistList(
    online: OnlineViewModel,
    navigator: Navigator,
    collapse: CollapsingHeaderState,
    onOpen: (Pair<String, String>) -> Unit,
    onListRef: (androidx.compose.foundation.gestures.ScrollableState) -> Unit,
) {
    val state by online.uiState.collectAsStateWithLifecycle()
    var delete by remember { mutableStateOf<OnlinePlaylist?>(null) }
    var edit by remember { mutableStateOf<OnlinePlaylist?>(null) }
    var menuFor by remember { mutableStateOf<OnlinePlaylist?>(null) }
    SideEffect(state.account) { if (state.playlists == null && state.account != null) online.loadPlaylists() }
    // 我标记的、我喜欢的置顶（标记在前），其余保持站内顺序；只在列表变化时重排（审计 23）
    val lists = remember(state.playlists) {
        state.playlists?.sortedBy {
            when (it.name) {
                "__SYS_PLAYLIST_MARKED" -> 0
                "__SYS_PLAYLIST_LIKED" -> 1
                else -> 2
            }
        }
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    SideEffect(listState) { onListRef(listState) }
    // 与本地单列列表页同一套：橡皮筋下拉刷新（先展开折叠头）、短内容补白、
    // 空/错误/加载占满整页也能下拉；下拉 force 绕过 5 分钟缓存真拉一次
    // 底部让位在叶子读：迷你栏动画逐帧不重组整个播放列表页（审计 21）
    BottomInsetPadding(start = 16.dp, end = 16.dp, top = 4.dp, bottomExtra = 16.dp) { listPadding ->
    PullListPage(
        listState, collapse, state.playlistsRefreshing,
        onRefresh = { online.loadPlaylists(force = true) },
        contentPadding = listPadding,
        emptyContent = when {
            lists == null && state.playlistsError != null -> ({
                Hint(state.playlistsError.orEmpty())
                RetryButton { online.loadPlaylists(force = true) }
            })
            lists == null -> ({ Hint(stringResource(R.string.crash_logs_text_1)) })
            lists.isEmpty() -> ({ Hint(stringResource(R.string.online_list_state_1)) })
            else -> null
        },
    ) {
        items(lists.orEmpty(), key = { it.id }, contentType = { "playlist" }) { list ->
            val listLabel = list.label.text()
            Box {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .combinedClickable(
                        onClick = { online.selectPlaylist(list); onOpen(list.id to listLabel) },
                        onLongClick = {
                            if (list.system) {
                                com.nlhaiuy.asplayer.core.AppMessages.show(resources.getString(R.string.online_list_state_2))
                            } else menuFor = list
                        },
                    )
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
                        painterResource(when (list.name) {
                            "__SYS_PLAYLIST_MARKED" -> R.drawable.ic_bookmark_rounded_fill1
                            "__SYS_PLAYLIST_LIKED" -> R.drawable.ic_favorite_rounded_fill1
                            else -> R.drawable.ic_playlist_add_rounded_fill1
                        }),
                        null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(listLabel, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.online_cover_id_1, list.count), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            AppDropdownMenu(menuFor?.id == list.id, { menuFor = null }) {
                AppMenuItem(stringResource(R.string.online_cover_id_2), { menuFor = null; edit = list }, icon = R.drawable.ic_edit_rounded_fill1)
                AppMenuItem(stringResource(R.string.common_delete), { menuFor = null; delete = list }, icon = R.drawable.ic_delete_rounded_fill1)
            }
            }
        }
    }
    }
    delete?.let { list ->
        AlertDialog(
            onDismissRequest = { delete = null },
            title = { Text(stringResource(R.string.online_cover_id_3, list.name)) },
            text = { Text(stringResource(R.string.online_cover_id_4)) },
            confirmButton = { TextButton({ online.deletePlaylist(list); delete = null }, ButtonDefaults.shapes()) { Text(stringResource(R.string.common_delete)) } },
            dismissButton = { TextButton({ delete = null }, ButtonDefaults.shapes()) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    edit?.let { list -> EditPlaylistSheet(online, list) { edit = null } }
}

@Composable
private fun EditPlaylistSheet(online: OnlineViewModel, list: OnlinePlaylist, onDismiss: () -> Unit) {
    // 用 remember 而非 rememberTextFieldState：后者 saveable，弹窗重开会恢复上次未保存的编辑文字，改变原行为
    val name = remember { TextFieldState(list.name) }
    val description = remember { TextFieldState(list.description) }
    val keyboard = LocalSoftwareKeyboardController.current
    fun save() {
        val text = name.text.toString()
        if (text.isBlank()) return
        keyboard?.hide()
        online.editPlaylist(list, text, description.text.toString())
        onDismiss()
    }
    Sheet(stringResource(R.string.online_text_4), onDismiss, skipPartiallyExpanded = true) {
        OutlinedTextField(
            state = name, modifier = Modifier.fillMaxWidth(),
            lineLimits = TextFieldLineLimits.SingleLine,
            label = { Text(stringResource(R.string.online_text_5)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            state = description, modifier = Modifier.fillMaxWidth(),
            // 旧版无 singleLine/maxLines：多行不限高
            lineLimits = TextFieldLineLimits.MultiLine(),
            label = { Text(stringResource(R.string.online_text_6)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            // 不调 performDefaultAction：同旧 KeyboardActions(onDone) 覆盖默认，save 内自己收键盘
            onKeyboardAction = { save() },
        )
        Button(
            { save() }, ButtonDefaults.shapes(),
            Modifier.fillMaxWidth().padding(top = 16.dp).height(52.dp),
            enabled = name.text.isNotBlank(),
        ) { Text(stringResource(R.string.online_text_7)) }
    }
}

/** 新建播放列表：页签行按钮打开的底部弹窗（共用 Sheet 壳），创建后列表自动刷新。 */
@Composable
private fun CreatePlaylistSheet(online: OnlineViewModel, onDismiss: () -> Unit) {
    // 用 remember 而非 rememberTextFieldState：后者 saveable，弹窗重开会恢复上次新建名，改变原行为
    val name = remember { TextFieldState("") }
    val requester = remember { androidx.compose.ui.focus.FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    fun create() {
        val text = name.text.toString()
        if (text.isBlank()) return
        keyboard?.hide()
        online.createPlaylist(text, null)
        onDismiss()
    }
    // 只有一个输入框：打开就聚焦弹键盘；且不要半展开（半展开时键盘会盖住输入框）
    Sheet(stringResource(R.string.online_text_2), onDismiss, skipPartiallyExpanded = true) {
        // 必须放在弹窗内容里：弹窗是独立窗口，内容晚于外层组合，外面请求聚焦时输入框还没挂上
        LaunchedEffect(Unit) { runCatching { requester.requestFocus() } }
        OutlinedTextField(
            state = name, modifier = Modifier.fillMaxWidth().focusRequester(requester),
            lineLimits = TextFieldLineLimits.SingleLine,
            label = { Text(stringResource(R.string.online_text_5)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            // 不调 performDefaultAction：同旧 KeyboardActions(onDone) 覆盖默认，create 内自己收键盘
            onKeyboardAction = { create() },
            trailingIcon = {
                IconButton({ create() }, IconButtonDefaults.shapes(), enabled = name.text.isNotBlank()) {
                    Icon(painterResource(R.drawable.ic_add_rounded_fill1), stringResource(R.string.online_text_8))
                }
            },
        )
    }
}
