@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.nlhaiuy.asplayer.ui

import androidx.compose.ui.res.painterResource
import com.nlhaiuy.asplayer.R
import android.content.res.Configuration
import android.net.Uri
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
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
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.res.stringResource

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
 * 一致）：标题行右侧只留更多（无曲目收藏，不放爱心；悬浮歌词开关在设置与通知栏）；
 * 底部栏左端定时、右端依次 AB/播放列表（歌词钮去掉，入口留点封面/点歌词预览行）；
 * 主控制行两端原随机/循环位放快退 5 秒/快进 30 秒，随机/循环移入更多菜单；
 * 定时图标月亮、AB 加粗文字。歌词以覆盖层 sheet 打开（播放器留在下层），
 * sheet 内无底部栏；横屏左右分栏、横屏无歌词预览行，均按 Sona。
 * 深色模式同布局，颜色走主题令牌。
 */
@Composable
fun NowPlaying(playback: PlaybackViewModel, library: LibraryViewModel, onClose: () -> Unit, onOpenWork: (String) -> Unit, onOpenOnline: () -> Unit) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val state = playbackState.playerState
    val track = state.track ?: return
    val work = library.workOf(track.uri)
    val isOnline = track.uri.startsWith("http")
    var lyrics by rememberSaveable { mutableStateOf(false) }
    var panel by rememberSaveable { mutableStateOf(Panel.NONE) }
    var pickingSubtitle by rememberSaveable { mutableStateOf(false) }
    // 视频全屏状态放这里（横竖分支之上）：旋转切分支时 CoverArea/VideoFrame 组合销毁重建，
    // 状态不丢；切纯音频或离开播放页时重置，方向锁随 VideoFrame 销毁恢复
    val videoFull = rememberSaveable { mutableStateOf(false) }
    val videoLandscape = rememberSaveable { mutableStateOf(false) }
    SideEffect(playbackState.hasVideo) {
        if (!playbackState.hasVideo) { videoFull.value = false; videoLandscape.value = false }
    }
    DisposableEffect(Unit) {
        onDispose { videoFull.value = false; videoLandscape.value = false }
    }
    var drag by remember { mutableFloatStateOf(0f) }
    // 拖动进度条时播放键显示波浪转圈（Sona isLoading = 缓冲 || 拖动中）
    var seekDragging by remember { mutableStateOf(false) }
    val closeDistance = with(LocalDensity.current) { 120.dp.toPx() }
    // 下滑收起只挂在顶部和封面区域，避免与歌词滚动冲突
    val dismiss = Modifier.pointerInput(Unit) {
        detectVerticalDragGestures(
            onDragEnd = { if (drag > closeDistance) onClose() else drag = 0f },
            onDragCancel = { drag = 0f },
        ) { _, amount -> drag = (drag + amount).coerceAtLeast(0f) }
    }
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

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
                            title = (work?.title ?: track.album)?.takeIf { it.isNotBlank() } ?: stringResource(R.string.library_is_playing_work_3),
                            subtitle = stringResource(R.string.library_view_model_subtitle_1, playbackState.queue.size.coerceAtLeast(1)),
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
                            SeekBar(playback, library) { seekDragging = it }
                            Spacer(Modifier.height(SectionGap))
                            Transport(playback, isLoading = state.buffering || seekDragging)
                        }
                    }
                    if (isLandscape) {
                        // Sona 横屏：左顶栏+封面，右标题+进度+主控制（无歌词预览行），底栏在下
                        Row(Modifier.weight(1f).fillMaxWidth()) {
                            Column(Modifier.weight(1f).fillMaxHeight()) {
                                header(dismiss)
                                CoverArea(playback, library, track, videoFull, videoLandscape, Modifier.weight(1f).then(dismiss)) { lyrics = true }
                            }
                            Column(
                                Modifier.weight(1f).fillMaxHeight(),
                                verticalArrangement = Arrangement.Center,
                            ) {
                                TitleRow(library, track, onSubtitle = { panel = Panel.SUBTITLE }) { panel = Panel.OPTIONS }
                                Spacer(Modifier.height(GapAboveSeekBar))
                                seekAndTransport()
                            }
                        }
                    } else {
                        header(dismiss)
                        CoverArea(playback, library, track, videoFull, videoLandscape, Modifier.weight(1f).then(dismiss)) { lyrics = true }
                        TitleRow(library, track) { panel = Panel.OPTIONS }
                        Spacer(Modifier.height(SectionGap))
                        // 歌词预览槽位固定高 40.5，有无歌词都不移位（Sona LyricsPreview）；
                        // 右方更换字幕图标（44 栏钮/22 图标，glyph 右缘对齐 Keyline，同标题行更多钮）
                        Row(
                            Modifier.fillMaxWidth().padding(end = GlyphRowPadding),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.weight(1f)) { LyricsPreview(playback) { lyrics = true } }
                            BarButton(
                                R.drawable.ic_subtitles_rounded_fill1,
                                stringResource(R.string.now_playing_seek_and_transport_1),
                                MaterialTheme.colorScheme.onBackground,
                            ) { panel = Panel.SUBTITLE }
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
        LyricsSheetTransition(isOpen = lyrics) {
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides BarButtonSize) {
                Column(
                    Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).navigationBarsPadding()
                        .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Horizontal))
                        .padding(bottom = LyricsSheetFootMargin),
                ) {
                    LyricsHeader(library, track, onClose = { lyrics = false }, onMore = { panel = Panel.OPTIONS })
                    Spacer(Modifier.height(16.dp))
                    if (isLandscape) {
                        // Sona 横屏歌词页：歌词与进度/主控制并排
                        Row(
                            Modifier.weight(1f).fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.weight(1f).fillMaxHeight()) { LyricsView(playback, library, onClose = { lyrics = false }, onPickLocalSubtitle = { pickingSubtitle = true }) }
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                Column {
                                    SeekBar(playback, library) { seekDragging = it }
                                    Spacer(Modifier.height(SectionGap))
                                    Transport(playback, isLoading = state.buffering || seekDragging)
                                }
                            }
                        }
                    } else {
                        Box(Modifier.weight(1f).fillMaxWidth()) { LyricsView(playback, library, onClose = { lyrics = false }, onPickLocalSubtitle = { pickingSubtitle = true }) }
                        Spacer(Modifier.height(16.dp))
                        SeekBar(playback, library) { seekDragging = it }
                        Spacer(Modifier.height(SectionGap))
                        Transport(playback, isLoading = state.buffering || seekDragging)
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
            onOpenWork = if (isOnline) { { close(); onOpenOnline() } }
            else work?.let { item -> { close(); onOpenWork(item.key) } },
            onInfo = { panel = Panel.INFO },
            onDismiss = close,
        )
        Panel.SOUND -> SoundSheet(playback, close)
        Panel.SLEEP -> SleepSheet(playback, close)
        Panel.QUEUE -> QueueSheet(playback, library, close)
        Panel.INFO -> AudioInfoSheet(playback, library, close)
        Panel.SUBTITLE -> SubtitleSheet(playback, { panel = Panel.NONE; pickingSubtitle = true }, close)
    }

    // 字幕本机文件应用内选择（与文件夹选择统一）：全屏覆盖播放器/歌词页
    if (pickingSubtitle) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            SubtitleFilePicker(
                library, playback,
                onClose = { pickingSubtitle = false },
                onPick = { file ->
                    playback.loadManualSubtitle(Uri.fromFile(file))
                    pickingSubtitle = false
                },
            )
        }
    }
}

