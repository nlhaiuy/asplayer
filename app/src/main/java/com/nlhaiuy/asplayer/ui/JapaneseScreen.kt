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
import androidx.compose.material.icons.outlined.Close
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
import com.nlhaiuy.asplayer.PlayerViewModel
import com.nlhaiuy.asplayer.core.JpChapter
import com.nlhaiuy.asplayer.core.JpDetail
import com.nlhaiuy.asplayer.core.JpPost
import com.nlhaiuy.asplayer.core.JpQuery
import com.nlhaiuy.asplayer.core.JpSort
import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.data.JapaneseClient
import kotlinx.coroutines.delay

/** 在线页的 japaneseasmr.com 站点：最新/热门、搜索、作品页与播放。 */
@Composable
internal fun JapaneseHost(model: PlayerViewModel, onSettings: () -> Unit) {
    val jp = model.jp
    var verifying by remember { mutableStateOf(false) }
    BackHandler(enabled = jp.post != null) { jp.close() }
    BackHandler(enabled = jp.post == null && jp.query != JpQuery.Latest) { jp.show(JpQuery.Latest) }
    val post = jp.post
    if (post != null) JapaneseWork(model, post) { verifying = true } else JapaneseList(model, onSettings) { verifying = true }
    val url = jp.challenge
    if (verifying && url != null) {
        ChallengeDialog(url, onPassed = { verifying = false; jp.retryAfterChallenge() }, onClose = { verifying = false })
    }
}

