package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.nlhaiuy.asplayer.core.Subtitles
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.PlayerViewModel
import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.core.Track
import com.nlhaiuy.asplayer.playback.PlaybackBus
import com.nlhaiuy.asplayer.playback.SleepMode
import kotlin.math.roundToInt

internal enum class Panel { NONE, OPTIONS, SOUND, SLEEP, QUEUE, INFO }

@Composable
fun NowPlaying(model: PlayerViewModel, onClose: () -> Unit, onOpenWork: (String) -> Unit) {
    val state = model.state
    val track = state.track ?: return
    val work = model.workOf(track.uri)
    val dsp by PlaybackBus.dsp.collectAsStateWithLifecycle()
    var lyrics by rememberSaveable { mutableStateOf(false) }
    var panel by rememberSaveable { mutableStateOf(Panel.NONE) }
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
    ) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                Modifier.fillMaxWidth().height(72.dp).offset(x = (-12).dp).then(dismiss),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "收起") }
                Column(
                    Modifier.weight(1f).padding(horizontal = 8.dp)
                        .clickable(enabled = work != null) { work?.let { onOpenWork(it.key) } },
                ) {
                    Text(
                        work?.title.orEmpty(),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${state.queueIndex + 1} / ${model.queue.size.coerceAtLeast(1)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton({ panel = Panel.SOUND }, Modifier.offset(x = 24.dp)) {
                    Icon(Icons.Rounded.Equalizer, "声场与音量", tint = activeTint(!dsp.bypass))
                }
            }

            if (lyrics) {
                Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { LyricsView(model) }
            } else {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().then(dismiss), Alignment.Center) {
                    val scale by animateFloatAsState(
                        if (state.playing) 1f else 0.92f,
                        MaterialTheme.motionScheme.defaultSpatialSpec(),
                        label = "cover",
                    )
                    Cover(
                        model.coverOf(track.uri),
                        Modifier.size(min(maxWidth, maxHeight)).scale(scale)
                            .clickable(onClickLabel = "显示歌词") { lyrics = true },
                        corner = 28.dp,
                    )
                }
            }

            TitleRow(model, track) { panel = Panel.OPTIONS }
            if (!lyrics) CurrentLine(model) { lyrics = true }
            Progress(model, track) { panel = Panel.INFO }
            Transport(model)
            BottomActions(lyrics, { lyrics = !lyrics }) { panel = it }
        }
    }

    val close = { panel = Panel.NONE }
    when (panel) {
        Panel.NONE -> Unit
        Panel.OPTIONS -> OptionsSheet(
            model,
            onInfo = { panel = Panel.INFO },
            onOpenWork = work?.let { item -> { close(); onOpenWork(item.key) } },
            onDismiss = close,
        )
        Panel.SOUND -> SoundSheet(model, close)
        Panel.SLEEP -> SleepSheet(model, close)
        Panel.QUEUE -> QueueSheet(model, close)
        Panel.INFO -> AudioInfoSheet(model, close)
    }
}

@Composable
private fun activeTint(active: Boolean) =
    if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface

@Composable
private fun TitleRow(model: PlayerViewModel, track: Track, onMore: () -> Unit) {
    val favorite = track.uri in model.favorites
    val work = model.workOf(track.uri)
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                track.title,
                style = MaterialTheme.typography.headlineSmallEmphasized,
                maxLines = 1,
                modifier = Modifier.basicMarquee(),
            )
            Text(
                work?.voices?.joinToString("、")?.takeIf { it.isNotEmpty() } ?: work?.circle.orEmpty(),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton({ model.toggleFavorite(track.uri) }) {
            Icon(
                if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                if (favorite) "取消收藏" else "收藏",
                tint = activeTint(favorite),
            )
        }
        IconButton(onMore, Modifier.offset(x = 12.dp)) { Icon(Icons.Rounded.MoreVert, "更多") }
    }
}