/** 歌词 sheet 底部留白（Sona LyricsSheetFootMargin，导航栏之上）。 */
private val LyricsSheetFootMargin = 24.dp

/**
 * Sona LyricsSheetTransition：animateFloatAsState 目标随开关在 1/0 间 spring
 * (damping 0.82, MediumLow)，进度 >0.001 或开启时才组合；外层 alpha=进度、
 * 黑 scrim 0.24×进度，内层 transformOrigin(0.5,1)、缩放 0.92/0.78→1、
 * alpha 0.2→1、下移高 16%、圆角 32×(1-进度) 裁剪、surface 底。
 */
@Composable
private fun LyricsSheetTransition(isOpen: Boolean, content: @Composable () -> Unit) {
    val progressState = animateFloatAsState(
        targetValue = if (isOpen) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
        label = "lyricsSheetTransition",
    )
    // 组合守卫布尔化：动画逐帧只在 draw 阶段读进度，不再逐帧重组并重调用 content()
    val composed by remember(isOpen) { computedStateOf { isOpen || progressState.value > 0.001f } }
    if (!composed) return
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = progressState.value.coerceIn(0f, 1f) }
            .drawBehind { drawRect(Color.Black.copy(alpha = 0.24f * progressState.value.coerceIn(0f, 1f))) }
            // 不让点按穿透到下层播放器
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    val shown = progressState.value.coerceIn(0f, 1f)
                    transformOrigin = TransformOrigin(0.5f, 1f)
                    scaleX = 0.92f + 0.08f * shown
                    scaleY = 0.78f + 0.22f * shown
                    alpha = (0.2f + 0.8f * shown).coerceIn(0f, 1f)
                    translationY = size.height * 0.16f * (1f - shown)
                    shape = RoundedCornerShape(32.dp * (1f - shown))
                    clip = true
                }
                .background(MaterialTheme.colorScheme.surface),
        ) { content() }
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
        BarButton(R.drawable.ic_keyboard_arrow_down_rounded_fill1, stringResource(R.string.now_playing_content_1), content, onClick = onCollapse)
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
        // Sona 顶栏右上同款：equalizer 图标（三条竖滑杆），原为 GraphicEq（声波条）
        BarButton(R.drawable.ic_equalizer_rounded_fill1, stringResource(R.string.now_playing_content_2), content, onClick = onEqualizer)
    }
}

