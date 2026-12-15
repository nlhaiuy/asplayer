package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import com.mocharealm.accompanist.lyrics.ui.composable.list.LyricsScrollChain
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
        val translation = parts.drop(1).joinToString(" ")
            .replace(Regex("\\s+"), " ").trim().takeIf {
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
        if (syllables.isNotEmpty()) {
            KaraokeLine.MainKaraokeLine(
                syllables = syllables,
                translation = translation,
                alignment = KaraokeAlignment.Start,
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

/** [positionMs] 处正在唱的行（最后一句已开始的），第一句之前算第一句（Sona lineIndexAt）。 */
internal fun SyncedLyrics.lineIndexAt(positionMs: Int): Int =
    lines.indexOfLast { it.start <= positionMs }.coerceAtLeast(0)

/** 歌词时间 = 播放位置 + 偏移（Sona syncPositionMs）。 */
private fun syncPositionMs(positionMs: Long, offsetMs: Long): Int =
    (positionMs + offsetMs).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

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
    val synced = remember(cues) { cuesToSyncedLyrics(cues) }
    // 外框横向内缩 8（keyline 24 − 歌词库文本内缩 16）、底部留白 12（Sona Lyrics 容器）
    Box(
        Modifier.fillMaxSize().padding(horizontal = 8.dp).padding(bottom = 12.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        when {
            playbackState.subtitleState == SubtitleState.LOADING -> LyricsShimmer()
            playbackState.subtitleState == SubtitleState.PLAIN -> PlainLyrics(playback, library)
            synced.lines.isEmpty() -> LyricsNotFound(
                onPickFile = { pickSubtitle.launch(arrayOf("*/*")) },
                onSearch = { choosing = true },
            )
            else -> Lines(playback, library, synced, scrubProvider, isShown)
        }
    }
}

/**
 * accompanist-lyrics 的 KaraokeLyricsView，版本与参数同 Sona：锚点 35%、keepAliveZone 72、行距 16、
 * 滚动 700ms CubicBezier(0.2,0,0,1)、翻译 0.55 倍字号、伴唱 0.6 倍。点击跳转、行模糊、错峰滚动跟随设置。
 */
@Composable
private fun Lines(
    playback: PlaybackViewModel,
    library: LibraryViewModel,
    synced: SyncedLyrics,
    scrubProvider: () -> Long?,
    isShown: Boolean,
) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val settings = libraryState.settings
    val position = rememberLyricsPlaybackPosition(playback::playhead, scrubProvider, isShown = isShown)
    val latestOffset = rememberUpdatedState(playbackState.lyricOffset)
    val currentPosition: () -> Int = remember(position) {
        { syncPositionMs(position.value, latestOffset.value) }
    }

    val textSize = settings.lyricSize.toFloat()
    val textColor = MaterialTheme.colorScheme.onBackground
    val normalStyle = lyricsLineTextStyle(textSize)
    val baseDirection = LocalLayoutDirection.current
    val layoutDirection = remember(synced, baseDirection) {
        if (synced.lines.firstOrNull { it.lineText().isNotBlank() }?.let { isRtlText(it.lineText()) } == true) {
            LayoutDirection.Rtl
        } else {
            baseDirection
        }
    }
    val showsTranslation = remember(synced) {
        synced.lines.any { ((it as? SyncedLine)?.translation ?: (it as? KaraokeLine)?.translation) != null }
    }

    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
        // 以曲目为界重建：换字幕、时长读到等不丢滚动位置
        key(playbackState.playerState.track?.uri) {
            // 打开时直接落在当前句，不从头滚过去
            val listState = rememberLyricsLazyListState(
                initialFirstVisibleItemIndex =
                    Snapshot.withoutReadObservation { synced.lineIndexAt(currentPosition()) },
            )
            KaraokeLyricsView(
                listState = listState,
                lyrics = synced,
                currentPosition = currentPosition,
                onLineClicked = { line ->
                    if (settings.lyricsClick && line.start > 0) {
                        playback.seekTo((line.start - latestOffset.value).coerceAtLeast(0L))
                    }
                },
                onLinePressed = {},
                textColor = textColor,
                normalLineTextStyle = normalStyle,
                accompanimentLineTextStyle = normalStyle.copy(fontSize = (textSize * 0.6f).sp),
                translationTextStyle = normalStyle.copy(fontSize = (textSize * 0.55f).sp),
                phoneticTextStyle = normalStyle.copy(
                    fontSize = (textSize * 0.55f).sp,
                    fontWeight = FontWeight.SemiBold,
                    textMotion = TextMotion.Static,
                ),
                breathingDotsDefaults = remember(textColor) {
                    KaraokeBreathingDotsDefaults(breathingDotsColor = textColor)
                },
                blendMode = if (textColor.luminance() > 0.5f) BlendMode.Plus else BlendMode.SrcOver,
                useBlurEffect = settings.lyricsLineBlur,
                showTranslation = showsTranslation,
                showPhonetic = false,
                anchor = LyricsAnchor.Fraction(0.35f),
                keepAliveZone = 72.dp,
                itemSpacing = 16.dp,
                scrollAnimationSpec = tween(700, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)),
                scrollChain = remember(settings.staggeredLyricsScroll) {
                    if (settings.staggeredLyricsScroll) LyricsScrollChain() else null
                },
                modifier = Modifier.fillMaxSize(),
            )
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
