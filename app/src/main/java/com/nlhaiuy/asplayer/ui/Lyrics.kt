package com.nlhaiuy.asplayer.ui

import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.LibraryViewModel
import com.nlhaiuy.asplayer.PlaybackViewModel
import com.nlhaiuy.asplayer.SubtitleState
import com.nlhaiuy.asplayer.core.Cue
import com.nlhaiuy.asplayer.core.PartitionNames
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.sin

/** 停顿超过此值显示呼吸点（Sona LYRICS_PAUSE_MIN_MS）。 */
internal const val LYRICS_PAUSE_MIN_MS = 5_000L

/** 手动滑动后恢复跟随的延迟（v2.0.385 歌词库默认值 2500ms，手写实现同值）。 */
internal const val LYRICS_RESUME_FOLLOW_MS = 2_500L

/** 一行同步歌词（自有模型，替代 v2.0.385 歌词库行模型）：无逐字时间，整行点亮。 */
internal data class LyricLine(
    val content: String,
    val translation: String?,
    val startMs: Long,
    val endMs: Long,
)

/**
 * 字幕 cues 转歌词行（v2.0.385 转换逻辑，改用自有数据类）：
 * 首行正文、其余行作翻译（与正文相同或为空则不带）；无逐字时间，整行点亮。
 * 句间停顿不超过 5 秒时把上一句的结束延到下一句开始（Sona heldUntilNext）：
 * 不延会提前切行；超过 5 秒保持原结束，中间显示呼吸点。
 */
internal fun cuesToLyricLines(cues: List<Cue>): List<LyricLine> {
    val lines = cues.mapNotNull { cue ->
        val parts = cue.text.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        val content = parts.firstOrNull() ?: return@mapNotNull null
        val translation = parts.drop(1).joinToString(" ").takeIf {
            it.isNotEmpty() && !it.equals(content, ignoreCase = true)
        }
        val start = cue.startMs.coerceAtLeast(0L)
        val end = cue.endMs.coerceAtLeast(start + 1)
        LyricLine(content = content, translation = translation, startMs = start, endMs = end)
    }
    return lines.mapIndexed { index, line ->
        val nextStart = lines.getOrNull(index + 1)?.startMs ?: return@mapIndexed line
        if (line.endMs < nextStart && nextStart - line.endMs <= LYRICS_PAUSE_MIN_MS) {
            line.copy(endMs = nextStart)
        } else {
            line
        }
    }
}

/** 歌词页/预览共用的一步：唱一行，或停顿呼吸点（Sona LyricsStep）。 */
internal sealed interface LyricStep {
    val startMs: Long
    data class Line(val line: LyricLine) : LyricStep {
        override val startMs: Long get() = line.startMs
    }
    data class Pause(override val startMs: Long, val endMs: Long) : LyricStep
}

/** 首行前/句间间隔 >5s 插入呼吸点步，其余每行一步（Sona steps 同规则）。 */
internal fun lyricSteps(lines: List<LyricLine>): List<LyricStep> = buildList {
    var previousEnd = 0L
    for (line in lines) {
        if (line.startMs - previousEnd > LYRICS_PAUSE_MIN_MS) {
            add(LyricStep.Pause(previousEnd, line.startMs))
        }
        add(LyricStep.Line(line))
        previousEnd = maxOf(previousEnd, line.endMs)
    }
}

/** 当前步下标：最后一条已开始的步，未开始时 0（首行未唱时先落在首行）。 */
internal fun currentStepIndex(steps: List<LyricStep>, positionMs: Long): Int =
    steps.indexOfLast { it.startMs <= positionMs }.coerceAtLeast(0)

/**
 * 呼吸点整体显形比例：停顿开始时 0（0:00 暂停长前奏槽位空白，同原库公式结论），
 * 随后平滑淡入放大；停顿 ≥6.4s 时淡入段 3000ms，短停顿按比例缩短。
 */
