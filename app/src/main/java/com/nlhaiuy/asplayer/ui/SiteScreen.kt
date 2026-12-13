@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nlhaiuy.asplayer.ui

import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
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
import androidx.compose.material3.MaterialShapes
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
import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.data.JapaneseClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 在线页里按网页抓取的站点（japaneseasmr、asmr18.fans…）：首页分栏、搜索、作品页与播放。 */
@Composable
internal fun SiteHost(online: OnlineViewModel, browse: SiteBrowse, navigator: Navigator, onSettings: () -> Unit) {
    var verifying by remember { mutableStateOf(false) }
    BackHandler(enabled = browse.query != SiteQuery.Home || browse.shelf != "home") { browse.show(SiteQuery.Home) }
    SiteList(online, browse, navigator, onSettings) { verifying = true }
    val url = browse.challenge
    if (verifying && url != null) {
        ChallengeDialog(url, online.japaneseUserAgent(), onPassed = { verifying = false; browse.retryAfterChallenge() }, onClose = { verifying = false })
    }
}

/** 网页站点作品详情目的地：按 postKey 加载，数据不匹配才打开。 */
@Composable
internal fun SiteWorkHost(online: OnlineViewModel, navigator: Navigator, site: String, postKey: String) {
    val browse = online.browse(site) ?: return
    var verifying by remember { mutableStateOf(false) }
    LaunchedEffect(site, postKey) {
        if (browse.post?.key != postKey) {
            val post = (browse.items + browse.favorites + browse.history).firstOrNull { it.key == postKey }
            if (post != null) browse.open(post)
        }
    }
    val post = browse.post?.takeIf { it.key == postKey }
    if (post != null) SiteWork(online, browse, post, navigator) { verifying = true }
    val url = browse.challenge
    if (verifying && url != null) {
        ChallengeDialog(url, online.japaneseUserAgent(), onPassed = { verifying = false; browse.retryAfterChallenge() }, onClose = { verifying = false })
    }
}

@Composable
private fun SiteList(online: OnlineViewModel, browse: SiteBrowse, navigator: Navigator, onSettings: () -> Unit, onVerify: () -> Unit) {
    var searching by remember { mutableStateOf(browse.query is SiteQuery.Search) }
    var text by remember { mutableStateOf((browse.query as? SiteQuery.Search)?.text.orEmpty()) }
    // 只在用户真的输入后才去搜，打开搜索框本身不改变当前列表
    var typed by remember { mutableStateOf(false) }
    LaunchedEffect(text) {
        if (!typed) return@LaunchedEffect
        delay(450)
        val query = if (text.isBlank()) SiteQuery.Home else SiteQuery.Search(text.trim())
        if (query != browse.query) browse.show(query = query)
    }
    // 从作品页点标签、社团、声优回来时，输入框跟着当前的搜索词
    LaunchedEffect(browse.query) {
        val q = browse.query
        if (q !is SiteQuery.Search) {
            if (!typed) text = ""
        } else if (!typed) {
            text = q.text
            searching = true
        }
    }

    var account by remember { mutableStateOf(false) }
    val collapse = rememberCollapsingHeaderState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun scrollTop() { collapse.open(); scope.launch { browse.grid.animateScrollToItem(0) } }
    // 站点页签官方 PrimaryTabRow + HorizontalPager 联动，与发现/进度/音声库同一套；
    // 数据只有一份，滑动停稳到哪页才加载哪页（settledPage），相邻页滑动中为空白
    val siteTabsAll = browse.site.tabs
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(
        initialPage = siteTabsAll.indexOf(browse.tab).coerceAtLeast(0),
        pageCount = { siteTabsAll.size },
    )
    TracePager("站点页签", pagerState)
    LaunchedEffect(pagerState.settledPage) {
        val target = siteTabsAll.getOrNull(pagerState.settledPage) ?: return@LaunchedEffect
        if (browse.shelf == "home" && browse.query !is SiteQuery.Term && target != browse.tab) {
            browse.show(tab = target)
        }
    }
    LaunchedEffect(browse.tab) {
        val target = siteTabsAll.indexOf(browse.tab)
        if (target >= 0 && target != pagerState.currentPage && !pagerState.isScrollInProgress) {
            pagerState.animateScrollToPage(target)
        }
    }
    if (account) AccountSheet(online) { account = false }
    Column(Modifier.fillMaxSize().nestedScroll(collapse.connection)) {
        Header(
            browse.site.name,
            sources = online,
            navigator = navigator,
            actions = {
                if (browse.loading && browse.items.isNotEmpty()) LoadingIndicator(Modifier.size(32.dp))
                androidx.compose.material3.ButtonGroup(overflowIndicator = {}) {
                    iconItem({
                        if (searching && browse.query is SiteQuery.Search) browse.show(query = SiteQuery.Home)
                        searching = !searching
                        text = ""
                        typed = false
                    }) {
                        if (searching) Icon(Icons.Outlined.Close, "关闭搜索") else Icon(Icons.Outlined.Search, "搜索")
                    }
                    iconItem(onSettings) { Icon(Icons.Outlined.Settings, "设置") }
                    accountItem(online, navigator) { account = true }
                }
            },
        ) {
            if (searching) SearchField(text, focus = text.isEmpty(), hint = browse.site.searchHint) {
                text = it
                typed = true
            }
            ShortcutRow(
                listOf(
                    Tile("发现", Icons.Outlined.Explore, MaterialShapes.Clover4Leaf) { browse.show(SiteQuery.Home) },
                    Tile("收藏", Icons.Outlined.FavoriteBorder, MaterialShapes.Square) { browse.showShelf("favorites") },
                    Tile("历史", Icons.Outlined.History, MaterialShapes.Cookie6Sided) { browse.showShelf("history") },
                ),
                Modifier.collapsingHeader(collapse),
            )
            val q = browse.query
            if (browse.shelf == "home" && q !is SiteQuery.Term) {
                Box(Modifier.height(52.dp), contentAlignment = Alignment.CenterStart) {
                    SonaTabs(
                        siteTabsAll.map { it.label },
                        pagerState,
                        Modifier.padding(horizontal = 12.dp),
                    ) { scrollTop() }
                }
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
                        item { SonaTab("‹ 全部", false) { browse.show(SiteQuery.Home) } }
                        item { SonaTab(q.label, true) { scrollTop() } }
                    }
                    else -> Unit
                }
            }
        }
        // 与在线页统一：内容区常驻折叠拖拽，空列表时上滑也能收起快捷卡片
        Box(Modifier.weight(1f).fillMaxWidth().collapsingHeaderDrag(collapse) { browse.grid }) {
        // 站点页签内容官方 HorizontalPager：收藏/历史/词条态不分页，搜索态不滑切
        if (browse.shelf == "home" && browse.query !is SiteQuery.Term && siteTabsAll.size > 1) {
            androidx.compose.foundation.pager.HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                userScrollEnabled = browse.query !is SiteQuery.Search,
                beyondViewportPageCount = 0,
            ) { page ->
                if (page == siteTabsAll.indexOf(browse.tab)) SiteGrid(browse, navigator, onVerify)
                else Box(Modifier.fillMaxSize())
            }
        } else {
            SiteGrid(browse, navigator, onVerify)
        }
        }
    }
}

