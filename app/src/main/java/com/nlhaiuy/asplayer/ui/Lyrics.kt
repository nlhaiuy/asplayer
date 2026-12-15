package com.nlhaiuy.asplayer.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.mocharealm.accompanist.lyrics.core.model.ISyncedLine
import com.mocharealm.accompanist.lyrics.core.model.SyncedLyrics
import com.mocharealm.accompanist.lyrics.core.model.karaoke.KaraokeAlignment
import com.mocharealm.accompanist.lyrics.core.model.karaoke.KaraokeLine
import com.mocharealm.accompanist.lyrics.core.model.karaoke.KaraokeSyllable
import com.mocharealm.accompanist.lyrics.core.model.karaoke.copy
import com.mocharealm.accompanist.lyrics.core.model.synced.SyncedLine
import com.mocharealm.accompanist.lyrics.ui.composable.list.rememberLyricsLazyListState
import com.mocharealm.accompanist.lyrics.ui.composable.lyrics.KaraokeBreathingDotsDefaults
import com.mocharealm.accompanist.lyrics.ui.composable.lyrics.KaraokeLyricsView
import com.mocharealm.accompanist.lyrics.ui.composable.lyrics.LyricsAnchor
import com.nlhaiuy.asplayer.LibraryViewModel
import com.nlhaiuy.asplayer.PlaybackViewModel
import com.nlhaiuy.asplayer.SubtitleState
import com.nlhaiuy.asplayer.core.Cue
import com.nlhaiuy.asplayer.core.LyricsPlaybackClock
import com.nlhaiuy.asplayer.core.PartitionNames
import com.nlhaiuy.asplayer.core.Playhead
import kotlinx.coroutines.isActive

/** 停顿超过此值显示呼吸点（Sona LYRICS_PAUSE_MIN_MS，歌词库同值）。 */
internal const val LYRICS_PAUSE_MIN_MS = 5_000L

/**
 * 字幕 cues 转歌词库模型：首行正文、其余行作翻译（与正文相同或为空则不带）。
 * 带逐字时间的行产出 KaraokeLine 逐字填充；无逐字时间的行整行点亮
 * （Sona 同此：word-synced 才逐字，否则 SyncedLine，不均分冒充逐字）。
 * 句间停顿不超过 5 秒时把上一句的结束延到下一句开始（Sona heldUntilNext）：
 * 歌词库按行结束切行，不延会提前点亮下一句；逐字时间不变，唱完保持点亮。
 * 超过 5 秒保持原结束，中间显示呼吸点。
 */
internal fun cuesToSyncedLyrics(cues: List<Cue>): SyncedLyrics {
    val lines = cues.mapNotNull { cue ->
        val parts = cue.text.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        val content = parts.firstOrNull() ?: return@mapNotNull null
        val translation = parts.drop(1).joinToString(" ").takeIf {
            it.isNotEmpty() && !it.equals(content, ignoreCase = true)
        }
        val start = cue.startMs.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        val end = cue.endMs.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt().coerceAtLeast(start + 1)
        val syllables = cue.syllables
            .filter { it.text.isNotEmpty() }
            .map { syllable ->
                val syllableStart = syllable.startMs.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
                KaraokeSyllable(
                    content = syllable.text,
                    start = syllableStart,
                    end = syllable.endMs.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
                        .coerceAtLeast(syllableStart + 1),
                )
            }
        if (syllables.size >= 2) {
            KaraokeLine.MainKaraokeLine(
                syllables = syllables,
                translation = translation,
                alignment = if (isRtlText(content)) KaraokeAlignment.End else KaraokeAlignment.Start,
                start = start,
                end = end.coerceAtLeast(syllables.maxOf { it.end }),
            )
        } else {
            SyncedLine(content = content, translation = translation, start = start, end = end)
        }
    }
    return SyncedLyrics(
        lines.mapIndexed { index, line ->
            val nextStart = lines.getOrNull(index + 1)?.start ?: return@mapIndexed line
            if (line.end < nextStart && nextStart - line.end <= LYRICS_PAUSE_MIN_MS) {
                when (line) {
                    is KaraokeLine -> line.copy(end = nextStart)
                    is SyncedLine -> line.copy(end = nextStart)
                    else -> line
                }
            } else {
                line
            }
        },
    )
}