/** PlayerBarButton：44 触摸目标、22 图标、无底色，按压形变 pill→8dp。 */
@Composable
private fun BarButton(icon: Int, label: String, color: Color, iconSize: Dp = BarIconSize, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(
            shape = CircleShape, pressedShape = RoundedCornerShape(PressedCornerRadius),
        ),
        colors = IconButtonColors(Color.Transparent, color, Color.Transparent, color.copy(alpha = 0.38f)),
        modifier = Modifier.size(BarButtonSize),
    ) { Icon(painterResource(icon), label, Modifier.size(iconSize)) }
}

/** carousel 遮罩一帧：可见区间 [left, right] 与内容视差位移（像素）。 */
internal data class CarouselMask(val left: Float, val right: Float, val parallax: Float)

/**
 * 按页偏移 [offset]（0 当前页，负为已滑出、正为将滑入）算遮罩：
 * 缝最大为宽的 8%，在首尾 18% 进度里张开/合拢；露出进度在中间段线性推进。
 */
internal fun carouselMask(offset: Float, width: Float): CarouselMask {
    if (width <= 0f || offset == 0f) return CarouselMask(0f, width, 0f)
    val p = if (offset < 0f) -offset else 1f - offset
    val maxGap = width * 0.08f
    val gap = when {
        p < 0.18f -> maxGap * (p / 0.18f)
        p > 0.82f -> maxGap * ((1f - p) / 0.18f)
        else -> maxGap
    }
    val reveal = ((p - 0.18f) / 0.64f).coerceIn(0f, 1f)
    val available = width - gap
    val incoming = available * reveal
    val outgoing = available - incoming
    val left: Float
    val right: Float
    if (offset < 0f) {
        left = 0f; right = outgoing
    } else {
        left = width - incoming; right = width
    }
    val parallax = ((left + right) / 2f - width / 2f) * 0.2f
    return CarouselMask(left, right, parallax)
}

/**
 * 封面：min(宽-48, 高-32) 方形、圆角 20、居中（Thumbnail 规格）。
 * Sona 是 ViewPager2 队列封面 pager：跟手滑动、松手按速度/过半吸附到相邻页，
 * 落定的页即要播的曲目；点按开歌词、无涟漩。这里用官方 HorizontalPager 同行为
 * 重写并模拟 carousel 遮罩/视差。外部切歌（按钮/
 * 播完/通知）时 pager 跟随：相邻一页 300ms 滑动（COVER_SLIDE_DURATION_MILLIS），
 * 跳多页直接落位。视频画面保持原逻辑，不进 pager。
 */
@Composable
private fun CoverArea(
    playback: PlaybackViewModel,
    library: LibraryViewModel,
    track: Track,
    videoFull: MutableState<Boolean>,
    videoLandscape: MutableState<Boolean>,
    modifier: Modifier,
    onTap: () -> Unit,
) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val queue = playbackState.queue
    val index = playbackState.playerState.queueIndex
    // 封面方形边长在 layout 阶段由约束算出（审计 20 代替 BoxWithConstraints）：
    // 子项以边长为上限测量并居中，边长写普通持有者供 draw 阶段遮罩读，
    // 组合期不读尺寸、不子组合。公式与旧 min(宽-48, 高-32) 逐项一致。
    val coverDensity = LocalDensity.current
    val coverSizePx = remember { floatArrayOf(0f) }
    Box(
        modifier.fillMaxWidth().layout { measurable, constraints ->
            val maxW = constraints.maxWidth
            val maxH = if (constraints.hasBoundedHeight) constraints.maxHeight else maxW
            val sizePx = with(coverDensity) {
                minOf(maxW - (Keyline * 2).roundToPx(), maxH - (ArtworkMinGap * 2).roundToPx())
            }.coerceAtLeast(0)
            coverSizePx[0] = sizePx.toFloat()
            val placeable = measurable.measure(Constraints(maxWidth = sizePx, maxHeight = sizePx))
            layout(constraints.constrainWidth(maxW), constraints.constrainHeight(maxH)) {
                placeable.place((maxW - placeable.width) / 2, (maxH - placeable.height) / 2)
            }
        },
    ) {
        if (playbackState.hasVideo) {
            VideoFrame(playbackState.player, videoFull, videoLandscape, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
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
            val cornerPx = with(coverDensity) { ArtworkCorner.toPx() }
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                // carousel 遮罩模拟：页钉在原地，靠裁切让旧封面收缩、新封面长出，
                // 中间张开缝，内容带视差漂移（数值同 Sona/Auxio 的做法）。
                // 页偏移/遮罩在 graphicsLayer（draw 阶段）读，滑动逐帧不再重组当前±1 页
                // 遮罩裁剪 Path 按页 remember 复用（rewind 不释放缓冲）：滑动
                // 逐帧在 draw 阶段重算裁剪，不新建 GenericShape（审计 24）；
                // 几何与旧写法逐项一致（四角封面圆角，中间相邻边也是圆角）
                val maskPath = remember { Path() }
                Box(
                    Modifier.fillMaxSize()
                        .graphicsLayer {
                            translationX = -pagerState.getOffsetDistanceInPages(page) * coverSizePx[0]
                        }
                        .drawWithContent {
                            val mask = carouselMask(pagerState.getOffsetDistanceInPages(page), coverSizePx[0])
                            val r = minOf(cornerPx, (mask.right - mask.left) / 2f)
                            maskPath.rewind()
                            maskPath.addRoundRect(
                                RoundRect(Rect(mask.left, 0f, mask.right, coverSizePx[0]), CornerRadius(r)),
                            )
                            clipPath(maskPath) { this@drawWithContent.drawContent() }
                        },
                ) {
                    Cover(
                        library.coverOf(queue.getOrNull(page) ?: track.uri),
                        Modifier.fillMaxSize()
                            .graphicsLayer {
                                translationX = carouselMask(pagerState.getOffsetDistanceInPages(page), coverSizePx[0]).parallax
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClickLabel = stringResource(R.string.now_playing_r_1),
                                onClick = onTap,
                            ),
                        corner = ArtworkCorner,
                    )
                }
            }
        }
    }
}

