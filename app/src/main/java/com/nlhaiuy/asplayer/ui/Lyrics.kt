package com.nlhaiuy.asplayer.ui

import androidx.compose.ui.res.painterResource
import com.nlhaiuy.asplayer.R
import android.os.SystemClock
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nlhaiuy.asplayer.LibraryViewModel
import com.nlhaiuy.asplayer.PlaybackViewModel
import com.nlhaiuy.asplayer.SubtitleState
import com.nlhaiuy.asplayer.core.Cue
import com.nlhaiuy.asplayer.core.PartitionNames
import com.nlhaiuy.asplayer.core.SubtitleSelection
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import androidx.compose.ui.res.stringResource

/** 停顿超过此值插入空白停顿步（Sona LYRICS_PAUSE_MIN_MS 同阈值）。 */
internal const val LYRICS_PAUSE_MIN_MS = 5_000L

/** 手动滑动后恢复跟随的延迟（v2.0.385 歌词库默认值 2500ms，手写实现同值）。 */
internal const val LYRICS_RESUME_FOLLOW_MS = 2_500L

/** 相邻歌词条目之间的间隔（dp，Sona itemSpacing 同值）：由条目底部 padding 给，不用 spacedBy。 */
internal const val LYRICS_ITEM_SPACING_DP = 16f

/**
 * 条目底部间隔：歌词行给恒定间隔，停顿步与末条目不给。
 * 此前 spacedBy(16dp) + 停顿步占一行高，长停顿处多出一行高加一份间隔
 * （真机截图墨迹间距 70dp 对正常 24.5dp）；停顿步零高且不带间隔后，
 * 长停顿与普通相邻行同距，锚点处空白、第一句在下方一个间隔处等候。
 */
internal fun lyricStepBottomPaddingDp(isPause: Boolean, isLast: Boolean): Float =
    if (isPause || isLast) 0f else LYRICS_ITEM_SPACING_DP

/** 条目内正文与翻译之间的视觉间隔（dp）。 */
internal const val LYRICS_TRANSLATION_GAP_DP = 8f

/** 歌词行高倍率（与预览行 PREVIEW_LINE_HEIGHT 同值）：显式行高，不再随字体默认行高漂移。 */
internal const val LYRICS_LINE_HEIGHT_FACTOR = 1.35f

/** 正文行高（sp）。 */
internal fun lyricLineHeightSp(textSize: Float): Float = textSize * LYRICS_LINE_HEIGHT_FACTOR

/** 翻译行高（sp）：字号 0.55 倍，行高倍率与正文相同。 */
internal fun lyricTranslationLineHeightSp(textSize: Float): Float =
    textSize * 0.55f * LYRICS_LINE_HEIGHT_FACTOR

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
 * 不延会提前切行；超过 5 秒保持原结束，中间是空白停顿步。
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

/** 歌词页/预览共用的一步：唱一行，或长停顿的空白步（Sona LyricsStep 同步进模型）。 */
internal sealed interface LyricStep {
    val startMs: Long
    data class Line(val line: LyricLine) : LyricStep {
        override val startMs: Long get() = line.startMs
    }
    data class Pause(override val startMs: Long, val endMs: Long) : LyricStep
}

/** 首行前/句间间隔 >5s 插入空白停顿步，其余每行一步（Sona steps 同规则）。 */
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
/**
 * 当前播放位置（帧时钟推算）：锚点来自播放器事件，播放中逐帧按倍速推算，
 * 暂停/缓冲停在锚点。歌词、进度条、迷你栏共用，不轮询采样。
 */
@androidx.compose.runtime.Composable
internal fun rememberPlaybackPosition(
    state: com.nlhaiuy.asplayer.PlayerState,
    active: Boolean = true,
): androidx.compose.runtime.State<Long> {
    val position = remember { mutableLongStateOf(state.positionMs) }
    // active=false（迷你栏被播放器盖住 alpha 0，审计 44）：停帧时钟不逐帧推算；
    // 恢复 active 时 effect 重跑，先按锚点算到当前时刻再续帧，位置不跳、不落后。
    LaunchedEffect(active, state.positionMs, state.anchorElapsedMs, state.anchorPlaying, state.speed, state.durationMs) {
        position.longValue = com.nlhaiuy.asplayer.core.PlaybackClock.positionAt(
            state.positionMs, state.anchorElapsedMs, SystemClock.elapsedRealtime(),
            state.speed, state.anchorPlaying, state.durationMs,
        )
        if (!active || !state.anchorPlaying) return@LaunchedEffect
        while (true) {
            withFrameMillis {
                position.longValue = com.nlhaiuy.asplayer.core.PlaybackClock.positionAt(
                    state.positionMs, state.anchorElapsedMs, SystemClock.elapsedRealtime(),
                    state.speed, true, state.durationMs,
                )
            }
        }
    }
    return position
}

