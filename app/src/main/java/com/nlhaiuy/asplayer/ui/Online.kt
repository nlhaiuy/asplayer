@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nlhaiuy.asplayer.ui

import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.foundation.lazy.LazyColumn
import com.nlhaiuy.asplayer.core.OnlinePlaylist
import com.nlhaiuy.asplayer.core.PROGRESS
import com.nlhaiuy.asplayer.core.tabIndicatorInterpolation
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
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.runtime.key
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
import androidx.compose.material.icons.rounded.KeyboardArrowUp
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

private val TILES = listOf(
    Triple("discover", "发现", Icons.Outlined.Explore),
    Triple("marks", "进度", Icons.Outlined.Checklist),
    Triple("lists", "列表", Icons.AutoMirrored.Outlined.QueueMusic),
    Triple("history", "历史", Icons.Outlined.History),
)

private val ORDERS = listOf(
    "release" to "最新",
    "popular" to "热门",
    "dl_count" to "销量",
    "rate_average_2dp" to "评分",
)

/** 在线列表目的地：asmr.one 列表或网页站点列表，按目的地参数对齐状态。 */
@Composable
internal fun OnlineHost(online: OnlineViewModel, playback: PlaybackViewModel, navigator: Navigator, key: OnlineKey, onSettings: () -> Unit) {
    LaunchedEffect(key) { online.applyOnlineList(key.source, key.query, key.progress, key.search) }
    OnlineScreen(online, navigator, onSettings)
}

/** asmr.one 作品详情目的地：按 id 加载，数据不匹配才请求。 */
@Composable
internal fun OnlineWorkHost(online: OnlineViewModel, playback: PlaybackViewModel, navigator: Navigator, id: Long) {
    val state by online.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(id) { online.ensureOnlineWork(id) }
    val work = state.onlineWork?.takeIf { it.id == id }
    if (work != null) OnlineWorkScreen(online, playback, navigator, work)
    else Box(Modifier.fillMaxSize())
}

