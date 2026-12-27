@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nlhaiuy.asplayer.ui

import androidx.compose.ui.res.painterResource
import com.nlhaiuy.asplayer.R
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.PlaybackViewModel
import com.nlhaiuy.asplayer.core.CoverResolutions
import com.nlhaiuy.asplayer.core.CoverMetrics
import com.nlhaiuy.asplayer.core.PROGRESS
import com.nlhaiuy.asplayer.core.PartitionNames
import com.nlhaiuy.asplayer.core.WorkCode
import com.nlhaiuy.asplayer.core.Track
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nlhaiuy.asplayer.OnlineViewModel
import com.nlhaiuy.asplayer.core.CatalogItem
import com.nlhaiuy.asplayer.core.Emoe
import com.nlhaiuy.asplayer.core.JpChapter
import com.nlhaiuy.asplayer.core.OnlineKinds
import com.nlhaiuy.asplayer.core.SearchSyntax
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.core.SiteQuery
import com.nlhaiuy.asplayer.core.SiteTerm
import com.nlhaiuy.asplayer.data.SiteBrowse
import com.nlhaiuy.asplayer.data.SiteListState
import com.nlhaiuy.asplayer.data.SiteTabPage
import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.data.JapaneseClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource

private const val LOCAL_SEARCH_ID = -1L

/** 声优串分隔（逗号/顿号）：正则提顶层，不逐次重组编译。 */
private val VoiceSplitRegex = Regex("""\s*[,，、]\s*""")

/** 云端同步失败弹一次提示（EMOE 登录后收藏/进度推送或合并失败时）。 */
@Composable
private fun SyncErrorToast(browse: SiteBrowse) {
    val error = browse.syncError
    SideEffect(error) {
        if (error != null) {
            com.nlhaiuy.asplayer.core.AppMessages.show(error)
            browse.clearSyncError()
        }
    }
}

/** 在线页里按网页抓取的站点（JPASMR、ASMR18…）：分区根，快捷小分区页内切换。 */
@Composable
internal fun SiteHost(online: OnlineViewModel, browse: SiteBrowse, navigator: Navigator, onSettings: () -> Unit) {
    var verifying by remember { mutableStateOf(false) }
    // 根部搜索照 Sona 原地展开：页内状态，搜索列表与根列表同页切换，不压栈
    var localSearch by remember { mutableStateOf(false) }
    val searchList = remember { browse.searchList(LOCAL_SEARCH_ID, SiteQuery.Home) }
    Nav3Back(enabled = localSearch) { localSearch = false }
    SyncErrorToast(browse)
    SiteList(
        online, browse,
        if (localSearch) searchList else browse.rootList,
        searching = localSearch, initialText = "", navigator, onSettings,
        onToggleSearch = { localSearch = !localSearch },
    ) { verifying = true }
    val url = browse.challenge
    if (verifying && url != null) {
        ChallengeDialog(url, online.japaneseUserAgent(), onPassed = { verifying = false; browse.retryAfterChallenge() }, onClose = { verifying = false })
    }
}

/** 网页站点搜索下钻目的地：自带列表状态，返回弹回上一层（分区根或详情页）。 */
@Composable
internal fun SiteSearchHost(online: OnlineViewModel, browse: SiteBrowse, key: SiteSearchKey, navigator: Navigator, onSettings: () -> Unit) {
    var verifying by remember { mutableStateOf(false) }
    // EMOE 不再有独立标签页：旧分类目的地恢复时也转成搜索框芯片（带 id），页签/筛选都在
    val emoeChip = if (browse.site.key == "emoe") {
        key.termPath?.let { Emoe.termToken(it, key.termLabel.orEmpty()) }
    } else null
    val initialText = emoeChip ?: key.text
    val query = if (emoeChip != null) SiteQuery.Search(emoeChip)
        else key.termPath?.let { SiteQuery.Term(it, key.termLabel.orEmpty()) }
            ?: if (key.text.isBlank()) SiteQuery.Home else SiteQuery.Search(key.text)
    val list = remember(key.id) { browse.searchList(key.id, query) }
    SiteList(online, browse, list, searching = true, initialText = initialText, navigator, onSettings) { verifying = true }
    val url = list.challenge
    if (verifying && url != null) {
        ChallengeDialog(url, online.japaneseUserAgent(), onPassed = { verifying = false; list.retryChallenge() }, onClose = { verifying = false })
    }
}

/** 网页站点作品详情目的地：按 postKey 加载，数据不匹配才打开。 */
@Composable
internal fun SiteWorkHost(online: OnlineViewModel, playback: PlaybackViewModel, navigator: Navigator, site: String, postKey: String) {
    val browse = online.browse(site) ?: return
    var verifying by remember { mutableStateOf(false) }
    SideEffect(site, postKey) {
        if (postKey !in browse.details) {
            val post = (browse.allItems() + browse.favorites + browse.history).firstOrNull { it.key == postKey }
            if (post != null) browse.open(post)
        }
    }
    SyncErrorToast(browse)
    val detailState = browse.details[postKey]
    if (detailState != null) SiteWork(online, playback, browse, detailState, navigator) { verifying = true }
    val url = browse.challenge
    if (verifying && url != null) {
        ChallengeDialog(url, online.japaneseUserAgent(), onPassed = { verifying = false; browse.retryAfterChallenge() }, onClose = { verifying = false })
    }
}

