@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nlhaiuy.asplayer.ui

import android.webkit.CookieManager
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
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.rounded.Favorite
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
import androidx.compose.material3.ButtonDefaults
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
internal fun SiteWorkHost(online: OnlineViewModel, navigator: Navigator, site: String, postKey: String) {
    val browse = online.browse(site) ?: return
    var verifying by remember { mutableStateOf(false) }
    LaunchedEffect(site, postKey) {
        if (postKey !in browse.details) {
            val post = (browse.allItems() + browse.favorites + browse.history).firstOrNull { it.key == postKey }
            if (post != null) browse.open(post)
        }
    }
    val detailState = browse.details[postKey]
    if (detailState != null) SiteWork(online, browse, detailState, navigator) { verifying = true }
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
                })
            } else if (siteStripShown(browse.shelf, q is SiteQuery.Term)) SonaTabStrip {
                when {
                    browse.shelf != "home" -> item(key = "clear-history", contentType = "tab") { SonaTab("清空历史", false) { browse.clearHistory() } }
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
            else -> "没有找到作品"
        }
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
) {
    // 预组合到这一页就按需加载首屏（ensure 去重，已加载不重发）
    LaunchedEffect(tab, list.query) { if (tab != null) list.ensure(tab) }
    val state = page.grid
    val nearEnd by remember(page) { derivedStateOf { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= page.items.size - 6 } }
    LaunchedEffect(nearEnd, page.items.size) { if (nearEnd && page.items.isNotEmpty() && tab != null) list.more(tab) }
    // 预加载：可见区及接下来几个作品提前取详情+封面，停稳 300ms 才发，快速滑动不堆过期请求
    val visibleRange by remember(page) {
        derivedStateOf {
            val info = state.layoutInfo.visibleItemsInfo
            (info.firstOrNull()?.index ?: 0) to (info.lastOrNull()?.index ?: 0)
        }
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(visibleRange, page.items.size) {
        delay(300)
        val from = visibleRange.first.coerceAtLeast(0)
        val to = (visibleRange.second + 6).coerceAtMost(page.items.lastIndex)
        if (from > to) return@LaunchedEffect
        val posts = page.items.subList(from, to + 1).toList()
        browse.prefetch(posts)
        val loader = coil3.SingletonImageLoader.get(context)
        posts.forEach { p ->
            p.cover?.let { loader.enqueue(coil3.request.ImageRequest.Builder(context).data(it).build()) }
        }
    }
    // 加载状态翻译给共用网格：刷新只显示顶部下拉指示器，首次加载整页居中一个，追加只在底部一个（见 ListLoad）
    // 页面的作品列表是会被直接改写的 SnapshotStateList：网格的 key/内容回调在重新测量时才被调用，
    // 那时列表可能已被清空（刷新替换），直接读会下标越界。这里取一份快照，条数和回调读的是同一份。
    val posts = page.items.toList()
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
        onRefresh = if (tab != null) ({ list.refresh(tab) }) else null,
        load = load,
        scrollKey = tab?.key,
        onRetry = retry,
        endLabel = { "没有更多了" },
        notice = if (list.challenge != null) ({ ChallengeHint(onVerify) }) else null,
        // 空状态下手动下拉的刷新中：留空（指示器在顶端），其余显示提示
        empty = { if (!load.refreshing) Hint(emptyText) },
    ) { post ->
        WorkCard(
            WorkCardModel(
                coverKey = siteCoverKey(browse.site.key, post.key),
                cover = post.cover,
                title = if (browse.chineseTitle) post.titleAlt ?: post.title else post.title,
                subtitle = (post.circle ?: post.date.takeIf { it.isNotEmpty() }).orEmpty(),
                trailingSubtitle = post.language ?: post.cv,
                ageTag = "R18".takeIf { post.adult },
                code = post.code,
                onClick = { browse.open(post); navigator.openSiteWork(browse.site.key, post.key) },
            ),
            Modifier.animateItem(),
        )
    }
}

@Composable
private fun ChallengeHint(onVerify: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "网站要求先通过验证（Cloudflare）才能访问",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onVerify, shapes = ButtonDefaults.shapes()) { Text("去验证") }
    }
}

