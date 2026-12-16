@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nlhaiuy.asplayer.ui

import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Info
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nlhaiuy.asplayer.LibraryViewModel
import com.nlhaiuy.asplayer.OnlineViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.PlaybackViewModel
import com.nlhaiuy.asplayer.WorkItem
import com.nlhaiuy.asplayer.core.OnlineKinds
import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.core.Track
import kotlinx.coroutines.launch

private enum class LibraryView(val label: String) {
    WORKS("作品"), TRACKS("曲目"), VOICES("声优"), CIRCLES("社团"), TAGS("标签")
}

private enum class SortMode(val label: String) {
    ADDED("最近添加"), PLAYED("最近播放"), NAME("名称"), RELEASED("发售日期")
}

private fun sorted(list: List<WorkItem>, mode: SortMode, played: Map<String, Long>): List<WorkItem> = when (mode) {
    SortMode.ADDED -> list.sortedByDescending { it.work.addedAt }
    SortMode.PLAYED -> list.sortedByDescending { played[it.key] ?: 0L }
    SortMode.NAME -> list.sortedWith { a, b -> TextRules.naturalOrder.compare(a.title, b.title) }
    SortMode.RELEASED -> list.sortedByDescending { it.info?.releaseDate.orEmpty() }
}

@Composable
/**
 * 本地音声库分区根（[searchQuery] 为 null，小分区页内切换）或搜索下钻目的地
 * （自带搜索词，返回弹回上一层）。根部与小分区不注册返回拦截，系统返回直接退出。
 */
