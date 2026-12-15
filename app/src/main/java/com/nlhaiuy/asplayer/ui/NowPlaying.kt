@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.nlhaiuy.asplayer.ui

import android.animation.ValueAnimator
import android.content.res.Configuration
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.repeatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MarqueeDefaults
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupScope
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.IconToggleButtonColors
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mocharealm.accompanist.lyrics.core.model.ISyncedLine
import com.mocharealm.accompanist.lyrics.core.model.karaoke.KaraokeAlignment
import com.mocharealm.accompanist.lyrics.core.model.karaoke.KaraokeLine
import com.mocharealm.accompanist.lyrics.core.model.karaoke.KaraokeSyllable
import com.mocharealm.accompanist.lyrics.ui.composable.lyrics.KaraokeBreathingDots
import com.mocharealm.accompanist.lyrics.ui.composable.lyrics.KaraokeBreathingDotsDefaults
import com.mocharealm.accompanist.lyrics.ui.composable.lyrics.KaraokeLineText
import com.nlhaiuy.asplayer.LibraryViewModel
import com.nlhaiuy.asplayer.PlaybackViewModel
import com.nlhaiuy.asplayer.SubtitleState
import com.nlhaiuy.asplayer.core.Cue
import com.nlhaiuy.asplayer.core.SKIP_BACK
import com.nlhaiuy.asplayer.core.SKIP_FORWARD
import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.core.Track
import com.nlhaiuy.asplayer.playback.PlaybackBus
import com.nlhaiuy.asplayer.playback.SleepMode
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.tan
import kotlin.random.Random
import kotlinx.coroutines.flow.collectLatest

internal enum class Panel { NONE, OPTIONS, SOUND, SLEEP, QUEUE, INFO, SUBTITLE }

// 以下数值逐项取自 Sona（LhacenMed/Sona，GPL-3.0）源码，只取设计规格、用本应用代码重写：
// PlayerControls.kt / PlayerDimensions.kt / PlayerHeader.kt / PlayerComponents.kt /
// PlayerTransport.kt / PlayerTimes.kt / DefaultPlayer.kt / DefaultQueueBar.kt / LyricsSheet.kt。
private val Keyline = 24.dp                 // PlayerControls.Keyline
private val BarButtonSize = 44.dp           // PlayerControls.BarButtonSize
private val BarIconSize = 22.dp             // PlayerControls.BarIconSize
private val GlyphRowPadding = Keyline - (BarButtonSize - BarIconSize) / 2  // 13dp
private val BarEdgeGap = (64.dp - BarButtonSize) / 2                       // 10dp
private const val SECONDARY_ALPHA = 0.72f   // PlayerControls.SECONDARY_ALPHA
private val ArtworkCorner = 20.dp           // PlayerArtworkCornerRadius
private val ArtworkMinGap = 16.dp           // PlayerArtworkMinGap
private val SectionGap = 16.dp              // PlayerSectionGap
private val SeekBarHeight = 48.dp           // PlayerSeekBarHeight
private val SeekThumbHeight = 20.dp         // PlayerSeekThumbSize.height
private val GapAboveSeekBar = SectionGap - (SeekBarHeight - SeekThumbHeight) / 2  // 2dp
private val SkipButtonSize = 56.dp          // PlayerControls.SkipButtonSize
private val SkipIconSize = 28.dp
private val PlayButtonSize = 72.dp          // PlayerControls.PlayButtonSize
private val PlayIconSize = 32.dp
private const val PRESSED_EXPANDED_RATIO = 0.12f  // SonaComponentStyle
private val ActiveCornerRadius = 12.dp            // SonaComponentStyle.CornerRadius（激活方角）
private val PressedCornerRadius = 8.dp      // SonaComponentStyle.PressedCornerRadius

/**
 * 两版共用播放器：按 Sona 最新源码（v1.12.4）数值重置，正式版用户定制同步到测试版
 * （Keyline 24、栏钮 44/图标 22、封面 min(宽-48, 高-32) 圆角 20、标题 titleLarge
 * SemiBold 单行、歌词预览槽位固定 40.5、进度条高 48 轨 4 拇指 4x20、主控制播放
 * 72/跳曲 56/两端 44、底部栏高 44），保证精确对齐，不靠截图目测。用户定制（两版
 * 一致）：标题行右侧只留更多（无曲目收藏，不放爱心；悬浮歌词开关移入更多菜单）；
 * 底部栏左端定时、右端依次 AB/播放列表（歌词钮去掉，入口留点封面/点歌词预览行）；
 * 主控制行两端原随机/循环位放快退 5 秒/快进 30 秒，随机/循环移入更多菜单；
 * 定时图标月亮、AB 加粗文字。歌词以覆盖层 sheet 打开（播放器留在下层），
 * sheet 内无底部栏；横屏左右分栏、横屏无歌词预览行，均按 Sona。
 * 深色模式同布局，颜色走主题令牌。
 */
