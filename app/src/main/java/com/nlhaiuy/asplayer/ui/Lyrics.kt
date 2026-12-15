package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.delay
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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.tan
import kotlin.random.Random
import android.animation.ValueAnimator
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.drawText
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import com.nlhaiuy.asplayer.core.CueSyllable
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.sin
import com.nlhaiuy.asplayer.LibraryViewModel
import com.nlhaiuy.asplayer.PlaybackViewModel
import com.nlhaiuy.asplayer.SubtitleState
import com.nlhaiuy.asplayer.core.Cue
import com.nlhaiuy.asplayer.core.LyricsPlaybackClock
import com.nlhaiuy.asplayer.core.PartitionNames
import com.nlhaiuy.asplayer.core.Playhead
import kotlinx.coroutines.isActive

/** 停顿超过此值显示呼吸点（Sona LYRICS_PAUSE_MIN_MS）。 */
internal const val LYRICS_PAUSE_MIN_MS = 5_000L

/** 手动滑动后恢复跟随的延迟（原歌词库默认值 2500ms，手写实现同值）。 */
internal const val LYRICS_RESUME_FOLLOW_MS = 2_500L

/** 文本阅读方向（Sona readingDirectionOf）：首个强方向字符决定，RTL 文本右对齐。 */
internal fun isRtlText(text: String): Boolean {
    for (ch in text) {
        when (Character.getDirectionality(ch)) {
            Character.DIRECTIONALITY_RIGHT_TO_LEFT,
            Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC,
            Character.DIRECTIONALITY_RIGHT_TO_LEFT_EMBEDDING,
            Character.DIRECTIONALITY_RIGHT_TO_LEFT_OVERRIDE -> return true
            Character.DIRECTIONALITY_LEFT_TO_RIGHT,
            Character.DIRECTIONALITY_LEFT_TO_RIGHT_EMBEDDING,
            Character.DIRECTIONALITY_LEFT_TO_RIGHT_OVERRIDE -> return false
        }
    }
    return false
}

/**
 * 一行同步歌词（手写模型，替代原歌词库的 SyncedLine/KaraokeLine）：
 * [syllables] 非空为逐字行、逐字填充；为空整行计时、开始即点亮（不均分冒充逐字）。
 */
internal data class LyricLine(
    val content: String,
    val translation: String?,
    val startMs: Long,
    val endMs: Long,
    val syllables: List<CueSyllable> = emptyList(),
)

/**
 * 字幕 cues 转歌词行：首行正文、其余行作翻译（与正文相同或为空则不带）。
 * 句间停顿不超过 5 秒时把上一句的结束延到下一句开始（Sona heldUntilNext）：
 * 不延会提前切行；逐字时间不变，唱完保持点亮。超过 5 秒保持原结束，中间呼吸点。
 */
