package com.nlhaiuy.asplayer.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntryDecorator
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

internal const val TRANSITION_MS = 300
internal const val FORWARD_SCALE = 0.96f
internal const val POP_SCALE = 0.96f
internal const val PREDICTIVE_TARGET_SCALE = 0.92f

/** 全应用转场统一缓动（页面下钻、文件夹、播放/暂停图标共用）；预测性返回为手势 seek 用线性，例外。 */
internal val TRANSITION_EASING = androidx.compose.animation.core.FastOutSlowInEasing

/**
 * AnimatedContent 统一转场（文件夹切换、播放/暂停图标）：与页面下钻同一
 * 时长/缓动/缩放数值，无淡入淡出，上层不透明垫底。
 */
internal fun unifiedContentTransform(): ContentTransform = ContentTransform(
    scaleIn(tween(TRANSITION_MS, easing = TRANSITION_EASING), initialScale = FORWARD_SCALE),
    scaleOut(tween(TRANSITION_MS, easing = TRANSITION_EASING), targetScale = POP_SCALE),
    targetContentZIndex = 1f,
)

/** 预测性返回缩放随手势进度线性插值：轻划只缩一点，取消逆向弹回。 */
internal fun predictiveScale(progress: Float): Float =
    1f - (1f - PREDICTIVE_TARGET_SCALE) * progress.coerceIn(0f, 1f)

@Composable
private fun Page(key: NavKey, content: @Composable () -> Unit) {
    // Navigation 3 转场前提：目的地不透明，否则下层透出与上层文字重叠。
    val name = describeKey(key)
    CompositionLocalProvider(LocalPageName provides name) {
        Box(Modifier.fillMaxSize().traceTransition(name).background(MaterialTheme.colorScheme.surface)) { content() }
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
    // 四分区模型：本地音声库、asmr.one、japaneseasmr、asmr18.fans 同级，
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
            Box(Modifier.fillMaxSize().recordTouches(tracing, LocalView.current)) {
                CompositionLocalProvider(LocalBottomInset provides navigation + if (mini) MINI_PLAYER_HEIGHT else 0.dp) {
                    NavDisplay(
                        backStack = backStack,
                        onBack = {
                            // 页面级返回一律弹栈。下钻目的地自带参数、根部小分区是页内状态，
                            // 弹栈不需状态回滚。详情/搜索数据不在这里清：退场动画还没播完，
                            // 立刻清会让正在缩小的页面变空白。清理延后到 onPop（页面离开组合后）。
                            navigator.popTop()
                        },
                        // 官方 transitionSpec 接口配 300ms：默认转场约 700ms 且缩到
                        // 70% 后滞留（录屏/日志实证）。预测性返回用线性 tween，
                        // NavDisplay 按手势进度 seek：轻划只缩一点跟手、松手取消
                        // 逆向弹回，长划完成剩余比例，不再整段播放。
                        // 缩放数值用上版本（前进/按钮返回 0.96、预测性 0.92），不做淡入淡出（上层不透明，
                        // 下层垫底静止，避免双向交叉重影）；只保留 300ms 时长。
                        transitionSpec = {
                            if (instantTransition) {
                                // 同级四分区切换/弹回分区根：无转场
                                ContentTransform(EnterTransition.None, ExitTransition.None)
                            } else ContentTransform(
                                scaleIn(tween(TRANSITION_MS, easing = TRANSITION_EASING), initialScale = FORWARD_SCALE),
                                ExitTransition.KeepUntilTransitionsFinished,
                                targetContentZIndex = 1f,
                            )
                        },
                        popTransitionSpec = {
                            ContentTransform(
                                EnterTransition.None,
                                scaleOut(tween(TRANSITION_MS, easing = TRANSITION_EASING), targetScale = POP_SCALE),
                                targetContentZIndex = -1f,
                            )
                        },
                        predictivePopTransitionSpec = {
                            ContentTransform(
                                EnterTransition.None,
                                scaleOut(tween(TRANSITION_MS, easing = LinearEasing), targetScale = PREDICTIVE_TARGET_SCALE),
                                targetContentZIndex = -1f,
                            )
                        },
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
                            entry<OnlineSearchKey>(clazzContentKey = { "onlineSearch:${it.id}" }, metadata = emptyMap()) { key ->
                                Page(key) { OnlineSearchHost(online, navigator, key) { navigator.openSettings() } }
                            }
                            entry<OnlinePlaylistKey> { key -> Page(key) { OnlinePlaylistHost(online, navigator, key) { navigator.openSettings() } } }
                            entry<OnlineKey> { key -> Page(key) { OnlineLegacyHost(online, navigator, key) { navigator.openSettings() } } }
                            entry<SiteKey> { key -> Page(key) { online.browse(key.site)?.let { browse -> SiteHost(online, browse, navigator) { navigator.openSettings() } } } }
                            entry<SiteSearchKey>(clazzContentKey = { "siteSearch:${it.site}:${it.id}" }, metadata = emptyMap()) { key ->
                                Page(key) { online.browse(key.site)?.let { browse -> SiteSearchHost(online, browse, key, navigator) { navigator.openSettings() } } }
                            }
                            entry<OnlineWorkKey>(clazzContentKey = { "onlineWork:${it.id}" }, metadata = emptyMap()) { key -> Page(key) { OnlineWorkHost(online, playback, navigator, key.id) } }
                            entry<SiteWorkKey>(clazzContentKey = { "siteWork:${it.site}:${it.postKey}" }, metadata = emptyMap()) { key -> Page(key) { SiteWorkHost(online, navigator, key.site, key.postKey) } }
                            entry<WorkKey>(clazzContentKey = { "work:${it.key}" }, metadata = emptyMap()) { key ->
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
                                                    navigator.showTop(target.site, instant = false)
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
                    TraceShown("播放栏")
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