/**
 * 当前步下标（二分查找，审计 44）：最后一条已开始的步，未开始时 0。
 * steps 的 startMs 恒非递减（字幕解析已按 startMs 排序，停顿步插在
 * 上一句结束与本句开始之间），二分取上界与 indexOfLast 语义完全一致，
 * 含同 startMs 多步取最后一条、空表返回 0。每帧 O(log n) 代替 O(n)。
 */
internal fun currentStepIndex(steps: List<LyricStep>, positionMs: Long): Int {
    var lo = 0
    var hi = steps.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (steps[mid].startMs <= positionMs) lo = mid + 1 else hi = mid
    }
    return (lo - 1).coerceAtLeast(0)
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
    // 文本在 layout 阶段按约束测量（审计 20 代替 BoxWithConstraints 子组合）：
    // 测量结果写普通持有者供 draw 阶段读；外框尺寸与旧写法一致
    // （宽受 modifier 约束钳制、高为文本高），measurer 自带缓存。
    val textLayout = remember { arrayOfNulls<TextLayoutResult>(1) }
    Box(
        modifier
            .layout { measurable, constraints ->
                val maxWidthPx = if (singleLine || constraints.maxWidth == Constraints.Infinity) {
                    Constraints.Infinity
                } else {
                    constraints.maxWidth
                }
                val measured = measurer.measure(
                    AnnotatedString(line.content),
                    style,
                    constraints = Constraints(maxWidth = maxWidthPx),
                    maxLines = if (singleLine) 1 else Int.MAX_VALUE,
                    softWrap = !singleLine,
                )
                textLayout[0] = measured
                val placeable = measurable.measure(
                    Constraints.fixed(measured.size.width, measured.size.height),
                )
                layout(
                    constraints.constrainWidth(measured.size.width),
                    constraints.constrainHeight(measured.size.height),
                ) { placeable.place(0, 0) }
            }
            .drawWithContent {
                val layout = textLayout[0] ?: return@drawWithContent
                val positionMs = positionProvider()
                val blend = if (color.luminance() > 0.5f) BlendMode.Plus else BlendMode.SrcOver
                val alpha = if (positionMs >= line.startMs) 1f else 0.2f
                drawText(layout, color = color.copy(alpha = alpha), blendMode = blend)
            },
    )
}

@Composable
internal fun LyricsView(playback: PlaybackViewModel, library: LibraryViewModel, onClose: () -> Unit, onPickLocalSubtitle: () -> Unit) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val view = LocalView.current
    val keepOn = libraryState.settings.keepScreenOn
    DisposableEffect(keepOn) {
        view.keepScreenOn = keepOn
        onDispose { view.keepScreenOn = false }
    }

    var choosing by remember { mutableStateOf(false) }
    if (choosing) SubtitleSheet(playback, { choosing = false; onPickLocalSubtitle() }) { choosing = false }

    val cues = playbackState.cues
    if (playbackState.subtitleState == SubtitleState.LOADING) {
        // 读取中空白，不闪占位也不误报暂无歌词
        Box(Modifier.fillMaxSize())
        return
    }
    if (cues.isEmpty()) {
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.lyrics_cues_1), color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton({ choosing = true }, ButtonDefaults.shapes()) { Text(stringResource(R.string.folder_picker_subtitle_file_picker_1)) }
        }
        return
    }

    // 歌词偏移在播放器 … 更多菜单里，更换字幕在歌词预览右方图标（Sona 歌词页版面无此行）
    // 外框横向内缩 8（keyline 24 − 文本内缩 16）、底部留白 12（Sona Lyrics 容器）
    Box(Modifier.fillMaxSize().padding(horizontal = 8.dp).padding(bottom = 12.dp)) {
        Lines(playback, library)
    }
}

