package com.nlhaiuy.asplayer.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.FilledTonalIconButton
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
import kotlinx.coroutines.delay
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.nlhaiuy.asplayer.LibraryViewModel
import com.nlhaiuy.asplayer.OnlineViewModel
import com.nlhaiuy.asplayer.PlaybackViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** 列表底部需要让出的高度（导航条与悬浮播放条）。 */
internal val LocalBottomInset = compositionLocalOf<Dp> { 0.dp }

private val MINI_PLAYER_HEIGHT = 76.dp

/** 前进/按钮返回/预测性返回统一时长。 */
internal const val NAV_TRANSITION_MS = 300

/**
 * 预测性返回预览的缩放终点：上层只缩到 0.9 露出下层。
 * 官方默认 scaleOut(0.7) + spring 在轻滑时 seek 分数一小段就接近终点，
 * 页面缩成一截停在画面里（日志最小缩放 0.702、停滞 58ms）。
 */
internal const val PREDICTIVE_EXIT_SCALE = 0.9f
internal const val PREDICTIVE_ENTER_SCALE = 0.95f

/**
 * 前进/按钮返回的页面缩放：全程不透明，只缩放不淡入淡出。
 * 整页 fadeIn 时上层半透明，不透明背景也挡不住下层透出，
 * 两页文字重叠成重影（播放列表进出录屏实证）；alpha 混合本身就是叠加。
 */
internal const val NAV_PAGE_SCALE = 0.98f

@Composable
private fun Page(key: NavKey, content: @Composable () -> Unit) {
    // Navigation 3 转场前提：目的地不透明，否则下层透出与上层文字重叠。
    Box(Modifier.fillMaxSize().traceTransition(describeKey(key)).background(MaterialTheme.colorScheme.surface)) { content() }
}