/** 长按芯片的菜单：收藏或取消收藏，以及屏蔽（写进设置里的屏蔽关键词）。 */
private fun OnlineViewModel.pillActions(kind: String, name: String, id: String = ""): List<Pair<String, () -> Unit>> = listOf(
    (if (isFavorite(kind, name, id)) "取消收藏" else "收藏") to { toggleFavorite(kind, name, id) },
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
private fun OnlineScreen(online: OnlineViewModel, navigator: Navigator, onSettings: () -> Unit) {
    val state by online.uiState.collectAsStateWithLifecycle()
    // 输入框内容每次进入页面都以当前关键字为准：从作品页点标签回来时，
    // 如果还原成旧内容，下面的防抖会把刚设置的关键字又清掉，页面就“回到主页”了
    var text by remember { mutableStateOf(state.onlineQuery) }
    val discoverNow = state.onlineSource == "discover"
    val searching = state.onlineSearchOpen
    // 搜索只有站内搜索一种：别的页面点搜索会先跳到发现页，所以离开发现页时搜索框一定是收起的
    LaunchedEffect(state.onlineSource) { if (!discoverNow) online.setSearchOpen(false) }
    // 已经交给列表的关键字。点标签、点声优等从外部改了关键字时，输入框要跟着变，
    // 否则下面的防抖会把外部设置的关键字又改回输入框里的旧内容
    var sent by remember { mutableStateOf(state.onlineQuery) }
    LaunchedEffect(state.onlineQuery) {
        if (state.onlineQuery != sent) {
            sent = state.onlineQuery
            text = state.onlineQuery
        }
    }
    var account by remember { mutableStateOf(false) }
    var filterSheet by remember { mutableStateOf(false) }
    var favSheet by remember { mutableStateOf(false) }
    // 列表内容走 Paging：Room 里的缓存是数据源，缓存没有或过期才向站内请求；历史是本地数据，不分页
    val key = state.onlineKey
    val discover = state.onlineSource == "discover"
    // 发现页排序、进度页分类的 pager 已在 HorizontalPager 里逐页收集，这里不再重复收集同一份：
    // 两处收集会各触发一份追加/刷新请求，并发写缓存正是滑着滑着作品消失的来源之一。
    val marks = state.onlineSource == "marks"
    val paging = if (discover || marks) null else key?.let { k -> remember(k, state.pagerEpoch) { online.onlinePager(k) }.collectAsLazyPagingItems() }
    val count = paging?.itemCount ?: state.onlineWorks.size
    val refresh = paging?.loadState?.refresh
    val busy = refresh is LoadState.Loading || paging?.loadState?.append is LoadState.Loading

    // 输入停顿后再搜，避免每个字都请求
    LaunchedEffect(text) {
        if (state.onlineSource == "discover" && text != state.onlineQuery) {
            delay(450)
            sent = text
            online.onlineFilter(query = text)
        }
    }

    val collapse = rememberCollapsingHeaderState()
    var listRef by remember { mutableStateOf<androidx.compose.foundation.gestures.ScrollableState?>(null) }
    // 官方完整做法：PrimaryTabRow + HorizontalPager 共用同一个 PagerState 作为唯一选中状态。
    // 发现页排序、进度页分类各一份（按来源重建，初始页对齐当前排序/分类），
    // 点标签 animateScrollToPage，滑动时指示器按 currentPageOffsetFraction 实时跟随（见页签行）。
    val pagerTabs: List<Pair<String, String>> = when {
        discover -> ORDERS
        marks -> PROGRESS
        else -> emptyList()
    }
    val pagerState = key(state.onlineSource) {
        rememberPagerState(
            initialPage = when {
                discover -> ORDERS.indexOfFirst { it.first == state.onlineOrder }.coerceAtLeast(0)
                marks -> PROGRESS.indexOfFirst { it.first == state.onlineProgress }.coerceAtLeast(0)
                else -> 0
            },
            pageCount = { pagerTabs.size.coerceAtLeast(1) },
        )
    }
    val pagerScope = androidx.compose.runtime.rememberCoroutineScope()
    // 滑动停在哪页，哪页就是当前排序/分类（列表键、封面、刷新都以它为准）；
    // 进度分类同时写回目的地键，返回时 applyOnlineList 不会把分类重置回旧值。
    LaunchedEffect(pagerState.settledPage) {
        if (pagerTabs.isEmpty()) return@LaunchedEffect
        val tabKey = pagerTabs[pagerState.settledPage.coerceIn(0, pagerTabs.lastIndex)].first
        when {
            discover && tabKey != state.onlineOrder -> online.onlineFilter(order = tabKey)
            marks && tabKey != state.onlineProgress -> {
                online.onlineShow("marks", tabKey)
                navigator.replaceOnline(OnlineKey(source = "marks", progress = tabKey))
            }
        }
    }
    // 外部改了排序/分类（比如恢复状态）时滑过去；滑动进行中不打断手势
    LaunchedEffect(state.onlineOrder, state.onlineProgress) {
        val target = when {
            discover -> ORDERS.indexOfFirst { it.first == state.onlineOrder }
            marks -> PROGRESS.indexOfFirst { it.first == state.onlineProgress }
            else -> -1
        }
        if (target >= 0 && target != pagerState.currentPage && !pagerState.isScrollInProgress) {
            pagerState.animateScrollToPage(target)
        }
    }
    // 只在来源真正切换时展开头部；从作品页返回时 effect 重启不能重置折叠状态
    var lastSource by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(state.onlineSource) {
        if (lastSource != null && lastSource != state.onlineSource) collapse.open()
        lastSource = state.onlineSource
    }
    // 搜索图标：打开/关闭搜索，关闭时直接回到搜索之前的页面，不刷新
    fun toggleSearch() {
        // 打开搜索是叠一个搜索目的地，关闭就是弹栈回到上一列表
        if (!searching) navigator.pushOnlineSearch(state.onlineQuery)
        else navigator.popTop()
    }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().nestedScroll(collapse.connection)) {
        Header(
            "asmr.one",
            sources = online,
            navigator = navigator,
            actions = {
                if (busy && count > 0) LoadingIndicator(Modifier.size(32.dp))
                // 线条镂空的图标按钮组：搜索、设置、账号；按下一个，相邻的让位
                androidx.compose.material3.ButtonGroup(overflowIndicator = {}) {
                    iconItem({ toggleSearch() }) {
                        if (searching) Icon(Icons.Outlined.Close, "关闭搜索") else Icon(Icons.Outlined.Search, "搜索")
                    }
                    iconItem(onSettings) { Icon(Icons.Outlined.Settings, "设置") }
                    accountItem(online, navigator) { account = true }
                }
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
                TILES.map { (source, label, icon) ->
                    // 图标底形全应用互不重复：发现 Clover4Leaf、进度 Square、列表 Diamond、历史 Cookie6Sided
                    val tileShape = when (source) {
                        "discover" -> MaterialShapes.Clover4Leaf
                        "marks" -> MaterialShapes.Square
                        "lists" -> MaterialShapes.Sunny
                        else -> MaterialShapes.Cookie6Sided
                    }
                    Tile(label, icon, tileShape) {
                        when {
                            source != "discover" && source != "history" && state.account == null -> account = true
                            else -> { online.onlineShow(source); navigator.replaceOnline(OnlineKey(source = source)) }
                        }
                    }
                },
                Modifier.collapsingHeader(collapse),
            )
            if (state.onlineSource != "lists") Row(Modifier.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                if (pagerTabs.isNotEmpty()) {
                    // 官方 PrimaryTabRow：选中状态只读 PagerState，点标签 animateScrollToPage；
                    // 指示器按 currentPage + currentPageOffsetFraction 在相邻标签间插值，
                    // 滑动时实时跟随手指，而不是等翻页完成才跳过去。
                    PrimaryTabRow(
                        selectedTabIndex = pagerState.currentPage.coerceIn(0, pagerTabs.lastIndex),
                        modifier = Modifier.weight(1f),
                        containerColor = Color.Transparent,
                        divider = {},
                        indicator = {
                            // 选中态椭圆底（pill）：指示器是全高圆角底，随滑动进度在相邻标签间插值，
                            // 发现页排序与进度页分类共用这一行，样式一致。
                            // 索引以实际布局出的 positions 数为准并 clamp：
                            // 滑到末尾或标签数切换瞬间 currentPage+offset 会越界（v2.0.266 崩溃）
                            Box(
                                Modifier
                                    .tabIndicatorLayout { measurable, constraints, positions ->
                                        if (positions.isEmpty()) {
                                            layout(constraints.maxWidth, constraints.maxHeight) {}
                                        } else {
                                            val interp = tabIndicatorInterpolation(
                                                pagerState.currentPage,
                                                pagerState.currentPageOffsetFraction,
                                                positions.size,
                                            )
                                            val leftPx = androidx.compose.ui.util.lerp(
                                                positions[interp.from].left.roundToPx(),
                                                positions[interp.to].left.roundToPx(),
                                                interp.fraction,
                                            )
                                            val widthPx = androidx.compose.ui.util.lerp(
                                                positions[interp.from].width.roundToPx(),
                                                positions[interp.to].width.roundToPx(),
                                                interp.fraction,
                                            )
                                            val hInsetPx = 4.dp.roundToPx()
                                            val vInsetPx = 6.dp.roundToPx()
                                            val pillWidth = (widthPx - hInsetPx * 2).coerceAtLeast(0)
                                            val pillHeight = (constraints.maxHeight - vInsetPx * 2).coerceAtLeast(0)
                                            val placeable = measurable.measure(
                                                constraints.copy(
                                                    minWidth = pillWidth, maxWidth = pillWidth,
                                                    minHeight = pillHeight, maxHeight = pillHeight,
                                                ),
                                            )
                                            layout(constraints.maxWidth, constraints.maxHeight) {
                                                placeable.placeRelative(leftPx + hInsetPx, vInsetPx)
                                            }
                                        }
                                    }
                                    .background(
                                        MaterialTheme.colorScheme.secondaryContainer,
                                        RoundedCornerShape(50),
                                    ),
                            )
                        },
                    ) {
                        pagerTabs.forEachIndexed { index, (tabKey, label) ->
                            Tab(
                                selected = pagerState.currentPage == index,
                                onClick = { pagerScope.launch { pagerState.animateScrollToPage(index) } },
                                text = {
                                    Text(
                                        if (marks) state.progressCounts[tabKey]?.let { "$label $it" } ?: label else label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                        }
                    }
                } else {
                    LazyRow(
                        Modifier.weight(1f),
                        contentPadding = PaddingValues(start = 12.dp, end = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        when (state.onlineSource) {
                            "playlist" -> {
                                item { SonaTab("‹ 全部列表", false) { online.onlineShow("lists"); navigator.replaceOnline(OnlineKey(source = "lists")) } }
                                item { SonaTab(state.onlinePlaylist?.label.orEmpty(), true) {} }
                            }
                            "history" -> item { SonaTab("清空历史", false) { online.clearOnlineHistory() } }
                            else -> Unit
                        }
                    }
                }
                if (discover) {
                    // 只看有字幕、筛选：固定在最右
                    val on = state.onlineSubtitleOnly
                    val toggle = { online.onlineFilter(subtitleOnly = !on) }
                    if (on) FilledTonalIconButton(toggle, IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Subtitles, "只看有字幕（已开启）") }
                    else IconButton(toggle, IconButtonDefaults.shapes()) { Icon(Icons.Outlined.Subtitles, "只看有字幕") }
                    val n = state.onlineFilters.count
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
            }
        }

        // 内容区也能拖：没有作品、列表不够长时，下拉一样能把收起的快捷卡片拉出来
        Box(Modifier.weight(1f).fillMaxWidth().collapsingHeaderDrag(collapse) { listRef }) {
        if (pagerTabs.isNotEmpty()) {
            // 每页独立的分页数据与网格滚动状态（按排序/分类的 onlineKey）；下拉刷新、折叠头部
            // 都是纵向手势，与 Pager 的横向滑动不冲突。相邻页预加载一页，滑过去直接显示。
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1,
                key = { page -> pagerTabs[page.coerceIn(0, pagerTabs.lastIndex)].first },
            ) { page ->
                val tabKey = pagerTabs[page.coerceIn(0, pagerTabs.lastIndex)].first
                val pageKey = if (discover) online.onlineKeyForOrder(tabKey) else "marks|$tabKey"
                val pagePaging = remember(pageKey, state.pagerEpoch) {
                    if (discover) online.onlinePagerForOrder(tabKey) else online.onlinePagerForProgress(tabKey)
                }.collectAsLazyPagingItems()
                Box(Modifier.fillMaxSize()) {
                    WorkGrid(online, navigator, pageKey, pagePaging, collapse, active = page == pagerState.currentPage) { listRef = it }
                    val pageRefresh = pagePaging.loadState.refresh
                    when {
                        pagePaging.itemCount == 0 && pageRefresh is LoadState.Error -> Column(
                            Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Hint(pageRefresh.error.message ?: "加载失败")
                            Button({ pagePaging.retry() }, ButtonDefaults.shapes()) { Text("重试") }
                        }
                        pagePaging.itemCount == 0 && pageRefresh is LoadState.Loading -> Unit
                        pagePaging.itemCount == 0 -> Box(Modifier.align(Alignment.Center)) {
                            Hint(if (marks) "这个状态下还没有作品" else "没有找到作品")
                        }
                        else -> Unit
                    }
                }
            }
        } else when {
            state.onlineSource == "lists" -> PlaylistList(online, navigator)
            count == 0 && refresh is LoadState.Error -> Column(
                Modifier.fillMaxWidth().padding(top = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Hint(refresh.error.message ?: "加载失败")
                Button({ paging?.retry() }, ButtonDefaults.shapes()) { Text("重试") }
            }
            count == 0 && busy -> Unit
            count == 0 -> Hint(
                when (state.onlineSource) {
                    "favorites" -> "还没有标记，在作品页点“标记”就会出现在这里"
                    "marks" -> "这个状态下还没有作品"
                    "playlist" -> "这个列表还是空的"
                    "history" -> "还没有看过的作品，打开过的作品会记在这里"
                    else -> "没有找到作品"
                },
            )
            else -> WorkGrid(online, navigator, key, paging, collapse) { listRef = it }
        }
        }
    }
    }
    if (account) AccountSheet(online) { account = false }
    if (filterSheet) FilterSheet(online) { filterSheet = false }
    if (favSheet) FavoritesSheet(online, navigator) { favSheet = false }
}

/** 我的标签收藏：按社团、声优、标签分类，点一下按它搜索，长按取消收藏或屏蔽。 */
@Composable
private fun FavoritesSheet(online: OnlineViewModel, navigator: Navigator, onDismiss: () -> Unit) {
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
                    Pill(name, kindContainer("series"), actions = listOf("取消收藏" to { online.toggleSeriesFavorite(id, name) })) {
                        onDismiss()
                        navigator.pushOnlineSearch(online.onlineSearchQuery(name))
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
                        navigator.pushOnlineSearch(online.onlineSearchQuery(SearchSyntax.token(kind, fav.name)))
                    }
                }
            }
        }
    }
}

