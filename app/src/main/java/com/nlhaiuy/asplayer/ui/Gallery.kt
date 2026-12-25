package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nlhaiuy.asplayer.R
import com.nlhaiuy.asplayer.core.FileTree
import kotlinx.coroutines.flow.first
import me.saket.telephoto.zoomable.DynamicZoomSpec
import me.saket.telephoto.zoomable.EnabledZoomGestures
import me.saket.telephoto.zoomable.OverzoomEffect
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState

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
 * 缩放对照（Telephoto 0.19.0，AGENTS 组件库清单）：
 * 数值：双击适配大小 2.5 倍、捏合上限适配大小 5 倍、形变 250ms、
 * 淡变 125ms；库的 zoomTo/ZoomSpec.maximum 是相对原图绝对倍数，
 * userZoom 才是相对适配大小，换算见下方纯函数与单测（400/560/1200/
 * 3000px）。状态流：形变期只有 fitted 共享节点（RemoteImage Crop），
 * 落地后才组合全屏 Telephoto 视口（Fit，未放大与 fitted 矩形同几何），
 * 共享图在缩放图显示后隐藏防边缘透出；形变途中无缩放手势。前提：
 * 共享节点不挂全屏视口（v2.0.909 根源），缩放视口全屏裁剪、放大可铺满屏幕；
 * 同 cacheKey/解码框命中已解码图，子采样从磁盘原图补清晰度。
 * 差异：无翻页故无 Pager 仲裁/非当前页重置；双击复原期关平移防与
 * 还原动画打架。自测：四入口打开返回、双击点位放大/还原、捏合中心/
 * 上限、拖动惯性、放大后边缘返回与 ×。
 *
 * 放大直接关闭对照（谷歌相册式，还原目标就是源缩略图）：
 * 数值：一段 250ms，形变曲线 CubicBezier(0.2,0,0,1) 统一驱动共享
 * 边界、内部缩放倍数、平移、裁剪扩张量与成对圆角；淡变仍 125ms。
 * 状态流：关闭帧快照 Telephoto 的 userZoom/offset，同一帧撤缩放层、
 * 共享节点图片带同一变换接管（起帧几何不变），随形变进度把倍数收到
 * 1、平移收到 0，落点即源矩形的 Crop 缩略图；不经完整显示、不等待
 * resetZoom。双击还原仍回完整显示（查看器内手势不变）。前提：共享
 * 节点仍是 fitted 矩形不挂全屏视口，源位置/尺寸/圆角由共享配对给
 * 出不另捕坐标；关闭期本地裁剪放开、OverlayClip 按变换溢出量扩张，
 * 否则放大图会被 fitted 边界切掉。差异：接管图是已解码大图而非
 * Telephoto 子采样瓦片，几何不跳、清晰度可能略降；比例未知时落点
 * 仍是既有全屏 Fit 兜底几何。自测：放大平移到角落后边缘返回/×
 * 直接缩回无跳变、未放大关闭不回归、四入口落点。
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

/** 双击目标倍数：适配大小（userZoom=1）的 2.5 倍，点哪放大哪。 */
internal const val DOUBLE_TAP_ZOOM_FACTOR = 2.5f

/** 捏合最大倍数：适配大小的 5 倍。 */
internal const val MAX_ZOOM_FACTOR = 5f

/** 已放大到双击目标或以上时双击还原，否则放大到目标。入参 userZoom。 */
internal fun doubleTapShouldReset(currentUserZoom: Float): Boolean =
    currentUserZoom.isFinite() && currentUserZoom >= DOUBLE_TAP_ZOOM_FACTOR - 0.05f

/**
 * Telephoto zoomTo/ZoomSpec.maximum 的 factor 相对原图绝对倍数，
 * userZoom 相对适配大小。双击传目标倍数 × 初始适配倍数
 * （initialScale=适配尺寸/原图尺寸），不同分辨率实际倍数一致；
 * initialScale 未就绪时退回目标倍数本身。不用 zoomBy（库内基准问题）。
 */
internal fun doubleTapZoomToFactor(initialScale: Float): Float {
    val scale = initialScale.takeIf { it.isFinite() && it > 0f } ?: 1f
    return DOUBLE_TAP_ZOOM_FACTOR * scale
}

/** 初始适配倍数 = 适配后长边 / 原图长边（与库 recommend 同算法）。 */
internal fun initialScaleFactor(scaledMaxDimension: Float, unscaledMaxDimension: Float): Float =
    if (scaledMaxDimension.isFinite() && unscaledMaxDimension.isFinite() &&
        scaledMaxDimension > 0f && unscaledMaxDimension > 0f
    ) {
        scaledMaxDimension / unscaledMaxDimension
    } else {
        1f
    }

/** 捏合上限绝对倍数 = 初始适配倍数 × 5，换算回 userZoom 恒为 5。 */
internal fun maxZoomFactorForInitialScale(initialScale: Float): Float {
    val scale = initialScale.takeIf { it.isFinite() && it > 0f } ?: 1f
    return MAX_ZOOM_FACTOR * scale
}