/** 标题行：左 24 右 13（更多图标右缘对齐 Keyline）、标题 titleLarge SemiBold 单行、声优 15/20 Medium alpha 0.72，均跑马灯两端 16 渐隐，声优行尾留 12 空隙。 */
@Composable
private fun TitleRow(library: LibraryViewModel, track: Track, onSubtitle: (() -> Unit)? = null, onMore: () -> Unit) {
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
        // 横屏无歌词预览行，更换字幕图标放标题行更多钮左侧（竖屏在歌词预览右方）
        if (onSubtitle != null) {
            BarButton(R.drawable.ic_subtitles_rounded_fill1, stringResource(R.string.now_playing_seek_and_transport_1), content, onClick = onSubtitle)
        }
        // 截图此处是爱心与更多；asplayer 无曲目收藏，只留更多
        BarButton(R.drawable.ic_more_vert_rounded_fill1, stringResource(R.string.detail_components_more_pill_1), content, onClick = onMore)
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
    // 容器宽由 onSizeChanged 持有（审计 20 代替 BoxWithConstraints）：只在
    // 尺寸变化时失效重组，首帧宽未定 distance=0 静态显示一帧，布局高不变。
    var widthPx by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    Box(modifier.clipToBounds().onSizeChanged { if (it.width != widthPx) widthPx = it.width }) {
        val endGapPx = with(density) { endGap.roundToPx() }
        val textWidthPx = remember(text, style, density) {
            measurer.measure(text, style, maxLines = 1, softWrap = false).size.width
        }
        val contentWidthPx = textWidthPx + endGapPx
        val distance = if (widthPx > 0 && contentWidthPx > widthPx) {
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
                // 渐隐分解为两个只随尺寸变的缓存 Brush（审计 15）：右端 DstIn 渐隐 +
                // 左端 DstOut 擦除（alpha=leaving 时左缘 alpha 恰为 1-leaving、fade 处为 1，
                // 与旧四档渐变逐点等价），跑马灯逐帧绘制不再新建 Brush/Pair
                .drawWithCache {
                    val fade = fadePx.coerceAtMost(size.width / 2)
                    val mainBrush = if (size.width > 0f) Brush.horizontalGradient(
                        0f to Color.Black,
                        1f - fade / size.width to Color.Black,
                        1f to Color.Transparent,
                    ) else null
                    val leftBrush = Brush.horizontalGradient(
                        listOf(Color.Black, Color.Transparent), 0f, fade,
                    )
                    onDrawWithContent {
                        drawContent()
                        if (distance == 0 || size.width <= 0f || mainBrush == null) return@onDrawWithContent
                        val leaving = (minOf(offset.value, distance - offset.value) / fade).coerceIn(0f, 1f)
                        drawRect(brush = mainBrush, blendMode = BlendMode.DstIn)
                        if (leaving > 0f) {
                            drawRect(
                                brush = leftBrush,
                                size = Size(fade, size.height),
                                alpha = leaving,
                                blendMode = BlendMode.DstOut,
                            )
                        }
                    }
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

/** 首行前/句间间隔 >5s 插入空白停顿步，其余每行一步（与歌词页共用自有步进模型）。 */
internal fun previewSteps(cues: List<Cue>): List<LyricStep> = lyricSteps(cuesToLyricLines(cues))

/**
 * 标题下歌词预览行（Sona LyricsPreview 同规格重写）：槽位固定高 40.5
 * （行高 20.25 + 上下各半行渐隐），有无歌词布局都不移位；整行可点开歌词页
 * （横向边距 8、按压形变 pill→8dp + 涟漪），文字左缘落 24 keyline、15sp Bold。
 * 读取中微光占位、无歌词「暂无歌词」bodyLarge alpha 0.56、前奏/长停顿槽位空白、
 * 短停顿上一句转暗、换行 700ms 滑动渐隐、长句随进度横滑 + 两端 16 渐隐。
 * 字幕无逐字时间，整行点亮（Sona 整行计时同此）；翻译行不显示（同 Sona 预览）。
 */
@Composable
private fun LyricsPreview(playback: PlaybackViewModel, onOpen: () -> Unit) {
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
                onClickLabel = stringResource(R.string.now_playing_r_1),
                onClick = onOpen,
            ),
    ) {
        when (playbackState.subtitleState) {
            // 读取中空白：槽位固定高不移位，读完直接出歌词/暂无歌词，不闪微光占位
            SubtitleState.LOADING -> Unit
            SubtitleState.NONE -> Text(
                stringResource(R.string.lyrics_cues_1),
                style = MaterialTheme.typography.bodyLarge,
                color = content.copy(alpha = PREVIEW_ALPHA),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = LyricsTextInset),
            )
            SubtitleState.READY -> PreviewLines(playback, lineHeight, fadeHeight, content)
        }
    }
}

/** 按压形变裁剪（Sona pressMorphingClip）：静止 pill、按住收至 8dp 圆角。 */
@Composable
private fun Modifier.pressMorphingClip(interaction: MutableInteractionSource): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    // 形变进度只在 draw 阶段读：按压动画逐帧不重组歌词预览，裁剪 Path
    // remember 复用（rewind），不再逐帧新建 Shape（审计 24）
    val fractionState = animateFloatAsState(if (pressed) 1f else 0f, label = "pressMorph")
    val path = remember { Path() }
    return drawWithContent {
        val radius = lerp(size.minDimension / 2f, PressedCornerRadius.toPx(), fractionState.value)
        path.rewind()
        path.addRoundRect(RoundRect(size.toRect(), CornerRadius(radius)))
        clipPath(path) { this@drawWithContent.drawContent() }
    }
}