@Composable
fun NowPlaying(playback: PlaybackViewModel, library: LibraryViewModel, onClose: () -> Unit, onOpenWork: (String) -> Unit, onOpenOnline: () -> Unit) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val state = playbackState.playerState
    val track = state.track ?: return
    val work = library.workOf(track.uri)
    val isOnline = track.uri.startsWith("http")
    var lyrics by rememberSaveable { mutableStateOf(false) }
    var panel by rememberSaveable { mutableStateOf(Panel.NONE) }
    var drag by remember { mutableFloatStateOf(0f) }
    // 拖动进度条时播放键显示波浪转圈（Sona isLoading = 缓冲 || 拖动中）
    var seekDragging by remember { mutableStateOf(false) }
    // 拖动进度条时歌词行跟随手指位置（Sona sliderPositionProvider）
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    val pickSubtitle = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) playback.loadManualSubtitle(it)
    }
    val closeDistance = with(LocalDensity.current) { 120.dp.toPx() }
    // 下滑收起只挂在顶部和封面区域，避免与歌词滚动冲突
    val dismiss = Modifier.pointerInput(Unit) {
        detectVerticalDragGestures(
            onDragEnd = { if (drag > closeDistance) onClose() else drag = 0f },
            onDragCancel = { drag = 0f },
        ) { _, amount -> drag = (drag + amount).coerceAtLeast(0f) }
    }
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    // 默认最小触摸目标（栏按钮改 44 之前读，歌词预览行恢复用，Sona defaultTouchTarget）
    val defaultTouchTarget = LocalMinimumInteractiveComponentSize.current

    Box(Modifier.offset { IntOffset(0, drag.roundToInt()) }.fillMaxSize()) {
        Surface(
            Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } },
            color = MaterialTheme.colorScheme.surface,
        ) {
            // 栏内按钮即自身触摸目标，不让 Material 再撑出 keyline（Sona 同做法）
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides BarButtonSize) {
                Column(
                    Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).navigationBarsPadding()
                        .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Horizontal)),
                ) {
                    val header: @Composable (Modifier) -> Unit = { modifier ->
                        Header(
                            title = (work?.title ?: track.album)?.takeIf { it.isNotBlank() } ?: "正在播放",
                            subtitle = "${playbackState.queue.size.coerceAtLeast(1)} 首",
                            onCollapse = onClose,
                            onEqualizer = { panel = Panel.SOUND },
                            onTitle = if (work != null || isOnline) {
                                { if (isOnline) onOpenOnline() else work?.let { onOpenWork(it.key) } }
                            } else null,
                            modifier = modifier,
                        )
                    }
                    val seekAndTransport: @Composable () -> Unit = {
                        Column {
                            SeekBar(playback, library, onScrub = { scrubMs = it }) { seekDragging = it }
                            Spacer(Modifier.height(SectionGap))
                            Transport(playback, isLoading = state.buffering || seekDragging)
                        }
                    }
                    if (isLandscape) {
                        // Sona 横屏：左顶栏+封面，右标题+进度+主控制（无歌词预览行），底栏在下
                        Row(Modifier.weight(1f).fillMaxWidth()) {
                            Column(Modifier.weight(1f).fillMaxHeight()) {
                                header(dismiss)
                                CoverArea(playback, library, track, Modifier.weight(1f).then(dismiss)) { lyrics = true }
                            }
                            Column(
                                Modifier.weight(1f).fillMaxHeight(),
                                verticalArrangement = Arrangement.Center,
                            ) {
                                TitleRow(library, track) { panel = Panel.OPTIONS }
                                Spacer(Modifier.height(GapAboveSeekBar))
                                seekAndTransport()
                            }
                        }
                    } else {
                        header(dismiss)
                        CoverArea(playback, library, track, Modifier.weight(1f).then(dismiss)) { lyrics = true }
                        TitleRow(library, track) { panel = Panel.OPTIONS }
                        Spacer(Modifier.height(SectionGap))
                        // 歌词预览槽位固定高 40.5，有无歌词都不移位（Sona LyricsPreview）；
                        // 预览行恢复默认最小触摸目标，不用栏按钮的 44（Sona 同做法）
                        if (libraryState.settings.showsLyricsPreview) {
                            CompositionLocalProvider(
                                LocalMinimumInteractiveComponentSize provides defaultTouchTarget,
                            ) {
                                LyricsPreview(playback, track.uri, scrubProvider = { scrubMs }) { lyrics = true }
                            }
                        }
                        Spacer(Modifier.height(GapAboveSeekBar))
                        seekAndTransport()
                        Spacer(Modifier.height(SectionGap - BarEdgeGap))
                    }
                    BottomBar(
                        playback,
                        onQueue = { panel = Panel.QUEUE },
                        onSleep = { panel = Panel.SLEEP },
                    )
                }
            }
        }

        // 歌词覆盖层 sheet（Sona LyricsSheetTransition）：播放器留在下层，
        // 0.24 黑 scrim、圆角 32 随进度收至 0、spring(0.82, MediumLow) 进出都播
        Nav3Back(enabled = lyrics) { lyrics = false }
        LyricsSheetTransition(isOpen = lyrics) { isShown ->
            val showsControls = libraryState.settings.showLyricsPlayerControls
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides BarButtonSize) {
                Column(
                    Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).navigationBarsPadding()
                        .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Horizontal))
                        .padding(bottom = LyricsSheetFootMargin),
                ) {
                    LyricsHeader(library, track, onClose = { lyrics = false }, onMore = { panel = Panel.OPTIONS })
                    Spacer(Modifier.height(16.dp))
                    if (isLandscape && showsControls) {
                        // Sona 横屏歌词页：歌词与进度/主控制并排
                        Row(
                            Modifier.weight(1f).fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.weight(1f).fillMaxHeight()) { LyricsView(playback, library, { scrubMs }, isShown) }
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                Column {
                                    SeekBar(playback, library, onScrub = { scrubMs = it }) { seekDragging = it }
                                    Spacer(Modifier.height(SectionGap))
                                    Transport(playback, isLoading = state.buffering || seekDragging)
                                }
                            }
                        }
                    } else {
                        Box(Modifier.weight(1f).fillMaxWidth()) { LyricsView(playback, library, { scrubMs }, isShown) }
                        if (showsControls) {
                            Spacer(Modifier.height(16.dp))
                            SeekBar(playback, library, onScrub = { scrubMs = it }) { seekDragging = it }
                            Spacer(Modifier.height(SectionGap))
                            Transport(playback, isLoading = state.buffering || seekDragging)
                        }
                    }
                }
            }
        }
    }

    val close = { panel = Panel.NONE }
    when (panel) {
        Panel.NONE -> Unit
        Panel.OPTIONS -> OptionsSheet(
            playback,
            trackUri = track.uri,
            onQueue = { lyrics = false; panel = Panel.QUEUE },
            onSleep = { panel = Panel.SLEEP },
            onOpenWork = if (isOnline) { { close(); onOpenOnline() } }
            else work?.let { item -> { close(); onOpenWork(item.key) } },
            onSound = { panel = Panel.SOUND },
            onInfo = { panel = Panel.INFO },
            onSubtitle = { panel = Panel.SUBTITLE },
            onDismiss = close,
        )
        Panel.SOUND -> SoundSheet(playback, close)
        Panel.SLEEP -> SleepSheet(playback, close)
        Panel.QUEUE -> QueueSheet(playback, library, close)
        Panel.INFO -> AudioInfoSheet(playback, library, close)
        Panel.SUBTITLE -> SubtitleSheet(playback, { pickSubtitle.launch(arrayOf("*/*")) }, close)
    }
}

/** 歌词 sheet 底部留白（Sona LyricsSheetFootMargin，导航栏之上）。 */
private val LyricsSheetFootMargin = 24.dp

/**
 * Sona LyricsSheetTransition：随开关在 1/0 间 spring(0.82, MediumLow)；外层 alpha=进度、黑 scrim
 * 0.24×进度，内层 transformOrigin(0.5,1)、缩放 0.92/0.78→1、alpha 0.2→1、下移高 16%、圆角 32×(1-进度)。
 * 关闭时内容仍然组合并测量、但不放置（Sona keepsReady + placedWhen）：打开即在当前句。
 * [content] 的参数为是否可见，不可见时歌词不逐帧跟随、不让屏幕常亮。
 */
@Composable
private fun LyricsSheetTransition(isOpen: Boolean, content: @Composable (isShown: Boolean) -> Unit) {
    val progress = animateFloatAsState(
        targetValue = if (isOpen) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
        label = "lyricsSheetTransition",
    )
    val isAnimatingIn by remember { derivedStateOf { progress.value > 0.001f } }
    val isVisible = isOpen || isAnimatingIn
    Box(
        Modifier.fillMaxSize()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) { if (isVisible) placeable.place(0, 0) }
            }
            .graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }
            .drawBehind { drawRect(Color.Black.copy(alpha = 0.24f * progress.value.coerceIn(0f, 1f))) }
            // 不让点按穿透到下层播放器：未处理的指针在 Final pass 全部消费
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Final).changes.forEach { it.consume() }
                    }
                }
            },
    ) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    val shown = progress.value.coerceIn(0f, 1f)
                    transformOrigin = TransformOrigin(0.5f, 1f)
                    scaleX = 0.92f + 0.08f * shown
                    scaleY = 0.78f + 0.22f * shown
                    alpha = (0.2f + 0.8f * shown).coerceIn(0f, 1f)
                    translationY = size.height * 0.16f * (1f - shown)
                    shape = RoundedCornerShape(32.dp * (1f - shown))
                    clip = true
                }
                .background(MaterialTheme.colorScheme.surface),
        ) { content(isVisible) }
    }
}

