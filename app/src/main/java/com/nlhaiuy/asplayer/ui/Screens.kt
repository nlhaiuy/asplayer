package com.nlhaiuy.asplayer.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.PlayerViewModel
import com.nlhaiuy.asplayer.data.Track
import com.nlhaiuy.asplayer.data.toAlbums
import com.nlhaiuy.asplayer.playback.PlaybackControls

/** 底部悬浮栏占用的空间 */
private val listPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 180.dp)

@Composable
private fun LargeTitle(text: String, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 34.sp,
            lineHeight = 40.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(32.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun ListRow(
    coverUri: String?,
    seed: String,
    title: String,
    subtitle: String,
    highlighted: Boolean = false,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(coverUri, seed, 52.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                fontSize = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        trailing()
    }
}

@Composable
private fun TrackRow(model: PlayerViewModel, list: List<Track>, index: Int) {
    val track = list[index]
    val favorite = track.uri in model.favorites
    ListRow(
        coverUri = track.coverUri,
        seed = track.folderName,
        title = track.title,
        subtitle = track.folderName,
        highlighted = model.state.track?.uri == track.uri,
        onClick = { model.play(list, index) },
    ) {
        if (track.subtitleUri != null) {
            Icon(Icons.Rounded.Subtitles, "有字幕", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton({ model.toggleFavorite(track.uri) }) {
            Icon(
                if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                if (favorite) "取消收藏" else "收藏",
                tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("搜索", color = MaterialTheme.colorScheme.onSurfaceVariant)
            BasicTextField(
                query,
                onChange,
                Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            )
        }
        if (query.isNotEmpty()) {
            Icon(
                Icons.Rounded.Close,
                "清除",
                Modifier.clickable { onChange("") },
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun LibraryScreen(
    model: PlayerViewModel,
    albumId: String?,
    onAlbum: (String?) -> Unit,
    onAddFolder: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val tracks = model.tracks
    val albums = remember(tracks) { tracks.toAlbums() }
    val album = albums.firstOrNull { it.id == albumId }

    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        val id = albumId
        if (it != null && id != null) model.setAlbumCover(id, it)
    }

    if (album != null) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding) {
            item {
                TextButton({ onAlbum(null) }, contentPadding = PaddingValues(0.dp)) {
                    Icon(Icons.Rounded.ChevronLeft, null)
                    Text("资料库", fontSize = 16.sp)
                }
                LargeTitle(album.name)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Cover(
                        album.coverUri, album.name, 96.dp, 16.dp,
                        Modifier.clickable { pickCover.launch(arrayOf("image/*")) },
                    )
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Button({ model.play(album.tracks, 0) }) { Text("播放全部") }
                        Row {
                            TextButton({ pickCover.launch(arrayOf("image/*")) }) { Text("更换封面") }
                            if (model.hasCustomCover(album.id)) {
                                TextButton({ model.setAlbumCover(album.id, null) }) { Text("恢复默认") }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            itemsIndexed(album.tracks, key = { _, t -> t.uri }) { index, _ -> TrackRow(model, album.tracks, index) }
        }
        return
    }

    val results = remember(tracks, query) {
        if (query.isBlank()) emptyList()
        else tracks.filter { it.title.contains(query, true) || it.folderName.contains(query, true) }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding) {
        item {
            LargeTitle("资料库") {
                if (model.scanning) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                IconButton(onAddFolder) {
                    Icon(Icons.Rounded.Add, "添加文件夹", tint = MaterialTheme.colorScheme.primary)
                }
            }
            SearchField(query) { query = it }
            Spacer(Modifier.height(8.dp))
        }
        when {
            query.isNotBlank() -> {
                if (results.isEmpty()) item { Hint("没有匹配的音频") }
                itemsIndexed(results, key = { _, t -> t.uri }) { index, _ -> TrackRow(model, results, index) }
            }
            albums.isEmpty() && model.loading -> Unit
            albums.isEmpty() -> item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Hint(
                        if (model.scanning) "正在扫描…"
                        else "添加存放音频的文件夹。\n同名的 .vtt 字幕会自动匹配。"
                    )
                    Button(onAddFolder) { Text("选择文件夹") }
                }
            }
            else -> itemsIndexed(albums, key = { _, a -> a.id }) { _, item ->
                ListRow(item.coverUri, item.name, item.name, "${item.tracks.size} 首", onClick = { onAlbum(item.id) }) {
                    Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun FavoritesScreen(model: PlayerViewModel) {
    val favorites = model.tracks.filter { it.uri in model.favorites }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding) {
        item { LargeTitle("收藏") }
        if (favorites.isEmpty()) item { Hint("点按曲目右侧的爱心即可收藏") }
        itemsIndexed(favorites, key = { _, t -> t.uri }) { index, _ -> TrackRow(model, favorites, index) }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(
        title,
        Modifier.padding(start = 16.dp, top = 16.dp, bottom = 6.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 13.sp,
    )
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        content = content,
    )
}

@Composable
internal fun SettingRow(label: String, trailing: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            label,
            Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        trailing()
    }
}

@Composable
private fun <T> Choices(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row {
        options.forEach {
            TextButton({ onSelect(it) }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(
                    label(it),
                    color = if (it == selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (it == selected) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
fun SettingsScreen(model: PlayerViewModel, onAddFolder: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, bottom = 180.dp),
    ) {
        LargeTitle("设置")
        Section("音频文件夹") {
            model.roots.forEach { root ->
                SettingRow(Uri.decode(root).substringAfterLast(':').ifEmpty { "根目录" }) {
                    IconButton({ model.removeRoot(root) }) {
                        Icon(Icons.Rounded.Close, "移除", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            SettingRow("添加文件夹") {
                IconButton(onAddFolder) { Icon(Icons.Rounded.Add, "添加", tint = MaterialTheme.colorScheme.primary) }
            }
            SettingRow("自动更新资料库") { Switch(model.autoScan, model::updateAutoScan) }
            SettingRow("按 RJ 号联网获取封面") { Switch(model.onlineCovers, model::updateOnlineCovers) }
            SettingRow("重新扫描") {
                IconButton(model::rescan, enabled = !model.scanning) {
                    Icon(Icons.Rounded.Refresh, "扫描", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
        Section("播放") {
            SettingRow("记忆播放进度") { Switch(model.resume, model::updateResume) }
            SettingRow("快进快退") {
                Choices(listOf(5, 10, 15, 30), model.skipSeconds, { "${it}秒" }, model::updateSkipSeconds)
            }
        }
        Section("悬浮歌词") {
            val floating by PlaybackControls.floating.collectAsStateWithLifecycle()
            val setFloating = rememberFloatingToggle(model)
            SettingRow("在其他应用上显示歌词") { Switch(floating.enabled, setFloating) }
            SettingRow("锁定（触摸穿透）") {
                Switch(
                    floating.locked,
                    { locked -> model.updateFloating { it.copy(locked = locked) } },
                    enabled = floating.enabled,
                )
            }
            SettingRow("恢复默认位置") {
                IconButton({ model.updateFloating { it.copy(y = -1) } }, enabled = floating.enabled) {
                    Icon(Icons.Rounded.Refresh, "恢复默认位置", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
        Section("歌词") {
            SettingRow("显示歌词时屏幕常亮") { Switch(model.keepScreenOn, model::updateKeepScreenOn) }
            SettingRow("字号") {
                Choices(
                    listOf(18, 22, 28),
                    model.lyricSize,
                    { if (it == 18) "小" else if (it == 22) "中" else "大" },
                    model::updateLyricSize,
                )
            }
        }
        Section("软件更新") { UpdateSettings(model.updates) }
    }
}
