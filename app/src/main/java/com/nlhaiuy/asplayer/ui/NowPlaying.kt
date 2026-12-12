package com.nlhaiuy.asplayer.ui

import com.nlhaiuy.asplayer.core.SKIP_BACK
import com.nlhaiuy.asplayer.core.SKIP_FORWARD
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.ButtonGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.ui.text.style.TextAlign
import com.nlhaiuy.asplayer.core.Subtitles
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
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
import com.nlhaiuy.asplayer.LibraryViewModel
import com.nlhaiuy.asplayer.PlaybackViewModel
import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.core.Track
import com.nlhaiuy.asplayer.playback.PlaybackBus
import com.nlhaiuy.asplayer.playback.SleepMode
import kotlin.math.roundToInt

internal enum class Panel { NONE, OPTIONS, SOUND, SLEEP, QUEUE, INFO }

@Composable
fun NowPlaying(playback: PlaybackViewModel, library: LibraryViewModel, onClose: () -> Unit, onOpenWork: (String) -> Unit, onOpenOnline: () -> Unit) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val state = playbackState.playerState
    val track = state.track ?: return
    val work = library.workOf(track.uri)
    val isOnline = track.uri.startsWith("http")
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
                Modifier.fillMaxWidth().height(64.dp).then(dismiss),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClose, IconButtonDefaults.shapes()) { Icon(Icons.Rounded.KeyboardArrowDown, "收起") }
                Column(
                    Modifier.weight(1f).padding(horizontal = 8.dp)
                        .clickable(enabled = work != null || isOnline) {
                            if (isOnline) onOpenOnline() else work?.let { onOpenWork(it.key) }
                        },
                ) {
                    Text(
                        (work?.title ?: track.album).orEmpty(),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${state.queueIndex + 1} / ${playbackState.queue.size.coerceAtLeast(1)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // 顶部只留队列；查看作品收进标题旁更多菜单（作品名本身也可点）
                IconButton({ panel = Panel.QUEUE }, IconButtonDefaults.shapes()) {
                    Icon(Icons.AutoMirrored.Rounded.QueueMusic, "播放队列")
                }
            }

            if (lyrics) {
                BackHandler { lyrics = false }
                Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { LyricsView(playback, library) { lyrics = false } }
            } else {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().then(dismiss), Alignment.Center) {
                    if (playbackState.hasVideo) {
                        VideoFrame(playbackState.player, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                    } else {
                        Cover(
                            library.coverOf(track.uri),
                            Modifier.size(min(maxWidth, maxHeight))
                                .clickable(onClickLabel = "显示歌词") { lyrics = true },
                            corner = 20.dp,
                        )
                    }
                }
            }

            TitleRow(library, track) { panel = Panel.OPTIONS }
            if (!lyrics) CurrentLine(playback) { lyrics = true }
            Progress(playback, track) { panel = Panel.INFO }
            Transport(playback)
            Toolbar(playback) { panel = it }
        }
    }

    val close = { panel = Panel.NONE }
    when (panel) {
        Panel.NONE -> Unit
        Panel.OPTIONS -> OptionsSheet(playback,
            onOpenWork = if (isOnline) { { close(); onOpenOnline() } } else work?.let { item -> { close(); onOpenWork(item.key) } },
            onDismiss = close,
        )
        Panel.SOUND -> SoundSheet(playback, close)
        Panel.SLEEP -> SleepSheet(playback, close)
        Panel.QUEUE -> QueueSheet(playback, close)
        Panel.INFO -> AudioInfoSheet(playback, library, close)
    }
}

@Composable
private fun activeTint(active: Boolean) =
    if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface

@Composable
private fun TitleRow(library: LibraryViewModel, track: Track, onMore: () -> Unit) {
    val work = library.workOf(track.uri)
    Row(Modifier.fillMaxWidth().padding(top = 24.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                track.title,
                style = MaterialTheme.typography.headlineSmall,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.copyable(track.title),
            )
            Text(
                work?.voices?.joinToString("、")?.takeIf { it.isNotEmpty() } ?: work?.circle ?: track.artist.orEmpty(),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.copyable(work?.voices?.joinToString("、")?.takeIf { it.isNotEmpty() } ?: work?.circle ?: track.artist),
            )
        }
        IconButton(onMore, IconButtonDefaults.shapes()) { Icon(Icons.Rounded.MoreVert, "更多") }
    }
}

