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
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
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
import androidx.compose.ui.Modifier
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
import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.data.JapaneseClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 在线页里按网页抓取的站点（japaneseasmr、asmr18.fans…）：分区根，快捷小分区页内切换。 */
@Composable
internal fun SiteHost(online: OnlineViewModel, browse: SiteBrowse, navigator: Navigator, onSettings: () -> Unit) {
    var verifying by remember { mutableStateOf(false) }
    // 分区根与小分区不注册返回拦截：系统返回直接退出
    SiteList(online, browse, browse.rootList, searching = false, initialText = "", navigator, onSettings) { verifying = true }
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
        ChallengeDialog(url, online.japaneseUserAgent(), onPassed = { verifying = false; list.challenge = null; list.more() }, onClose = { verifying = false })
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

    var account by remember { mutableStateOf(false) }
    val collapse = rememberCollapsingHeaderState()
    val scrollTop = rememberScrollTop(collapse) { list.grid }
    // 站点页签官方 PrimaryTabRow + HorizontalPager 联动，同步接线共用一套；
    // 数据只有一份，滑动停稳到哪页才加载哪页（settled），相邻页滑动中为空白
    val siteTabsAll = browse.site.tabs
    val pagerState = rememberSyncedPagerState(
        initialPage = siteTabsAll.indexOf(list.tab),
        pageCount = siteTabsAll.size,
        selectedIndex = siteTabsAll.indexOf(list.tab),
        enabled = (searching || browse.shelf == "home") && list.query !is SiteQuery.Term,
        settled = true,
    ) { siteTabsAll.getOrNull(it)?.let { target -> if (searching) list.show(tab = target) else browse.show(tab = target) } }
    TracePager("站点页签", pagerState)
    if (account) AccountSheet(online) { account = false }
    CollapsingListPage(collapse, { list.grid }, header = {
        Header(
            browse.site.name,
            sources = online,
            navigator = navigator,
            actions = {
                HeaderActions(
                    busy = list.loading && list.items.isNotEmpty(),
                    searching = searching,
                    onSearch = {
                        // 根部打开搜索是叠搜索下钻目的地，搜索页关闭就是弹栈回上一层
                        if (searching) navigator.popTop() else navigator.pushSiteSearch(browse.site.key)
                    },
                    onSettings = onSettings,
                    online = online,
                    navigator = navigator,
                ) { account = true }
            },
        ) {
            if (searching) SearchField(text, focus = text.isEmpty(), hint = browse.site.searchHint) {
                text = it
                typed = true
            }
            ShortcutRow(
                listOf(
                    // 小分区同级页内切换、无转场；搜索下钻页点卡片弹回分区根再切换
                    Tile("发现", Icons.Outlined.Explore, ShortcutShapes.discover) {
                        browse.show(SiteQuery.Home); if (searching) navigator.popToPartitionRoot(browse.site.key)
                    },
                    Tile("收藏", Icons.Outlined.FavoriteBorder, ShortcutShapes.progress) {
                        browse.showShelf("favorites"); if (searching) navigator.popToPartitionRoot(browse.site.key)
                    },
                    Tile("历史", Icons.Outlined.History, ShortcutShapes.history) {
                        browse.showShelf("history"); if (searching) navigator.popToPartitionRoot(browse.site.key)
                    },
                ),
                Modifier.collapsingHeader(collapse),
            )
            val q = list.query
            if ((searching || browse.shelf == "home") && q !is SiteQuery.Term) {
                SonaTabsRow(siteTabsAll.map { it.label }, pagerState, onReselect = scrollTop)
            } else LazyRow(
                Modifier.height(52.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    browse.shelf != "home" -> {
                        item { SonaTab("‹ 发现", false) { browse.show(SiteQuery.Home) } }
                        if (browse.shelf == "history") item { SonaTab("清空历史", false) { browse.clearHistory() } }
                        else item { SonaTab("我的收藏", true) { scrollTop() } }
                    }
                    q is SiteQuery.Term -> {
                        // 分类搜索是下钻目的地：返回弹栈回详情/根部，这里只显示分类名
                        item { SonaTab(q.label, true) { scrollTop() } }
                    }
                    else -> Unit
                }
            }
        }
    }, content = {
        // 站点页签内容官方 HorizontalPager：收藏/历史/词条态不分页，搜索态不滑切
        if ((searching || browse.shelf == "home") && list.query !is SiteQuery.Term && siteTabsAll.size > 1) {
            androidx.compose.foundation.pager.HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                userScrollEnabled = list.query !is SiteQuery.Search,
                beyondViewportPageCount = 0,
            ) { page ->
                if (page == siteTabsAll.indexOf(list.tab)) SiteGrid(browse, list, navigator, onVerify)
                else Box(Modifier.fillMaxSize())
            }
        } else {
            SiteGrid(browse, list, navigator, onVerify)
        }
    })
}

