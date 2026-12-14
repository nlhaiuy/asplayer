@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nlhaiuy.asplayer.ui

import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupScope
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.IconToggleButtonColors
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.nlhaiuy.asplayer.LibraryViewModel
import com.nlhaiuy.asplayer.PlaybackViewModel
import com.nlhaiuy.asplayer.core.Text as TextRules
import com.nlhaiuy.asplayer.core.Track
import com.nlhaiuy.asplayer.playback.PlaybackBus
import com.nlhaiuy.asplayer.playback.SleepMode
import kotlin.math.roundToInt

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
private val CornerRadius = 12.dp            // SonaComponentStyle.CornerRadius（激活方角）
private val PressedCornerRadius = 8.dp      // SonaComponentStyle.PressedCornerRadius

/**
 * 播放器界面按 Sona 源码规格重做（数值见上方常量与各处注释）：
 * 背景默认 FOLLOW_THEME——主题 surface 底、onBackground 文字、secondary 播放键与进度条、
 * secondaryContainer 激活态；顶栏左收起/来源两行/右均衡器；封面满宽大圆角；
 * 标题跑马灯加声优行、右侧两个无底色图标钮；波浪进度加两端时间（右端点按切换总时长/剩余）；
 * 五钮主控制行同属一个 ButtonGroup 按压形变；底部队列栏左队列、右定时与歌词。
 * 歌词页同理按 LyricsSheet 规格。asplayer 独有功能收进 … 菜单与均衡器面板，一个不丢。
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
    var drag by remember { mutableFloatStateOf(0f) }
    val closeDistance = with(LocalDensity.current) { 120.dp.toPx() }
    val pickSubtitle = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) playback.loadManualSubtitle(it)
    }

    // 下滑收起只挂在顶部和封面区域，避免与歌词滚动冲突
    val dismiss = Modifier.pointerInput(Unit) {
        detectVerticalDragGestures(
            onDragEnd = { if (drag > closeDistance) onClose() else drag = 0f },
            onDragCancel = { drag = 0f },
        ) { _, amount -> drag = (drag + amount).coerceAtLeast(0f) }
    }

    Surface(
        Modifier.offset { IntOffset(0, drag.roundToInt()) }.fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { } },
        color = MaterialTheme.colorScheme.surface,
    ) {
        // 栏内按钮即自身触摸目标，不让 Material 再撑出 keyline（Sona 同做法）
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides BarButtonSize) {
            if (lyrics) {
                Nav3Back(enabled = lyrics) { lyrics = false }
                LyricsPage(
                    playback, library, track,
                    onClose = { lyrics = false },
                    onMore = { panel = Panel.OPTIONS },
                )
            } else {
                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                    Header(
                        title = (work?.title ?: track.album)?.takeIf { it.isNotBlank() } ?: "正在播放",
                        subtitle = "${playbackState.queue.size.coerceAtLeast(1)} 首",
                        onCollapse = onClose,
                        onEqualizer = { panel = Panel.SOUND },
                        onTitle = if (work != null || isOnline) {
                            { if (isOnline) onOpenOnline() else work?.let { onOpenWork(it.key) } }
                        } else null,
                        modifier = dismiss,
                    )
                    CoverArea(playback, library, track, Modifier.weight(1f).then(dismiss)) { lyrics = true }
                    TitleRow(playback, library, track) { panel = Panel.OPTIONS }
                    Spacer(Modifier.height(SectionGap))
                    // 歌词预览行位置（Sona 此处是当前歌词行，点开歌词页）；无歌词时不占位由间隔吸收
                    LyricsPreviewLine(playback) { lyrics = true }
                    Spacer(Modifier.height(GapAboveSeekBar))
                    SeekBar(playback)
                    Spacer(Modifier.height(SectionGap))
                    Transport(playback)
                    Spacer(Modifier.height(SectionGap - BarEdgeGap))
                    QueueBar(
                        playback,
                        isLyricsOpen = false,
                        onQueue = { panel = Panel.QUEUE },
                        onSleep = { panel = Panel.SLEEP },
                        onLyrics = { lyrics = true },
                    )
                }
            }
        }
    }

    val close = { panel = Panel.NONE }
    when (panel) {
        Panel.NONE -> Unit
        Panel.OPTIONS -> OptionsSheet(
            playback,
            onOpenWork = if (isOnline) { { close(); onOpenOnline() } }
            else work?.let { item -> { close(); onOpenWork(item.key) } },
            onSound = { panel = Panel.SOUND },
            onInfo = { panel = Panel.INFO },
            onSubtitle = { panel = Panel.SUBTITLE },
            onDismiss = close,
        )
        Panel.SOUND -> SoundSheet(playback, close)
        Panel.SLEEP -> SleepSheet(playback, close)
        Panel.QUEUE -> QueueSheet(playback, close)
        Panel.INFO -> AudioInfoSheet(playback, library, close)
        Panel.SUBTITLE -> SubtitleSheet(playback, { pickSubtitle.launch(arrayOf("*/*")) }, close)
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
        BarButton(Icons.Rounded.KeyboardArrowDown, "收起", content, onCollapse)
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
        BarButton(Icons.Rounded.GraphicEq, "声场与音量", content, onEqualizer)
    }
}

