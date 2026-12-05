package com.nlhaiuy.asplayer.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nlhaiuy.asplayer.PlayerViewModel

private val tabs = listOf(
    "音声库" to Icons.Rounded.LibraryMusic,
    "收藏" to Icons.Rounded.Favorite,
    "设置" to Icons.Rounded.Settings,
)

@Composable
fun AppRoot(model: PlayerViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        if (it != null) model.addRoot(it)
    }
    val openWork = model.openWorks.lastOrNull()?.let(model::work)

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            bottomBar = {
                Column {
                    if (model.state.track != null) MiniPlayer(model) { expanded = true }
                    ShortNavigationBar {
                        tabs.forEachIndexed { index, (label, icon) ->
                            ShortNavigationBarItem(
                                selected = tab == index,
                                onClick = {
                                    if (tab == index) model.openWorks.clear()
                                    tab = index
                                },
                                icon = { Icon(icon, null) },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            },
        ) { padding ->
            // 顶栏自行处理状态栏高度，这里只避让底栏
            Box(Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding())) {
                when {
                    tab == 0 && openWork != null -> WorkScreen(model, openWork)
                    tab == 0 -> LibraryScreen(model) { pickFolder.launch(null) }
                    tab == 1 -> FavoritesScreen(model)
                    else -> SettingsScreen(model) { pickFolder.launch(null) }
                }
            }
        }

        BackHandler(enabled = !expanded && tab == 0 && openWork != null) { model.closeWork() }

        AnimatedVisibility(
            visible = expanded && model.state.track != null,
            enter = slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it },
            exit = slideOutVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it },
        ) {
            BackHandler { expanded = false }
            NowPlaying(
                model,
                onClose = { expanded = false },
                onOpenWork = {
                    model.openWork(it)
                    tab = 0
                    expanded = false
                },
            )
        }
    }

    UpdateDialog(model)

    model.message?.let { message ->
        AlertDialog(
            onDismissRequest = { model.message = null },
            confirmButton = { TextButton({ model.message = null }) { Text("好") } },
            text = { Text(message) },
        )
    }
}

@Composable
private fun MiniPlayer(model: PlayerViewModel, onOpen: () -> Unit) {
    val state = model.state
    val track = state.track ?: return
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.clickable(onClick = onOpen)) {
            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(model.coverOf(track.uri), Modifier.size(48.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        model.workOf(track.uri)?.title.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FilledIconButton(model::toggle, IconButtonDefaults.shapes()) {
                    Icon(
                        if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (state.playing) "暂停" else "播放",
                    )
                }
                IconButton(model::next) { Icon(Icons.Rounded.SkipNext, "下一曲") }
            }
            LinearWavyProgressIndicator(
                progress = {
                    if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
                },
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
                amplitude = { if (state.playing) 1f else 0f },
            )
        }
    }
}
