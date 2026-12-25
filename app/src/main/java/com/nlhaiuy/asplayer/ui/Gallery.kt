package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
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
 * 图片查看器共享元素转场，完全照 compose-lab ImageMorph（MIT）机制：
 * SharedTransitionLayout 内源端与查看器一进一出，进出转场 None，查看器
 * 在上，sharedBounds 同 key 配对，RemeasureToBounds 每帧重排使裁剪比例
 * 滑动，源端圆角与查看器 0dp 成对插值，chrome 在共享节点外分阶段淡入，
 * 打开/关闭经 morph gate 串行。asplayer 保留同窗口覆盖层形态（与
 * compose-lab ProfileGallery 的 AnimatedVisibility None + 源槽保留等价，
 * 不是 ImageMorph 独立组件的 AnimatedContent 本体）：详情留在下面，
 * LazyRow/LazyGrid 点开的那张本就已组合且槽位保留，关闭缩回原位；
 * 查看器单图形态，无翻页落点跟随。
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

/** 开长关短：目标更宽是打开（源→全屏），更窄是关闭。 */
internal fun galleryMorphDurationMs(opening: Boolean): Int =
    if (opening) GALLERY_MORPH_OPEN_MS else GALLERY_MORPH_CLOSE_MS

private val GalleryBoundsTransform = BoundsTransform { initialBounds, targetBounds ->
    tween<Rect>(
        galleryMorphDurationMs(targetBounds.width > initialBounds.width),
        easing = GalleryMorphEasing,
    )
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

/** 覆盖层内容：[visible] 为目标显隐。共享配对常开，不随转场状态传参。 */
internal typealias GalleryOverlayContent =
    @Composable AnimatedVisibilityScope.(visible: Boolean) -> Unit

internal class GalleryOverlayEntry(val id: String) {
    var visible by mutableStateOf(false)
    var content by mutableStateOf<GalleryOverlayContent?>(null)
    var onExited: () -> Unit = {}
}

/**
 * 同窗口全屏覆盖层宿主状态：查看器/分组网格注册进来，AppRoot 在
 * SharedTransitionLayout 内、页面之上统一渲染。注册顺序即叠放顺序
 * （网格先注册、查看器后注册，查看器在网格之上）。
 */
internal class GalleryOverlayHolder {
    val entries = mutableStateListOf<GalleryOverlayEntry>()
    val anyVisible: Boolean get() = entries.any { it.visible }

    /** AppRoot 宿主在 SharedTransitionLayout 内装配的 morph gate；未装配时直通。 */
    var morphGate: ((() -> Unit) -> Unit)? = null

    fun requestMorph(action: () -> Unit) {
        val gate = morphGate
        if (gate == null) action() else gate(action)
    }
}

internal val LocalGalleryOverlay = staticCompositionLocalOf<GalleryOverlayHolder?> { null }

/** 把全屏覆盖层注册到根宿主；调用方保持组合到退出动画结束（onExited 后再清数据）。 */
@Composable
internal fun GalleryOverlay(
    id: String,
    visible: Boolean,
    onExited: () -> Unit = {},
    content: GalleryOverlayContent,
) {
    val holder = LocalGalleryOverlay.current
    if (holder == null) {
        // 无宿主（预览/测试）：就地 AnimatedVisibility，共享配对仍成立但不覆盖全屏
        AnimatedVisibility(visible, enter = EnterTransition.None, exit = ExitTransition.None) {
            content(visible)
        }
        return
    }
    val entry = remember(holder, id) {
        holder.entries.firstOrNull { it.id == id }
            ?: GalleryOverlayEntry(id).also { holder.entries.add(it) }
    }
    SideEffect {
        entry.visible = visible
        entry.content = content
        entry.onExited = onExited
    }
    DisposableEffect(holder, entry) {
        onDispose { holder.entries.remove(entry) }
    }
}

/** AppRoot 渲染：每个注册覆盖层一个 AnimatedVisibility，父级不淡变，
 * 背景/顶栏由子项 animateEnterExit 单独淡变；共享配对常开。 */
@Composable
internal fun GalleryOverlayHost(holder: GalleryOverlayHolder) {
    val shared = LocalSharedScope.current
    if (shared != null) {
        val gate = rememberGalleryMorphGate(shared)
        SideEffect { holder.morphGate = gate }
    }
    holder.entries.forEach { entry ->
        key(entry.id) {
            AnimatedVisibility(
                visible = entry.visible,
                enter = EnterTransition.None,
                exit = ExitTransition.None,
            ) {
                val content = entry.content
                if (content != null) {
                    content(entry.visible)
                }
                LaunchedEffect(transition.currentState) {
                    if (transition.currentState == EnterExitState.PostExit) entry.onExited()
                }
            }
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
    onOpen: (Int) -> Unit,
) {
    val listState = rememberLazyListState()
    LazyRow(
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(urls, key = { index, url -> "$index:$url" }, contentType = { _, _ -> "image" }) { index, url ->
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
                            .clickable { onOpen(index) },
                    ) {
                        // 缓存键与查看器同为 url（官方异步图共享要求）：查看器
                        // placeholder 直接命中已解码缩略图，转场不闪空白
                        RemoteImage(url, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, decodePx = 360, cacheKey = url, description = stringResource(R.string.gallery_image_strip_1, index + 1))
                    }
                }
            }
        }
    }
}

/**
 * 全屏看图，完全照 compose-lab MorphDetail 单图形态：点哪张开哪张，
 * 全屏 Crop 照片，关闭缩回原位。无 Pager 翻页、无缩放/平移视口
 * （用户明确要求完全照抄 ImageMorph，移除翻页与缩放）。
 * 调用方保持组合到 [onExited] 再清数据。
 */
