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
import androidx.compose.material3.ButtonDefaults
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.nlhaiuy.asplayer.PlayerViewModel
import kotlinx.serialization.Serializable

/** 列表底部需要让出的高度（导航条与悬浮播放条）。 */
internal val LocalBottomInset = compositionLocalOf<Dp> { 0.dp }

private val MINI_PLAYER_HEIGHT = 76.dp

/** Navigation 3 的目的地。没有底栏：音声库是首页，设置和作品页叠在其上。 */
@Serializable
private data object LibraryKey : NavKey

@Serializable
private data object OnlineKey : NavKey

@Serializable
private data class WorkKey(val key: String) : NavKey

@Serializable
private data object SettingsKey : NavKey

@Serializable
private data object PickerKey : NavKey

@Composable
fun AppRoot(model: PlayerViewModel) {
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.flushFavorites() }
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
    val mini = model.state.track != null && !picking
    val navigation = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    // 返回栈由当前状态推导：音声库永远在底（保住列表滚动位置），在线页/作品页叠在其上，
    // 设置与文件夹选择再叠一层。栈里至少两层时 NavDisplay 才会接管系统返回，
    // 否则在在线页/作品页按返回会直接退出应用。
    val backStack = rememberNavBackStack(LibraryKey)
    val desired = buildList<NavKey> {
        add(LibraryKey)
        when {
            model.online -> add(OnlineKey)
            openWork != null -> add(WorkKey(openWork.key))
        }
        if (settings) add(SettingsKey)
        if (picking) add(PickerKey)
    }
    LaunchedEffect(desired) {
        // 只改动变化的尾部，保留下层页面的保存状态（滚动位置等）
        val current = backStack.toList()
        if (current != desired) {
            val common = current.zip(desired).takeWhile { (a, b) -> a == b }.size
            repeat(current.size - common) { backStack.removeAt(backStack.lastIndex) }
            backStack.addAll(desired.drop(common))
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalBottomInset provides navigation + if (mini) MINI_PLAYER_HEIGHT else 0.dp) {
                NavDisplay(
                    backStack = backStack,
                    onBack = {
                        when (backStack.lastOrNull()) {
                            PickerKey -> picking = false
                            SettingsKey -> settings = false
                            is WorkKey -> model.closeWork()
                            OnlineKey -> when {
                                model.site == "asmr" && model.onlineWork != null -> model.backFromOnlineWork()
                                model.onlineBackStack.isNotEmpty() -> model.onlineBack()
                                else -> model.selectSource("local")
                            }
                            else -> Unit
                        }
                    },
                    entryDecorators = listOf(
                        rememberSaveableStateHolderNavEntryDecorator(),
                        rememberViewModelStoreNavEntryDecorator(),
                    ),
                    entryProvider = entryProvider {
                        entry<LibraryKey> {
                            LibraryScreen(model, onSettings = { settings = true }) { picking = true }
                        }
                        entry<OnlineKey> { OnlineHost(model) { settings = true } }
                        entry<WorkKey> { key ->
                            model.work(key.key)?.let { WorkScreen(model, it) }
                                ?: LibraryScreen(model, onSettings = { settings = true }) { picking = true }
                        }
                        entry<SettingsKey> {
                            SettingsScreen(model, { settings = false }) { picking = true }
                        }
                        entry<PickerKey> {
                            FolderPicker(model, { picking = false }) { systemPicker.launch(null) }
                        }
                    },
                )
            }

            if (mini) {
                val surface = MaterialTheme.colorScheme.surface
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(0f to Color.Transparent, 1f to surface))
                        .navigationBarsPadding(),
                ) { MiniPlayer(model) { expanded = true } }
            }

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
            confirmButton = { TextButton({ model.message = null }, ButtonDefaults.shapes()) { Text("好") } },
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
                // 进度环是一圈沿按钮外缘的轮廓：按钮变宽时一起变成胶囊形
                ProgressOutline(
                    if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f,
                    Modifier.fillMaxSize(),
                    MaterialTheme.colorScheme.primary,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
                FilledTonalIconButton(model::toggle, IconButtonDefaults.shapes(), Modifier.fillMaxSize().padding(4.dp), interactionSource = playSource) {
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

/** 沿圆角矩形（高度的一半为圆角，即圆或胶囊）外缘画进度：淡色轨道加实色进度。 */
@Composable
private fun ProgressOutline(progress: Float, modifier: Modifier, color: Color, track: Color) {
    androidx.compose.foundation.Canvas(modifier) {
        val stroke = 2.5.dp.toPx()
        val rect = androidx.compose.ui.geometry.Rect(stroke / 2, stroke / 2, size.width - stroke / 2, size.height - stroke / 2)
        val path = androidx.compose.ui.graphics.Path().apply {
            addRoundRect(androidx.compose.ui.geometry.RoundRect(rect, androidx.compose.ui.geometry.CornerRadius(rect.height / 2)))
        }
        drawPath(path, track, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
        if (progress > 0f) {
            val measure = androidx.compose.ui.graphics.PathMeasure()
            measure.setPath(path, false)
            val part = androidx.compose.ui.graphics.Path()
            measure.getSegment(0f, measure.length * progress, part, true)
            drawPath(part, color, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        }
    }
}