@Composable
private fun SiteList(
    online: OnlineViewModel,
    browse: SiteBrowse,
    list: SiteListState,
    searching: Boolean,
    initialText: String,
    navigator: Navigator,
    onSettings: () -> Unit,
    onToggleSearch: (() -> Unit)? = null,
    onVerify: () -> Unit,
) {
    var text by remember { mutableStateOf(initialText) }
    // 只在用户真的输入后才去搜，打开搜索页本身不改变列表（初始词已在目的地键里）
    var typed by remember { mutableStateOf(false) }
    var filterSheet by remember { mutableStateOf(false) }
    var favSheet by remember { mutableStateOf(false) }
    val isEmoe = browse.site.key == "emoe"
    // EMOE 搜索候选目录（标签/声优/社团带计数）：进搜索时取一次，客户端进程内缓存
    var catalog by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }
    LaunchedEffect(isEmoe, searching) {
        if (isEmoe && searching && catalog.isEmpty()) {
            catalog = runCatching { browse.site.catalog() }.getOrDefault(emptyList())
        }
    }
    // EMOE 手打回车：普通词变关键词/番号芯片，与标签等条件芯片共存、可单独删
    fun submitEmoe() {
        if (!isEmoe) return
        val plain = SearchSyntax.plainText(text).trim()
        if (plain.isEmpty()) return
        var next = SearchSyntax.compose(SearchSyntax.typedTokens(text), "")
        plain.split(Regex("\\s+")).filter { it.isNotBlank() }.forEach { word ->
            next = SearchSyntax.append(next, if (Emoe.isCode(word)) "code" else "kw", word)
        }
        text = next
        typed = true
    }
    val onlineState by online.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(text) {
        if (!searching || !typed) return@LaunchedEffect
        // 清空（点叉/删光）立即回未搜索态，不等防抖
        if (text.isNotEmpty()) delay(450)
        val query = if (text.isBlank()) SiteQuery.Home else SiteQuery.Search(text.trim())
        if (query != list.query) list.show(query = query)
    }

    val collapse = rememberCollapsingHeaderState()
    val scrollTop = rememberScrollTop(collapse) { list.grid }
    // 站点页签官方 PrimaryTabRow + HorizontalPager 真分页：每页独立数据/滚动/加载状态，
    // 相邻页预组合时各自按需加载，滑动中能看到相邻页内容；滑到哪页记哪页为选中。
    val siteTabsAll = browse.site.tabs
    val pagerState = rememberSyncedPagerState(
        initialPage = siteTabsAll.indexOf(list.tab),
        pageCount = siteTabsAll.size,
        selectedIndex = siteTabsAll.indexOf(list.tab),
        enabled = (searching || browse.shelf == "home") && list.query !is SiteQuery.Term,
    ) { siteTabsAll.getOrNull(it)?.let { target -> list.selectTab(target) } }
    PartitionPage(
        partitionKey = browse.site.key,
        online = online,
        navigator = navigator,
        onSettings = onSettings,
        collapse = collapse,
        list = { list.grid },
        searching = searching,
        // 根部打开搜索是叠搜索下钻目的地，搜索页关闭就是弹栈回上一层
        onSearch = { onToggleSearch?.invoke() ?: navigator.popTop() },
        searchField = {
            SearchField(
                text, focus = text.isEmpty(), hint = stringResource(browse.site.searchHintRes),
                onClose = {
                    // 根部原地关搜索；下钻目的地先回未搜索态再弹栈，防旧查询残留
                    if (onToggleSearch != null) onToggleSearch.invoke()
                    else {
                        if (list.query != SiteQuery.Home) list.show(query = SiteQuery.Home)
                        navigator.popTop()
                    }
                },
                trailing = {
                    IconButton({ favSheet = true }) { Icon(painterResource(R.drawable.ic_bookmark_rounded_fill0), stringResource(R.string.library_list_padding_1)) }
                },
                onSubmit = if (isEmoe) ({ submitEmoe() }) else null,
            ) {
                text = it
                typed = true
            }
        },
        searchArea = {
            if (searching) AllSitesSearchAssist(text, navigator)
            if (isEmoe && searching) {
                // EMOE 联想：按正在输的最后一个词匹配候选目录（标签/声优/社团带计数），
                // 点中把那个词换成带 id 的条件芯片，留着已有芯片和前面的词
                val plain = SearchSyntax.plainText(text)
                val last = if (plain.endsWith(" ")) "" else plain.substringAfterLast(' ')
                // 联想全目录扫描只在目录/输入变化时跑，搜索区其他状态变化不重扫
                val suggestions = remember(catalog, last) {
                    if (last.isBlank() || catalog.isEmpty()) emptyList() else OnlineKinds.suggest(catalog, last, 4)
                }
                if (suggestions.isNotEmpty()) {
                    // 联想至多 12 项：Row + horizontalScroll 代替 LazyRow（审计 22）
                    Row(
                        Modifier.horizontalScroll(rememberScrollState())
                            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        suggestions.forEach { item ->
                            key(item.kind + ":" + item.id) {
                                Pill(
                                    "${kindLabel(item.kind)} · ${item.name} ${item.count}",
                                    kindContainer(item.kind),
                                    actions = online.pillActions(item.kind, item.name, item.id),
                                ) {
                                    val prefix = plain.dropLast(last.length).trim()
                                    text = SearchSyntax.compose(
                                        SearchSyntax.typedTokens(text) + SearchSyntax.token(item.kind, item.name, item.id),
                                        prefix,
                                    ) + " "
                                    typed = true
                                }
                            }
                        }
                    }
                }
            } else if (searching && text.isNotBlank()) {
            // 联想：本站没有目录接口，用标签收藏的名字匹配输入（与 ASMRONE 联想同位置）
                val suggestions = onlineState.favorites
                    .filter { it.name.isNotBlank() && it.name.contains(text.trim(), ignoreCase = true) }
                    .distinctBy { it.kind + it.name }.take(8)
                if (suggestions.isNotEmpty()) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState())
                            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        suggestions.forEach { fav ->
                            key(fav.kind + ":" + fav.name) {
                                Pill(fav.name, kindContainer(fav.kind), actions = online.pillActions(fav.kind, fav.name, fav.id)) {
                                    text = fav.name
                                    typed = true
                                }
                            }
                        }
                    }
                }
            }
        },
        tiles = listOfNotNull(
            // 搜索展开时点卡片先退出搜索再切小分区，避免画面与状态错位
            PartitionTile({ discoverTile(com.nlhaiuy.asplayer.core.UiText.Res(R.string.library_suggestions_1), it) }) {
                if (searching) onToggleSearch?.invoke()
                browse.show(SiteQuery.Home)
            },
            // 进度卡只 EMOE 保留，JPASMR/ASMR18/JASMR 不用进度快捷卡
            if (browse.site.key == "emoe") PartitionTile({ progressTile(it) }) {
                if (searching) onToggleSearch?.invoke()
                browse.showShelf("marked")
            } else null,
            // EMOE 不要收藏，进度够用：不放收藏磁贴，其他分区不动
            if (browse.site.key != "emoe") PartitionTile({ favoritesTile(it) }) {
                if (searching) onToggleSearch?.invoke()
                browse.showShelf("favorites")
            } else null,
            PartitionTile({ historyTile(it) }) {
                if (searching) onToggleSearch?.invoke()
                browse.showShelf("history")
            },
        ),
        tabs = {
            // 进度五档计数一次分组派生：任一标记变化只重数一遍、计数表不变不失效，
            // 不再五档各全表扫描并逐元素登记读观察。只在进度页签项里读，不订阅整个页签条。
            val progressCounts by remember(browse) {
                computedStateOf { browse.marked.groupingBy { it.progress }.eachCount() }
            }
            val q = list.query
            if ((searching || browse.shelf == "home") && q !is SiteQuery.Term) {
                SonaTabsRow(siteTabsAll.map { stringResource(it.labelRes) }, pagerState, onReselect = scrollTop, trailing = {
                    if (browse.site.key == "jasmr") {
                        TranslateToggle(browse)
                    }
                    // 只看有字幕、筛选照 ASMRONE：字幕在前、筛选固定最右
                    if (browse.site.subtitleToggle) {
                        val on = list.subtitleOnly
                        val toggle = { browse.toggleSubtitle(list) }
                        if (on) FilledTonalIconButton(toggle, IconButtonDefaults.shapes()) {
                            Icon(painterResource(R.drawable.ic_subtitles_rounded_fill1), stringResource(R.string.online_toggle_1))
                        } else IconButton(toggle, IconButtonDefaults.shapes()) {
                            Icon(painterResource(R.drawable.ic_subtitles_rounded_fill0), stringResource(R.string.online_toggle_2))
                        }
                    }
                    // 筛选按 ASMRONE 做：页签行最右图标按钮（选中非全部带角标），点开筛选 Sheet
                    if (browse.site.filters.isNotEmpty()) {
                        val current = list.filter ?: browse.site.filters.first()
                        val ageCurrent = list.ageFilter ?: browse.site.ageFilters.firstOrNull()
                        val activeCount = (if (current.key != browse.site.filters.first().key) 1 else 0) +
                            (if (ageCurrent != null && ageCurrent.key != browse.site.ageFilters.first().key) 1 else 0)
                        val active = activeCount > 0
                        IconButton({ filterSheet = true }, IconButtonDefaults.shapes(), Modifier.padding(end = 4.dp)) {
                            BadgedBox(badge = { if (active) Badge { Text(activeCount.toString()) } }) {
                                Icon(
                                    painterResource(R.drawable.ic_filter_list_rounded_fill0),
                                    stringResource(R.string.online_n_1),
                                    tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                })
            } else if (browse.shelf == "history") {
                ScrollTopArrowStrip(collapse, scrollTop) {
                    SonaTab(stringResource(R.string.common_clear_history), false) { browse.clearHistory() }
                }
            } else if (browse.shelf == "favorites" && !searching) {
                ScrollTopArrowStrip(collapse, scrollTop)
            } else if (siteStripShown(browse.shelf, q is SiteQuery.Term)) SonaTabStrip {
                when {
                    browse.shelf == "marked" && !searching -> {
                        // 进度分档与 ASMRONE 进度页签统一：全部 + 五档带计数
                        SonaTab(stringResource(R.string.site_screen_active_1, browse.marked.size), browse.markedFilter == null) {
                            if (browse.markedFilter == null) scrollTop() else browse.selectMarkedFilter(null)
                        }
                        PROGRESS.forEach { (key, labelRes) ->
                            key("marked-$key") {
                                val count = progressCounts[key] ?: 0
                                SonaTab("${stringResource(labelRes)} $count", browse.markedFilter == key) {
                                    if (browse.markedFilter == key) scrollTop() else browse.selectMarkedFilter(key)
                                }
                            }
                        }
                    }
                    q is SiteQuery.Term -> {
                        // 分类搜索是下钻目的地：返回弹栈回详情/根部，这里只显示分类名
                        SonaTab(q.label, true) { scrollTop() }
                    }
                    else -> Unit
                }
            }
        },
    ) {
        // 站点页签内容官方 HorizontalPager 真分页：每页一份 SiteTabPage，
        // 预组合相邻页（beyondViewportPageCount=1）时该页自己加载，滑动中不空白。
        // 收藏/历史/词条态不分页，显示本地/单页列表。
        val emptyText = when {
            searching -> stringResource(R.string.online_page_paging_1)
            browse.shelf == "favorites" -> stringResource(R.string.library_recent_2)
            browse.shelf == "history" -> stringResource(R.string.online_context_1)
            browse.shelf == "marked" -> stringResource(R.string.site_screen_empty_text_1)
            else -> stringResource(R.string.online_page_paging_1)
        }
        // 筛选变化要重组内容区：pages 是普通 map，selectFilter 清空重取后界面不读 filter 就不会刷新，看起来点了没反应
        key(list.filter?.key, list.ageFilter?.key, list.subtitleOnly) {
        if ((searching || browse.shelf == "home") && list.query !is SiteQuery.Term && siteTabsAll.size > 1) {
            TabPager(pagerState) { page ->
                val tab = siteTabsAll[page]
                SiteGrid(browse, list, list.pageFor(tab), tab, emptyText, navigator, collapse, onVerify, metricTab = tab)
            }
        } else {
            SiteGrid(
                browse, list, list.currentPage, null, emptyText, navigator, collapse, onVerify,
                // 分类下钻实际按当前页签排序，指标跟它走；收藏/历史/进度架无排序条件，传 null 不写指标
                metricTab = if (list.query is SiteQuery.Term) list.tab else null,
            )
        }
        }
    }

    if (filterSheet && browse.site.filters.isNotEmpty()) {
        val current = list.filter ?: browse.site.filters.first()
        val ageCurrent = list.ageFilter ?: browse.site.ageFilters.firstOrNull()
        Sheet(stringResource(R.string.online_n_1), { filterSheet = false }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.site_screen_age_current_1), Modifier.width(40.dp), style = MaterialTheme.typography.titleSmall)
                ConnectedTabs(
                    browse.site.filters.map { it.key to stringResource(it.labelRes) },
                    { it == current.key },
                    Modifier.weight(1f),
                ) { key -> browse.site.filters.firstOrNull { it.key == key }?.let { list.selectFilter(it) } }
            }
            if (browse.site.ageFilters.isNotEmpty() && ageCurrent != null) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 16.dp)) {
                    Text(stringResource(R.string.online_f_4), Modifier.width(40.dp), style = MaterialTheme.typography.titleSmall)
                    ConnectedTabs(
                        browse.site.ageFilters.map { it.key to stringResource(it.labelRes) },
                        { it == ageCurrent.key },
                        Modifier.weight(1f),
                    ) { key -> browse.site.ageFilters.firstOrNull { it.key == key }?.let { list.selectAgeFilter(it) } }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    {
                        list.selectFilter(browse.site.filters.first())
                        browse.site.ageFilters.firstOrNull()?.let { list.selectAgeFilter(it) }
                    }, ButtonDefaults.shapes(),
                    Modifier.weight(1f),
                    enabled = current.key != browse.site.filters.first().key ||
                        (ageCurrent != null && ageCurrent.key != browse.site.ageFilters.first().key),
                ) { Text(stringResource(R.string.online_f_5)) }
                Button({ filterSheet = false }, ButtonDefaults.shapes(), Modifier.weight(1f)) { Text(stringResource(R.string.online_f_6)) }
            }
        }
    }
    if (favSheet) FavoritesSheet(
        online, navigator, "",
        onDismiss = { favSheet = false },
        // EMOE 标签收藏带入是追加条件（收藏 id 是 ASMRONE 的，不带 id 走模糊），不覆盖已有芯片
        onPick = { picked ->
            text = if (isEmoe) {
                val term = SearchSyntax.parse(picked).firstOrNull()
                if (term?.kind != null) SearchSyntax.append(text, term.kind, term.value)
                else SearchSyntax.append(text, if (Emoe.isCode(picked.trim())) "code" else "kw", picked.trim())
            } else picked
            typed = true
        },
    )
}