/** PlayerHeaderBar + PlayerHeaderTitle：高 44、状态栏下 10、左右 glyph 对齐 keyline。 */
@Composable
private fun Header(
    title: String,
    subtitle: String,
    onCollapse: () -> Unit,
    onEqualizer: () -> Unit,
    onTitle: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val content = MaterialTheme.colorScheme.onBackground
    Row(
        modifier.fillMaxWidth().padding(start = GlyphRowPadding, top = BarEdgeGap, end = GlyphRowPadding)
            .height(BarButtonSize),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarButton(Icons.Rounded.KeyboardArrowDown, "收起", content, onClick = onCollapse)
        Column(
            Modifier.weight(1f).padding(start = 4.dp)
                .clickable(enabled = onTitle != null) { onTitle?.invoke() },
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
                ),
                color = content, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium,
                ),
                color = content.copy(alpha = SECONDARY_ALPHA),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        // Sona 顶栏右上同款：Icons.Rounded.Equalizer（三条竖滑杆），原为 GraphicEq（声波条）
        BarButton(Icons.Rounded.Equalizer, "声场与音量", content, onClick = onEqualizer)
    }
}

/** PlayerBarButton：44 触摸目标、22 图标、无底色，按压形变 pill→8dp。 */
@Composable
private fun BarButton(icon: ImageVector, label: String, color: Color, iconSize: Dp = BarIconSize, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(
            shape = CircleShape, pressedShape = RoundedCornerShape(PressedCornerRadius),
        ),
        colors = IconButtonColors(Color.Transparent, color, Color.Transparent, color.copy(alpha = 0.38f)),
        modifier = Modifier.size(BarButtonSize),
    ) { Icon(icon, label, Modifier.size(iconSize)) }
}

/**
 * 封面：min(宽-48, 高-32) 方形、圆角 20、居中（Thumbnail 规格）。
 * Sona 是 ViewPager2 队列封面 pager：跟手滑动、松手按速度/过半吸附到相邻页，
 * 落定的页即要播的曲目；点按开歌词、无涟漩。这里用官方 HorizontalPager 同行为
 * 重写（carousel 遮罩/视差未移植，拖动时相邻封面直接滑入）。外部切歌（按钮/
 * 播完/通知）时 pager 跟随：相邻一页 300ms 滑动（COVER_SLIDE_DURATION_MILLIS），
 * 跳多页直接落位。视频画面保持原逻辑，不进 pager。
 */
@Composable
private fun CoverArea(
    playback: PlaybackViewModel,
    library: LibraryViewModel,
    track: Track,
    modifier: Modifier,
    onTap: () -> Unit,
) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val queue = playbackState.queue
    val index = playbackState.playerState.queueIndex
    BoxWithConstraints(modifier.fillMaxWidth(), Alignment.Center) {
        val size = min(maxWidth - Keyline * 2, maxHeight - ArtworkMinGap * 2).coerceAtLeast(0.dp)
        if (playbackState.hasVideo) {
            VideoFrame(playbackState.player, Modifier.width(size).aspectRatio(16f / 9f))
        } else {
            val pageCount = queue.size.coerceAtLeast(1)
            val pagerState = rememberPagerState(
                initialPage = index.coerceIn(0, pageCount - 1),
            ) { pageCount }
            val currentIndex by rememberUpdatedState(index)
            val currentQueue by rememberUpdatedState(queue)
            // 程序驱动的翻页（跟随外部切歌）不回头触发播放
            var programmatic by remember { mutableStateOf(false) }
            LaunchedEffect(index, pageCount) {
                val target = index.coerceIn(0, pageCount - 1)
                if (!pagerState.isScrollInProgress && pagerState.settledPage != target) {
                    programmatic = true
                    try {
                        if (abs(target - pagerState.settledPage) > 1) pagerState.scrollToPage(target)
                        else pagerState.animateScrollToPage(target, animationSpec = tween(300))
                    } finally {
                        programmatic = false
                    }
                }
            }
            LaunchedEffect(pagerState) {
                snapshotFlow { pagerState.settledPage }.collect { page ->
                    if (!programmatic && page != currentIndex && page in currentQueue.indices) {
                        playback.playQueueItem(page)
                    }
                }
            }
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier.size(size),
            ) { page ->
                Cover(
                    library.coverOf(queue.getOrNull(page) ?: track.uri),
                    Modifier.fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClickLabel = "显示歌词",
                            onClick = onTap,
                        ),
                    corner = ArtworkCorner,
                )
            }
        }
    }
}

/** 标题行：左 24 右 13（更多图标右缘对齐 Keyline）、标题 titleLarge SemiBold 单行、声优 15/20 Medium alpha 0.72，均跑马灯两端 16 渐隐，声优行尾留 12 空隙。 */
@Composable
private fun TitleRow(library: LibraryViewModel, track: Track, onMore: () -> Unit) {
    val work = library.workOf(track.uri)
    val voices = work?.voices?.joinToString("、")?.takeIf { it.isNotEmpty() }
        ?: work?.circle ?: track.artist.orEmpty()
    val content = MaterialTheme.colorScheme.onBackground
    Row(
        Modifier.fillMaxWidth().padding(start = Keyline, end = GlyphRowPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Crossfade(targetState = track.title, label = "title") { title ->
                FadingMarquee(
                    text = title,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = content,
                    modifier = Modifier.fillMaxWidth().copyable(title),
                )
            }
            Spacer(Modifier.height(2.dp))
            FadingMarquee(
                text = voices,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium,
                ),
                color = content.copy(alpha = SECONDARY_ALPHA),
                endGap = 12.dp,
                modifier = Modifier.fillMaxWidth().copyable(voices),
            )
        }
        Spacer(Modifier.width(12.dp))
        // 截图此处是爱心与更多；asplayer 无曲目收藏，只留更多，悬浮歌词开关在更多菜单里
        BarButton(Icons.Rounded.MoreVert, "更多", content, onClick = onMore)
    }
}

/**
 * SonaMarquee 同行为重写：单行放不下时按 basicMarquee 的速度/停顿/间距/遍数
 * 滚动（MarqueeDefaults），两端 16dp 渐隐（末端常渐隐，始端随滑出渐隐、
 * 副本归位时渐回）；放得下时静态显示。长按复制由外层 copyable 挂。
 */
