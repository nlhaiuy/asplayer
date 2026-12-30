@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.nlhaiuy.asplayer.ui

import androidx.compose.ui.res.painterResource
import com.nlhaiuy.asplayer.R
import androidx.compose.animation.SharedTransitionLayout
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.animation.DecelerateInterpolator
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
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
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.draw.shadow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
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
import com.nlhaiuy.asplayer.core.Track
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource

/**
 * 列表底部需要让出的高度（导航条与悬浮播放条）。
 * 下发的是稳定 State 持有者而非 Dp 值本身（审计 21 残余）：迷你栏进出
 * 动画逐帧只改持有者的值，provider 不再逐帧重组、CompositionLocal 值
 * 不再逐帧变化传播，只有真正读 .value 的叶子（列表内边距）失效。
 */
internal val LocalBottomInset =
    androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.runtime.State<Dp>> {
        androidx.compose.runtime.mutableStateOf(0.dp)
    }

// Sona MiniPlayerHeight 70 与 MiniPlayerContentSpacing 12（内容与迷你栏顶边的间距）。
private val MINI_PLAYER_BAR_HEIGHT = 70.dp
private val MINI_PLAYER_CONTENT_SPACING = 12.dp

/**
 * 迷你栏底部边距照 Glasmio `glasmioNavigationBarBottomMargin` 的计算搬入（不引库）：
 * 底部控件安全区 = navigationBars ∪ displayCutout 底边 ∪ 20dp 下限
 * （Glasmio PortraitLayoutSideMargin，union 取各边最大值），边距 = 安全区 − 底部
 * insets，下限 0。栏底边距屏底总高因此 = max(导航栏/挖孔底边, 20dp)：手势条
 * insets 小时补足到 20dp，三键导航 insets 大时边距为 0、紧贴导航栏上沿。
 * [bottomInset] 是 navigationBars ∪ displayCutout 底边合并后的底部高度。
 */
internal fun miniBottomMargin(bottomInset: Dp): Dp =
    (maxOf(bottomInset, 20.dp) - bottomInset).coerceAtLeast(0.dp)

// 迷你栏动画按 Sona BottomSheet 规格（只取数值/行为重写）：迷你与全屏是同一 sheet 的
// 三个停靠点（隐藏 0 / 迷你 clearance=底部 insets+边距+栏高 70 / 全屏），这里以 sheet 高度 Animatable
// 复刻进出与拖动；展开/收起交接见 AppRoot 的 reveal。
private val MiniSheetSoftSpec = spring<Dp>(Spring.DampingRatioNoBouncy, Spring.StiffnessLow)
private val MiniSheetSpec = spring<Dp>(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)
/**
 * reveal 是 0..1 的比例，栏位移 = (屏高-clearance) × reveal，约 700dp 量级。
 * Float spring 默认 visibilityThreshold 0.01，尾段 snap 到 0 时栏一帧跳约 7dp，
 * 正是返回落底「卡顿一下」的来源（Sona 的 sheet 高度是 Dp spring，阈值 0.01dp
 * 量级，无此跳变）。阈值压到 0.0005，snap 跳变约 0.35dp，不足一像素；
 * spring 规格（无回弹、StiffnessLow）与 Sona 一致，只改收尾精度。
 */
internal const val MINI_REVEAL_VISIBILITY_THRESHOLD = 0.0005f
private val MiniRevealSoftSpec = spring<Float>(
    Spring.DampingRatioNoBouncy,
    Spring.StiffnessLow,
    visibilityThreshold = MINI_REVEAL_VISIBILITY_THRESHOLD,
)

/** 打开到这一比例时迷你栏已淡完、全屏内容才开始淡入（Sona COLLAPSED_HAND_OFF）。 */
internal const val MINI_HAND_OFF = 0.25f

internal enum class MiniSheetAnchor { DISMISSED, COLLAPSED, EXPANDED }

/** sheet 在迷你停靠点以下的显露比例 0..1：scrim 与列表让位随它逐帧走。 */
internal fun miniPresence(value: Dp, collapsed: Dp): Float =
    if (collapsed <= 0.dp) 0f else (value / collapsed).coerceIn(0f, 1f)

/** sheet 从迷你停靠点向全屏打开的比例 0..1。 */
internal fun miniReveal(value: Dp, collapsed: Dp, expanded: Dp): Float =
    if (expanded <= collapsed) 0f else ((value - collapsed) / (expanded - collapsed)).coerceIn(0f, 1f)

/** 迷你栏在打开前 25% 内淡完（Sona collapsedContentAlpha）。 */
internal fun miniCollapsedAlpha(reveal: Float): Float =
    1f - (reveal / MINI_HAND_OFF).coerceAtMost(1f)