internal fun cuesToLyricLines(cues: List<Cue>): List<LyricLine> {
    val lines = cues.mapNotNull { cue ->
        val parts = cue.text.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        val first = parts.firstOrNull() ?: return@mapNotNull null
        val translation = parts.drop(1).joinToString(" ")
            .replace(Regex("\\s+"), " ").trim().takeIf {
                it.isNotEmpty() && !it.equals(first, ignoreCase = true)
            }
        val syllables = cue.syllables.filter { it.text.isNotEmpty() }
        val content = if (syllables.isNotEmpty()) syllables.joinToString("") { it.text } else first
        val start = cue.startMs.coerceAtLeast(0L)
        var end = cue.endMs.coerceAtLeast(start + 1)
        if (syllables.isNotEmpty()) end = maxOf(end, syllables.maxOf { it.endMs })
        LyricLine(content, translation, start, end, syllables)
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

/** 歌词页/预览共用的一步：唱一行，或停顿呼吸点。 */
internal sealed interface LyricStep {
    val startMs: Long
    data class Line(val line: LyricLine) : LyricStep {
        override val startMs: Long get() = line.startMs
    }
    data class Pause(override val startMs: Long, val endMs: Long, val isRightAligned: Boolean = false) : LyricStep
}

/** 首行前/句间间隔 >5s 插入呼吸点步，其余每行一步（Sona steps 同规则）。 */
internal fun lyricSteps(lines: List<LyricLine>): List<LyricStep> = buildList {
    var previousEnd = 0L
    for (line in lines) {
        if (line.startMs - previousEnd > LYRICS_PAUSE_MIN_MS) {
            add(LyricStep.Pause(previousEnd, line.startMs, isRightAligned = isRtlText(line.content)))
        }
        add(LyricStep.Line(line))
        previousEnd = maxOf(previousEnd, line.endMs)
    }
}

/** 当前步下标：最后一条已开始的步，未开始时 0（首行未唱时先落在首行）。 */
internal fun currentStepIndex(steps: List<LyricStep>, positionMs: Long): Int =
    steps.indexOfLast { it.startMs <= positionMs }.coerceAtLeast(0)

/** 一个音节在 [positionMs] 的填充比例 0..1。 */
internal fun syllableFill(syllable: CueSyllable, positionMs: Long): Float =
    ((positionMs - syllable.startMs).toFloat() / (syllable.endMs - syllable.startMs).coerceAtLeast(1))
        .coerceIn(0f, 1f)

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
 * 呼吸点（手写，替代原库 KaraokeBreathingDots）：8dp 点、6dp 间距，
 * 左缘在文本内缩外再进 16dp（与原库内 padding 相同，预览左缘距屏 40dp）。
 * 位置在绘制阶段读，不逐帧重组。
 */
@Composable
internal fun BreathingDots(
    startMs: Long,
    endMs: Long,
    positionProvider: () -> Long,
    color: Color,
    isRightAligned: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.padding(start = if (isRightAligned) 0.dp else 16.dp, end = if (isRightAligned) 16.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) { index ->
            Box(
                Modifier.size(8.dp)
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
 * 一行歌词文本（手写，替代原库 KaraokeLineText）：逐字行按音节填充
 * （未唱 alpha 0.2、唱过全色、当前音节按比例裁剪填充），整行计时行开始即全色、
 * 未开始 alpha 0.2。位置在绘制阶段读，不逐帧重组。文本内缩由调用方 padding 给。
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
                    if (line.syllables.isEmpty()) {
                        val alpha = if (positionMs >= line.startMs) 1f else 0.2f
                        drawText(layout, color = color.copy(alpha = alpha), blendMode = blend)
                        return@drawWithContent
                    }
                    drawText(layout, color = color.copy(alpha = 0.2f), blendMode = blend)
                    var charOffset = 0
                    for (syllable in line.syllables) {
                        val fill = syllableFill(syllable, positionMs)
                        val rangeStart = charOffset
                        val rangeEnd = (charOffset + syllable.text.length).coerceAtMost(line.content.length)
                        charOffset += syllable.text.length
                        if (fill <= 0f || rangeStart >= rangeEnd) continue
                        val firstBox = layout.getBoundingBox(rangeStart)
                        val lastBox = layout.getBoundingBox(rangeEnd - 1)
                        val box = Rect(
                            minOf(firstBox.left, lastBox.left),
                            minOf(firstBox.top, lastBox.top),
                            maxOf(firstBox.right, lastBox.right),
                            maxOf(firstBox.bottom, lastBox.bottom),
                        )
                        val clip: Rect = if (isRtlText(syllable.text)) {
                            Rect(box.right - box.width * fill, box.top, box.right, box.bottom)
                        } else {
                            Rect(box.left, box.top, box.left + box.width * fill, box.bottom)
                        }
                        clipRect(clip.left, clip.top, clip.right, clip.bottom) {
                            drawText(layout, color = color, blendMode = blend)
                        }
                    }
                },
        )
    }
}

/**
 * 歌词位置读数（Sona rememberLyricsPlaybackPosition）：界面 STARTED 且 [isFollowing] 时经
 * [LyricsPlaybackClock] 逐帧推进，拖进度时跟随手指。歌词已排好版但没有显示（[isShown] 为假）时
 * 只需停在当前句，每秒读几次即可。
 */
@Composable
internal fun rememberLyricsPlaybackPosition(
    playhead: () -> Playhead,
    scrubProvider: () -> Long?,
    isFollowing: Boolean = true,
    isShown: Boolean = true,
): State<Long> {
    val lifecycleOwner = LocalLifecycleOwner.current
    val clock = remember { LyricsPlaybackClock() }
    val position = remember { mutableLongStateOf(clock.reset(playhead(), scrubProvider())) }
    val latestPlayhead = rememberUpdatedState(playhead)
    val latestScrubProvider = rememberUpdatedState(scrubProvider)
    LaunchedEffect(lifecycleOwner, clock, isFollowing, isShown) {
        if (!isFollowing) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            position.longValue = clock.reset(latestPlayhead.value(), latestScrubProvider.value())
            while (isActive && !isShown) {
                delay(HIDDEN_READ_INTERVAL_MS)
                position.longValue = clock.reset(latestPlayhead.value(), latestScrubProvider.value())
            }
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

private const val HIDDEN_READ_INTERVAL_MS = 250L

/**
 * 歌词页本体（Sona feature/player/lyrics/Lyrics.kt）。关闭时也可以保持排版（[isShown] 为假）：
 * 停在当前句，打开即见；此时不逐帧跟随，也不让屏幕常亮。
 */
@Composable
internal fun LyricsView(
    playback: PlaybackViewModel,
    library: LibraryViewModel,
    scrubProvider: () -> Long? = { null },
    isShown: Boolean = true,
) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val pickSubtitle = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) playback.loadManualSubtitle(it)
    }
    val view = LocalView.current
    val keepsScreenOn = isShown && libraryState.settings.keepScreenOn
    DisposableEffect(keepsScreenOn) {
        if (keepsScreenOn) view.keepScreenOn = true
        onDispose { if (keepsScreenOn) view.keepScreenOn = false }
    }

    var choosing by remember { mutableStateOf(false) }
    if (choosing) SubtitleSheet(playback, { pickSubtitle.launch(arrayOf("*/*")) }) { choosing = false }

    val cues = playbackState.cues
    val lines = remember(cues) { cuesToLyricLines(cues) }
    // 外框横向内缩 8（keyline 24 − 文本内缩 16）、底部留白 12（Sona Lyrics 容器）
    Box(
        Modifier.fillMaxSize().padding(horizontal = 8.dp).padding(bottom = 12.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        when {
            playbackState.subtitleState == SubtitleState.LOADING -> LyricsShimmer()
            playbackState.subtitleState == SubtitleState.PLAIN -> PlainLyrics(playback, library)
            lines.isEmpty() -> LyricsNotFound(
                onPickFile = { pickSubtitle.launch(arrayOf("*/*")) },
                onSearch = { choosing = true },
            )
            else -> Lines(playback, library, lines, scrubProvider, isShown)
        }
    }
}

/**
 * 歌词本体手写列表（恢复 v2.0.374 手写实现并对齐删库前观感与设置）：
 * 当前行锚点 35% 高度、行距 16（行内纵 padding 8）、滚动 700ms CubicBezier(0.2,0,0,1)、
 * 非当前行距离 alpha 0.55/0.38/0.25 + 模糊至多 10dp（模糊开关）、翻译 0.55 倍字号、
 * 逐字行逐字填充、>5s 停顿呼吸点行、点行跳转（点击开关，减偏移，start>0 才跳）、
 * 手动滑动后 2500ms 恢复跟随、错峰滚动开关（各行延迟跟上，近似原库 scrollChain）。
 * 文本左缘落 24 keyline（外框 8 + 内缩 16）。关闭时不逐帧跟随、停在当前句（isShown）。
 * 与原库的差异：keepAliveZone 72dp 预组合改为 LazyColumn 默认预取；
 * 跳远 seek 时直接落位；错峰为延迟位移近似，非原库逐行滚动链。
 */
@Composable
private fun Lines(
    playback: PlaybackViewModel,
    library: LibraryViewModel,
    lines: List<LyricLine>,
    scrubProvider: () -> Long?,
    isShown: Boolean,
) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val settings = libraryState.settings
    val steps = remember(lines) { lyricSteps(lines) }
    val positionMs = rememberLyricsPlaybackPosition(playback::playhead, scrubProvider, isShown = isShown)
    val latestOffset = rememberUpdatedState(playbackState.lyricOffset)
    val syncProvider: () -> Long = remember(positionMs) {
        { positionMs.value + latestOffset.value }
    }
    val currentStep by remember(steps) {
        derivedStateOf { currentStepIndex(steps, syncProvider()) }
    }
    val textSize = settings.lyricSize.toFloat()
    val textColor = MaterialTheme.colorScheme.onBackground
    val normalStyle = lyricsLineTextStyle(textSize)
    val translationStyle = normalStyle.copy(fontSize = (textSize * 0.55f).sp)
    val baseDirection = LocalLayoutDirection.current
    val layoutDirection = remember(lines, baseDirection) {
        if (lines.firstOrNull { it.content.isNotBlank() }?.let { isRtlText(it.content) } == true) {
            LayoutDirection.Rtl
        } else {
            baseDirection
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
    key(playbackState.playerState.track?.uri) {
        // 打开时直接落在当前句，不从头滚过去；换曲重建列表状态
        val listState = rememberLazyListState(
            initialFirstVisibleItemIndex = currentStepIndex(steps, syncProvider()),
        )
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
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val anchorPx = with(LocalDensity.current) { (maxHeight * 0.35f).roundToPx() }
            LaunchedEffect(currentStep, browsing, steps, isShown) {
                if (browsing || steps.isEmpty()) return@LaunchedEffect
                val visible = listState.layoutInfo.visibleItemsInfo
                    .firstOrNull { it.index == currentStep }
                when {
                    visible == null -> listState.scrollToItem(currentStep, -anchorPx)
                    !isShown && visible.offset != anchorPx ->
                        listState.scrollToItem(currentStep, -anchorPx)
                    visible.offset != anchorPx -> listState.animateScrollBy(
                        (visible.offset - anchorPx).toFloat(),
                        tween(700, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)),
                    )
                }
            }
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 16.dp),
                state = listState,
                contentPadding = PaddingValues(top = maxHeight * 0.35f, bottom = maxHeight * 0.55f),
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
                        if (active || browsing || !settings.lyricsLineBlur) 0f
                        else (distance * 2.5f).coerceAtMost(10f),
                        label = "lyricBlur",
                    )
                    // 错峰滚动近似：切行时各行按距离延迟位移跟上
                    val stagger = remember { Animatable(0f) }
                    var lastStep by remember { mutableIntStateOf(currentStep) }
                    val staggerPx = with(LocalDensity.current) { 24.dp.toPx() }
                    LaunchedEffect(currentStep, settings.staggeredLyricsScroll) {
                        if (currentStep != lastStep) {
                            val direction = sign((currentStep - lastStep).toFloat())
                            lastStep = currentStep
                            if (settings.staggeredLyricsScroll && !browsing && isShown) {
                                stagger.snapTo(direction * staggerPx)
                                delay(minOf(distance, 6) * 40L)
                                stagger.animateTo(
                                    0f,
                                    tween(700, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)),
                                )
                            } else {
                                stagger.snapTo(0f)
                            }
                        }
                    }
                    val rowModifier = Modifier.graphicsLayer { translationY = stagger.value }
                    when (step) {
                        is LyricStep.Pause -> Box(
                            rowModifier.fillMaxWidth()
                                .height((textSize * 1.35f).dp)
                                .padding(vertical = 8.dp)
                                .graphicsLayer { this.alpha = alpha },
                            contentAlignment = if (step.isRightAligned) {
                                Alignment.CenterEnd
                            } else {
                                Alignment.CenterStart
                            },
                        ) {
                            BreathingDots(
                                startMs = step.startMs,
                                endMs = step.endMs,
                                positionProvider = syncProvider,
                                color = textColor,
                                isRightAligned = step.isRightAligned,
                            )
                        }
                        is LyricStep.Line -> {
                            val line = step.line
                            Column(
                                rowModifier.fillMaxWidth()
                                    .clickable {
                                        if (settings.lyricsClick && line.startMs > 0) {
                                            browsing = false
                                            playback.seekTo(
                                                (line.startMs - latestOffset.value)
                                                    .coerceAtLeast(0L),
                                            )
                                        }
                                    }
                                    .padding(vertical = 8.dp)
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
}

/** 歌词行文字样式，歌词页与纯文本页共用（Sona lyricsLineTextStyle）。 */
@Composable
private fun lyricsLineTextStyle(textSize: Float): TextStyle =
    MaterialTheme.typography.headlineMedium.copy(
        fontSize = textSize.sp,
        lineHeight = TextUnit.Unspecified,
        letterSpacing = 0.sp,
        fontWeight = FontWeight.Bold,
        textMotion = TextMotion.Animated,
    )

/**
 * 没有歌词（Sona LyricsNotFound）：居中 120dp 淡图标与说明，底部 64dp 两个圆钮距底 64。
 * Sona 的两个钮是搜网页与在线查找；这里对应本机字幕文件与在线字幕。
 */
@Composable
private fun LyricsNotFound(onPickFile: () -> Unit, onSearch: () -> Unit) {
    val textColor = MaterialTheme.colorScheme.onBackground
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.Lyrics, null, Modifier.size(120.dp), tint = textColor.copy(alpha = 0.12f))
            Text(
                "暂无歌词",
                Modifier.padding(top = 24.dp),
                style = MaterialTheme.typography.titleMedium,
                color = textColor.copy(alpha = 0.6f),
                textAlign = TextAlign.Center,
            )
        }
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedIconButton(
                onClick = onPickFile,
                shapes = IconButtonDefaults.shapes(),
                border = BorderStroke(1.dp, textColor.copy(alpha = 0.4f)),
                colors = IconButtonDefaults.outlinedIconButtonColors(contentColor = textColor),
                modifier = Modifier.size(64.dp),
            ) { Icon(Icons.Rounded.FolderOpen, "从本机选择字幕") }
            FilledIconButton(
                onClick = onSearch,
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = textColor,
                    contentColor = if (textColor.luminance() > 0.5f) Color.Black else Color.White,
                ),
                modifier = Modifier.size(64.dp),
            ) { Icon(Icons.Rounded.Search, "查找在线字幕") }
        }
    }
}