@Composable
private fun FadingMarquee(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    endGap: Dp = 0.dp,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.clipToBounds()) {
        val endGapPx = with(density) { endGap.roundToPx() }
        val textWidthPx = remember(text, style, density) {
            measurer.measure(text, style, maxLines = 1, softWrap = false).size.width
        }
        val contentWidthPx = textWidthPx + endGapPx
        val widthPx = constraints.maxWidth
        val distance = if (contentWidthPx > widthPx) {
            contentWidthPx + with(density) { MarqueeDefaults.Spacing.run { calculateSpacing(contentWidthPx, widthPx) } }
        } else 0
        val offset = remember { Animatable(0f) }
        LaunchedEffect(distance, text) {
            offset.snapTo(0f)
            if (distance == 0) return@LaunchedEffect
            val pxPerMilli = with(density) { MarqueeDefaults.Velocity.toPx() } / 1000f
            try {
                offset.animateTo(
                    distance.toFloat(),
                    repeatable(
                        iterations = MarqueeDefaults.Iterations,
                        animation = tween(
                            durationMillis = ceil(distance / pxPerMilli).toInt(),
                            delayMillis = MarqueeDefaults.RepeatDelayMillis,
                            easing = LinearEasing,
                        ),
                    ),
                )
            } finally {
                offset.snapTo(0f)
            }
        }
        val fadePx = with(density) { 16.dp.toPx() }
        Box(
            Modifier.fillMaxWidth()
                .graphicsLayer {
                    compositingStrategy =
                        if (distance > 0) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                }
                .drawWithContent {
                    drawContent()
                    if (distance == 0 || size.width <= 0f) return@drawWithContent
                    val fade = fadePx.coerceAtMost(size.width / 2)
                    val leaving = (minOf(offset.value, distance - offset.value) / fade).coerceIn(0f, 1f)
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0f to Color.Black.copy(alpha = 1f - leaving),
                            fade / size.width to Color.Black,
                            1f - fade / size.width to Color.Black,
                            1f to Color.Transparent,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                },
        ) {
            val line: @Composable (Int) -> Unit = { shift ->
                Text(
                    text,
                    style = style,
                    color = color,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier
                        .wrapContentWidth(Alignment.Start, unbounded = true)
                        .requiredWidth(with(density) { contentWidthPx.toDp() })
                        .graphicsLayer { translationX = shift - offset.value },
                )
            }
            line(0)
            if (distance > 0) line(distance)
        }
    }
}

/** 歌词预览字号（Sona LYRICS_PREVIEW_TEXT_SIZE）。 */
private const val PREVIEW_TEXT_SIZE = 15f

/** 预览行高倍数（Sona LYRICS_PREVIEW_LINE_HEIGHT）：行高 20.25，槽位 40.5。 */
private const val PREVIEW_LINE_HEIGHT = 1.35f

/** 状态文案/未唱行相对标题的安静程度（Sona LYRICS_PREVIEW_ALPHA）。 */
private const val PREVIEW_ALPHA = 0.56f

/** 歌词文本内缩（Sona LyricsTextInset）：预览行外框在 keyline 内 8，文字再内缩 16 落回 keyline。 */
private val LyricsTextInset = 16.dp

/** 长句滑过 keyline 时的边缘渐隐宽（Sona LyricsPreviewEdgeFade）。 */
private val PreviewEdgeFade = 16.dp

/** 预览换行滑动（Sona LyricsScrollAnimationSpec）：700ms CubicBezier(0.2,0,0,1)。 */
private val PreviewScrollSpec = tween<Float>(700, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f))

/** 预览行的一步：唱一行，或停顿呼吸点（Sona LyricsStep）。 */
internal sealed interface PreviewStep {
    val startMs: Long
    data class Line(val line: ISyncedLine) : PreviewStep {
        override val startMs: Long get() = line.start.toLong()
    }
    data class Pause(override val startMs: Long, val endMs: Long, val isRightAligned: Boolean = false) : PreviewStep
}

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

/** Sona SyncedLyrics.steps()：首行前/句间间隔 >5s 插入呼吸点步，其余每行一步。 */
internal fun previewSteps(cues: List<Cue>): List<PreviewStep> = buildList {
    var previousEnd = 0L
    for (line in cuesToSyncedLyrics(cues).lines) {
        if (line.start - previousEnd > LYRICS_PAUSE_MIN_MS) {
            // Sona isRightAligned：RTL 文本靠右，行本身设为 End 时反过来
            val rtl = isRtlText(line.lineText())
            val rightAligned = if ((line as? KaraokeLine)?.alignment == KaraokeAlignment.End) !rtl else rtl
            add(PreviewStep.Pause(previousEnd, line.start.toLong(), isRightAligned = rightAligned))
        }
        add(PreviewStep.Line(line))
        previousEnd = maxOf(previousEnd, line.end.toLong())
    }
}

/**
 * 标题下歌词预览行（Sona LyricsPreview 同规格重写）：槽位固定高 40.5
 * （行高 20.25 + 上下各半行渐隐），有无歌词布局都不移位；整行可点开歌词页
 * （横向边距 8、按压形变 pill→8dp + 涟漪），文字左缘落 24 keyline、15sp Bold。
 * 读取中微光占位、无歌词「暂无歌词」bodyLarge alpha 0.56、前奏/长停顿呼吸点、
 * 短停顿上一句转暗、换行 700ms 滑动渐隐、长句随进度横滑 + 两端 16 渐隐。
 * 带逐字时间的行逐字填充，无逐字时间的行整行点亮（Sona 同此）；翻译行不显示（同 Sona 预览）。
 */
@Composable
private fun LyricsPreview(playback: PlaybackViewModel, trackUri: String, scrubProvider: () -> Long?, onOpen: () -> Unit) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val lineHeight = with(LocalDensity.current) { (PREVIEW_TEXT_SIZE * PREVIEW_LINE_HEIGHT).sp.toDp() }
    val fadeHeight = lineHeight / 2
    val content = MaterialTheme.colorScheme.onBackground
    val interaction = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxWidth()
            .padding(horizontal = Keyline - LyricsTextInset)
            .height(lineHeight + fadeHeight * 2)
            .pressMorphingClip(interaction)
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                onClickLabel = "显示歌词",
                onClick = onOpen,
            ),
    ) {
        when (playbackState.subtitleState) {
            SubtitleState.LOADING -> Box(Modifier.fillMaxWidth().padding(horizontal = LyricsTextInset)) {
                ShimmerPlaceholder(trackUri)
            }
            SubtitleState.NONE -> Text(
                "暂无歌词",
                style = MaterialTheme.typography.bodyLarge,
                color = content.copy(alpha = PREVIEW_ALPHA),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = LyricsTextInset),
            )
            SubtitleState.PLAIN -> Text(
                // 纯文本：第一行静态显示、alpha 0.56、单行省略（Sona LyricsPreview 纯文本分支）
                playbackState.plainLines.firstOrNull { it.isNotBlank() }.orEmpty(),
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontSize = PREVIEW_TEXT_SIZE.sp,
                    lineHeight = androidx.compose.ui.unit.TextUnit.Unspecified,
                    letterSpacing = 0.sp,
                    fontWeight = FontWeight.Bold,
                    textMotion = TextMotion.Animated,
                ),
                color = content.copy(alpha = PREVIEW_ALPHA),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = LyricsTextInset),
            )
            SubtitleState.READY -> PreviewLines(playback, lineHeight, fadeHeight, content, scrubProvider)
        }
    }
}