@Composable
private fun SiteGrid(browse: SiteBrowse, navigator: Navigator, onVerify: () -> Unit) {
    val state = browse.grid
    val nearEnd by remember { derivedStateOf { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= browse.items.size - 6 } }
    LaunchedEffect(nearEnd, browse.items.size) { if (nearEnd && browse.items.isNotEmpty()) browse.more() }
    // 预加载：可见区及接下来几个作品提前取详情+封面，停稳 300ms 才发，快速滑动不堆过期请求
    val visibleRange by remember {
        derivedStateOf {
            val info = state.layoutInfo.visibleItemsInfo
            (info.firstOrNull()?.index ?: 0) to (info.lastOrNull()?.index ?: 0)
        }
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(visibleRange, browse.items.size) {
        delay(300)
        val from = visibleRange.first.coerceAtLeast(0)
        val to = (visibleRange.second + 6).coerceAtMost(browse.items.lastIndex)
        if (from > to) return@LaunchedEffect
        val posts = browse.items.subList(from, to + 1).toList()
        browse.prefetch(posts)
        val loader = coil3.SingletonImageLoader.get(context)
        posts.forEach { p ->
            p.cover?.let { loader.enqueue(coil3.request.ImageRequest.Builder(context).data(it).build()) }
        }
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(156.dp),
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = LocalBottomInset.current + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(browse.items, key = { it.key }, contentType = { "work" }) { post ->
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
                    browse.challenge != null -> ChallengeHint(onVerify)
                    browse.error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(browse.error.orEmpty(), color = MaterialTheme.colorScheme.error)
                        TextButton(browse::more, ButtonDefaults.shapes()) { Text("重试") }
                    }
                    browse.loading -> LoadingIndicator(Modifier.size(40.dp))
                    browse.items.isEmpty() -> Text(
                        when (browse.shelf) {
                            "favorites" -> "还没有收藏，在作品页点爱心就会出现在这里"
                            "history" -> "还没有看过的作品，打开过的作品会记在这里"
                            else -> "没有找到作品"
                        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    !browse.hasNext -> Text("没有更多了", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
private fun SiteWork(online: OnlineViewModel, browse: SiteBrowse, post: SitePost, navigator: Navigator, onVerify: () -> Unit) {
    val detail = browse.detail
    val uriHandler = LocalUriHandler.current
    var menu by remember { mutableStateOf(false) }
    val pageUrl = detail?.pageUrl ?: post.url

    Page(
        post.code ?: browse.site.name,
        onBack = { navigator.popTop(); browse.close() },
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
                        circles.forEach { c -> Pill(c.name, kindContainer("circle"), icon = kindIcon("circle")) { browse.show(query = c.query) } }
                        voices.forEach { v -> Pill(v.name, kindContainer("va"), icon = kindIcon("va")) { browse.show(query = v.query) } }
                        series.forEach { s -> Pill("系列 ${s.name}", kindContainer("series"), icon = kindIcon("series")) { browse.show(query = s.query) } }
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
                            detail.tags.forEach { t -> Pill(t.name) { browse.show(query = t.query) } }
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
                        { name -> illustrators.firstOrNull { it.name == name }?.let { browse.show(query = it.query) } },
                    ) { if (images.isNotEmpty()) ImageStrip(images) { viewer = it } }
                    viewer?.let { ImageViewer(images, it) { viewer = null } }
                }
            }
        }
        when {
            browse.challenge != null -> item { ChallengeHint(onVerify) }
            browse.detailError != null -> item {
                Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Hint(browse.detailError.orEmpty())
                    Button(browse::reloadDetail, shapes = ButtonDefaults.shapes()) { Text("重试") }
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