/** 预览行三行窗口：当前步与前后步，700ms 滑动、alpha 随距离衰减、上下半行渐隐。 */
@Composable
private fun PreviewLines(playback: PlaybackViewModel, lineHeight: Dp, fadeHeight: Dp, content: Color) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val state = playbackState.playerState
    val steps = remember(playbackState.cues) { previewSteps(playbackState.cues) }
    if (steps.isEmpty()) return
    // 帧时钟推算位置（事件锚点 + 倍速），长句横滑不跳步。位置只经 provider 在
    // draw 阶段读（审计 4），组合期不读逐帧位置，三行窗口不逐帧重组。
    val positionState = rememberPlaybackPosition(state)
    val offsetState = rememberUpdatedState(state.clipStartMs + playbackState.lyricOffset)
    // 给手写组件的位置提供者：直接读逐帧位置状态，点亮不跳步；身份恒定
    val syncProvider = remember(positionState) { { positionState.value + offsetState.value } }
    // 步下标 computedStateOf：逐帧位置只在换步时失效组合（同全屏歌词的失效范围）
    val stepIndex by remember(steps) { computedStateOf { currentStepIndex(steps, syncProvider()) } }
    val scrolled = remember(steps) { Animatable(stepIndex.toFloat()) }
    LaunchedEffect(scrolled) {
        // stepIndex 已是 computedStateOf 派生状态，snapshotFlow 直接读它只在换步时发射
        snapshotFlow { stepIndex }.collectLatest { target ->
            val distance = target - scrolled.value
            when {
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
    )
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
                    // 长停顿步槽位空白，只参与换行滑动
                    is LyricStep.Pause -> Box(rowModifier)
                    is LyricStep.Line -> PreviewLine(step.line, syncProvider, textStyle, content, rowModifier)
                }
            }
        }
    }
}

/**
 * 一行预览：手写 LyricLineText 绘制（整行计时、开始即点亮；唱完转暗 Crossfade，
 * 同 Sona 预览）；长句随演唱进度横滑、keyline 内裁剪两端渐隐。
 * 行外框在 keyline 内 8，文字内缩 16 落回 keyline。
 */