@Composable
private fun SiteGrid(
    browse: SiteBrowse,
    list: SiteListState,
    page: SiteTabPage,
    tab: com.nlhaiuy.asplayer.core.SiteTab?,
    emptyText: String,
    navigator: Navigator,
    collapse: CollapsingHeaderState,
    onVerify: () -> Unit,
    // 封面指标按哪个页签条件算；null = 架（无排序条件，不写指标）
    metricTab: com.nlhaiuy.asplayer.core.SiteTab?,
) {
    // 预组合到这一页就按需加载首屏（ensure 去重，已加载不重发）
    SideEffect(tab, list.query) { if (tab != null) list.ensure(tab) }
    val state = page.grid
    val nearEnd by remember(page) { computedStateOf { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= page.items.size - 6 } }
    SideEffect(nearEnd, page.items.size) { if (nearEnd && page.items.isNotEmpty() && tab != null) list.more(tab) }
    // 预加载：可见区及接下来几个作品提前取详情+封面，停稳 300ms 才发，快速滑动不堆过期请求
    val visibleRange by remember(page) {
        computedStateOf {
            val info = state.layoutInfo.visibleItemsInfo
            (info.firstOrNull()?.index ?: 0) to (info.lastOrNull()?.index ?: 0)
        }
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    // 预取解码尺寸与卡片一致（审计 43）：按网格规格算卡片封面像素，
    // 不按原图下载解码进内存缓存；详情页仍按自己约束取图（磁盘缓存命中）。
    val coverPx = cardCoverPx(
        androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp,
        androidx.compose.ui.platform.LocalDensity.current.density,
    )
    LaunchedEffect(visibleRange, page.items.size) {
        delay(300)
        val from = visibleRange.first.coerceAtLeast(0)
        val to = (visibleRange.second + 6).coerceAtMost(page.items.lastIndex)
        if (from > to) return@LaunchedEffect
        val posts = page.items.subList(from, to + 1).toList()
        browse.prefetch(posts)
        val loader = coil3.SingletonImageLoader.get(context)
        posts.forEach { p ->
            // 预加载走完整候选链：本号 404 就接着取兜底图并记解析结果，
            // 点进详情时直接用已解析的那张，转场不露耳机占位
            val candidates = CoverResolutions.cache.candidates(p.cover, p.coverFallbacks)
            fun enqueueFrom(index: Int) {
                val url = candidates.getOrNull(index) ?: return
                loader.enqueue(
                    coil3.request.ImageRequest.Builder(context)
                        .data(url)
                        .size(coverPx.first, coverPx.second)
                        .memoryCacheKey(url)
                        .listener(
                            onSuccess = { _, _ -> CoverResolutions.cache.recordSuccess(candidates, url) },
                            onError = { _, _ ->
                                CoverResolutions.cache.recordFailure(url)
                                enqueueFrom(index + 1)
                            },
                        )
                        .build(),
                )
            }
            enqueueFrom(CoverResolutions.cache.initialAttempt(candidates))
        }
    }
    // 加载状态翻译给共用网格：刷新只显示顶部下拉指示器，首次加载整页居中一个，追加只在底部一个（见 ListLoad）
    // 页面的作品列表是会被直接改写的 SnapshotStateList：网格的 key/内容回调在重新测量时才被调用，
    // 那时列表可能已被清空（刷新替换），直接读会下标越界。这里取一份快照，条数和回调读的是同一份。
    val posts = page.items.toList()
    val wanSuffix = stringResource(R.string.cover_metric_wan_suffix)
    val metricKind = CoverMetrics.siteKind(browse.site.key, metricTab?.key)
    val empty = posts.isEmpty()
    val load = WorksGridLoad(
        refreshing = page.loading && (page.refreshing || empty),
        appending = page.loading && !page.refreshing && !empty,
        refreshError = if (empty) page.error else null,
        appendError = if (empty) null else page.error,
        endReached = !page.hasNext,
    )
    val retry = { if (tab != null) list.refresh(tab) else list.more() }
    WorksGrid(
        state = state,
        count = posts.size,
        itemKey = { posts[it].key },
        itemAt = { posts.getOrNull(it) },
        collapse = collapse,
        onRefresh = { list.refresh(tab ?: list.tab) },
        load = load,
        scrollKey = tab?.key,
        onRetry = retry,
        endLabel = { stringResource(R.string.site_screen_retry_1) },
        notice = if (list.challenge != null) ({ ChallengeHint(onVerify) }) else null,
        // 空状态下手动下拉的刷新中：留空（指示器在顶端），其余显示提示
        empty = { if (!load.refreshing) Hint(emptyText) },
    ) { post ->
        var cardMenu by remember(post.key) { mutableStateOf(false) }
        // 指标文本预计算：只在条件/数值变化时重算；无对应数值（metricKind 为 null）不画角标
        val metric = remember(post.key, metricKind, post.date, post.downloads, post.rating, wanSuffix) {
            metricKind?.let {
                CoverMetrics.of(
                    it, dateRaw = post.date, downloads = post.downloads,
                    rating = post.rating, durationRaw = post.date, wanSuffix = wanSuffix,
                )
            }
        }
        val uriHandler = LocalUriHandler.current
        Box {
        WorkCard(
            WorkCardModel(
                coverKey = siteCoverKey(browse.site.key, post.key),
                cover = post.cover,
                coverFallbacks = post.coverFallbacks,
                title = if (browse.chineseTitle) post.titleAlt ?: post.title else post.title,
                subtitle = (post.circle ?: post.date.takeIf { it.isNotEmpty() }).orEmpty(),
                trailingSubtitle = post.cv,
                ageTag = com.nlhaiuy.asplayer.core.UiText.Res(R.string.age_r18).takeIf { post.adult },
                hasSubtitle = post.hasSubtitle,
                code = post.code,
                sourceTag = post.source?.let { com.nlhaiuy.asplayer.core.UiText.Raw(it) },
                metric = metric,
                onLongClick = { cardMenu = true },
                onClick = { browse.open(post); navigator.openSiteWork(browse.site.key, post.key) },
            ),
            Modifier.animateItem(),
        )
        AppDropdownMenu(cardMenu, { cardMenu = false }) {
            if (browse.site.key != "emoe") AppMenuItem(
                if (browse.isFavorite(post)) stringResource(R.string.playback_service_lyrics_enabled_1) else stringResource(R.string.playback_service_lyrics_enabled_2),
                { cardMenu = false; browse.toggleFavorite(post) },
                icon = if (browse.isFavorite(post)) R.drawable.ic_favorite_rounded_fill1 else R.drawable.ic_favorite_rounded_fill0,
            )
            // 进度只 EMOE 保留，JPASMR/ASMR18/JASMR 不用进度
            if (browse.site.key == "emoe") {
                val prog = browse.progressOf(post)
                AppMenuItem(
                    if (prog == "marked") stringResource(R.string.all_sites_search_progress_1) else stringResource(R.string.progress_marked),
                    { cardMenu = false; browse.setProgress(post, if (prog == "marked") null else "marked") },
                    icon = R.drawable.ic_headphones_rounded_fill1,
                )
            }
            post.code?.let { code ->
                AppMenuItem(
                    stringResource(R.string.common_all_sites_search),
                    { cardMenu = false; navigator.pushAllSitesSearch(code) },
                    icon = R.drawable.ic_search_rounded_fill0,
                )
                AppMenuItem(
                    stringResource(R.string.common_open_dlsite),
                    { cardMenu = false; runCatching { uriHandler.openUri(WorkCode.pageUrl(code)) } },
                    icon = R.drawable.ic_public_rounded_fill0,
                )
            }
            if (post.url.isNotEmpty()) AppMenuItem(
                stringResource(R.string.all_sites_search_next_1, PartitionNames.label(browse.site.key) ?: browse.site.key),
                { cardMenu = false; runCatching { uriHandler.openUri(post.url) } },
                icon = R.drawable.ic_public_rounded_fill0,
            )
        }
        }
    }
}

@Composable
private fun ChallengeHint(onVerify: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.site_screen_challenge_hint_1),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onVerify, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.site_screen_challenge_hint_2)) }
    }
}