/** 全屏内容在打开 25% 后才淡入（Sona contentAlpha）。 */
internal fun miniContentAlpha(reveal: Float): Float =
    ((reveal - MINI_HAND_OFF) / (1f - MINI_HAND_OFF)).coerceIn(0f, 1f)

/**
 * 松手落位判定（Sona performFling）：[velocity] 为向上速度 px/s，阈值 250；
 * 速度不足时按位置中点判定，迷你停靠点一半以下 dismiss。
 */
internal fun miniSheetFlingTarget(value: Dp, collapsed: Dp, expanded: Dp, velocity: Float): MiniSheetAnchor =
    when {
        velocity > 250f -> MiniSheetAnchor.EXPANDED
        velocity < -250f ->
            if (value < collapsed) MiniSheetAnchor.DISMISSED else MiniSheetAnchor.COLLAPSED
        value <= collapsed / 2 -> MiniSheetAnchor.DISMISSED
        value <= collapsed + (expanded - collapsed) / 2 -> MiniSheetAnchor.COLLAPSED
        else -> MiniSheetAnchor.EXPANDED
    }

/** 列表底部让位随迷你栏显露比例逐帧涨缩（Sona LocalBottomContentPadding 的派生状态做法）。 */
@Composable
private fun BottomInsetProvider(
    sheet: Animatable<Dp, AnimationVector1D>,
    clearance: Dp,
    navigation: Dp,
    enabled: Boolean,
    content: @Composable () -> Unit,
) {
    // 只造派生状态对象、不在组合期读它的值：逐帧变化只失效读值的叶子，
    // provider 本身与 content 壳不再逐帧重组（审计 21 残余）。
    val inset = remember(sheet, clearance, navigation, enabled) {
        computedStateOf {
            // 全显时 = clearance + 内容间距 12，即 insets + 边距 + 栏高 + 12（Glasmio
            // 内容留白公式）；无栏时只剩 insets。中间随显露比例线性涨缩。
            navigation + if (enabled) {
                (clearance + MINI_PLAYER_CONTENT_SPACING - navigation) *
                    miniPresence(sheet.value, clearance)
            } else 0.dp
        }
    }
    CompositionLocalProvider(LocalBottomInset provides inset, content = content)
}

/**
 * 底部让位内边距在叶子处读 [LocalBottomInset]：迷你栏进出动画逐帧只失效
 * 这一层与列表壳，不重组整屏（审计 21）。数值与各调用方原写法逐项一致。
 */
@Composable
internal fun BottomInsetPadding(
    start: Dp = 0.dp,
    end: Dp = 0.dp,
    top: Dp = 0.dp,
    bottomExtra: Dp,
    content: @Composable (PaddingValues) -> Unit,
) {
    content(
        PaddingValues(
            start = start, end = end, top = top,
            bottom = LocalBottomInset.current.value + bottomExtra,
        ),
    )
}

@Composable
internal fun Page(key: NavKey, content: @Composable () -> Unit) {
    val coverKey = when (key) {
        is WorkKey -> localCoverKey(key.key)
        is OnlineWorkKey -> onlineCoverKey(key.id)
        is SiteWorkKey -> siteCoverKey(key.site, key.postKey)
        else -> null
    }
    val detail = coverKey != null
    // 页面层读一次共享 local 造持有者下传（审计 16），卡片不再逐卡读 local
    val sharedLocals = rememberSharedLocals(key.toString())
    CompositionLocalProvider(LocalSharedLocals provides sharedLocals) {
        // Navigation 3 转场前提：目的地不透明，否则下层透出与上层文字重叠。
        val container = if (detail) Modifier.sharedContainer(sharedLocals, coverKey, detail = true) else Modifier
        Box(container.fillMaxSize().background(MaterialTheme.colorScheme.surface)) { content() }
    }
}

