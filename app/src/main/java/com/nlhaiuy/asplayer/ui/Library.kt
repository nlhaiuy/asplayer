@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nlhaiuy.asplayer.ui

import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Info
import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nlhaiuy.asplayer.LibraryViewModel
import com.nlhaiuy.asplayer.OnlineViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.PlaybackViewModel
import com.nlhaiuy.asplayer.WorkItem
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
fun LibraryScreen(library: LibraryViewModel, online: OnlineViewModel, playback: PlaybackViewModel, navigator: Navigator, onSettings: () -> Unit, onAddFolder: () -> Unit) {
    val state by library.uiState.collectAsStateWithLifecycle()
    var view by rememberSaveable { mutableStateOf(LibraryView.WORKS) }
    var sort by rememberSaveable { mutableStateOf(SortMode.ADDED) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    val query = state.query
    // 快捷卡片：全部 / 收藏 / 历史（播放过的，按最近播放排）
    var shelf by rememberSaveable { mutableStateOf("all") }
    var account by remember { mutableStateOf(false) }
    val allWorks = state.works
    val works = remember(allWorks, shelf, state.localFavorites, state.playedAt) {
        when (shelf) {
            "favorites" -> allWorks.filter { it.key in state.localFavorites }
            "history" -> allWorks.filter { it.key in state.playedAt }.sortedByDescending { state.playedAt[it.key] }
            else -> allWorks
        }
    }
    val searchOpen = searching || query.isNotEmpty()
    val bottom = LocalBottomInset.current

    fun closeSearch() {
        library.setQuery("")
        searching = false
    }
    BackHandler(enabled = searchOpen) { closeSearch() }
    BackHandler(enabled = !searchOpen && shelf != "all") { shelf = "all" }
    if (account) AccountSheet(online) { account = false }

    val collapse = rememberCollapsingHeaderState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var gridRef by remember { mutableStateOf<LazyGridState?>(null) }
    val listStates = remember { mutableMapOf<LibraryView, LazyListState>() }
    // 音声库视图官方 PrimaryTabRow + HorizontalPager 联动：每视图一页
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(
        initialPage = view.ordinal, pageCount = { LibraryView.entries.size },
    )
    TracePager("音声库视图", pagerState)
    LaunchedEffect(pagerState.currentPage) {
        val target = LibraryView.entries[pagerState.currentPage]
        if (target != view) view = target
    }
    LaunchedEffect(view) {
        if (view.ordinal != pagerState.currentPage && !pagerState.isScrollInProgress) pagerState.animateScrollToPage(view.ordinal)
    }
    fun scrollTop() {
        collapse.open()
        scope.launch {
            if (view == LibraryView.WORKS) gridRef?.animateScrollToItem(0)
            else listStates[view]?.animateScrollToItem(0)
        }
    }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().nestedScroll(collapse.connection)) {
        Header(
            "音声库",
            sources = online,
            navigator = navigator,
            actions = {
                if (state.scanning || state.fetching) LoadingIndicator(Modifier.size(32.dp))
                // 搜索、设置、账号：和 asmr.one 一样的一组图标按钮，按下一个，相邻的让位
                androidx.compose.material3.ButtonGroup(overflowIndicator = {}) {
                    iconItem({ if (searchOpen) closeSearch() else searching = true }) {
                        if (searchOpen) Icon(Icons.Outlined.Close, "关闭搜索") else Icon(Icons.Outlined.Search, "搜索")
                    }
                    iconItem(onSettings) { Icon(Icons.Outlined.Settings, "设置") }
                    accountItem(online, navigator) { account = true }
                }
            },
        ) {
            if (searchOpen) SearchField(query, focus = searching && query.isEmpty()) { library.setQuery(it) }
            ShortcutRow(
                listOf(
                    Tile("全部", Icons.Outlined.Explore, MaterialShapes.Clover4Leaf) { shelf = "all" },
                    Tile("收藏", Icons.Outlined.FavoriteBorder, MaterialShapes.Square) { shelf = "favorites" },
                    Tile("历史", Icons.Outlined.History, MaterialShapes.Cookie6Sided) { shelf = "history" },
                ),
                Modifier.collapsingHeader(collapse),
            )
            Row(Modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                SonaTabs(
                    LibraryView.entries.map { it.label },
                    pagerState,
                    Modifier.weight(1f).padding(start = 12.dp, end = 8.dp),
                ) { scrollTop() }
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

        val listPadding = PaddingValues(top = 8.dp, bottom = bottom + 96.dp)
        // 与在线页统一：内容区常驻折叠拖拽 + HorizontalPager，空状态只是页内覆盖提示。
        // 以前没作品时不组合 Pager、内容区也不可拖，页签滑不动、快捷卡片也收不起来。
        Box(
            Modifier.weight(1f).fillMaxWidth()
                .collapsingHeaderDrag(collapse) { if (view == LibraryView.WORKS) gridRef else listStates[view] },
        ) {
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
                    if (works.isNotEmpty()) {
                        WorkGrid(library, playback, navigator, shown, if (query.isBlank()) recent else emptyList()) { gridRef = it }
                    } else if (!state.loading) {
                        Column(
                            Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            when (shelf) {
                                "favorites" -> Hint("还没有收藏，在作品页点爱心就会出现在这里")
                                "history" -> Hint("还没有播放过的作品")
                                else -> {
                                    Hint(
                                        if (state.scanning) "正在扫描…"
                                        else "添加存放音声的文件夹。\n文件夹名带 RJ 号会自动获取封面和作品资料，同名字幕自动匹配。"
                                    )
                                    Button(onAddFolder, ButtonDefaults.shapes()) { Text("选择文件夹") }
                                }
                            }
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
                LazyColumn(Modifier.fillMaxSize(), state = rememberSaveable(pageView, saver = LazyListState.Saver) { LazyListState() }.also { listStates[pageView] = it }, contentPadding = listPadding) {
                    if (matched.isEmpty()) item { Hint("没有匹配的曲目") }
                    tracks(library, playback, matched)
                }
            }
            else -> {
                val groups = remember(works, pageView, query) { facets(works, pageView, query) }
                LazyColumn(Modifier.fillMaxSize(), state = rememberSaveable(pageView, saver = LazyListState.Saver) { LazyListState() }.also { listStates[pageView] = it }, contentPadding = listPadding) {
                    if (groups.isEmpty()) item { Hint("获取到作品资料后在这里分类") }
                    items(groups) { (name, count) ->
                        SettingRow(
                            name,
                            padding = 24.dp,
                            onClick = { library.setQuery(name); view = LibraryView.WORKS },
                        ) { Text("$count", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                }
            }
            }
        }
    }
    }
}

@Composable
internal fun PillTab(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    interactionSource: androidx.compose.foundation.interaction.MutableInteractionSource? = null,
    onClick: () -> Unit,
) {
    // 官方 FilterChip；去掉 48dp 最小触控高度，几排选项不会被撑高
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalMinimumInteractiveComponentSize provides androidx.compose.ui.unit.Dp.Unspecified,
    ) {
        androidx.compose.material3.FilterChip(
            selected = selected,
            onClick = onClick,
            label = { Text(label, maxLines = 1) },
            modifier = modifier,
            shape = androidx.compose.material3.FilterChipDefaults.shape,
            interactionSource = interactionSource,
        )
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
    val label = when (kind) { "tag" -> "标签"; "va" -> "声优"; "circle" -> "社团"; else -> "" }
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

@Composable
private fun WorkGrid(library: LibraryViewModel, playback: PlaybackViewModel, navigator: Navigator, works: List<WorkItem>, recent: List<WorkItem>, onGrid: (LazyGridState) -> Unit = {}) {
    // 滚动状态按目的地保存（Navigation 3 entry saved state），返回时恢复原位置
    val gridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }
    LaunchedEffect(gridState) { onGrid(gridState) }
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(156.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = LocalBottomInset.current + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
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
        if (works.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }, contentType = "empty") { Hint("没有匹配的作品") }
        items(works, key = { it.key }, contentType = { "work" }) { item ->
            WorkCard(
                cover = item.cover,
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
    Row(
        Modifier.fillMaxWidth().clickable { playback.play(list, index) }
            .padding(start = if (showCover) 16.dp else 0.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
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
        Column(Modifier.weight(1f).padding(start = if (showCover) 16.dp else 12.dp)) {
            Text(
                track.title,
                style = MaterialTheme.typography.titleMedium,
                color = accent,
                maxLines = if (showCover) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                details,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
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
    }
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
