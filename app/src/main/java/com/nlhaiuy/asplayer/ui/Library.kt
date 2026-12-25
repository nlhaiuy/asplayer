@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nlhaiuy.asplayer.ui

import androidx.compose.ui.res.painterResource
import com.nlhaiuy.asplayer.R
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.key
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nlhaiuy.asplayer.LibraryViewModel
import com.nlhaiuy.asplayer.OnlineViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.PlaybackViewModel
import com.nlhaiuy.asplayer.WorkItem
import com.nlhaiuy.asplayer.core.PartitionNames
import com.nlhaiuy.asplayer.core.CoverMetrics
import com.nlhaiuy.asplayer.core.OnlineKinds
import com.nlhaiuy.asplayer.core.WorkCode
import androidx.compose.ui.platform.LocalUriHandler
import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.core.Track
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource

private enum class LibraryView(@androidx.annotation.StringRes val labelRes: Int) {
    WORKS(R.string.library_label_1), TRACKS(R.string.library_label_2), VOICES(R.string.kind_va), CIRCLES(R.string.kind_circle), TAGS(R.string.kind_tag)
}

private enum class SortMode(@androidx.annotation.StringRes val labelRes: Int) {
    ADDED(R.string.library_label_5), PLAYED(R.string.library_label_6), NAME(R.string.audio_info_on_audio_devices_removed_18), RELEASED(R.string.library_label_7)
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
    var favSheet by remember { mutableStateOf(false) }
    val onlineState by online.uiState.collectAsStateWithLifecycle()
    // 根部搜索照 Sona 原地展开：页内状态，不压栈；下钻目的地（系列/标签跳转）仍自带搜索词
    var localSearch by rememberSaveable { mutableStateOf(false) }
    val searching = searchQuery != null || localSearch
    var query by rememberSaveable { mutableStateOf(searchQuery.orEmpty()) }
    // 关闭搜索保留搜索词与过滤结果（与 ASMRONE 一致），清空靠输入框里的叉
    Nav3Back(enabled = localSearch) { localSearch = false }
    // 快捷卡片小分区：发现 / 收藏 / 历史（与在线/站点分区命名一致）（播放过的，按最近播放排），页内状态
    val shelf = state.shelf
    val allWorks = state.works
    val works = remember(allWorks, shelf, state.localFavorites, state.playedAt) {
        when (shelf) {
            "favorites" -> allWorks.filter { it.key in state.localFavorites }
            "history" -> allWorks.filter { it.key in state.playedAt }.sortedByDescending { state.playedAt[it.key] }
            else -> allWorks
        }
    }
    // 下拉刷新 = 重新扫描文件夹。只有用户下拉触发的扫描才撑开指示器，启动时的自动扫描不抢界面。
    var pulled by remember { mutableStateOf(false) }
    // 下拉那一刻的曲目集合：扫描结束后和新的对比，告诉用户有没有变化
    var pullBaseline by remember { mutableStateOf<Set<String>?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val latestTracks by androidx.compose.runtime.rememberUpdatedState(state.works)
    SideEffect(state.scanning) {
        val before = pullBaseline
        if (!state.scanning && pulled && before != null) {
            val now = latestTracks.flatMap { w -> w.work.tracks.map { it.uri } }.toSet()
            com.nlhaiuy.asplayer.core.AppMessages.show(resources.text(scanSummary(latestTracks.size, before, now)))
        }
        if (!state.scanning) {
            pulled = false
            pullBaseline = null
        }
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
                localSearch -> localSearch = false
                else -> localSearch = true
            }
        },
        busy = (state.scanning && !pulled) || state.fetching,
        searchField = {
            SearchField(
                query, focus = query.isEmpty(),
                onClose = { if (searchQuery != null) navigator.popTop() else localSearch = false },
                trailing = {
                    IconButton({ favSheet = true }) { Icon(painterResource(R.drawable.ic_bookmark_rounded_fill0), stringResource(R.string.library_list_padding_1)) }
                },
            ) { query = it }
        },
        searchArea = {
            if (searching) AllSitesSearchAssist(query, navigator)
            if (searching && query.isNotBlank()) {
                val suggestions = onlineState.favorites
                    .filter { it.name.isNotBlank() && it.name.contains(query.trim(), ignoreCase = true) }
                    .distinctBy { it.kind + it.name }.take(8)
                if (suggestions.isNotEmpty()) {
                    // 联想至多 8 项：Row + horizontalScroll 代替 LazyRow（审计 22）
                    Row(
                        Modifier.horizontalScroll(rememberScrollState())
                            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        suggestions.forEach { fav ->
                            key(fav.kind + ":" + fav.name) {
                                Pill(fav.name, kindContainer(fav.kind), actions = online.pillActions(fav.kind, fav.name, fav.id)) {
                                    query = fav.name
                                }
                            }
                        }
                    }
                }
            }
        },
        tiles = listOf(
            PartitionTile({ discoverTile(com.nlhaiuy.asplayer.core.UiText.Res(R.string.library_suggestions_1), it) }) { library.setShelf("all") },
            PartitionTile({ favoritesTile(it) }) { library.setShelf("favorites") },
            PartitionTile({ historyTile(it) }) { library.setShelf("history") },
        ),
        tabs = {
            // 与其他分区统一：全部显示视图页签；收藏/历史无页签，折叠后中间出扁平箭头点回顶部
            when (shelf) {
                "favorites" -> ScrollTopArrowStrip(collapse, scrollTop)
                "history" -> ScrollTopArrowStrip(collapse, scrollTop) {
                    SonaTab(stringResource(R.string.common_clear_history), false) { library.clearHistory() }
                }
                else -> SonaTabsRow(LibraryView.entries.map { stringResource(it.labelRes) }, pagerState, onReselect = scrollTop) {
                Box(Modifier.padding(end = 4.dp)) {
                    IconButton({ sortMenu = true }, androidx.compose.material3.IconButtonDefaults.shapes()) {
                        Icon(painterResource(R.drawable.ic_sort_rounded_fill0_automirrored), stringResource(R.string.library_suggestions_2))
                    }
                    AppDropdownMenu(sortMenu, { sortMenu = false }) {
                        SortMode.entries.forEach { mode ->
                            AppMenuItem(stringResource(mode.labelRes), { sort = mode; sortMenu = false }, checked = mode == sort)
                        }
                    }
                }
            }
            }
        },
    ) {
        // 收藏/历史只看作品网格：回作品页并禁横滑，与其他分区一致
        SideEffect(shelf) { if (shelf != "all") view = LibraryView.WORKS }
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
                                // 指标跟实际生效的排序走：收藏/历史/搜索同样过 sorted(sort)
                                sort = sort,
                                playedAt = state.playedAt,
                                empty = {
                                    when {
                                        works.isNotEmpty() -> Hint(stringResource(R.string.library_recent_1))
                                        shelf == "favorites" -> EmptyContent(stringResource(R.string.library_recent_2))
                                        shelf == "history" -> EmptyContent(stringResource(R.string.library_recent_3))
                                        else -> EmptyContent(
                                            if (state.scanning) stringResource(R.string.library_recent_4)
                                            else stringResource(R.string.library_recent_5),
                                            actionLabel = stringResource(R.string.library_recent_6),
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
                // 底部让位在叶子读：迷你栏动画逐帧不重组整屏（审计 21）
                BottomInsetPadding(top = 8.dp, bottomExtra = 96.dp) { listPadding ->
                    PullListPage(
                        list, collapse, refreshing, onPull, listPadding,
                        emptyContent = if (matched.isEmpty()) ({ Hint(stringResource(R.string.library_list_1)) }) else null,
                    ) { tracks(library, playback, matched, playbackState.playerState.track?.uri, state.finished) }
                }
            }
            else -> {
                val groups = remember(works, pageView, query) { facets(works, pageView, query) }
                val list = rememberSaveable(pageView, saver = LazyListState.Saver) { LazyListState() }.also { listStates[pageView] = it }
                BottomInsetPadding(top = 8.dp, bottomExtra = 96.dp) { listPadding ->
                PullListPage(
                    list, collapse, refreshing, onPull, listPadding,
                    emptyContent = if (groups.isEmpty()) ({ Hint(stringResource(R.string.library_list_2)) }) else null,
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
    }
    if (favSheet) FavoritesSheet(
        online, navigator, "",
        onDismiss = { favSheet = false },
        onPick = { query = it },
    )
}


/** 搜索框：带类型的词条（`$tag:名称$` 等）以芯片的形式放在输入框里，点芯片或在空输入框里按退格删掉，普通文字接在后面。 */
@Composable
internal fun SearchField(query: String, focus: Boolean, hint: String = stringResource(R.string.search_hint_full), trailing: (@Composable () -> Unit)? = null, onSubmit: (() -> Unit)? = null, onClose: (() -> Unit)? = null, onChange: (String) -> Unit) {
    val requester = remember { FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { if (focus) requester.requestFocus() }
    val syntax = com.nlhaiuy.asplayer.core.SearchSyntax
    val chips = syntax.typedTokens(query)
    val plain = syntax.plainText(query)
    // onTextChanged 在 remember 时定死，回调里要读最新 plain/chips/onChange，经 rememberUpdatedState 转一手，
    // 否则闭包抓的是首帧的值；守卫 text != plain 防下方外部同步 setTextAndPlaceCursorAtEnd 回环触发 onChange
    val latestPlain = rememberUpdatedState(plain)
    val latestChips = rememberUpdatedState(chips)
    val latestOnChange = rememberUpdatedState(onChange)
    // 用 remember 而非 rememberTextFieldState：后者 saveable，页面重开会恢复旧搜索文字，改变原行为（原 remember 同理不恢复）
    val value = remember {
        TextFieldState(plain, onTextChanged = { text ->
            if (text.toString() != latestPlain.value) latestOnChange.value(syntax.compose(latestChips.value, text.toString()))
        })
    }
    // 外部改了内容（比如点联想填入词条）时同步进来，光标放到末尾，方便接着输入；
    // 自己打字时 plain 随 onChange 同步更新、与框内一致，守卫挡住不触发，光标位置不被打扰
    SideEffect(plain) {
        if (value.text.toString() != plain) value.setTextAndPlaceCursorAtEnd(plain)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    androidx.compose.foundation.text.BasicTextField(
        state = value,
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
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
        // 不调 performDefaultAction：同旧 KeyboardActions(onSearch) 覆盖默认，自己收键盘
        onKeyboardAction = { onSubmit?.invoke(); keyboard?.hide() },
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
        decorator = { inner ->
            // 照 Sona：无底色无描边，标题变可编辑文本；词条芯片自带底色仍看得出形状
            Row(
                Modifier.fillMaxWidth().height(56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 芯片和输入位置在同一个横向滚动的行里：加芯片、打字时自动滚到末尾，输入位置始终看得到；两端有渐隐提示还能滑
                val scroll = androidx.compose.foundation.rememberScrollState()
                LaunchedEffect(chips.size, value.text.toString()) { scroll.animateScrollTo(scroll.maxValue) }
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
    // 有内容才显示清空叉：点叉清空搜索词（含词条芯片）并关闭搜索框回浏览态；
    // 顶栏关闭/返回则只关不清空（保留词与结果，再打开还在）
    if (query.isNotEmpty()) {
        IconButton(
            { onChange(""); keyboard?.hide(); onClose?.invoke() },
            IconButtonDefaults.shapes(),
        ) {
            Icon(painterResource(R.drawable.ic_close_rounded_fill0), stringResource(R.string.search_clear))
        }
    }
    trailing?.invoke()
    }
}

/**
 * 搜索推荐栏的「全站搜索」入口：输入识别为作品编号时在联想行上方显示，
 * 六分区共用（本地音声库也显示，全站搜索本身不查本地）。点中压全站搜索页，
 * 返回弹回当前搜索。识别规则见 [WorkCode.fromSearchText]。
 */
@Composable
internal fun AllSitesSearchAssist(text: String, navigator: Navigator) {
    val code = remember(text) { WorkCode.fromSearchText(text) } ?: return
    Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
        Pill(
            stringResource(R.string.search_all_sites_code, code),
            MaterialTheme.colorScheme.primaryContainer,
            icon = R.drawable.ic_public_rounded_fill0,
        ) { navigator.pushAllSitesSearch(code) }
    }
}

/**
 * 搜索框里的词条芯片：官方 InputChip Expressive 形变（已选 full 药丸、按下 small），
 * 颜色按类型覆盖 tonal（与作品页标签分色一致），点一下删除。
 */
@Composable
private fun SearchChip(term: com.nlhaiuy.asplayer.core.Term, onRemove: () -> Unit) {
    val kind = term.kind.orEmpty()
    val label = kindLabel(kind)
    val container = kindContainer(kind)
    // 去掉 48dp 最小触控高度，芯片在 56dp 搜索行内不撑高
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalMinimumInteractiveComponentSize provides androidx.compose.ui.unit.Dp.Unspecified,
    ) {
        androidx.compose.material3.InputChip(
            selected = true,
            onClick = onRemove,
            label = {
                Text(
                    (if (term.exclude) stringResource(R.string.library_label_8) else "") + (if (label.isEmpty()) "" else "$label · ") + term.value,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                )
            },
            shapes = androidx.compose.material3.InputChipDefaults.shapes(),
            trailingIcon = {
                Icon(painterResource(R.drawable.ic_close_rounded_fill0), stringResource(R.string.library_label_9, term.value), Modifier.size(14.dp))
            },
            colors = androidx.compose.material3.InputChipDefaults.inputChipColors(
                containerColor = container,
                labelColor = MaterialTheme.colorScheme.onSurface,
                trailingIconColor = MaterialTheme.colorScheme.onSurface,
                selectedContainerColor = container,
                selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                selectedTrailingIconColor = MaterialTheme.colorScheme.onSurface,
            ),
            border = null,
        )
    }
}

/** 下拉重新扫描完的提示：总数加新增/移除，没变化就明说。 */
internal fun scanSummary(workCount: Int, before: Set<String>, now: Set<String>): com.nlhaiuy.asplayer.core.UiText {
    val added = (now - before).size
    val removed = (before - now).size
    val change: com.nlhaiuy.asplayer.core.UiText = when {
        added == 0 && removed == 0 -> com.nlhaiuy.asplayer.core.UiText.Res(R.string.library_change_1)
        else -> com.nlhaiuy.asplayer.core.UiText.Join(listOfNotNull(
            com.nlhaiuy.asplayer.core.UiText.Res(R.string.library_change_2, listOf(added)).takeIf { added > 0 },
            com.nlhaiuy.asplayer.core.UiText.Raw("，").takeIf { added > 0 && removed > 0 },
            com.nlhaiuy.asplayer.core.UiText.Res(R.string.library_change_3, listOf(removed)).takeIf { removed > 0 },
        ))
    }
    return com.nlhaiuy.asplayer.core.UiText.Join(listOf(
        com.nlhaiuy.asplayer.core.UiText.Res(R.string.library_change_4, listOf(workCount, now.size)),
        change,
    ))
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
    sort: SortMode = SortMode.ADDED,
    playedAt: Map<String, Long> = emptyMap(),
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
                            SectionTitle(stringResource(R.string.library_grid_state_1), top = 0.dp, bottom = 16.dp, start = 0.dp)
                            // 继续收听至多 10 项：Row + horizontalScroll 代替嵌套 LazyRow
                            // （审计 22）；滚动位置仍 saveable 保存，封面 120dp 固定尺寸
                            // 急切组合至多 10 张，解码走 Coil 缓存。
                            val rowState = rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) }
                            val ifResumed = rememberIfResumed()
                            Row(
                                Modifier.horizontalScroll(rowState),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                recent.forEach { item ->
                                    key(item.key) {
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
                                    val resumeDescription = stringResource(R.string.library_is_playing_work_1, item.title) +
                                        (resumeTrack?.let { stringResource(R.string.library_is_playing_work_2, it.title) } ?: "")
                                    Column(
                                        Modifier.width(120.dp)
                                            .clip(RoundedCornerShape(24.dp))
                                            .clickable(
                                                role = androidx.compose.ui.semantics.Role.Button,
                                                onClickLabel = stringResource(R.string.library_is_playing_work_1, item.title),
                                            ) { ifResumed { playback.resumeWork(item) } }
                                            .semantics {
                                                contentDescription = resumeDescription
                                            },
                                    ) {
                                        Box(Modifier.size(120.dp)) {
                                            Cover(item.cover, Modifier.size(120.dp), corner = 24.dp)
                                            // 标题/曲目名/进度叠在封面底部，渐变遮罩保可读
                                            Box(
                                                Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(min = 72.dp)
                                                    .background(CoverScrimBrush)
                                                    .padding(start = 8.dp, end = 8.dp, top = 18.dp, bottom = 8.dp),
                                            ) {
                                                Column(Modifier.align(Alignment.BottomStart)) {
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
                                                        // 波浪进度条需容纳波幅，高度 3→10dp；
                                                        // stopSize=0 去掉末端小圆点（旧 drawStopIndicator={} 的等效）。
                                                        androidx.compose.material3.LinearWavyProgressIndicator(
                                                            progress = { fraction },
                                                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(10.dp),
                                                            color = androidx.compose.ui.graphics.Color.White,
                                                            trackColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.35f),
                                                            stopSize = 0.dp,
                                                        )
                                                    }
                                                }
                                            }
                                            if (isPlayingWork) {
                                                Icon(
                                                    painterResource(R.drawable.ic_graphic_eq_rounded_fill1),
                                                    stringResource(R.string.library_is_playing_work_3),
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
                        }
                        if (showAllTitle) SectionTitle(stringResource(R.string.library_is_playing_work_4), top = if (recent.isNotEmpty()) 16.dp else 0.dp, bottom = 0.dp, start = 0.dp)
                    }
                }
            }
        },
        empty = empty,
    ) { item ->
        // 卡片长按菜单：收藏/全站搜索/浏览器/DLsite（本地不用进度）
        var cardMenu by remember(item.key) { mutableStateOf(false) }
        // 指标文本预计算：最近添加→添加日期/最近播放→播放日期/发售日期→发售日；名称排序无对应数值，不写
        val played = playedAt[item.key] ?: 0L
        val metric = remember(item.key, sort, item.work.addedAt, played, item.info?.releaseDate, item.work.tracks.size) {
            when (sort) {
                SortMode.ADDED -> CoverMetrics.timestampDate(item.work.addedAt)
                SortMode.PLAYED -> CoverMetrics.timestampDate(played)
                SortMode.RELEASED -> CoverMetrics.date(item.info?.releaseDate)
                SortMode.NAME -> null
            }
        }
        val uriHandler = LocalUriHandler.current
        Box {
            WorkCard(
                WorkCardModel(
                    coverKey = localCoverKey(item.key),
                    cover = item.cover,
                    title = item.title,
                    subtitle = item.circle ?: if (item.voices.isEmpty()) stringResource(R.string.library_view_model_subtitle_1, item.work.tracks.size) else "",
                    trailingSubtitle = item.voices.joinToString("、").takeIf { it.isNotEmpty() },
                    code = item.code,
                    metric = metric,
                    onLongClick = { cardMenu = true },
                    onClick = { library.openWork(item.key); navigator.openWork(item.key) },
                ),
                Modifier.animateItem(),
            )
            AppDropdownMenu(cardMenu, { cardMenu = false }) {
                val fav = item.key in localFavorites
                AppMenuItem(
                    if (fav) stringResource(R.string.playback_service_lyrics_enabled_1) else stringResource(R.string.playback_service_lyrics_enabled_2),
                    { cardMenu = false; library.toggleLocalFavorite(item.key) },
                    icon = if (fav) R.drawable.ic_favorite_rounded_fill1 else R.drawable.ic_favorite_rounded_fill0,
                )
                item.code?.let { code ->
                    AppMenuItem(
                        stringResource(R.string.common_all_sites_search),
                        { cardMenu = false; navigator.pushAllSitesSearch(code) },
                        icon = R.drawable.ic_search_rounded_fill0,
                    )
                    AppMenuItem(
                        stringResource(R.string.all_sites_search_next_1, PartitionNames.ASMR),
                        { cardMenu = false; runCatching { uriHandler.openUri("https://asmr.one/work/$code") } },
                        icon = R.drawable.ic_public_rounded_fill0,
                    )
                    AppMenuItem(
                        stringResource(R.string.common_open_dlsite),
                        { cardMenu = false; runCatching { uriHandler.openUri(WorkCode.pageUrl(code)) } },
                        icon = R.drawable.ic_public_rounded_fill0,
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
    val work = library.workOf(track.uri)
    val details = listOfNotNull(
        // 跨作品的列表显示声优，作品页内显示格式
        if (showCover) work?.voices?.joinToString("、")?.ifEmpty { null } ?: work?.circle
        else track.fileName.substringAfterLast('.', "").uppercase().ifEmpty { null },
        track.durationMs.takeIf { it > 0 }?.let(TextRules::time),
        // 作品页内已听用左侧打勾表示；跨作品的列表左侧是封面，已听写在文字里
        if (showCover && state == TrackState.Finished) stringResource(R.string.library_details_1) else null,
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
            onLongClick = { menu = true },
        ) { playback.play(list, index) }
        AppDropdownMenu(menu, { menu = false }) {
            TrackQueueMenuItems(playback, track) { menu = false }
            AppMenuItem(stringResource(R.string.audio_info_header_1), { info = true; menu = false }, icon = R.drawable.ic_info_rounded_fill0)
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
        // 两端渐隐 Brush 只随尺寸变：drawWithCache 缓存，横滑逐帧不新建（审计 15）
        .drawWithCache {
            val w = width.toPx()
            val startBrush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                listOf(Color.Transparent, Color.Black), 0f, w,
            )
            val endBrush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                listOf(Color.Black, Color.Transparent), size.width - w, size.width,
            )
            onDrawWithContent {
                drawContent()
                if (scroll.canScrollBackward) {
                    drawRect(
                        startBrush,
                        size = androidx.compose.ui.geometry.Size(w, size.height),
                        blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                    )
                }
                if (scroll.canScrollForward) {
                    drawRect(
                        endBrush,
                        topLeft = androidx.compose.ui.geometry.Offset(size.width - w, 0f),
                        size = androidx.compose.ui.geometry.Size(w, size.height),
                        blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                    )
                }
            }
        }
