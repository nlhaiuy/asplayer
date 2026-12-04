package com.nlhaiuy.asplayer.ui

import android.content.Context
import android.media.AudioManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.PlayerViewModel
import com.nlhaiuy.asplayer.data.Files
import com.nlhaiuy.asplayer.data.Track
import com.nlhaiuy.asplayer.playback.PlaybackControls
import com.nlhaiuy.asplayer.playback.SleepMode
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun NowPlaying(model: PlayerViewModel, onClose: () -> Unit) {
    val state = model.state
    val track = state.track ?: return
    var lyrics by rememberSaveable { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(false) }
    var drag by remember { mutableFloatStateOf(0f) }
    val closeDistance = with(LocalDensity.current) { 120.dp.toPx() }

    // 下滑收起只挂在顶部和封面区域，避免与歌词滚动冲突
    val dismiss = Modifier.pointerInput(Unit) {
        detectVerticalDragGestures(
            onDragEnd = { if (drag > closeDistance) onClose() else drag = 0f },
            onDragCancel = { drag = 0f },
        ) { _, amount -> drag = (drag + amount).coerceAtLeast(0f) }
    }

    Surface(
        Modifier.offset { IntOffset(0, drag.roundToInt()) }.fillMaxSize()
            // 拦截触摸，避免点到下层列表
            .pointerInput(Unit) { detectTapGestures { } },
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth().then(dismiss), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "收起") }
                Text(
                    track.folderName,
                    Modifier.weight(1f).padding(horizontal = 8.dp),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton({ more = true }) { Icon(Icons.Rounded.MoreHoriz, "更多") }
            }

            if (lyrics) {
                Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { LyricsView(model) }
            } else {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().then(dismiss), Alignment.Center) {
                    val scale by animateFloatAsState(
                        if (state.playing) 1f else 0.86f,
                        MaterialTheme.motionScheme.defaultSpatialSpec(),
                        label = "cover",
                    )
                    Cover(
                        track.coverUri,
                        min(maxWidth, maxHeight - 16.dp),
                        Modifier.scale(scale).clickable(onClickLabel = "显示歌词") { lyrics = true },
                        corner = 36.dp,
                    )
                }
            }

            TitleRow(model, track)
            Progress(model)
            Transport(model)
            VolumeBar()
            Toolbar(model, lyrics) { lyrics = !lyrics }
        }
    }

    if (more) PlayerOptions(model) { more = false }
}

@Composable
private fun TitleRow(model: PlayerViewModel, track: Track) {
    val favorite = track.uri in model.favorites
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            track.title,
            Modifier.weight(1f).padding(end = 12.dp),
            style = MaterialTheme.typography.headlineSmallEmphasized,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        FilledTonalIconToggleButton(favorite, { model.toggleFavorite(track.uri) }, IconButtonDefaults.toggleableShapes()) {
            Icon(
                if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                if (favorite) "取消收藏" else "收藏",
            )
        }
    }
}

/** 拖动用滑块，轨道用波浪进度条；暂停时波浪归平。 */
@Composable
private fun Progress(model: PlayerViewModel) {
    val state = model.state
    var dragging by remember { mutableStateOf<Float?>(null) }
    val duration = state.durationMs.coerceAtLeast(1)
    val fraction = dragging ?: (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)
    val shown = (fraction * state.durationMs).toLong()
    val slider = rememberSliderState()
    SideEffect { slider.value = fraction }
    Slider(
        state = slider,
        onValueChange = { dragging = it },
        onValueChangeFinished = {
            dragging?.let { if (model.state.durationMs > 0) model.seekTo((it * model.state.durationMs).toLong()) }
            dragging = null
        },
        modifier = Modifier.semantics { contentDescription = "播放进度" },
        track = {
            LinearWavyProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth(),
                amplitude = { if (state.playing && dragging == null) 1f else 0f },
            )
        },
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(Files.formatTime(shown), style = MaterialTheme.typography.labelMedium)
        Text("-" + Files.formatTime(state.durationMs - shown), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun Transport(model: PlayerViewModel) {
    val playing = model.state.playing
    val seconds = model.skipSeconds
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SkipButton(model::previous, Icons.Rounded.SkipPrevious, "上一曲")
        FilledIconButton(model::toggle, IconButtonDefaults.shapes(), Modifier.size(width = 128.dp, height = 88.dp)) {
            Icon(
                if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (playing) "暂停" else "播放",
                Modifier.size(44.dp),
            )
        }
        SkipButton(model::next, Icons.Rounded.SkipNext, "下一曲")
    }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        FilledTonalButton({ model.skip(-seconds) }) { Text("后退 $seconds 秒") }
        FilledTonalButton({ model.skip(seconds) }) { Text("前进 $seconds 秒") }
    }
}

@Composable
private fun SkipButton(onClick: () -> Unit, icon: ImageVector, label: String) {
    FilledTonalIconButton(onClick, IconButtonDefaults.shapes(), Modifier.size(width = 72.dp, height = 72.dp)) {
        Icon(icon, label, Modifier.size(32.dp))
    }
}

@Composable
private fun VolumeBar() {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val max = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    fun read() = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
    var volume by remember { mutableFloatStateOf(read()) }
    var dragging by remember { mutableStateOf(false) }
    // 跟随实体音量键
    LaunchedEffect(Unit) {
        while (true) {
            delay(500)
            if (!dragging) volume = read()
        }
    }
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Rounded.VolumeDown, null)
        Spacer(Modifier.width(8.dp))
        val slider = rememberSliderState()
        SideEffect { slider.value = volume }
        Slider(
            state = slider,
            onValueChange = {
                dragging = true
                volume = it
                runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, (it * max).roundToInt(), 0) }
            },
            onValueChangeFinished = { dragging = false },
            modifier = Modifier.weight(1f).semantics { contentDescription = "音量" },
        )
        Spacer(Modifier.width(8.dp))
        Icon(Icons.AutoMirrored.Rounded.VolumeUp, null)
    }
}

@Composable
private fun Toolbar(model: PlayerViewModel, lyrics: Boolean, onLyrics: () -> Unit) {
    val floating by PlaybackControls.floating.collectAsStateWithLifecycle()
    val setFloating = rememberFloatingToggle(model)
    val sleep by PlaybackControls.sleep.collectAsStateWithLifecycle()
    var sleepMenu by remember { mutableStateOf(false) }
    HorizontalFloatingToolbar(expanded = true, modifier = Modifier.padding(vertical = 12.dp).height(64.dp)) {
        ToolbarToggle(lyrics, Icons.Rounded.Lyrics, "歌词") { onLyrics() }
        Spacer(Modifier.width(12.dp))
        ToolbarToggle(floating.enabled, Icons.Rounded.PictureInPictureAlt, "悬浮歌词") { setFloating(it) }
        Spacer(Modifier.width(12.dp))
        Box {
            ToolbarToggle(sleep != SleepMode.Off, Icons.Rounded.Bedtime, "定时关闭") { sleepMenu = true }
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
private fun ToolbarToggle(checked: Boolean, icon: ImageVector, label: String, onChange: (Boolean) -> Unit) {
    FilledIconToggleButton(checked, onChange, IconButtonDefaults.toggleableShapes()) { Icon(icon, label) }
}