/**
 * 歌词本体手写 LazyColumn，参数与 v2.0.385 歌词库列表调用处等值：
 * 焦点行顶边落视口 35%（contentPadding top=视口高×0.35，animateScrollToItem(index, 0)
 * 即落锚点——LazyListItemInfo.offset 以 contentPadding 边缘为原点，不再叠加 35% offset；
 * bottom=视口高×0.65 使末行可达锚点）、条目间隔 16（文本盒内缩裁掉后为恒定墨迹间距，
 * 单行/多行换行/带翻译一致）、滚动 700ms CubicBezier(0.2,0,0,1)、
 * 非当前行距离 alpha 衰减、
 * 翻译 0.55 倍字号、>5s 停顿空白行、顶部渐隐至锚点下 16dp、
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
    // 帧时钟推算位置（事件锚点 + 倍速），点亮不跳步
    val positionState = rememberPlaybackPosition(state)
    val offset = playbackState.lyricOffset + state.clipStartMs
    val latestOffset = rememberUpdatedState(offset)
    val syncProvider: () -> Long = remember(positionState) {
        { positionState.value + latestOffset.value }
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
    // 显式行高 + Trim.Both 裁掉首行上/末行下超出 ascent/descent 的内缩：
    // 此前 lineHeight 未指定，文本盒上下各带字体行高内缩，条目盒间距虽恒定 16dp，
    // 墨迹间距却随条目形态变化（多行换行、带翻译时底部内缩不同，视觉间隔被吃掉）。
    // 裁掉内缩后 spacedBy(16dp) 即恒定墨迹间距，单行/多行/带翻译一致。
    val normalStyle = MaterialTheme.typography.headlineMedium.copy(
        fontSize = textSize.sp,
        lineHeight = lyricLineHeightSp(textSize).sp,
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.Both,
        ),
        letterSpacing = 0.sp,
        fontWeight = FontWeight.Bold,
        textMotion = TextMotion.Animated,
    )
    val translationStyle = normalStyle.copy(
        fontSize = (textSize * 0.55f).sp,
        lineHeight = lyricTranslationLineHeightSp(textSize).sp,
    )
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
        // 视口高由 onSizeChanged 持有（审计 20 代替 BoxWithConstraints）：
        // 高未定前不挂列表、不跑跟随滚动，定高后以正确 contentPadding
        // 一次挂载落锚点，只多一帧空白、不跳位。
        val linesDensity = LocalDensity.current
        var viewportHeight by remember { mutableStateOf(0.dp) }
        LaunchedEffect(currentStep, browsing, steps, viewportHeight > 0.dp) {
            if (!browsing && steps.isNotEmpty() && viewportHeight > 0.dp) {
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
        Box(
            Modifier.fillMaxSize().onSizeChanged {
                viewportHeight = with(linesDensity) { it.height.toDp() }
            },
        ) {
            if (viewportHeight > 0.dp) LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 16.dp)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    // 渐隐 Brush 只随尺寸变：drawWithCache 缓存，滚动逐帧绘制不新建（审计 15）
                    .drawWithCache {
                        // 顶部渐隐至锚点下 16dp，底部下半视口渐隐
                        val topStop = ((size.height * 0.35f + 16.dp.toPx()) / size.height)
                            .coerceIn(0f, 0.5f)
                        val fadeBrush = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0f to Color.Transparent,
                                topStop to Color.Black,
                                0.5f to Color.Black,
                                1f to Color.Transparent,
                            ),
                        )
                        onDrawWithContent {
                            drawContent()
                            drawRect(brush = fadeBrush, blendMode = BlendMode.DstIn)
                        }
                    },
                state = listState,
                contentPadding = PaddingValues(top = viewportHeight * 0.35f, bottom = viewportHeight * 0.65f),
            ) {
                itemsIndexed(steps, key = { index, _ -> index }, contentType = { _, step -> if (step is LyricStep.Pause) "pause" else "line" }) { index, step ->
                    val distance = abs(index - currentStep)
                    val active = index == currentStep
                    // alpha 只在 graphicsLayer（draw 阶段）读（审计 18），换步时
                    // 多行 alpha 动画不逐帧重组可见行；目标值与原来一致
                    val alphaState = animateFloatAsState(
                        when {
                            active || browsing -> 1f
                            distance == 1 -> 0.55f
                            distance == 2 -> 0.38f
                            else -> 0.25f
                        },
                        label = "lyricAlpha",
                    )
                    when (step) {
                        // 长停顿步零高作滚动目标，锚点处空白，第一句在下方一个间隔处变暗等候
                        is LyricStep.Pause -> Box(Modifier.fillMaxWidth().height(0.dp))
                        is LyricStep.Line -> {
                            val line = step.line
                            Column(
                                Modifier.fillMaxWidth()
                                    .padding(
                                        bottom = lyricStepBottomPaddingDp(
                                            isPause = false,
                                            isLast = index == steps.lastIndex,
                                        ).dp,
                                    )
                                    .clickable { playback.seekTo(line.startMs - offset) },
                                // 内缩裁掉后正文与翻译的间隔显式给，不再靠文本盒内缩凑
                                verticalArrangement = Arrangement.spacedBy(LYRICS_TRANSLATION_GAP_DP.dp),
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
                                        color = textColor,
                                        style = normalStyle,
                                        modifier = Modifier.graphicsLayer { alpha = alphaState.value },
                                    )
                                }
                                line.translation?.let { translation ->
                                    // 恒定 0.8 色 alpha × layer alpha = 原 alpha*0.8；
                                    // 当前行翻译仍随 alpha 动画渐入，同原来
                                    Text(
                                        translation,
                                        color = textColor.copy(alpha = 0.8f),
                                        style = translationStyle,
                                        modifier = Modifier.graphicsLayer { alpha = alphaState.value },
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

/**
 * 站内字幕行显示拆分：标题只取文件名（路径最后一段），副标题取所在
 * 目录去掉全组共同根目录前缀后的剩余部分；无剩余目录则无副标题。
 * 站内字幕名是完整路径、根目录常是作品标题，不拆的话区分部分
 * （目录/Tr 编号）全被两行省略截掉、每行看起来都一样。
 */
