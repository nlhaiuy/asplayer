package com.nlhaiuy.asplayer.ui

import android.os.SystemClock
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mocharealm.accompanist.lyrics.core.model.SyncedLyrics
import com.mocharealm.accompanist.lyrics.core.model.synced.SyncedLine
import com.mocharealm.accompanist.lyrics.ui.composable.list.rememberLyricsLazyListState
import com.mocharealm.accompanist.lyrics.ui.composable.lyrics.KaraokeBreathingDotsDefaults
import com.mocharealm.accompanist.lyrics.ui.composable.lyrics.KaraokeLyricsView
import com.mocharealm.accompanist.lyrics.ui.composable.lyrics.LyricsAnchor
import com.nlhaiuy.asplayer.LibraryViewModel
import com.nlhaiuy.asplayer.PlaybackViewModel
import com.nlhaiuy.asplayer.SubtitleState
import com.nlhaiuy.asplayer.core.Cue
import com.nlhaiuy.asplayer.core.PartitionNames

/** 停顿超过此值显示呼吸点（Sona LYRICS_PAUSE_MIN_MS，歌词库同值）。 */
internal const val LYRICS_PAUSE_MIN_MS = 5_000L

/**
 * 字幕 cues 转歌词库模型：首行正文、其余行作翻译（与正文相同或为空则不带）；
 * 无逐字时间，整行点亮（Sona 整行计时同此）。
 * 句间停顿不超过 5 秒时把上一句的结束延到下一句开始（Sona heldUntilNext）：
 * 歌词库按行结束切行，不延会提前点亮下一句；超过 5 秒保持原结束，中间显示呼吸点。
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
        SyncedLine(content = content, translation = translation, start = start, end = end)
    }
    return SyncedLyrics(
        lines.mapIndexed { index, line ->
            val nextStart = lines.getOrNull(index + 1)?.start ?: return@mapIndexed line
            if (line.end < nextStart && nextStart - line.end <= LYRICS_PAUSE_MIN_MS) {
                line.copy(end = nextStart)
            } else {
                line
            }
        },
    )
}

@Composable
internal fun LyricsView(playback: PlaybackViewModel, library: LibraryViewModel, onClose: () -> Unit) {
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
        Lines(playback, library)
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
private fun Lines(playback: PlaybackViewModel, library: LibraryViewModel) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val cues = playbackState.cues
    val synced = remember(cues) { cuesToSyncedLyrics(cues) }
    val state = playbackState.playerState
    // 逐帧插值位置，歌词库的点亮/呼吸点不随 200ms 状态刷新跳步
    var positionMs by remember { mutableLongStateOf(state.positionMs) }
    LaunchedEffect(state.positionMs, state.playing) {
        positionMs = state.positionMs
        if (!state.playing) return@LaunchedEffect
        val base = state.positionMs
        val started = SystemClock.elapsedRealtime()
        while (true) {
            withFrameMillis { positionMs = base + (SystemClock.elapsedRealtime() - started) }
        }
    }
    val offset = playbackState.lyricOffset
    // 打开时落在当前句（Sona initialFirstVisibleItemIndex），不从头滚过去；换曲重建列表状态
    val initialIndex = remember(cues) {
        synced.lines.indexOfLast { it.start <= state.positionMs + offset }.coerceAtLeast(0)
    }
    val textSize = libraryState.settings.lyricSize.toFloat()
    val textColor = MaterialTheme.colorScheme.onBackground
    val normalStyle = MaterialTheme.typography.headlineMedium.copy(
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
            showTranslation = synced.lines.any { (it as? SyncedLine)?.translation != null },
            showPhonetic = false,
            anchor = LyricsAnchor.Fraction(0.35f),
            keepAliveZone = 72.dp,
            itemSpacing = 16.dp,
            scrollAnimationSpec = tween(700, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)),
            scrollChain = null,
        )
    }
}

                val active = index == current
                val alpha by animateFloatAsState(
                    when {
                        active || browsing -> 1f
                        distance == 1 -> 0.55f
                        distance == 2 -> 0.38f
                        else -> 0.25f
                    },
                    label = "lyricAlpha",
                )
                val blurRadius by animateFloatAsState(
                    if (active || browsing) 0f else (distance * 2.5f).coerceAtMost(10f),
                    label = "lyricBlur",
                )
                val parts = cue.text.split("\n")
                Column(
                    Modifier.fillMaxWidth()
                        .clickable {
                            browsing = false
                            playback.seekTo(cue.startMs - playbackState.lyricOffset)
                        }
                        .padding(vertical = 8.dp)
                        .then(if (blurRadius > 0.1f) Modifier.blur(blurRadius.dp) else Modifier),
                ) {
                    Text(
                        parts.first(),
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = alpha),
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontSize = textSize.sp,
                            lineHeight = androidx.compose.ui.unit.TextUnit.Unspecified,
                            letterSpacing = 0.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                    // 翻译行 0.55 倍字号（Sona translationTextStyle）
                    parts.drop(1).forEach { line ->
                        Text(
                            line,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = alpha * 0.8f),
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontSize = (textSize * 0.55f).sp,
                                lineHeight = androidx.compose.ui.unit.TextUnit.Unspecified,
                                letterSpacing = 0.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                    }
                }
            }
        }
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