/** 筛选：改一项就立即生效，列表在后面刷新；字幕、评分、销量、时长、分级都用站内搜索语法实现，可与关键字叠加。 */
@Composable
private fun FilterSheet(online: OnlineViewModel, onDismiss: () -> Unit) {
    val state by online.uiState.collectAsStateWithLifecycle()
    val f = state.onlineFilters
    Sheet("筛选", onDismiss) {
        FilterGroup(
            "评分",
            OnlineFilters.RATES.map { it to (it?.let { r -> "≥$r" } ?: "不限") },
            f.rate,
            custom = CustomInput("评分 0-5", decimal = true, parse = { it.toDoubleOrNull()?.takeIf { v -> v in 0.0..5.0 } }, show = { "≥$it" }),
        ) { online.onlineFilter(filters = f.copy(rate = it)) }
        FilterGroup(
            "销量",
            OnlineFilters.SELLS.map { it to (it?.let { n -> "≥$n" } ?: "不限") },
            f.sell,
            custom = CustomInput("销量", parse = { it.toIntOrNull()?.takeIf { v -> v > 0 } }, show = { "≥$it" }),
        ) { online.onlineFilter(filters = f.copy(sell = it)) }
        FilterGroup(
            "时长",
            OnlineFilters.DURATIONS.map { it to (it?.let { m -> durationLabel(m) } ?: "不限") },
            f.durationMin,
            custom = CustomInput("时长（分钟）", parse = { it.toIntOrNull()?.takeIf { v -> v > 0 } }, show = { durationLabel(it) }),
        ) { online.onlineFilter(filters = f.copy(durationMin = it)) }
        FilterGroup("分级", OnlineFilters.AGES, f.age) { online.onlineFilter(filters = f.copy(age = it)) }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            androidx.compose.material3.OutlinedButton(
                { online.onlineFilter(filters = OnlineFilters()) }, ButtonDefaults.shapes(),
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
    // 数据还没回来时不组合空网格，避免滚动索引被钳到顶部（上层已有加载提示）
    if (paging != null && paging.itemCount == 0 && paging.loadState.refresh is LoadState.Loading) {
        return
    }
    // Pager 里相邻页也会被预先组合：只有当前页把滚动状态报给折叠头部
    LaunchedEffect(active, grid) { if (active) onList(grid) }
    androidx.compose.runtime.DisposableEffect(grid) {
        onDispose { if (active) onList(null) }
    }
    // 历史是本地数据，直接用列表；其余走分页，滚到哪、加载到哪
    val local: List<OnlineWork>? = if (paging == null) state.onlineWorks else null
    val total by remember(key) { online.onlineTotalFlow(key ?: "") }.collectAsState(null)

    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val showTop by remember { derivedStateOf { collapse.fraction > 0.5f } }
    PullToRefreshBox(
        isRefreshing = paging?.loadState?.refresh is LoadState.Loading,
        onRefresh = { paging?.refresh() },
        modifier = Modifier.fillMaxSize(),
    ) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(156.dp),
        state = grid,
        // 下拉先展开快捷行，完全展开后再下拉才触发刷新（见 CollapsingHeaderState.expandFirstConnection）
        modifier = Modifier.nestedScroll(
            remember(collapse, grid) {
                collapse.expandFirstConnection {
                    grid.firstVisibleItemIndex == 0 && grid.firstVisibleItemScrollOffset == 0
                }
            },
        ),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = LocalBottomInset.current + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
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
                    load?.append is LoadState.Error -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text((load.append as LoadState.Error).error.message ?: "加载失败", color = MaterialTheme.colorScheme.error)
                        TextButton({ paging.retry() }, ButtonDefaults.shapes()) { Text("重试") }
                    }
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
    // 头部收起时，右下角出现一个不显眼的回到顶部按钮（在播放栏上方）
    androidx.compose.animation.AnimatedVisibility(
        showTop,
        Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = (LocalBottomInset.current - 4.dp).coerceAtLeast(0.dp)),
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.scaleIn(),
        exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.scaleOut(),
    ) {
        IconButton(
            {
                scope.launch {
                    collapse.open()
                    grid.animateScrollToItem(0)
                }
            },
            Modifier.size(40.dp),
        ) { Icon(Icons.Rounded.KeyboardArrowUp, "回到顶部", Modifier.size(26.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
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
    val groups = state.onlineGroups
    val current = playbackState.playerState.track?.uri

    // 返回时回到离开时的滚动位置
    val listState = remember(work.id) { androidx.compose.foundation.lazy.LazyListState(online.onlineWorkScroll.first, online.onlineWorkScroll.second) }
    LaunchedEffect(listState) {
        androidx.compose.runtime.snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { online.onlineWorkScroll = it }
    }

    Page(
        work.code,
        onBack = { navigator.popTop(); online.closeOnlineWork() },
        listState = listState,
        actions = {
            Box {
                IconButton({ menu = true }, IconButtonDefaults.shapes()) { Icon(Icons.Rounded.MoreVert, "作品选项") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(
                        { Text("在 asmr.one 打开") },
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
            DetailCover(online.cover(work.id), Modifier.fillMaxWidth().padding(top = 4.dp))
        }
        item {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(work.title, Modifier.weight(1f).padding(top = 2.dp).copyable(work.title), style = MaterialTheme.typography.titleMedium)
                    IconButton({ runCatching { uriHandler.openUri(ASMR_SITE + work.code) } }, IconButtonDefaults.shapes(), Modifier.size(32.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, "在 asmr.one 打开", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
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
                Button(
                    { groups?.firstOrNull()?.let { online.playOnline(it, 0) } }, ButtonDefaults.shapes(),
                    Modifier.fillMaxWidth().height(44.dp),
                    enabled = !groups.isNullOrEmpty()) {
                    Icon(Icons.Rounded.PlayArrow, null)
                    Text("播放")
                }
                AccountActions(online, work)
                // 系列来自 DLsite 的作品资料（后台加载），没有系列的作品不显示
                val series = state.onlineInfo?.series
                if (work.circle != null || work.voices.isNotEmpty() || series != null) {
                    DetailSection("社团 | 声优") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            work.circle?.let { c -> Pill(c, kindContainer("circle"), icon = kindIcon("circle"), actions = online.pillActions("circle", c, work.circleId.orEmpty())) { navigator.pushOnlineSearch(online.onlineSearchQuery("\$circle:$c\$")) } }
                            work.voices.forEach { v ->
                                Pill(v, kindContainer("va"), icon = kindIcon("va"), actions = online.pillActions("va", v, work.voiceIds[v].orEmpty())) { navigator.pushOnlineSearch(online.onlineSearchQuery("\$va:$v\$")) }
                            }
                            state.onlineInfo?.let { i ->
                                i.series?.takeIf { state.seriesWorks[i.seriesId]?.let { w -> w.size < 2 } == true }?.let { s ->
                                    Pill("系列 $s", kindContainer("series"), icon = kindIcon("series"), actions = seriesActions(online, state, i) { runCatching { uriHandler.openUri(it) } }) { navigator.pushOnlineSearch(online.onlineSearchQuery(s)) }
                                }
                            }
                        }
                    }
                }
                state.onlineInfo?.let { i ->
                    SeriesSection(online, i, navigator, onSearch = { navigator.pushOnlineSearch(online.onlineSearchQuery(it)) }) { other -> openSeries(online, navigator, other) }
                }
                if (work.editions.isNotEmpty()) {
                    DetailSection("其他语言") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            work.editions.forEach { (label, id) -> Pill(label) { navigator.openOnlineWork(id) } }
                        }
                    }
                }
                if (work.tags.isNotEmpty()) {
                    DetailSection("标签") {
                        TagFlow(work.tags, work.lowTags, { online.pillActions("tag", work.tagKeys[it] ?: it, work.tagIds[work.tagKeys[it] ?: it].orEmpty()) }) {
                            navigator.pushOnlineSearch(online.onlineSearchQuery("\$tag:${work.tagKeys[it] ?: it}\$"))
                        }
                    }
                }
                // 插画：作者名在上，作品文件里的插画缩略图在下；站内没有作者数据，点作者改去 DLsite 按创作者搜索
                val illustrators = state.onlineInfo?.illust.orEmpty()
                val images = state.onlineImages
                if (illustrators.isNotEmpty() || images.isNotEmpty()) {
                    var viewer by remember(work.id) { mutableStateOf<Int?>(null) }
                    IllustSection(
                        if (images.isEmpty()) "插画" else "插画 · ${images.size}",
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
            state.onlineWorkError != null -> item {
                Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Hint(state.onlineWorkError.orEmpty())
                    Button({ online.openOnlineWork(work) }, ButtonDefaults.shapes()) { Text("重试") }
                }
            }
            groups == null -> Unit
            groups.isEmpty() -> item { Hint("这部作品没有可播放的音频") }
            else -> groups.forEach { group ->
                val closed = collapsed[group.path] != false
                item(key = "h:${group.path}") {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(16.dp))
                            .clickable { collapsed[group.path] = !closed }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            (group.path.ifEmpty { if (group.video) "视频" else "音频" }.replace("/", " / ") + " · ${group.tracks.size}"),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(if (closed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess, null)
                    }
                }
                if (!closed) {
                    items(group.tracks.size, key = { "t:${group.tracks[it].uri}" }) { index ->
                        val track = group.tracks[index]
                        val playing = track.uri == current
                        val finished = !playing && track.uri in state.finishedTracks
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                .background(if (playing) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                                .clickable { online.playOnline(group, index) }
                                .heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // 已听标记占左侧图标位（打勾替代音符），右侧只留字幕图标，不挤在一起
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
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(
                                    track.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (finished) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val line = listOfNotNull(
                                    track.fileName.substringAfterLast('.', "").uppercase().takeIf { it.isNotEmpty() },
                                    track.durationMs.takeIf { it > 0 }?.let(TextRules::time),
                                    "%.1f MB".format(track.size / 1_048_576.0).takeIf { track.size > 0 },
                                ).joinToString(" · ")
                                if (line.isNotEmpty()) {
                                    Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (track.subtitleUri != null) {
                                Icon(
                                    Icons.Rounded.Subtitles, "有字幕",
                                    Modifier.padding(start = 8.dp).size(20.dp),
                                    tint = MaterialTheme.colorScheme.tertiary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AccountSheet(online: OnlineViewModel, onDismiss: () -> Unit) {
    val state by online.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var host by remember { mutableStateOf(state.onlineHost) }

    Sheet(if (state.account == null) "登录 asmr.one" else "账号", onDismiss) {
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
            label = { Text(text) },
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
    val marks = state.workMarks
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
    if (account) AccountSheet(online) { account = false }
    if (lists) ListsSheet(online, work) { lists = false }
}

@Composable
private fun ListsSheet(online: OnlineViewModel, work: OnlineWork, onDismiss: () -> Unit) {
    val state by online.uiState.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    Sheet("加入播放列表", onDismiss) {
        state.workMarks?.lists.orEmpty().forEach { (list, exist) ->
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
private fun PlaylistList(online: OnlineViewModel, navigator: Navigator) {
    val state by online.uiState.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    var delete by remember { mutableStateOf<OnlinePlaylist?>(null) }
    LaunchedEffect(state.account) { if (state.playlists == null && state.account != null) online.loadPlaylists() }
    val lists = state.playlists
    when {
        lists == null && state.playlistsError != null -> Column(
            Modifier.fillMaxWidth().padding(top = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Hint(state.playlistsError.orEmpty())
            Button(online::loadPlaylists, ButtonDefaults.shapes()) { Text("重试") }
        }
        lists == null -> Unit
        else -> LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = LocalBottomInset.current + 16.dp),
        ) {
            items(lists, key = { it.id }) { list ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                        .clickable { online.onlineShow("playlist", playlist = list); navigator.replaceOnline(OnlineKey(source = "playlist")) }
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
            item {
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
