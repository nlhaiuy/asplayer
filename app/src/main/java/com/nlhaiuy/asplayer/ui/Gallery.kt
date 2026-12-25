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
import androidx.compose.animation.core.LinearOutSlowInEasing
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
import kotlinx.coroutines.flow.first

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
 */

/** 共享键：owner 区分入口实例（封面/插画条/分组），index 是组内下标。 */
internal data class GallerySharedKey(val owner: String, val index: Int)

internal fun gallerySharedKey(owner: String, index: Int) = GallerySharedKey(owner, index)

// ImageMorph 数值（MorphDimens）：开 500ms、关 400ms，emphasized 曲线
// CubicBezier(0.2,0,0,1)；圆角上升 200ms；chrome 宽度分数 0.65 起淡入，
// 定时淡入 1000ms、淡出 120ms；backdrop 关闭过半消失；gate 启动超时 300ms。
internal const val GALLERY_MORPH_OPEN_MS = 500
internal const val GALLERY_MORPH_CLOSE_MS = 400
internal const val GALLERY_MORPH_RISE_MS = 200
internal const val GALLERY_CHROME_START_WIDTH = 0.65f
internal const val GALLERY_CHROME_FADE_IN_MS = 1000
internal const val GALLERY_CHROME_FADE_OUT_MS = 120
internal const val GALLERY_BACKDROP_EXIT_FRACTION = 0.5f
internal const val GALLERY_MORPH_GATE_TIMEOUT_MS = 300L
internal val GalleryMorphEasing: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/** 开长关短：目标面积更大是打开（源→fitted 矩形），更小是关闭。
 * 用面积不用宽度：竖图 fitted 宽度可能小于封面源宽，宽度判定会把
 * 打开误判成关闭时长。 */
internal fun galleryMorphDurationMs(opening: Boolean): Int =
    if (opening) GALLERY_MORPH_OPEN_MS else GALLERY_MORPH_CLOSE_MS

internal fun galleryMorphOpening(initialBounds: Rect, targetBounds: Rect): Boolean =
    targetBounds.width * targetBounds.height > initialBounds.width * initialBounds.height

private val GalleryBoundsTransform = BoundsTransform { initialBounds, targetBounds ->
    tween<Rect>(
        galleryMorphDurationMs(galleryMorphOpening(initialBounds, targetBounds)),
        easing = GalleryMorphEasing,
    )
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

/** 分组网格壳层淡变（非照片形变）：线性 250ms，沿用 asplayer 既有数值。 */
internal val GalleryShellEnterTransition =
    fadeIn(tween(SHARED_BOUNDS_MS, easing = LinearEasing))
internal val GalleryShellExitTransition =
    fadeOut(tween(SHARED_BOUNDS_MS, easing = LinearEasing))

/** 圆角成对：每端向对方静止圆角旅行，中途相遇。 */
internal fun galleryCounterpartRadius(counterpart: Dp): Dp = counterpart

/** 上升圆角快跑 200ms，下降圆角骑打开 bounds 500ms（MorphCornerRadius）。 */
internal fun galleryRadiusDurationMs(entering: Boolean, rest: Dp, counterpart: Dp): Int {
    val toward = if (entering) rest else counterpart
    val from = if (entering) counterpart else rest
    return if (toward > from) GALLERY_MORPH_RISE_MS else GALLERY_MORPH_OPEN_MS
}

internal fun galleryRadiusSpec(
    entering: Boolean,
    rest: Dp,
    counterpart: Dp,
): FiniteAnimationSpec<Dp> {
    val duration = galleryRadiusDurationMs(entering, rest, counterpart)
    return if (duration == GALLERY_MORPH_RISE_MS) {
        tween(duration, easing = LinearOutSlowInEasing)
    } else {
        tween(duration, easing = GalleryMorphEasing)
    }
}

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
            galleryRadiusSpec(
                entering = targetState == EnterExitState.Visible,
                rest = rest,
                counterpart = counterpart,
            )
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
        path.addRoundRect(RoundRect(bounds, CornerRadius(corner)))
        return path
    }
}

@Composable
private fun rememberGalleryOverlayClip(
    radius: State<Dp>,
): androidx.compose.animation.SharedTransitionScope.OverlayClip {
    val current = rememberUpdatedState(radius)
    return remember { GalleryRoundedOverlayClip { current.value.value } }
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
 * 300ms 超时释放。中断共享转场会给同 key 留多余条目、后续留残影副本，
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
 * enter/exit None、RemeasureToBounds、开长关短、动态圆角 OverlayClip、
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
        val overlayClip = rememberGalleryOverlayClip(radius)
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
            clip = true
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
    // 顶栏几何 alpha（根容器宽度分数）× 定时淡入1000/淡出120。
    // 非 staged（分组网格）沿用壳层线性淡变。
    val transition = this.transition
    val progress = transition.animateFloat(
        transitionSpec = {
            tween(
                galleryMorphDurationMs(targetState == EnterExitState.Visible),
                easing = GalleryMorphEasing,
            )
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
            enter = fadeIn(tween(GALLERY_CHROME_FADE_IN_MS, easing = GalleryMorphEasing)),
            exit = fadeOut(tween(GALLERY_CHROME_FADE_OUT_MS, easing = LinearEasing)),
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
 * 无 Pager 翻页、无缩放/平移视口。共享目标是居中的 fitted 矩形：
 * 形变中图片 Crop 填动画矩形、裁剪比例逐帧滑动到图片比例，落地即
 * 完整显示，矩形外是壳层 surface 背景。比例未知（源图未加载完）时
 * 整场走全屏 Fit 兜底，不中途切换几何，避免跳变。
 * 本函数只在宿主 AnimatedContent 的查看器端组合，scope 即其
 * AnimatedVisibilityScope；关闭经 gate 同步清单状态，退出内容由
 * AnimatedContent 保留到共享转场结束。
 */
@Composable
private fun AnimatedVisibilityScope.ImageViewerContent(
    host: GalleryHostState,
    viewer: GalleryViewerState,
) {
    val scope = this
    val chromeFraction = remember { GalleryWidthFraction() }
    // 退出途中本内容仍组合，但返回键只认当前目标状态，避免重复关闭
    val isTarget = host.viewer == viewer
    fun requestClose() {
        host.requestMorph { host.closeViewer() }
    }
    Nav3Back(enabled = isTarget) { requestClose() }
    // 几何整场锁定：比例已知走 fitted 矩形，未知走全屏 Fit，
    // 加载完成不切换，避免目标边界中途跳变
    val aspectRatio = remember(viewer) { viewer.aspectRatio }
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
                    ).galleryWidthFraction(chromeFraction),
            ) {
                // 同缓存键 url：首帧命中源端已解码图，不空白（两端同一
                // painter 的等价处理）。fitted 模式 Crop 填动画矩形、
                // 裁剪滑动到落地完整显示；未知比例模式 Fit 完整显示。
                RemoteImage(
                    viewer.url,
                    Modifier.fillMaxSize(),
                    contentScale = if (aspectRatio != null) {
                        ContentScale.Crop
                    } else {
                        ContentScale.Fit
                    },
                    crossfade = false,
                    cacheKey = viewer.url,
                    decodeSize = rememberLargeImageDecodeSize(),
                    description = stringResource(R.string.gallery_max_y_1),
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