/** 放大关闭快照：关闭帧的倍数与平移（px），共享节点图片同变换接管。 */
internal data class GalleryDirectCloseSnapshot(
    val userZoom: Float,
    val offsetX: Float,
    val offsetY: Float,
)

/** 是否走放大直接关闭：放大/缩小橡皮筋/平移过才需要变换接管。 */
internal fun shouldDirectCloseFromZoom(
    userZoom: Float,
    offsetX: Float,
    offsetY: Float,
): Boolean =
    userZoom.isFinite() && offsetX.isFinite() && offsetY.isFinite() &&
        (kotlin.math.abs(userZoom - 1f) > 0.01f ||
            kotlin.math.abs(offsetX) > 1f || kotlin.math.abs(offsetY) > 1f)

/**
 * 直接关闭统一进度：progress 为形变进度（1=查看器稳态，0=源落点，
 * 已按形变曲线缓动）。倍数收到 1、平移收到 0，起帧与 Telephoto
 * 显示几何一致，落帧即源矩形 Crop 缩略图。纯逻辑，可测。
 */
internal fun galleryDirectCloseScale(
    snapshot: GalleryDirectCloseSnapshot,
    progress: Float,
): Float {
    val p = progress.coerceIn(0f, 1f)
    return 1f + (snapshot.userZoom - 1f) * p
}

internal fun galleryDirectCloseOffsetX(
    snapshot: GalleryDirectCloseSnapshot,
    progress: Float,
): Float = snapshot.offsetX * progress.coerceIn(0f, 1f)

internal fun galleryDirectCloseOffsetY(
    snapshot: GalleryDirectCloseSnapshot,
    progress: Float,
): Float = snapshot.offsetY * progress.coerceIn(0f, 1f)

/**
 * OverlayClip 扩张量：恰好包住变换后图片的溢出（边界半宽×(倍数-1)
 * + 平移量），起帧包住整张放大图，落帧为 0 收回源边界。纯逻辑。
 */
internal fun galleryDirectCloseClipExpandPx(
    boundsWidth: Float,
    boundsHeight: Float,
    snapshot: GalleryDirectCloseSnapshot,
    progress: Float,
): Float {
    val scale = galleryDirectCloseScale(snapshot, progress)
    val overflowX = boundsWidth * kotlin.math.abs(scale - 1f) / 2f +
        kotlin.math.abs(galleryDirectCloseOffsetX(snapshot, progress))
    val overflowY = boundsHeight * kotlin.math.abs(scale - 1f) / 2f +
        kotlin.math.abs(galleryDirectCloseOffsetY(snapshot, progress))
    return maxOf(overflowX, overflowY)
}