@Composable
private fun SiteGrid(browse: SiteBrowse, list: SiteListState, navigator: Navigator, onVerify: () -> Unit) {
    val state = list.grid
    val nearEnd by remember { derivedStateOf { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.items.size - 6 } }
    LaunchedEffect(nearEnd, list.items.size) { if (nearEnd && list.items.isNotEmpty()) list.more() }
    // 预加载：可见区及接下来几个作品提前取详情+封面，停稳 300ms 才发，快速滑动不堆过期请求
    val visibleRange by remember {
        derivedStateOf {
            val info = state.layoutInfo.visibleItemsInfo
            (info.firstOrNull()?.index ?: 0) to (info.lastOrNull()?.index ?: 0)
        }
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(visibleRange, list.items.size) {
        delay(300)
        val from = visibleRange.first.coerceAtLeast(0)
        val to = (visibleRange.second + 6).coerceAtMost(list.items.lastIndex)
        if (from > to) return@LaunchedEffect
        val posts = list.items.subList(from, to + 1).toList()
        browse.prefetch(posts)
        val loader = coil3.SingletonImageLoader.get(context)
        posts.forEach { p ->
            p.cover?.let { loader.enqueue(coil3.request.ImageRequest.Builder(context).data(it).build()) }
        }
    }
    WorkLazyGrid(state = state) {
        items(list.items, key = { it.key }, contentType = { "work" }) { post ->
            WorkCard(
                cover = post.cover,
                title = post.title,
                subtitle = (post.circle ?: post.date.takeIf { it.isNotEmpty() }).orEmpty(),
                trailingSubtitle = post.cv,
                modifier = Modifier.animateItem(),
                onClick = { browse.open(post); navigator.openSiteWork(browse.site.key, post.key) },
            ) {
                if (post.adult) CoverTag("R18", Modifier.align(Alignment.TopStart).padding(8.dp))
                post.code?.let { CoverTag(it, Modifier.align(Alignment.BottomStart).padding(8.dp)) }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }, contentType = "footer") {
            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), Alignment.Center) {
                when {
                    list.challenge != null -> ChallengeHint(onVerify)
                    list.error != null -> ErrorRetry(list.error.orEmpty(), list::more)
                    list.loading -> LoadingIndicator(Modifier.size(40.dp))
                    list.items.isEmpty() -> Text(
                        when (browse.shelf) {
                            "favorites" -> "还没有收藏，在作品页点爱心就会出现在这里"
                            "history" -> "还没有看过的作品，打开过的作品会记在这里"
                            else -> "没有找到作品"
                        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    !list.hasNext -> Text("没有更多了", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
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
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.statusBarsPadding()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClose) { Icon(Icons.Outlined.Close, "关闭") }
                    Text("通过验证后会自动返回", style = MaterialTheme.typography.titleMedium)
                }
                AndroidView(
                    factory = { context ->
                        var done = false
                        WebView(context).apply {
                            @Suppress("SetJavaScriptEnabled")
                            settings.javaScriptEnabled = true
                            settings.userAgentString = userAgent
                            webViewClient = object : WebViewClient() {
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
                    modifier = Modifier.fillMaxSize(),
                    onRelease = { it.destroy() },
                )
            }
        }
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
    fun search(query: SiteQuery) {
        when (query) {
            is SiteQuery.Search -> navigator.pushSiteSearch(browse.site.key, text = query.text)
            is SiteQuery.Term -> navigator.pushSiteSearch(browse.site.key, termPath = query.path, termLabel = query.label)
            SiteQuery.Home -> Unit
        }
    }
    val pageUrl = detail?.pageUrl ?: post.url

    Page(
        post.code ?: browse.site.name,
        onBack = { navigator.popTop() },
        actions = {
            val fav = browse.isFavorite(post)
            IconButton({ browse.toggleFavorite(post) }, IconButtonDefaults.shapes()) {
                if (fav) Icon(Icons.Rounded.Favorite, "取消收藏", tint = MaterialTheme.colorScheme.primary)
                else Icon(Icons.Outlined.FavoriteBorder, "收藏")
            }
            Box {
                IconButton({ menu = true }, IconButtonDefaults.shapes()) { Icon(Icons.Rounded.MoreVert, "作品选项") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("在浏览器打开") }, { menu = false; runCatching { uriHandler.openUri(pageUrl) } })
                    detail?.downloadUrl?.let { link ->
                        DropdownMenuItem({ Text("打开下载页") }, { menu = false; runCatching { uriHandler.openUri(link) } })
                    }
                }
            }
        },
    ) {
        item {
            DetailCover(detail?.cover ?: post.cover, Modifier.fillMaxWidth().padding(top = 4.dp))
        }
        item {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(detail?.title?.ifEmpty { null } ?: post.title, style = MaterialTheme.typography.titleMedium)
                val date = detail?.date?.ifEmpty { null } ?: post.date
                if (date.isNotEmpty()) {
                    Text(date, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // 详情没回来之前，先用列表里的社团、声优撑着
                val circles = detail?.circles ?: listOfNotNull(post.circle?.let { SiteTerm(it, SiteQuery.Search(it)) })
                val voices = detail?.voices
                    ?: post.cv?.split(Regex("""\s*[,，、]\s*""")).orEmpty().filter { it.isNotBlank() }.map { SiteTerm(it, SiteQuery.Search(it)) }
                val series = detail?.series.orEmpty()
                if (circles.isNotEmpty() || voices.isNotEmpty() || series.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        circles.forEach { c -> Pill(c.name, kindContainer("circle"), icon = kindIcon("circle")) { search(c.query) } }
                        voices.forEach { v -> Pill(v.name, kindContainer("va"), icon = kindIcon("va")) { search(v.query) } }
                        series.forEach { s -> Pill("系列 ${s.name}", kindContainer("series"), icon = kindIcon("series")) { search(s.query) } }
                    }
                }
                if (detail != null && detail.streams.isNotEmpty()) {
                    Button({ online.playSite(browse.site.key, post, detail) }, shapes = ButtonDefaults.shapes()) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp))
                        Text("播放", Modifier.padding(start = 6.dp))
                    }
                }
                if (detail != null && detail.tags.isNotEmpty()) {
                    DetailSection("标签") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            detail.tags.forEach { t -> Pill(t.name) { search(t.query) } }
                        }
                    }
                }
                val images = detail?.images.orEmpty().filter { it != detail?.cover }
                val illustrators = detail?.illustrators.orEmpty()
                if (images.isNotEmpty() || illustrators.isNotEmpty()) {
                    var viewer by remember(post.key) { mutableStateOf<Int?>(null) }
                    IllustSection(
                        if (images.isEmpty()) "插画" else "插画 · ${images.size}",
                        illustrators.map { it.name },
                        { name -> illustrators.firstOrNull { it.name == name }?.let { search(it.query) } },
                    ) { if (images.isNotEmpty()) ImageStrip(images) { viewer = it } }
                    viewer?.let { ImageViewer(images, it) { viewer = null } }
                }
            }
        }
        when {
            browse.challenge != null -> item { ChallengeHint(onVerify) }
            detailState.error != null -> item {
                Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Hint(detailState.error.orEmpty())
                    Button({ browse.reloadDetail(post.key) }, shapes = ButtonDefaults.shapes()) { Text("重试") }
                }
            }
            detail == null -> Unit
            detail.streams.isEmpty() -> item { Hint("这部作品没有可播放的音频") }
            // 一个音频文件带章节：点章节从该处开始播
            detail.streams.size == 1 && detail.chapters.isNotEmpty() -> {
                item { Text("章节 · ${detail.chapters.size}", Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall) }
                items(detail.chapters) { chapter -> ChapterRow(chapter) { online.playSite(browse.site.key, post, detail, chapter.startSeconds) } }
            }
        }
    }
}

@Composable
private fun ChapterRow(chapter: JpChapter, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            TextRules.time(chapter.startSeconds * 1000L),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(chapter.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
