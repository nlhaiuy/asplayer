package com.nlhaiuy.asplayer.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nlhaiuy.asplayer.PlayerViewModel

private val tabs = listOf(
    "资料库" to Icons.Rounded.LibraryMusic,
    "收藏" to Icons.Rounded.Favorite,
    "设置" to Icons.Rounded.Settings,
)

@Composable
fun AppRoot(model: PlayerViewModel) {
    var tab by rememberSaveable { mutableStateOf(0) }
    var albumId by rememberSaveable { mutableStateOf<String?>(null) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        if (it != null) model.addRoot(it)
    }

    BackHandler(enabled = !expanded && tab == 0 && albumId != null) { albumId = null }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Box(Modifier.fillMaxSize().statusBarsPadding()) {
            when (tab) {
                0 -> LibraryScreen(model, albumId, { albumId = it }) { pickFolder.launch(null) }
                1 -> FavoritesScreen(model)
                else -> SettingsScreen(model) { pickFolder.launch(null) }
            }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (model.state.track != null) {
                MiniPlayer(model) { expanded = true }
                Spacer(Modifier.height(8.dp))
            }
            Row(Modifier.fillMaxWidth().glass().padding(6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                tabs.forEachIndexed { index, (label, icon) ->
                    val selected = tab == index
                    val tint = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(if (selected) tint.copy(alpha = 0.16f) else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable {
                                if (tab == index && index == 0) albumId = null
                                tab = index
                            }
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(icon, null, tint = tint)
                        Text(label, fontSize = 11.sp, color = tint, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = expanded && model.state.track != null,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            BackHandler { expanded = false }
            NowPlaying(model) { expanded = false }
        }
    }

    UpdateDialog(model)

    model.error?.let { message ->
        AlertDialog(
            onDismissRequest = { model.error = null },
            confirmButton = { TextButton({ model.error = null }) { Text("好") } },
            text = { Text(message) },
        )
    }
}

@Composable
private fun MiniPlayer(model: PlayerViewModel, onOpen: () -> Unit) {
    val state = model.state
    val track = state.track ?: return
    Row(
        Modifier.fillMaxWidth().glass().clickable(onClick = onOpen).padding(start = 8.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(track.coverUri, track.folderName, 44.dp, 22.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                track.folderName,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(model::toggle) {
            Icon(
                if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (state.playing) "暂停" else "播放",
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
        IconButton(model::next) {
            Icon(Icons.Rounded.SkipNext, "下一曲", tint = MaterialTheme.colorScheme.onSurface)
        }
    }
}
