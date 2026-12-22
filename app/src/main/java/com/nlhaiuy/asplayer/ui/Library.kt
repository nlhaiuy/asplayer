@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nlhaiuy.asplayer.ui

import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.nlhaiuy.asplayer.core.PartitionNames
import com.nlhaiuy.asplayer.core.OnlineKinds
import com.nlhaiuy.asplayer.core.PROGRESS
import com.nlhaiuy.asplayer.core.WorkCode
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Public
import androidx.compose.ui.platform.LocalUriHandler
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
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    var view by rememberSaveable { mutableStateOf(LibraryView.WORKS) }
    var sort by rememberSaveable { mutableStateOf(SortMode.ADDED) }
    var sortMenu by remember { mutableStateOf(false) }
    var markedFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var favSheet by remember { mutableStateOf(false) }
    val onlineState by online.uiState.collectAsStateWithLifecycle()
    // 根部搜索照 Sona 原地展开：页内状态，不压栈；下钻目的地（系列/标签跳转）仍自带搜索词
    var localSearch by rememberSaveable { mutableStateOf(false) }
    val searching = searchQuery != null || localSearch
    var query by rememberSaveable { mutableStateOf(searchQuery.orEmpty()) }
    Nav3Back(enabled = localSearch) { localSearch = false; query = "" }
    // 快捷卡片小分区：发现 / 收藏 / 历史（与在线/站点分区命名一致）（播放过的，按最近播放排），页内状态
    val shelf = state.shelf
    val allWorks = state.works
    val works = remember(allWorks, shelf, state.localFavorites, state.playedAt, state.localProgress, markedFilter) {
        when (shelf) {
            "favorites" -> allWorks.filter { it.key in state.localFavorites }
            "marked" -> allWorks.filter {
                val progress = state.localProgress[it.key]
                progress != null && (markedFilter == null || progress == markedFilter)
            }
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
    PartitionPage(
        partitionKey = "local",
        online = online,
        navigator = navigator,
        onSettings = onSettings,
        collapse = collapse,
        list = currentList,
        searching = searching,
        // 根部打开搜索是叠搜索下钻目的地，搜索页关闭就是弹栈回上一层
        onSearch = {
            when {
                searchQuery != null -> navigator.popTop()
                localSearch -> { localSearch = false; query = "" }
                else -> localSearch = true
            }
        },
        busy = (state.scanning && !pulled) || state.fetching,
        searchField = {
            SearchField(
                query, focus = query.isEmpty(),
                trailing = {
                    IconButton({ favSheet = true }) { Icon(Icons.Outlined.BookmarkBorder, "我的标签收藏") }
                },
            ) { query = it }
        },
        searchArea = {
            if (searching && query.isNotBlank()) {
                val suggestions = onlineState.favorites
                    .filter { it.name.isNotBlank() && it.name.contains(query.trim(), ignoreCase = true) }
                    .distinctBy { it.kind + it.name }.take(8)
                if (suggestions.isNotEmpty()) {
                    LazyRow(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(suggestions, key = { it.kind + ":" + it.name }, contentType = { "suggest" }) { fav ->
                            Pill(fav.name, kindContainer(fav.kind), actions = online.pillActions(fav.kind, fav.name, fav.id)) {
                                query = fav.name
                            }
                        }
                    }
                }
            }
        },
        tiles = listOf(
            PartitionTile({ discoverTile("发现", it) }) { library.setShelf("all") },
            PartitionTile({ progressTile(it) }) { library.setShelf("marked") },
            PartitionTile({ favoritesTile(it) }) { library.setShelf("favorites") },
            PartitionTile({ historyTile(it) }) { library.setShelf("history") },
        ),
        tabs = {
            // 与其他分区统一：全部显示视图页签，收藏不显示，历史只显示清除历史
            when (shelf) {
                "marked" -> SonaTabStrip {
                    item(key = "marked-all", contentType = "tab") {
                        SonaTab("全部 ${state.localProgress.size}", markedFilter == null) { markedFilter = null }
                    }
                    PROGRESS.forEach { (key, label) ->
                        item(key = "marked-$key", contentType = "tab") {
                            val count = state.localProgress.values.count { it == key }
                            SonaTab("$label $count", markedFilter == key) { markedFilter = key }
                        }
                    }
                }
                "favorites" -> Unit
                "history" -> SonaTabStrip {
                    item(key = "clear-history", contentType = "tab") { SonaTab("清除历史", false) { library.clearHistory() } }
                }
                else -> SonaTabsRow(LibraryView.entries.map { it.label }, pagerState, onReselect = scrollTop) {
                Box(Modifier.padding(end = 4.dp)) {
                    IconButton({ sortMenu = true }, androidx.compose.material3.IconButtonDefaults.shapes()) {
                        Icon(Icons.AutoMirrored.Outlined.Sort, "排序")
                    }
                    DropdownMenu(sortMenu, { sortMenu = false }) {
                        SortMode.entries.forEach { mode ->
                            AppMenuItem(mode.label, { sort = mode; sortMenu = false }, checked = mode == sort)
                        }
                    }
                }
            }
            }
        },
    ) {
        // 收藏/历史只看作品网格：回作品页并禁横滑，与其他分区一致
        LaunchedEffect(shelf) { if (shelf != "all") view = LibraryView.WORKS }
        TabPager(pagerState, userScrollEnabled = shelf == "all") { page ->
                val pageView = LibraryView.entries[page]
                when (pageView) {
            LibraryView.WORKS -> {
                val shown = remember(works, query, sort, state.playedAt) {
                    sorted(if (query.isBlank()) works else works.filter { it.matches(query) }, sort, state.playedAt)
                }
                // 继续收听实时取数：清历史/新播放后当场更新；只在全部小分区显示。
                // 听完的作品保留（点击重播），入选只看最近播放。行高固定，内容变化不改变下方网格位置。
                val recent = remember(allWorks, shelf, state.playedAt) {
                    if (shelf != "all") emptyList()
                    else allWorks
                        .filter { it.key in state.playedAt }
                        .sortedByDescending { state.playedAt[it.key] }
                        .take(10)
                }
                Box(Modifier.fillMaxSize()) {
                    // 空状态也是网格里的一项（可下拉重新扫描）；首次载入完成前不组合空网格
                    if (works.isNotEmpty() || !state.loading) {
                        WorkGrid(
                                library, playback, navigator, shown, if (query.isBlank()) recent else emptyList(),
                                collapse, refreshing, onPull,
                                showAllTitle = shelf == "all" && query.isBlank(),
                                positions = state.positions,
                                finished = state.finished,
                                lastTrack = state.lastTrack,
                                workLastTracks = state.workLastTracks,
                                playingUri = playbackState.playerState.track?.uri,
                                playing = playbackState.playerState.playing,
                                localFavorites = state.localFavorites,
                                localProgress = state.localProgress,
                                empty = {
                                    when {
                                        works.isNotEmpty() -> Hint("没有匹配的作品")
                                        shelf == "favorites" -> EmptyContent("还没有收藏，在作品页点爱心就会出现在这里")
                                        shelf == "marked" -> EmptyContent("还没有标记进度，在作品页点想听或进度就会出现在这里")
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
            LibraryView.TRACKS -> {
                val matched = remember(works, query) {
                    works.flatMap { work ->
                        if (query.isBlank() || work.matches(query)) work.work.tracks
                        else work.work.tracks.filter { it.title.contains(query, true) || it.fileName.contains(query, true) }
                    }
                }
                val list = rememberSaveable(pageView, saver = LazyListState.Saver) { LazyListState() }.also { listStates[pageView] = it }
                PullListPage(
                    list, collapse, refreshing, onPull, listPadding,
                    emptyContent = if (matched.isEmpty()) ({ Hint("没有匹配的曲目") }) else null,
                ) { tracks(library, playback, matched, playbackState.playerState.track?.uri, state.finished) }
            }
            else -> {
                val groups = remember(works, pageView, query) { facets(works, pageView, query) }
                val list = rememberSaveable(pageView, saver = LazyListState.Saver) { LazyListState() }.also { listStates[pageView] = it }
                PullListPage(
                    list, collapse, refreshing, onPull, listPadding,
                    emptyContent = if (groups.isEmpty()) ({ Hint("获取到作品资料后在这里分类") }) else null,
                ) {
                    items(groups, key = { it.first }, contentType = { "facet" }) { (name, count) ->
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
    if (favSheet) FavoritesSheet(
        online, navigator, "",
        onDismiss = { favSheet = false },
        onPick = { query = it },
    )
}


/** 搜索框：带类型的词条（`$tag:名称$` 等）以芯片的形式放在输入框里，点芯片或在空输入框里按退格删掉，普通文字接在后面。 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun SearchField(query: String, focus: Boolean, hint: String = "标题、RJ 号、社团、声优、标签", trailing: (@Composable () -> Unit)? = null, onSubmit: (() -> Unit)? = null, onChange: (String) -> Unit) {
    val requester = remember { FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { if (focus) requester.requestFocus() }
    val syntax = com.nlhaiuy.asplayer.core.SearchSyntax
    val chips = syntax.typedTokens(query)
    val plain = syntax.plainText(query)
    // 外部改了内容（比如点联想填入词条）时，光标放到末尾，方便接着输入
    var value by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(plain, androidx.compose.ui.text.TextRange(plain.length))) }
    if (value.text != plain) value = androidx.compose.ui.text.input.TextFieldValue(plain, androidx.compose.ui.text.TextRange(plain.length))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    androidx.compose.foundation.text.BasicTextField(
        value = value,
        onValueChange = {
            value = it
            if (it.text != plain) onChange(syntax.compose(chips, it.text))
        },
        modifier = Modifier.weight(1f).height(56.dp).focusRequester(requester)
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
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { onSubmit?.invoke(); keyboard?.hide() }),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
        decorationBox = { inner ->
            // 照 Sona：无底色无描边，标题变可编辑文本；词条芯片自带底色仍看得出形状
            Row(
                Modifier.fillMaxWidth().height(56.dp),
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
                        if (value.text.isEmpty() && chips.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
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
    showAllTitle: Boolean = false,
    positions: Map<String, Long> = emptyMap(),
    finished: Set<String> = emptySet(),
    lastTrack: String? = null,
    workLastTracks: Map<String, String> = emptyMap(),
    playingUri: String? = null,
    playing: Boolean = false,
    localFavorites: Set<String> = emptySet(),
    localProgress: Map<String, String> = emptyMap(),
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
        header = {
            if (recent.isNotEmpty() || showAllTitle) {
                item(span = { GridItemSpan(maxLineSpan) }, contentType = "recent") {
                    Column {
                        if (recent.isNotEmpty()) {
                            // 下距 16 与「全部作品」标题到网格卡（bottom 0 + 网格纵距 16）一致
                            SectionTitle("继续收听", top = 0.dp, bottom = 16.dp, start = 0.dp)
                            val rowState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
                            val ifResumed = rememberIfResumed()
                            LazyRow(
                                state = rowState,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(horizontal = 0.dp),
                            ) {
                                items(recent, key = { it.key }, contentType = { "recent-work" }) { item ->
                                    val tracks = item.work.tracks
                                    // 按该作品自己的记录选曲（无记录时全局上次曲目在组内才作种子），
                                    // 与点击 resumeWork 同一落点，进度条/曲目名与实际续播一致
                                    val resumeIndex = com.nlhaiuy.asplayer.core.Resume.resumeIndex(
                                        tracks, workLastTracks[item.key] ?: lastTrack,
                                        { positions[it] ?: 0L }, finished,
                                    )
                                    val resumeTrack = tracks.getOrNull(resumeIndex)
                                    val fraction = com.nlhaiuy.asplayer.core.Resume.progressFraction(
                                        tracks, resumeTrack?.uri, { positions[it] ?: 0L }, finished,
                                    )
                                    val isPlayingWork = playing && tracks.any { it.uri == playingUri }
                                    Column(
                                        Modifier.width(120.dp)
                                            .clip(RoundedCornerShape(24.dp))
                                            .clickable(
                                                role = androidx.compose.ui.semantics.Role.Button,
                                                onClickLabel = "继续收听 ${item.title}",
                                            ) { ifResumed { playback.resumeWork(item) } }
                                            .semantics {
                                                contentDescription = "继续收听 ${item.title}" +
                                                    (resumeTrack?.let { "，从 ${it.title} 续播" } ?: "")
                                            },
                                    ) {
                                        Box(Modifier.size(120.dp)) {
                                            Cover(item.cover, Modifier.size(120.dp), corner = 24.dp)
                                            // 标题/曲目名/进度叠在封面底部，渐变遮罩保可读
                                            Box(
                                                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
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
                                                        item.title,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = androidx.compose.ui.graphics.Color.White,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    resumeTrack?.let { track ->
                                                        Text(
                                                            track.title,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.8f),
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                    if (fraction > 0f) {
                                                        androidx.compose.material3.LinearProgressIndicator(
                                                            progress = { fraction },
                                                            Modifier.fillMaxWidth().padding(top = 6.dp).height(3.dp)
                                                                .clip(RoundedCornerShape(2.dp)),
                                                            color = androidx.compose.ui.graphics.Color.White,
                                                            trackColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.35f),
                                                            // 去掉两端小圆点，只留细线
                                                            drawStopIndicator = {},
                                                        )
                                                    }
                                                }
                                            }
                                            if (isPlayingWork) {
                                                Icon(
                                                    Icons.Rounded.GraphicEq,
                                                    "正在播放",
                                                    Modifier.align(Alignment.TopEnd).padding(6.dp)
                                                        .size(20.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.primary)
                                                        .padding(3.dp),
                                                    tint = MaterialTheme.colorScheme.onPrimary,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (showAllTitle) SectionTitle("全部作品", top = if (recent.isNotEmpty()) 16.dp else 0.dp, bottom = 0.dp, start = 0.dp)
                    }
                }
            }
        },
        empty = empty,
    ) { item ->
        // 卡片长按菜单与站点分区统一：收藏/想听/全站搜索/浏览器/DLsite
        var cardMenu by remember(item.key) { mutableStateOf(false) }
        val uriHandler = LocalUriHandler.current
        Box {
            WorkCard(
                WorkCardModel(
                    coverKey = localCoverKey(item.key),
                    cover = item.cover,
                    title = item.title,
                    subtitle = item.circle ?: if (item.voices.isEmpty()) "${item.work.tracks.size} 首" else "",
                    trailingSubtitle = item.voices.joinToString("、").takeIf { it.isNotEmpty() },
                    code = item.code,
                    onLongClick = { cardMenu = true },
                    onClick = { library.openWork(item.key); navigator.openWork(item.key) },
                ),
                Modifier.animateItem(),
            )
            DropdownMenu(cardMenu, { cardMenu = false }) {
                val fav = item.key in localFavorites
                AppMenuItem(
                    if (fav) "取消收藏" else "收藏",
                    { cardMenu = false; library.toggleLocalFavorite(item.key) },
                    icon = if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                )
                val prog = localProgress[item.key]
                AppMenuItem(
                    if (prog == "marked") "取消想听" else "想听",
                    {
                        cardMenu = false
                        library.setLocalProgress(item.key, if (prog == "marked") null else "marked")
                    },
                    icon = Icons.Rounded.Headphones,
                )
                item.code?.let { code ->
                    AppMenuItem(
                        "全站搜索",
                        { cardMenu = false; navigator.pushAllSitesSearch(code) },
                        icon = Icons.Rounded.Search,
                    )
                    AppMenuItem(
                        "在 ${PartitionNames.ASMR} 打开",
                        { cardMenu = false; runCatching { uriHandler.openUri("https://asmr.one/work/$code") } },
                        icon = Icons.Rounded.Public,
                    )
                    AppMenuItem(
                        "在 DLsite 打开",
                        { cardMenu = false; runCatching { uriHandler.openUri(WorkCode.pageUrl(code)) } },
                        icon = Icons.Rounded.Public,
                    )
                }
            }
        }
    }
}

@Composable
internal fun TrackItem(library: LibraryViewModel, playback: PlaybackViewModel, list: List<Track>, index: Int, playing: Boolean, finished: Boolean, showCover: Boolean = true, stripNumber: Boolean = false) {
    // 播放/已听状态由父级 collect 一次传入布尔值，行内不再各自订阅全量 StateFlow
    val track = list[index]
    val state = trackStateOf(playing, finished)
    var info by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var menuOffset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val work = library.workOf(track.uri)
    val details = listOfNotNull(
        // 跨作品的列表显示声优，作品页内显示格式
        if (showCover) work?.voices?.joinToString("、")?.ifEmpty { null } ?: work?.circle
        else track.fileName.substringAfterLast('.', "").uppercase().ifEmpty { null },
        track.durationMs.takeIf { it > 0 }?.let(TextRules::time),
        // 作品页内已听用左侧打勾表示；跨作品的列表左侧是封面，已听写在文字里
        if (showCover && state == TrackState.Finished) "已听" else null,
    ).joinToString(" · ")
    // 与 ASMRONE、站点的曲目行同一个 TrackRow；操作统一长按菜单，不放三点按钮
    Box {
        TrackRow(
            title = if (stripNumber) stripLeadingTrackNumber(track.title) else track.title,
            subtitle = details.ifEmpty { null },
            state = state,
            hasSubtitle = track.subtitleUri != null,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            titlePadding = PaddingValues(horizontal = if (showCover) 16.dp else 12.dp),
            titleMaxLines = if (showCover) 1 else 2,
            // 作品详情目录行首编号（组内顺序）；跨作品曲目页带封面，不编号
            number = if (showCover) null else index + 1,
            leading = if (showCover) ({ Cover(library.coverOf(track.uri), Modifier.size(56.dp), corner = 12.dp) }) else null,
            onLongClick = { offset -> menuOffset = offset; menu = true },
        ) { playback.play(list, index) }
        DropdownMenu(
            menu, { menu = false },
            offset = with(density) { androidx.compose.ui.unit.DpOffset(menuOffset.x.toDp(), menuOffset.y.toDp()) },
        ) {
            TrackQueueMenuItems(playback, track) { menu = false }
            AppMenuItem("歌曲信息", { info = true; menu = false }, icon = Icons.Rounded.Info)
        }
    }
    if (info) TrackInfoSheet(library, track) { info = false }
}

private fun LazyListScope.tracks(library: LibraryViewModel, playback: PlaybackViewModel, list: List<Track>, playingUri: String?, finished: Set<String>) {
    itemsIndexed(list, key = { _, t -> t.uri }, contentType = { _, _ -> "track" }) { index, track ->
        TrackItem(library, playback, list, index, playing = track.uri == playingUri, finished = track.uri in finished)
    }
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