/** PlayerBarButton：44 触摸目标、22 图标、无底色，按压形变 pill→8dp。 */
@Composable
private fun BarButton(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(
            shape = CircleShape, pressedShape = RoundedCornerShape(PressedCornerRadius),
        ),
        colors = IconButtonColors(Color.Transparent, color, Color.Transparent, color.copy(alpha = 0.38f)),
        modifier = Modifier.size(BarButtonSize),
    ) { Icon(icon, label, Modifier.size(BarIconSize)) }
}

/**
 * 封面：min(宽-48, 高-32) 方形、圆角 20、居中（Thumbnail 规格）。
 * 切歌滑动 300ms（COVER_SLIDE_DURATION_MILLIS，相邻曲目）；左右滑切歌、点按开歌词。
 * Sona 的 ViewPager2 carousel 遮罩（间隙最大 8% 宽、断点 18%、视差 0.2）未移植，用滑动过渡近似。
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
    var lastIndex by remember { mutableIntStateOf(playbackState.playerState.queueIndex) }
    val index = playbackState.playerState.queueIndex
    val forward = index >= lastIndex
    if (index != lastIndex) lastIndex = index
    var swipe by remember { mutableFloatStateOf(0f) }
    val swipeDistance = with(LocalDensity.current) { 72.dp.toPx() }
    BoxWithConstraints(modifier.fillMaxWidth(), Alignment.Center) {
        val size = min(maxWidth - Keyline * 2, maxHeight - ArtworkMinGap * 2).coerceAtLeast(0.dp)
        if (playbackState.hasVideo) {
            VideoFrame(playbackState.player, Modifier.width(size).aspectRatio(16f / 9f))
        } else {
            AnimatedContent(
                targetState = track.uri,
                transitionSpec = {
                    val dir = if (forward) 1 else -1
                    (slideInHorizontally(tween(300)) { it * dir } + fadeIn(tween(300))) togetherWith
                        (slideOutHorizontally(tween(300)) { -it * dir } + fadeOut(tween(300)))
                },
                label = "cover",
            ) { uri ->
                Cover(
                    library.coverOf(uri),
                    Modifier.size(size)
                        .clickable(onClickLabel = "显示歌词", onClick = onTap)
                        .pointerInput(uri) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    when {
                                        swipe < -swipeDistance -> playback.next()
                                        swipe > swipeDistance -> playback.previous()
                                    }
                                    swipe = 0f
                                },
                                onDragCancel = { swipe = 0f },
                            ) { _, amount -> swipe += amount }
                        },
                    corner = ArtworkCorner,
                )
            }
        }
    }
}

/** DefaultTitleRow：左 24 右 13、标题 titleLarge SemiBold 跑马灯、声优 15/20 Medium alpha 0.72。 */
@Composable
private fun TitleRow(playback: PlaybackViewModel, library: LibraryViewModel, track: Track, onMore: () -> Unit) {
    val work = library.workOf(track.uri)
    val floating by PlaybackBus.floating.collectAsStateWithLifecycle()
    val setFloating = rememberFloatingToggle(playback)
    val voices = work?.voices?.joinToString("、")?.takeIf { it.isNotEmpty() }
        ?: work?.circle ?: track.artist.orEmpty()
    val content = MaterialTheme.colorScheme.onBackground
    Row(
        Modifier.fillMaxWidth().padding(start = Keyline, end = GlyphRowPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            AnimatedContent(
                targetState = track.title,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "title",
            ) { title ->
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = content,
                    maxLines = 1,
                    modifier = Modifier.basicMarquee().copyable(title),
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                voices,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium,
                ),
                color = content.copy(alpha = SECONDARY_ALPHA),
                maxLines = 1,
                modifier = Modifier.fillMaxWidth().basicMarquee().copyable(voices),
            )
        }
        Spacer(Modifier.width(12.dp))
        // Sona 此处是收藏与更多（同属 ButtonGroup）；asplayer 无曲目收藏，换悬浮歌词开关
        ButtonGroup(
            overflowIndicator = {},
            expandedRatio = PRESSED_EXPANDED_RATIO,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            groupToggle(
                checked = floating.enabled,
                icon = Icons.Rounded.PictureInPictureAlt,
                label = "悬浮歌词",
                size = BarButtonSize, iconSize = BarIconSize,
                inactiveAlpha = 1f,
            ) { setFloating(!floating.enabled) }
            groupButton(Icons.Rounded.MoreVert, "更多", BarButtonSize, BarIconSize, onMore)
        }
    }
}

