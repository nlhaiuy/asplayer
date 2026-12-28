package com.nlhaiuy.asplayer.ui

import androidx.compose.ui.res.painterResource
import com.nlhaiuy.asplayer.R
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.res.stringResource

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
    var document by remember { mutableStateOf<Extra?>(null) }
    val onlineInfo = entry.code != null
    // 同文件夹多格式同名混排按格式拆组（路径带格式后缀区分，队列只排本组）
    val folders = remember(entry.work) {
        entry.work.tracks.groupBy { it.folderPath }.flatMap { (path, tracks) ->
            val split = com.nlhaiuy.asplayer.core.FileTree.formatSplit(tracks.map { it.fileName })
            if (split == null) listOf(path to tracks) else split.map { (ext, indices) ->
                (path + com.nlhaiuy.asplayer.core.FileTree.splitSuffix(ext)) to indices.map { tracks[it] }
            }
        }
    }
    // 相对作品文件夹的路径做分节（子作品/特典两级）；普通作品平铺不变
    fun relative(path: String) = path.substringAfter(entry.work.folderName, path).trim('/')
    // 同一作品两份拷贝相对路径会重名：这时用全路径分节，避免组被覆盖
    val localDuplicateRel = folders.map { relative(it.first) }.distinct().size != folders.size
    val localSections = remember(entry.work) {
        com.nlhaiuy.asplayer.core.FileTree.sections(folders.map { (path, tracks) ->
            com.nlhaiuy.asplayer.core.FileTree.GroupInfo(
                path = if (localDuplicateRel) path else relative(path),
                quality = tracks.maxOf { com.nlhaiuy.asplayer.core.FileTree.qualityOf(it.fileName) },
                effects = com.nlhaiuy.asplayer.core.FileTree.effectsRank(relative(path)),
                count = tracks.size,
            )
        })
    }
    val localImageGroups = remember(entry.work) {
        com.nlhaiuy.asplayer.core.FileTree.imageGroups(entry.work.images.map {
            com.nlhaiuy.asplayer.core.FileTree.ImageItem(relative(it.folderPath), it.name, it.uri)
        })
    }
    // 目录默认折叠
    val opened = remember(entry.key) { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current

    // 本地库按番号一次建表（同号取首个，与旧 firstOrNull 一致）：系列卡/版本芯片不再逐项扫全库；
    // 无系列无版本时不建表。works 换新表或系列/版本出现时重建。
    val needLocalByCode = info?.series != null || !info?.editions.isNullOrEmpty()
    val localByCode = remember(libraryState.works, needLocalByCode) {
        if (!needLocalByCode) emptyMap() else {
            val map = HashMap<String, WorkItem>()
            for (work in libraryState.works) {
                val code = work.code ?: continue
                if (code !in map) map[code] = work
            }
            map
        }
    }
    val ifResumed = rememberIfResumed()
    val sharedLocals = LocalSharedLocals.current
    val cardOrigins = sharedLocals?.origins
    val pageId = sharedLocals?.pageIdState?.value
    fun search(text: String) = ifResumed { navigator.openLibrarySearch(text) }

    WorkDetailPage(
        topTitle = entry.code ?: stringResource(R.string.library_label_1),
        partitionKey = "local",
        onOpenPartition = { key ->
            selectSource(online, navigator, key)
            navigator.popToPartitionRoot(key)
        },
        onBack = { navigator.closeWork() },
        cover = entry.cover,
        coverKey = localCoverKey(entry.key),
        title = entry.title,
        onPlay = { playback.resumeWork(entry) },
        link = entry.code?.let { DetailLink(stringResource(R.string.common_open_dlsite), WorkCode.pageUrl(it)) },
        meta = DetailMeta(
            durationSec = entry.durationMs / 1000,
            age = info?.ageRating?.let { code -> when (code) { "general", "全年龄" -> com.nlhaiuy.asplayer.core.UiText.Res(R.string.age_general); "r15", "R15" -> com.nlhaiuy.asplayer.core.UiText.Res(R.string.age_r15); "r18", "R18" -> com.nlhaiuy.asplayer.core.UiText.Res(R.string.age_r18); else -> com.nlhaiuy.asplayer.core.UiText.Raw(code) } },
            release = info?.releaseDate,
        ),
        actions = {
            val fav = entry.key in libraryState.localFavorites
            ActionPill(
                if (fav) R.drawable.ic_favorite_rounded_fill1 else R.drawable.ic_favorite_rounded_fill0,
                stringResource(R.string.playback_service_lyrics_enabled_2),
                fav,
            ) { library.toggleLocalFavorite(entry.key) }
        },
        moreAction = {
            Box {
                MorePill { menu = true }
                AppDropdownMenu(menu, { menu = false }) {
                    entry.code?.let { code ->
                        AppMenuItem(
                            stringResource(R.string.all_sites_search_next_1, PartitionNames.ASMR),
                            { menu = false; runCatching { uriHandler.openUri("https://asmr.one/work/$code") } },
                            icon = R.drawable.ic_public_rounded_fill0,
                        )
                        AppMenuItem(
                            stringResource(R.string.common_open_dlsite),
                            { menu = false; runCatching { uriHandler.openUri(WorkCode.pageUrl(code)) } },
                            icon = R.drawable.ic_public_rounded_fill0,
                        )
                        AppMenuItem(
                            stringResource(R.string.common_all_sites_search),
                            { menu = false; navigator.pushAllSitesSearch(code) },
                            icon = R.drawable.ic_search_rounded_fill0,
                        )
                    }
                    AppMenuItem(stringResource(R.string.work_screen_fav_1), { menu = false; pickingCover = true }, icon = R.drawable.ic_image_rounded_fill1)
                    if (entry.customCover) {
                        AppMenuItem(stringResource(R.string.work_screen_fav_2), { menu = false; library.setCover(entry, null) }, icon = R.drawable.ic_restart_alt_rounded_fill1)
                    }
                    AppMenuItem(stringResource(R.string.work_screen_fav_3), { menu = false; binding = true }, icon = R.drawable.ic_tag_rounded_fill1)
                }
            }
        },
        people = buildList {
            entry.circle?.let { c -> add(DetailChip(c, "circle", actions = online.pillActions("circle", c)) { search(c) }) }
            entry.voices.forEach { v -> add(DetailChip(v, "va", actions = online.pillActions("va", v)) { search(v) }) }
            info?.series?.takeIf { onlineState.seriesWorks[info.seriesId]?.let { w -> w.size < 2 } == true }?.let { s ->
                add(DetailChip(stringResource(R.string.online_base_1, s), "series", actions = seriesActions(info) { runCatching { uriHandler.openUri(it) } }) { search(s) })
            }
        },
        series = {
            info?.let { i ->
                SeriesSection(
                    online, i, navigator,
                    onSearch = { search(it) },
                    // 本地已有的系列作品落点是本地详情，共享封面 key 按本地作品给
                    localCoverKeyFor = { code ->
                        localByCode[code]?.let { localCoverKey(it.key) }
                    },
                ) { other, from ->
                    // 资料库里有就直接打开，否则五站并行查、等 ASMRONE 定案
                    val owned = localByCode[other]
                    ifResumed {
                        if (owned != null) { library.openWork(owned.key); navigator.openWork(owned.key) } else openSeries(online, navigator, other, from, cardOrigins, pageId)
                    }
                }
            }
        },
        // 其他语言版本：资料库里有就直接打开，否则去 ASMRONE
        editions = info?.editions.orEmpty().map { (label, other) ->
            DetailChip(label) {
                val owned = localByCode[other]
                if (owned != null) { library.openWork(owned.key); navigator.openWork(owned.key) }
                else runCatching { uriHandler.openUri("https://asmr.one/work/$other") }
            }
        },
        tags = info?.tags.orEmpty().map { tag -> DetailChip(tag, actions = online.pillActions("tag", tag)) { search(tag) } },
        illust = info?.illust?.takeIf { it.isNotEmpty() }?.let { DetailIllust(it, ::search) },
        onRefresh = if (onlineInfo) ({ library.refreshInfo(entry) }) else null,
        refreshing = libraryState.fetching,
    ) {
        if (entry.work.images.isNotEmpty()) {
            item(key = "images", contentType = "images") {
                Column {
                    SectionTitle(stringResource(R.string.work_screen_owned_1, entry.work.images.size))
                    ImageGroupsSection(localImageGroups, thumbSize = 96.dp)
                }
            }
        }
        textsGroup(
            resources,
            entry.work.texts.map { it.copy(folderPath = relative(it.folderPath)) },
            opened,
            localSections.map { it.label }.toSet(),
        ) { document = it }
        trackSections(
            localSections,
            folders.associate { (path, tracks) ->
                val rel = if (localDuplicateRel) path else relative(path)
                val sectionLabel = localSections.firstOrNull { rel in it.groupPaths }?.label.orEmpty()
                val title = if (localSections.sectioned()) {
                    val label = com.nlhaiuy.asplayer.core.FileTree.groupLabel(
                        rel, sectionLabel,
                        allPaths = folders.map { if (localDuplicateRel) it.first else relative(it.first) },
                    )
                    listOf(resources.text(label), formatsOf(tracks.map { it.fileName }), tracks.size.toString())
                        .filter { it.isNotEmpty() }.joinToString(" · ")
                } else {
                    trackGroupTitle(path, tracks.size, formats = formatsOf(tracks.map { it.fileName }), base = entry.work.folderName, audioLabel = resources.getString(R.string.file_audio), videoLabel = resources.getString(R.string.file_video))
                }
                rel to TrackGroup(key = path, title = title) {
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
        // 用 remember 而非 rememberTextFieldState：后者 saveable，弹窗重开会恢复上次未确定的编辑文字，改变原行为
        val input = remember { TextFieldState(entry.code.orEmpty()) }
        val requester = remember { androidx.compose.ui.focus.FocusRequester() }
        fun confirm() { library.bindCode(entry, input.text.toString()); binding = false }
        AlertDialog(
            onDismissRequest = { binding = false },
            title = { Text(stringResource(R.string.work_screen_fav_3)) },
            text = {
                // 放在对话框内容里：对话框是独立窗口，外层请求聚焦时输入框还没挂上
                LaunchedEffect(Unit) { runCatching { requester.requestFocus() } }
                TextField(
                    state = input,
                    modifier = Modifier.focusRequester(requester),
                    lineLimits = TextFieldLineLimits.SingleLine, placeholder = { Text(stringResource(R.string.work_screen_confirm_1)) },
                    // 编号是大写字母+数字：给大写、不联想；回车直接确定
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false,
                        imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                    ),
                    // 不调 performDefaultAction：同旧 KeyboardActions(onDone) 覆盖默认
                    onKeyboardAction = { confirm() },
                )
            },
            confirmButton = { TextButton({ confirm() }, ButtonDefaults.shapes()) { Text(stringResource(R.string.work_screen_confirm_2)) } },
            dismissButton = { TextButton({ binding = false }, ButtonDefaults.shapes()) { Text(stringResource(R.string.common_cancel)) } },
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
    document?.let { extra ->
        DocumentViewer(extra, { document = null }, { library.readText(extra.uri) }) {
            library.pdfFile(extra.uri)
        }
    }
}

/**
 * “台本与说明”一节：本地、ASMRONE、EMOE 共用，默认折叠，展开后逐个点开看。
 * 文档多且分属多节/多文件夹时按节分组（翻译台本树合并进对应子作品节），
 * 只有一组时与旧版一致。没有 txt/pdf 时整节不显示。
 */
internal fun androidx.compose.foundation.lazy.LazyListScope.textsGroup(
    resources: android.content.res.Resources,
    texts: List<Extra>,
    opened: androidx.compose.runtime.snapshots.SnapshotStateMap<String, Boolean>,
    sectionLabels: Set<String> = emptySet(),
    onOpen: (Extra) -> Unit,
) {
    if (texts.isEmpty()) return
    val docGroups = com.nlhaiuy.asplayer.core.FileTree.documentGroups(texts, sectionLabels)
    fun rows(docs: List<Extra>): androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {
        items(docs, key = { it.uri }, contentType = { "text" }) { extra ->
            TextButton({ onOpen(extra) }, ButtonDefaults.shapes()) {
                Icon(painterResource(R.drawable.ic_description_rounded_fill1), null)
                Text(extra.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    if (docGroups.size <= 1) {
        trackGroups(
            listOf(TrackGroup(key = "texts", title = resources.getString(R.string.work_screen_rows_1, texts.size), rows = rows(texts))),
            opened,
        )
        return
    }
    val open = opened["texts"] == true
    item(key = "group:texts", contentType = "group-header") {
        DirectoryGroupHeader(stringResource(R.string.work_screen_rows_1, texts.size), open, { opened["texts"] = !open })
    }
    if (open) {
        trackGroups(
            docGroups.map { group ->
                TrackGroup(
                    key = "texts:${group.label}",
                    title = "${resources.text(group.label)} · ${group.docs.size}",
                    rows = rows(group.docs),
                )
            },
            opened,
            indent = 16.dp,
        )
    }
}

@Composable
internal fun DocumentViewer(
    extra: Extra,
    onClose: () -> Unit,
    load: suspend () -> String?,
    loadPdf: suspend () -> java.io.File? = { null },
) {
    if (com.nlhaiuy.asplayer.core.Files.isPdf(extra.name)) {
        PdfViewer(extra.name, onClose, loadPdf)
        return
    }
    var lines by remember(extra.uri) { mutableStateOf<List<String>?>(null) }
    val loadFailed = stringResource(R.string.pdf_viewer_pages_2)
    LaunchedEffect(extra.uri) { lines = load()?.lines() ?: listOf(loadFailed) }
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
    onOpen: (String, String) -> Unit,
) {
    val state by online.uiState.collectAsStateWithLifecycle()
    val sectionLocals = LocalSharedLocals.current
    val sectionOrigins = sectionLocals?.origins
    val sectionPageId = sectionLocals?.pageIdState?.value
    val id = info.seriesId ?: return
    SideEffect(id) { online.loadSeries(id, info.code) }
    val works = state.seriesWorks[id]
    if (works == null) {
        // 一次骨架占位：标题行（含系列标签）先占好位，作品到了整栏替换，不闪烁、不跳动
        val uriHandler = LocalUriHandler.current
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.work_screen_uri_handler_1), style = MaterialTheme.typography.titleSmall)
                info.series?.let { name ->
                    Pill(name, kindContainer("series"), icon = kindIcon("series"), actions = seriesActions(info) { runCatching { uriHandler.openUri(it) } }) { onSearch(name) }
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
    // 弹窗绑定来源详情：切到别的作品时清掉不属于它的待弹弹窗，不悬空错位
    SideEffect(info.code, state.seriesDialog?.fromCode) {
        online.clearSeriesDialogIfFromOther(info.code)
    }
    state.seriesDialog?.takeIf { it.fromCode == info.code }?.let { dialog ->
        val unsure = (dialog as? com.nlhaiuy.asplayer.SeriesDialog.Unsure)?.result
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { online.dismissSeriesDialog() },
            title = if (dialog is com.nlhaiuy.asplayer.SeriesDialog.NotFound) {
                null
            } else {
                { Text(stringResource(R.string.work_screen_unsure_1)) }
            },
            text = {
                Text(
                    when (dialog) {
                        is com.nlhaiuy.asplayer.SeriesDialog.Unsure ->
                            com.nlhaiuy.asplayer.data.seriesUnsureMessage(dialog.result).text()
                        is com.nlhaiuy.asplayer.SeriesDialog.Offline ->
                            stringResource(R.string.work_screen_unsure_2, dialog.code)
                        is com.nlhaiuy.asplayer.SeriesDialog.NotFound ->
                            stringResource(R.string.work_screen_unsure_3, dialog.code)
                    },
                )
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    if (dialog !is com.nlhaiuy.asplayer.SeriesDialog.NotFound) {
                        RetryTextButton {
                            online.dismissSeriesDialog()
                            openSeries(
                                online, navigator, dialog.code, info.code,
                                sectionOrigins, sectionPageId,
                                retry = unsure != null,
                            )
                        }
                    }
                    androidx.compose.material3.TextButton({
                        online.dismissSeriesDialog()
                        navigator.pushAllSitesSearch(dialog.code)
                    }, ButtonDefaults.shapes()) { Text(stringResource(R.string.common_all_sites_search)) }
                    androidx.compose.material3.TextButton({
                        online.dismissSeriesDialog()
                        runCatching { uriHandler.openUri(com.nlhaiuy.asplayer.core.WorkCode.pageUrl(dialog.code)) }
                    }, ButtonDefaults.shapes()) { Text(stringResource(R.string.common_open_dlsite)) }
                }
            },
            dismissButton = { androidx.compose.material3.TextButton({ online.dismissSeriesDialog() }, ButtonDefaults.shapes()) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // 标题行：“系列 · n 部”后面跟系列标签：点一下搜索，长按在 DLsite 打开系列页面
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.work_screen_unsure_4, works.size), style = MaterialTheme.typography.titleSmall)
            info.series?.let { name ->
                Pill(name, kindContainer("series"), icon = kindIcon("series"), actions = seriesActions(info) { runCatching { uriHandler.openUri(it) } }) { onSearch(name) }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // 屏幕上看得到的几部，后台提前查好“哪个站点有”，点的时候就是现成的（封面不显示标记）
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            LaunchedEffect(works) {
                // 只观察可见下标区间（打包 Long），滚动逐帧不分配 codes List（审计 23）；
                // 区间变化才按 works 取码预取，与旧逐帧建表去重等价
                snapshotFlow {
                    val visible = listState.layoutInfo.visibleItemsInfo
                    if (visible.isEmpty()) -1L
                    else (visible.first().index.toLong() shl 32) or visible.last().index.toLong()
                }.collect { packed ->
                    if (packed >= 0L) {
                        val from = (packed shr 32).toInt().coerceIn(0, works.size)
                        val to = packed.toInt()
                        online.prefetchSeries(
                            works.subList(from, (to + 1).coerceAtMost(works.size))
                                .map { it.code }
                                .filter { it != info.code },
                        )
                    }
                }
            }
            val seriesLocals = LocalSharedLocals.current
            val origins = seriesLocals?.origins
            val pageId = seriesLocals?.pageIdState?.value ?: ""
            Box {
            // 系列行保留 LazyRow（审计 22 逐处核对后唯一不改）：系列部数无界，
            // 每卡注册共享元素且靠可见区间预查落点；改 Row 急切组合会让全部
            // 卡片同时注册共享元素、预查范围从可见区扩大到全系列，改变转场
            // 注册语义而非仅性能取舍。其余九处有界小行已改 Row。
            androidx.compose.foundation.lazy.LazyRow(state = listState, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(works, key = { it.code }, contentType = { "series-work" }) { work ->
                    val current = work.code == info.code
                    var menu by remember { mutableStateOf(false) }
                    // 共享封面只在落点已知时注册：本地已有用本地 key，在线用预查命中的
                    // 分区 key（与目标详情同一个），同图不同地址也按 RJ 号对齐。
                    // 预查还没回来/没收录就不注册，点按走原查找、普通转场。
                    // 可见卡片约三张、只注册封面一处，且不在标签页选中切换帧，
                    // 不重演整页卡片同时翻转注册的卡顿；屏外卡片由可见性延迟挂载挡住。
                    val hit = state.seriesLookup[work.code]?.firstOrNull()
                    val targetCoverKey = if (current) null else localCoverKeyFor(work.code)
                        ?: hit?.work?.let { onlineCoverKey(it.id) }
                        ?: hit?.post?.let { siteCoverKey(hit.siteKey, it.key) }
                    Box {
                    Column(Modifier.width(120.dp).sharedContainer(seriesLocals, targetCoverKey, detail = false).combinedClickable(
                        onClick = {
                            if (!current) {
                                if (targetCoverKey != null) origins?.set(targetCoverKey, pageId)
                                onOpen(work.code, info.code)
                            }
                        },
                        onLongClick = { menu = true },
                    )) {
                        Box(Modifier.size(120.dp)) {
                            SharedCover(seriesLocals, targetCoverKey, detail = false, Modifier.size(120.dp), corner = 20.dp) {
                                Cover(work.coverUrl, Modifier.size(120.dp), corner = 20.dp, crossfade = false)
                            }
                            // RJ 号封面左上；当前部与「当前」标记并排，不重叠
                            Row(
                                Modifier.align(Alignment.TopStart).padding(6.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                // 当前部只留「当前」标记，不显示 RJ 号
                                if (current) CoverTag(stringResource(R.string.work_screen_target_cover_key_1)) else CoverTag(work.code)
                            }
                            // 标题/日期叠在封面底部，渐变遮罩保可读（照继续收听封面内样式）
                            Box(
                                Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(min = 72.dp)
                                    .clip(RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp))
                                    .background(CoverScrimBrush)
                                    .padding(start = 8.dp, end = 8.dp, top = 18.dp, bottom = 8.dp),
                            ) {
                                Column(Modifier.align(Alignment.BottomStart)) {
                                    Text(
                                        work.title,
                                        Modifier.sharedTitle(seriesLocals, targetCoverKey, detail = false),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = androidx.compose.ui.graphics.Color.White,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    // 声优一行（DLsite 系列数据 voice_by），日期同行右侧
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            work.voices.joinToString("、"),
                                            Modifier.weight(1f),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.8f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        work.releaseDate?.take(7)?.let { date ->
                                            Text(
                                                date,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.8f),
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    AppDropdownMenu(menu, { menu = false }) {
                        AppMenuItem(stringResource(R.string.common_all_sites_search), { menu = false; navigator.pushAllSitesSearch(work.code) }, icon = R.drawable.ic_search_rounded_fill0)
                    }
                    }
                }
            }
            // 查找中非模态指示：浮在系列栏右上，不挡操作、不用点掉，结果回来自动消失
            state.seriesSearching?.takeIf { it.fromCode == info.code }?.let { searching ->
                Surface(
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 4.dp),
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shadowElevation = 2.dp,
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AppLoadingIndicator(Modifier.size(14.dp))
                        Text(stringResource(R.string.work_screen_target_cover_key_2, searching.code), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            }
        }
    }
}

/** 系列标签的长按菜单：DLsite 系列页（复制由芯片菜单通用注入）。 */
@Composable
internal fun seriesActions(info: com.nlhaiuy.asplayer.core.WorkInfo, open: (String) -> Unit): List<Pair<String, () -> Unit>> {
    val id = info.seriesId ?: return emptyList()
    if (info.series == null) return emptyList()
    return listOf(
        stringResource(R.string.work_screen_id_1) to { open("https://www.dlsite.com/maniax/fsr/=/title_id/$id/order/release_d/ana_flg/all/from/work.series/") },
    )
}