/** 在可见的 WebView 里打开网站，让人通过验证；通过后自动关闭并重试。 */
@Composable
private fun ChallengeDialog(address: String, userAgent: String, onPassed: () -> Unit, onClose: () -> Unit) {
    FullscreenDialog(onClose = onClose, title = "通过验证后会自动返回") {
        AndroidView(
            factory = { context ->
                var done = false
                var clicks = 0
                WebView(context).apply {
                    @Suppress("SetJavaScriptEnabled")
                    settings.javaScriptEnabled = true
                    settings.userAgentString = userAgent
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, finished: String) {
                            if (done) return
                            // 验证页标题随语言变（Just a moment/请稍候…），只认英文会秒关弹窗；
                            // 以 cf_clearance cookie 为准，标题判定作无 cookie 站点的兜底且排除各语言验证标题
                            val host = runCatching { java.net.URI(address).host }.getOrNull()
                            val cleared = host != null &&
                                CookieManager.getInstance().getCookie("https://$host")
                                    .orEmpty().contains("cf_clearance=")
                            val title = view.title.orEmpty()
                            val challengeTitle = listOf(
                                "Just a moment", "请稍候", "請稍候", "稍候", "Attention Required",
                            ).any { title.contains(it) }
                            if (cleared) {
                                view.postDelayed({
                                    if (!done) {
                                        done = true
                                        CookieManager.getInstance().flush()
                                        onPassed()
                                    }
                                }, 300)
                            } else if (title.isNotEmpty() && !challengeTitle && finished.startsWith("http")) {
                                // 无 cf_clearance 的站点兜底：确认 DOM 里没有挑战标记才算通过
                                view.evaluateJavascript(
                                    "!!(window._cf_chl_opt||document.querySelector('#challenge-form,.cf-turnstile,#cf-challenge-running'))",
                                ) { challenged ->
                                    if (!done && challenged != "true") {
                                        view.postDelayed({
                                            if (!done) {
                                                done = true
                                                CookieManager.getInstance().flush()
                                                onPassed()
                                            }
                                        }, 1_500)
                                    }
                                }
                            }
                        }
                    }
                    // 后台验证同款：自动点 Cloudflare 复选框，点不到再等人工
                    fun autoClick() {
                        if (done || clicks >= 6) return
                        com.nlhaiuy.asplayer.data.CloudflareClick.attempt(this) { clicked ->
                            if (clicked) clicks++
                        }
                        postDelayed({ autoClick() }, 2_500)
                    }
                    postDelayed({ autoClick() }, 1_500)
                    loadUrl(address)
                }
            },
            modifier = Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp),
            onRelease = { it.destroy() },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SiteWork(online: OnlineViewModel, browse: SiteBrowse, detailState: com.nlhaiuy.asplayer.data.SiteWorkDetail, navigator: Navigator, onVerify: () -> Unit) {
    val post = detailState.post
    val detail = detailState.detail
    val uriHandler = LocalUriHandler.current
    var menu by remember { mutableStateOf(false) }
    // 点标签/社团/声优/系列/插画：叠搜索下钻目的地，返回弹回本详情页
    val ifResumed = rememberIfResumed()
    fun search(query: SiteQuery) = ifResumed {
        when (query) {
            is SiteQuery.Search -> navigator.pushSiteSearch(browse.site.key, text = query.text)
            is SiteQuery.Term -> navigator.pushSiteSearch(browse.site.key, termPath = query.path, termLabel = query.label)
            SiteQuery.Home -> Unit
        }
    }
    val pageUrl = detail?.pageUrl ?: post.url
    val chapterGroups = remember(post.key) { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }

    // 详情没回来之前，先用列表里的社团、声优撑着
    val circles = detail?.circles ?: listOfNotNull(post.circle?.let { SiteTerm(it, SiteQuery.Search(it)) })
    val voices = detail?.voices
        ?: post.cv?.split(Regex("""\s*[,，、]\s*""")).orEmpty().filter { it.isNotBlank() }.map { SiteTerm(it, SiteQuery.Search(it)) }
    val series = detail?.series.orEmpty()
    val images = detail?.images.orEmpty().filter { it != detail?.cover }
    val illustrators = detail?.illustrators.orEmpty()
    val date = detail?.date?.ifEmpty { null } ?: post.date
    WorkDetailPage(
        topTitle = post.code ?: browse.site.name,
        onBack = { navigator.popTop() },
        cover = detail?.cover ?: post.cover,
        coverPlaceholder = post.cover,
        coverKey = siteCoverKey(browse.site.key, post.key),
        title = if (browse.chineseTitle) detail?.titleAlt ?: post.titleAlt ?: detail?.title ?: post.title else detail?.title?.ifEmpty { null } ?: post.title,
        onPlay = { if (detail != null) online.playSite(browse.site.key, post, detail, chinese = browse.chineseTitle) },
        playEnabled = detail != null && detail.streams.isNotEmpty(),
        link = pageUrl.takeIf { it.isNotEmpty() }?.let { DetailLink("在浏览器打开", it) },
        meta = DetailMeta(age = "R18".takeIf { post.adult }, release = date.ifEmpty { null }),
        actions = {
            val fav = browse.isFavorite(post)
            ActionPill(
                if (fav) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                "收藏",
                fav,
            ) { browse.toggleFavorite(post) }
        },
        moreAction = {
            Box {
                MorePill { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("在浏览器打开") }, { menu = false; runCatching { uriHandler.openUri(pageUrl) } })
                    detail?.downloadUrl?.let { link ->
                        DropdownMenuItem({ Text("打开下载页") }, { menu = false; runCatching { uriHandler.openUri(link) } })
                    }
                }
            }
        },
        people = buildList {
            (detail?.language ?: post.language)?.let { lang ->
                add(DetailChip(lang, "language") {
                    search(SiteQuery.Term(if (lang == "中文配音") "category/chinese" else "category/中文字幕", lang))
                })
            }
            circles.forEach { c -> add(DetailChip(c.name, "circle") { search(c.query) }) }
            voices.forEach { v -> add(DetailChip(v.name, "va") { search(v.query) }) }
            series.forEach { s -> add(DetailChip("系列 ${s.name}", "series") { search(s.query) }) }
        },
        tags = detail?.tags.orEmpty().map { t -> DetailChip(t.name) { search(t.query) } },
        illust = DetailIllust(
            names = illustrators.map { it.name },
            onName = { name -> illustrators.firstOrNull { it.name == name }?.let { search(it.query) } },
            images = images,
        ),
    ) {
        detail?.description?.takeIf { it.isNotBlank() }?.let { description ->
            item(key = "description", contentType = "description") {
                Text(
                    description,
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        when {
            browse.challenge != null -> item(key = "challenge", contentType = "challenge") { ChallengeHint(onVerify) }
            detailState.error != null -> item(key = "error", contentType = "error") {
                DetailErrorRetry(detailState.error.orEmpty()) { browse.reloadDetail(post.key) }
            }
            detail == null -> Unit
            detail.streams.isEmpty() -> item(key = "empty", contentType = "empty") { DetailEmptyHint("这部作品没有可播放的音频") }
            // 多个音频文件：音频目录，点哪轨从哪轨播
            detail.streams.size > 1 -> {
                trackGroups(
                    listOf(
                        TrackGroup(key = "streams", title = "音频 · ${detail.streams.size}", collapsible = false) {
                            items(detail.streams.size, key = { detail.streams[it].url }, contentType = { "stream" }) { index ->
                                val stream = detail.streams[index]
                                TrackRow(
                                    title = stream.label,
                                    subtitle = null,
                                    state = TrackState.Normal,
                                    number = index + 1,
                                    onClick = { online.playSite(browse.site.key, post, detail, chinese = browse.chineseTitle, startIndex = index) },
                                )
                            }
                        },
                    ),
                    chapterGroups,
                )
            }
            // 一个音频文件带章节：点章节从该处开始播
            detail.streams.size == 1 && detail.chapters.isNotEmpty() -> {
                trackGroups(
                    listOf(
                        TrackGroup(
                            key = "chapters", title = "章节 · ${detail.chapters.size}", collapsible = false,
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
            Icons.Rounded.Translate, "翻译", Modifier.size(18.dp),
            tint = if (browse.chineseTitle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ChapterRow(chapter: JpChapter, chinese: Boolean = false, onClick: () -> Unit) {
    var menu by remember(chapter.startSeconds, chapter.title) { mutableStateOf(false) }
    var menuOffset by remember(chapter.startSeconds, chapter.title) {
        mutableStateOf(androidx.compose.ui.geometry.Offset.Zero)
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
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
            onLongClick = { offset -> menuOffset = offset; menu = true },
            onClick = onClick,
        )
        DropdownMenu(
            menu, { menu = false },
            offset = with(density) { androidx.compose.ui.unit.DpOffset(menuOffset.x.toDp(), menuOffset.y.toDp()) },
        ) {
            DropdownMenuItem(
                { Text("从此处播放") },
                { menu = false; onClick() },
                leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) },
            )
            DropdownMenuItem(
                { Text("查看全名") },
                { menu = false; fullName = true },
                leadingIcon = { Icon(Icons.Rounded.Info, null) },
            )
        }
    }
    if (fullName) {
        AlertDialog(
            onDismissRequest = { fullName = false },
            title = { Text("章节全名") },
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
            confirmButton = { TextButton(onClick = { fullName = false }) { Text("关闭") } },
        )
    }
}

/**
 * 站点页签条之外那一行（没有分页的页签条）要不要显示：
 * 历史页有“清空历史”；分类页（词条）有分类名；收藏页没有可放的东西，不显示。
 */
internal fun siteStripShown(shelf: String, isTerm: Boolean): Boolean =
    if (shelf != "home") shelf == "history" else isTerm
