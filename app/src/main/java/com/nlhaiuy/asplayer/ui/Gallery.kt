package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.splineBasedDecay
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.nlhaiuy.asplayer.R
import com.nlhaiuy.asplayer.core.FileTree
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/*
 * 图片查看器共享元素转场，照 compose-lab ImageMorph（MIT）本体机制：
 * 单一状态翻转，查看器端 AnimatedContent 一进一出（enter/exit None、
 * detail zIndex 在上、sizeTransform=null，退出内容由 AnimatedContent
 * 保留到共享转场结束），源端读同一状态同帧翻转；sharedBounds 同 key
 * 配对，RemeasureToBounds 每帧重排使裁剪比例滑动，源端圆角与查看器
 * 0dp 成对插值，chrome 在共享节点外分阶段淡入，打开/关闭经 morph
 * gate 串行。状态持有在 AppRoot 的 GalleryHostState，事件里同步写，
 * 不经注册表/SideEffect 延迟（那会让返回时源先落位、查看器后退出，
 * 配对窗口错过）。详情页/网格留在下面组合，源槽与滚动位置保留；
 * 查看器单图形态，无翻页落点跟随。查看器目标边界是图片完整显示的
 * fitted 矩形（居中），不是全屏：形变中图片 Crop 填动画矩形、裁剪
 * 比例逐帧滑动，落地矩形与图片同比例即完整显示整图，上下/左右留背景。
 *
 * 缩放选型对照（2026-12-25 先申报结构前提，再选组件）：
 * 候选逐项核源码：ZoomImage 1.7.0 变换可读、方法可控、子采样全，
 * 但容器尺寸同时决定手势区/平移边界/tile 可见区，容器=fitted 则
 * 放大锁在 fitted 内、容器=全屏则 sharedBounds 不是 fitted 矩形，
 * 且变换不可直写、动画时钟不与 boundsTransform 同步；landscapist
 * zoomable 同为容器插件，fling/橡皮筋/程序化重置未证实；usuiat
 * Zoomable 是 Modifier 形态、默认双击 2.5/上限 5/fling 齐全且能同
 * 节点溢出，但无子采样、平移边界按 fitted layoutSize 算会越过屏幕
 * 边露空、offset 不可直写；Telephoto 全屏视口与 fitted 共享节点
 * 结构冲突，此前靠两层接力绕开，bug 多源于接力时序。结论：没有
 * 现成组件同时满足同节点 fitted 形变+放大全屏裁剪+子采样，故用
 * foundation 底层手势件（calculateZoom/Pan/Centroid、VelocityTracker）
 * 组装一张图，不再两层接力冒充。
 *
 * 一张图结构：唯一图片节点挂 fitted 矩形 sharedBounds，内部
 * graphicsLayer 倍数/平移变换；打开形变、稳态缩放、放大直接缩回
 * 源缩略图同一节点同一变换。数值：双击适配大小 2.5 倍点哪放大哪、
 * 再双击还原完整显示，捏合中心上限 5 倍，形变 250ms、淡变 125ms。
 * 状态流：scale/offset 两个状态是唯一变换状态；形变期手势
 * 面禁用，落地启用；关闭锁手势、取消动画，形变进度把倍数收到 1、
 * 平移收到 0，落点即源矩形 Crop 缩略图，不经完整显示、不等待。
 * 前提：fitted 祖先不裁剪，稳态放大溢出铺满屏幕（窗口裁边）；
 * 形变期 OverlayClip 按实时变换溢出量扩张。差异/代价：无真子采样，
 * 首次放大时同一节点换 2 倍线性解码框高清请求（placeholder 垫底、
 * 几何不动，内存封顶约屏框 4 倍面积），5 倍下超大图仍会软；
 * 手感数值（橡皮筋阻力、动画时长）为自选，须真机对。自测：四入口
 * 打开返回、双击点位放大/还原、捏合中心/上限、拖动惯性、放大后
 * 边缘返回与 × 直接缩回。
 */

/** 共享键：owner 区分入口实例（封面/插画条/分组），index 是组内下标。 */
internal data class GallerySharedKey(val owner: String, val index: Int)

internal fun gallerySharedKey(owner: String, index: Int) = GallerySharedKey(owner, index)

// 时长（林原定）：形变开/关统一 250ms，emphasized 曲线
// CubicBezier(0.2,0,0,1)；查看器淡入淡出统一 125ms；chrome 宽度分数
// 0.65 起几何淡入；backdrop 关闭过半消失；gate 启动超时 250ms。
internal const val GALLERY_MORPH_MS = 250
internal const val GALLERY_FADE_MS = 125
internal const val GALLERY_CHROME_START_WIDTH = 0.65f
internal const val GALLERY_BACKDROP_EXIT_FRACTION = 0.5f
internal const val GALLERY_MORPH_GATE_TIMEOUT_MS = 250L
internal val GalleryMorphEasing: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

private val GalleryBoundsTransform = BoundsTransform { _, _ ->
    tween<Rect>(GALLERY_MORPH_MS, easing = GalleryMorphEasing)
}

/**
 * 图片完整显示的 fitted 矩形尺寸：在容器内按图片比例放大到贴边，
 * 横图宽贴边、竖图高贴边、方图短边贴边。比例未知/非法时返回容器
 * 尺寸（调用方走全屏 Fit 兜底）。纯逻辑，可测。
 */
internal fun galleryFittedSize(
    containerWidth: Float,
    containerHeight: Float,
    aspectRatio: Float?,
): Pair<Float, Float> {
    if (aspectRatio == null || aspectRatio <= 0f || !aspectRatio.isFinite() ||
        containerWidth <= 0f || containerHeight <= 0f
    ) {
        return containerWidth to containerHeight
    }
    val width = minOf(containerWidth, containerHeight * aspectRatio)
    return width to width / aspectRatio
}

/**
 * 源端与查看器 AnimatedVisibility 进出均为 None（ImageMorph/ProfileGallery
 * 同形态）：共享边界自己承担运动，淡变/滑动会让共享图脱离槽位。
 * 源槽尺寸由外层 Box/封面高度保留，返回落点不塌陷。
 */
