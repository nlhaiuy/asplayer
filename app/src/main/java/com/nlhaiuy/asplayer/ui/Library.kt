package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nlhaiuy.asplayer.PlayerViewModel
import com.nlhaiuy.asplayer.WorkItem
import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.core.Track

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
fun LibraryScreen(model: PlayerViewModel, onAddFolder: () -> Unit) {
    var view by rememberSaveable { mutableStateOf(LibraryView.WORKS) }
    var sort by rememberSaveable { mutableStateOf(SortMode.ADDED) }
    var sortMenu by remember { mutableStateOf(false) }
    val query = model.query
    val works = model.works

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("音声库", Modifier.weight(1f), style = MaterialTheme.typography.headlineMediumEmphasized)
            if (model.scanning || model.fetching) LoadingIndicator(Modifier.size(36.dp))
            Box {
                IconButton({ sortMenu = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, "排序") }
                DropdownMenu(sortMenu, { sortMenu = false }) {
                    SortMode.entries.forEach { mode ->
                        DropdownMenuItem(
                            { Text(if (mode == sort) "✓ ${mode.label}" else mode.label) },
                            { sort = mode; sortMenu = false },
                        )
                    }
                }
            }
            IconButton(onAddFolder) { Icon(Icons.Rounded.Add, "添加文件夹") }
        }
        TextField(
            value = query,
            onValueChange = { model.query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            singleLine = true,
            placeholder = { Text("搜索标题、RJ 号、社团、声优、标签") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton({ model.query = "" }) { Icon(Icons.Rounded.Close, "清除") }
            },
            shape = MaterialTheme.shapes.extraLarge,
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LibraryView.entries.forEach { FilterChip(view == it, { view = it }, { Text(it.label) }) }
        }

        when {
            works.isEmpty() && model.loading -> Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) {
                LoadingIndicator()
            }
            works.isEmpty() -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Hint(
                    if (model.scanning) "正在扫描…"
                    else "添加存放音声的文件夹。\n文件夹名带 RJ 号会自动获取封面和作品资料，同名字幕自动匹配。"
                )
                Button(onAddFolder) { Text("选择文件夹") }
            }
            view == LibraryView.WORKS -> {
                val shown = remember(works, query, sort, model.playedAt) {
                    sorted(if (query.isBlank()) works else works.filter { it.matches(query) }, sort, model.playedAt)
                }
                val recent = remember(works, model.playedAt) {
                    works.filter { it.key in model.playedAt }.sortedByDescending { model.playedAt[it.key] }.take(10)
                }
                WorkGrid(model, shown, if (query.isBlank()) recent else emptyList())
            }
            view == LibraryView.TRACKS -> {
                val matched = remember(works, query) {
                    works.flatMap { work ->
                        if (query.isBlank() || work.matches(query)) work.work.tracks
                        else work.work.tracks.filter { it.title.contains(query, true) || it.fileName.contains(query, true) }
                    }
                }
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) { tracks(model, matched) }
            }
            else -> {
                val groups = remember(works, view, query) { facets(works, view, query) }
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    if (groups.isEmpty()) item { Hint("获取到作品资料后在这里分类") }
                    itemsIndexed(groups) { index, (name, count) ->
                        SegmentedListItem(
                            onClick = { model.query = name; view = LibraryView.WORKS },
                            shapes = ListItemDefaults.segmentedShapes(index, groups.size),
                            colors = ListItemDefaults.segmentedColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            ),
                            trailingContent = { Text("$count") },
                            content = { Text(name) },
                        )
                    }
                }
            }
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
private fun WorkGrid(model: PlayerViewModel, works: List<WorkItem>, recent: List<WorkItem>) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(156.dp),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (recent.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    SectionTitle("继续收听")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(recent, key = { it.key }) { item ->
                            Column(Modifier.width(120.dp).clickable { model.resumeWork(item) }) {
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
        if (works.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Hint("没有匹配的作品") }
        items(works, key = { it.key }) { item ->
            Column(Modifier.clickable { model.openWork(item.key) }) {
                Cover(item.cover, Modifier.fillMaxWidth().aspectRatio(4f / 3f), corner = 20.dp)
                Text(
                    item.title,
                    Modifier.padding(top = 6.dp),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull(item.code, item.subtitle).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun TrackItem(model: PlayerViewModel, list: List<Track>, index: Int, showCover: Boolean = true) {
    val track = list[index]
    val current = model.state.track?.uri == track.uri
    val favorite = track.uri in model.favorites
    var menu by remember { mutableStateOf(false) }
    val details = listOfNotNull(
        track.durationMs.takeIf { it > 0 }?.let(TextRules::time),
        track.fileName.substringAfterLast('.', "").uppercase(),
        if (track.subtitleUri != null) "字幕" else null,
        if (track.uri in model.finished) "已听" else null,
    ).joinToString(" · ")
    SegmentedListItem(
        onClick = { model.play(list, index) },
        shapes = ListItemDefaults.segmentedShapes(index, list.size),
        colors = ListItemDefaults.segmentedColors(
            containerColor = if (current) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainer,
        ),
        leadingContent = {
            if (showCover) Cover(model.coverOf(track.uri), Modifier.size(52.dp), corner = 12.dp)
            else Text("${index + 1}")
        },
        supportingContent = { Text(details, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            Box {
                IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "更多") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(
                        { Text(if (favorite) "取消收藏" else "收藏") },
                        { model.toggleFavorite(track.uri); menu = false },
                        leadingIcon = {
                            Icon(if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, null)
                        },
                    )
                    DropdownMenuItem({ Text("下一首播放") }, { model.playNext(track); menu = false })
                    DropdownMenuItem(
                        { Text("加入队列") },
                        { model.addToQueue(track); menu = false },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
                    )
                }
            }
        },
        content = { Text(track.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
    )
}

private fun LazyListScope.tracks(model: PlayerViewModel, list: List<Track>) {
    itemsIndexed(list, key = { _, t -> t.uri }) { index, _ -> TrackItem(model, list, index) }
}

@Composable
fun FavoritesScreen(model: PlayerViewModel) {
    val favorites = model.tracks.filter { it.uri in model.favorites }
    Page("收藏") {
        if (favorites.isEmpty()) item { Hint("在曲目菜单或播放页点爱心即可收藏") }
        tracks(model, favorites)
    }
}
