package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.SharedTransitionLayout
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.animation.DecelerateInterpolator
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.nlhaiuy.asplayer.LibraryViewModel
import com.nlhaiuy.asplayer.OnlineViewModel
import com.nlhaiuy.asplayer.PlaybackViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** 列表底部需要让出的高度（导航条与悬浮播放条）。 */
internal val LocalBottomInset = compositionLocalOf<Dp> { 0.dp }

// Sona MiniPlayerHeight 70 + MiniPlayerBottomSpacing 4 + MiniPlayerContentSpacing 12
private val MINI_PLAYER_HEIGHT = 86.dp

@Composable
internal fun Page(key: NavKey, content: @Composable () -> Unit) {
    val coverKey = when (key) {
        is WorkKey -> localCoverKey(key.key)
        is OnlineWorkKey -> onlineCoverKey(key.id)
        is SiteWorkKey -> siteCoverKey(key.site, key.postKey)
        else -> null
    }
    val detail = coverKey != null
    CompositionLocalProvider(LocalPageId provides key.toString()) {
        // Navigation 3 转场前提：目的地不透明，否则下层透出与上层文字重叠。
        val container = if (detail) Modifier.sharedContainer(coverKey, detail = true) else Modifier
        Box(container.fillMaxSize().background(MaterialTheme.colorScheme.surface)) { content() }
    }
}

