package com.nlhaiuy.asplayer.ui

import android.content.Context
import android.media.AudioManager
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.nlhaiuy.asplayer.PlayerViewModel
import com.nlhaiuy.asplayer.data.Files
import com.nlhaiuy.asplayer.data.Track
import com.nlhaiuy.asplayer.playback.PlaybackControls
import com.nlhaiuy.asplayer.playback.SleepMode
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

internal val dim = Color.White.copy(alpha = 0.6f)

/** 深色背景上的液态玻璃：半透明高光 + 细描边。 */
internal fun Modifier.darkGlass(shape: androidx.compose.ui.graphics.Shape = CircleShape) = this
    .clip(shape)
    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.09f))))
    .border(
        0.8.dp,
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.08f))),
        shape,
    )

@Composable
fun NowPlaying(model: PlayerViewModel, onClose: () -> Unit) {
    val state = model.state
    val track = state.track ?: return
    var lyrics by rememberSaveable { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(false) }
    var drag by remember { mutableFloatStateOf(0f) }
    val closeDistance = with(LocalDensity.current) { 120.dp.toPx() }

    // 只挂在顶部和封面区域，避免与歌词滚动冲突
    val dismiss = Modifier.pointerInput(Unit) {
        detectVerticalDragGestures(
            onDragEnd = { if (drag > closeDistance) onClose() else drag = 0f },
            onDragCancel = { drag = 0f },
        ) { _, amount -> drag = (drag + amount).coerceAtLeast(0f) }
    }

    Box(
        Modifier.offset { IntOffset(0, drag.roundToInt()) }.fillMaxSize().background(Color(0xFF17131F))
            // 拦截触摸，避免点到下层列表
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        Backdrop(track)

        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 28.dp),
        ) {
            Box(
                Modifier.fillMaxWidth().height(32.dp).then(dismiss).clickable(onClickLabel = "收起", onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(40.dp, 5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.45f)))
            }

            if (lyrics) {
                Row(Modifier.then(dismiss).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(track.coverUri, track.folderName, 60.dp, 12.dp, Modifier.clickable { lyrics = false })
                    Spacer(Modifier.width(14.dp))
                    TitleBlock(model, track, 17, Modifier.weight(1f))
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { LyricsView(model) }
            } else {
                BoxWithConstraints(
                    Modifier.weight(1f).fillMaxWidth().then(dismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    val scale by animateFloatAsState(
                        if (state.playing) 1f else 0.82f,
                        spring(dampingRatio = 0.65f, stiffness = 300f),
                        label = "cover",
                    )
                    val side = min(maxWidth, maxHeight - 24.dp)
                    Cover(
                        track.coverUri, track.folderName, side, 18.dp,
                        Modifier.scale(scale)
                            .shadow(if (state.playing) 28.dp else 8.dp, androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
                            .clickable { lyrics = true },
                    )
                }
                TitleBlock(model, track, 22, Modifier.fillMaxWidth().padding(top = 12.dp))
            }

            Progress(model)
            Transport(model)
            VolumeBar()
            BottomBar(model, lyrics, { lyrics = !lyrics }) { more = true }
        }
    }

    if (more) PlayerOptions(model) { more = false }
}

@Composable
private fun Backdrop(track: Track) {
    Box(Modifier.fillMaxSize().background(placeholderBrush(track.folderName)))
    if (track.coverUri != null) {
        // 低分辨率解码加模糊；低版本系统不支持模糊时，放大本身也足够柔和
        AsyncImage(
            ImageRequest.Builder(LocalContext.current).data(track.coverUri).size(48).build(),
            null,
            Modifier.fillMaxSize().scale(1.4f).blur(48.dp),
            contentScale = ContentScale.Crop,
        )
    }
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.30f), Color.Black.copy(alpha = 0.68f)))
        )
    )
}

@Composable
private fun TitleBlock(model: PlayerViewModel, track: Track, size: Int, modifier: Modifier) {
    val favorite = track.uri in model.favorites
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                color = Color.White,
                fontSize = size.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(track.folderName, color = dim, fontSize = (size - 4).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(12.dp))
        IconButton({ model.toggleFavorite(track.uri) }, Modifier.size(38.dp).darkGlass()) {
            Icon(
                if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                if (favorite) "取消收藏" else "收藏",
                Modifier.size(20.dp),
                tint = Color.White,
            )
        }
    }
}