/** 封面模式下显示当前一句歌词。 */
@Composable
private fun CurrentLine(model: PlayerViewModel, onClick: () -> Unit) {
    val cues = model.cues
    if (cues.isEmpty()) return
    val index = Subtitles.indexAt(cues, model.state.positionMs + model.lyricOffset)
    Text(
        cues.getOrNull(index)?.text?.replace('\n', ' ').orEmpty(),
        Modifier.fillMaxWidth().padding(top = 16.dp).clickable(onClickLabel = "显示歌词", onClick = onClick),
        style = MaterialTheme.typography.titleMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun Progress(model: PlayerViewModel, track: Track, onInfo: () -> Unit) {
    val state = model.state
    var dragging by remember { mutableStateOf<Float?>(null) }
    val duration = state.durationMs.coerceAtLeast(1)
    val fraction = dragging ?: (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)
    val shown = (fraction * state.durationMs).toLong()
    ValueSlider(
        fraction,
        "播放进度",
        Modifier.padding(top = 8.dp),
        onChange = { dragging = it },
        onFinished = {
            dragging?.let { if (model.state.durationMs > 0) model.seekTo((it * model.state.durationMs).toLong()) }
            dragging = null
        },
    )
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(TextRules.time(shown), style = MaterialTheme.typography.labelMedium)
        // 中间一行格式摘要，点开看完整音频信息
        Text(
            formatBadge(model, track),
            Modifier.weight(1f).padding(horizontal = 8.dp).clickable(onClickLabel = "音频信息", onClick = onInfo),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text("-" + TextRules.time(state.durationMs - shown), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun Transport(model: PlayerViewModel) {
    val playing = model.state.playing
    val seconds = model.settings.skipSeconds
    Row(
        Modifier.fillMaxWidth().padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SeekButton(seconds, forward = false) { model.skip(-seconds) }
        IconButton(model::previous, Modifier.size(56.dp)) {
            Icon(Icons.Rounded.SkipPrevious, "上一曲", Modifier.size(34.dp))
        }
        FilledTonalIconButton(model::toggle, IconButtonDefaults.shapes(), Modifier.size(88.dp)) {
            Icon(
                if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (playing) "暂停" else "播放",
                Modifier.size(42.dp),
            )
        }
        IconButton(model::next, Modifier.size(56.dp)) {
            Icon(Icons.Rounded.SkipNext, "下一曲", Modifier.size(34.dp))
        }
        SeekButton(seconds, forward = true) { model.skip(seconds) }
    }
}

/** 环形箭头里写秒数；快进是后退图标的镜像。 */
@Composable
private fun SeekButton(seconds: Int, forward: Boolean, onClick: () -> Unit) {
    val label = "${if (forward) "前进" else "后退"} $seconds 秒"
    IconButton(onClick, Modifier.size(48.dp).semantics { contentDescription = label }) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Replay, null, Modifier.size(34.dp).scale(if (forward) -1f else 1f, 1f))
            Text("$seconds", Modifier.padding(top = 3.dp), style = MaterialTheme.typography.labelSmall, fontSize = 9.sp)
        }
    }
}

@Composable
private fun BottomActions(lyrics: Boolean, onLyrics: () -> Unit, onPanel: (Panel) -> Unit) {
    val sleep by PlaybackBus.sleep.collectAsStateWithLifecycle()
    Row(
        Modifier.fillMaxWidth().padding(bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton({ onPanel(Panel.QUEUE) }, Modifier.offset(x = (-12).dp)) {
            Icon(Icons.AutoMirrored.Rounded.QueueMusic, "播放队列")
        }
        Spacer(Modifier.weight(1f))
        IconButton({ onPanel(Panel.SLEEP) }) {
            Icon(Icons.Rounded.Bedtime, "定时关闭", tint = activeTint(sleep != SleepMode.Off))
        }
        IconButton(onLyrics, Modifier.offset(x = 12.dp)) {
            Icon(Icons.Rounded.Lyrics, "歌词", tint = activeTint(lyrics))
        }
    }
}