/** 按压形变裁剪（Sona pressMorphingClip）：静止 pill、按住收至 8dp 圆角。 */
@Composable
private fun Modifier.pressMorphingClip(interaction: MutableInteractionSource): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val fraction by animateFloatAsState(
        if (pressed) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "pressMorph",
    )
    return clip(object : Shape {
        override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
            val radius = lerp(size.minDimension / 2f, with(density) { PressedCornerRadius.toPx() }, fraction)
            return Outline.Rounded(RoundRect(size.toRect(), CornerRadius(radius)))
        }
    })
}

/**
 * 读取中微光占位（Sona TextPlaceholder + ShimmerHost + shimmer 遮罩）：占位条
 * 高 16、纵向 padding 4、宽随机 25%–75%、onSurface 不透明，纵向渐隐遮罩；
 * 微光是遮罩而非叠色：底 alpha 0x4C/255、高光不透明，1000ms 一扫、倾斜 20°，
 * 系统关动画时静止在边缘（内容保持变暗）。歌词页六行占位共用。
 */
@Composable
internal fun ShimmerPlaceholder(key: Any) {
    val widthFraction = remember(key) { 0.25f + Random.nextFloat() * 0.5f }
    val animates = ValueAnimator.areAnimatorsEnabled()
    val transition = rememberInfiniteTransition(label = "shimmer")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmerProgress",
    )
    Box(
        Modifier.padding(vertical = 4.dp).height(16.dp).fillMaxWidth(widthFraction)
            .graphicsLayer { alpha = 0.99f }
            .drawWithContent {
                drawContent()
                // ShimmerHost 纵向渐隐
                drawRect(
                    brush = Brush.verticalGradient(listOf(Color.Black, Color.Transparent)),
                    blendMode = BlendMode.DstIn,
                )
                // shimmer 遮罩：倾斜高光带扫过，静止时停在边缘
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
            }
            .clip(RoundedCornerShape(0.dp))
            .background(MaterialTheme.colorScheme.onSurface),
    )
}

/** 预览行三行窗口：当前步与前后步，700ms 滑动、alpha 随距离衰减、上下半行渐隐。 */
@Composable
private fun PreviewLines(playback: PlaybackViewModel, lineHeight: Dp, fadeHeight: Dp, content: Color, scrubProvider: () -> Long?) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val steps = remember(playbackState.cues) { previewSteps(playbackState.cues) }
    if (steps.isEmpty()) {
        // 字幕全为空行时与无歌词同表现，不留空白槽位（Sona entries 空走 not found）
        Text(
            "暂无歌词",
            style = MaterialTheme.typography.bodyLarge,
            color = content.copy(alpha = PREVIEW_ALPHA),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(horizontal = LyricsTextInset),
        )
        return
    }
    // 歌词位置时钟逐帧推进（Sona LyricsPlaybackClock）：逐字填充/长句横滑/呼吸点不跳步，
    // 拖进度时时钟跟随手指位置
    val positionMs = rememberLyricsPlaybackPosition(playback::playhead, scrubProvider)
    val latestOffset = rememberUpdatedState(playbackState.lyricOffset)
    // 给歌词库组件的位置提供者：延迟读时钟位置，不逐帧重组整行（Sona syncPositionMs 同结构）
    val syncProvider: () -> Int = remember(positionMs) {
        { (positionMs.value + latestOffset.value).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt() }
    }
    val stepIndex by remember(steps) {
        derivedStateOf { steps.indexOfLast { it.startMs <= syncProvider() }.coerceAtLeast(0) }
    }
    val scrolled = remember(steps) { Animatable(stepIndex.toFloat()) }
    LaunchedEffect(scrolled) {
        snapshotFlow { stepIndex }.collectLatest { target ->
            val distance = target - scrolled.value
            when {
                // 系统关动画时直接落位（Sona SonaEffects.shouldAnimate）
                !ValueAnimator.areAnimatorsEnabled() -> scrolled.snapTo(target.toFloat())
                // 跳远了（seek）：先落到目标旁一格，只滑一行（Sona 同做法）
                abs(distance) > 1.5f -> {
                    scrolled.snapTo(target - sign(distance))
                    scrolled.animateTo(target.toFloat(), PreviewScrollSpec)
                }
                else -> scrolled.animateTo(target.toFloat(), PreviewScrollSpec)
            }
        }
    }
    val lineHeightPx = with(LocalDensity.current) { lineHeight.toPx() }
    val textStyle = MaterialTheme.typography.headlineMedium.copy(
        fontSize = PREVIEW_TEXT_SIZE.sp,
        lineHeight = androidx.compose.ui.unit.TextUnit.Unspecified,
        letterSpacing = 0.sp,
        fontWeight = FontWeight.Bold,
        textMotion = TextMotion.Animated,
    )
    val layoutDirection = if (steps.filterIsInstance<PreviewStep.Line>().firstOrNull()?.let { isRtlText(it.line.lineText()) } == true) {
        LayoutDirection.Rtl
    } else {
        LocalLayoutDirection.current
    }
    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
    Box(Modifier.fillMaxSize().clipToBounds().smoothFadingEdge(fadeHeight)) {
        for (index in (stepIndex - 1).coerceAtLeast(0)..(stepIndex + 1).coerceAtMost(steps.lastIndex)) {
            key(index) {
                val rowModifier = Modifier.fillMaxWidth().height(lineHeight)
                    .offset(y = fadeHeight)
                    .graphicsLayer {
                        val distance = index - scrolled.value
                        translationY = distance * lineHeightPx
                        alpha = (1f - abs(distance)).coerceIn(0f, 1f)
                    }
                when (val step = steps[index]) {
                    is PreviewStep.Pause -> Box(
                        contentAlignment = if (step.isRightAligned) AbsoluteAlignment.CenterRight else AbsoluteAlignment.CenterLeft,
                        modifier = rowModifier.padding(horizontal = LyricsTextInset),
                    ) {
                        KaraokeBreathingDots(
                            alignment = if (step.isRightAligned) KaraokeAlignment.End else KaraokeAlignment.Start,
                            startTimeMs = step.startMs.toInt(),
                            endTimeMs = step.endMs.toInt(),
                            currentTimeProvider = syncProvider,
                            defaults = remember(content) {
                                KaraokeBreathingDotsDefaults(size = 8.dp, margin = 6.dp, breathingDotsColor = content)
                            },
                            lineHeight = lineHeight,
                        )
                    }
                    is PreviewStep.Line -> PreviewLine(step.line, syncProvider, textStyle, content, rowModifier)
                }
            }
        }
    }
    }
}