@Composable
private fun JapaneseList(model: PlayerViewModel, onSettings: () -> Unit, onVerify: () -> Unit) {
    val jp = model.jp
    var searching by remember { mutableStateOf(jp.query is JpQuery.Search) }
    var text by remember { mutableStateOf((jp.query as? JpQuery.Search)?.text.orEmpty()) }
    // 只在用户真的输入后才去搜，打开搜索框本身不改变当前列表
    var typed by remember { mutableStateOf(false) }
    LaunchedEffect(text) {
        if (!typed) return@LaunchedEffect
        delay(450)
        val query = if (text.isBlank()) JpQuery.Latest else JpQuery.Search(text.trim())
        if (query != jp.query) jp.show(query = query)
    }
    // 从作品页点标签、社团、声优回来时，输入框跟着当前的搜索词
    LaunchedEffect(jp.query) {
        if (jp.query !is JpQuery.Search) {
            if (!typed) text = ""
        } else if (!typed) {
            text = (jp.query as JpQuery.Search).text
            searching = true
        }
    }

    Column(Modifier.fillMaxSize()) {
        Header(
            "japaneseasmr",
            onTitleClick = { model.switchOnline(false) },
            actions = {
                if (jp.loading && jp.items.isNotEmpty()) LoadingIndicator(Modifier.size(32.dp))
                androidx.compose.material3.ButtonGroup(overflowIndicator = {}) {
                    iconItem({
                        if (searching && jp.query is JpQuery.Search) jp.show(query = JpQuery.Latest)
                        searching = !searching
                        text = ""
                        typed = false
                    }) {
                        if (searching) Icon(Icons.Outlined.Close, "关闭搜索") else Icon(Icons.Outlined.Search, "搜索")
                    }
                    iconItem({ model.switchSite("asmr") }) { Icon(Icons.Outlined.Public, "切换到 asmr.one") }
                    iconItem(onSettings) { Icon(Icons.Outlined.Settings, "设置") }
                }
            },
        ) {
            if (searching) SearchField(text, focus = text.isEmpty(), hint = "标题、RJ 号、社团、声优、标签") {
                text = it
                typed = true
            }
            LazyRow(
                Modifier.height(52.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (val q = jp.query) {
                    is JpQuery.Tag -> {
                        item { SonaTab("‹ 全部", false) { jp.show(JpQuery.Latest) } }
                        item { SonaTab("标签 · ${q.label}", true) {} }
                    }
                    is JpQuery.Category -> {
                        item { SonaTab("‹ 全部", false) { jp.show(JpQuery.Latest) } }
                        item { SonaTab("分类 · ${q.slug}", true) {} }
                    }
                    else -> items(JpSort.entries) { s -> SonaTab(s.label, jp.sort == s) { jp.show(sort = s) } }
                }
            }
        }
        JapaneseGrid(model, onVerify)
    }
}

@Composable
private fun JapaneseGrid(model: PlayerViewModel, onVerify: () -> Unit) {
    val jp = model.jp
    val state = jp.grid
    val nearEnd by remember { derivedStateOf { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= jp.items.size - 6 } }
    LaunchedEffect(nearEnd, jp.items.size) { if (nearEnd && jp.items.isNotEmpty()) jp.more() }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(156.dp),
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = LocalBottomInset.current + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(jp.items, key = { it.id }) { post ->
            Column(Modifier.clickable { jp.open(post) }) {
                Box {
                    Cover(post.cover, Modifier.fillMaxWidth().aspectRatio(4f / 3f), corner = 20.dp)
                    if (post.nsfw) CoverTag("R18", Modifier.align(Alignment.TopStart).padding(8.dp))
                    post.rjCode?.let { CoverTag(it, Modifier.align(Alignment.BottomStart).padding(8.dp)) }
                }
                Text(post.title, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    post.cv ?: post.circle.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), Alignment.Center) {
                when {
                    jp.challenge != null -> ChallengeHint(onVerify)
                    jp.error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(jp.error.orEmpty(), color = MaterialTheme.colorScheme.error)
                        TextButton(jp::more, ButtonDefaults.shapes()) { Text("重试") }
                    }
                    jp.loading -> LoadingIndicator(Modifier.size(40.dp))
                    jp.items.isEmpty() -> Text("没有找到作品", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    !jp.hasNext -> Text("没有更多了", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
private fun ChallengeDialog(address: String, onPassed: () -> Unit, onClose: () -> Unit) {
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
                            settings.userAgentString = JapaneseClient.userAgent()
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JapaneseWork(model: PlayerViewModel, post: JpPost, onVerify: () -> Unit) {
    val jp = model.jp
    val detail = jp.detail
    val uriHandler = LocalUriHandler.current
    var menu by remember { mutableStateOf(false) }
    val pageUrl = "${com.nlhaiuy.asplayer.core.Japanese.BASE}/${post.id}/"
    // 圈子、声优用站内搜索，标签用标签页
    fun search(text: String) = jp.show(query = JpQuery.Search(text))

    Page(
        post.rjCode ?: "japaneseasmr",
        onBack = jp::close,
        actions = {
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
            Cover(detail?.cover ?: post.cover, Modifier.fillMaxWidth().padding(top = 4.dp).aspectRatio(16f / 10f), corner = 20.dp, scale = ContentScale.Fit)
        }
        item {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(detail?.title?.ifEmpty { null } ?: post.title, style = MaterialTheme.typography.titleMedium)
                if (post.date.isNotEmpty()) {
                    Text(post.date, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val circle = detail?.circle ?: post.circle
                val voices = (detail?.cv ?: post.cv)?.split(Regex("""\s*[,，、]\s*""")).orEmpty().filter { it.isNotBlank() }
                if (circle != null || voices.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        circle?.let { c -> Pill(c, kindContainer("circle")) { search(c) } }
                        voices.forEach { v -> Pill(v, kindContainer("va")) { search(v) } }
                    }
                }
                if (detail != null && detail.streams.isNotEmpty()) {
                    Button({ model.playJapanese(detail) }, shapes = ButtonDefaults.shapes()) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp))
                        Text("播放", Modifier.padding(start = 6.dp))
                    }
                }
                if (detail != null && detail.tags.isNotEmpty()) {
                    DetailSection("标签") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            detail.tags.forEach { t -> Pill(t.name) { jp.show(query = JpQuery.Tag(t.slug, t.name)) } }
                        }
                    }
                }
                val images = detail?.images.orEmpty().filter { it != detail?.cover }
                if (images.isNotEmpty()) {
                    var viewer by remember(post.id) { mutableStateOf<Int?>(null) }
                    DetailSection("插图 · ${images.size}") { ImageStrip(images) { viewer = it } }
                    viewer?.let { ImageViewer(images, it) { viewer = null } }
                }
            }
        }
        when {
            jp.challenge != null -> item { ChallengeHint(onVerify) }
            jp.detailError != null -> item {
                Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Hint(jp.detailError.orEmpty())
                    Button(jp::reloadDetail, shapes = ButtonDefaults.shapes()) { Text("重试") }
                }
            }
            detail == null -> item { Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { LoadingIndicator() } }
            detail.streams.isEmpty() -> item { Hint("这部作品没有可播放的音频") }
            // 一个音频文件带章节：点章节从该处开始播
            detail.streams.size == 1 && detail.chapters.isNotEmpty() -> {
                item { Text("章节 · ${detail.chapters.size}", Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall) }
                items(detail.chapters) { chapter -> ChapterRow(chapter) { model.playJapanese(detail, chapter.startSeconds) } }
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