/** 手势开关：关闭期全关；双击复原期只留缩放（捏合可打断）；平时缩放+平移。 */
internal fun galleryZoomGestures(closing: Boolean, resetting: Boolean): EnabledZoomGestures =
    when {
        closing -> EnabledZoomGestures.None
        resetting -> EnabledZoomGestures.ZoomOnly
        else -> EnabledZoomGestures.ZoomAndPan
    }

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
 * 缩放层与形变层分工：形变期只有 fitted 共享节点，无缩放手势；落地
 * 后组合全屏 Telephoto 视口（Fit，未放大与 fitted 矩形同几何、同
 * cacheKey/解码框），双击 2.5 倍点哪放大哪、捏合上限 5 倍、拖动
 * 惯性、越界橡皮筋、子采样。共享节点不挂全屏视口，避免 v2.0.909
 * 全屏边界裁切/偏移。放大关闭不先 resetZoom：关闭帧快照倍数/平移，
 * 同一帧撤缩放层、共享节点图片带同一变换接管，一段 250ms 形变把
 * 边界/倍数/平移/裁剪/圆角同步收到源缩略图，不经完整显示。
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
    // 退出途中本内容仍组合，但返回键只认当前目标状态，避免重复关闭
    val isTarget = host.viewer == viewer
    // 缩放状态：DynamicZoomSpec 必须 remember 住，逐次新建会让库内
    // 状态失效。捏合上限按初始适配倍数换算到适配大小 5 倍。
    val zoomSpec = remember(viewer.url) {
        DynamicZoomSpec { inputs ->
            val initialScale = initialScaleFactor(
                scaledMaxDimension = inputs.scaledContentBounds.size.maxDimension,
                unscaledMaxDimension = inputs.unscaledContentSize.maxDimension,
            )
            ZoomSpec(
                maxZoomFactor = maxZoomFactorForInitialScale(initialScale),
                overzoomEffect = OverzoomEffect.RubberBanding,
            )
        }
    }
    val zoomableState = rememberZoomableState(zoomSpec = zoomSpec)
    val zoomImageState = rememberZoomableImageState(zoomableState)
    // 形变落地才组合缩放层；关闭流程开始后不再组合，避免关闭排队
    // 期间缩放层闪现。closing 同时锁住重复关闭与缩放手势。
    var zoomReady by remember(viewer) { mutableStateOf(false) }
    var closing by remember(viewer) { mutableStateOf(false) }
    var resetting by remember(viewer) { mutableStateOf(false) }
    // 放大直接关闭快照：非空时共享节点图片带变换接管、裁剪扩张
    var directClose by remember(viewer) {
        mutableStateOf<GalleryDirectCloseSnapshot?>(null)
    }
    // 形变统一进度（1=稳态，0=源落点），与 boundsTransform 同规格，
    // 直接关闭的倍数/平移/裁剪扩张都由它驱动，同步不跳变
    val morphProgress = scope.transition.animateFloat(
        transitionSpec = {
            tween(GALLERY_MORPH_MS, easing = GalleryMorphEasing)
        },
        label = "galleryDirectCloseProgress",
    ) { state -> if (state == EnterExitState.Visible) 1f else 0f }
    LaunchedEffect(viewer, shared) {
        if (shared == null) {
            if (host.viewer == viewer && !closing) zoomReady = true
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
            if (host.viewer == viewer && !closing) zoomReady = true
        }
    }
    fun requestClose() {
        if (closing) return
        closing = true
        val transformation = zoomableState.contentTransformation
        val userZoom = transformation.scaleMetadata.userZoom
        val offset = transformation.offset
        if (zoomReady && shouldDirectCloseFromZoom(userZoom, offset.x, offset.y)) {
            // 放大直接关闭：快照变换、同一帧撤缩放层，共享节点图片
            // 带同一变换接管，形变一段缩回源缩略图，不等还原
            directClose = GalleryDirectCloseSnapshot(userZoom, offset.x, offset.y)
        }
        zoomReady = false
        host.requestMorph { host.closeViewer() }
    }
    Nav3Back(enabled = isTarget) { requestClose() }
    // 几何整场锁定：比例已知走 fitted 矩形，未知走全屏 Fit，
    // 加载完成不切换，避免目标边界中途跳变
    val aspectRatio = remember(viewer) { viewer.aspectRatio }
    val decodeSize = rememberLargeImageDecodeSize()
    val context = LocalContext.current
    // 与形变层同解码框、同缓存键：缩放层首帧命中已解码图不空白，
    // 子采样从磁盘缓存原图分块补清晰度（库会强制写磁盘缓存）。
    val zoomRequest = remember(viewer.url, context, decodeSize) {
        ImageRequest.Builder(context)
            .data(viewer.url)
            .size(decodeSize.width, decodeSize.height)
            .crossfade(false)
            .memoryCacheKey(viewer.url)
            .placeholderMemoryCacheKey(viewer.url)
            .build()
    }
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
                            directClose?.let { snapshot ->
                                galleryDirectCloseClipExpandPx(
                                    bounds.width,
                                    bounds.height,
                                    snapshot,
                                    morphProgress.value,
                                )
                            } ?: 0f
                        },
                        localClip = { directClose == null },
                    ).galleryWidthFraction(chromeFraction),
            ) {
                // 同缓存键 url：首帧命中源端已解码图，不空白（两端同一
                // painter 的等价处理）。fitted 模式 Crop 填动画矩形、
                // 裁剪滑动到落地完整显示；未知比例模式 Fit 完整显示。
                // 缩放图显示后隐藏本层，防放大平移时 fitted 图边缘透出。
                val zoomDisplayed = zoomReady &&
                    (zoomImageState.isImageDisplayed || zoomImageState.isPlaceholderDisplayed)
                RemoteImage(
                    viewer.url,
                    Modifier.fillMaxSize().graphicsLayer {
                        alpha = if (zoomDisplayed) 0f else 1f
                        // 放大直接关闭接管变换：起帧与 Telephoto 显示
                        // 几何一致，随形变进度收到源缩略图
                        directClose?.let { snapshot ->
                            val progress = morphProgress.value
                            val scale = galleryDirectCloseScale(snapshot, progress)
                            scaleX = scale
                            scaleY = scale
                            translationX =
                                galleryDirectCloseOffsetX(snapshot, progress)
                            translationY =
                                galleryDirectCloseOffsetY(snapshot, progress)
                        }
                    },
                    contentScale = if (aspectRatio != null) {
                        ContentScale.Crop
                    } else {
                        ContentScale.Fit
                    },
                    crossfade = false,
                    cacheKey = viewer.url,
                    decodeSize = decodeSize,
                    description = stringResource(R.string.gallery_max_y_1),
                )
            }
            if (zoomReady) {
                // 全屏缩放视口：未放大 Fit 完整显示与 fitted 矩形同几何，
                // 放大后裁剪范围全屏、图片可铺满屏幕平移查看。
                ZoomableAsyncImage(
                    model = zoomRequest,
                    contentDescription = stringResource(R.string.gallery_max_y_1),
                    gestures = galleryZoomGestures(closing = closing, resetting = resetting),
                    state = zoomImageState,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                    clipToBounds = true,
                    onDoubleClick = { state, centroid ->
                        val metadata = state.contentTransformation.scaleMetadata
                        if (doubleTapShouldReset(metadata.userZoom)) {
                            resetting = true
                            try {
                                state.resetZoom()
                            } finally {
                                resetting = false
                            }
                        } else {
                            state.zoomTo(
                                zoomFactor = doubleTapZoomToFactor(metadata.initialScale.scaleX),
                                centroid = centroid,
                            )
                        }
                    },
                )
            }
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