/**
 * 一行预览：用歌词库 KaraokeLineText 绘制（逐字行逐字填充；整行计时行开始即点亮，
 * 唱完转暗 Crossfade，同 Sona 预览 asPreviewLine）；长句随演唱进度横滑、
 * keyline 内裁剪两端渐隐。库组件自带 16dp 文本内缩，行外框在 keyline 内 8，
 * 文字落回 keyline。
 */
@Composable
private fun PreviewLine(
    line: ISyncedLine,
    syncProvider: () -> Int,
    style: TextStyle,
    content: Color,
    modifier: Modifier,
) {
    val text = line.lineText()
    val previewLine = remember(line) {
        when (line) {
            is KaraokeLine -> KaraokeLine.MainKaraokeLine(
                syllables = line.syllables.map {
                    KaraokeSyllable(content = it.content, start = it.start, end = it.end)
                },
                translation = null,
                alignment = line.alignment,
                start = line.start,
                end = line.end,
            )
            else -> KaraokeLine.MainKaraokeLine(
                syllables = listOf(KaraokeSyllable(content = text, start = line.start, end = line.start + 1)),
                translation = null,
                // Sona asPreviewLine：整行计时行恒 Start，RTL 靠外层 layoutDirection 翻转
                alignment = KaraokeAlignment.Start,
                start = line.start,
                end = line.end,
            )
        }
    }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val towardsStart = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1f else -1f
    BoxWithConstraints(modifier.clipToBounds(), contentAlignment = Alignment.CenterStart) {
        val textWidthPx = remember(line, style, density) {
            measurer.measure(text, style, maxLines = 1, softWrap = false).size.width
        }
        val rowWidthPx = constraints.maxWidth
        val overflowPx = (with(density) { (LyricsTextInset * 2 + 8.dp).roundToPx() } + textWidthPx - rowWidthPx)
            .coerceAtLeast(0)
        // 长句横滑与唱完判定延迟读位置（Sona slidPx lambda + derivedStateOf），不逐帧重组
        val slidPx = {
            val duration = (line.end - line.start).coerceAtLeast(1)
            overflowPx * ((syncProvider() - line.start).toFloat() / duration).coerceIn(0f, 1f)
        }
        val isOver by remember(line) { derivedStateOf { syncProvider() >= line.end } }
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier.fillMaxSize()
                .then(if (overflowPx > 0) Modifier.withinKeylines(slidPx, overflowPx.toFloat()) else Modifier),
        ) {
            Crossfade(targetState = isOver, label = "previewLineOver") { over ->
                KaraokeLineText(
                    line = previewLine,
                    currentTimeProvider = if (over) ({ line.start - 1 }) else syncProvider,
                    normalLineTextStyle = style,
                    activeColor = content,
                    showTranslation = false,
                    showPhonetic = false,
                    textMeasurer = measurer,
                    modifier = Modifier
                        .wrapContentWidth(Alignment.Start, unbounded = true)
                        .requiredWidth(with(density) { (rowWidthPx + overflowPx).toDp() })
                        .wrapContentHeight(unbounded = true)
                        .graphicsLayer { if (overflowPx > 0) translationX = towardsStart * slidPx() },
                )
            }
        }
    }
}

/** 只在 keyline 内绘制，文本越过哪端哪端渐隐 16（Sona withinKeylines，左到右文本）。 */
private fun Modifier.withinKeylines(slidPx: () -> Float, overflowPx: Float): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            val insetPx = LyricsTextInset.toPx()
            val width = (size.width - insetPx * 2).coerceAtLeast(1f)
            val fadePx = PreviewEdgeFade.toPx()
            val slid = slidPx()
            val before = (minOf(fadePx, slid) / width).coerceIn(0f, 0.5f)
            val after = (minOf(fadePx, overflowPx - slid) / width).coerceIn(0f, 0.5f)
            val (leftFade, rightFade) = if (layoutDirection == LayoutDirection.Rtl) after to before else before to after
            clipRect(left = insetPx, right = size.width - insetPx) { this@drawWithContent.drawContent() }
            drawRect(
                brush = Brush.horizontalGradient(
                    0f to (if (leftFade > 0f) Color.Transparent else Color.Black),
                    leftFade to Color.Black,
                    1f - rightFade to Color.Black,
                    1f to (if (rightFade > 0f) Color.Transparent else Color.Black),
                    startX = insetPx,
                    endX = size.width - insetPx,
                ),
                topLeft = Offset(insetPx, 0f),
                size = Size(width, size.height),
                blendMode = BlendMode.DstIn,
            )
        }

/** 上下渐隐（Sona smoothFadingEdge）：半行高内六档渐变。 */
private fun Modifier.smoothFadingEdge(vertical: Dp): Modifier =
    graphicsLayer(alpha = 0.99f).drawWithContent {
        drawContent()
        val fadePx = vertical.toPx()
        drawRect(
            brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color.Transparent,
                    0.3f to Color.Black.copy(alpha = 0.15f),
                    0.5f to Color.Black.copy(alpha = 0.4f),
                    0.7f to Color.Black.copy(alpha = 0.7f),
                    0.85f to Color.Black.copy(alpha = 0.9f),
                    1.0f to Color.Black,
                ),
                startY = 0f,
                endY = fadePx,
            ),
            blendMode = BlendMode.DstIn,
        )
        drawRect(
            brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color.Black,
                    0.15f to Color.Black.copy(alpha = 0.9f),
                    0.3f to Color.Black.copy(alpha = 0.7f),
                    0.5f to Color.Black.copy(alpha = 0.4f),
                    0.7f to Color.Black.copy(alpha = 0.15f),
                    1.0f to Color.Transparent,
                ),
                startY = size.height - fadePx,
                endY = size.height,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

/**
 * DefaultSeekBar：滑杆高 48、左右 24；时间在拇指下方 8（距滑杆顶 42），
 * 12/16 Medium tnum，右端 alpha 0.72、点按切换剩余/总时长（− 号），
 * 模式持久化到设置（Sona showsTotalDuration 同为持久化设置）。
 */