/** 封面模式下显示当前一句歌词；没有歌词时同样占位，版面不跳动。 */
@Composable
private fun CurrentLine(playback: PlaybackViewModel, onClick: () -> Unit) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val cues = playbackState.cues
    val index = Subtitles.indexAt(cues, playbackState.playerState.positionMs + playbackState.lyricOffset)
    val text = cues.getOrNull(index)?.text?.replace('\n', ' ').orEmpty()
    // 高度固定为一行，随系统字体缩放
    val height = with(LocalDensity.current) { MaterialTheme.typography.titleMedium.lineHeight.toDp() }
    Box(
        Modifier.padding(top = 10.dp).fillMaxWidth().height(height)
            .clickable(onClickLabel = "显示歌词", onClick = onClick),
        Alignment.CenterStart,
    ) {
        if (text.isBlank()) {
            Icon(
                Icons.Rounded.MusicNote,
                if (cues.isEmpty()) "暂无歌词" else null,
                Modifier.size(height),
                tint = MaterialTheme.colorScheme.outline,
            )
        } else {
            Text(text, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Progress(playback: PlaybackViewModel, track: Track, onInfo: () -> Unit) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val state = playbackState.playerState
    var dragging by remember { mutableStateOf<Float?>(null) }
    val duration = state.durationMs.coerceAtLeast(1)
    val fraction = dragging ?: (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)
    val shown = (fraction * state.durationMs).toLong()
    // 拖动时间指示：滑杆上方气泡跟随位置显示目标时间；高度常驻预留，拖动时版面不跳
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp).height(28.dp)) {
        if (dragging != null) {
            Surface(
                modifier = Modifier.offset(x = (maxWidth - 64.dp) * fraction).size(width = 64.dp, height = 28.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Box(Modifier.fillMaxSize(), Alignment.Center) {
                    Text(TextRules.time(shown), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
    ValueSlider(
        fraction,
        "播放进度",
        Modifier,
        wavy = state.playing && dragging == null,
        onChange = { dragging = it },
        onFinished = {
            dragging?.let { if (playbackState.playerState.durationMs > 0) playback.seekTo((it * playbackState.playerState.durationMs).toLong()) }
            dragging = null
        },
    )
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(TextRules.time(shown), style = MaterialTheme.typography.labelMedium)
        // 中间一行格式摘要，点开看完整音频信息
        Text(
            formatBadge(playback, track),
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
private fun Transport(playback: PlaybackViewModel) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val playing = playbackState.playerState.playing
    // 按钮组：按下一个按钮时，它会变宽，相邻的按钮跟着让位
    val sources = remember { List(5) { MutableInteractionSource() } }
    ButtonGroup(
        overflowIndicator = {},
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        item { SeekButton(SKIP_BACK, forward = false, sources[0], Modifier.animateWidth(sources[0])) { playback.skip(-SKIP_BACK) } }
        item {
            IconButton(
                playback::previous,
                IconButtonDefaults.shapes(),
                Modifier.animateWidth(sources[1]).size(56.dp),
                interactionSource = sources[1],
            ) {
                Icon(Icons.Rounded.SkipPrevious, "上一曲", Modifier.size(32.dp))
            }
        }
        item { PlayButton(playing, sources[2], Modifier.animateWidth(sources[2]), playback::toggle) }
        item {
            IconButton(
                playback::next,
                IconButtonDefaults.shapes(),
                Modifier.animateWidth(sources[3]).size(56.dp),
                interactionSource = sources[3],
            ) {
                Icon(Icons.Rounded.SkipNext, "下一曲", Modifier.size(32.dp))
            }
        }
        item { SeekButton(SKIP_FORWARD, forward = true, sources[4], Modifier.animateWidth(sources[4])) { playback.skip(SKIP_FORWARD) } }
    }
}

/** 暂停时为淡色圆形，播放时为实色圆形；按下时短暂收成圆角。 */
@Composable
private fun PlayButton(playing: Boolean, source: MutableInteractionSource, modifier: Modifier, onToggle: () -> Unit) {
    val motion = MaterialTheme.motionScheme
    FilledIconToggleButton(
        checked = playing,
        onCheckedChange = { onToggle() },
        shapes = IconButtonDefaults.toggleableShapes(
            shape = CircleShape,
            pressedShape = RoundedCornerShape(14.dp),
            checkedShape = CircleShape,
        ),
        modifier = modifier.size(66.dp),
        interactionSource = source,
        colors = IconButtonDefaults.filledIconToggleButtonColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            checkedContainerColor = MaterialTheme.colorScheme.primary,
            checkedContentColor = MaterialTheme.colorScheme.onPrimary,
        ),
    ) {
        AnimatedContent(
            playing,
            transitionSpec = {
                (scaleIn(motion.fastSpatialSpec(), initialScale = 0.6f) + fadeIn(motion.fastEffectsSpec()))
                    .togetherWith(scaleOut(motion.fastSpatialSpec(), targetScale = 0.6f) + fadeOut(motion.fastEffectsSpec()))
            },
            label = "playPause",
        ) {
            Icon(
                if (it) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (it) "暂停" else "播放",
                Modifier.size(32.dp),
            )
        }
    }
}

/** 环形箭头里写秒数；快进是后退图标的镜像。 */
@Composable
private fun SeekButton(seconds: Int, forward: Boolean, source: MutableInteractionSource, modifier: Modifier, onClick: () -> Unit) {
    val label = "${if (forward) "前进" else "后退"} $seconds 秒"
    IconButton(
        onClick,
        IconButtonDefaults.shapes(),
        modifier.size(48.dp).semantics { contentDescription = label },
        interactionSource = source,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Replay, null, Modifier.size(34.dp).scale(if (forward) -1f else 1f, 1f))
            Text("$seconds", Modifier.padding(top = 3.dp), style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** 悬浮胶囊工具栏：开启中的功能高亮。 */
@Composable
private fun Toolbar(playback: PlaybackViewModel, onPanel: (Panel) -> Unit) {
    val floating by PlaybackBus.floating.collectAsStateWithLifecycle()
    val setFloating = rememberFloatingToggle(playback)
    val sleep by PlaybackBus.sleep.collectAsStateWithLifecycle()
    val dsp by PlaybackBus.dsp.collectAsStateWithLifecycle()
    val loop by PlaybackBus.abLoop.collectAsStateWithLifecycle()
    val sources = remember { List(4) { MutableInteractionSource() } }
    HorizontalFloatingToolbar(expanded = true, modifier = Modifier.padding(bottom = 16.dp).height(64.dp)) {
      // 五个按钮是一组：按下一个，相邻的让位
      ButtonGroup(overflowIndicator = {}) {
        item { ToolbarToggle(floating.enabled, Icons.Rounded.PictureInPictureAlt, "悬浮歌词", sources[0], Modifier.animateWidth(sources[0])) { setFloating(it) } }
        item { ToolbarToggle(!dsp.bypass, Icons.Rounded.GraphicEq, "声场与音量", sources[1], Modifier.animateWidth(sources[1])) { onPanel(Panel.SOUND) } }
        item { ToolbarToggle(sleep != SleepMode.Off, Icons.Rounded.Bedtime, "定时关闭", sources[2], Modifier.animateWidth(sources[2])) { onPanel(Panel.SLEEP) } }
        // 依次点按：设起点、设终点、清除
        val label = when {
            loop.startMs == null -> "A-B 循环：设置起点"
            loop.endMs == null -> "A-B 循环：设置终点"
            else -> "A-B 循环：清除"
        }
        item {
            ToolbarTooltip(label) {
                FilledIconToggleButton(
                    loop.startMs != null,
                    { playback.cycleAbLoop() },
                    IconButtonDefaults.toggleableShapes(),
                    Modifier.animateWidth(sources[3]).semantics { contentDescription = label },
                    interactionSource = sources[3],
                ) {
                    Text(
                        if (loop.startMs != null && loop.endMs == null) "A–" else "AB",
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
            }
        }
      }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToolbarTooltip(label: String, content: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) { content() }
}

@Composable
private fun ToolbarToggle(
    checked: Boolean,
    icon: ImageVector,
    label: String,
    source: MutableInteractionSource,
    modifier: Modifier,
    onChange: (Boolean) -> Unit,
) {
    ToolbarTooltip(label) {
        FilledIconToggleButton(checked, onChange, IconButtonDefaults.toggleableShapes(), modifier, interactionSource = source) { Icon(icon, label) }
    }
}