/** iOS 风格胶囊滑条：无滑块，按住时加粗。value 取 0..1。 */
@Composable
private fun PillBar(
    value: Float,
    label: String,
    onChange: (Float) -> Unit,
    onFinish: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var pressed by remember { mutableStateOf(false) }
    val height by animateDpAsState(if (pressed) 13.dp else 7.dp, label = "bar")
    val change by rememberUpdatedState(onChange)
    val finish by rememberUpdatedState(onFinish)
    Box(
        modifier
            .height(30.dp)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
                setProgress { change(it); finish(it); true }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun fraction(x: Float) = (x / size.width).coerceIn(0f, 1f)
                    var current = fraction(down.position.x)
                    pressed = true
                    change(current)
                    horizontalDrag(down.id) {
                        current = fraction(it.position.x)
                        change(current)
                        if (it.positionChange().x != 0f) it.consume()
                    }
                    pressed = false
                    finish(current)
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(height).clip(CircleShape).background(Color.White.copy(alpha = 0.22f))) {
            Box(
                Modifier.fillMaxWidth(value.coerceIn(0f, 1f)).fillMaxHeight()
                    .background(Color.White.copy(alpha = if (pressed) 1f else 0.8f))
            )
        }
    }
}

@Composable
private fun Progress(model: PlayerViewModel) {
    val state = model.state
    var dragging by remember { mutableStateOf<Float?>(null) }
    val duration = state.durationMs.coerceAtLeast(1)
    val fraction = dragging ?: (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)
    val shown = (fraction * state.durationMs).toLong()
    PillBar(
        fraction,
        "播放进度",
        onChange = { dragging = it },
        onFinish = {
            if (state.durationMs > 0) model.seekTo((it * model.state.durationMs).toLong())
            dragging = null
        },
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(Files.formatTime(shown), color = dim, fontSize = 12.sp)
        Text("-" + Files.formatTime(state.durationMs - shown), color = dim, fontSize = 12.sp)
    }
}

@Composable
private fun Transport(model: PlayerViewModel) {
    val playing = model.state.playing
    val seconds = model.skipSeconds
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SkipButton(seconds, false) { model.skip(-seconds) }
        TransportButton(Icons.Rounded.FastRewind, "上一曲", 42, model::previous)
        TransportButton(
            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            if (playing) "暂停" else "播放",
            60,
            model::toggle,
        )
        TransportButton(Icons.Rounded.FastForward, "下一曲", 42, model::next)
        SkipButton(seconds, true) { model.skip(seconds) }
    }
}

@Composable
private fun TransportButton(icon: ImageVector, label: String, size: Int, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size((size + 14).dp)) {
        Icon(icon, label, Modifier.size(size.dp), tint = Color.White)
    }
}

@Composable
private fun SkipButton(seconds: Int, forward: Boolean, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size(48.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                Icons.Rounded.Replay,
                if (forward) "快进 $seconds 秒" else "快退 $seconds 秒",
                // 水平镜像得到快进箭头
                Modifier.size(34.dp).graphicsLayer(scaleX = if (forward) -1f else 1f),
                tint = Color.White,
            )
            Text("$seconds", Modifier.padding(top = 3.dp), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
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
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.VolumeDown, null, Modifier.size(18.dp), tint = dim)
        PillBar(
            volume,
            "音量",
            onChange = {
                dragging = true
                volume = it
                runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, (it * max).roundToInt(), 0) }
            },
            onFinish = { dragging = false },
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
        )
        Icon(Icons.Rounded.VolumeUp, null, Modifier.size(18.dp), tint = dim)
    }
}

@Composable
private fun BottomBar(model: PlayerViewModel, lyrics: Boolean, onLyrics: () -> Unit, onMore: () -> Unit) {
    val floating by PlaybackControls.floating.collectAsStateWithLifecycle()
    val setFloating = rememberFloatingToggle(model)
    val sleep by PlaybackControls.sleep.collectAsStateWithLifecycle()
    var sleepMenu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 12.dp).darkGlass().padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        BarButton(Icons.Rounded.Lyrics, "歌词", lyrics, onLyrics)
        BarButton(Icons.Rounded.PictureInPictureAlt, "悬浮歌词", floating.enabled) { setFloating(!floating.enabled) }
        Box {
            BarButton(Icons.Rounded.Bedtime, "定时关闭", sleep != SleepMode.Off) { sleepMenu = true }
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
        BarButton(Icons.Rounded.MoreHoriz, "更多", false, onMore)
    }
}

@Composable
private fun BarButton(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick,
        Modifier.size(48.dp).clip(CircleShape).background(if (active) Color.White.copy(alpha = 0.9f) else Color.Transparent),
    ) {
        Icon(icon, label, tint = if (active) Color(0xFF2B2250) else Color.White)
    }
}