@Composable
private fun SeekBar(playback: PlaybackViewModel, library: LibraryViewModel, onScrub: (Long?) -> Unit = {}, onDragging: (Boolean) -> Unit) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val state = playbackState.playerState
    var dragging by remember { mutableStateOf<Float?>(null) }
    // seek 落定保持（Sona 同机制）：松手后保留目标位置，直到播放位置追上（容差 1500ms）
    var settling by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(settling, state.positionMs) {
        val target = settling
        if (target != null && abs(state.positionMs - target) <= 1500L) {
            settling = null
            onScrub(null)
        }
    }
    val showsTotal = libraryState.settings.showsTotalDuration
    val duration = state.durationMs.coerceAtLeast(1)
    val fraction = dragging ?: settling?.let { (it.toFloat() / duration).coerceIn(0f, 1f) }
        ?: (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)
    val shown = (fraction * state.durationMs).toLong()
    val content = MaterialTheme.colorScheme.onBackground
    val timeStyle = MaterialTheme.typography.labelMedium.copy(
        fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium,
        fontFeatureSettings = "tnum",
    )
    Box(Modifier.fillMaxWidth()) {
        ValueSlider(
            fraction,
            "播放进度",
            Modifier.fillMaxWidth().padding(horizontal = Keyline).height(SeekBarHeight),
            wavy = state.playing && dragging == null,
            sona = true,
            activeColor = MaterialTheme.colorScheme.secondary,
            onChange = { dragging = it; settling = null; onDragging(true); onScrub((it * duration).toLong()) },
            onFinished = {
                onDragging(false)
                dragging?.let {
                    if (playbackState.playerState.durationMs > 0) {
                        val target = (it * playbackState.playerState.durationMs).toLong()
                        settling = target
                        onScrub(target)
                        playback.seekTo(target)
                    } else {
                        onScrub(null)
                    }
                } ?: onScrub(null)
                dragging = null
            },
        )
        Row(
            Modifier.fillMaxWidth()
                .padding(top = (SeekBarHeight + SeekThumbHeight) / 2 + 8.dp)
                .padding(horizontal = Keyline),
        ) {
            Text(TextRules.time(shown), style = timeStyle, color = content, maxLines = 1)
            Spacer(Modifier.weight(1f))
            if (state.durationMs > 0) {
                // 按压区外扩 6dp 不占位、8dp 圆角裁剪涟漪（Sona PlayerTimes 同规格）
                Text(
                    if (showsTotal) TextRules.time(state.durationMs)
                    else "−" + TextRules.time(state.durationMs - shown),
                    style = timeStyle,
                    color = content.copy(alpha = SECONDARY_ALPHA),
                    maxLines = 1,
                    modifier = Modifier
                        .layout { measurable, constraints ->
                            val outset = 6.dp.roundToPx()
                            val placeable = measurable.measure(
                                constraints.copy(
                                    maxWidth = constraints.maxWidth + outset * 2,
                                    maxHeight = constraints.maxHeight + outset * 2,
                                ),
                            )
                            layout(
                                (placeable.width - outset * 2).coerceAtLeast(0),
                                (placeable.height - outset * 2).coerceAtLeast(0),
                            ) { placeable.place(-outset, -outset) }
                        }
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(
                            onClickLabel = if (showsTotal) "显示剩余时间" else "显示总时长",
                        ) { library.updateSettings { it.copy(showsTotalDuration = !showsTotal) } }
                        .padding(6.dp),
                )
            }
        }
    }
}

/**
 * DefaultTransportControls + PlayerTransport：五钮同属 ButtonGroup（按压变宽 0.12、邻钮让位），
 * 间距 transportGap 公式；播放键 72/图标 32、secondary 底，暂停时转 secondaryContainer 并动画过渡；
 * 上一/下一 56/28 无底色；两端原随机/循环位（44/22）按用户要求放快退/快进
 * （官方带秒数图标 Replay5 / Forward30，行为 -5s/+30s），随机/循环移入更多菜单。
 */
@Composable
private fun Transport(playback: PlaybackViewModel, isLoading: Boolean) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val state = playbackState.playerState
    val haptic = LocalHapticFeedback.current
    BoxWithConstraints(
        Modifier.fillMaxWidth().padding(horizontal = Keyline).height(PlayButtonSize),
        contentAlignment = Alignment.Center,
    ) {
        val gap = ((maxWidth - BarButtonSize * 2 - SkipButtonSize * 2 - PlayButtonSize) / 4)
            .coerceIn(0.dp, 32.dp)
        ButtonGroup(
            overflowIndicator = {},
            expandedRatio = PRESSED_EXPANDED_RATIO,
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            groupButton(Icons.Rounded.Replay5, "后退 $SKIP_BACK 秒", BarButtonSize, BarIconSize) {
                playback.skip(-SKIP_BACK)
            }
            groupButton(Icons.Rounded.SkipPrevious, "上一曲", SkipButtonSize, SkipIconSize) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                playback.previous()
            }
            customItem(
                buttonGroupContent = {
                    val source = remember { MutableInteractionSource() }
                    val scheme = MaterialTheme.colorScheme
                    val paused = !state.playing
                    val container by animateColorAsState(
                        if (paused) scheme.secondaryContainer else scheme.secondary,
                        MaterialTheme.motionScheme.defaultEffectsSpec(), label = "playContainer",
                    )
                    val content by animateColorAsState(
                        if (paused) scheme.onSecondaryContainer else scheme.onSecondary,
                        MaterialTheme.motionScheme.defaultEffectsSpec(), label = "playContent",
                    )
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            playback.toggle()
                        },
                        shapes = IconButtonDefaults.shapes(
                            shape = CircleShape,
                            pressedShape = RoundedCornerShape(PressedCornerRadius),
                        ),
                        colors = IconButtonColors(container, content, container, content.copy(alpha = 0.38f)),
                        interactionSource = source,
                        modifier = Modifier.animateWidth(source).size(PlayButtonSize),
                    ) {
                        // Sona PlayerTransport：加载中键内 32 波浪转圈；播完显示重播（点按从头播）
                        if (isLoading) {
                            CircularWavyProgressIndicator(Modifier.size(PlayIconSize), color = content)
                        } else {
                            Icon(
                                when {
                                    state.ended -> Icons.Rounded.Replay
                                    state.playing -> Icons.Rounded.Pause
                                    else -> Icons.Rounded.PlayArrow
                                },
                                when {
                                    state.ended -> "重播"
                                    state.playing -> "暂停"
                                    else -> "播放"
                                },
                                Modifier.size(PlayIconSize),
                            )
                        }
                    }
                },
                menuContent = {},
            )
            groupButton(Icons.Rounded.SkipNext, "下一曲", SkipButtonSize, SkipIconSize) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                playback.next()
            }
            groupButton(Icons.Rounded.Forward30, "前进 $SKIP_FORWARD 秒", BarButtonSize, BarIconSize) {
                playback.skip(SKIP_FORWARD)
            }
        }
    }
}

/** ButtonGroup 内的无底色图标钮（playerButton）：按压 pill→8dp、变宽。 */
private fun ButtonGroupScope.groupButton(
    icon: ImageVector,
    label: String,
    size: Dp,
    iconSize: Dp,
    onClick: () -> Unit,
) = customItem(
    buttonGroupContent = {
        val source = remember { MutableInteractionSource() }
        val content = MaterialTheme.colorScheme.onBackground
        IconButton(
            onClick = onClick,
            shapes = IconButtonDefaults.shapes(
                shape = CircleShape, pressedShape = RoundedCornerShape(PressedCornerRadius),
            ),
            colors = IconButtonColors(Color.Transparent, content, Color.Transparent, content.copy(alpha = 0.38f)),
            interactionSource = source,
            modifier = Modifier.animateWidth(source).size(size),
        ) { Icon(icon, label, Modifier.size(iconSize)) }
    },
    menuContent = {},
)