/** 一行歌词的正文（逐字行拼回音节）。 */
internal fun ISyncedLine.lineText(): String = when (this) {
    is SyncedLine -> content
    is KaraokeLine -> syllables.joinToString("") { it.content }
    else -> ""
}

/**
 * 歌词位置逐帧读数（Sona rememberLyricsPlaybackPosition 同机制）：
 * 界面 STARTED 期间每帧经 [LyricsPlaybackClock] 推进，拖进度时跟随手指。
 * 预览行与歌词页各一份，与 Sona 相同。
 */
@Composable
internal fun rememberLyricsPlaybackPosition(
    playhead: () -> Playhead,
    scrubProvider: () -> Long?,
): State<Long> {
    val lifecycleOwner = LocalLifecycleOwner.current
    val clock = remember { LyricsPlaybackClock() }
    val position = remember { mutableLongStateOf(clock.reset(playhead(), scrubProvider())) }
    val latestPlayhead = rememberUpdatedState(playhead)
    val latestScrubProvider = rememberUpdatedState(scrubProvider)
    LaunchedEffect(lifecycleOwner, clock) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            position.longValue = clock.reset(latestPlayhead.value(), latestScrubProvider.value())
            while (isActive) {
                withFrameNanos { frameTimeNanos ->
                    position.longValue =
                        clock.update(latestPlayhead.value(), frameTimeNanos, latestScrubProvider.value())
                }
            }
        }
    }
    return position
}

@Composable
internal fun LyricsView(playback: PlaybackViewModel, library: LibraryViewModel, scrubProvider: () -> Long? = { null }, onClose: () -> Unit) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val pickSubtitle = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) playback.loadManualSubtitle(it)
    }
    val view = LocalView.current
    val keepOn = libraryState.settings.keepScreenOn
    DisposableEffect(keepOn) {
        view.keepScreenOn = keepOn
        onDispose { view.keepScreenOn = false }
    }

    var choosing by remember { mutableStateOf(false) }
    if (choosing) SubtitleSheet(playback, { pickSubtitle.launch(arrayOf("*/*")) }) { choosing = false }

    val cues = playbackState.cues
    if (playbackState.subtitleState == SubtitleState.LOADING) {
        // Sona 歌词页读取中：六行微光占位（TextPlaceholder ×6），文本左缘对齐 keyline
        Column(
            Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            repeat(6) { ShimmerPlaceholder(it) }
        }
        return
    }
    if (cues.isEmpty()) {
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("暂无歌词", color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton({ choosing = true }, ButtonDefaults.shapes()) { Text("选择字幕文件") }
        }
        return
    }

    // 歌词偏移与更换字幕在播放器 … 更多菜单里（Sona 歌词页版面无此行）
    // 外框横向内缩 8（keyline 24 − 歌词库文本内缩 16）、底部留白 12（Sona Lyrics 容器）
    Box(Modifier.fillMaxSize().padding(horizontal = 8.dp).padding(bottom = 12.dp)) {
        Lines(playback, library, scrubProvider)
    }
}

/**
 * 歌词本体用 accompanist-lyrics 的 KaraokeLyricsView（Sona 同款组件，最新版），
 * 参数按 Sona 调用处：锚点 35%、keepAliveZone 72、行距 16、滚动 700ms
 * CubicBezier(0.2,0,0,1)、模糊开、翻译 0.55 倍字号、伴唱 0.6 倍（字幕无伴唱行，仅备参数）、
 * 注音关（字幕无注音）、错峰滚动关（Sona 默认关，传 null）。
 * 手动滑动后恢复跟随的延迟不传参，用库默认值（2.0.1 默认 2500ms）。
 * 点行跳转（减歌词偏移）；长按无现有行为，回调留空。
 */