@Composable
internal fun ImageViewer(
    urls: List<String>,
    start: Int,
    visible: Boolean,
    sharedOwner: String,
    sourceCorner: Dp = 12.dp,
    onClose: () -> Unit,
    onExited: () -> Unit = {},
) {
    GalleryOverlay(id = "$sharedOwner-viewer", visible = visible, onExited = onExited) { overlayVisible ->
        val scope = this
        val overlay = LocalGalleryOverlay.current
        val chromeFraction = remember { GalleryWidthFraction() }
        val index = start.coerceIn(0, (urls.size - 1).coerceAtLeast(0))
        val url = urls.getOrNull(index)
        fun requestClose() {
            // 关闭请求经 morph gate 串行：形变中来的关闭排队等落地
            if (overlay != null) overlay.requestMorph(onClose) else onClose()
        }
        Nav3Back(enabled = overlayVisible) { requestClose() }
        FullscreenOverlayShell(
            title = "${index + 1} / ${urls.size}",
            onClose = ::requestClose,
            stagedChrome = true,
            chromeFraction = chromeFraction,
            contentModifier = Modifier.gallerySharedBounds(
                sharedOwner,
                index,
                scope,
                restCorner = 0.dp,
                counterpartCorner = sourceCorner,
                preMorphCorner = sourceCorner,
                overlayZIndex = 1f,
            ).galleryWidthFraction(chromeFraction),
        ) {
            if (url != null) {
                // 同缓存键 url：首帧命中源端已解码图，不空白（MorphDetail
                // 两端同一 painter 的等价处理）；全屏 Crop 与 MorphDetail 一致
                RemoteImage(
                    url,
                    Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    crossfade = false,
                    cacheKey = url,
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
 * 插画区内容：图片少时一排横滑（与旧版一致）；多时按文件夹分组，
 * 每组一行入口（缩略图预览 + 组名 + 张数），点进三列网格，单图查看。
 * 网格与查看器都是同窗口覆盖层（不再 Dialog），网格内点开同样共享飞行，
 * 关掉查看器缩回网格当前张，返回再关网格回详情。
 */
@Composable
internal fun ImageGroupsSection(groups: List<FileTree.ImageGroup>, thumbSize: Dp = 104.dp) {
    val total = groups.sumOf { it.urls.size }
    // 本入口实例的共享 owner：同屏多组/多详情不串键
    val sharedOwner = remember { "gallery-" + java.util.UUID.randomUUID().toString() }
    var viewer by remember(groups) { mutableStateOf<Pair<List<String>, Int>?>(null) }
    var viewerVisible by remember(groups) { mutableStateOf(false) }
    var gridGroup by remember(groups) { mutableStateOf<FileTree.ImageGroup?>(null) }
    var gridVisible by remember(groups) { mutableStateOf(false) }
    var viewerSourceCorner by remember(groups) { mutableStateOf(12.dp) }
    val overlay = LocalGalleryOverlay.current
    if (total <= IMAGE_STRIP_LIMIT) {
        val urls = groups.flatMap { it.urls }
        ImageStrip(
            urls,
            thumbSize,
            viewerOpen = viewerVisible,
            sharedOwner = sharedOwner,
        ) {
            if (!viewerVisible) {
                val open = {
                    viewer = urls to it
                    viewerSourceCorner = 12.dp
                    viewerVisible = true
                }
                if (overlay != null) overlay.requestMorph(open) else open()
            }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            groups.forEach { group ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .clickable {
                            gridGroup = group
                            gridVisible = true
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
    // 分组网格覆盖层：先注册（在查看器之下）。数据保留到退出动画结束再清。
    GalleryOverlay(
        id = "$sharedOwner-grid",
        visible = gridVisible && gridGroup != null,
        onExited = { if (!gridVisible) gridGroup = null },
    ) { overlayVisible ->
        val group = gridGroup
        if (group != null) {
            val gridState = rememberLazyGridState()
            Nav3Back(enabled = overlayVisible && !viewerVisible) { gridVisible = false }
            val overlayScope = this
            FullscreenOverlayShell(
                title = "${group.label.text()} · ${group.urls.size}",
                onClose = { gridVisible = false },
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
                        Box(Modifier.aspectRatio(1f)) {
                            AnimatedVisibility(
                                visible = !viewerVisible,
                                enter = GalleryEnterTransition,
                                exit = GalleryExitTransition,
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                Box(
                                    Modifier.fillMaxSize()
                                        .gallerySharedBounds(sharedOwner, index, this@AnimatedVisibility, restCorner = 8.dp, counterpartCorner = 0.dp)
                                        .background(MaterialTheme.colorScheme.secondaryContainer)
                                        .clickable {
                                            if (!viewerVisible) {
                                                val open = {
                                                    viewer = group.urls to index
                                                    viewerSourceCorner = 8.dp
                                                    viewerVisible = true
                                                }
                                                if (overlay != null) {
                                                    overlay.requestMorph(open)
                                                } else {
                                                    open()
                                                }
                                            }
                                        },
                                ) {
                                    RemoteImage(url, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, decodePx = 360, cacheKey = url, description = stringResource(R.string.gallery_image_strip_1, index + 1))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    viewer?.let { (urls, start) ->
        ImageViewer(
            urls,
            start,
            visible = viewerVisible,
            sharedOwner = sharedOwner,
            sourceCorner = viewerSourceCorner,
            onClose = { viewerVisible = false },
            onExited = { if (!viewerVisible) viewer = null },
        )
    }
}
