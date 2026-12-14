package com.nlhaiuy.asplayer.ui

import androidx.compose.ui.unit.sp

import androidx.compose.ui.text.font.FontWeight

import androidx.compose.ui.draw.blur

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.nlhaiuy.asplayer.LibraryViewModel
import com.nlhaiuy.asplayer.PlaybackViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.core.PartitionNames
import com.nlhaiuy.asplayer.SubtitleState
import com.nlhaiuy.asplayer.core.Subtitles
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

private const val RESUME_FOLLOW_MS = 5_000L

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
    // 列表底部留白 12（Sona Lyrics 容器 padding bottom 12）
    Box(Modifier.fillMaxSize().padding(bottom = 12.dp)) { Lines(playback, library) }
}

/**
 * Sona Lyrics 规格：26sp Bold（lyricsLineTextStyle，默认字号 26；asplayer 字号设置 18/22/26 同值映射）、
 * 行距 16、当前行锚点 35% 高度、滚动用官方默认动画（Sona 的 700ms CubicBezier 无对应参数）、
 * 非当前行模糊+渐淡（lyricsLineBlur 默认开，距离越远越糊越淡）、点行跳转、手动滑动后 5 秒自动恢复跟随（Sona 无「回到当前句」按钮）。
 * 文本左缘对齐播放器 keyline 24（LyricsTextInset 16 + 外层 8）。
 */
@Composable
private fun Lines(playback: PlaybackViewModel, library: LibraryViewModel) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val cues = playbackState.cues
    val current = Subtitles.indexAt(cues, playbackState.playerState.positionMs + playbackState.lyricOffset)
    // 打开时落在当前句（Sona initialFirstVisibleItemIndex），不从头滚过去
    val initialIndex = remember(cues) { current.coerceAtLeast(0) }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
    val dragged by list.interactionSource.collectIsDraggedAsState()
    var browsing by remember(cues) { mutableStateOf(false) }

    LaunchedEffect(dragged) {
        if (dragged) {
            browsing = true
        } else if (browsing) {
            snapshotFlow { list.isScrollInProgress }.first { !it }
            delay(RESUME_FOLLOW_MS)
            browsing = false
        }
    }

    val textSize = libraryState.settings.lyricSize
    BoxWithConstraints(Modifier.fillMaxSize()) {
        LaunchedEffect(current, browsing, cues) {
            if (!browsing && current >= 0) {
                // LazyListState.animateScrollToItem 无 scrollSpec 参数，用官方默认滚动动画
                // （Sona 源码的 700ms CubicBezier 无法直接套用）。
                list.animateScrollToItem(current)
            }
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 24.dp),
            state = list,
            contentPadding = PaddingValues(top = maxHeight * 0.35f, bottom = maxHeight * 0.55f),
        ) {
            itemsIndexed(cues) { index, cue ->
                val distance = kotlin.math.abs(index - current)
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