/** 在可见的 WebView 里打开网站，让人通过验证；通过后自动关闭并重试。 */
@Composable
private fun ChallengeDialog(address: String, userAgent: String, onPassed: () -> Unit, onClose: () -> Unit) {
    FullscreenDialog(onClose = onClose, title = stringResource(R.string.site_screen_challenge_dialog_1)) {
        AndroidView(
            factory = { context ->
                var done = false
                WebView(context).apply {
                    @Suppress("SetJavaScriptEnabled")
                    settings.javaScriptEnabled = true
                    // 同后台 WebView（审计 57）：关文件/content 访问，主框架导航白名单
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.userAgentString = userAgent
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: android.webkit.WebResourceRequest,
                        ): Boolean = request.isForMainFrame &&
                            !com.nlhaiuy.asplayer.core.HttpIdentity.webViewHostAllowed(request.url.host)
                        override fun onPageFinished(view: WebView, finished: String) {
                            val title = view.title.orEmpty()
                            if (!done && title.isNotEmpty() && !title.contains("Just a moment")) {
                                done = true
                                onPassed()
                            }
                        }
                    }
                    loadUrl(address)
                }
            },
            modifier = Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp),
            onRelease = { it.destroy() },
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SiteWork(online: OnlineViewModel, playback: PlaybackViewModel, browse: SiteBrowse, detailState: com.nlhaiuy.asplayer.data.SiteWorkDetail, navigator: Navigator, onVerify: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val post = detailState.post
    val detail = detailState.detail
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val onlineState by online.uiState.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    var menu by remember { mutableStateOf(false) }
    // 点标签/社团/声优/系列/插画：叠搜索下钻目的地，返回弹回本详情页
    val ifResumed = rememberIfResumed()
    fun search(query: SiteQuery) = ifResumed {
        if (browse.site.key == "emoe") {
            // EMOE 点标签/社团/声优不跳独立页：条件芯片进搜索框（带 id），可再叠关键词/其他条件
            val chipText = when (query) {
                is SiteQuery.Term -> Emoe.termToken(query.path, query.label) ?: query.label
                is SiteQuery.Search ->
                    if (Emoe.isCode(query.text.trim())) SearchSyntax.token("code", query.text.trim().uppercase())
                    else query.text
                SiteQuery.Home -> null
            }
            if (chipText != null) navigator.pushSiteSearch(browse.site.key, text = chipText)
        } else when (query) {
            is SiteQuery.Search -> navigator.pushSiteSearch(browse.site.key, text = query.text)
            is SiteQuery.Term -> navigator.pushSiteSearch(browse.site.key, termPath = query.path, termLabel = query.label)
            SiteQuery.Home -> Unit
        }
    }
    val pageUrl = detail?.pageUrl ?: post.url
    // DLsite 资料补系列栏，与本地/ASMRONE 详情统一（有 RJ 号才取）
    val code = detail?.code ?: post.code
    SideEffect(code) { code?.let { online.loadSiteInfo(it) } }
    val info = code?.let { onlineState.siteInfos[it] }
    val sharedLocals = LocalSharedLocals.current
    val cardOrigins = sharedLocals?.origins
    val pageId = sharedLocals?.pageIdState?.value
    // 文件夹目录默认全部折叠，点组头展开
    val chapterGroups = remember(post.key) { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    var document by remember(post.key) { mutableStateOf<com.nlhaiuy.asplayer.core.Extra?>(null) }
    // 文件树站点（EMOE）按节整理目录；章节型站点 streams 单夹，分节结果平铺不变
    val streamSections = remember(detail?.streams) {
        detail?.streams.orEmpty().groupBy { it.folder }.map { (folder, list) ->
            com.nlhaiuy.asplayer.core.FileTree.GroupInfo(
                path = folder,
                quality = list.maxOf { com.nlhaiuy.asplayer.core.FileTree.qualityOf(it.label) },
                effects = com.nlhaiuy.asplayer.core.FileTree.effectsRank(folder),
                count = list.size,
            )
        }.let { com.nlhaiuy.asplayer.core.FileTree.sections(it) }
    }

    // 详情没回来之前，先用列表里的社团、声优撑着。集合加工只在输入变化时跑，
    // 详情页任一状态变化不再重拆声优/重过滤图片（审计 23）
    val circles = remember(detail?.circles, post.circle, browse.site.key) {
        detail?.circles ?: listOfNotNull(post.circle?.let {
            if (browse.site.key == "emoe") SiteTerm(it, SiteQuery.Term("circle/$it", it))
            else SiteTerm(it, SiteQuery.Search(it))
        })
    }
    val voices = remember(detail?.voices, post.cv, browse.site.key) {
        detail?.voices
            ?: post.cv?.split(VoiceSplitRegex).orEmpty().filter { it.isNotBlank() }.map {
                if (browse.site.key == "emoe") SiteTerm(it, SiteQuery.Term("va/$it", it))
                else SiteTerm(it, SiteQuery.Search(it))
            }
    }
    val series = detail?.series.orEmpty()
    val images = remember(detail?.images, detail?.cover) {
        detail?.images.orEmpty().filter { it != detail?.cover }
    }
    val imageGroups = remember(detail?.imageGroups, detail?.cover) {
        detail?.imageGroups.orEmpty()
            .map { it.copy(urls = it.urls.filter { url -> url != detail?.cover }) }
            .filter { it.urls.isNotEmpty() }
    }
    val illustrators = detail?.illustrators.orEmpty()
    val date = detail?.date?.ifEmpty { null } ?: post.date
    WorkDetailPage(
        topTitle = post.code ?: browse.site.name,
        partitionKey = browse.site.key,
        onOpenPartition = { key ->
            selectSource(online, navigator, key)
            navigator.popToPartitionRoot(key)
        },
        onBack = { navigator.popTop() },
        cover = detail?.cover ?: post.cover,
        coverFallbacks = detail?.coverFallbacks?.ifEmpty { post.coverFallbacks } ?: post.coverFallbacks,
        coverPlaceholder = post.cover,
        coverKey = siteCoverKey(browse.site.key, post.key),
        title = if (browse.chineseTitle) detail?.titleAlt ?: post.titleAlt ?: detail?.title ?: post.title else detail?.title?.ifEmpty { null } ?: post.title,
        onPlay = { if (detail != null) online.playSite(browse.site.key, post, detail, chinese = browse.chineseTitle) },
        playEnabled = detail != null && detail.streams.isNotEmpty(),
        link = pageUrl.takeIf { it.isNotEmpty() }?.let { DetailLink(stringResource(R.string.all_sites_search_next_1, PartitionNames.label(browse.site.key) ?: browse.site.key), it) },
        meta = DetailMeta(
            rating = detail?.rating ?: post.rating,
            ratingCount = detail?.ratingCount ?: post.ratingCount,
            durationSec = detail?.durationSec ?: post.durationSec,
            downloads = detail?.downloads ?: post.downloads,
            price = detail?.price ?: post.price,
            age = com.nlhaiuy.asplayer.core.UiText.Res(R.string.age_r18).takeIf { post.adult },
            release = date.ifEmpty { null },
        ),
        actions = {
            if (browse.site.key != "emoe") {
                val fav = browse.isFavorite(post)
                ActionPill(
                    if (fav) R.drawable.ic_favorite_rounded_fill1 else R.drawable.ic_favorite_rounded_fill0,
                    stringResource(R.string.playback_service_lyrics_enabled_2),
                    fav,
                ) { browse.toggleFavorite(post) }
            }
            // 进度只 EMOE 保留，JPASMR/ASMR18/JASMR 详情只有收藏
            if (browse.site.key == "emoe") {
                val prog = browse.progressOf(post)
                val want = prog == "marked"
                ActionPill(
                    if (want) R.drawable.ic_headphones_rounded_fill1 else R.drawable.ic_headphones_rounded_fill0,
                    stringResource(R.string.progress_marked),
                    want,
                ) { browse.setProgress(post, if (want) null else "marked") }
                var progMenu by remember(post.key) { mutableStateOf(false) }
                Box {
                    ActionPill(
                        if (prog != null) R.drawable.ic_flag_rounded_fill1 else R.drawable.ic_flag_rounded_fill0,
                        if (want) stringResource(R.string.collapsing_progress_tile_1) else PROGRESS.firstOrNull { it.first == prog }?.second?.let { stringResource(it) } ?: stringResource(R.string.collapsing_progress_tile_1),
                        prog != null,
                    ) { progMenu = true }
                    AppDropdownMenu(progMenu, { progMenu = false }) {
                        PROGRESS.forEach { (key, labelRes) ->
                            AppMenuItem(stringResource(labelRes), { progMenu = false; browse.setProgress(post, key) }, checked = prog == key)
                        }
                        if (prog != null) AppMenuItem(
                            stringResource(R.string.online_want_1),
                            { progMenu = false; browse.setProgress(post, null) },
                            checked = false,
                        )
                    }
                }
            }
        },
        moreAction = {
            Box {
                MorePill { menu = true }
                AppDropdownMenu(menu, { menu = false }) {
                    AppMenuItem(stringResource(R.string.all_sites_search_next_1, PartitionNames.label(browse.site.key) ?: browse.site.key), { menu = false; runCatching { uriHandler.openUri(pageUrl) } }, icon = R.drawable.ic_public_rounded_fill0)
                    code?.let { c ->
                        AppMenuItem(
                            stringResource(R.string.common_open_dlsite),
                            { menu = false; runCatching { uriHandler.openUri(WorkCode.pageUrl(c)) } },
                            icon = R.drawable.ic_public_rounded_fill0,
                        )
                        AppMenuItem(
                            stringResource(R.string.common_all_sites_search),
                            { menu = false; navigator.pushAllSitesSearch(c) },
                            icon = R.drawable.ic_search_rounded_fill0,
                        )
                    }
                    detail?.downloadUrl?.let { link ->
                        AppMenuItem(stringResource(R.string.site_screen_prog_menu_1), { menu = false; runCatching { uriHandler.openUri(link) } }, icon = R.drawable.ic_download_rounded_fill1)
                    }
                }
            }
        },
        people = buildList {
            // 芯片长按与 ASMRONE 统一：复制/收藏/屏蔽
            circles.forEach { c -> add(DetailChip(c.name, "circle", actions = online.pillActions("circle", c.name)) { search(c.query) }) }
            voices.forEach { v -> add(DetailChip(v.name, "va", actions = online.pillActions("va", v.name)) { search(v.query) }) }
            series.forEach { s -> add(DetailChip(stringResource(R.string.online_base_1, s.name), "series") { search(s.query) }) }
        },
        series = {
            info?.let { i ->
                SeriesSection(online, i, navigator, onSearch = { search(SiteQuery.Search(it)) }) { other, from ->
                    ifResumed { openSeries(online, navigator, other, from, cardOrigins, pageId) }
                }
            }
        },
        tags = detail?.tags.orEmpty().map { t ->
            DetailChip(t.name, actions = online.pillActions("tag", t.name)) { search(t.query) }
        },
        illust = DetailIllust(
            names = illustrators.map { it.name },
            onName = { name -> illustrators.firstOrNull { it.name == name }?.let { search(it.query) } },
            images = images,
            imageGroups = imageGroups,
        ),
    ) {
        // 台本与说明（EMOE 文件树）：与 ASMRONE/本地同一节，章节型站点无文档不显示
        textsGroup(resources, detail?.documents.orEmpty(), chapterGroups, streamSections.map { it.label }.toSet()) { document = it }
        when {
            browse.challenge != null -> item(key = "challenge", contentType = "challenge") { ChallengeHint(onVerify) }
            detailState.error != null -> item(key = "error", contentType = "error") {
                DetailErrorRetry(detailState.error.orEmpty()) { browse.reloadDetail(post.key) }
            }
            detail == null -> Unit
            detail.streams.isEmpty() -> item(key = "empty", contentType = "empty") { DetailEmptyHint(stringResource(R.string.online_view_model_play_site_1)) }
            // 音频目录（含单轨）：样式、分组、编号、副标题都照 ASMRONE 目录，
            // 按文件夹分组折叠，组内编号，副标题格式 · 时长 · 大小，点哪轨从哪轨播
            detail.streams.isNotEmpty() && detail.chapters.isEmpty() -> {
                val byFolder = detail.streams.withIndex().groupBy { it.value.folder }
                trackSections(
                    streamSections,
                    byFolder.map { (folder, indexed) ->
                        val sectionLabel = streamSections.firstOrNull { folder in it.groupPaths }?.label.orEmpty()
                        val title = if (streamSections.sectioned()) {
                            val label = com.nlhaiuy.asplayer.core.FileTree.groupLabel(
                                folder, sectionLabel, allPaths = byFolder.keys.toList(),
                            )
                            listOf(resources.text(label), formatsOf(indexed.map { it.value.label }), indexed.size.toString())
                                .filter { it.isNotEmpty() }.joinToString(" · ")
                        } else {
                            trackGroupTitle(folder, indexed.size, formats = formatsOf(indexed.map { it.value.label }), audioLabel = resources.getString(R.string.file_audio), videoLabel = resources.getString(R.string.file_video))
                        }
                        folder to TrackGroup(key = "streams:$folder", title = title) {
                            val strip = groupTitlesStripNumbers(indexed.map { it.value.label })
                            items(indexed.size, key = { indexed[it].value.url }, contentType = { "stream" }) { i ->
                                val (index, stream) = indexed[i]
                                val playing = stream.url == playbackState.playerState.track?.uri
                                var trackMenu by remember(stream.url) { mutableStateOf(false) }
                                Box {
                                TrackRow(
                                    title = if (strip) stripLeadingTrackNumber(stream.label) else stream.label,
                                    subtitle = listOfNotNull(
                                        stream.label.substringAfterLast('.', "").uppercase().takeIf { it.isNotEmpty() },
                                        stream.durationSec.takeIf { it > 0 }?.let { TextRules.time(it * 1000) },
                                        "%.1f MB".format(stream.size / 1_048_576.0).takeIf { stream.size > 0 },
                                    ).joinToString(" · ").ifEmpty { null },
                                    state = trackStateOf(playing, !playing && stream.url in onlineState.finishedTracks),
                                    hasSubtitle = stream.subtitleUrl != null,
                                    number = i + 1,
                                    onLongClick = { trackMenu = true },
                                    onClick = { online.playSite(browse.site.key, post, detail, chinese = browse.chineseTitle, startIndex = index) },
                                )
                                val menuTrack = Track(
                                    uri = stream.url,
                                    fileName = stream.url.substringAfterLast('/'),
                                    folderPath = detail.code ?: post.key,
                                    title = stream.label,
                                    artist = detail.artist,
                                    album = detail.title,
                                    trackNo = index + 1,
                                    durationMs = stream.durationSec * 1000,
                                    size = stream.size,
                                    embeddedCover = detail.cover,
                                    subtitleUri = stream.subtitleUrl,
                                    subtitleName = stream.subtitleName,
                                )
                                var trackInfo by remember(stream.url) { mutableStateOf(false) }
                                AppDropdownMenu(trackMenu, { trackMenu = false }) {
                                    TrackQueueMenuItems(playback, menuTrack) { trackMenu = false }
                                    AppMenuItem(stringResource(R.string.audio_info_header_1), { trackInfo = true; trackMenu = false }, icon = R.drawable.ic_info_rounded_fill0)
                                }
                                if (trackInfo) TrackInfoSheet(menuTrack, detail.code ?: post.code) { trackInfo = false }
                                }
                            }
                        }
                    }.toMap(),
                    chapterGroups,
                )
            }
            // 一个音频文件带章节：点章节从该处开始播
            detail.streams.size == 1 && detail.chapters.isNotEmpty() -> {
                trackGroups(
                    listOf(
                        TrackGroup(
                            key = "chapters", title = resources.getString(R.string.site_screen_track_info_1, detail.chapters.size), collapsible = false,
                            trailing = if (browse.site.key == "jasmr") ({
                                TranslateToggle(browse)
                            }) else null,
                        ) {
                            items(detail.chapters, key = { "${it.startSeconds}:${it.title}" }, contentType = { "chapter" }) { chapter ->
                                ChapterRow(chapter, browse.chineseTitle) { online.playSite(browse.site.key, post, detail, chapter.startSeconds, browse.chineseTitle) }
                            }
                        },
                    ),
                    chapterGroups,
                )
            }
        }
    }
    document?.let { extra ->
        DocumentViewer(extra, { document = null }, { online.readOnlineText(extra.uri) }) {
            online.readOnlinePdf(extra.uri)
        }
    }
}

/** 翻译切换小按钮：36dp 触控 + 18dp 图标，比默认 IconButton 小一号，与页签行相称。 */
@Composable
private fun TranslateToggle(browse: SiteBrowse) {
    Box(
        Modifier.size(36.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .clickable { browse.chineseTitle = !browse.chineseTitle },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(R.drawable.ic_translate_rounded_fill1), stringResource(R.string.site_screen_translate_toggle_1), Modifier.size(18.dp),
            tint = if (browse.chineseTitle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ChapterRow(chapter: JpChapter, chinese: Boolean = false, onClick: () -> Unit) {
    var menu by remember(chapter.startSeconds, chapter.title) { mutableStateOf(false) }
    var fullName by remember(chapter.startSeconds, chapter.title) { mutableStateOf(false) }
    Box {
        TrackRow(
            title = if (chinese) chapter.titleAlt ?: chapter.title else chapter.title,
            subtitle = null,
            state = TrackState.Normal,
            leading = {
                // 时间戳固定宽度列，章节名左对齐（JPASMR/ASMR18/JASMR 共用此行）
                Text(
                    TextRules.time(chapter.startSeconds * 1000L),
                    Modifier.width(56.dp),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.primary,
                )
            },
            onLongClick = { menu = true },
            onClick = onClick,
        )
        AppDropdownMenu(menu, { menu = false }) {
            AppMenuItem(stringResource(R.string.site_screen_full_name_1), { menu = false; onClick() }, icon = R.drawable.ic_play_arrow_rounded_fill1)
            AppMenuItem(stringResource(R.string.site_screen_full_name_2), { menu = false; fullName = true }, icon = R.drawable.ic_info_rounded_fill0)
        }
    }
    if (fullName) {
        AlertDialog(
            onDismissRequest = { fullName = false },
            title = { Text(stringResource(R.string.site_screen_full_name_3)) },
            text = {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (chinese) chapter.titleAlt ?: chapter.title else chapter.title,
                        Modifier.fillMaxWidth(),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Start,
                    )
                    // 有译文时原文也一并显示
                    chapter.titleAlt?.takeIf { it != chapter.title }?.let {
                        Text(
                            if (chinese) chapter.title else it,
                            Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Start,
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { fullName = false }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.common_close)) } },
        )
    }
}

/**
 * 站点页签条之外那一行（没有分页的页签条）要不要显示：
 * 历史页有“清空历史”；分类页（词条）有分类名；收藏页折叠后留“收藏”小标题点回顶部。
 */
internal fun siteStripShown(shelf: String, isTerm: Boolean): Boolean =
    if (shelf != "home") shelf == "history" || shelf == "marked" || shelf == "favorites" else isTerm
