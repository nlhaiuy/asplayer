package com.nlhaiuy.asplayer.ui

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nlhaiuy.asplayer.PlayerViewModel
import com.nlhaiuy.asplayer.core.Subtitles
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

private const val RESUME_FOLLOW_MS = 5_000L

@Composable
internal fun LyricsView(model: PlayerViewModel, onClose: () -> Unit) {
    val pickSubtitle = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) model.loadManualSubtitle(it)
    }
    val view = LocalView.current
    val keepOn = model.settings.keepScreenOn
    DisposableEffect(keepOn) {
        view.keepScreenOn = keepOn
        onDispose { view.keepScreenOn = false }
    }

    val pick = { pickSubtitle.launch(arrayOf("*/*")) }
    // 点歌词以外的空白处回到封面
    val back = Modifier.clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClickLabel = "显示封面",
        onClick = onClose,
    )

    val cues = model.cues
    if (cues.isEmpty()) {
        Column(
            Modifier.fillMaxSize().then(back),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("暂无歌词", color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(pick) { Text("选择字幕文件") }
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).then(back)) { Lines(model) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ model.adjustLyricOffset(-500) }, IconButtonDefaults.shapes()) {
                Icon(Icons.Rounded.Remove, "歌词延后 0.5 秒")
            }
            Text(
                "${if (model.lyricOffset >= 0) "+" else ""}${model.lyricOffset / 1000f} 秒",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            IconButton({ model.adjustLyricOffset(500) }, IconButtonDefaults.shapes()) {
                Icon(Icons.Rounded.Add, "歌词提前 0.5 秒")
            }
            Spacer(Modifier.weight(1f))
            TextButton(pick) { Text("更换字幕") }
        }
    }
}

@Composable
private fun Lines(model: PlayerViewModel) {
    val cues = model.cues
    val current = Subtitles.indexAt(cues, model.state.positionMs + model.lyricOffset)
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

    // 设置里的小 / 中 / 大三档
    val fontSize = when (model.settings.lyricSize) {
        18 -> 16
        22 -> 19
        else -> 23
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
                            model.seekTo(cue.startMs - model.lyricOffset)
                        }
                        .padding(vertical = 10.dp),
                    color = (if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        .copy(alpha = alpha),
                    fontSize = fontSize.sp,
                    lineHeight = (fontSize * 1.45f).sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        if (browsing) {
            FilledTonalButton(
                { browsing = false },
                Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
            ) { Text("回到当前句") }
        }
    }
}
