package com.nlhaiuy.asplayer.ui

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ButtonGroup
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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.nlhaiuy.asplayer.LibraryViewModel
import com.nlhaiuy.asplayer.PlaybackViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
    val pick = { choosing = true }
    if (choosing) SubtitleSheet(playback, { pickSubtitle.launch(arrayOf("*/*")) }) { choosing = false }
    // 点歌词以外的空白处回到封面
    val back = Modifier.clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClickLabel = "显示封面",
        onClick = onClose,
    )

    val cues = playbackState.cues
    if (cues.isEmpty()) {
        Column(
            Modifier.fillMaxSize().then(back),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("暂无歌词", color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(pick, ButtonDefaults.shapes()) { Text("选择字幕文件") }
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).then(back)) { Lines(playback, library) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val minus = remember { MutableInteractionSource() }
            val plus = remember { MutableInteractionSource() }
            ButtonGroup(overflowIndicator = {}) {
                item {
                    IconButton({ playback.adjustLyricOffset(-500) }, IconButtonDefaults.shapes(), Modifier.animateWidth(minus), interactionSource = minus) {
                        Icon(Icons.Rounded.Remove, "歌词延后 0.5 秒")
                    }
                }
                item {
                    Text(
                        "${if (playbackState.lyricOffset >= 0) "+" else ""}${playbackState.lyricOffset / 1000f} 秒",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                item {
                    IconButton({ playback.adjustLyricOffset(500) }, IconButtonDefaults.shapes(), Modifier.animateWidth(plus), interactionSource = plus) {
                        Icon(Icons.Rounded.Add, "歌词提前 0.5 秒")
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(pick, ButtonDefaults.shapes()) { Text("更换字幕") }
        }
    }
}

@Composable
private fun Lines(playback: PlaybackViewModel, library: LibraryViewModel) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val cues = playbackState.cues
    val current = Subtitles.indexAt(cues, playbackState.playerState.positionMs + playbackState.lyricOffset)
    val list = rememberLazyListState()
    val dragged by list.interactionSource.collectIsDraggedAsState()
    // 手动滑动后进入浏览状态，停下一段时间才恢复跟随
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

    // 设置里的小 / 中 / 大三档，映射到官方 type scale 令牌
    val lyricStyle = when (libraryState.settings.lyricSize) {
        18 -> MaterialTheme.typography.titleMedium
        22 -> MaterialTheme.typography.titleLarge
        else -> MaterialTheme.typography.headlineSmall
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val half = maxHeight / 2
        LaunchedEffect(current, browsing, cues) {
            if (!browsing) list.animateScrollToItem(current.coerceAtLeast(0))
        }
        LazyColumn(
            Modifier.fillMaxSize()
                // 上下边缘渐隐
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.08f to Color.Black,
                            0.86f to Color.Black,
                            1f to Color.Transparent,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                },
            state = list,
            contentPadding = PaddingValues(top = half * 0.5f, bottom = half),
        ) {
            itemsIndexed(cues) { index, cue ->
                val active = index == current
                val alpha by animateFloatAsState(
                    if (active) 1f else if (browsing) 0.6f else 0.32f,
                    label = "lyric",
                )
                Text(
                    cue.text,
                    // 只有文字本身响应跳转，两侧空白留给返回封面
                    Modifier.clickable {
                            browsing = false
                            playback.seekTo(cue.startMs - playbackState.lyricOffset)
                        }
                        .padding(vertical = 10.dp),
                    color = (if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        .copy(alpha = alpha),
                    style = lyricStyle,
                )
            }
        }
        if (browsing) {
            FilledTonalButton(
                { browsing = false }, ButtonDefaults.shapes(),
                Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)) { Text("回到当前句") }
        }
    }
}

/** 选择字幕：本机文件，或当前作品在 asmr.one 上的字幕。 */
@Composable
private fun SubtitleSheet(playback: PlaybackViewModel, onLocal: () -> Unit, onDismiss: () -> Unit) {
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
            "asmr.one 上的字幕",
            Modifier.padding(start = 8.dp, top = 16.dp, bottom = 4.dp),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        val list = playbackState.onlineSubtitles
        when {
            list == null -> Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { LoadingIndicator(Modifier.size(40.dp)) }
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