@Composable
private fun PreviewLine(
    line: LyricLine,
    syncProvider: () -> Long,
    style: TextStyle,
    content: Color,
    modifier: Modifier,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // 行宽由 onSizeChanged 持有（审计 20 代替 BoxWithConstraints）：只在尺寸
    // 变化时失效；首帧宽未定不画文字（行高由 modifier 固定，不跳布局）。
    var rowWidthPx by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    Box(
        modifier.clipToBounds().onSizeChanged { if (it.width != rowWidthPx) rowWidthPx = it.width },
        contentAlignment = Alignment.CenterStart,
    ) {
        val textWidthPx = remember(line, style, density) {
            measurer.measure(line.content, style, maxLines = 1, softWrap = false).size.width
        }
        val insetPx = with(density) { LyricsTextInset.roundToPx() }
        val overflowPx = (with(density) { (LyricsTextInset * 2 + 8.dp).roundToPx() } + textWidthPx - rowWidthPx)
            .coerceAtLeast(0)
        // 横滑量只在 graphicsLayer/draw 阶段经 provider 读逐帧位置（审计 4），
        // 组合期不算 progress/slidPx；唱完判定布尔化，只在翻转时失效 Crossfade。
        val slidPxProvider = {
            val progress = ((syncProvider() - line.startMs).toFloat() /
                (line.endMs - line.startMs).coerceAtLeast(1)).coerceIn(0f, 1f)
            overflowPx * progress
        }
        val isOver by remember(line) { computedStateOf { syncProvider() >= line.endMs } }
        if (rowWidthPx == 0) return@Box
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier.fillMaxSize().padding(horizontal = LyricsTextInset)
                .then(
                    if (overflowPx > 0) Modifier.withinKeylines(slidPxProvider, overflowPx.toFloat())
                    else Modifier,
                ),
        ) {
            Crossfade(targetState = isOver, label = "previewLineOver") { over ->
                LyricLineText(
                    line = line,
                    positionProvider = if (over) ({ line.startMs - 1 }) else syncProvider,
                    style = style,
                    color = content,
                    singleLine = true,
                    modifier = Modifier
                        .wrapContentWidth(Alignment.Start, unbounded = true)
                        .requiredWidth(with(density) { (rowWidthPx - insetPx * 2 + overflowPx).toDp() })
                        .wrapContentHeight(unbounded = true)
                        .graphicsLayer { if (overflowPx > 0) translationX = -slidPxProvider() },
                )
            }
        }
    }
}

// 单位渐隐 Brush（0..1px）：绘制时按渐隐宽缩放坐标复用，逐帧不新建（审计 15）
private val FadeOutUnitBrush = Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), 0f, 1f)
private val FadeInUnitBrush = Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), 0f, 1f)

/** 只在 keyline 内绘制，文本越过哪端哪端渐隐 16（Sona withinKeylines，左到右文本）。 */
private fun Modifier.withinKeylines(slidPxProvider: () -> Float, overflowPx: Float): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            // draw 阶段读横滑量，逐帧位置不进组合期（审计 4）
            val slidPx = slidPxProvider()
            val width = size.width.coerceAtLeast(1f)
            val fadePx = PreviewEdgeFade.toPx()
            // 两端渐隐宽（px）：越过哪端哪端在该宽内 alpha 线性 0→1，与旧四档
            // DstIn 渐变逐点等价，改用 DstOut 擦除 + 单位 Brush 缩放绘制
            val beforePx = minOf(fadePx, slidPx).coerceIn(0f, width / 2)
            val afterPx = minOf(fadePx, overflowPx - slidPx).coerceIn(0f, width / 2)
            drawContent()
            if (beforePx > 0f) {
                withTransform({ scale(beforePx, 1f, Offset.Zero) }) {
                    drawRect(FadeOutUnitBrush, size = Size(1f, size.height), blendMode = BlendMode.DstOut)
                }
            }
            if (afterPx > 0f) {
                withTransform({
                    translate(left = size.width - afterPx)
                    scale(afterPx, 1f, Offset.Zero)
                }) {
                    drawRect(FadeInUnitBrush, size = Size(1f, size.height), blendMode = BlendMode.DstOut)
                }
            }
        }

/** 上下渐隐（Sona smoothFadingEdge）：半行高内六档渐变。 */
private fun Modifier.smoothFadingEdge(vertical: Dp): Modifier =
    graphicsLayer(alpha = 0.99f).drawWithCache {
        // 六档渐变只随尺寸变：drawWithCache 缓存，逐帧不新建（审计 15）
        val fadePx = vertical.toPx()
        val topBrush = Brush.verticalGradient(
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
            )
        val bottomBrush = Brush.verticalGradient(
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
            )
        onDrawWithContent {
            drawContent()
            drawRect(brush = topBrush, blendMode = BlendMode.DstIn)
            drawRect(brush = bottomBrush, blendMode = BlendMode.DstIn)
        }
    }

/**
 * DefaultSeekBar：滑杆高 48、左右 24；时间在拇指下方 8（距滑杆顶 42），
 * 12/16 Medium tnum，右端 alpha 0.72、点按切换剩余/总时长（− 号），
 * 模式持久化到设置（Sona showsTotalDuration 同为持久化设置）。
 * 逐帧位置只经 fractionProvider 在 draw/snapshotFlow 读（审计 3），组合期不读，
 * 播放中整条 SeekBar 不逐帧重组；时间文本整秒失效且隔离在 [SeekTimes] 子组合。
 * 拖动/落定接法不变：dragging 优先、松手 settling 保持到位置追上（容差 1500ms）。
 */