fun LibraryScreen(
    library: LibraryViewModel,
    online: OnlineViewModel,
    playback: PlaybackViewModel,
    navigator: Navigator,
    onSettings: () -> Unit,
    searchQuery: String? = null,
    onAddFolder: () -> Unit,
) {
    val state by library.uiState.collectAsStateWithLifecycle()
    var view by rememberSaveable { mutableStateOf(LibraryView.WORKS) }
    var sort by rememberSaveable { mutableStateOf(SortMode.ADDED) }
    var sortMenu by remember { mutableStateOf(false) }
    val searching = searchQuery != null
    var query by rememberSaveable { mutableStateOf(searchQuery.orEmpty()) }
    // 快捷卡片小分区：全部 / 收藏 / 历史（播放过的，按最近播放排），页内状态
    val shelf = state.shelf
    var account by remember { mutableStateOf(false) }
    val allWorks = state.works
    val works = remember(allWorks, shelf, state.localFavorites, state.playedAt) {
        when (shelf) {
            "favorites" -> allWorks.filter { it.key in state.localFavorites }
            "history" -> allWorks.filter { it.key in state.playedAt }.sortedByDescending { state.playedAt[it.key] }
            else -> allWorks
        }
    }
    val bottom = LocalBottomInset.current
    // 下拉刷新 = 重新扫描文件夹。只有用户下拉触发的扫描才撑开指示器，启动时的自动扫描不抢界面。
    var pulled by remember { mutableStateOf(false) }
    // 下拉那一刻的曲目集合：扫描结束后和新的对比，告诉用户有没有变化
    var pullBaseline by remember { mutableStateOf<Set<String>?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val latestTracks by androidx.compose.runtime.rememberUpdatedState(state.works)
    LaunchedEffect(state.scanning) {
        if (state.scanning) return@LaunchedEffect
        val before = pullBaseline
        if (pulled && before != null) {
            val now = latestTracks.flatMap { w -> w.work.tracks.map { it.uri } }.toSet()
            android.widget.Toast.makeText(context, scanSummary(latestTracks.size, before, now), android.widget.Toast.LENGTH_SHORT).show()
        }
        pulled = false
        pullBaseline = null
    }
    val refreshing = state.scanning && pulled
    val onPull = {
        pulled = true
        pullBaseline = state.works.flatMap { w -> w.work.tracks.map { it.uri } }.toSet()
        com.nlhaiuy.asplayer.diagnostics.DebugLog.log("pull") { "本地下拉重新扫描 作品=${state.works.size} 曲目=${pullBaseline?.size}" }
        library.rescan()
    }

    if (account) AccountSheet(online, "local") { account = false }

    val collapse = rememberCollapsingHeaderState()
    var gridRef by remember { mutableStateOf<LazyGridState?>(null) }
    val listStates = remember { mutableMapOf<LibraryView, LazyListState>() }
    val currentList = { if (view == LibraryView.WORKS) gridRef else listStates[view] }
    // 音声库视图官方 PrimaryTabRow + HorizontalPager 联动：每视图一页（同步接线共用）
    val pagerState = rememberSyncedPagerState(
        initialPage = view.ordinal,
        pageCount = LibraryView.entries.size,
        selectedIndex = view.ordinal,
    ) { view = LibraryView.entries[it] }
    val scrollTop = rememberScrollTop(collapse, currentList)
    val listPadding = PaddingValues(top = 8.dp, bottom = bottom + 96.dp)
    Box(Modifier.fillMaxSize()) {
    CollapsingListPage(collapse, currentList, header = {
        Header(
            sourceLabel("local"),
            sources = online,
            navigator = navigator,
            actions = {
                HeaderActions(
                    busy = (state.scanning && !pulled) || state.fetching,
                    searching = searching,
                    onSearch = {
                        // 根部打开搜索是叠搜索下钻目的地，搜索页关闭就是弹栈回上一层
                        if (searching) navigator.popTop() else navigator.openLibrarySearch("")
                    },
                    onSettings = onSettings,
                    online = online,
                    navigator = navigator,
                ) { account = true }
            },
        ) {
            if (searching) SearchField(query, focus = query.isEmpty()) { query = it }
            ShortcutRow(
                listOf(
                    // 小分区同级页内切换、无转场；搜索下钻页点卡片弹回分区根再切换
                    discoverTile("全部") {
                        library.setShelf("all"); if (searching) navigator.popToPartitionRoot("local")
                    },
                    favoritesTile() {
                        library.setShelf("favorites"); if (searching) navigator.popToPartitionRoot("local")
                    },
                    historyTile() {
                        library.setShelf("history"); if (searching) navigator.popToPartitionRoot("local")
                    },
                ),
                Modifier.collapsingHeader(collapse),
            )
            SonaTabsRow(LibraryView.entries.map { it.label }, pagerState, onReselect = scrollTop) {
                Box(Modifier.padding(end = 4.dp)) {
                    IconButton({ sortMenu = true }, androidx.compose.material3.IconButtonDefaults.shapes()) {
                        Icon(Icons.AutoMirrored.Outlined.Sort, "排序")
                    }
                    DropdownMenu(sortMenu, { sortMenu = false }) {
                        SortMode.entries.forEach { mode ->
                            DropdownMenuItem(
                                { Text(mode.label) },
                                { sort = mode; sortMenu = false },
                                trailingIcon = { if (mode == sort) Icon(Icons.Rounded.Check, "已选") },
                            )
                        }
                    }
                }
            }
        }
    }, content = {
            // 空状态只是页内覆盖提示，Pager 常驻：没作品也能滑页签、收快捷卡片
            androidx.compose.foundation.pager.HorizontalPager(
                state = pagerState, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1,
            ) { page ->
                val pageView = LibraryView.entries[page]
                when (pageView) {
            LibraryView.WORKS -> {
                val shown = remember(works, query, sort, state.playedAt) {
                    sorted(if (query.isBlank()) works else works.filter { it.matches(query) }, sort, state.playedAt)
                }
                // 继续收听只取进入音声库时的快照：点进作品播放后返回，行内容变化会让下面整片位移。
                // 空状态下 Pager 也常驻，快照等有作品时再取（works.isEmpty() 作 key 重新初始化）
                val recentKeys = rememberSaveable(works.isEmpty()) {
                    works.filter { it.key in state.playedAt }.sortedByDescending { state.playedAt[it.key] }.take(10).map { it.key }
                }
                val recent = remember(works, recentKeys) { recentKeys.mapNotNull { k -> works.firstOrNull { it.key == k } } }
                Box(Modifier.fillMaxSize()) {
                    // 空状态也是网格里的一项（可下拉重新扫描）；首次载入完成前不组合空网格
                    if (works.isNotEmpty() || !state.loading) {
                        androidx.compose.runtime.CompositionLocalProvider(LocalSharedCoverEnabled provides (page == pagerState.currentPage)) {
                            WorkGrid(
                                library, playback, navigator, shown, if (query.isBlank()) recent else emptyList(),
                                collapse, refreshing, onPull,
                                empty = {
                                    when {
                                        works.isNotEmpty() -> Hint("没有匹配的作品")
                                        shelf == "favorites" -> EmptyContent("还没有收藏，在作品页点爱心就会出现在这里")
                                        shelf == "history" -> EmptyContent("还没有播放过的作品")
                                        else -> EmptyContent(
                                            if (state.scanning) "正在扫描…"
                                            else "添加存放音声的文件夹。\n文件夹名带 RJ 号会自动获取封面和作品资料，同名字幕自动匹配。",
                                            actionLabel = "选择文件夹",
                                            onAction = onAddFolder,
                                        )
                                    }
                                },
                            ) { gridRef = it }
                        }
                    }
                }
            }
            LibraryView.TRACKS -> {
                val matched = remember(works, query) {
                    works.flatMap { work ->
                        if (query.isBlank() || work.matches(query)) work.work.tracks
                        else work.work.tracks.filter { it.title.contains(query, true) || it.fileName.contains(query, true) }
                    }
                }
                val list = rememberSaveable(pageView, saver = LazyListState.Saver) { LazyListState() }.also { listStates[pageView] = it }
                RubberBandPullToRefreshBox(refreshing, onPull, Modifier.fillMaxSize()) { overscroll ->
                    LazyColumn(
                        Modifier.fillMaxSize().expandHeaderFirst(collapse, list),
                        state = list,
                        overscrollEffect = overscroll,
                        contentPadding = rememberPullFillPadding(list, listPadding),
                    ) {
                        if (matched.isEmpty()) emptyFillItem(list) { Hint("没有匹配的曲目") }
                        else tracks(library, playback, matched)
                    }
                }
            }
            else -> {
                val groups = remember(works, pageView, query) { facets(works, pageView, query) }
                val list = rememberSaveable(pageView, saver = LazyListState.Saver) { LazyListState() }.also { listStates[pageView] = it }
                RubberBandPullToRefreshBox(refreshing, onPull, Modifier.fillMaxSize()) { overscroll ->
                    LazyColumn(
                        Modifier.fillMaxSize().expandHeaderFirst(collapse, list),
                        state = list,
                        overscrollEffect = overscroll,
                        contentPadding = rememberPullFillPadding(list, listPadding),
                    ) {
                        if (groups.isEmpty()) {
                            emptyFillItem(list) { Hint("获取到作品资料后在这里分类") }
                        } else {
                            items(groups) { (name, count) ->
                                SettingRow(
                                    name,
                                    padding = 24.dp,
                                    onClick = { navigator.openLibrarySearch(name) },
                                ) { Text("$count", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                        }
                    }
                }
                }
            }
            }
    })
    }
}


/** 搜索框：带类型的词条（`$tag:名称$` 等）以芯片的形式放在输入框里，点芯片或在空输入框里按退格删掉，普通文字接在后面。 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun SearchField(query: String, focus: Boolean, hint: String = "标题、RJ 号、社团、声优、标签", trailing: (@Composable () -> Unit)? = null, onChange: (String) -> Unit) {
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (focus) requester.requestFocus() }
    val syntax = com.nlhaiuy.asplayer.core.SearchSyntax
    val chips = syntax.typedTokens(query)
    val plain = syntax.plainText(query)
    // 外部改了内容（比如点联想填入词条）时，光标放到末尾，方便接着输入
    var value by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(plain, androidx.compose.ui.text.TextRange(plain.length))) }
    if (value.text != plain) value = androidx.compose.ui.text.input.TextFieldValue(plain, androidx.compose.ui.text.TextRange(plain.length))
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = if (trailing == null) 16.dp else 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    androidx.compose.foundation.text.BasicTextField(
        value = value,
        onValueChange = {
            value = it
            if (it.text != plain) onChange(syntax.compose(chips, it.text))
        },
        modifier = Modifier.weight(1f).height(40.dp).focusRequester(requester)
            .onPreviewKeyEvent { event ->
                // 输入框是空的、光标在最前面时按退格，删掉最后一个芯片
                val backspace = event.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
                    event.key == androidx.compose.ui.input.key.Key.Backspace
                if (backspace && chips.isNotEmpty() && value.text.isEmpty()) {
                    onChange(syntax.remove(query, chips.last()))
                    true
                } else false
            },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
        decorationBox = { inner ->
            // 浅一层的底色加细描边：灰色的标签芯片放进来才看得出形状
            Row(
                Modifier.fillMaxWidth().height(40.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                    .padding(start = 6.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 芯片和输入位置在同一个横向滚动的行里：加芯片、打字时自动滚到末尾，输入位置始终看得到；两端有渐隐提示还能滑
                val scroll = androidx.compose.foundation.rememberScrollState()
                LaunchedEffect(chips.size, value.text) { scroll.animateScrollTo(scroll.maxValue) }
                Row(
                    Modifier.weight(1f).fadeEdges(scroll).horizontalScroll(scroll).padding(start = 8.dp, end = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    chips.forEach { token ->
                        val term = syntax.parse(token).firstOrNull() ?: return@forEach
                        SearchChip(term) { onChange(syntax.remove(query, token)) }
                    }
                    Box(Modifier.widthIn(min = 120.dp), Alignment.CenterStart) {
                        if (value.text.isEmpty() && chips.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        inner()
                    }
                }
            }
        },
    )
    trailing?.invoke()
    }
}

/** 搜索框里的词条芯片：颜色和图标跟作品页的标签一致，点一下删除。 */
@Composable
private fun SearchChip(term: com.nlhaiuy.asplayer.core.Term, onRemove: () -> Unit) {
    val kind = term.kind.orEmpty()
    val label = OnlineKinds.label(kind)
    androidx.compose.material3.Surface(
        onClick = onRemove,
        shape = CircleShape,
        color = kindContainer(kind),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            Modifier.heightIn(min = 28.dp).padding(start = 8.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                (if (term.exclude) "排除 " else "") + (if (label.isEmpty()) "" else "$label · ") + term.value,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
            Icon(Icons.Rounded.Close, "删除 ${term.value}", Modifier.size(14.dp))
        }
    }
}

/** 下拉重新扫描完的提示：总数加新增/移除，没变化就明说。 */
internal fun scanSummary(workCount: Int, before: Set<String>, now: Set<String>): String {
    val added = (now - before).size
    val removed = (before - now).size
    val change = when {
        added == 0 && removed == 0 -> "没有变化"
        else -> listOfNotNull(
            "新增 $added 首".takeIf { added > 0 },
            "移除 $removed 首".takeIf { removed > 0 },
        ).joinToString("，")
    }
    return "已重新扫描：$workCount 部作品、${now.size} 首曲目，$change"
}

private fun facets(works: List<WorkItem>, view: LibraryView, query: String): List<Pair<String, Int>> =
    works.flatMap { work ->
        when (view) {
            LibraryView.VOICES -> work.voices
            LibraryView.CIRCLES -> listOfNotNull(work.circle)
            else -> work.info?.tags.orEmpty()
        }.distinct()
    }
        .filter { query.isBlank() || it.contains(query, true) }
        .groupingBy { it }
        .eachCount()
        .toList()
        .sortedByDescending { it.second }

/**
 * 本地作品网格：数据都在内存里，没有分页和加载失败；网格本身交给共用的 [WorksGrid]，
 * 这里提供“继续收听”一行、卡片怎么画，以及下拉做什么（重新扫描）。
 */
@Composable
private fun WorkGrid(
    library: LibraryViewModel,
    playback: PlaybackViewModel,
    navigator: Navigator,
    works: List<WorkItem>,
    recent: List<WorkItem>,
    collapse: CollapsingHeaderState,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    empty: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
    onGrid: (LazyGridState?) -> Unit = {},
) {
    // 滚动状态按目的地保存（Navigation 3 entry saved state），返回时恢复原位置
    val gridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }
    WorksGrid(
        state = gridState,
        count = works.size,
        itemKey = { works[it].key },
        itemAt = { works[it] },
        collapse = collapse,
        onRefresh = onRefresh,
        load = WorksGridLoad(refreshing = refreshing),
        onList = onGrid,
        showTotal = false,
        header = {
            if (recent.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, contentType = "recent") {
                    Column {
                        SectionTitle("继续收听")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(recent, key = { it.key }) { item ->
                                Column(Modifier.width(120.dp).clickable { playback.resumeWork(item) }) {
                                    Cover(item.cover, Modifier.size(120.dp), corner = 24.dp)
                                    Text(
                                        item.title,
                                        Modifier.padding(top = 4.dp),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        SectionTitle("全部作品")
                    }
                }
            }
        },
        empty = empty,
    ) { item ->
        WorkCard(
            cover = item.cover,
            coverKey = localCoverKey(item.key),
            title = item.title,
            subtitle = item.circle ?: if (item.voices.isEmpty()) "${item.work.tracks.size} 首" else "",
            trailingSubtitle = item.voices.joinToString("、").takeIf { it.isNotEmpty() },
            modifier = Modifier.animateItem(),
            onClick = { library.openWork(item.key); navigator.openWork(item.key) },
        ) {
            item.code?.let { CoverTag(it, Modifier.align(Alignment.BottomStart).padding(8.dp)) }
        }
    }
}

@Composable
internal fun TrackItem(library: LibraryViewModel, playback: PlaybackViewModel, list: List<Track>, index: Int, showCover: Boolean = true) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val track = list[index]
    val current = playbackState.playerState.track?.uri == track.uri
    var info by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val work = library.workOf(track.uri)
    val details = listOfNotNull(
        // 跨作品的列表显示声优，作品页内显示格式
        if (showCover) work?.voices?.joinToString("、")?.ifEmpty { null } ?: work?.circle
        else track.fileName.substringAfterLast('.', "").uppercase(),
        track.durationMs.takeIf { it > 0 }?.let(TextRules::time),
        if (track.subtitleUri != null) "字幕" else null,
        if (track.uri in libraryState.finished) "已听" else null,
    ).joinToString(" · ")
    val finished = !current && track.uri in libraryState.finished
    val accent = when {
        current -> MaterialTheme.colorScheme.primary
        finished -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onSurface
    }
    // 与在线/站点目录行共用 DirectoryTrackRow；本地保留封面/序号与菜单，样式不变
    DirectoryTrackRow(
        title = track.title,
        subtitle = details.ifEmpty { null },
        titleStyle = MaterialTheme.typography.titleMedium,
        titleColor = accent,
        contentPadding = PaddingValues(start = if (showCover) 16.dp else 0.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        titlePadding = PaddingValues(start = if (showCover) 16.dp else 12.dp),
        titleMaxLines = if (showCover) 1 else 2,
        leading = {
            if (showCover) {
                Cover(library.coverOf(track.uri), Modifier.size(56.dp), corner = 12.dp)
            } else {
                Text(
                    "${index + 1}",
                    Modifier.width(32.dp),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (current) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        },
        trailing = {
            Box {
                IconButton({ menu = true }, IconButtonDefaults.shapes()) { Icon(Icons.Rounded.MoreVert, "曲目选项") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(
                        { Text("下一首播放") },
                        { playback.playNext(track); menu = false },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null) },
                    )
                    DropdownMenuItem(
                        { Text("加入队列") },
                        { playback.addToQueue(track); menu = false },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
                    )
                    DropdownMenuItem(
                        { Text("歌曲信息") },
                        { info = true; menu = false },
                        leadingIcon = { Icon(Icons.Rounded.Info, null) },
                    )
                }
            }
        },
    ) { playback.play(list, index) }
    if (info) TrackInfoSheet(library, track) { info = false }
}

private fun LazyListScope.tracks(library: LibraryViewModel, playback: PlaybackViewModel, list: List<Track>) {
    itemsIndexed(list, key = { _, t -> t.uri }) { index, _ -> TrackItem(library, playback, list, index) }
}

/** 横向滚动内容两端的渐隐：还能往那个方向滑时，那一端的内容淡出。 */
private fun Modifier.fadeEdges(scroll: androidx.compose.foundation.ScrollState, width: androidx.compose.ui.unit.Dp = 16.dp): Modifier =
    graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val w = width.toPx()
            if (scroll.canScrollBackward) {
                drawRect(
                    androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), 0f, w),
                    size = androidx.compose.ui.geometry.Size(w, size.height),
                    blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                )
            }
            if (scroll.canScrollForward) {
                drawRect(
                    androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), size.width - w, size.width),
                    topLeft = androidx.compose.ui.geometry.Offset(size.width - w, 0f),
                    size = androidx.compose.ui.geometry.Size(w, size.height),
                    blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                )
            }
        }