/**
 * 纯文本歌词页（Sona PlainLyricsView 同规格）：行距 4、行高至少 48、
 * 内边距横 12 纵 8、contentPadding 左/右 4 上 16 下 96，文字落 24 keyline；
 * 全文色、不跟随、无锚点无模糊，手动滚动，长行换行。字号跟随歌词字号设置。
 */
@Composable
private fun PlainLyrics(playback: PlaybackViewModel, library: LibraryViewModel) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val lines = playbackState.plainLines
    val style = lyricsLineTextStyle(libraryState.settings.lyricSize.toFloat())
    key(playbackState.playerState.track?.uri) {
        val listState = rememberLazyListState()
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(lines) { line ->
                Text(
                    line,
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                    style = style,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
        }
    }
}

/**
 * 歌词页读取中微光（Sona LyricsPlaceholder + ShimmerHost 列级遮罩）：
 * 容器横 8 底 12，六条占位条高 16、纵 padding 4、无行距（pitch 24、总高 144），
 * 左缘 x=8、宽随机 25%–75%；纵向渐隐与微光扫掠作用于整列。
 */
@Composable
private fun LyricsShimmer() {
    val animates = ValueAnimator.areAnimatorsEnabled()
    val transition = rememberInfiniteTransition(label = "lyricsShimmer")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart),
        label = "lyricsShimmerProgress",
    )
    val widths = remember { List(6) { 0.25f + Random.nextFloat() * 0.5f } }
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.verticalGradient(listOf(Color.Black, Color.Transparent)),
                        blendMode = BlendMode.DstIn,
                    )
                    val p = if (animates) progress else 0f
                    val tiltTan = tan(Math.toRadians(20.0)).toFloat()
                    val travel = size.width + tiltTan * size.height
                    val base = Color.White.copy(alpha = 0x4C / 255f)
                    rotate(degrees = 20f, pivot = center) {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colorStops = arrayOf(
                                    0.25f to base,
                                    0.4995f to Color.White,
                                    0.5005f to Color.White,
                                    0.75f to base,
                                ),
                                startX = -travel + 2f * travel * p,
                                endX = -travel + 2f * travel * p + size.width,
                            ),
                            topLeft = Offset(-travel, -size.height),
                            size = Size(size.width + travel * 2, size.height * 3),
                            blendMode = BlendMode.DstIn,
                        )
                    }
                },
        ) {
            widths.forEach { fraction ->
                Box(
                    Modifier.padding(vertical = 4.dp).height(16.dp).fillMaxWidth(fraction)
                        .background(MaterialTheme.colorScheme.onSurface),
                )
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