@Composable
fun AppRoot(playback: PlaybackViewModel, online: OnlineViewModel, library: LibraryViewModel) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val onlineState by online.uiState.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { online.flushFavorites() }

    // Navigation 3 教科书做法：返回栈由界面层持有，Navigator 显式传给各页面，
    // 导航事件在发生处直接操作返回栈；ViewModel 只准备状态。
    // 四分区模型：本地音声库、ASMRONE、JPASMR、ASMR18 同级，
    // 各自独立返回栈；同级切换只换显示的栈、无转场，各栈与页面保存状态保留。
    // 分区内小分区是页内状态；搜索/详情/播放列表是下钻目的地。
    // 四分区根部与小分区不注册返回拦截，系统返回直接退出。
    val localStack = rememberNavBackStack(NavSavedStateConfiguration, LibraryKey as NavKey)
    val asmrStack = rememberNavBackStack(NavSavedStateConfiguration, OnlineRootKey as NavKey)
    val jpStack = rememberNavBackStack(NavSavedStateConfiguration, SiteKey("jp") as NavKey)
    val a18Stack = rememberNavBackStack(NavSavedStateConfiguration, SiteKey("a18") as NavKey)
    val navigator = remember(localStack, asmrStack, jpStack, a18Stack) {
        Navigator(
            mapOf("local" to localStack, "asmr" to asmrStack, "jp" to jpStack, "a18" to a18Stack),
            initialTop = if (onlineState.online) onlineState.site else "local",
        )
    }
    val backStack = when (navigator.topLevel) {
        "asmr" -> asmrStack
        "jp" -> jpStack
        "a18" -> a18Stack
        else -> localStack
    }
    // 同级四分区切换/弹回分区根无转场：切换完成后清除标记，
    // 下钻进出（详情/搜索/播放列表）不置标记，保留缩放转场。
    val instantTransition = navigator.instantTransition
    LaunchedEffect(navigator.topLevel, navigator.top) {
        if (instantTransition) navigator.clearInstantTransition()
    }

    val cardOrigins = remember { mutableMapOf<String, String>() }
    // 从详情页离开或进入详情页的这一次切换
    val detailOnTop = navigator.top.let { it is WorkKey || it is OnlineWorkKey || it is SiteWorkKey }
    val wasDetailOnTop = remember { booleanArrayOf(false) }
    val detailFlight = remember(navigator.top) {
        (detailOnTop || wasDetailOnTop[0]).also { wasDetailOnTop[0] = detailOnTop }
    }

    // 上次崩溃留了没看过的日志，启动时提示一次
    CrashLogPrompt(onView = { navigator.openSettings() })

    val systemPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        if (it != null) {
            library.addRoot(it)
            navigator.closePicker()
        }
    }
    val mini = playbackState.playerState.track != null && navigator.top != PickerKey && navigator.top != NowPlayingKey
    val navigation = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    // 字体大小档位在 AppTheme 里缩放 typography 令牌（弹窗窗口不继承 LocalDensity 覆盖）
    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalBottomInset provides navigation + if (mini) MINI_PLAYER_HEIGHT else 0.dp) {
                    SharedTransitionLayout(Modifier.fillMaxSize()) {
                    CompositionLocalProvider(
                        LocalSharedScope provides this,
                        LocalCardOrigins provides cardOrigins,
                        LocalDetailFlight provides detailFlight,
                        LocalInstantTransition provides instantTransition,
                    ) {
                    // 页面级返回一律弹栈，不做预测性返回。先于页面内容注册，页内回退优先。
                    // 详情/搜索数据不在这里清：退场动画还没播完，清理延后到 onPop（页面离开组合后）。
                    NavigationBackHandler(
                        state = rememberNavigationEventState(NavigationEventInfo.None),
                        isBackEnabled = !navigator.atRoot,
                        onBackCompleted = { navigator.popTop() },
                    )
                    // 返回栈、页面状态与 ViewModel 仍由 Navigation 3 管理
                    val entries = rememberDecoratedNavEntries(
                        backStack = backStack,
                        entryDecorators = listOf(
                            rememberSaveableStateHolderNavEntryDecorator(),
                            rememberViewModelStoreNavEntryDecorator(),
                            // 详情数据清理延后到目的地真正移除后（官方 onPop：
                            // 弹栈且页面已离开组合才回调），退场动画期间内容保持完整
                            remember {
                                NavEntryDecorator<NavKey>(onPop = { contentKey ->
                                    when (val ck = contentKey as? String) {
                                        null -> Unit
                                        else -> when {
                                            ck.startsWith("onlineWork:") ->
                                                ck.removePrefix("onlineWork:").toLongOrNull()?.let { online.closeOnlineWork(it) }
                                            ck.startsWith("siteWork:") -> {
                                                val rest = ck.removePrefix("siteWork:")
                                                val site = rest.substringBefore(":")
                                                online.browse(site)?.close(rest.substringAfter(":"))
                                            }
                                            ck.startsWith("work:") -> library.closeWork(ck.removePrefix("work:"))
                                            ck.startsWith("onlineSearch:") ->
                                                ck.removePrefix("onlineSearch:").toLongOrNull()?.let { online.closeSearch(it) }
                                            ck.startsWith("siteSearch:") -> {
                                                val rest = ck.removePrefix("siteSearch:")
                                                rest.substringAfter(":").toLongOrNull()?.let {
                                                    online.browse(rest.substringBefore(":"))?.closeSearch(it)
                                                }
                                            }
                                        }
                                    }
                                }) { entry -> entry.Content() }
                            },
                        ),
                        entryProvider = entryProvider {
                            // 目的地不透明背景：官方默认转场的前提，避免上下层透出重叠
                            entry<LibraryKey> { key ->
                                Page(key) { LibraryScreen(library, online, playback, navigator, onSettings = { navigator.openSettings() }) { navigator.openPicker() } }
                            }
                            entry<LibrarySearchKey> { key ->
                                Page(key) { LibraryScreen(library, online, playback, navigator, onSettings = { navigator.openSettings() }, searchQuery = key.query) { navigator.openPicker() } }
                            }
                            entry<OnlineRootKey> { key -> Page(key) { OnlineHost(online, playback, navigator) { navigator.openSettings() } } }
                            entry<OnlineSearchKey>(clazzContentKey = { "onlineSearch:${it.id}" }) { key ->
                                Page(key) { OnlineSearchHost(online, navigator, key) { navigator.openSettings() } }
                            }
                            entry<OnlinePlaylistKey> { key -> Page(key) { OnlinePlaylistHost(online, navigator, key) { navigator.openSettings() } } }
                            entry<OnlineKey> { key -> Page(key) { OnlineLegacyHost(online, navigator, key) { navigator.openSettings() } } }
                            entry<SiteKey> { key -> Page(key) { online.browse(key.site)?.let { browse -> SiteHost(online, browse, navigator) { navigator.openSettings() } } } }
                            entry<SiteSearchKey>(clazzContentKey = { "siteSearch:${it.site}:${it.id}" }) { key ->
                                Page(key) { online.browse(key.site)?.let { browse -> SiteSearchHost(online, browse, key, navigator) { navigator.openSettings() } } }
                            }
                            entry<OnlineWorkKey>(clazzContentKey = { "onlineWork:${it.id}" }) { key -> Page(key) { OnlineWorkHost(online, playback, navigator, key.id) } }
                            entry<SiteWorkKey>(clazzContentKey = { "siteWork:${it.site}:${it.postKey}" }) { key -> Page(key) { SiteWorkHost(online, navigator, key.site, key.postKey) } }
                            entry<WorkKey>(clazzContentKey = { "work:${it.key}" }) { key ->
                                Page(key) {
                                    library.work(key.key)?.let { WorkScreen(library, online, playback, it, navigator) }
                                        ?: LibraryScreen(library, online, playback, navigator, onSettings = { navigator.openSettings() }) { navigator.openPicker() }
                                }
                            }
                            entry<SettingsKey> { key ->
                                Page(key) { SettingsScreen(library, online, playback, { navigator.closeSettings() }) { navigator.openPicker() } }
                            }
                            entry<PickerKey> { key ->
                                Page(key) { FolderPicker(library, playback, { navigator.closePicker() }) { systemPicker.launch(null) } }
                            }
                            entry<NowPlayingKey> { key ->
                                Page(key) {
                                    NowPlaying(playback,
                                        library,
                                        onClose = { navigator.closeNowPlaying() },
                                        onOpenWork = { library.openWork(it); navigator.openWork(it) },
                                        onOpenOnline = {
                                            playbackState.playerState.track?.let { track ->
                                                online.openOnlineFromTrack(track.uri)?.let { target ->
                                                    target.workId?.let { navigator.openOnlineWork(it) }
                                                    target.postKey?.let { navigator.openSiteWork(target.site, it) }
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        },
                    )
                    NavContent(backStack, entries, instantTransition)
                    }
                    }
                }

                if (mini) {
                    // Sona 栏下渐隐 scrim：高 clearance+32、surface alpha 0→0.85
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(106.dp)
                            .background(
                                Brush.verticalGradient(
                                    0f to MaterialTheme.colorScheme.surface.copy(alpha = 0f),
                                    1f to MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                ),
                            ),
                    )
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .navigationBarsPadding().padding(bottom = 4.dp),
                    ) { MiniPlayer(playback, library) { navigator.openNowPlaying() } }
                }

        }
    }

    UpdateDialog(playback)
    Box(Modifier.fillMaxSize()) { UpdateBanner(playback, Modifier.align(Alignment.TopCenter)) }

    (playbackState.message ?: onlineState.message ?: libraryState.message)?.let { message ->
        AlertDialog(
            onDismissRequest = { playback.clearMessage(); online.clearMessage(); library.clearMessage() },
            confirmButton = {
                TextButton({ playback.clearMessage(); online.clearMessage(); library.clearMessage() }, ButtonDefaults.shapes()) { Text("好") }
            },
            text = { Text(message) },
        )
    }
}

/**
 * 迷你播放器按 Sona 源码规格重置（MiniPlayer.kt / MiniPlayerComponents.kt /
 * PlayerDimensions.kt / MiniPlayerBackground.kt，只取数值重写）：
 * 高 70、横向边距 12、底距 4、圆角 28（extraLarge）、surfaceContainerHigh 底；
 * 内容 padding 左 8 右 4 上下 8；封面区 52（42 圆形封面 + 1dp 边框 + 波浪进度环）；
 * 标题 titleMedium Bold 跑马灯、副行 bodySmall，文字列横向 padding 10；
 * 播放/下一曲 48 钮组间距 4、按压变宽 expandedRatio 0.12，播放图标 24、下一曲 20，
 * 播放容器色 secondary、暂停切 secondaryContainer（defaultEffectsSpec 动画）。
 * 左右滑切歌：跟手 0.6、武装阈值宽 15%、橡皮筋上限宽 27%、回弹 240ms
 * DecelerateInterpolator(1.6)，侧边指示盘 40/图标 20/环宽 2.5。
 * 震动按 Sona MiniPlayerComponents/RubberBand/Haptics 触发逻辑（只取逻辑重写）：
 * 播放/下一曲点按 CONTEXT_CLICK（performPressTick）；滑动越过武装阈值双向都震，
 * API 34+ 武装 GESTURE_THRESHOLD_ACTIVATE、解除 GESTURE_THRESHOLD_DEACTIVATE，
 * 以下 CLOCK_TICK；甩动切歌但未武装过时松手补 CLOCK_TICK，武装切歌不重复震；
 * 拖动开始/取消/回弹/点栏身打开不震。Sona 另有应用内震动开关（默认开），
 * asplayer 无此设置，走 View.performHapticFeedback 跟随系统触感设置。
 */
@Composable
private fun MiniPlayer(playback: PlaybackViewModel, library: LibraryViewModel, onOpen: () -> Unit) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val state = playbackState.playerState
    val track = state.track ?: return
    val scope = rememberCoroutineScope()
    val offsetX = remember { Animatable(0f) }
    var playerWidth by remember { mutableIntStateOf(0) }
    val latestPrevious by rememberUpdatedState(playback::previous)
    val latestNext by rememberUpdatedState(playback::next)
    val settleSpec = tween<Float>(240, easing = Easing(DecelerateInterpolator(1.6f)::getInterpolation))
    val arm = playerWidth * 0.15f
    val view = LocalView.current

    fun rubber(pull: Float, width: Float): Float {
        // Sona rubberBandOffset：arm 内线性跟手，arm 外按 limit 渐近
        val a = width * 0.15f
        val limit = width * (0.27f - 0.15f)
        val x = pull * 0.6f
        val ax = abs(x)
        val over = ax - a
        val y = if (ax <= a) ax else a + limit * over / (over + limit)
        return y * x.sign
    }

    Box(
        Modifier.fillMaxWidth().height(70.dp).padding(horizontal = 12.dp)
            .onSizeChanged { playerWidth = it.width }
            .pointerInput(Unit) {
                var dragPull = 0f
                var dragOffset = 0f
                var armed = false
                val tracker = VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = {
                        dragOffset = offsetX.value
                        dragPull = if (playerWidth > 0) dragOffset / 0.6f else 0f
                        armed = false
                        tracker.resetTracking()
                    },
                    onDragCancel = { scope.launch { offsetX.animateTo(0f, settleSpec) } },
                    onHorizontalDrag = { change, amount ->
                        tracker.addPosition(change.uptimeMillis, change.position)
                        dragPull += amount
                        dragOffset = rubber(dragPull, playerWidth.toFloat())
                        val armPx = playerWidth * 0.15f
                        val reachedArm = armPx > 0f && abs(dragOffset) >= armPx
                        // 越过武装阈值双向都震：武装/解除手感不同（API 34+），以下统一 CLOCK_TICK
                        if (reachedArm != armed) {
                            view.performHapticFeedback(
                                when {
                                    Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                                        HapticFeedbackConstants.CLOCK_TICK
                                    reachedArm -> HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE
                                    else -> HapticFeedbackConstants.GESTURE_THRESHOLD_DEACTIVATE
                                },
                            )
                        }
                        armed = reachedArm
                        val target = dragOffset
                        scope.launch { offsetX.snapTo(target) }
                    },
                    onDragEnd = {
                        val outward = tracker.calculateVelocity().x / 1000f * dragOffset.sign
                        val velocityThreshold = 0.73f * -8.25f + 8.5f
                        val shouldSkip = (abs(dragOffset) > 50f && outward > velocityThreshold) || armed
                        if (shouldSkip) {
                            // 武装切歌已在越阈时震过；甩动未武装的松手补一次 CLOCK_TICK
                            if (!armed && dragOffset != 0f) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            }
                            if (dragOffset > 0) latestPrevious() else if (dragOffset < 0) latestNext()
                        }
                        scope.launch { offsetX.animateTo(0f, settleSpec) }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        if (arm > 0f && offsetX.value != 0f) {
            MiniSkipIndicator(offset = { offsetX.value }, arm = arm)
        }
        Surface(
            onClick = onOpen,
            modifier = Modifier.fillMaxWidth().height(70.dp)
                .absoluteOffset { IntOffset(offsetX.value.roundToInt(), 0) },
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Row(
                Modifier.fillMaxSize().padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 封面 + 波浪进度环
                Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                    CircularWavyProgressIndicator(
                        progress = {
                            if (state.durationMs > 0) {
                                (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f)
                            } else 0f
                        },
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.18f),
                        amplitude = if (state.playing) {
                            WavyProgressIndicatorDefaults.indicatorAmplitude
                        } else {
                            { 0f }
                        },
                    )
                    Box(
                        Modifier.size(42.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Cover(library.coverOf(track.uri), Modifier.fillMaxSize(), corner = 21.dp) }
                }
                val work = library.workOf(track.uri)
                val subtitle = work?.voices?.joinToString("、")?.takeIf { it.isNotEmpty() }
                    ?: work?.circle ?: track.artist?.takeIf { it.isNotBlank() }
                    ?: work?.title ?: track.album.orEmpty()
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    AnimatedContent(
                        targetState = track.title,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "miniTitle",
                    ) { title ->
                        Text(
                            title,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            modifier = Modifier.basicMarquee(),
                        )
                    }
                    AnimatedContent(
                        targetState = subtitle,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "miniSubtitle",
                    ) { text ->
                        Text(
                            text,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier.basicMarquee(),
                        )
                    }
                }
                val paused = !state.playing
                val playContainer by animateColorAsState(
                    if (paused) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.secondary,
                    MaterialTheme.motionScheme.defaultEffectsSpec(), label = "miniPlayContainer",
                )
                val playContent by animateColorAsState(
                    if (paused) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSecondary,
                    MaterialTheme.motionScheme.defaultEffectsSpec(), label = "miniPlayContent",
                )
                ButtonGroup(
                    overflowIndicator = {},
                    expandedRatio = 0.12f,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    item {
                        val source = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = {
                                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                                playback.toggle()
                            },
                            shapes = IconButtonDefaults.shapes(
                                shape = CircleShape,
                                pressedShape = RoundedCornerShape(8.dp),
                            ),
                            colors = IconButtonColors(playContainer, playContent, playContainer, playContent),
                            interactionSource = source,
                            modifier = Modifier.animateWidth(source).size(48.dp),
                        ) {
                            Icon(
                                if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                if (state.playing) "暂停" else "播放",
                                Modifier.size(24.dp),
                            )
                        }
                    }
                    item {
                        val source = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = {
                                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                                playback.next()
                            },
                            shapes = IconButtonDefaults.shapes(
                                shape = CircleShape,
                                pressedShape = RoundedCornerShape(8.dp),
                            ),
                            colors = IconButtonColors(
                                MaterialTheme.colorScheme.surfaceContainerHighest,
                                MaterialTheme.colorScheme.onSurface,
                                MaterialTheme.colorScheme.surfaceContainerHighest,
                                MaterialTheme.colorScheme.onSurface,
                            ),
                            interactionSource = source,
                            modifier = Modifier.animateWidth(source).size(48.dp),
                        ) { Icon(Icons.Rounded.SkipNext, "下一曲", Modifier.size(20.dp)) }
                    }
                }
            }
        }
    }
}