internal val GalleryEnterTransition: EnterTransition = EnterTransition.None
internal val GalleryExitTransition: ExitTransition = ExitTransition.None

/** 分组网格壳层淡变：与查看器淡入淡出统一 125ms 线性。 */
internal val GalleryShellEnterTransition =
    fadeIn(tween(GALLERY_FADE_MS, easing = LinearEasing))
internal val GalleryShellExitTransition =
    fadeOut(tween(GALLERY_FADE_MS, easing = LinearEasing))

/** 圆角成对：每端向对方静止圆角旅行，中途相遇。 */
internal fun galleryCounterpartRadius(counterpart: Dp): Dp = counterpart

/** 成对圆角与形变同速 250ms，两端中途相遇。 */
internal fun galleryRadiusDurationMs(): Int = GALLERY_MORPH_MS

internal fun galleryRadiusSpec(): FiniteAnimationSpec<Dp> =
    tween(GALLERY_MORPH_MS, easing = GalleryMorphEasing)

/**
 * isMatchFound 首帧为 false：到达端先画 preMorph 圆角，匹配落地后才用
 * 动画值；无匹配的静止端画自身圆角。
 */
internal fun resolveGalleryRadius(
    isMatchFound: Boolean,
    currentState: EnterExitState,
    animated: Dp,
    rest: Dp,
    preMorph: Dp,
): Dp = when {
    isMatchFound -> animated
    currentState == EnterExitState.PreEnter -> preMorph
    else -> rest
}

@Composable
private fun rememberGalleryCornerRadius(
    scope: AnimatedVisibilityScope,
    sharedContentState: androidx.compose.animation.SharedTransitionScope.SharedContentState,
    rest: Dp,
    counterpart: Dp,
    preMorph: Dp,
): State<Dp> {
    val transition = scope.transition
    val animated = transition.animateDp(
        transitionSpec = {
            galleryRadiusSpec()
        },
        label = "galleryMorphRadius",
    ) { state ->
        if (state == EnterExitState.Visible) rest else counterpart
    }
    return remember(animated, sharedContentState, rest, preMorph) {
        derivedStateOf {
            resolveGalleryRadius(
                isMatchFound = sharedContentState.isMatchFound,
                currentState = transition.currentState,
                animated = animated.value,
                rest = rest,
                preMorph = preMorph,
            )
        }
    }
}