@Composable
private fun Lines(playback: PlaybackViewModel, library: LibraryViewModel, scrubProvider: () -> Long?) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val cues = playbackState.cues
    val synced = remember(cues) { cuesToSyncedLyrics(cues) }
    val state = playbackState.playerState
    // 歌词位置时钟逐帧推进（Sona LyricsPlaybackClock）：逐字填充不随读数跳步
    val positionMs by rememberLyricsPlaybackPosition(playback::playhead, scrubProvider)
    val offset = playbackState.lyricOffset
    // 打开时落在当前句（Sona initialFirstVisibleItemIndex），不从头滚过去；换曲重建列表状态
    val initialIndex = remember(cues) {
        synced.lines.indexOfLast { it.start <= state.positionMs + offset }.coerceAtLeast(0)
    }
    val textSize = libraryState.settings.lyricSize.toFloat()
    val textColor = MaterialTheme.colorScheme.onBackground
    val normalStyle = MaterialTheme.typography.headlineMedium.copy(
        fontFamily = PlayerFontFamily,
        fontSize = textSize.sp,
        lineHeight = TextUnit.Unspecified,
        letterSpacing = 0.sp,
        fontWeight = FontWeight.Bold,
        textMotion = TextMotion.Animated,
    )
    key(state.track?.uri) {
        val listState = rememberLyricsLazyListState(initialFirstVisibleItemIndex = initialIndex)
        KaraokeLyricsView(
            listState = listState,
            lyrics = synced,
            currentPosition = { (positionMs + offset).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt() },
            onLineClicked = { line -> playback.seekTo(line.start - offset) },
            onLinePressed = {},
            modifier = Modifier.fillMaxSize(),
            normalLineTextStyle = normalStyle,
            translationTextStyle = normalStyle.copy(fontSize = (textSize * 0.55f).sp),
            accompanimentLineTextStyle = normalStyle.copy(fontSize = (textSize * 0.6f).sp),
            textColor = textColor,
            breathingDotsDefaults = remember(textColor) {
                KaraokeBreathingDotsDefaults(breathingDotsColor = textColor)
            },
            phoneticTextStyle = normalStyle.copy(
                fontSize = (textSize * 0.55f).sp,
                fontWeight = FontWeight.SemiBold,
                textMotion = TextMotion.Static,
            ),
            blendMode = if (textColor.luminance() > 0.5f) BlendMode.Plus else BlendMode.SrcOver,
            useBlurEffect = true,
            showTranslation = synced.lines.any {
                ((it as? SyncedLine)?.translation ?: (it as? KaraokeLine)?.translation) != null
            },
            showPhonetic = false,
            anchor = LyricsAnchor.Fraction(0.35f),
            keepAliveZone = 72.dp,
            itemSpacing = 16.dp,
            scrollAnimationSpec = tween(700, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)),
            scrollChain = null,
        )
    }
}

/** 选择字幕：本机文件，或当前作品在 ASMRONE 上的字幕。 */
@Composable
internal fun SubtitleSheet(playback: PlaybackViewModel, onLocal: () -> Unit, onDismiss: () -> Unit) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { playback.loadOnlineSubtitles() }
    Sheet("选择字幕", onDismiss) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onDismiss(); onLocal() }
                .heightIn(min = 56.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.FolderOpen, null, tint = MaterialTheme.colorScheme.primary)
            Text("从本机文件选择", Modifier.padding(start = 16.dp), style = MaterialTheme.typography.bodyLarge)
        }
        Text(
            "${PartitionNames.ASMR} 上的字幕",
            Modifier.padding(start = 8.dp, top = 16.dp, bottom = 4.dp),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        val list = playbackState.onlineSubtitles
        when {
            list == null -> Unit
            list.isEmpty() -> Text(
                "没有找到这部作品的在线字幕",
                Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> list.forEach { (name, url) ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .clickable { playback.useOnlineSubtitle(name, url); onDismiss() }
                        .heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Subtitles, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(name, Modifier.padding(start = 16.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
