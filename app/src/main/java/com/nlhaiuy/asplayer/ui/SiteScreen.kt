@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nlhaiuy.asplayer.ui

import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Headphones
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.PlaybackViewModel
import com.nlhaiuy.asplayer.core.PROGRESS
import com.nlhaiuy.asplayer.core.Track
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import com.nlhaiuy.asplayer.core.JpChapter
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

private const val LOCAL_SEARCH_ID = -1L

/** 在线页里按网页抓取的站点（JPASMR、ASMR18…）：分区根，快捷小分区页内切换。 */
@Composable
internal fun SiteHost(online: OnlineViewModel, browse: SiteBrowse, navigator: Navigator, onSettings: () -> Unit) {
    var verifying by remember { mutableStateOf(false) }
    // 根部搜索照 Sona 原地展开：页内状态，搜索列表与根列表同页切换，不压栈
    var localSearch by remember { mutableStateOf(false) }
    val searchList = remember { browse.searchList(LOCAL_SEARCH_ID, SiteQuery.Home) }
    Nav3Back(enabled = localSearch) { localSearch = false }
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
    val query = key.termPath?.let { SiteQuery.Term(it, key.termLabel.orEmpty()) }
        ?: if (key.text.isBlank()) SiteQuery.Home else SiteQuery.Search(key.text)
    val list = remember(key.id) { browse.searchList(key.id, query) }
    SiteList(online, browse, list, searching = true, initialText = key.text, navigator, onSettings) { verifying = true }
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
    LaunchedEffect(site, postKey) {
        if (postKey !in browse.details) {
            val post = (browse.allItems() + browse.favorites + browse.history).firstOrNull { it.key == postKey }
            if (post != null) browse.open(post)
        }
    }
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
    LaunchedEffect(text) {
        if (!searching || !typed) return@LaunchedEffect
        delay(450)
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
            SearchField(text, focus = text.isEmpty(), hint = browse.site.searchHint) {
                text = it
                typed = true
            }
        },
        tiles = listOf(
            // 搜索展开时点卡片先退出搜索再切小分区，避免画面与状态错位
            PartitionTile({ discoverTile("发现", it) }) {
                if (searching) onToggleSearch?.invoke()
                browse.show(SiteQuery.Home)
            },
            PartitionTile({ favoritesTile(it) }) {
                if (searching) onToggleSearch?.invoke()
                browse.showShelf("favorites")
            },
            PartitionTile({ progressTile(it) }) {
                if (searching) onToggleSearch?.invoke()
                browse.showShelf("marked")
            },
            PartitionTile({ historyTile(it) }) {
                if (searching) onToggleSearch?.invoke()
                browse.showShelf("history")
            },
        ),
        tabs = {
            val q = list.query
            if ((searching || browse.shelf == "home") && q !is SiteQuery.Term) {
                SonaTabsRow(siteTabsAll.map { it.label }, pagerState, onReselect = scrollTop, trailing = {
                    if (browse.site.key == "jasmr") {
                        TranslateToggle(browse)
                    }
                    // 筛选按 ASMRONE 做：页签行最右图标按钮（选中非全部带角标），点开筛选 Sheet
                    if (browse.site.filters.isNotEmpty()) {
                        val current = list.filter ?: browse.site.filters.first()
                        val active = current.key != browse.site.filters.first().key
                        IconButton({ filterSheet = true }, IconButtonDefaults.shapes(), Modifier.padding(end = 4.dp)) {
                            BadgedBox(badge = { if (active) Badge { Text("1") } }) {
                                Icon(
                                    Icons.Outlined.FilterList,
                                    "筛选",
                                    tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                })
            } else if (siteStripShown(browse.shelf, q is SiteQuery.Term)) SonaTabStrip {
                when {
                    browse.shelf == "history" -> item(key = "clear-history", contentType = "tab") { SonaTab("清空历史", false) { browse.clearHistory() } }
                    q is SiteQuery.Term -> {
                        // 分类搜索是下钻目的地：返回弹栈回详情/根部，这里只显示分类名
                        item(key = "term", contentType = "tab") { SonaTab(q.label, true) { scrollTop() } }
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
            searching -> "没有找到作品"
            browse.shelf == "favorites" -> "还没有收藏，在作品页点爱心就会出现在这里"
            browse.shelf == "history" -> "还没有看过的作品，打开过的作品会记在这里"
            browse.shelf == "marked" -> "还没有标记进度，在作品页点想听或进度就会出现在这里"
            else -> "没有找到作品"
        }
        // 筛选变化要重组内容区：pages 是普通 map，selectFilter 清空重取后界面不读 filter 就不会刷新，看起来点了没反应
        key(list.filter?.key) {
        if ((searching || browse.shelf == "home") && list.query !is SiteQuery.Term && siteTabsAll.size > 1) {
            TabPager(pagerState) { page ->
                val tab = siteTabsAll[page]
                SiteGrid(browse, list, list.pageFor(tab), tab, emptyText, navigator, collapse, onVerify)
            }
        } else {
            SiteGrid(browse, list, list.currentPage, null, emptyText, navigator, collapse, onVerify)
        }
        }
    }

    if (filterSheet && browse.site.filters.isNotEmpty()) {
        val current = list.filter ?: browse.site.filters.first()
        Sheet("筛选", { filterSheet = false }, titleStyle = unifiedTitleStyle(MaterialTheme.typography.titleLarge)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("来源", Modifier.width(40.dp), style = MaterialTheme.typography.titleSmall)
                ConnectedTabs(
                    browse.site.filters.map { it.key to it.label },
                    { it == current.key },
                    Modifier.weight(1f),
                ) { key -> browse.site.filters.firstOrNull { it.key == key }?.let { list.selectFilter(it) } }
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    { list.selectFilter(browse.site.filters.first()) }, ButtonDefaults.shapes(),
                    Modifier.weight(1f),
                    enabled = current.key != browse.site.filters.first().key,
                ) { Text("重置") }
                Button({ filterSheet = false }, ButtonDefaults.shapes(), Modifier.weight(1f)) { Text("完成") }
            }
        }
    }
}
