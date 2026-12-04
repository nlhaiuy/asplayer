package com.nlhaiuy.asplayer.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.min
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.nlhaiuy.asplayer.PlayerViewModel
import com.nlhaiuy.asplayer.data.Files
import com.nlhaiuy.asplayer.data.Vtt
import com.nlhaiuy.asplayer.playback.PlaybackControls
import com.nlhaiuy.asplayer.playback.SleepMode

private val dim = Color.White.copy(alpha = 0.6f)

@Composable
fun NowPlaying(model: PlayerViewModel, onClose: () -> Unit) {
    val state = model.state
    val track = state.track ?: return
    var lyrics by rememberSaveable { mutableStateOf(false) }
    val favorite = track.uri in model.favorites

    Box(
        Modifier.fillMaxSize().background(Color(0xFF17131F))
            // 拦截触摸，避免点到下层列表
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        if (track.coverUri == null) {
            Box(Modifier.fillMaxSize().background(placeholderBrush(track.folderName)))
        } else {
            // 以极低分辨率解码再放大，各系统版本都能得到柔和的模糊背景
            AsyncImage(
                ImageRequest.Builder(LocalContext.current).data(track.coverUri).size(24).build(),
                null,
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))

        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "收起", tint = Color.White) }
                Spacer(Modifier.weight(1f))
                FloatingButton(model)
                IconButton({ lyrics = !lyrics }) {
                    Icon(Icons.Rounded.Lyrics, "歌词", tint = if (lyrics) Accent else Color.White)
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (lyrics) {
                    LyricsView(model)
                } else {
                    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Cover(track.coverUri, track.folderName, min(maxWidth, maxHeight), 28.dp, Modifier.clickable { lyrics = true })
                    }
                }
            }

            Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title,
                        color = Color.White,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(track.folderName, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton({ model.toggleFavorite(track.uri) }) {
                    Icon(
                        if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        "收藏",
                        tint = if (favorite) Accent else Color.White,
                    )
                }
            }

            Progress(model)

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SkipButton("−${model.skipSeconds}") { model.skip(-model.skipSeconds) }
                BigButton(Icons.Rounded.SkipPrevious, "上一曲", 40, model::previous)
                BigButton(
                    if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (state.playing) "暂停" else "播放",
                    60,
                    model::toggle,
                )
                BigButton(Icons.Rounded.SkipNext, "下一曲", 40, model::next)
                SkipButton("+${model.skipSeconds}") { model.skip(model.skipSeconds) }
            }

            Toolbar(model)
        }
    }
}

@Composable
private fun FloatingButton(model: PlayerViewModel) {
    val config by PlaybackControls.floating.collectAsStateWithLifecycle()
    val setEnabled = rememberFloatingToggle(model)
    IconButton({ setEnabled(!config.enabled) }) {
        Icon(
            Icons.Rounded.PictureInPictureAlt,
            if (config.enabled) "关闭悬浮歌词" else "开启悬浮歌词",
            tint = if (config.enabled) Accent else Color.White,
        )
    }
}

@Composable
private fun BigButton(icon: ImageVector, label: String, size: Int, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size((size + 12).dp)) {
        Icon(icon, label, Modifier.size(size.dp), tint = Color.White)
    }
}

