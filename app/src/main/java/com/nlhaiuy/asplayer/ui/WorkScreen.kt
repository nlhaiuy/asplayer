package com.nlhaiuy.asplayer.ui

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
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ripple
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
import androidx.compose.ui.focus.focusRequester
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
import com.nlhaiuy.asplayer.core.PartitionNames
import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.core.WorkCode

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun WorkScreen(library: LibraryViewModel, online: OnlineViewModel, playback: PlaybackViewModel, entry: WorkItem, navigator: Navigator) {
    val onlineState by online.uiState.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val info = entry.info
    val uriHandler = LocalUriHandler.current
    var menu by remember { mutableStateOf(false) }
    var binding by remember { mutableStateOf(false) }
    var pickingCover by remember { mutableStateOf(false) }
    var image by remember { mutableStateOf<Int?>(null) }
    var document by remember { mutableStateOf<Extra?>(null) }
    val onlineInfo = entry.code != null && libraryState.settings.onlineInfo
    val folders = remember(entry.work) { entry.work.tracks.groupBy { it.folderPath }.toList() }
    // 目录默认折叠
    val opened = remember(entry.key) { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }

    val ifResumed = rememberIfResumed()
    val cardOrigins = LocalCardOrigins.current
    val pageId = LocalPageId.current
    fun search(text: String) = ifResumed { navigator.openLibrarySearch(text) }

    WorkDetailPage(
        topTitle = entry.code ?: "作品",
        onBack = { navigator.closeWork() },
        cover = entry.cover,
        coverKey = localCoverKey(entry.key),
        title = entry.title,
        onPlay = { playback.resumeWork(entry) },
        link = entry.code?.let { DetailLink("在 DLsite 打开", WorkCode.pageUrl(it)) },
        meta = DetailMeta(
            durationSec = entry.durationMs / 1000,
            age = info?.ageRating,
            release = info?.releaseDate,
        ),
        actions = {
            val fav = entry.key in libraryState.localFavorites
            ActionPill(
                if (fav) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                "收藏",
                fav,
            ) { library.toggleLocalFavorite(entry.key) }
        },
        moreAction = {
            Box {
                MorePill { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    entry.code?.let { code ->
                        DropdownMenuItem(
                            { Text("在 ${PartitionNames.ASMR} 打开") },
                            { menu = false; runCatching { uriHandler.openUri("https://asmr.one/work/$code") } },
                        )
                        DropdownMenuItem(
                            { Text("在 DLsite 打开") },
                            { menu = false; runCatching { uriHandler.openUri(WorkCode.pageUrl(code)) } },
                        )
                    }
                    DropdownMenuItem({ Text("更换封面") }, { menu = false; pickingCover = true })
                    if (entry.customCover) {
                        DropdownMenuItem({ Text("恢复默认封面") }, { menu = false; library.setCover(entry, null) })
                    }
                    DropdownMenuItem({ Text("指定 RJ 号") }, { menu = false; binding = true })
                }
            }
        },
        people = buildList {
            entry.circle?.let { c -> add(DetailChip(c, "circle", actions = favAction(online, "circle", c)) { search(c) }) }
            entry.voices.forEach { v -> add(DetailChip(v, "va", actions = favAction(online, "va", v)) { search(v) }) }
            info?.series?.takeIf { onlineState.seriesWorks[info.seriesId]?.let { w -> w.size < 2 } == true }?.let { s ->
                add(DetailChip("系列 $s", "series", actions = seriesActions(online, onlineState, info, navigator) { runCatching { uriHandler.openUri(it) } }) { search(s) })
            }
        },
        series = {
            info?.let { i ->
                SeriesSection(
                    online, i, navigator,
                    onSearch = { search(it) },
                    // 本地已有的系列作品落点是本地详情，共享封面 key 按本地作品给
                    localCoverKeyFor = { code ->
                        libraryState.works.firstOrNull { it.code == code }?.let { localCoverKey(it.key) }
                    },
                ) { other ->
                    // 资料库里有就直接打开，否则找 ASMRONE，站内没有再让人选别的站点
                    val owned = libraryState.works.firstOrNull { it.code == other }
                    ifResumed {
                        if (owned != null) { library.openWork(owned.key); navigator.openWork(owned.key) } else openSeries(online, navigator, other, cardOrigins, pageId)
                    }
                }
            }
        },
        // 其他语言版本：资料库里有就直接打开，否则去 ASMRONE
        editions = info?.editions.orEmpty().map { (label, other) ->
            DetailChip(label) {
                val owned = libraryState.works.firstOrNull { it.code == other }
                if (owned != null) { library.openWork(owned.key); navigator.openWork(owned.key) }
                else runCatching { uriHandler.openUri("https://asmr.one/work/$other") }
            }
        },
        tags = info?.tags.orEmpty().map { tag -> DetailChip(tag) { search(tag) } },
        illust = info?.illust?.takeIf { it.isNotEmpty() }?.let { DetailIllust(it, ::search) },
        onRefresh = if (onlineInfo) ({ library.refreshInfo(entry) }) else null,
        refreshing = libraryState.fetching,
    ) {
        if (entry.work.images.isNotEmpty()) {
            item(key = "images", contentType = "images") {
                Column {
                    SectionTitle("图片 ${entry.work.images.size}")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(entry.work.images, key = { _, extra -> extra.uri }, contentType = { _, _ -> "image" }) { index, extra ->
                            Cover(extra.uri, Modifier.size(96.dp).clickable { image = index })
                        }
                    }
                }
            }
        }
        textsGroup(entry.work.texts, opened) { document = it }
        trackGroups(
            folders.map { (path, tracks) ->
                TrackGroup(
                    key = path,
                    title = trackGroupTitle(path, tracks.size, formats = formatsOf(tracks.map { it.fileName }), base = entry.work.folderName),
                ) {
                    val strip = groupTitlesStripNumbers(tracks.map { it.title })
                    itemsIndexed(tracks, key = { _, t -> t.uri }, contentType = { _, _ -> "track" }) { index, track ->
                        TrackItem(library, playback, tracks, index, playing = track.uri == playbackState.playerState.track?.uri, finished = track.uri in libraryState.finished, showCover = false, stripNumber = strip)
                    }
                }
            },
            opened,
        )
    }

    if (binding) {
        var input by remember { mutableStateOf(entry.code.orEmpty()) }
        val requester = remember { androidx.compose.ui.focus.FocusRequester() }
        fun confirm() { library.bindCode(entry, input); binding = false }
        AlertDialog(
            onDismissRequest = { binding = false },
            title = { Text("指定 RJ 号") },
            text = {
                // 放在对话框内容里：对话框是独立窗口，外层请求聚焦时输入框还没挂上
                LaunchedEffect(Unit) { runCatching { requester.requestFocus() } }
                TextField(
                    input, { input = it },
                    Modifier.focusRequester(requester),
                    singleLine = true, placeholder = { Text("例如 RJ299717") },
                    // 编号是大写字母+数字：给大写、不联想；回车直接确定
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false,
                        imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                    ),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { confirm() }),
                )
            },
            confirmButton = { TextButton({ confirm() }, ButtonDefaults.shapes()) { Text("确定") } },
            dismissButton = { TextButton({ binding = false }, ButtonDefaults.shapes()) { Text("取消") } },
        )
    }
    // 封面应用内选择（与文件夹/字幕统一）：全屏覆盖，无权限时系统选择器兜底
    if (pickingCover) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            CoverFilePicker(
                library, playback,
                onClose = { pickingCover = false },
                onPick = { uri -> library.setCover(entry, uri); pickingCover = false },
            )
        }
    }
    image?.let { start -> ImageViewer(entry.work.images.map { it.uri }, start) { image = null } }
    document?.let { extra -> DocumentViewer(extra, { document = null }) { library.readText(extra.uri) } }
}