internal fun breathingDotsEnter(startMs: Long, endMs: Long, positionMs: Long): Float {
    val duration = (endMs - startMs).coerceAtLeast(1)
    val enterMs = minOf(3_000f, duration * 3_000f / 6_400f)
    val t = ((positionMs - startMs) / enterMs).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** 第 [index] 个呼吸点的点亮比例：随停顿进度依次点亮。 */
internal fun breathingDotLit(startMs: Long, endMs: Long, positionMs: Long, index: Int): Float {
    val progress = ((positionMs - startMs).toFloat() / (endMs - startMs).coerceAtLeast(1)).coerceIn(0f, 1f)
    return (progress * 3f - index).coerceIn(0f, 1f)
}

/**
 * 呼吸点（手写，替代 v2.0.385 歌词库呼吸点）：3 点，左缘在文本内缩外
 * 再进 16dp（与原库内 padding 相同，预览左缘距屏 40dp）。预览 size 8/margin 6，
 * 歌词页用原库默认 size 16/margin 12。位置在绘制阶段读，不逐帧重组。
 */
@Composable
internal fun BreathingDots(
    startMs: Long,
    endMs: Long,
    positionProvider: () -> Long,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 8.dp,
    margin: Dp = 6.dp,
) {
    Row(
        modifier.padding(start = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(margin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) { index ->
            Box(
                Modifier.size(size)
                    .graphicsLayer {
                        val positionMs = positionProvider()
                        val enter = breathingDotsEnter(startMs, endMs, positionMs)
                        val lit = breathingDotLit(startMs, endMs, positionMs, index)
                        val breath = 0.75f + 0.25f * sin((positionMs / 600f + index * 0.9f).toDouble()).toFloat()
                        val scale = enter * (0.7f + 0.3f * lit) * breath
                        scaleX = scale
                        scaleY = scale
                        alpha = enter * (0.2f + 0.8f * lit)
                    }
                    .background(color, CircleShape),
            )
        }
    }
}

/**
 * 一行歌词文本（手写，替代 v2.0.385 歌词库行文本整行计时）：
 * 未开始 alpha 0.2、开始整行点亮。位置在绘制阶段读；文本内缩由调用方 padding 给。
 */
@Composable
internal fun LyricLineText(
    line: LyricLine,
    positionProvider: () -> Long,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val maxWidthPx = if (singleLine || constraints.maxWidth == Constraints.Infinity) {
            Constraints.Infinity
        } else {
            constraints.maxWidth
        }
        val layout = remember(line, style, maxWidthPx, singleLine) {
            measurer.measure(
                AnnotatedString(line.content),
                style,
                constraints = Constraints(maxWidth = maxWidthPx),
                maxLines = if (singleLine) 1 else Int.MAX_VALUE,
                softWrap = !singleLine,
            )
        }
        val density = LocalDensity.current
        Box(
            Modifier
                .size(
                    width = with(density) { layout.size.width.toDp() },
                    height = with(density) { layout.size.height.toDp() },
                )
                .drawWithContent {
                    val positionMs = positionProvider()
                    val blend = if (color.luminance() > 0.5f) BlendMode.Plus else BlendMode.SrcOver
                    val alpha = if (positionMs >= line.startMs) 1f else 0.2f
                    drawText(layout, color = color.copy(alpha = alpha), blendMode = blend)
                },
        )
    }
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
    // 外框横向内缩 8（keyline 24 − 文本内缩 16）、底部留白 12（Sona Lyrics 容器）
    Box(Modifier.fillMaxSize().padding(horizontal = 8.dp).padding(bottom = 12.dp)) {
        Lines(playback, library)
    }
}

/**
 * 歌词本体手写 LazyColumn，参数与 v2.0.385 歌词库列表调用处等值：
 * 焦点行顶边落视口 35%（contentPadding top=视口高×0.35，animateScrollToItem(index, 0)
 * 即落锚点——LazyListItemInfo.offset 以 contentPadding 边缘为原点，不再叠加 35% offset；
 * bottom=视口高×0.65 使末行可达锚点）、行距 16、滚动 700ms CubicBezier(0.2,0,0,1)、
 * 非当前行距离 alpha 衰减 + 模糊（原库 useBlurEffect，blurDelta=3 量级，手动滚动时抑制）、
 * 翻译 0.55 倍字号、>5s 停顿呼吸点行（size 16/margin 12）、顶部渐隐至锚点下 16dp、
 * 底部下半视口渐隐、手动滑动暂停跟随、停止 2500ms 后恢复并滚回锚点。
 * 点行跳转（减歌词偏移，无 start>0 守卫）；长按无行为。文本内缩 16 落 24 keyline。
 * 位置喂法同 v2.0.385：200ms 状态 + 逐帧插值（不乘倍速）+ 歌词偏移。
 */
@Composable
private fun Lines(playback: PlaybackViewModel, library: LibraryViewModel) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val cues = playbackState.cues
    val lines = remember(cues) { cuesToLyricLines(cues) }
    val steps = remember(lines) { lyricSteps(lines) }
    val state = playbackState.playerState
    // 逐帧插值位置，点亮/呼吸点不随 200ms 状态刷新跳步
    val positionState = remember { mutableLongStateOf(state.positionMs) }
    LaunchedEffect(state.positionMs, state.playing) {
        positionState.longValue = state.positionMs
        if (!state.playing) return@LaunchedEffect
        val base = state.positionMs
        val started = SystemClock.elapsedRealtime()
        while (true) {
            withFrameMillis { positionState.longValue = base + (SystemClock.elapsedRealtime() - started) }
        }
    }
    val offset = playbackState.lyricOffset
    val latestOffset = rememberUpdatedState(offset)
    val syncProvider: () -> Long = remember(positionState) {
        { positionState.longValue + latestOffset.value }
    }
    val currentStep by remember(steps) {
        derivedStateOf { currentStepIndex(steps, syncProvider()) }
    }
    // 打开时落在当前步（同 v2.0.385 initialIndex 计算），不从头滚过去；换曲重建列表状态
    val initialIndex = remember(cues) {
        currentStepIndex(steps, state.positionMs + offset)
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
    val translationStyle = normalStyle.copy(fontSize = (textSize * 0.55f).sp)
    key(state.track?.uri) {
        val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
        val dragged by listState.interactionSource.collectIsDraggedAsState()
        var browsing by remember(lines) { mutableStateOf(false) }
        LaunchedEffect(dragged) {
            if (dragged) {
                browsing = true
            } else if (browsing) {
                snapshotFlow { listState.isScrollInProgress }.first { !it }
                delay(LYRICS_RESUME_FOLLOW_MS)
                browsing = false
            }
        }
        LaunchedEffect(currentStep, browsing, steps) {
            if (!browsing && steps.isNotEmpty()) {
                // animateScrollToItem 无规格参数，手写 700ms CubicBezier(0.2,0,0,1) 逐帧 scrollBy；
                // 目标步不在可见区（远距离 seek）先落到其前一步再滑一行
                var info = listState.layoutInfo.visibleItemsInfo
                    .firstOrNull { it.index == currentStep }
                if (info == null) {
                    val first = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.index ?: 0
                    val near = if (currentStep > first) currentStep - 1 else currentStep + 1
                    listState.scrollToItem(near.coerceIn(0, steps.lastIndex))
                    info = listState.layoutInfo.visibleItemsInfo
                        .firstOrNull { it.index == currentStep }
                }
                val distance = (info?.offset ?: 0).toFloat()
                if (distance != 0f) {
                    val easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
                    var startMs = -1L
                    var applied = 0f
                    var pendingScrollDelta = 0f
                    while (applied != distance) {
                        withFrameMillis { frameMs ->
                            if (startMs < 0L) startMs = frameMs
                            val fraction = ((frameMs - startMs) / 700f).coerceIn(0f, 1f)
                            val target = distance * easing.transform(fraction)
                            val delta = target - applied
                            applied = target
                            if (delta != 0f) {
                                // scrollBy 在帧回调外执行，见下方
                                pendingScrollDelta += delta
                            }
                            if (fraction >= 1f) applied = distance
                        }
                        if (pendingScrollDelta != 0f) {
                            listState.scrollBy(pendingScrollDelta)
                            pendingScrollDelta = 0f
                        }
                    }
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 16.dp)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        // 顶部渐隐至锚点下 16dp，底部下半视口渐隐
                        val topStop = ((size.height * 0.35f + 16.dp.toPx()) / size.height)
                            .coerceIn(0f, 0.5f)
                        drawRect(
                            brush = Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0f to Color.Transparent,
                                    topStop to Color.Black,
                                    0.5f to Color.Black,
                                    1f to Color.Transparent,
                                ),
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    },
                state = listState,
                contentPadding = PaddingValues(top = maxHeight * 0.35f, bottom = maxHeight * 0.65f),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                itemsIndexed(steps) { index, step ->
                    val distance = abs(index - currentStep)
                    val active = index == currentStep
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
                        if (active || browsing) 0f else (distance * 3f).coerceAtMost(12f),
                        label = "lyricBlur",
                    )
                    when (step) {
                        is LyricStep.Pause -> Box(
                            Modifier.fillMaxWidth()
                                .height((textSize * 1.35f).dp)
                                .graphicsLayer { this.alpha = alpha },
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            BreathingDots(
                                startMs = step.startMs,
                                endMs = step.endMs,
                                positionProvider = syncProvider,
                                color = textColor,
                                size = 16.dp,
                                margin = 12.dp,
                            )
                        }
                        is LyricStep.Line -> {
                            val line = step.line
                            Column(
                                Modifier.fillMaxWidth()
                                    .clickable { playback.seekTo(line.startMs - offset) }
                                    .then(
                                        if (blurRadius > 0.1f) Modifier.blur(blurRadius.dp)
                                        else Modifier,
                                    ),
                            ) {
                                if (active && !browsing) {
                                    LyricLineText(
                                        line = line,
                                        positionProvider = syncProvider,
                                        style = normalStyle,
                                        color = textColor,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                } else {
                                    Text(
                                        line.content,
                                        color = textColor.copy(alpha = alpha),
                                        style = normalStyle,
                                    )
                                }
                                line.translation?.let { translation ->
                                    Text(
                                        translation,
                                        color = textColor.copy(alpha = alpha * 0.8f),
                                        style = translationStyle,
                                    )
                                }
                            }
                        }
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