internal fun subtitleCommonDirPrefix(names: List<String>): String {
    if (names.isEmpty()) return ""
    var common = names.first().substringBeforeLast('/', "")
    for (name in names.drop(1)) {
        val dir = name.substringBeforeLast('/', "")
        while (common.isNotEmpty() && dir != common && !dir.startsWith("$common/")) {
            common = common.substringBeforeLast('/', "")
        }
        if (common.isEmpty()) break
    }
    return common
}

internal fun subtitleRowParts(name: String, commonDirPrefix: String): Pair<String, String?> {
    val title = name.substringAfterLast('/')
    var dir = name.substringBeforeLast('/', "")
    if (commonDirPrefix.isNotEmpty()) {
        dir = when {
            dir == commonDirPrefix -> ""
            dir.startsWith("$commonDirPrefix/") -> dir.removePrefix("$commonDirPrefix/")
            else -> dir
        }
    }
    return title to dir.ifEmpty { null }
}

/**
 * 字幕菜单的一行选项：选中态与全应用单选一致——primaryContainer
 * 背景高亮 + onPrimaryContainer 文字/图标，不带勾（林原定）；
 * selected 语义经 semantics 暴露（单选组），长按看全名。
 */
@Composable
private fun SubtitleChoiceRow(
    selected: Boolean,
    icon: Int,
    title: String,
    subtitle: String?,
    enabled: Boolean = true,
    iconTint: Color? = null,
    titleStyle: TextStyle? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val contentColor =
        if (selected) MaterialTheme.colorScheme.onPrimaryContainer
        else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
            )
            .semantics { this.selected = selected }
            .combinedClickable(
                enabled = enabled,
                role = Role.RadioButton,
                onLongClick = onLongClick,
            ) { onClick() }
            .heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(icon), null,
            tint = if (selected) contentColor
            else iconTint ?: MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.padding(start = 16.dp)) {
            Text(
                title,
                style = titleStyle ?: MaterialTheme.typography.bodyMedium,
                color = contentColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) contentColor.copy(alpha = 0.75f)
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 选择字幕：本机文件、在线字幕源（人工/AI，未下载点选下载）、
 * 本地字幕包各来源（可切换/诊断手动选），或 ASMRONE 上的字幕。
 * 选任意一份都按手动字幕记住，优先级最高。当前实际套用的那一行
 * 背景高亮（身份键比对见 SubtitleSelection，自动优先级套用的也标）。
 */
@Composable
internal fun SubtitleSheet(playback: PlaybackViewModel, onLocal: () -> Unit, onDismiss: () -> Unit) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val onlineSubState by playback.onlineSubState.collectAsStateWithLifecycle()
    SideEffect(Unit) { playback.loadOnlineSubtitles() }
    // 在线下载就绪/失败后刷新选项（占位项变文件、或显示失败原因）
    SideEffect(onlineSubState.cachedWorks, onlineSubState.downloading) {
        playback.loadSubtitleChoices()
    }
    val onlineChoices = playbackState.onlineSubChoices
    val choices = playbackState.subpackChoices
    val siteList = playbackState.onlineSubtitles
    val appliedKey = playbackState.appliedSubtitleKey
    val appliedUri = playbackState.appliedSubtitleUri
    // 菜单全部行地址：旧手动记录无身份键时靠唯一地址匹配标行
    val allRowUris = (onlineChoices.map { it.uri } + choices.map { it.uri } +
        siteList.orEmpty().map { it.second }).filter { it.isNotEmpty() }
    fun rowSelected(key: String, uri: String): Boolean =
        SubtitleSelection.isSelected(appliedKey, appliedUri, key, uri, allRowUris)
    // 本机手动文件：套用身份是 manual 且地址不在其他行里（在其他行里
    // 说明是旧记录从包/站内选的，标在那一行，不标本机行）
    val manualSelected = appliedKey?.startsWith("manual:") == true &&
        appliedUri != null && appliedUri !in allRowUris
    // 长按行显示完整名称（完整路径），短按仍是选择
    var fullName by remember { mutableStateOf<String?>(null) }
    fullName?.let { name ->
        AlertDialog(
            onDismissRequest = { fullName = null },
            text = { Text(name) },
            confirmButton = {
                TextButton(onClick = { fullName = null }) {
                    Text(stringResource(R.string.common_close))
                }
            },
        )
    }
    Sheet(stringResource(R.string.lyrics_manual_selected_1), onDismiss) {
        Column(Modifier.fillMaxWidth().selectableGroup()) {
            SubtitleChoiceRow(
                selected = manualSelected,
                icon = R.drawable.ic_folder_open_rounded_fill0,
                title = stringResource(R.string.lyrics_manual_selected_2),
                subtitle = if (manualSelected) playbackState.appliedSubtitleName else null,
                iconTint = MaterialTheme.colorScheme.primary,
                titleStyle = MaterialTheme.typography.bodyLarge,
                onLongClick = playbackState.appliedSubtitleName?.let { name -> { fullName = name } },
            ) { onDismiss(); onLocal() }
            if (onlineChoices.isNotEmpty()) {
                Text(
                    stringResource(R.string.lyrics_manual_selected_3),
                    Modifier.padding(start = 12.dp, top = 16.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                onlineChoices.forEach { choice ->
                    SubtitleChoiceRow(
                        selected = rowSelected(choice.selectionKey, choice.uri),
                        icon = R.drawable.ic_subtitles_rounded_fill1,
                        title = if (choice.downloaded) choice.fileName else choice.packName,
                        subtitle = when {
                            choice.downloading -> stringResource(R.string.lyrics_manual_selected_4)
                            !choice.downloaded && choice.error != null ->
                                stringResource(R.string.lyrics_manual_selected_5, choice.error)
                            !choice.downloaded -> stringResource(R.string.lyrics_manual_selected_6)
                            choice.matched -> choice.packName
                            else -> stringResource(R.string.lyrics_manual_selected_7, choice.packName)
                        },
                        enabled = !choice.downloading,
                        onLongClick = {
                            fullName = if (choice.downloaded) "${choice.packName}/${choice.fileName}"
                            else choice.packName
                        },
                    ) {
                        if (choice.downloaded) playback.useSubpackSubtitle(choice)
                        else playback.useOnlineSubSource(choice)
                        onDismiss()
                    }
                }
            }
            if (choices.isNotEmpty() || playbackState.subpackDiagnosis != null) {
                Text(
                    stringResource(R.string.lyrics_manual_selected_8),
                    Modifier.padding(start = 12.dp, top = 16.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                playbackState.subpackDiagnosis?.let { diagnosis ->
                    Text(
                        diagnosis,
                        Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                choices.forEach { choice ->
                    SubtitleChoiceRow(
                        selected = rowSelected(choice.selectionKey, choice.uri),
                        icon = R.drawable.ic_subtitles_rounded_fill1,
                        title = choice.fileName,
                        subtitle = choice.packName,
                        onLongClick = { fullName = "${choice.packName}/${choice.fileName}" },
                    ) { playback.useSubpackSubtitle(choice); onDismiss() }
                }
            }
            Text(
                stringResource(R.string.lyrics_manual_selected_9, PartitionNames.ASMR),
                Modifier.padding(start = 12.dp, top = 16.dp, bottom = 4.dp),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            when {
                siteList == null -> Unit
                siteList.isEmpty() -> Text(
                    stringResource(R.string.lyrics_manual_selected_10),
                    Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> {
                    val commonDir = subtitleCommonDirPrefix(siteList.map { it.first })
                    siteList.forEach { (name, url) ->
                        val (title, subtitle) = subtitleRowParts(name, commonDir)
                        SubtitleChoiceRow(
                            selected = rowSelected(SubtitleSelection.siteKey(url), url),
                            icon = R.drawable.ic_subtitles_rounded_fill1,
                            title = title,
                            subtitle = subtitle,
                            onLongClick = { fullName = name },
                        ) { playback.useOnlineSubtitle(name, url); onDismiss() }
                    }
                }
            }
        }
    }
}