private fun favAction(online: OnlineViewModel, kind: String, name: String): List<Pair<String, () -> Unit>> =
    listOf(favoriteActionLabel(online.isFavorite(kind, name)) to { online.toggleFavorite(kind, name) })

/**
 * “台本与说明”一节：本地与 ASMRONE 在线详情共用，默认折叠，展开后逐个点开看。
 * 没有 .txt 时整节不显示。
 */
internal fun androidx.compose.foundation.lazy.LazyListScope.textsGroup(
    texts: List<Extra>,
    opened: androidx.compose.runtime.snapshots.SnapshotStateMap<String, Boolean>,
    onOpen: (Extra) -> Unit,
) {
    if (texts.isEmpty()) return
    trackGroups(
        listOf(
            TrackGroup(key = "texts", title = "台本与说明 · ${texts.size}") {
                items(texts, key = { it.uri }, contentType = { "text" }) { extra ->
                    TextButton({ onOpen(extra) }, ButtonDefaults.shapes()) {
                        Icon(Icons.Rounded.Description, null)
                        Text(extra.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            },
        ),
        opened,
    )
}

@Composable
internal fun DocumentViewer(extra: Extra, onClose: () -> Unit, load: suspend () -> String?) {
    var lines by remember(extra.uri) { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(extra.uri) { lines = load()?.lines() ?: listOf("无法读取此文件") }
    FullscreenDialog(onClose = onClose, title = extra.name) {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 56.dp, bottom = 16.dp),
        ) {
            itemsIndexed(lines.orEmpty(), key = { index, _ -> index }, contentType = { _, _ -> "line" }) { _, line -> Text(line) }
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
    localCoverKeyFor: (String) -> String? = { null },
    onOpen: (String) -> Unit,
) {
    val state by online.uiState.collectAsStateWithLifecycle()
    val sectionOrigins = LocalCardOrigins.current
    val sectionPageId = LocalPageId.current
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
                    Pill(name, kindContainer("series"), icon = kindIcon("series"), actions = seriesActions(online, state, info, navigator) { runCatching { uriHandler.openUri(it) } }) { onSearch(name) }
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
    state.seriesUnsure?.let { unsure ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { online.dismissSeriesUnsure() },
            title = { Text("查询未完成") },
            text = {
                Text("${unsure.unsureSites.joinToString("、")} 查询超时或失败，${unsure.code} 是否收录还没查准。可以重试，或在 DLsite 打开。")
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    RetryTextButton {
                        online.dismissSeriesUnsure()
                        openSeries(online, navigator, unsure.code, sectionOrigins, sectionPageId)
                    }
                    androidx.compose.material3.TextButton({
                        online.dismissSeriesUnsure()
                        runCatching { uriHandler.openUri(com.nlhaiuy.asplayer.core.WorkCode.pageUrl(unsure.code)) }
                    }) { Text("在 DLsite 打开") }
                }
            },
            dismissButton = { androidx.compose.material3.TextButton({ online.dismissSeriesUnsure() }) { Text("取消") } },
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
                Pill(name, kindContainer("series"), icon = kindIcon("series"), actions = seriesActions(online, state, info, navigator) { runCatching { uriHandler.openUri(it) } }) { onSearch(name) }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // 屏幕上看得到的几部，后台提前查好“哪个站点有”，点的时候就是现成的（封面不显示标记）
            // saveable 保存横排位置：从系列作品返回时原卡片仍在视口，共享元素有落点。
            val listState = androidx.compose.runtime.saveable.rememberSaveable(saver = androidx.compose.foundation.lazy.LazyListState.Saver) { androidx.compose.foundation.lazy.LazyListState() }
            LaunchedEffect(works) {
                snapshotFlow { listState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String } }
                    .collect { codes -> online.prefetchSeries(codes.filter { it != info.code }) }
            }
            // 系列返回消融（设置→诊断）：2 只容器一层，3 关 crossfade 并预加载系列图进内存缓存。
            val seriesAblation = LocalSeriesReturnAblation.current
            val seriesContext = androidx.compose.ui.platform.LocalContext.current
            LaunchedEffect(works, seriesAblation) {
                if (seriesAblation == 3) {
                    val loader = coil3.SingletonImageLoader.get(seriesContext)
                    works.forEach { w ->
                        w.coverUrl?.let { url ->
                            loader.enqueue(
                                coil3.request.ImageRequest.Builder(seriesContext)
                                    .data(url).memoryCacheKey(url).build(),
                            )
                        }
                    }
                }
            }
            val origins = LocalCardOrigins.current
            val scope = rememberCoroutineScope()
            val pageId = LocalPageId.current
            androidx.compose.foundation.lazy.LazyRow(state = listState, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(works, key = { _, it -> it.code }, contentType = { _, _ -> "series-work" }) { index, work ->
                    val current = work.code == info.code
                    var menu by remember { mutableStateOf(false) }
                    // 共享封面只在落点已知时注册：本地已有用本地 key，在线用预查命中的
                    // 分区 key（与目标详情同一个），同图不同地址也按 RJ 号对齐。
                    // 预查还没回来/没收录就不注册，点按走原查找、普通转场。
                    // 可见卡片约三张、只注册封面一处，且不在标签页选中切换帧，
                    // 不重演整页卡片同时翻转注册的卡顿；修饰符常驻，isEnabled 按页切参与。
                    val hit = state.seriesLookup[work.code]?.firstOrNull()
                    val targetCoverKey = if (current) null else localCoverKeyFor(work.code)
                        ?: hit?.work?.let { onlineCoverKey(it.id) }
                        ?: hit?.post?.let { siteCoverKey(hit.siteKey, it.key) }
                    Box {
                    Column(Modifier.width(120.dp).sharedContainer(targetCoverKey, detail = false, corner = 20.dp).combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        // 当前部点击是空操作，不显示涟漪误导可点；长按全站搜索保留。
                        indication = if (current) null else ripple(),
                        onClick = {
                            if (!current) {
                                // 边缘卡未完整露出时后台瞬间滚正（无动画）再进详情，用户看不到滚动，返回落点完整不被横排裁剪；
                                // 预查命中/未命中都走这里，滚正后才入栈（64ms 路径在入栈前另等注册）。
                                scope.launch {
                                    val info = listState.layoutInfo
                                    val item = info.visibleItemsInfo.firstOrNull { it.index == index }
                                    if (item != null) {
                                        val delta = when {
                                            item.offset < info.viewportStartOffset -> item.offset - info.viewportStartOffset
                                            item.offset + item.size > info.viewportEndOffset ->
                                                item.offset + item.size - info.viewportEndOffset
                                            else -> 0
                                        }
                                        if (delta != 0) listState.scrollBy(delta.toFloat())
                                    }
                                    if (targetCoverKey != null) origins[targetCoverKey] = pageId
                                    onOpen(work.code)
                                }
                            }
                        },
                        onLongClick = { menu = true },
                    )) {
                        Box(Modifier.size(120.dp)) {
                            // 叠加层（RJ 标/渐变/声优/日期）放进共享封面 content 随封面一起飞，
                            // 不再随容器淡变；标题仍是独立 sharedBounds 飞到详情标题位。
                            SharedCover(if (seriesAblation == 2) null else targetCoverKey, detail = false, Modifier.size(120.dp), corner = 20.dp) {
                            Box(Modifier.size(120.dp)) {
                                Cover(work.coverUrl, Modifier.size(120.dp), corner = 20.dp, crossfade = seriesAblation != 3)
                            // RJ 号封面左上；当前部只留「当前」标记，不显示 RJ 号
                            Row(
                                Modifier.align(Alignment.TopStart).padding(6.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (current) CoverTag("当前") else CoverTag(work.code)
                            }
                            // 标题/声优/日期叠在封面底部，渐变遮罩保可读（照继续收听封面内样式）
                            Box(
                                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                    .clip(RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp))
                                    .background(
                                        androidx.compose.ui.graphics.Brush.verticalGradient(
                                            listOf(
                                                androidx.compose.ui.graphics.Color.Transparent,
                                                androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.72f),
                                            ),
                                        ),
                                    )
                                    .padding(start = 8.dp, end = 8.dp, top = 18.dp, bottom = 8.dp),
                            ) {
                                Column {
                                    Text(
                                        work.title,
                                        Modifier.sharedTitle(if (seriesAblation == 2) null else targetCoverKey, detail = false),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = androidx.compose.ui.graphics.Color.White,
                                        minLines = 2,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    // 声优一行（DLsite 系列数据 voice_by）单行省略，日期同行右侧完整显示，
                                    // 两者间隔 6dp；无声优时日期左对齐，不留空行感。
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (work.voices.isNotEmpty()) {
                                            Text(
                                                work.voices.joinToString("、"),
                                                Modifier.weight(1f),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.8f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        work.releaseDate?.take(7)?.let { date ->
                                            Text(
                                                date,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.8f),
                                                maxLines = 1,
                                            )
                                        }
                                        if (work.voices.isEmpty() && work.releaseDate == null) {
                                            // 两者皆无时保留一行高，与其他卡片渐变高度一致
                                            Text("", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                        }
                                    }
                                }
                            }
                            }
                            }
                        }
                    }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("全站搜索") }, { menu = false; navigator.pushAllSitesSearch(work.code) })
                    }
                    }
                }
            }
        }
    }
}

/** 系列标签的长按菜单：收藏系列、DLsite 系列页。 */
internal fun seriesActions(online: OnlineViewModel, state: com.nlhaiuy.asplayer.OnlineUiState, info: com.nlhaiuy.asplayer.core.WorkInfo, navigator: Navigator, open: (String) -> Unit): List<Pair<String, () -> Unit>> {
    val id = info.seriesId ?: return emptyList()
    val name = info.series ?: return emptyList()
    return listOf(
        favoriteActionLabel(id in state.seriesFavorites) to { online.toggleSeriesFavorite(id, name) },
        "DLsite 系列页" to { open("https://www.dlsite.com/maniax/fsr/=/title_id/$id/order/release_d/ana_flg/all/from/work.series/") },
    )
}
