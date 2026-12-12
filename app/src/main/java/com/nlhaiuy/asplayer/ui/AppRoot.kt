package com.nlhaiuy.asplayer.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.material3.CircularProgressIndicator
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
import com.nlhaiuy.asplayer.diagnostics.DebugLog
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** 列表底部需要让出的高度（导航条与悬浮播放条）。 */
internal val LocalBottomInset = compositionLocalOf<Dp> { 0.dp }

private val MINI_PLAYER_HEIGHT = 76.dp

@Composable
private fun Page(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) { content() }
}

/**
 * TEMP-DIAG 临时检测工具（查完删除）：检测四条导航路径的转场问题。
 * 路径分类：进作品页 / 作品页返回 / 进设置 / 设置返回，其余导航只记一行。
 * 每条路径记录：转场参数（全幅滑动、下层 1/4 视差、无淡入淡出、300ms）、
 * 页面背景（目的地透明 alpha=0、根 Surface 不透明，下层可能透出）、
 * 封面 crossfade（详情封面关、列表封面开）、转场 400ms 内帧耗时
 * （帧数、最大帧间隔、>32ms 掉帧数）。
 * 判读规则：
 * - 最大帧间隔 >50ms 或掉帧 >=3：转场卡顿/影子残留多半是掉帧造成；
 * - 帧正常但仍见下层透出：透明背景必然结果，非转场 bug；
 * - 进/出作品页帧正常且无透出异常：封面影子已修复，可删本工具；
 * - 设置路径异常而作品路径正常：问题在设置页自身组合/加载，不在转场。
 */
@Composable
private fun TempDiagNav(navigator: Navigator) {
    val top = navigator.top
    val topLevel = navigator.topLevel
    val depth = navigator.stack.size
    var prev by remember { mutableStateOf<Pair<String, NavKey?>?>(null) }
    LaunchedEffect(topLevel, top, depth) {
        val from = prev?.second
        prev = topLevel to top
        if (from == null && prev != null) return@LaunchedEffect
        fun isWork(k: NavKey?) = k is WorkKey || k is OnlineWorkKey || k is SiteWorkKey
        val path = when {
            isWork(top) && !isWork(from) -> "进作品页"
            isWork(from) && !isWork(top) -> "作品页返回"
            top is SettingsKey -> "进设置"
            from is SettingsKey -> "设置返回"
            else -> "其他导航"
        }
        DebugLog.log("temp-diag") {
            "$path $from -> $top 顶层=$topLevel 栈深=$depth " +
                "转场=全幅滑动/下层1/4视差/无淡入淡出/300ms " +
                "背景=目的地透明alpha0/根Surface不透明/下层可能透出 " +
                "封面crossfade=详情关/列表开"
        }
        if (path == "其他导航") return@LaunchedEffect
        var frames = 0
        var maxMs = 0L
        var jank = 0
        var last = withFrameNanos { it }
        val start = last
        while ((last - start) / 1_000_000 < 400) {
            val now = withFrameNanos { it }
            val ms = (now - last) / 1_000_000
            if (ms > maxMs) maxMs = ms
            if (ms > 32) jank++
            frames++
            last = now
        }
        DebugLog.log("temp-diag") {
            "$path 帧检测: 帧数=$frames 最大帧间隔=${maxMs}ms 掉帧(>32ms)=$jank " +
                if (maxMs > 50 || jank >= 3) "判定=转场卡顿" else "判定=帧正常"
        }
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
    // 栈底系统返回：回上一顶层（站点栈底不直接跳音声库、不丢站点状态）；
    // 没有上一顶层时不拦截、按系统默认退出。栈内返回由 NavDisplay 弹本栈。
    BackHandler(enabled = navigator.atRoot && navigator.previousTop != null) {
        navigator.backToPreviousTop()?.let { online.selectSource(it) }
    }

    TempDiagNav(navigator) // TEMP-DIAG 临时检测，查完删除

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
                            is LibrarySearchKey -> library.setQuery(
                                (navigator.stack.lastOrNull { it is LibrarySearchKey } as? LibrarySearchKey)?.query.orEmpty()
                            )
                            else -> Unit
                        }
                    },
                    // 全幅横向滑动 + 下层视差，不淡入淡出：旧转场只滑 1/3 幅宽却整页淡出，
                    // 页面近乎静止地变透明，作品页大封面在列表上留一层影子残留。
                    // 每页已有不透明背景，全幅滑动即可干净遮挡（官方 activity 转场做法）。
                    transitionSpec = {
                        slideInHorizontally(tween(300)) { it } togetherWith
                            slideOutHorizontally(tween(300)) { -it / 4 }
                    },
                    popTransitionSpec = {
                        slideInHorizontally(tween(300)) { -it / 4 } togetherWith
                            slideOutHorizontally(tween(300)) { it }
                    },
                    predictivePopTransitionSpec = {
                        slideInHorizontally(tween(300)) { -it / 4 } togetherWith
                            slideOutHorizontally(tween(300)) { it }
                    },
                    entryDecorators = listOf(
                        rememberSaveableStateHolderNavEntryDecorator(),
                        rememberViewModelStoreNavEntryDecorator(),
                    ),
                    entryProvider = entryProvider {
                        // 目的地不垫不透明背景（用户要求恢复透明背景；转场全幅滑动无淡出）
                        entry<LibraryKey> {
                            Page { LibraryScreen(library, online, playback, navigator, onSettings = { navigator.openSettings() }) { navigator.openPicker() } }
                        }
                        entry<LibrarySearchKey> { key ->
                            LaunchedEffect(key) { library.setQuery(key.query) }
                            Page { LibraryScreen(library, online, playback, navigator, onSettings = { navigator.openSettings() }) { navigator.openPicker() } }
                        }
                        entry<OnlineKey> { key -> Page { OnlineHost(online, playback, navigator, key) { navigator.openSettings() } } }
                        entry<SiteKey> { key -> Page { online.browse(key.site)?.let { browse -> SiteHost(online, browse, navigator) { navigator.openSettings() } } } }
                        entry<OnlineWorkKey> { key -> Page { OnlineWorkHost(online, playback, navigator, key.id) } }
                        entry<SiteWorkKey> { key -> Page { SiteWorkHost(online, navigator, key.site, key.postKey) } }
                        entry<WorkKey> { key ->
                            Page {
                                library.work(key.key)?.let { WorkScreen(library, online, playback, it, navigator) }
                                    ?: LibraryScreen(library, online, playback, navigator, onSettings = { navigator.openSettings() }) { navigator.openPicker() }
                            }
                        }
                        entry<SettingsKey> {
                            Page { SettingsScreen(library, online, playback, { navigator.closeSettings() }) { navigator.openPicker() } }
                        }
                        entry<PickerKey> {
                            Page { FolderPicker(library, playback, { navigator.closePicker() }) { systemPicker.launch(null) } }
                        }
                        entry<NowPlayingKey> {
                            Page {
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