/** 当前歌词行预览（LyricsPreview 位置）：居中一行，点开歌词页；无歌词不显示。 */
@Composable
private fun LyricsPreviewLine(playback: PlaybackViewModel, onOpen: () -> Unit) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val cues = playbackState.cues
    if (cues.isEmpty()) return
    val index = com.nlhaiuy.asplayer.core.Subtitles.indexAt(
        cues, playbackState.playerState.positionMs + playbackState.lyricOffset,
    )
    val text = cues.getOrNull(index)?.text?.lineSequence()?.firstOrNull().orEmpty()
    if (text.isBlank()) return
    Text(
        text,
        Modifier.fillMaxWidth().padding(horizontal = Keyline)
            .clickable(onClickLabel = "显示歌词", onClick = onOpen),
        style = MaterialTheme.typography.bodyLarge.copy(
            fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium,
        ),
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = SECONDARY_ALPHA),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
    )
}

/**
 * DefaultSeekBar：滑杆高 48、左右 24；时间在拇指下方 8（距滑杆顶 42），
 * 12/16 Medium tnum，右端 alpha 0.72、点按切换剩余/总时长（− 号）。
 */
@Composable
private fun SeekBar(playback: PlaybackViewModel) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val state = playbackState.playerState
    var dragging by remember { mutableStateOf<Float?>(null) }
    var showsTotal by rememberSaveable { mutableStateOf(false) }
    val duration = state.durationMs.coerceAtLeast(1)
    val fraction = dragging ?: (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)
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
            onChange = { dragging = it },
            onFinished = {
                dragging?.let {
                    if (playbackState.playerState.durationMs > 0) {
                        playback.seekTo((it * playbackState.playerState.durationMs).toLong())
                    }
                }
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
            Text(
                if (showsTotal) TextRules.time(state.durationMs)
                else "−" + TextRules.time(state.durationMs - shown),
                style = timeStyle,
                color = content.copy(alpha = SECONDARY_ALPHA),
                maxLines = 1,
                modifier = Modifier.clickable(
                    onClickLabel = if (showsTotal) "显示剩余时间" else "显示总时长",
                ) { showsTotal = !showsTotal },
            )
        }
    }
}

/**
 * DefaultTransportControls + PlayerTransport：五钮同属 ButtonGroup（按压变宽 0.12、邻钮让位），
 * 间距 transportGap 公式；播放键 72/图标 32、secondary 底，暂停时转 secondaryContainer 并动画过渡；
 * 上一/下一 56/28 无底色；随机/循环 44/22，未激活 alpha 0.72，激活 secondaryContainer 方角 12。
 */
@Composable
private fun Transport(playback: PlaybackViewModel) {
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
            groupToggle(
                checked = state.shuffle,
                icon = Icons.Rounded.Shuffle,
                label = if (state.shuffle) "关闭随机播放" else "随机播放",
                size = BarButtonSize, iconSize = BarIconSize,
            ) { playback.toggleShuffle() }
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
                        Icon(
                            if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            if (state.playing) "暂停" else "播放",
                            Modifier.size(PlayIconSize),
                        )
                    }
                },
                menuContent = {},
            )
            groupButton(Icons.Rounded.SkipNext, "下一曲", SkipButtonSize, SkipIconSize) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                playback.next()
            }
            groupToggle(
                checked = state.repeatMode != Player.REPEAT_MODE_OFF,
                icon = if (state.repeatMode == Player.REPEAT_MODE_ONE) {
                    Icons.Rounded.RepeatOne
                } else Icons.Rounded.Repeat,
                label = when (state.repeatMode) {
                    Player.REPEAT_MODE_ONE -> "单曲循环"
                    Player.REPEAT_MODE_ALL -> "列表循环"
                    else -> "不循环"
                },
                size = BarButtonSize, iconSize = BarIconSize,
            ) { playback.cycleRepeat() }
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

/** ButtonGroup 内的开关钮：未激活透明底（图标 alpha 见 inactiveAlpha），激活 secondaryContainer 方角 12。 */
private fun ButtonGroupScope.groupToggle(
    checked: Boolean,
    icon: ImageVector,
    label: String,
    size: Dp,
    iconSize: Dp,
    inactiveAlpha: Float = SECONDARY_ALPHA,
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
                checkedShape = RoundedCornerShape(CornerRadius),
            ),
            colors = IconToggleButtonColors(
                containerColor = Color.Transparent,
                contentColor = scheme.onBackground.copy(alpha = inactiveAlpha),
                disabledContainerColor = Color.Transparent,
                disabledContentColor = scheme.onBackground.copy(alpha = 0.38f),
                checkedContainerColor = scheme.secondaryContainer,
                checkedContentColor = scheme.onSecondaryContainer,
            ),
            interactionSource = source,
            modifier = Modifier.animateWidth(source).size(size),
        ) { Icon(icon, label, Modifier.size(iconSize)) }
    },
    menuContent = {},
)

