package com.nlhaiuy.asplayer.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nlhaiuy.asplayer.LibraryViewModel
import com.nlhaiuy.asplayer.OnlineViewModel
import com.nlhaiuy.asplayer.PlaybackViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.WorkItem
import com.nlhaiuy.asplayer.core.Extra
import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.core.WorkCode

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun WorkScreen(library: LibraryViewModel, online: OnlineViewModel, playback: PlaybackViewModel, entry: WorkItem, navigator: Navigator) {
    val onlineState by online.uiState.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val info = entry.info
    val uriHandler = LocalUriHandler.current
    var menu by remember { mutableStateOf(false) }
    var binding by remember { mutableStateOf(false) }
    var image by remember { mutableStateOf<Int?>(null) }
    var document by remember { mutableStateOf<Extra?>(null) }
    var fullIntro by remember(entry.key) { mutableStateOf(false) }
    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) library.setCover(entry, it)
    }
    val onlineInfo = entry.code != null && libraryState.settings.onlineInfo
    val folders = remember(entry.work) { entry.work.tracks.groupBy { it.folderPath }.toList() }
    // 目录默认折叠
    val opened = remember(entry.key) { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }

    fun search(text: String) { library.setQuery(text); navigator.openLibrarySearch(text) }

    Page(
        entry.code ?: "作品",
        onBack = { library.closeWork(); navigator.closeWork() },
        actions = {
            val fav = entry.key in libraryState.localFavorites
            IconButton({ library.toggleLocalFavorite(entry.key) }, IconButtonDefaults.shapes()) {
                if (fav) Icon(Icons.Rounded.Favorite, "取消收藏", tint = MaterialTheme.colorScheme.primary)
                else Icon(Icons.Outlined.FavoriteBorder, "收藏")
            }
            Box {
                IconButton({ menu = true }, IconButtonDefaults.shapes()) { Icon(Icons.Rounded.MoreVert, "作品选项") }
                DropdownMenu(menu, { menu = false }) {
                    entry.code?.let { code ->
                        DropdownMenuItem(
                            { Text("在 asmr.one 打开") },
                            { menu = false; runCatching { uriHandler.openUri("https://asmr.one/work/$code") } },
                        )
                        DropdownMenuItem(
                            { Text("在 DLsite 打开") },
                            { menu = false; runCatching { uriHandler.openUri(WorkCode.pageUrl(code)) } },
                        )
                    }
                    DropdownMenuItem({ Text("更换封面") }, { menu = false; pickCover.launch(arrayOf("image/*")) })
                    if (entry.customCover) {
                        DropdownMenuItem({ Text("恢复默认封面") }, { menu = false; library.setCover(entry, null) })
                    }
                    DropdownMenuItem({ Text("指定 RJ 号") }, { menu = false; binding = true })
                }
            }
        },
        onRefresh = if (onlineInfo) ({ library.refreshInfo(entry) }) else null,
        refreshing = libraryState.fetching,
    ) {
        item {
            DetailCover(entry.cover, Modifier.fillMaxWidth().padding(top = 4.dp))
        }
        item {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(entry.title, Modifier.weight(1f).padding(top = 2.dp).copyable(entry.title), style = MaterialTheme.typography.titleMedium)
                    entry.code?.let { code ->
                        IconButton({ runCatching { uriHandler.openUri(WorkCode.pageUrl(code)) } }, IconButtonDefaults.shapes(), Modifier.size(32.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, "在 DLsite 打开", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                val facts = listOfNotNull(
                    info?.releaseDate,
                    info?.ageRating,
                    "${entry.work.tracks.size} 个音频",
                    entry.durationMs.takeIf { it > 0 }?.let(TextRules::time),
                ).joinToString(" · ")
                Text(facts, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                Button({ playback.resumeWork(entry) }, ButtonDefaults.shapes(), Modifier.fillMaxWidth().height(44.dp)) {
                    Icon(Icons.Rounded.PlayArrow, null)
                    Text("播放")
                }

                if (onlineInfo) {
                    val code = entry.code.orEmpty()
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        var open by remember { mutableStateOf(false) }
                        Box {
                            Pill("资料语言：${LOCALES[library.localeOf(code)] ?: library.localeOf(code)} ▾") { open = true }
                            DropdownMenu(open, { open = false }) {
                                LOCALES.forEach { (locale, name) ->
                                    DropdownMenuItem({ Text(name) }, { open = false; library.setLocale(entry, locale) })
                                }
                            }
                        }
                        // 同一作品的其他语言版本：已在资料库里就直接打开，否则去 DLsite
                        // 其他语言版本：资料库里有就直接打开，否则去 asmr.one
                        info?.editions?.forEach { (label, other) ->
                            Pill("$label $other") {
                                val owned = libraryState.works.firstOrNull { it.code == other }
                                if (owned != null) { library.openWork(owned.key); navigator.openWork(owned.key) }
                                else runCatching { uriHandler.openUri("https://asmr.one/work/$other") }
                            }
                        }
                    }
                }
                if (entry.circle != null || entry.voices.isNotEmpty() || info?.series != null) {
                    DetailSection("社团 | 声优") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            entry.circle?.let { c -> Pill(c, kindContainer("circle"), icon = kindIcon("circle"), actions = favAction(online, "circle", c)) { search(c) } }
                            entry.voices.forEach { v -> Pill(v, kindContainer("va"), icon = kindIcon("va"), actions = favAction(online, "va", v)) { search(v) } }
                            info?.series?.takeIf { onlineState.seriesWorks[info.seriesId]?.let { w -> w.size < 2 } == true }?.let { s ->
                                Pill("系列 $s", kindContainer("series"), icon = kindIcon("series"), actions = seriesActions(online, onlineState, info) { runCatching { uriHandler.openUri(it) } }) { search(s) }
                            }
                        }
                    }
                }
                info?.let { i ->
                    SeriesSection(online, i, navigator, onSearch = { search(it) }) { other ->
                        // 资料库里有就直接打开，否则找 asmr.one，站内没有再让人选别的站点
                        val owned = libraryState.works.firstOrNull { it.code == other }
                        if (owned != null) { library.openWork(owned.key); navigator.openWork(owned.key) } else openSeries(online, navigator, other)
                    }
                }
                info?.tags?.takeIf { it.isNotEmpty() }?.let { tags ->
                    DetailSection("标签") { TagFlow(tags) { search(it) } }
                }
                info?.illust?.takeIf { it.isNotEmpty() }?.let { names -> IllustSection("插画", names, ::search) }
                info?.intro?.let {
                    Text(
                        it,
                        Modifier.clickable { fullIntro = !fullIntro },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (fullIntro) Int.MAX_VALUE else 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (entry.work.images.isNotEmpty()) {
            item {
                Column {
                    SectionTitle("图片 ${entry.work.images.size}")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(entry.work.images) { index, extra ->
                            Cover(extra.uri, Modifier.size(96.dp).clickable { image = index })
                        }
                    }
                }
            }
        }
        if (entry.work.texts.isNotEmpty()) {
            item {
                Column {
                    SectionTitle("台本与说明")
                    entry.work.texts.forEach { extra ->
                        TextButton({ document = extra }, ButtonDefaults.shapes()) {
                            Icon(Icons.Rounded.Description, null)
                            Text(extra.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        folders.forEach { (path, tracks) ->
            val open = opened[path] == true
            stickyHeader(key = "folder:$path") {
                val relative = path.substringAfter(entry.work.folderName, path).trim('/')
                val formats = tracks.map { it.fileName.substringAfterLast('.', "").uppercase() }.filter { it.isNotEmpty() }.distinct().joinToString("/")
                DirectoryGroupHeader(
                    relative.ifEmpty { "音频" }.replace("/", " / ") + (if (formats.isNotEmpty()) " · $formats" else ""),
                    tracks.size, !open,
                ) { opened[path] = !open }
            }
            if (open) itemsIndexed(tracks, key = { _, t -> t.uri }) { index, track ->
                val playbackState by playback.uiState.collectAsStateWithLifecycle()
                val playing = playbackState.playerState.track?.uri == track.uri
                Column {
                    if (index > 0) {
                        androidx.compose.material3.HorizontalDivider(
                            Modifier.padding(start = 52.dp),
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                    DirectoryTrackRow(
                        title = track.title,
                        format = track.fileName.substringAfterLast('.', "").uppercase(),
                        sizeBytes = track.size,
                        durationText = track.durationMs.takeIf { it > 0 }?.let(TextRules::time),
                        playing = playing,
                        finished = track.uri in libraryState.finished,
                        progress = if (playing && playbackState.playerState.durationMs > 0)
                            playbackState.playerState.positionMs.toFloat() / playbackState.playerState.durationMs else null,
                        hasSubtitle = track.subtitleUri != null,
                        isVideo = track.fileName.substringAfterLast('.', "").lowercase() in
                            setOf("mp4", "mkv", "webm", "mov", "avi"),
                        last = index == tracks.lastIndex,
                    ) { playback.play(tracks, index) }
                }
            }
        }
    }

    if (binding) {
        var input by remember { mutableStateOf(entry.code.orEmpty()) }
        AlertDialog(
            onDismissRequest = { binding = false },
            title = { Text("指定 RJ 号") },
            text = {
                TextField(input, { input = it }, singleLine = true, placeholder = { Text("例如 RJ299717") })
            },
            confirmButton = { TextButton({ library.bindCode(entry, input); binding = false }, ButtonDefaults.shapes()) { Text("确定") } },
            dismissButton = { TextButton({ binding = false }, ButtonDefaults.shapes()) { Text("取消") } },
        )
    }
    image?.let { start -> ImageViewer(entry.work.images, start) { image = null } }
    document?.let { extra -> DocumentViewer(library, extra) { document = null } }
}

private val LOCALES = linkedMapOf("zh_CN" to "简体中文", "ja_JP" to "日本語", "zh_TW" to "繁體中文", "en_US" to "English")

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun Pill(
    text: String,
    color: androidx.compose.ui.graphics.Color? = null,
    dim: Boolean = false,
    /** 文字前面的小图标，见 [kindIcon]。 */
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    /** 长按菜单里除“复制”外的操作。 */
    actions: List<Pair<String, () -> Unit>> = emptyList(),
    onClick: () -> Unit,
) {
    val container = color ?: kindContainer("tag")
    val copy = rememberCopier()
    var menu by remember { mutableStateOf(false) }
    // 去掉 48dp 的最小触控高度，否则每行标签之间会多出一大截空白
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Box {
            // 按 Material 3 的 Chip 规格：高 32dp、8dp 圆角、labelLarge 文字
            Surface(
                modifier = Modifier.heightIn(min = androidx.compose.material3.AssistChipDefaults.Height),
                shape = androidx.compose.material3.AssistChipDefaults.shape,
                color = if (dim) androidx.compose.ui.graphics.Color.Transparent else container,
                contentColor = if (dim) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                else MaterialTheme.colorScheme.contentColorFor(container),
                border = if (dim) androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
            ) {
                Box(
                    Modifier.combinedClickable(onClick = onClick, onLongClick = { if (actions.isEmpty()) copy(text) else menu = true })
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (icon != null) Icon(icon, null, Modifier.size(16.dp))
                        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("复制") }, { menu = false; copy(text) })
                actions.forEach { (label, action) -> DropdownMenuItem({ Text(label) }, { menu = false; action() }) }
            }
        }
    }
}

private fun favAction(online: OnlineViewModel, kind: String, name: String): List<Pair<String, () -> Unit>> =
    listOf((if (online.isFavorite(kind, name)) "取消收藏" else "收藏") to { online.toggleFavorite(kind, name) })

/** 详情页的分段：小标题加内容。 */
@Composable
internal fun DetailSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        content()
    }
}

/** 标签自动换行，全部展开；被踩较多的淡色显示。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagFlow(
    tags: List<String>,
    dim: Set<String> = emptySet(),
    actions: (String) -> List<Pair<String, () -> Unit>> = { emptyList() },
    onClick: (String) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        tags.forEach { tag -> Pill(tag, dim = tag in dim, actions = actions(tag)) { onClick(tag) } }
    }
}

/** “插画”一栏：标题和插画作者排在同一行，下面接 [content]（插画缩略图等）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun IllustSection(title: String, names: List<String>, onName: (String) -> Unit, content: @Composable () -> Unit = {}) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.padding(end = 2.dp), style = MaterialTheme.typography.titleSmall)
            names.forEach { name -> Pill(name, kindContainer("illust"), icon = kindIcon("illust")) { onName(name) } }
        }
        content()
    }
}

/** 全屏看图。 */
@Composable
private fun ImageViewer(images: List<Extra>, start: Int, onClose: () -> Unit) {
    var index by remember { mutableStateOf(start) }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    images.getOrNull(index)?.let {
                        RemoteImage(it.uri, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    }
                }
                FlowRow(
                    Modifier.fillMaxWidth().height(64.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    TextButton({ index = (index - 1 + images.size) % images.size }, ButtonDefaults.shapes()) { Text("上一张") }
                    TextButton(onClose, ButtonDefaults.shapes()) { Text("关闭 ${index + 1}/${images.size}") }
                    TextButton({ index = (index + 1) % images.size }, ButtonDefaults.shapes()) { Text("下一张") }
                }
            }
        }
    }
}

@Composable
private fun DocumentViewer(library: LibraryViewModel, extra: Extra, onClose: () -> Unit) {
    var lines by remember(extra.uri) { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(extra.uri) { lines = library.readText(extra.uri)?.lines() ?: listOf("无法读取此文件") }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.padding(16.dp)) {
                TextButton(onClose, ButtonDefaults.shapes()) { Text("关闭") }
                Text(extra.name, style = MaterialTheme.typography.titleMedium)
                LazyColumn(Modifier.weight(1f).padding(top = 8.dp)) {
                    items(lines.orEmpty()) { Text(it) }
                }
            }
        }
    }
}

/**
 * “系列”一栏：DLsite 上同一系列的全部作品，封面横排，当前这部带“当前”标记，点一部由 [onOpen] 处理。
 * 系列只有这一部、或还没取到时不显示。
 */
@Composable
internal fun SeriesSection(
    online: OnlineViewModel,
    info: com.nlhaiuy.asplayer.core.WorkInfo,
    navigator: Navigator,
    onSearch: (String) -> Unit,
    onOpen: (String) -> Unit,
) {
    val state by online.uiState.collectAsStateWithLifecycle()
    val id = info.seriesId ?: return
    androidx.compose.runtime.LaunchedEffect(id) { online.loadSeries(id, info.code) }
    val works = state.seriesWorks[id]
    if (works == null) {
        // 一次骨架占位：标题行（含系列标签）先占好位，作品到了整栏替换，不闪烁、不跳动
        val uriHandler = LocalUriHandler.current
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("系列", style = MaterialTheme.typography.titleSmall)
                info.series?.let { name ->
                    Pill(name, kindContainer("series"), icon = kindIcon("series"), actions = seriesActions(online, state, info) { runCatching { uriHandler.openUri(it) } }) { onSearch(name) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(3) {
                    Box(
                        Modifier.size(120.dp).clip(RoundedCornerShape(20.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow),
                    )
                }
            }
        }
        return
    }
    if (works.size < 2) return
    val uriHandler = LocalUriHandler.current
    state.seriesHits?.let { hits ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { online.dismissSeriesHits() },
            title = { Text("${hits.first().code} 在这些站点都有") },
            text = { Text("选一个站点打开。") },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    hits.forEach { hit ->
                        androidx.compose.material3.TextButton({ openSeriesHit(online, navigator, hit) }) { Text("在 ${hit.siteName} 打开") }
                    }
                }
            },
            dismissButton = { androidx.compose.material3.TextButton({ online.dismissSeriesHits() }) { Text("取消") } },
        )
    }
    state.seriesNotFound?.let { code ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { online.dismissSeriesNotFound() },
            text = { Text("没有站点收录 $code，可以在 DLsite 打开") },
            confirmButton = {
                androidx.compose.material3.TextButton({
                    online.dismissSeriesNotFound()
                    runCatching { uriHandler.openUri(com.nlhaiuy.asplayer.core.WorkCode.pageUrl(code)) }
                }) { Text("在 DLsite 打开") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton({ online.dismissSeriesNotFound() }) { Text("取消") }
            },
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // 标题行：“系列 · n 部”后面跟系列标签：点一下搜索，长按收藏或在 DLsite 打开系列页面
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("系列 · ${works.size}", style = MaterialTheme.typography.titleSmall)
            info.series?.let { name ->
                Pill(name, kindContainer("series"), icon = kindIcon("series"), actions = seriesActions(online, state, info) { runCatching { uriHandler.openUri(it) } }) { onSearch(name) }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // 屏幕上看得到的几部，后台提前查好“哪个站点有”，点的时候就是现成的（封面不显示标记）
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            LaunchedEffect(works) {
                snapshotFlow { listState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String } }
                    .collect { codes -> online.prefetchSeries(codes.filter { it != info.code }) }
            }
            androidx.compose.foundation.lazy.LazyRow(state = listState, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(works, key = { it.code }) { work ->
                    val current = work.code == info.code
                    Column(Modifier.width(120.dp).clickable(enabled = !current) { onOpen(work.code) }) {
                        Box {
                            Cover(work.coverUrl, Modifier.size(120.dp), corner = 20.dp)
                            if (current) CoverTag("当前", Modifier.align(Alignment.TopStart).padding(6.dp))
                        }
                        Text(
                            work.title,
                            Modifier.padding(top = 4.dp),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            listOfNotNull(work.code, work.releaseDate?.take(7)).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** 系列标签的长按菜单：收藏或取消收藏这个系列，以及在 DLsite 打开系列页面。 */
internal fun seriesActions(online: OnlineViewModel, state: com.nlhaiuy.asplayer.OnlineUiState, info: com.nlhaiuy.asplayer.core.WorkInfo, open: (String) -> Unit): List<Pair<String, () -> Unit>> {
    val id = info.seriesId ?: return emptyList()
    val name = info.series ?: return emptyList()
    return listOf(
        (if (id in state.seriesFavorites) "取消收藏" else "收藏") to { online.toggleSeriesFavorite(id, name) },
        "在 DLsite 打开系列页面" to { open("https://www.dlsite.com/maniax/fsr/=/title_id/$id/order/release_d/ana_flg/all/from/work.series/") },
    )
}