@Composable
private fun SkipButton(text: String, onClick: () -> Unit) {
    TextButton(onClick, contentPadding = PaddingValues(4.dp)) {
        Text(text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Progress(model: PlayerViewModel) {
    val state = model.state
    var dragging by remember { mutableStateOf<Float?>(null) }
    val duration = state.durationMs.coerceAtLeast(1).toFloat()
    val value = dragging ?: state.positionMs.toFloat().coerceIn(0f, duration)
    Slider(
        value = value,
        onValueChange = { dragging = it },
        onValueChangeFinished = {
            dragging?.let { model.seekTo(it.toLong()) }
            dragging = null
        },
        valueRange = 0f..duration,
        colors = SliderDefaults.colors(
            thumbColor = Color.White,
            activeTrackColor = Color.White,
            inactiveTrackColor = Color.White.copy(alpha = 0.25f),
        ),
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(Files.formatTime(value.toLong()), color = dim, fontSize = 12.sp)
        Text("-" + Files.formatTime(state.durationMs - value.toLong()), color = dim, fontSize = 12.sp)
    }
}

@Composable
private fun Toolbar(model: PlayerViewModel) {
    val state = model.state
    val sleep by PlaybackControls.sleep.collectAsStateWithLifecycle()
    val loop by PlaybackControls.abLoop.collectAsStateWithLifecycle()
    var speedMenu by remember { mutableStateOf(false) }
    var sleepMenu by remember { mutableStateOf(false) }

    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(model::toggleShuffle) {
            Icon(Icons.Rounded.Shuffle, "随机播放", tint = if (state.shuffle) Accent else dim)
        }
        IconButton(model::cycleRepeat) {
            Icon(
                if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                "循环模式",
                tint = if (state.repeatMode == Player.REPEAT_MODE_OFF) dim else Accent,
            )
        }
        TextButton(model::cycleAbLoop) {
            Text(
                when {
                    loop.startMs == null -> "A-B"
                    loop.endMs == null -> "A-…"
                    else -> "A-B ✓"
                },
                color = if (loop.startMs == null) dim else Accent,
            )
        }
        Box {
            TextButton({ speedMenu = true }) {
                Text("${state.speed}×", color = if (state.speed == 1f) dim else Accent)
            }
            DropdownMenu(speedMenu, { speedMenu = false }) {
                listOf(0.5f, 0.75f, 0.9f, 1f, 1.1f, 1.25f, 1.5f, 2f).forEach {
                    DropdownMenuItem({ Text("$it×") }, { model.setSpeed(it); speedMenu = false })
                }
            }
        }
        Box {
            IconButton({ sleepMenu = true }) {
                Icon(Icons.Rounded.Bedtime, "定时关闭", tint = if (sleep == SleepMode.Off) dim else Accent)
            }
            DropdownMenu(sleepMenu, { sleepMenu = false }) {
                listOf(10, 20, 30, 45, 60, 90).forEach {
                    DropdownMenuItem({ Text("$it 分钟") }, { model.setSleepMinutes(it); sleepMenu = false })
                }
                DropdownMenuItem({ Text("播完当前曲目") }, { model.setSleep(SleepMode.EndOfTrack); sleepMenu = false })
                if (sleep != SleepMode.Off) {
                    DropdownMenuItem({ Text("关闭定时") }, { model.setSleep(SleepMode.Off); sleepMenu = false })
                }
            }
        }
    }
}

@Composable
private fun LyricsView(model: PlayerViewModel) {
    val pickSubtitle = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) model.loadManualSubtitle(it)
    }
    val view = LocalView.current
    DisposableEffect(model.keepScreenOn) {
        view.keepScreenOn = model.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    val cues = model.cues
    if (cues.isEmpty()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("暂无歌词", color = dim)
            TextButton({ pickSubtitle.launch(arrayOf("*/*")) }) { Text("选择 VTT 文件", color = Accent) }
        }
        return
    }

    val current = Vtt.indexAt(cues, model.state.positionMs + model.lyricOffset)
    val list = rememberLazyListState()
    val dragged by list.interactionSource.collectIsDraggedAsState()

    Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val half = maxHeight / 2
            LaunchedEffect(current, dragged, cues) {
                // 让当前行停在上方约三分之一处；手动拖动时暂停跟随
                if (!dragged) list.animateScrollToItem(current.coerceAtLeast(0))
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                state = list,
                contentPadding = PaddingValues(top = half * 0.6f, bottom = half),
            ) {
                itemsIndexed(cues) { index, cue ->
                    val active = index == current
                    Text(
                        cue.text,
                        Modifier.fillMaxWidth()
                            .clickable { model.seekTo(cue.startMs - model.lyricOffset) }
                            .padding(vertical = 10.dp),
                        color = if (active) Color.White else Color.White.copy(alpha = 0.38f),
                        fontSize = model.lyricSize.sp,
                        lineHeight = (model.lyricSize * 1.4f).sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().height(40.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton({ model.adjustLyricOffset(-500) }) { Text("延后", color = dim) }
            Text("%+.1f 秒".format(model.lyricOffset / 1000f), color = dim, fontSize = 12.sp)
            TextButton({ model.adjustLyricOffset(500) }) { Text("提前", color = dim) }
            TextButton({ pickSubtitle.launch(arrayOf("*/*")) }) { Text("换字幕", color = dim) }
        }
    }
}