/**
 * DefaultQueueBar：高 44、左右 24、上下 10；左队列钮，右定时与歌词一组（间距 8），
 * 定时运行中显示剩余时间文字钮（13 SemiBold tnum、内边距 12、激活态）。
 */
@Composable
private fun QueueBar(
    playback: PlaybackViewModel,
    isLyricsOpen: Boolean,
    onQueue: () -> Unit,
    onSleep: () -> Unit,
    onLyrics: () -> Unit,
) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val sleep by PlaybackBus.sleep.collectAsStateWithLifecycle()
    val content = MaterialTheme.colorScheme.onBackground
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Keyline, vertical = BarEdgeGap).height(BarButtonSize),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarButton(Icons.AutoMirrored.Rounded.QueueMusic, "播放列表", content, onQueue)
        Spacer(Modifier.weight(1f))
        // 读取进度使剩余时间随界面刷新
        playbackState.playerState.positionMs
        ButtonGroup(
            overflowIndicator = {},
            expandedRatio = PRESSED_EXPANDED_RATIO,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val current = sleep
            if (current is SleepMode.After) {
                customItem(
                    buttonGroupContent = {
                        val source = remember { MutableInteractionSource() }
                        val scheme = MaterialTheme.colorScheme
                        ToggleButton(
                            checked = true,
                            onCheckedChange = { onSleep() },
                            shapes = androidx.compose.material3.ToggleButtonShapes(
                                shape = CircleShape,
                                pressedShape = RoundedCornerShape(PressedCornerRadius),
                                checkedShape = RoundedCornerShape(CornerRadius),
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
                            modifier = Modifier.animateWidth(source).height(BarButtonSize)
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
                    },
                    menuContent = {},
                )
            } else {
                groupToggle(
                    checked = current != SleepMode.Off,
                    icon = Icons.Rounded.Bedtime,
                    label = "定时关闭",
                    size = BarButtonSize, iconSize = BarIconSize,
                    inactiveAlpha = 1f,
                    onClick = onSleep,
                )
            }
            groupToggle(
                checked = isLyricsOpen,
                icon = Icons.Rounded.Lyrics,
                label = "歌词",
                size = BarButtonSize, iconSize = BarIconSize,
                inactiveAlpha = 1f,
                onClick = onLyrics,
            )
        }
    }
}

/**
 * LyricsSheet 规格：顶栏（收起 + 40 封面 + 标题/声优 + 更多）、间隔 16、歌词区、
 * 间隔 16、同款进度条与主控制行、底部留白 24。进出动画 spring(damping 0.82, MediumLow)
 * 缩放 0.92/0.78→1、alpha 0.2→1、下移 16% 高度（LyricsSheetTransition）。
 */
@Composable
private fun LyricsPage(
    playback: PlaybackViewModel,
    library: LibraryViewModel,
    track: Track,
    onClose: () -> Unit,
    onMore: () -> Unit,
) {
    val work = library.workOf(track.uri)
    val voices = work?.voices?.joinToString("、")?.takeIf { it.isNotEmpty() }
        ?: work?.circle ?: track.artist.orEmpty()
    val content = MaterialTheme.colorScheme.onBackground
    val progress by animateFloatAsState(
        targetValue = 1f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
        label = "lyricsSheetTransition",
    )
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
            .graphicsLayer {
                val shown = progress.coerceIn(0f, 1f)
                transformOrigin = TransformOrigin(0.5f, 1f)
                scaleX = 0.92f + 0.08f * shown
                scaleY = 0.78f + 0.22f * shown
                alpha = (0.2f + 0.8f * shown).coerceIn(0f, 1f)
                translationY = size.height * 0.16f * (1f - shown)
            },
    ) {
        Row(
            Modifier.fillMaxWidth()
                .padding(start = GlyphRowPadding, top = BarEdgeGap, end = GlyphRowPadding)
                .height(BarButtonSize),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarButton(Icons.Rounded.KeyboardArrowDown, "关闭歌词", content, onClose)
            Cover(library.coverOf(track.uri), Modifier.padding(start = 4.dp).size(40.dp), corner = 8.dp)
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
            BarButton(Icons.Rounded.MoreVert, "更多", content, onMore)
        }
        Spacer(Modifier.height(16.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) { LyricsView(playback, library, onClose) }
        Spacer(Modifier.height(16.dp))
        SeekBar(playback)
        Spacer(Modifier.height(SectionGap))
        Transport(playback)
        Spacer(Modifier.height(24.dp))
    }
}