/** ButtonGroup 内的文字开关钮（AB）：与原开关钮同形状/激活色，内容为加粗文字。 */
private fun ButtonGroupScope.groupTextToggle(
    checked: Boolean,
    text: String,
    label: String,
    size: Dp,
    onClick: () -> Unit,
) = customItem(
    buttonGroupContent = {
        val source = remember { MutableInteractionSource() }
        val scheme = MaterialTheme.colorScheme
        IconToggleButton(
            checked = checked,
            onCheckedChange = { onClick() },
            shapes = IconButtonDefaults.toggleableShapes(
                shape = CircleShape,
                pressedShape = RoundedCornerShape(PressedCornerRadius),
                checkedShape = RoundedCornerShape(ActiveCornerRadius),
            ),
            colors = IconToggleButtonColors(
                containerColor = Color.Transparent,
                contentColor = scheme.onBackground,
                disabledContainerColor = Color.Transparent,
                disabledContentColor = scheme.onBackground.copy(alpha = 0.38f),
                checkedContainerColor = scheme.secondaryContainer,
                checkedContentColor = scheme.onSecondaryContainer,
            ),
            interactionSource = source,
            modifier = Modifier.animateWidth(source).size(size)
                .semantics { contentDescription = label },
        ) {
            Text(
                text,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
        }
    },
    menuContent = {},
)

/**
 * 底部栏：高 44、上下 10、左右内边距 24（Sona DefaultQueueBar 按按钮外框对齐
 * Keyline；顶栏/标题行才按 glyph 对齐）；
 * 左端定时（月亮图标，运行中显示剩余时间文字钮 13 SemiBold tnum、内边距 12、激活态），
 * 右端依次 AB、播放列表（组内间距 8；歌词钮已去掉，入口留点封面/点当前歌词预览）。
 */
@Composable
private fun BottomBar(
    playback: PlaybackViewModel,
    onQueue: () -> Unit,
    onSleep: () -> Unit,
) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val sleep by PlaybackBus.sleep.collectAsStateWithLifecycle()
    val loop by PlaybackBus.abLoop.collectAsStateWithLifecycle()
    val content = MaterialTheme.colorScheme.onBackground
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Keyline, vertical = BarEdgeGap).height(BarButtonSize),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 读取进度使剩余时间随界面刷新
        playbackState.playerState.positionMs
        val current = sleep
        if (current is SleepMode.After) {
            val source = remember { MutableInteractionSource() }
            val scheme = MaterialTheme.colorScheme
            ToggleButton(
                checked = true,
                onCheckedChange = { onSleep() },
                shapes = androidx.compose.material3.ToggleButtonShapes(
                    shape = CircleShape,
                    pressedShape = RoundedCornerShape(PressedCornerRadius),
                    checkedShape = RoundedCornerShape(ActiveCornerRadius),
                ),
                colors = ToggleButtonColors(
                    containerColor = Color.Transparent,
                    contentColor = content,
                    disabledContainerColor = Color.Transparent,
                    disabledContentColor = content.copy(alpha = 0.38f),
                    checkedContainerColor = scheme.secondaryContainer,
                    checkedContentColor = scheme.onSecondaryContainer,
                ),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
                interactionSource = source,
                modifier = Modifier.height(BarButtonSize)
                    .semantics { contentDescription = "定时关闭" },
            ) {
                Text(
                    TextRules.time(current.deadlineElapsedMs - SystemClock.elapsedRealtime()),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    maxLines = 1,
                )
            }
        } else {
            // 定时图标用月亮（DarkMode），与截图一致；激活态 secondaryContainer 方角
            val source = remember { MutableInteractionSource() }
            val scheme = MaterialTheme.colorScheme
            IconToggleButton(
                checked = current != SleepMode.Off,
                onCheckedChange = { onSleep() },
                shapes = IconButtonDefaults.toggleableShapes(
                    shape = CircleShape,
                    pressedShape = RoundedCornerShape(PressedCornerRadius),
                    checkedShape = RoundedCornerShape(ActiveCornerRadius),
                ),
                colors = IconToggleButtonColors(
                    containerColor = Color.Transparent,
                    contentColor = content,
                    disabledContainerColor = Color.Transparent,
                    disabledContentColor = content.copy(alpha = 0.38f),
                    checkedContainerColor = scheme.secondaryContainer,
                    checkedContentColor = scheme.onSecondaryContainer,
                ),
                interactionSource = source,
                modifier = Modifier.size(BarButtonSize),
            ) { Icon(Icons.Rounded.DarkMode, "定时关闭", Modifier.size(BarIconSize)) }
        }
        Spacer(Modifier.weight(1f))
        ButtonGroup(
            overflowIndicator = {},
            expandedRatio = PRESSED_EXPANDED_RATIO,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // AB 还原旧正式版文字钮（v2.0.368 前 stable：Text "AB"/设了起点未设终点 "A–"，
            // titleSmall 14sp）；按用户「还原加粗」字重用 Bold。设了起点即激活态，
            // 依次点按设起点、设终点、清除
            groupTextToggle(
                checked = loop.startMs != null,
                text = if (loop.startMs != null && loop.endMs == null) "A–" else "AB",
                label = when {
                    loop.startMs == null -> "A-B 循环：设置起点"
                    loop.endMs == null -> "A-B 循环：设置终点"
                    else -> "A-B 循环：清除"
                },
                size = BarButtonSize,
            ) { playback.cycleAbLoop() }
            groupButton(Icons.AutoMirrored.Rounded.QueueMusic, "播放列表", BarButtonSize, BarIconSize, onQueue)
        }
    }
}

/** LyricsHeader 规格：收起 + 40dp 封面（圆角 12）+ 标题 15/20 SemiBold / 声优 12/16 Medium alpha 0.72 + 更多。 */
@Composable
private fun LyricsHeader(library: LibraryViewModel, track: Track, onClose: () -> Unit, onMore: () -> Unit) {
    val work = library.workOf(track.uri)
    val voices = work?.voices?.joinToString("、")?.takeIf { it.isNotEmpty() }
        ?: work?.circle ?: track.artist.orEmpty()
    val content = MaterialTheme.colorScheme.onBackground
    Row(
        Modifier.fillMaxWidth()
            .padding(start = GlyphRowPadding, top = BarEdgeGap, end = GlyphRowPadding)
            .height(BarButtonSize),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarButton(Icons.Rounded.KeyboardArrowDown, "关闭歌词", content, onClick = onClose)
        Cover(library.coverOf(track.uri), Modifier.padding(start = 4.dp).size(40.dp), corner = 12.dp, sonaPlaceholder = true)
        Column(
            Modifier.weight(1f).padding(start = 12.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                track.title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
                ),
                color = content, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                voices,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium,
                ),
                color = content.copy(alpha = SECONDARY_ALPHA),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        BarButton(Icons.Rounded.MoreVert, "更多", content, onClick = onMore)
    }
}
