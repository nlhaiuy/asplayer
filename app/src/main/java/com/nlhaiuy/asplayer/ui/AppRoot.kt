package com.nlhaiuy.asplayer.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nlhaiuy.asplayer.PlayerViewModel

/** 列表底部需要让出的高度（导航条与悬浮播放条）。 */
internal val LocalBottomInset = compositionLocalOf<Dp> { 0.dp }

private val MINI_PLAYER_HEIGHT = 76.dp

/** 没有底栏：音声库是首页，设置和作品页叠在其上。 */
@Composable
fun AppRoot(model: PlayerViewModel) {
    var settings by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val systemPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        if (it != null) {
            model.addRoot(it)
            picking = false
        }
    }
    val openWork = model.openWorks.lastOrNull()?.let(model::work)
    // 离开首页再回来时保留分页与滚动位置
    val screens = rememberSaveableStateHolder()
    val mini = model.state.track != null && !picking
    val navigation = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalBottomInset provides navigation + if (mini) MINI_PLAYER_HEIGHT else 0.dp) {
                when {
                    picking -> FolderPicker(model, { picking = false }) { systemPicker.launch(null) }
                    settings -> screens.SaveableStateProvider("settings") {
                        SettingsScreen(model, { settings = false }) { picking = true }
                    }
                    model.online -> OnlineHost(model) { settings = true }
                    openWork != null -> WorkScreen(model, openWork)
                    else -> screens.SaveableStateProvider("library") {
                        LibraryScreen(model, onSettings = { settings = true }) { picking = true }
                    }
                }
            }

            if (mini) {
                val surface = MaterialTheme.colorScheme.surface
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(0f to Color.Transparent, 1f to surface))
                        .navigationBarsPadding(),
                ) { MiniPlayer(model) { expanded = true } }
            }

            BackHandler(enabled = !expanded && !picking && model.online && model.onlineWork != null) { model.closeOnlineWork() }
            BackHandler(enabled = !expanded && !picking && !settings && model.online && model.onlineWork == null && model.onlineBackStack.isNotEmpty()) { model.onlineBack() }
            BackHandler(enabled = !expanded && !picking && settings) { settings = false }
            BackHandler(enabled = !expanded && !picking && !model.online && !settings && openWork != null) { model.closeWork() }
            BackHandler(enabled = !expanded && !picking && !model.online && !settings && openWork == null && model.localBackStack.isNotEmpty()) { model.localBack() }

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
                        settings = false
                        expanded = false
                    },
                    onOpenOnline = {
                        model.state.track?.let { track -> model.openOnlineFromTrack(track.uri) }
                        settings = false
                        expanded = false
                    },
                )
            }
        }
    }

    UpdateDialog(model)
    Box(Modifier.fillMaxSize()) { UpdateBanner(model, Modifier.align(Alignment.TopCenter)) }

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
        onClick = onOpen,
        // 下沿贴着导航栏区域：播放栏到小白条的间距，和小白条到屏幕底边的间距大致相等
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp),
        shape = RoundedCornerShape(32.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 3.dp,
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(model.coverOf(track.uri), Modifier.size(46.dp), corner = 23.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    (model.workOf(track.uri)?.title ?: track.album).orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // 播放和下一曲是一组按钮：按下一个，另一个让位
            val playSource = remember { MutableInteractionSource() }
            val nextSource = remember { MutableInteractionSource() }
            ButtonGroup(overflowIndicator = {}, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
            // 播放按钮外圈兼作进度条：细线、淡色轨道，不抢眼
            Box(Modifier.animateWidth(playSource).size(46.dp), Alignment.Center) {
                CircularProgressIndicator(
                    progress = {
                        if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f)
                        else 0f
                    },
                    modifier = Modifier.fillMaxSize(),
                    strokeWidth = 2.5.dp,
                    trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
                FilledTonalIconButton(model::toggle, IconButtonDefaults.shapes(), Modifier.size(39.dp), interactionSource = playSource) {
                    Icon(
                        if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (state.playing) "暂停" else "播放",
                    )
                }
            }
            }
            item {
            FilledTonalIconButton(
                model::next,
                IconButtonDefaults.shapes(),
                Modifier.animateWidth(nextSource).size(46.dp),
                interactionSource = nextSource,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                ),
            ) {
                Icon(Icons.Rounded.SkipNext, "下一曲")
            }
            }
            }
        }
    }
}