/** 滑动切歌侧边指示盘：40 盘、20 图标、2.5 环宽，武装时填充 primary 并放大 1.1。 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.MiniSkipIndicator(offset: () -> Float, arm: Float) {
    val toPrevious = offset() > 0f
    val armed = abs(offset()) >= arm
    val disc by animateColorAsState(
        if (armed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
        MaterialTheme.motionScheme.fastEffectsSpec(), label = "skipDisc",
    )
    val glyph by animateColorAsState(
        if (armed) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
        MaterialTheme.motionScheme.fastEffectsSpec(), label = "skipIcon",
    )
    val armedScale by animateFloatAsState(
        if (armed) 1.1f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "skipScale",
    )
    val ring = MaterialTheme.colorScheme.primary
    val ringTrack = ring.copy(alpha = 0.2f)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .align(if (toPrevious) Alignment.CenterStart else Alignment.CenterEnd)
            .absoluteOffset {
                val room = abs(offset())
                val inset = ((room - 40.dp.toPx()) / 2f).roundToInt()
                IntOffset(if (toPrevious) inset else -inset, 0)
            }
            .graphicsLayer {
                val shown = (abs(offset()) / arm).coerceIn(0f, 1f)
                alpha = (shown * 2f).coerceAtMost(1f)
                scaleX = lerp(0.6f, 1f, shown) * armedScale
                scaleY = scaleX
            }
            .size(40.dp)
            .drawBehind {
                val stroke = 2.5.dp.toPx()
                drawCircle(disc, radius = size.minDimension / 2f - stroke)
                val arcSize = Size(size.width - stroke, size.height - stroke)
                val topLeft = Offset(stroke / 2f, stroke / 2f)
                val nearness = (abs(offset()) / arm).coerceIn(0f, 1f)
                drawArc(ringTrack, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
                drawArc(
                    ring, -90f, 360f * nearness, false, topLeft, arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            },
    ) {
        Icon(
            if (toPrevious) Icons.Rounded.SkipPrevious else Icons.Rounded.SkipNext,
            null, tint = glyph, modifier = Modifier.size(20.dp),
        )
    }
}