/** 动态圆角 OverlayClip：每帧读半径，覆盖层裁剪跟随成对圆角。 */
private class GalleryRoundedOverlayClip(
    private val radius: () -> Dp,
    private val expandPx: (Rect) -> Float = { 0f },
) : androidx.compose.animation.SharedTransitionScope.OverlayClip {
    private val path = Path()

    override fun getClipPath(
        sharedContentState: androidx.compose.animation.SharedTransitionScope.SharedContentState,
        bounds: Rect,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Path {
        path.reset()
        val corner = with(density) { radius().toPx() }
        // 放大直接关闭时裁剪按内部变换溢出量扩张，落点收回 morph 边界
        val expand = expandPx(bounds).coerceAtLeast(0f)
        val clipBounds = if (expand > 0f) {
            Rect(
                bounds.left - expand,
                bounds.top - expand,
                bounds.right + expand,
                bounds.bottom + expand,
            )
        } else {
            bounds
        }
        path.addRoundRect(RoundRect(clipBounds, CornerRadius(corner)))
        return path
    }
}

@Composable
private fun rememberGalleryOverlayClip(
    radius: State<Dp>,
    expandPx: (Rect) -> Float = { 0f },
): androidx.compose.animation.SharedTransitionScope.OverlayClip {
    val current = rememberUpdatedState(radius)
    val currentExpand = rememberUpdatedState(expandPx)
    return remember {
        GalleryRoundedOverlayClip(
            radius = { current.value.value },
            expandPx = { bounds -> currentExpand.value(bounds) },
        )
    }
}

/** chrome 几何 alpha：容器宽度分数过 0.65 后线性到 1。 */
internal fun galleryChromeAlpha(widthFraction: Float): Float =
    ((widthFraction - GALLERY_CHROME_START_WIDTH) /
        (1f - GALLERY_CHROME_START_WIDTH)).coerceIn(0f, 1f)

/** backdrop alpha：打开跟进度，关闭过半消失。 */
internal fun galleryBackdropAlpha(progress: Float, closing: Boolean): Float =
    if (closing) {
        val exit = GALLERY_BACKDROP_EXIT_FRACTION
        ((progress - (1f - exit)) / exit).coerceIn(0f, 1f)
    } else {
        progress.coerceIn(0f, 1f)
    }

/** 根容器宽度分数发布器：lookahead 记终宽，approach 写当前分数。 */
internal class GalleryWidthFraction {
    val fraction: MutableFloatState = mutableFloatStateOf(1f)
    var finalWidth: Float = 0f
}

internal fun Modifier.galleryWidthFraction(holder: GalleryWidthFraction): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        if (isLookingAhead) {
            holder.finalWidth = placeable.width.toFloat()
        } else {
            holder.fraction.floatValue =
                if (holder.finalWidth > 0f) placeable.width / holder.finalWidth else 1f
        }
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

/**
 * morph gate 纯队列：请求本身关门，形变中来的请求只保留最后一个排队，
 * 落地后执行并继续关门，无排队才开门。
 */
internal class GalleryMorphGateState {
    var holding: Boolean = false
        private set
    private var pending: (() -> Unit)? = null

    /** 返回 true 表示立即执行；false 表示已排队。 */
    fun request(action: () -> Unit): Boolean =
        if (holding) {
            pending = action
            false
        } else {
            holding = true
            true
        }

    /** 一轮形变落地：返回要执行的排队请求（门保持关闭），无则开门返回 null。 */
    fun complete(): (() -> Unit)? {
        val next = pending
        pending = null
        if (next == null) holding = false
        return next
    }
}

/**
 * MorphGate：打开/关闭串行。gate 在请求本身关闭（isTransitionActive 要
 * 目标组合后一两帧才 true），形变中请求排队等落地；不启动形变的请求
 * 250ms 超时释放。中断共享转场会给同 key 留多余条目、后续留残影副本，
 * 串行避免之。
 */
@Composable
internal fun rememberGalleryMorphGate(
    shared: androidx.compose.animation.SharedTransitionScope,
): (() -> Unit) -> Unit {
    val state = remember { GalleryMorphGateState() }
    val holding = remember { mutableStateOf(false) }
    LaunchedEffect(shared) {
        while (true) {
            snapshotFlow { holding.value }.first { it }
            val requestedAt = withFrameMillis { it }
            while (!shared.isTransitionActive) {
                if (withFrameMillis { it } - requestedAt >= GALLERY_MORPH_GATE_TIMEOUT_MS) break
            }
            snapshotFlow { shared.isTransitionActive }.first { !it }
            val next = state.complete()
            if (next == null) holding.value = false else next()
        }
    }
    return remember(state) {
        { request ->
            if (state.request(request)) {
                holding.value = true
                request()
            }
        }
    }
}

/**
 * 源端/查看器根容器共用 sharedBounds（ImageMorph morphRadiusBounds）：
 * enter/exit None、RemeasureToBounds、形变 250ms、动态圆角 OverlayClip、
 * graphicsLayer 读半径裁剪（不触发重组）。无共享作用域时原样返回。
 * 查看器端 overlayZIndex=1 在源端之上，关闭时新组合的源不盖缩回的查看器。
 */
@Composable
internal fun Modifier.gallerySharedBounds(
    owner: String?,
    index: Int,
    scope: AnimatedVisibilityScope,
    restCorner: Dp,
    counterpartCorner: Dp,
    preMorphCorner: Dp = restCorner,
    overlayZIndex: Float = 0f,
    overlayClipExpandPx: (Rect) -> Float = { 0f },
    localClip: () -> Boolean = { true },
): Modifier {
    val shared = LocalSharedScope.current
    if (shared == null || owner == null) return this
    val base = this
    return with(shared) {
        val sharedContentState = rememberSharedContentState(
            key = gallerySharedKey(owner, index),
        )
        val radius = rememberGalleryCornerRadius(
            scope = scope,
            sharedContentState = sharedContentState,
            rest = restCorner,
            counterpart = galleryCounterpartRadius(counterpartCorner),
            preMorph = preMorphCorner,
        )
        val overlayClip = rememberGalleryOverlayClip(radius, overlayClipExpandPx)
        base.sharedBounds(
            sharedContentState = sharedContentState,
            animatedVisibilityScope = scope,
            enter = EnterTransition.None,
            exit = ExitTransition.None,
            boundsTransform = GalleryBoundsTransform,
            resizeMode = androidx.compose.animation.SharedTransitionScope
                .ResizeMode.RemeasureToBounds,
            renderInOverlayDuringTransition = true,
            zIndexInOverlay = overlayZIndex,
            clipInOverlayDuringTransition = overlayClip,
        ).graphicsLayer {
            // 放大直接关闭期放开本地裁剪，溢出由 OverlayClip 扩张量管
            clip = localClip()
            shape = RoundedCornerShape(radius.value)
        }
    }
}

/** 查看器单状态：打开时整包写入，关闭写 null；AnimatedContent 退出内容
 * 保留本对象到共享转场结束，不需要 onExited 清数据。 */
internal data class GalleryViewerState(
    val owner: String,
    val index: Int,
    val url: String,
    val total: Int,
    val sourceCorner: Dp,
    /** 源端已加载图片的宽高比；未知为 null，查看器走全屏 Fit 兜底。 */
    val aspectRatio: Float? = null,
)

/** 分组网格单状态：与查看器分开持有，查看器打开期间网格留在下面。 */
internal data class GalleryGridState(
    val owner: String,
    val group: FileTree.ImageGroup,
)

/**
 * 查看器/网格状态持有者（AppRoot 创建，CompositionLocal 下传）。
 * 打开/关闭在事件里同步写 [viewer]/[grid]：源端 AnimatedVisibility 与
 * 宿主 AnimatedContent 读同一状态、同一帧翻转，配对窗口不错过。
 * 不是注册表：不存内容 lambda、不经 SideEffect 转发显隐。
 */
internal class GalleryHostState {
    var viewer by mutableStateOf<GalleryViewerState?>(null)
        private set
    var grid by mutableStateOf<GalleryGridState?>(null)
        private set

    val anyVisible: Boolean get() = viewer != null || grid != null

    /** 宿主在 SharedTransitionLayout 内装配的 morph gate；未装配时直通。 */
    internal var morphGate: ((() -> Unit) -> Unit)? = null

    fun requestMorph(action: () -> Unit) {
        val gate = morphGate
        if (gate == null) action() else gate(action)
    }

    fun openViewer(state: GalleryViewerState) {
        viewer = state
    }

    fun closeViewer() {
        viewer = null
    }

    fun openGrid(state: GalleryGridState) {
        grid = state
    }

    fun closeGrid() {
        grid = null
    }

    /** 源端是否正被查看器占用（同 owner 才隐藏）。 */
    fun isViewerOpen(owner: String): Boolean = viewer?.owner == owner
}

internal val LocalGalleryHost = staticCompositionLocalOf<GalleryHostState?> { null }

/**
 * AppRoot 宿主：网格与查看器各一个 AnimatedContent 单状态一进一出，
 * enter/exit None、sizeTransform=null；查看器层在网格层之上，打开时
 * targetContentZIndex=1、关闭时 0（ImageMorph 本体：detail 两向都在上）。
 * 退出内容由 AnimatedContent 保留到转场结束。
 */
@Composable
internal fun GalleryHost(host: GalleryHostState) {
    val shared = LocalSharedScope.current
    if (shared != null) {
        host.morphGate = rememberGalleryMorphGate(shared)
    }
    AnimatedContent(
        targetState = host.grid,
        transitionSpec = {
            ContentTransform(
                targetContentEnter = EnterTransition.None,
                initialContentExit = ExitTransition.None,
                targetContentZIndex = if (targetState == null) 0f else 1f,
                sizeTransform = null,
            )
        },
        label = "galleryGrid",
    ) { grid ->
        if (grid != null) {
            GalleryGridContent(host, grid)
        }
    }
    AnimatedContent(
        targetState = host.viewer,
        transitionSpec = {
            ContentTransform(
                targetContentEnter = EnterTransition.None,
                initialContentExit = ExitTransition.None,
                targetContentZIndex = if (targetState == null) 0f else 1f,
                sizeTransform = null,
            )
        },
        label = "imageMorph",
    ) { viewer ->
        if (viewer != null) {
            ImageViewerContent(host, viewer)
        }
    }
}

/**
 * 全屏覆盖层壳：与旧 FullscreenDialog 同外观（surface 背景、居中标题、右上关闭、
 * statusBarsPadding），但在主窗口内。背景与顶栏随覆盖层转场单独淡变，不进
 * 共享边界；查看器把共享修饰挂在内容根容器上做页面形变。返回键由内容
 * 自己接（Nav3Back），壳只管关闭按钮。
 */
@Composable
private fun AnimatedVisibilityScope.FullscreenOverlayShell(
    title: String,
    onClose: () -> Unit,
    contentModifier: Modifier = Modifier,
    stagedChrome: Boolean = false,
    chromeFraction: GalleryWidthFraction? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    // stagedChrome（ImageMorph MorphDetail）：backdrop 与共享节点是兄弟，
    // alpha 不挂共享节点祖先；backdrop 跟 bounds 进度（关闭过半消失），
    // 顶栏几何 alpha（根容器宽度分数）× 定时淡入淡出125。
    // 非 staged（分组网格）沿用壳层线性淡变。
    val transition = this.transition
    val progress = transition.animateFloat(
        transitionSpec = {
            tween(GALLERY_FADE_MS, easing = GalleryMorphEasing)
        },
        label = "galleryMorphProgress",
    ) { state -> if (state == EnterExitState.Visible) 1f else 0f }
    val closing = remember(transition) {
        { transition.targetState == EnterExitState.PostExit }
    }
    val backdropModifier = if (stagedChrome) {
        Modifier.graphicsLayer {
            alpha = galleryBackdropAlpha(progress.value, closing())
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }
    } else {
        Modifier.animateEnterExit(
            enter = GalleryShellEnterTransition,
            exit = GalleryShellExitTransition,
            label = "galleryShellBackground",
        )
    }
    val topBarFade = if (stagedChrome) {
        Modifier.animateEnterExit(
            enter = fadeIn(tween(GALLERY_FADE_MS, easing = GalleryMorphEasing)),
            exit = fadeOut(tween(GALLERY_FADE_MS, easing = LinearEasing)),
            label = "galleryChromeFade",
        ).graphicsLayer {
            alpha = galleryChromeAlpha(chromeFraction?.fraction?.floatValue ?: 1f)
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }
    } else {
        Modifier.animateEnterExit(
            enter = GalleryShellEnterTransition,
            exit = GalleryShellExitTransition,
            label = "galleryShellTopBar",
        )
    }
    Box(Modifier.fillMaxSize()) {
        Box(
            backdropModifier.fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                // 吞掉点按：形变中根容器还小，背景外点按不落到详情源端
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
        )
        Box(contentModifier.fillMaxSize()) {
            content()
        }
        Row(
            Modifier.align(Alignment.TopCenter)
                .then(topBarFade)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.size(48.dp))
            Text(
                title,
                Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClose) {
                Icon(
                    painterResource(R.drawable.ic_close_rounded_fill0),
                    stringResource(R.string.common_close),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/** 双击目标倍数：适配大小（scale=1）的 2.5 倍，点哪放大哪。 */
internal const val DOUBLE_TAP_ZOOM_FACTOR = 2.5f

/** 捏合最大倍数：适配大小的 5 倍。 */
internal const val MAX_ZOOM_FACTOR = 5f

/** 缩小橡皮筋下限：捏合可暂时缩到适配大小的 0.65 倍，松手回 1。 */
internal const val MIN_RUBBER_BAND_ZOOM = 0.65f

/** 放大橡皮筋上限：捏合可暂时冲到 5.6 倍，松手回 5。 */
internal const val MAX_RUBBER_BAND_ZOOM = 5.6f

/** 越界阻力：超出边界的部分只显示 35%（自选数值，真机对）。 */
internal const val GALLERY_ZOOM_RUBBER_BAND_RESISTANCE = 0.35f

/** 已放大到双击目标或以上时双击还原，否则放大到目标。 */
internal fun doubleTapShouldReset(currentScale: Float): Boolean =
    currentScale.isFinite() && currentScale >= DOUBLE_TAP_ZOOM_FACTOR - 0.05f

/** 倍数橡皮筋：界内原样，界外按阻力压缩并封顶。纯逻辑，可测。 */
internal fun galleryZoomRubberBandScale(scale: Float): Float = when {
    !scale.isFinite() -> 1f
    scale > MAX_ZOOM_FACTOR -> minOf(
        MAX_RUBBER_BAND_ZOOM,
        MAX_ZOOM_FACTOR + (scale - MAX_ZOOM_FACTOR) *
            GALLERY_ZOOM_RUBBER_BAND_RESISTANCE,
    )
    scale < 1f -> maxOf(
        MIN_RUBBER_BAND_ZOOM,
        1f + (scale - 1f) * GALLERY_ZOOM_RUBBER_BAND_RESISTANCE,
    )
    else -> scale
}

/**
 * 平移钳制：内容矩形（fitted 尺寸）放大后超出视口的部分各半即最大
 * 平移，图片边缘对齐屏幕边缘为止；内容未超出视口的轴不许平移。
 * 纯逻辑，可测。
 */
internal fun galleryZoomMaxOffset(
    scale: Float,
    contentWidth: Float,
    contentHeight: Float,
    viewportWidth: Float,
    viewportHeight: Float,
): Offset {
    val s = if (scale.isFinite()) scale else 1f
    return Offset(
        maxOf(0f, (contentWidth * s - viewportWidth) / 2f),
        maxOf(0f, (contentHeight * s - viewportHeight) / 2f),
    )
}

internal fun galleryZoomClampOffset(
    offset: Offset,
    scale: Float,
    contentWidth: Float,
    contentHeight: Float,
    viewportWidth: Float,
    viewportHeight: Float,
): Offset {
    val max = galleryZoomMaxOffset(
        scale, contentWidth, contentHeight, viewportWidth, viewportHeight,
    )
    return Offset(
        offset.x.coerceIn(-max.x, max.x),
        offset.y.coerceIn(-max.y, max.y),
    )
}

/** 平移橡皮筋：界内原样，界外按阻力压缩。纯逻辑，可测。 */
internal fun galleryZoomRubberBandOffset(
    offset: Offset,
    scale: Float,
    contentWidth: Float,
    contentHeight: Float,
    viewportWidth: Float,
    viewportHeight: Float,
): Offset {
    val max = galleryZoomMaxOffset(
        scale, contentWidth, contentHeight, viewportWidth, viewportHeight,
    )
    fun axis(value: Float, limit: Float): Float = when {
        value > limit -> limit + (value - limit) *
            GALLERY_ZOOM_RUBBER_BAND_RESISTANCE
        value < -limit -> -limit + (value + limit) *
            GALLERY_ZOOM_RUBBER_BAND_RESISTANCE
        else -> value
    }
    return Offset(axis(offset.x, max.x), axis(offset.y, max.y))
}

/**
 * 质心锚定：手势质心（相对视口中心）下的图片点在缩放前后保持同一
 * 屏幕位置。centroid 为当前质心、pan 为本帧质心位移，倍数用橡皮筋
 * 后的实际值。纯逻辑，可测。
 */
internal fun galleryZoomAnchoredOffset(
    centroid: Offset,
    pan: Offset,
    oldScale: Float,
    newScale: Float,
    oldOffset: Offset,
): Offset {
    if (!oldScale.isFinite() || oldScale <= 0f ||
        !newScale.isFinite() || newScale <= 0f
    ) {
        return oldOffset
    }
    val ratio = newScale / oldScale
    return centroid - (centroid - pan - oldOffset) * ratio
}

/** 双击目标平移：点按位置（相对视口中心）锚定并钳制。纯逻辑。 */
internal fun galleryZoomDoubleTapOffset(
    tap: Offset,
    currentScale: Float,
    targetScale: Float,
    currentOffset: Offset,
    contentWidth: Float,
    contentHeight: Float,
    viewportWidth: Float,
    viewportHeight: Float,
): Offset = galleryZoomClampOffset(
    galleryZoomAnchoredOffset(tap, Offset.Zero, currentScale, targetScale, currentOffset),
    targetScale, contentWidth, contentHeight, viewportWidth, viewportHeight,
)

/**
 * 关闭统一进度：progress 为形变进度（1=查看器稳态，0=源落点，已按
 * 形变曲线缓动）。同一节点的倍数收到 1、平移收到 0，落帧即源矩形
 * Crop 缩略图。纯逻辑，可测。
 */
internal fun galleryCloseScale(scale: Float, progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    val s = if (scale.isFinite()) scale else 1f
    return 1f + (s - 1f) * p
}

internal fun galleryCloseOffset(offset: Offset, progress: Float): Offset =
    offset * progress.coerceIn(0f, 1f)

/**
 * OverlayClip 扩张量：恰好包住变换后图片的溢出（边界半宽×|倍数-1|
 * + 平移量），起帧包住整张放大图，落帧为 0 收回源边界。纯逻辑。
 */
internal fun galleryCloseClipExpandPx(
    boundsWidth: Float,
    boundsHeight: Float,
    scale: Float,
    offset: Offset,
    progress: Float,
): Float {
    val effectiveScale = galleryCloseScale(scale, progress)
    val effectiveOffset = galleryCloseOffset(offset, progress)
    val overflowX = boundsWidth * kotlin.math.abs(effectiveScale - 1f) / 2f +
        kotlin.math.abs(effectiveOffset.x)
    val overflowY = boundsHeight * kotlin.math.abs(effectiveScale - 1f) / 2f +
        kotlin.math.abs(effectiveOffset.y)
    return maxOf(overflowX, overflowY)
}

/** 是否已变换：放大/缩小橡皮筋/平移过才需要放开裁剪。 */
internal fun galleryZoomIsTransformed(scale: Float, offset: Offset): Boolean =
    scale.isFinite() && offset.x.isFinite() && offset.y.isFinite() &&
        (kotlin.math.abs(scale - 1f) > 0.01f ||
            kotlin.math.abs(offset.x) > 1f || kotlin.math.abs(offset.y) > 1f)

/**
 * 作品里的插图：一排可横向滚动的缩略图，点一张进入单图全屏查看。
 * LazyRow 懒加载（张数无界只组合可见项）；点开的那张本就已组合，
 * 外层槽位尺寸保留，关闭缩回原位。查看器打开期间整条源端隐藏。
 */
@Composable
internal fun ImageStrip(
    urls: List<String>,
    thumbSize: Dp = 104.dp,
    viewerOpen: Boolean = false,
    sharedOwner: String? = null,
    onOpen: (Int, Float?) -> Unit,
) {
    val listState = rememberLazyListState()
    LazyRow(
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(urls, key = { index, url -> "$index:$url" }, contentType = { _, _ -> "image" }) { index, url ->
            // 源端加载成功即记下图片比例，打开时传给查看器定 fitted 矩形
            var aspectRatio by remember(url) { mutableStateOf<Float?>(null) }
            Box(Modifier.size(thumbSize)) {
                AnimatedVisibility(
                    visible = !viewerOpen,
                    enter = GalleryEnterTransition,
                    exit = GalleryExitTransition,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(
                        Modifier.fillMaxSize()
                            .gallerySharedBounds(sharedOwner, index, this@AnimatedVisibility, restCorner = 12.dp, counterpartCorner = 0.dp)
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .clickable { onOpen(index, aspectRatio) },
                    ) {
                        // 缓存键与查看器同为 url（官方异步图共享要求）：查看器
                        // placeholder 直接命中已解码缩略图，转场不闪空白
                        RemoteImage(url, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, decodePx = 360, cacheKey = url, description = stringResource(R.string.gallery_image_strip_1, index + 1), onAspectRatio = { aspectRatio = it })
                    }
                }
            }
        }
    }
}

/**
 * 全屏看图内容，单图形态：点哪张开哪张，完整显示整图，关闭缩回原位。
 * 无 Pager 翻页。共享目标是居中的 fitted 矩形：形变中图片 Crop 填
 * 动画矩形、裁剪比例逐帧滑动到图片比例，落地即完整显示，矩形外是
 * 壳层 surface 背景。比例未知（源图未加载完）时整场走全屏 Fit 兜底，
 * 不中途切换几何，避免跳变。
 *
 * 一张图承担形变与缩放：唯一图片节点挂 fitted sharedBounds，内部
 * graphicsLayer 倍数/平移变换由 scale/offset 两个状态持有；
 * 全屏透明手势面只收手势不画图。形变期手势禁用，落地启用双击
 * 2.5 倍点哪放大哪/再双击还原、捏合中心上限 5 倍、拖动惯性、
 * 越界橡皮筋。放大关闭不先还原：锁手势、取消动画，同一节点随
 * 形变进度把倍数/平移收到源缩略图，不经完整显示。首次放大时同一
 * 节点换 2 倍线性解码框（无真子采样，见文件头对照）。
 * 本函数只在宿主 AnimatedContent 的查看器端组合，scope 即其
 * AnimatedVisibilityScope；退出内容由 AnimatedContent 保留到转场结束。
 */
@Composable
private fun AnimatedVisibilityScope.ImageViewerContent(
    host: GalleryHostState,
    viewer: GalleryViewerState,
) {
    val scope = this
    val chromeFraction = remember { GalleryWidthFraction() }
    val shared = LocalSharedScope.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    // 退出途中本内容仍组合，但返回键只认当前目标状态，避免重复关闭
    val isTarget = host.viewer == viewer
    // 唯一变换状态：scale=1 为完整显示，offset 为相对视口中心的平移 px
    val scaleState = remember(viewer) { mutableFloatStateOf(1f) }
    val offsetState = remember(viewer) { mutableStateOf(Offset.Zero) }
    var animationJob by remember(viewer) { mutableStateOf<Job?>(null) }
    // 形变落地才启用手势；关闭流程开始后锁住，避免形变被手势干扰
    var gesturesReady by remember(viewer) { mutableStateOf(false) }
    var closing by remember(viewer) { mutableStateOf(false) }
    // 首次放大换高清解码框（同一节点、placeholder 垫底、几何不动）
    var hiRes by remember(viewer) { mutableStateOf(false) }
    // 加载后比例只用于未知比例模式的平移钳制，不改节点几何
    var loadedAspectRatio by remember(viewer) { mutableStateOf<Float?>(null) }
    // 形变统一进度（1=稳态，0=源落点），与 boundsTransform 同规格，
    // 关闭的倍数/平移/裁剪扩张都由它驱动，同步不跳变
    val morphProgress = scope.transition.animateFloat(
        transitionSpec = {
            tween(GALLERY_MORPH_MS, easing = GalleryMorphEasing)
        },
        label = "galleryCloseProgress",
    ) { state -> if (state == EnterExitState.Visible) 1f else 0f }
    LaunchedEffect(viewer, shared) {
        if (shared == null) {
            if (host.viewer == viewer && !closing) gesturesReady = true
        } else {
            // 等共享转场真正开始再等它结束（isTransitionActive 要目标
            // 组合后一两帧才 true）；600ms 兜底，形变本身 250ms。
            val startedAt = withFrameMillis { it }
            var sawActive = false
            while (true) {
                val now = withFrameMillis { it }
                if (shared.isTransitionActive) sawActive = true
                if (sawActive && !shared.isTransitionActive) break
                if (now - startedAt >= 600L) break
            }
            if (host.viewer == viewer && !closing) gesturesReady = true
        }
    }
    fun cancelZoomAnimation() {
        animationJob?.cancel()
        animationJob = null
    }
    fun requestClose() {
        if (closing) return
        closing = true
        gesturesReady = false
        cancelZoomAnimation()
        // 同一节点随形变进度直接缩回源缩略图，不先还原、不等待
        host.requestMorph { host.closeViewer() }
    }
    Nav3Back(enabled = isTarget) { requestClose() }
    // 几何整场锁定：比例已知走 fitted 矩形，未知走全屏 Fit，
    // 加载完成不切换，避免目标边界中途跳变
    val aspectRatio = remember(viewer) { viewer.aspectRatio }
    val decodeSize = rememberLargeImageDecodeSize()
    FullscreenOverlayShell(
        title = "${viewer.index + 1} / ${viewer.total}",
        onClose = ::requestClose,
        stagedChrome = true,
        chromeFraction = chromeFraction,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val (fittedWidth, fittedHeight) = galleryFittedSize(
                maxWidth.value,
                maxHeight.value,
                aspectRatio,
            )
            val viewportWidthPx = with(density) { maxWidth.toPx() }
            val viewportHeightPx = with(density) { maxHeight.toPx() }
            // 内容矩形：已知比例即 fitted；未知比例节点全屏、图 Fit 留白，
            // 按加载后比例算内容矩形钳制平移，比例未到时按全屏钳制
            val (contentWidthPx, contentHeightPx) = if (aspectRatio != null) {
                with(density) { fittedWidth.dp.toPx() to fittedHeight.dp.toPx() }
            } else {
                val (w, h) = galleryFittedSize(
                    maxWidth.value, maxHeight.value, loadedAspectRatio,
                )
                with(density) { w.dp.toPx() to h.dp.toPx() }
            }
            // 视口/内容尺寸变化（旋转）后重新钳制平移，不让图拖离中心
            LaunchedEffect(contentWidthPx, contentHeightPx, viewportWidthPx, viewportHeightPx) {
                if (!closing) {
                    offsetState.value = galleryZoomClampOffset(
                        offsetState.value, scaleState.floatValue,
                        contentWidthPx, contentHeightPx,
                        viewportWidthPx, viewportHeightPx,
                    )
                }
            }
            fun animateZoomTo(targetScale: Float, targetOffset: Offset) {
                cancelZoomAnimation()
                if (targetScale > 1f) hiRes = true
                animationJob = coroutineScope.launch {
                    coroutineScope {
                        launch {
                            Animatable(scaleState.floatValue).animateTo(
                                targetScale,
                                tween(250, easing = GalleryMorphEasing),
                            ) { scaleState.floatValue = value }
                        }
                        launch {
                            Animatable(offsetState.value, Offset.VectorConverter)
                                .animateTo(
                                    targetOffset,
                                    tween(250, easing = GalleryMorphEasing),
                                ) { offsetState.value = value }
                        }
                    }
                }
            }
            Box(
                Modifier.size(fittedWidth.dp, fittedHeight.dp)
                    .gallerySharedBounds(
                        viewer.owner,
                        viewer.index,
                        scope,
                        // fitted 矩形四角与背景相接，静止圆角 0dp，
                        // 与源端圆角成对插值不变
                        restCorner = 0.dp,
                        counterpartCorner = viewer.sourceCorner,
                        preMorphCorner = viewer.sourceCorner,
                        overlayZIndex = 1f,
                        overlayClipExpandPx = { bounds ->
                            galleryCloseClipExpandPx(
                                bounds.width,
                                bounds.height,
                                scaleState.floatValue,
                                offsetState.value,
                                morphProgress.value,
                            )
                        },
                        localClip = {
                            !galleryZoomIsTransformed(
                                galleryCloseScale(scaleState.floatValue, morphProgress.value),
                                galleryCloseOffset(offsetState.value, morphProgress.value),
                            )
                        },
                    ).galleryWidthFraction(chromeFraction),
            ) {
                // 唯一一张图：同缓存键 url 首帧命中源端已解码图；
                // fitted 模式 Crop 填动画矩形、裁剪滑动到落地完整显示，
                // 未知比例模式 Fit。内部变换即缩放本身，放大溢出
                // fitted 边界铺满屏幕（祖先不裁剪、窗口裁边）。
                RemoteImage(
                    viewer.url,
                    Modifier.fillMaxSize().graphicsLayer {
                        val progress = morphProgress.value
                        val scale = galleryCloseScale(scaleState.floatValue, progress)
                        val offset = galleryCloseOffset(offsetState.value, progress)
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
                    contentScale = if (aspectRatio != null) {
                        ContentScale.Crop
                    } else {
                        ContentScale.Fit
                    },
                    crossfade = false,
                    cacheKey = if (hiRes) "${viewer.url}#zoom" else viewer.url,
                    placeholderKey = viewer.url,
                    decodeSize = if (hiRes) {
                        androidx.compose.ui.unit.IntSize(
                            decodeSize.width * 2, decodeSize.height * 2,
                        )
                    } else {
                        decodeSize
                    },
                    description = stringResource(R.string.gallery_max_y_1),
                    onAspectRatio = { loadedAspectRatio = it },
                )
            }
            // 全屏透明手势面：只收手势不画图，留白区双击/捏合也响应；
            // 形变期与关闭期禁用，不消费事件落到背景/顶栏
            val gesturesEnabled = gesturesReady && !closing && isTarget
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(gesturesEnabled, viewer) {
                        if (!gesturesEnabled) return@pointerInput
                        detectTapGestures(
                            onDoubleTap = { tap ->
                                val center = Offset(size.width / 2f, size.height / 2f)
                                if (doubleTapShouldReset(scaleState.floatValue)) {
                                    animateZoomTo(1f, Offset.Zero)
                                } else {
                                    animateZoomTo(
                                        DOUBLE_TAP_ZOOM_FACTOR,
                                        galleryZoomDoubleTapOffset(
                                            tap - center,
                                            scaleState.floatValue,
                                            DOUBLE_TAP_ZOOM_FACTOR,
                                            offsetState.value,
                                            contentWidthPx, contentHeightPx,
                                            viewportWidthPx, viewportHeightPx,
                                        ),
                                    )
                                }
                            },
                        )
                    }
                    .pointerInput(
                        gesturesEnabled, viewer,
                        contentWidthPx, contentHeightPx,
                        viewportWidthPx, viewportHeightPx,
                    ) {
                        if (!gesturesEnabled) return@pointerInput
                        awaitEachGesture {
                            val firstDown = awaitFirstDown(
                                requireUnconsumed = false,
                                pass = PointerEventPass.Initial,
                            )
                            cancelZoomAnimation()
                            val velocityTracker = VelocityTracker()
                            velocityTracker.addPosition(
                                firstDown.uptimeMillis, firstDown.position,
                            )
                            var transformed = false
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.isEmpty()) break
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()
                                val centroid = event.calculateCentroid(useCurrent = true)
                                val isPinch = pressed.size >= 2
                                val isPan = pressed.size == 1 &&
                                    scaleState.floatValue > 1.01f &&
                                    panChange != Offset.Zero
                                if (isPinch && zoomChange != 1f) {
                                    transformed = true
                                    hiRes = true
                                    val center = Offset(
                                        size.width / 2f, size.height / 2f,
                                    )
                                    val oldScale = scaleState.floatValue
                                    val newScale = galleryZoomRubberBandScale(
                                        oldScale * zoomChange,
                                    )
                                    val anchored = galleryZoomAnchoredOffset(
                                        centroid - center,
                                        panChange,
                                        oldScale,
                                        newScale,
                                        offsetState.value,
                                    )
                                    val newOffset = galleryZoomRubberBandOffset(
                                        anchored, newScale,
                                        contentWidthPx, contentHeightPx,
                                        viewportWidthPx, viewportHeightPx,
                                    )
                                    scaleState.floatValue = newScale
                                    offsetState.value = newOffset
                                    event.changes.forEach { it.consume() }
                                } else if (isPan) {
                                    transformed = true
                                    velocityTracker.addPosition(
                                        pressed[0].uptimeMillis,
                                        pressed[0].position,
                                    )
                                    offsetState.value = galleryZoomRubberBandOffset(
                                        offsetState.value + panChange,
                                        scaleState.floatValue,
                                        contentWidthPx, contentHeightPx,
                                        viewportWidthPx, viewportHeightPx,
                                    )
                                    event.changes.forEach { it.consume() }
                                }
                            }
                            if (!transformed || closing) return@awaitEachGesture
                            // 松手结算：倍数越界回界内，平移越界回界内，
                            // 界内单指拖动带惯性滑行到边界
                            val scale = scaleState.floatValue
                            val clampedOffset = galleryZoomClampOffset(
                                offsetState.value, scale.coerceIn(1f, MAX_ZOOM_FACTOR),
                                contentWidthPx, contentHeightPx,
                                viewportWidthPx, viewportHeightPx,
                            )
                            when {
                                scale < 1f -> animateZoomTo(1f, Offset.Zero)
                                scale > MAX_ZOOM_FACTOR ->
                                    animateZoomTo(MAX_ZOOM_FACTOR, clampedOffset)
                                offsetState.value != clampedOffset ->
                                    animateZoomTo(scale, clampedOffset)
                                scale > 1.01f -> {
                                    val velocity = velocityTracker.calculateVelocity()
                                    val speed = kotlin.math.hypot(
                                        velocity.x, velocity.y,
                                    )
                                    if (speed > 50f) {
                                        val max = galleryZoomMaxOffset(
                                            scale,
                                            contentWidthPx, contentHeightPx,
                                            viewportWidthPx, viewportHeightPx,
                                        )
                                        cancelZoomAnimation()
                                        animationJob = coroutineScope.launch {
                                            val decay = Animatable(
                                                offsetState.value,
                                                Offset.VectorConverter,
                                            )
                                            decay.updateBounds(
                                                Offset(-max.x, -max.y),
                                                Offset(max.x, max.y),
                                            )
                                            decay.animateDecay(
                                                Offset(velocity.x, velocity.y),
                                                splineBasedDecay(density),
                                            ) { offsetState.value = value }
                                        }
                                    }
                                }
                            }
                        }
                    },
            )
        }
    }
}

/** 图片分组显示的阈值：总数不超过它时保持一排横滑，超过才按文件夹分组进网格。 */
internal const val IMAGE_STRIP_LIMIT = 24

/**
 * 分组网格内容：宿主 AnimatedContent 的网格端。网格内点开查看器，
 * 源端读宿主同一查看器状态同帧隐藏，关闭缩回网格当前张；
 * 查看器打开期间网格返回键停用，先关查看器再关网格。
 */
@Composable
private fun AnimatedVisibilityScope.GalleryGridContent(
    host: GalleryHostState,
    grid: GalleryGridState,
) {
    val group = grid.group
    val gridState = rememberLazyGridState()
    val viewerOpen = host.isViewerOpen(grid.owner)
    Nav3Back(enabled = host.grid == grid && !viewerOpen) { host.closeGrid() }
    val overlayScope = this
    FullscreenOverlayShell(
        title = "${group.label.text()} · ${group.urls.size}",
        onClose = { host.closeGrid() },
    ) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(3),
            // 网格内容随壳层线性淡变；查看器打开期间整网格源端隐藏
            modifier = with(overlayScope) {
                Modifier.animateEnterExit(
                    enter = GalleryShellEnterTransition,
                    exit = GalleryShellExitTransition,
                    label = "galleryGrid",
                )
            }.fillMaxSize().statusBarsPadding()
                .padding(start = 8.dp, end = 8.dp, top = 56.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            gridItemsIndexed(group.urls, key = { index, url -> "$index:$url" }, contentType = { _, _ -> "image" }) { index, url ->
                var aspectRatio by remember(url) { mutableStateOf<Float?>(null) }
                Box(Modifier.aspectRatio(1f)) {
                    AnimatedVisibility(
                        visible = !viewerOpen,
                        enter = GalleryEnterTransition,
                        exit = GalleryExitTransition,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Box(
                            Modifier.fillMaxSize()
                                .gallerySharedBounds(grid.owner, index, this@AnimatedVisibility, restCorner = 8.dp, counterpartCorner = 0.dp)
                                .background(MaterialTheme.colorScheme.secondaryContainer)
                                .clickable {
                                    if (host.viewer == null) {
                                        host.requestMorph {
                                            host.openViewer(
                                                GalleryViewerState(
                                                    owner = grid.owner,
                                                    index = index,
                                                    url = url,
                                                    total = group.urls.size,
                                                    sourceCorner = 8.dp,
                                                    aspectRatio = aspectRatio,
                                                ),
                                            )
                                        }
                                    }
                                },
                        ) {
                            RemoteImage(url, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, decodePx = 360, cacheKey = url, description = stringResource(R.string.gallery_image_strip_1, index + 1), onAspectRatio = { aspectRatio = it })
                        }
                    }
                }
            }
        }
    }
}

/**
 * 插画区内容：图片少时一排横滑（与旧版一致）；多时按文件夹分组，
 * 每组一行入口（缩略图预览 + 组名 + 张数），点进三列网格，单图查看。
 * 打开只同步写宿主单状态，查看器/网格由 AppRoot 宿主 AnimatedContent
 * 渲染，源端与查看器端同帧翻转。
 */
@Composable
internal fun ImageGroupsSection(groups: List<FileTree.ImageGroup>, thumbSize: Dp = 104.dp) {
    val total = groups.sumOf { it.urls.size }
    // 本入口实例的共享 owner：同屏多组/多详情不串键
    val sharedOwner = remember { "gallery-" + java.util.UUID.randomUUID().toString() }
    val host = LocalGalleryHost.current
    if (total <= IMAGE_STRIP_LIMIT) {
        val urls = groups.flatMap { it.urls }
        ImageStrip(
            urls,
            thumbSize,
            viewerOpen = host?.isViewerOpen(sharedOwner) == true,
            sharedOwner = sharedOwner,
        ) { index, aspectRatio ->
            if (host != null && host.viewer == null) {
                host.requestMorph {
                    host.openViewer(
                        GalleryViewerState(
                            owner = sharedOwner,
                            index = index,
                            url = urls[index],
                            total = urls.size,
                            sourceCorner = 12.dp,
                            aspectRatio = aspectRatio,
                        ),
                    )
                }
            }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            groups.forEach { group ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .clickable {
                            host?.openGrid(GalleryGridState(sharedOwner, group))
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    group.urls.take(3).forEach { url ->
                        Box(
                            Modifier.size(52.dp).clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                        ) {
                            RemoteImage(url, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, decodePx = 200)
                        }
                    }
                    Text(
                        "${group.label.text()} · ${group.urls.size}",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
