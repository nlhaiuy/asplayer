package com.nlhaiuy.asplayer.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nlhaiuy.asplayer.PlayerViewModel
import com.nlhaiuy.asplayer.data.Track
import com.nlhaiuy.asplayer.data.toAlbums

/** 带可折叠大标题的页面骨架。 */
@Composable
internal fun Page(
    title: String,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                navigationIcon = navigationIcon,
                actions = { actions() },
                scrollBehavior = scroll,
            )
        },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            content = content,
        )
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(32.dp),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun TrackItem(model: PlayerViewModel, list: List<Track>, index: Int) {
    val track = list[index]
    val current = model.state.track?.uri == track.uri
    SegmentedListItem(
        onClick = { model.play(list, index) },
        shapes = ListItemDefaults.segmentedShapes(index, list.size),
        colors = ListItemDefaults.segmentedColors(
            containerColor = if (current) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainer,
        ),
        leadingContent = { Cover(track.coverUri, 52.dp) },
        supportingContent = { Text(track.folderName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (track.subtitleUri != null) Icon(Icons.Rounded.Subtitles, "有字幕", Modifier.size(18.dp))
                IconToggleButton(track.uri in model.favorites, { model.toggleFavorite(track.uri) }) {
                    val favorite = track.uri in model.favorites
                    Icon(
                        if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        if (favorite) "取消收藏" else "收藏",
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
private fun SearchField(query: String, onChange: (String) -> Unit) {
    TextField(
        value = query,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        singleLine = true,
        placeholder = { Text("搜索音频或专辑") },
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = {
            if (query.isNotEmpty()) IconButton({ onChange("") }) { Icon(Icons.Rounded.Close, "清除") }
        },
        shape = MaterialTheme.shapes.extraLarge,
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

@Composable
fun LibraryScreen(
    model: PlayerViewModel,
    albumId: String?,
    onAlbum: (String?) -> Unit,
    onAddFolder: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val all = model.tracks
    val albums = remember(all) { all.toAlbums() }
    val album = albums.firstOrNull { it.id == albumId }
    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null && albumId != null) model.setAlbumCover(albumId, it)
    }

    if (album != null) {
        Page(
            album.name,
            navigationIcon = {
                IconButton({ onAlbum(null) }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") }
            },
        ) {
            item {
                Row(Modifier.padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(
                        album.coverUri, 112.dp,
                        Modifier.clickable(onClickLabel = "更换封面") { pickCover.launch(arrayOf("image/*")) },
                        corner = 28.dp,
                    )
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Button({ model.play(album.tracks, 0) }) {
                            Icon(Icons.Rounded.PlayArrow, null)
                            Text("播放全部")
                        }
                        TextButton({ pickCover.launch(arrayOf("image/*")) }) { Text("更换封面") }
                        if (model.hasCustomCover(album.id)) {
                            TextButton({ model.setAlbumCover(album.id, null) }) { Text("恢复默认封面") }
                        }
                    }
                }
            }
            tracks(model, album.tracks)
        }
        return
    }

    val results = remember(all, query) {
        if (query.isBlank()) emptyList()
        else all.filter { it.title.contains(query, true) || it.folderName.contains(query, true) }
    }
    Page(
        "资料库",
        actions = {
            if (model.scanning) LoadingIndicator(Modifier.size(36.dp))
            IconButton(onAddFolder) { Icon(Icons.Rounded.Add, "添加文件夹") }
        },
    ) {
        item { SearchField(query) { query = it } }
        when {
            query.isNotBlank() -> {
                if (results.isEmpty()) item { Hint("没有匹配的音频") }
                tracks(model, results)
            }
            albums.isEmpty() && model.loading -> item {
                Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { LoadingIndicator() }
            }
            albums.isEmpty() -> item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Hint(
                        if (model.scanning) "正在扫描…"
                        else "添加存放音频的文件夹。\n同名的 .vtt 字幕会自动匹配。"
                    )
                    Button(onAddFolder) { Text("选择文件夹") }
                }
            }
            else -> itemsIndexed(albums, key = { _, a -> a.id }) { index, item ->
                SegmentedListItem(
                    onClick = { onAlbum(item.id) },
                    shapes = ListItemDefaults.segmentedShapes(index, albums.size),
                    colors = ListItemDefaults.segmentedColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    leadingContent = { Cover(item.coverUri, 56.dp, corner = 16.dp) },
                    supportingContent = { Text("${item.tracks.size} 首") },
                    trailingContent = { Icon(Icons.Rounded.ChevronRight, null) },
                    content = { Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
    }
}

@Composable
fun FavoritesScreen(model: PlayerViewModel) {
    val favorites = model.tracks.filter { it.uri in model.favorites }
    Page("收藏") {
        if (favorites.isEmpty()) item { Hint("点按曲目右侧的爱心即可收藏") }
        tracks(model, favorites)
    }
}

/** 文件夹的可读名称。 */
internal fun folderLabel(root: String): String = Uri.decode(root).substringAfterLast(':').ifEmpty { "根目录" }