@Composable
fun AppRoot(playback: PlaybackViewModel, online: OnlineViewModel, library: LibraryViewModel) {
    // 根部只收集切片（审计 18）：整份 UiState 任一字段变化不再让根部整树重组，
    // 页面内部各自订整份状态。切片内容与旧读法逐项对应（曲目/恢复/消息/分区/设置）。
    val playbackSlice by playback.rootSlice.collectAsStateWithLifecycle()
    val onlineSlice by online.rootSlice.collectAsStateWithLifecycle()
    val librarySlice by library.rootSlice.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { online.flushFavorites() }

    // Navigation 3 教科书做法：返回栈由界面层持有，Navigator 显式传给各页面，
    // 导航事件在发生处直接操作返回栈；ViewModel 只准备状态。
    // 六分区模型：本地音声库、ASMRONE、JPASMR、ASMR18、JASMR、EMOE 同级，
    // 各自独立返回栈；同级切换只换显示的栈、无转场，各栈与页面保存状态保留。
    // 分区内小分区是页内状态；搜索/详情/播放列表是下钻目的地。
    // 六分区根部与小分区不注册返回拦截，系统返回直接退出。
    val localStack = rememberNavBackStack(NavSavedStateConfiguration, LibraryKey as NavKey)
    val asmrStack = rememberNavBackStack(NavSavedStateConfiguration, OnlineRootKey as NavKey)
    val jpStack = rememberNavBackStack(NavSavedStateConfiguration, SiteKey("jp") as NavKey)
    val a18Stack = rememberNavBackStack(NavSavedStateConfiguration, SiteKey("a18") as NavKey)
    val jasmrStack = rememberNavBackStack(NavSavedStateConfiguration, SiteKey("jasmr") as NavKey)
    val emoeStack = rememberNavBackStack(NavSavedStateConfiguration, SiteKey("emoe") as NavKey)
    val navigator = remember(localStack, asmrStack, jpStack, a18Stack, jasmrStack, emoeStack) {
        Navigator(
            mapOf("local" to localStack, "asmr" to asmrStack, "jp" to jpStack, "a18" to a18Stack, "jasmr" to jasmrStack, "emoe" to emoeStack),
            initialTop = if (onlineSlice.online) onlineSlice.site else "local",
        )
    }
    val backStack = when (navigator.topLevel) {
        "asmr" -> asmrStack
        "jp" -> jpStack
        "a18" -> a18Stack
        "jasmr" -> jasmrStack
        "emoe" -> emoeStack
        else -> localStack
    }
    // 同级六分区切换/弹回分区根无转场：切换完成后清除标记，
    // 下钻进出（详情/搜索/播放列表）不置标记，保留缩放转场。
    val instantTransition = navigator.instantTransition
    // 保留 LaunchedEffect：标记必须等这一帧转场规格定下后再清，SideEffect 会在
    // 布局前清掉、让同级切换的共享元素误走 250ms 动画（审计 11 时序核对）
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
    CrashLogPrompt(onView = { navigator.openSettings(SettingsSection.Diagnostics.id) })

    val systemPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        if (it != null) {
            library.addRoot(it)
            navigator.closePicker()
        }
    }
    val hasTrack = playbackSlice.track != null
    // 底部 insets 按 Glasmio demo：navigationBars ∪ displayCutout 底边，迷你栏
    // 放置、内容让位、Snackbar 共用这一份，inset 只算一次。
    val miniBottomInsets = WindowInsets.navigationBars
        .union(WindowInsets.displayCutout.only(WindowInsetsSides.Bottom))
    val navigation = miniBottomInsets.asPaddingValues().calculateBottomPadding()
    val miniMargin = miniBottomMargin(navigation)
    // 迷你停靠高度：底部 insets + Glasmio 边距 + 栏高 70。
    val clearance = navigation + miniMargin + MINI_PLAYER_BAR_HEIGHT
    // sheet 高度（0=隐藏、clearance=迷你栏、屏高=全屏）与展开交接进度；
    // 进出/拖动/落位都动 sheet，点开/返回播放器动 reveal（见下方 effect）。
    val sheet = remember { Animatable(0.dp, Dp.VectorConverter) }
    val revealAnim = remember { Animatable(0f).apply { updateBounds(0f, 1f) } }
    var sheetPlaced by remember { mutableStateOf(false) }
    // 退场滑出期间曲目已清空，保留最后一首的栏内容滑完。
    var lastTrack by remember { mutableStateOf<Track?>(null) }
    SideEffect(playbackSlice.track?.uri) {
        playbackSlice.track?.let { lastTrack = it }
    }
    // 曲目到来滑入（柔和规格）、消失滑出（快一档）；恢复落定后首次直接落位不播
    // （启动恢复已有曲目时迷你栏直接在位，Sona initialAnchor + snap）。
    // 门控必须是 restoreSettled 不是 resolved：控制器连接后、队列恢复前曲目
    // 暂空只是未知，先落空位会让恢复出的曲目整栏滑入（与冷启动主题色闪变同源）。
    // 滑出途中新曲到来时 animateTo 反向滑回，不卡住。
    LaunchedEffect(playbackSlice.restoreSettled, hasTrack, clearance) {
        when (com.nlhaiuy.asplayer.core.MiniSheetDecision.decide(
            restoreSettled = playbackSlice.restoreSettled,
            sheetPlaced = sheetPlaced,
            hasTrack = hasTrack,
        )) {
            com.nlhaiuy.asplayer.core.MiniSheetAction.WAIT -> Unit
            com.nlhaiuy.asplayer.core.MiniSheetAction.SNAP -> {
                sheet.snapTo(if (hasTrack) clearance else 0.dp)
                sheetPlaced = true
            }
            com.nlhaiuy.asplayer.core.MiniSheetAction.SLIDE_IN ->
                if (sheet.value < clearance) sheet.animateTo(clearance, MiniSheetSoftSpec)
            com.nlhaiuy.asplayer.core.MiniSheetAction.SLIDE_OUT ->
                sheet.animateTo(0.dp, MiniSheetSpec)
        }
    }
    // 展开/收起交接：进播放器 reveal 0→1（迷你栏前 25% 淡出并上移），
    // 返回 1→0（迷你栏最后 25% 淡入落回）；纵拖展开的 sheet 一并收回停靠点。
    var previousTop by remember { mutableStateOf<NavKey?>(null) }
    LaunchedEffect(navigator.top) {
        val previous = previousTop
        previousTop = navigator.top
        when {
            navigator.top == NowPlayingKey && previous != null && previous != NowPlayingKey ->
                revealAnim.animateTo(1f, MiniRevealSoftSpec)
            previous == NowPlayingKey && navigator.top != NowPlayingKey -> {
                if (sheet.value > clearance) {
                    launch { sheet.animateTo(clearance, MiniSheetSoftSpec) }
                }
                revealAnim.animateTo(0f, MiniRevealSoftSpec)
            }
        }
    }
    val sheetVisible by remember(sheet) { computedStateOf { sheet.value > 0.dp } }
    // 播放器打开期间迷你栏也保持组合（alpha 0、移出屏外、不可交互）：返回时
    // 不必在落底动画途中首次组合栏内容，避免与落底同帧抢主线程。
    val showMini = navigator.top != PickerKey && lastTrack != null &&
        (hasTrack || sheetVisible)
    val miniScope = rememberCoroutineScope()
    val density = LocalDensity.current

    // 分区菜单打开时压在整个页面上的遮罩状态（SourceTitle 写，页面根最上层的 MenuScrimOverlay 画）
    val menuScrim = remember { MenuScrimState() }
    // 图片查看器/分组网格单状态宿主（ImageMorph AnimatedContent，见 Gallery.kt）
    val galleryHost = remember { GalleryHostState() }
    val galleryOverlayAlpha by animateFloatAsState(
        targetValue = if (galleryHost.anyVisible) 1f else 0f,
        animationSpec = tween(SHARED_BOUNDS_MS, easing = EmphasizedEnd),
        label = "galleryOverlayAlpha",
    )

    // 全屏展开高度（屏高）只供 draw 阶段与手势回调读：普通持有者由 onSizeChanged
    // 在 layout 阶段写入，不再用根级 BoxWithConstraints 把整棵应用放进子组合
    // （审计 20）。首次测量前持有者为 0 且不设 sheet 上界，避免启动 snapTo
    // 迷你停靠点被 0 上界钳住；测量后上界随屏高更新（旋转/resize 同步）。
    val expandedBoundPx = remember { intArrayOf(0) }
    fun expandedBound(): Dp = with(density) { expandedBoundPx[0].toDp() }

    // 字体大小档位在 AppTheme 里缩放 typography 令牌（弹窗窗口不继承 LocalDensity 覆盖）
    Surface(Modifier.fillMaxSize()) {
        // 共享作用域包住根 Box 全部内容：层级顺序页面 < 迷你栏 < 查看器/网格，
        // 网格打开时透明迷你栏不再压在网格上吞底部点击（禁用态仍占触摸命中）。
        SharedTransitionLayout(Modifier.fillMaxSize()) shared@{
        Box(
            Modifier.fillMaxSize().onSizeChanged { size ->
                if (expandedBoundPx[0] != size.height) {
                    expandedBoundPx[0] = size.height
                    sheet.updateBounds(0.dp, with(density) { size.height.toDp() })
                }
            },
        ) {
                BottomInsetProvider(sheet, clearance, navigation, enabled = navigator.top != PickerKey) {
                    CompositionLocalProvider(
                        LocalSharedScope provides this@shared,
                        LocalCardOrigins provides cardOrigins,
                        LocalDetailFlight provides detailFlight,
                        LocalInstantTransition provides instantTransition,
                        LocalMenuScrim provides menuScrim,
                        LocalGalleryHost provides galleryHost,
                    ) {
                    // 页面级返回一律弹栈，不做预测性返回。先于页面内容注册，页内回退优先。
                    // 详情/搜索数据不在这里清：退场动画还没播完，清理延后到 onPop（页面离开组合后）。
                    val pageBackState = rememberNavigationEventState(NavigationEventInfo.None)
                    NavigationBackHandler(
                        state = pageBackState,
                        isBackEnabled = !navigator.atRoot,
                        onBackCancelled = {},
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
                                                online.browseIfCreated(site)?.close(rest.substringAfter(":"))
                                            }
                                            ck.startsWith("work:") -> library.closeWork(ck.removePrefix("work:"))
                                            ck.startsWith("onlineSearch:") ->
                                                ck.removePrefix("onlineSearch:").toLongOrNull()?.let { online.closeSearch(it) }
                                            ck.startsWith("siteSearch:") -> {
                                                val rest = ck.removePrefix("siteSearch:")
                                                rest.substringAfter(":").toLongOrNull()?.let {
                                                    online.browseIfCreated(rest.substringBefore(":"))?.closeSearch(it)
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
                            entry<AllSitesSearchKey>(clazzContentKey = { "allSitesSearch:${it.code}" }) { key ->
                                Page(key) { AllSitesSearchScreen(online, navigator, key.code) }
                            }
                            entry<OnlineWorkKey>(clazzContentKey = { "onlineWork:${it.id}" }) { key -> Page(key) { OnlineWorkHost(online, playback, navigator, key.id) } }
                            entry<SiteWorkKey>(clazzContentKey = { "siteWork:${it.site}:${it.postKey}" }) { key -> Page(key) { SiteWorkHost(online, playback, navigator, key.site, key.postKey) } }
                            entry<WorkKey>(clazzContentKey = { "work:${it.key}" }) { key ->
                                Page(key) {
                                    library.work(key.key)?.let { WorkScreen(library, online, playback, it, navigator) }
                                        ?: LibraryScreen(library, online, playback, navigator, onSettings = { navigator.openSettings() }) { navigator.openPicker() }
                                }
                            }
                            entry<SettingsKey> { key ->
                                Page(key) {
                                    SettingsScreen(
                                        library, online, playback,
                                        onBack = { navigator.closeSettings() },
                                        onOpenSection = { navigator.openSettingsSection(it.id) },
                                        onAddFolder = { navigator.openPicker() },
                                    )
                                }
                            }
                            entry<SettingsSectionKey> { key ->
                                Page(key) {
                                    val section = SettingsSection.fromId(key.section)
                                    if (section == null) {
                                        // 未知二级页（旧保存状态）：回设置一级页，不停在空白页
                                        SideEffect(key) { navigator.popTop() }
                                    } else {
                                        SettingsSectionScreen(
                                            section, library, playback,
                                            onBack = { navigator.popTop() },
                                            onAddFolder = { navigator.openPicker() },
                                        )
                                    }
                                }
                            }
                            entry<PickerKey> { key ->
                                Page(key) { FolderPicker(library, playback, { navigator.closePicker() }) { systemPicker.launch(null) } }
                            }
                            entry<NowPlayingKey> { key ->
                                Page(key) {
                                  PlayerTheme {
                                    NowPlaying(playback,
                                        library,
                                        onClose = { navigator.closeNowPlaying() },
                                        onOpenWork = { library.openWork(it); navigator.openWork(it) },
                                        onOpenOnline = {
                                            playbackSlice.track?.let { track ->
                                                online.openOnlineFromTrack(track.uri)?.let { target ->
                                                    target.workId?.let { navigator.openOnlineWork(it) }
                                                    target.postKey?.let { navigator.openSiteWork(target.site, it) }
                                                }
                                            }
                                        },
                                    )
                                  }
                                }
                            }
                        },
                    )
                    NavContent(backStack, entries, instantTransition)
                    }
                }

                if (showMini) {
                    // Sona 栏下渐隐 scrim：高 clearance+32、surface alpha 0→0.85，
                    // 随 presence 与展开交接逐帧（绘制期读取，不重组）。
                    val scrimColor = MaterialTheme.colorScheme.surface
                    // 渐变形状不变、只有整体 alpha 随 presence 变：Brush 按颜色 remember，
                    // 逐帧用 drawRect alpha 乘（与旧逐帧新建等价，审计 15）
                    val scrimBrush = remember(scrimColor) {
                        Brush.verticalGradient(
                            0f to scrimColor.copy(alpha = 0f),
                            1f to scrimColor.copy(alpha = 0.85f),
                        )
                    }
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(clearance + 32.dp)
                            // scrim 与迷你栏同进共享 overlay（z=1 < 迷你栏 2）：封面展开
                            // 进详情/查看器时不被展开容器压住。overlay 放在 drawBehind/
                            // graphicsLayer 之前，淡出与位移在 overlay 内照常生效。
                            .let {
                                with(this@shared) {
                                    it.renderInSharedTransitionScopeOverlay(zIndexInOverlay = 1f)
                                }
                            }
                            .drawBehind {
                                val reveal = maxOf(
                                    revealAnim.value,
                                    miniReveal(sheet.value, clearance, expandedBound()),
                                )
                                val presence = miniPresence(sheet.value, clearance) * (1f - reveal) * (1f - galleryOverlayAlpha)
                                if (presence > 0f) {
                                    drawRect(brush = scrimBrush, alpha = presence)
                                }
                            },
                    )
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .let {
                                with(this@shared) {
                                    it.renderInSharedTransitionScopeOverlay(zIndexInOverlay = 2f)
                                }
                            }
                            .graphicsLayer {
                                // sheet 低于停靠点时栏随之下沉滑出；展开时随 sheet/reveal 上移，
                                // 前 25% 淡完（Sona collapsedContentAlpha 交接）。
                                val reveal = maxOf(
                                    revealAnim.value,
                                    miniReveal(sheet.value, clearance, expandedBound()),
                                )
                                val below = (clearance - sheet.value).coerceAtLeast(0.dp)
                                val above = maxOf(
                                    (sheet.value - clearance).coerceAtLeast(0.dp),
                                    (expandedBound() - clearance) * revealAnim.value,
                                ) + 80.dp * ((reveal - MINI_HAND_OFF) / (1f - MINI_HAND_OFF))
                                    .coerceIn(0f, 1f)
                                translationY = (below - above).toPx()
                                alpha = miniCollapsedAlpha(reveal) * (1f - galleryOverlayAlpha)
                            }
                            .padding(bottom = miniMargin)
                            .windowInsetsPadding(miniBottomInsets),
                    ) {
                      PlayerTheme {
                        MiniPlayer(
                            playback, library, lastTrack!!,
                            interactive = navigator.top != NowPlayingKey && !galleryHost.anyVisible,
                            // 播放器打开期间迷你栏 alpha 0：停帧时钟（审计 44），返回时按锚点恢复位置不跳
                            active = navigator.top != NowPlayingKey,
                            onOpen = { navigator.openNowPlaying() },
                            onSheetDrag = { deltaPx ->
                                miniScope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    val delta = with(density) { deltaPx.toDp() }
                                    sheet.snapTo((sheet.value - delta).coerceIn(0.dp, expandedBound()))
                                }
                            },
                            onSheetFling = { velocity ->
                                when (miniSheetFlingTarget(sheet.value, clearance, expandedBound(), velocity)) {
                                    MiniSheetAnchor.EXPANDED -> {
                                        miniScope.launch { sheet.animateTo(expandedBound(), MiniSheetSpec) }
                                        if (navigator.top != NowPlayingKey) navigator.openNowPlaying()
                                    }
                                    MiniSheetAnchor.COLLAPSED ->
                                        miniScope.launch { sheet.animateTo(clearance, MiniSheetSpec) }
                                    MiniSheetAnchor.DISMISSED -> {
                                        playback.stopAndClearQueue()
                                        miniScope.launch { sheet.animateTo(0.dp, MiniSheetSpec) }
                                    }
                                }
                            },
                        )
                      }
                    }
                }

                // 查看器/网格 AnimatedContent 宿主：迷你栏之上最后组合，
                // 与源端读同一状态同帧翻转，共享飞行落点在此配对
                CompositionLocalProvider(
                    LocalSharedScope provides this@shared,
                    LocalGalleryHost provides galleryHost,
                ) {
                    GalleryHost(galleryHost)
                }

                // 分区菜单的整屏遮罩：放在迷你栏之上、所有页面内容之后，只画不拦截触摸
                MenuScrimOverlay(menuScrim)
        }
        }
    }

    UpdateDialog(playback)
    Box(Modifier.fillMaxSize()) {
        UpdateBanner(
            playback,
            Modifier.align(Alignment.TopCenter),
            onOpenSettings = { navigator.openSettings() },
        )
    }

    // 全局官方 Snackbar：AppMessages 单一收集者逐条喂 SnackbarHostState，
    // 官方 FIFO 队列不丢消息；带动作（重试）的长显，其余短显+关闭叉，
    // 无障碍 live region 用官方默认。位置避让迷你栏与导航栏。
    val snackbarHostState = remember { androidx.compose.material3.SnackbarHostState() }
    LaunchedEffect(snackbarHostState) {
        com.nlhaiuy.asplayer.core.AppMessages.events.collect { message ->
            val result = snackbarHostState.showSnackbar(
                message = message.text,
                actionLabel = message.actionLabel,
                withDismissAction = true,
                duration = if (message.actionLabel != null) {
                    androidx.compose.material3.SnackbarDuration.Long
                } else {
                    androidx.compose.material3.SnackbarDuration.Short
                },
            )
            if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                message.action?.invoke()
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        androidx.compose.material3.SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp)
                .padding(bottom = if (hasTrack) clearance + MINI_PLAYER_CONTENT_SPACING else navigation + MINI_PLAYER_CONTENT_SPACING),
        ) { data ->
            // 官方 Snackbar 不自带滑动关闭：SwipeToDismissBox 包一层，
            // 方向/阈值用官方默认，划掉即 dismiss，队列下一条正常接上。
            val dismissState = androidx.compose.material3.rememberSwipeToDismissBoxState(
                confirmValueChange = { value ->
                    if (value != androidx.compose.material3.SwipeToDismissBoxValue.Settled) {
                        data.dismiss()
                    }
                    false
                },
            )
            androidx.compose.material3.SwipeToDismissBox(
                state = dismissState,
                backgroundContent = {},
            ) {
                // 局内通知统一样式（与更新横幅同套）：surfaceContainerHigh 底、onSurface 字、
                // 动作 primary、关闭叉 onSurfaceVariant、阴影 4dp 与横幅一致；
                // 官方 inverse 黑底不再用。后台 Toast 是系统样式，不在此列。
                androidx.compose.material3.Snackbar(
                    snackbarData = data,
                    modifier = Modifier.shadow(
                        4.dp,
                        androidx.compose.material3.SnackbarDefaults.shape,
                    ),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    actionColor = MaterialTheme.colorScheme.primary,
                    dismissActionContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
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
 * 进出/展开动画见 AppRoot 的 sheet 与 reveal（Sona BottomSheet 三停靠点规格）。
 */
@Composable
private fun MiniPlayer(
    playback: PlaybackViewModel,
    library: LibraryViewModel,
    track: Track,
    interactive: Boolean,
    active: Boolean,
    onOpen: () -> Unit,
    onSheetDrag: (Float) -> Unit,
    onSheetFling: (Float) -> Unit,
) {
    val playbackState by playback.uiState.collectAsStateWithLifecycle()
    val state = playbackState.playerState
    val livePositionMs by rememberPlaybackPosition(state, active)
    // 进度环值千分量化：M3 指示器的 progressBarRangeInfo 读 progress()，
    // 逐帧位置直传会逐帧失效 semantics 整树检查（同 SeekBar，Perfetto 实证）。
    // computedStateOf 只在千分位跨步时失效，环弧步进 0.36° 不可见；
    // 整秒量化在短曲目上弧步进约 2° 可见，故环用千分、SeekBar 用整秒。
    val ringProgressState = remember(state.durationMs) {
        computedStateOf {
            if (state.durationMs > 0) {
                quantizeSliderValue(livePositionMs.toFloat() / state.durationMs, 0.001f)
            } else 0f
        }
    }
    val scope = rememberCoroutineScope()
    val offsetX = remember { Animatable(0f) }
    // 指示盘显隐只看是否偏离 0：布尔化后横滑/回弹逐帧不再重组整栏，位移仍在 layout 阶段读
    val offsetNonZero by remember { computedStateOf { offsetX.value != 0f } }
    // 栏宽只供手势与指示盘在事件/布局/绘制阶段读：普通持有者，onSizeChanged
    // 写它不触发重组（旧状态写法是反向写，首帧与 resize 都多重组一轮，审计 8）
    val playerWidthPx = remember { intArrayOf(0) }
    val latestPrevious by rememberUpdatedState(playback::previous)
    val latestNext by rememberUpdatedState(playback::next)
    val settleSpec = tween<Float>(240, easing = Easing(DecelerateInterpolator(1.6f)::getInterpolation))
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
        Modifier.fillMaxWidth().height(MINI_PLAYER_BAR_HEIGHT).padding(horizontal = 12.dp)
            .then(if (interactive) Modifier else Modifier.clearAndSetSemantics {})
            .onSizeChanged { playerWidthPx[0] = it.width }
            // 纵向拖 sheet（上拖展开、下拖 dismiss）：只认陡峭纵向（纵向分量 ≥ 横向 2 倍，
            // 约 27° 内，Sona awaitSteepDragSlop），浅斜让给横向滑切歌；认领后全程消费，
            // 松手按速度/中点落位（onSheetFling）。横向切歌与震动逻辑不变。
            .pointerInput(interactive) {
                if (!interactive) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var stretch = Offset.Zero
                    var claimed = false
                    while (!claimed) {
                        val change = awaitPointerEvent().changes
                            .firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                        if (change.changedToUpIgnoreConsumed() || change.isConsumed) {
                            return@awaitEachGesture
                        }
                        stretch += change.positionChange()
                        if (stretch.getDistance() >= viewConfiguration.touchSlop) {
                            if (abs(stretch.y) >= abs(stretch.x) * 2f) {
                                change.consume()
                                claimed = true
                            } else {
                                stretch = Offset.Zero
                            }
                        }
                        if (!claimed) {
                            awaitPointerEvent(PointerEventPass.Final)
                            if (change.isConsumed) return@awaitEachGesture
                        }
                    }
                    val tracker = VelocityTracker()
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes
                                .firstOrNull { it.id == down.id } ?: break
                            if (change.changedToUpIgnoreConsumed()) {
                                change.consume()
                                break
                            }
                            tracker.addPointerInputChange(change)
                            onSheetDrag(change.positionChange().y)
                            change.consume()
                        }
                    } finally {
                        onSheetFling(-tracker.calculateVelocity().y)
                    }
                }
            }
            .pointerInput(interactive) {
                if (!interactive) return@pointerInput
                var dragPull = 0f
                var dragOffset = 0f
                var armed = false
                val tracker = VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = {
                        dragOffset = offsetX.value
                        dragPull = if (playerWidthPx[0] > 0) dragOffset / 0.6f else 0f
                        armed = false
                        tracker.resetTracking()
                    },
                    onDragCancel = { scope.launch { offsetX.animateTo(0f, settleSpec) } },
                    onHorizontalDrag = { change, amount ->
                        tracker.addPosition(change.uptimeMillis, change.position)
                        dragPull += amount
                        dragOffset = rubber(dragPull, playerWidthPx[0].toFloat())
                        val armPx = playerWidthPx[0] * 0.15f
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
        if (offsetNonZero) {
            MiniSkipIndicator(offset = { offsetX.value }, armPx = { playerWidthPx[0] * 0.15f })
        }
        Surface(
            onClick = onOpen,
            enabled = interactive,
            modifier = Modifier.fillMaxWidth().height(MINI_PLAYER_BAR_HEIGHT)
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
                        progress = { ringProgressState.value },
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
                            enabled = interactive,
                            shapes = IconButtonDefaults.shapes(
                                shape = CircleShape,
                                pressedShape = RoundedCornerShape(8.dp),
                            ),
                            colors = IconButtonColors(playContainer, playContent, playContainer, playContent),
                            interactionSource = source,
                            modifier = Modifier.animateWidth(source).size(48.dp),
                        ) {
                            Icon(
                                painterResource(if (state.playing) R.drawable.ic_pause_rounded_fill1 else R.drawable.ic_play_arrow_rounded_fill1),
                                if (state.playing) stringResource(R.string.floating_lyrics_window_buttons_2) else stringResource(R.string.app_root_source_1),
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
                            enabled = interactive,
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
                        ) { Icon(painterResource(R.drawable.ic_skip_next_rounded_fill1), stringResource(R.string.floating_lyrics_window_buttons_3), Modifier.size(20.dp)) }
                    }
                }
            }
        }
    }
}

/** 滑动切歌侧边指示盘：40 盘、20 图标、2.5 环宽，武装时填充 primary 并放大 1.1。 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.MiniSkipIndicator(offset: () -> Float, armPx: () -> Float) {
    // 方向/武装只在翻转时失效：offset 逐帧变化不再逐帧重组指示盘（位置/缩放/环仍在 layout/draw 读）
    val toPrevious by remember { computedStateOf { offset() > 0f } }
    val armed by remember { computedStateOf { abs(offset()) >= armPx() } }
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
                val shown = (abs(offset()) / armPx().coerceAtLeast(1f)).coerceIn(0f, 1f)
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
                val nearness = (abs(offset()) / armPx().coerceAtLeast(1f)).coerceIn(0f, 1f)
                drawArc(ringTrack, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
                drawArc(
                    ring, -90f, 360f * nearness, false, topLeft, arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            },
    ) {
        Icon(
            painterResource(if (toPrevious) R.drawable.ic_skip_previous_rounded_fill1 else R.drawable.ic_skip_next_rounded_fill1),
            null, tint = glyph, modifier = Modifier.size(20.dp),
        )
    }
}