@Composable
private fun SeekBar(playback: PlaybackViewModel, library: LibraryViewModel, onDragging: (Boolean) -> Unit) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    val state = playbackState.playerState
    val draggingState = remember { mutableStateOf<Float?>(null) }
    // seek 落定保持（Sona 同机制）：松手后保留目标位置，直到播放位置追上（容差 1500ms）
    val settlingState = remember { mutableStateOf<Long?>(null) }
    val positionState = rememberPlaybackPosition(state)
    val durationState = rememberUpdatedState(state.durationMs)
    // fraction 提供者身份恒定：拖动值 > 落定目标 > 逐帧位置，只在 draw/snapshotFlow 读
    val fractionProvider = remember(positionState) {
        {
            val duration = durationState.value.coerceAtLeast(1)
            draggingState.value
                ?: settlingState.value?.let { (it.toFloat() / duration).coerceIn(0f, 1f) }
                ?: (positionState.value.toFloat() / duration).coerceIn(0f, 1f)
        }
    }
    // 落定判定布尔化经 snapshotFlow：位置逐帧变也只在追上翻转时发射，
    // 不再以逐帧位置为 LaunchedEffect key 每帧取消/重启（审计 3）
    LaunchedEffect(positionState) {
        snapshotFlow {
            val target = settlingState.value
            target != null && abs(positionState.value - target) <= 1500L
        }.collect { reached -> if (reached) settlingState.value = null }
    }
    // 波浪开关只关心是否在拖，布尔化后拖动逐值变化不重组（审计 3）
    val notDragging by remember { computedStateOf { draggingState.value == null } }
    // 时间整秒派生：逐帧位置只在整秒翻转时失效 SeekTimes（time() 本就截断到秒）
    val shownSecondsState = remember(positionState) {
        computedStateOf { (fractionProvider() * durationState.value).toLong() / 1000L }
    }
    val remainingSecondsState = remember(positionState) {
        computedStateOf {
            (durationState.value - (fractionProvider() * durationState.value).toLong()) / 1000L
        }
    }
    val showsTotal = libraryState.settings.showsTotalDuration
    val content = MaterialTheme.colorScheme.onBackground
    val timeStyle = MaterialTheme.typography.labelMedium.copy(
        fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium,
        fontFeatureSettings = "tnum",
    )
    Box(Modifier.fillMaxWidth()) {
        ValueSlider(
            fractionProvider,
            stringResource(R.string.now_playing_time_style_1),
            Modifier.fillMaxWidth().padding(horizontal = Keyline).height(SeekBarHeight),
            wavy = state.playing && notDragging,
            sona = true,
            // 无障碍进度整秒更新：SliderState 量化到整秒，逐帧位置只驱动轨道/拇指绘制，
            // 不再逐帧失效 semantics 整树检查（Perfetto 实证播放空闲 256ms/s）
            semanticsStep = if (state.durationMs > 0) 1000f / state.durationMs else 1f,
            activeColor = MaterialTheme.colorScheme.secondary,
            onChange = { draggingState.value = it; settlingState.value = null; onDragging(true) },
            onFinished = {
                onDragging(false)
                draggingState.value?.let {
                    if (durationState.value > 0) {
                        val target = (it * durationState.value).toLong()
                        settlingState.value = target
                        playback.seekTo(target)
                    }
                }
                draggingState.value = null
            },
        )
        SeekTimes(
            shownSecondsState = shownSecondsState,
            remainingSecondsState = remainingSecondsState,
            durationMs = state.durationMs,
            showsTotal = showsTotal,
            content = content,
            timeStyle = timeStyle,
            onToggleShowsTotal = {
                library.updateSettings { it.copy(showsTotalDuration = !showsTotal) }
            },
        )
    }
}