@Composable
fun AppRoot(playback: PlaybackViewModel, online: OnlineViewModel, library: LibraryViewModel) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val onlineState by online.uiState.collectAsStateWithLifecycle()
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { online.flushFavorites() }

    // Navigation 3 教科书做法：返回栈由界面层持有，Navigator 显式传给各页面，
    // 导航事件在发生处直接操作返回栈；ViewModel 只准备状态。
    // 音声库常驻栈底（保住列表滚动位置），在线页/作品页/设置/文件夹选择叠在其上。
    // 多底栈（Navigation 3 官方模式）：本地、asmr.one、各站点各自独立返回栈，
    // 切换顶层只换显示的栈，各栈与页面保存状态保留，切回不重载。
    val localStack = rememberNavBackStack(NavSavedStateConfiguration, LibraryKey as NavKey)
    val asmrStack = rememberNavBackStack(NavSavedStateConfiguration, OnlineKey() as NavKey)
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
    // 栈底系统返回：官方多底栈规则回首页本地，不回上一个站点
    // （asmr 栈底返回曾跳 jp/a18）；已在本地不拦截、按系统默认退出。
    // 栈内返回由 NavDisplay 弹本栈。
    BackHandler(enabled = navigator.atRoot && navigator.rootBackTarget != null) {
        navigator.backToHome()?.let { online.selectSource(it) }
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
    val tracing = libraryState.settings.debugLog
    CompositionLocalProvider(LocalUiTracing provides tracing) {
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().recordTouches(tracing)) {
                CompositionLocalProvider(LocalBottomInset provides navigation + if (mini) MINI_PLAYER_HEIGHT else 0.dp) {
                    NavDisplay(
                        backStack = backStack,
                        onBack = {
                            // 页面级返回一律弹栈，再同步清理 ViewModel 里对应的详情状态
                            val popped = navigator.popTop()
                            when (popped) {
                                is WorkKey -> library.closeWork()
                                is OnlineWorkKey -> if (navigator.stack.none { it is OnlineWorkKey }) online.closeOnlineWork()
                                is SiteWorkKey -> if (navigator.stack.none { it is SiteWorkKey && it.site == popped.site }) {
                                    online.browse(popped.site)?.close()
                                }
                                // 子层级列表弹栈（如 playlist -> lists）：状态对齐新栈顶列表，
                                // 不能靠下层 LaunchedEffect 是否重跑
                                is OnlineKey -> (navigator.top as? OnlineKey)?.let {
                                    online.applyOnlineList(it.source, it.query, it.progress, it.search)
                                }
                                is LibrarySearchKey -> library.setQuery(
                                    (navigator.stack.lastOrNull { it is LibrarySearchKey } as? LibrarySearchKey)?.query.orEmpty()
                                )
                                else -> Unit
                            }
                        },
                        // 前进：新页全程不透明、从 0.98 放大到位盖住旧页，旧页垫底到转场结束。
                        // 返回：旧页全程不透明、缩到 0.98 露出下层，下层静止垫底。
                        // 两条路径都不做整页 alpha 淡入淡出——淡入中的上层半透明，
                        // 下层必然透出与上层文字重叠（重影），不透明背景救不了。
                        transitionSpec = {
                            ContentTransform(
                                targetContentEnter = scaleIn(tween(NAV_TRANSITION_MS), initialScale = NAV_PAGE_SCALE),
                                initialContentExit = fadeOut(tween(1, delayMillis = NAV_TRANSITION_MS)),
                                targetContentZIndex = 1f,
                            )
                        },
                        popTransitionSpec = {
                            ContentTransform(
                                targetContentEnter = fadeIn(tween(1)),
                                initialContentExit = scaleOut(tween(NAV_TRANSITION_MS), targetScale = NAV_PAGE_SCALE),
                                targetContentZIndex = -1f,
                            )
                        },
                        // 预测性返回恢复缩放预览，但与手势进度对齐：NavDisplay 用手势进度
                        // seek 这条转场，线性 tween 使 seek 分数 = 手势进度，缩放严格跟手——
                        // 轻滑只缩一点露出下层预览，松手取消原路弹回、确认按剩余比例走完，
                        // 长滑进度大直接完成；上下层同一时长同一 easing，不会一层先到位停留。
                        // 下层 zIndex 压低，保证缩小的上层盖在预览页之上。
                        predictivePopTransitionSpec = {
                            ContentTransform(
                                // 同样只缩放不淡化：上层不透明缩小露出下层预览，
                                // 淡化会让两页半透明重叠成重影。
                                targetContentEnter = scaleIn(tween(NAV_TRANSITION_MS, easing = LinearEasing), initialScale = PREDICTIVE_ENTER_SCALE),
                                initialContentExit = scaleOut(tween(NAV_TRANSITION_MS, easing = LinearEasing), targetScale = PREDICTIVE_EXIT_SCALE),
                                targetContentZIndex = -1f,
                            )
                        },
                        entryDecorators = listOf(
                            rememberSaveableStateHolderNavEntryDecorator(),
                            rememberViewModelStoreNavEntryDecorator(),
                        ),
                        entryProvider = entryProvider {
                            // 目的地不透明背景：官方默认转场的前提，避免上下层透出重叠
                            entry<LibraryKey> { key ->
                                Page(key) { LibraryScreen(library, online, playback, navigator, onSettings = { navigator.openSettings() }) { navigator.openPicker() } }
                            }
                            entry<LibrarySearchKey> { key ->
                                LaunchedEffect(key) { library.setQuery(key.query) }
                                Page(key) { LibraryScreen(library, online, playback, navigator, onSettings = { navigator.openSettings() }) { navigator.openPicker() } }
                            }
                            entry<OnlineKey> { key -> Page(key) { OnlineHost(online, playback, navigator, key) { navigator.openSettings() } } }
                            entry<SiteKey> { key -> Page(key) { online.browse(key.site)?.let { browse -> SiteHost(online, browse, navigator) { navigator.openSettings() } } } }
                            entry<OnlineWorkKey> { key -> Page(key) { OnlineWorkHost(online, playback, navigator, key.id) } }
                            entry<SiteWorkKey> { key -> Page(key) { SiteWorkHost(online, navigator, key.site, key.postKey) } }
                            entry<WorkKey> { key ->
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
                                                    navigator.showTop(target.site)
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
                }

                if (mini) {
                    val surface = MaterialTheme.colorScheme.surface
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .background(Brush.verticalGradient(0f to Color.Transparent, 1f to surface))
                            .navigationBarsPadding(),
                    ) { MiniPlayer(playback, library) { navigator.openNowPlaying() } }
                }

                if (tracing) UiDiagnostics(navigator)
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

@Composable
private fun MiniPlayer(playback: PlaybackViewModel, library: LibraryViewModel, onOpen: () -> Unit) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val state = playbackState.playerState
    val track = state.track ?: return
    Surface(
        onClick = onOpen,
        // 下沿贴着导航栏区域：播放栏到小白条的间距，和小白条到屏幕底边的间距大致相等
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp),
        shape = RoundedCornerShape(32.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 3.dp,
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(library.coverOf(track.uri), Modifier.size(46.dp), corner = 23.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    (library.workOf(track.uri)?.title ?: track.album).orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // 播放和下一曲是一组按钮：按下一个，另一个让位
            val playSource = remember { MutableInteractionSource() }
            val nextSource = remember { MutableInteractionSource() }
            ButtonGroup(overflowIndicator = {}, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
            // 播放按钮外圈兼作进度条：细线、淡色轨道，不抢眼
            Box(Modifier.animateWidth(playSource).size(46.dp), Alignment.Center) {
                // 进度环是一圈沿按钮外缘的轮廓：按钮变宽时一起变成胶囊形
                ProgressOutline(
                    if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f,
                    Modifier.fillMaxSize(),
                    MaterialTheme.colorScheme.primary,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
                FilledTonalIconButton(playback::toggle, IconButtonDefaults.shapes(), Modifier.fillMaxSize().padding(4.dp), interactionSource = playSource) {
                    Icon(
                        if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (state.playing) "暂停" else "播放",
                    )
                }
            }
            }
            item {
            FilledTonalIconButton(
                playback::next,
                IconButtonDefaults.shapes(),
                Modifier.animateWidth(nextSource).size(46.dp),
                interactionSource = nextSource,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                ),
            ) {
                Icon(Icons.Rounded.SkipNext, "下一曲")
            }
            }
            }
        }
    }
}

/** 沿圆角矩形（高度的一半为圆角，即圆或胶囊）外缘画进度：淡色轨道加实色进度。 */
@Composable
private fun ProgressOutline(progress: Float, modifier: Modifier, color: Color, track: Color) {
    androidx.compose.foundation.Canvas(modifier) {
        val stroke = 2.5.dp.toPx()
        val rect = androidx.compose.ui.geometry.Rect(stroke / 2, stroke / 2, size.width - stroke / 2, size.height - stroke / 2)
        val path = androidx.compose.ui.graphics.Path().apply {
            addRoundRect(androidx.compose.ui.geometry.RoundRect(rect, androidx.compose.ui.geometry.CornerRadius(rect.height / 2)))
        }
        drawPath(path, track, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
        if (progress > 0f) {
            val measure = androidx.compose.ui.graphics.PathMeasure()
            measure.setPath(path, false)
            val part = androidx.compose.ui.graphics.Path()
            measure.getSegment(0f, measure.length * progress, part, true)
            drawPath(part, color, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        }
    }
}