/** SeekBar 两端时间：整秒状态只在本组合读，逐秒重组不波及滑杆（审计 3）。 */
@Composable
private fun SeekTimes(
    shownSecondsState: State<Long>,
    remainingSecondsState: State<Long>,
    durationMs: Long,
    showsTotal: Boolean,
    content: Color,
    timeStyle: TextStyle,
    onToggleShowsTotal: () -> Unit,
) {
    val shownSeconds by shownSecondsState
    Row(
        Modifier.fillMaxWidth()
            .padding(top = (SeekBarHeight + SeekThumbHeight) / 2 + 8.dp)
            .padding(horizontal = Keyline),
    ) {
        Text(TextRules.time(shownSeconds * 1000L), style = timeStyle, color = content, maxLines = 1)
        Spacer(Modifier.weight(1f))
        if (durationMs > 0) {
            // 按压区外扩 6dp 不占位、8dp 圆角裁剪涟漪（Sona PlayerTimes 同规格）
            Text(
                if (showsTotal) TextRules.time(durationMs)
                else "−" + TextRules.time(remainingSecondsState.value * 1000L),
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
                        onClickLabel = if (showsTotal) stringResource(R.string.now_playing_placeable_1) else stringResource(R.string.now_playing_placeable_2),
                        onClick = onToggleShowsTotal,
                    )
                    .padding(6.dp),
            )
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
    // 行宽由 onSizeChanged 持有（审计 20 代替 BoxWithConstraints）：只在尺寸
    // 变化时失效重组，gap 公式不变；首帧宽未定 gap=0，次帧即正确间距。
    val transportDensity = LocalDensity.current
    var rowWidth by remember { mutableStateOf(0.dp) }
    Box(
        Modifier.fillMaxWidth().padding(horizontal = Keyline).height(PlayButtonSize)
            .onSizeChanged { rowWidth = with(transportDensity) { it.width.toDp() } },
        contentAlignment = Alignment.Center,
    ) {
        val gap = ((rowWidth - BarButtonSize * 2 - SkipButtonSize * 2 - PlayButtonSize) / 4)
            .coerceIn(0.dp, 32.dp)
        val backLabel = stringResource(R.string.now_playing_gap_1, SKIP_BACK)
        val prevLabel = stringResource(R.string.floating_lyrics_window_buttons_1)
        val nextLabel = stringResource(R.string.floating_lyrics_window_buttons_3)
        val forwardLabel = stringResource(R.string.now_playing_content_4, SKIP_FORWARD)
ButtonGroup(
            overflowIndicator = {},
            expandedRatio = PRESSED_EXPANDED_RATIO,
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            groupButton(R.drawable.ic_replay_5_rounded_fill1, backLabel, BarButtonSize, BarIconSize) {
                playback.skip(-SKIP_BACK)
            }
            groupButton(R.drawable.ic_skip_previous_rounded_fill1, prevLabel, SkipButtonSize, SkipIconSize) {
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
                                painterResource(when {
                                    state.ended -> R.drawable.ic_replay_rounded_fill1
                                    state.playing -> R.drawable.ic_pause_rounded_fill1
                                    else -> R.drawable.ic_play_arrow_rounded_fill1
                                }),
                                when {
                                    state.ended -> stringResource(R.string.now_playing_content_3)
                                    state.playing -> stringResource(R.string.floating_lyrics_window_buttons_2)
                                    else -> stringResource(R.string.app_root_source_1)
                                },
                                Modifier.size(PlayIconSize),
                            )
                        }
                    }
                },
                menuContent = {},
            )
            groupButton(R.drawable.ic_skip_next_rounded_fill1, nextLabel, SkipButtonSize, SkipIconSize) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                playback.next()
            }
            groupButton(R.drawable.ic_forward_30_rounded_fill1, forwardLabel, BarButtonSize, BarIconSize) {
                playback.skip(SKIP_FORWARD)
            }
        }
    }
}

/** ButtonGroup 内的无底色图标钮（playerButton）：按压 pill→8dp、变宽。 */
private fun ButtonGroupScope.groupButton(
    icon: Int,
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
        ) { Icon(painterResource(icon), label, Modifier.size(iconSize)) }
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
    val sleep by PlaybackBus.sleep.collectAsState()
    val loop by PlaybackBus.abLoop.collectAsState()
    val content = MaterialTheme.colorScheme.onBackground
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Keyline, vertical = BarEdgeGap).height(BarButtonSize),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 秒级倒计时：睡到整秒边界再刷新（审计 44，两处共用 rememberCountdownNowMs）
        val nowMs by rememberCountdownNowMs((sleep as? SleepMode.After)?.deadlineElapsedMs)
        val current = sleep
        if (current is SleepMode.After) {
            val source = remember { MutableInteractionSource() }
            val sleepLabel = stringResource(R.string.now_playing_scheme_1)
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
                    .semantics { contentDescription = sleepLabel },
            ) {
                Text(
                    TextRules.time(current.deadlineElapsedMs - nowMs),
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
            ) { Icon(painterResource(R.drawable.ic_dark_mode_rounded_fill1), stringResource(R.string.now_playing_scheme_1), Modifier.size(BarIconSize)) }
        }
        Spacer(Modifier.weight(1f))
        val abLabel = when {
            loop.startMs == null -> stringResource(R.string.now_playing_scheme_2)
            loop.endMs == null -> stringResource(R.string.now_playing_scheme_3)
            else -> stringResource(R.string.now_playing_scheme_4)
        }
        val queueLabel = stringResource(R.string.now_playing_scheme_5)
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
                label = abLabel,
                size = BarButtonSize,
            ) { playback.cycleAbLoop() }
            groupButton(R.drawable.ic_queue_music_rounded_fill1_automirrored, queueLabel, BarButtonSize, BarIconSize, onQueue)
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
        BarButton(R.drawable.ic_keyboard_arrow_down_rounded_fill1, stringResource(R.string.now_playing_content_5), content, onClick = onClose)
        Cover(library.coverOf(track.uri), Modifier.padding(start = 4.dp).size(40.dp), corner = 12.dp)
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
        BarButton(R.drawable.ic_more_vert_rounded_fill1, stringResource(R.string.detail_components_more_pill_1), content, onClick = onMore)
    }
}
