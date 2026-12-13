package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.navigation3.ui.LocalNavAnimatedContentScope

/*
 * 列表卡片到详情页的容器展开（Material 3 container transform），封面作为其中的共享元素。
 * 卡片矩形连同圆角放大成整屏，详情页按原尺寸排版、随矩形逐渐露出，不缩放；返回时收回卡片。
 * 飞行中的内容画在 SharedTransitionLayout 的覆盖层里，父容器的 clip 管不到，
 * 圆角和列表可视区裁切在这里单独处理。迷你播放条在覆盖层之上。
 */

internal val LocalSharedScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

/** Pager 预组合的相邻页置为 false：同一作品出现在两页时，只有当前页参与匹配。 */
internal val LocalSharedCoverEnabled = compositionLocalOf { true }

/** 当前目的地的标识。卡片的 key 带上它，只有点开详情的那一页能和详情配对。 */
internal val LocalPageId = compositionLocalOf { "" }

/** 作品 → 点开它的卡片所在目的地。 */
internal val LocalCardOrigins = staticCompositionLocalOf<MutableMap<String, String>> { mutableMapOf() }

/** 当前列表可视区的顶部（根坐标）。 */
internal val LocalListTop = compositionLocalOf<() -> Float> { { 0f } }

/** 最近一次点开的卡片所在列表的可视区顶部，详情端起飞时按它裁切。 */
internal val LocalTappedListTop = staticCompositionLocalOf<MutableFloatState> { mutableFloatStateOf(0f) }

/** 飞行缓动：平时 Emphasized，手势返回中改为线性才跟手。 */
internal val LocalFlightEasing = staticCompositionLocalOf<() -> Easing> { { EmphasizedEasing } }

/** 本次切换是否无转场（同级分区切换）。 */
internal val LocalInstantTransition = compositionLocalOf { false }

private val LIST_CORNER = 12.dp
private val DETAIL_COVER_CORNER = 20.dp

/** 详情内容在矩形刚展开时淡入、快收回卡片时淡出；下面的卡片始终不透明。 */
private const val CONTAINER_FADE_IN_MS = 100
private const val CONTAINER_FADE_OUT_MS = 150

internal fun localCoverKey(workKey: String) = "cover_local_$workKey"
internal fun onlineCoverKey(id: Long) = "cover_asmr_$id"
internal fun siteCoverKey(site: String, postKey: String) = "cover_${site}_$postKey"

/** 四个角与顶部裁切：[listness] 1 = 列表卡片的样子，0 = 详情页的样子。 */
private class FlightClip(
    private val listness: () -> Float,
    private val listTop: State<() -> Float>,
    private val detailTop: Dp,
    private val detailBottom: Dp,
    private val cardTop: Dp,
    private val cardBottom: Dp,
) : SharedTransitionScope.OverlayClip {
    private val path = Path()

    override fun getClipPath(
        sharedContentState: SharedTransitionScope.SharedContentState,
        bounds: Rect,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Path {
        val fraction = listness()
        // 被列表头部遮住一部分的卡片：起落时裁在可视区内，飞向详情页途中逐渐放开
        val limit = listTop.value() * fraction
        val clipped = bounds.top < limit
        val top = with(density) { if (clipped) 0f else lerp(detailTop, cardTop, fraction).toPx() }
        val bottom = with(density) { lerp(detailBottom, cardBottom, fraction).toPx() }
        val rect = if (clipped) Rect(bounds.left, limit.coerceAtMost(bounds.bottom), bounds.right, bounds.bottom) else bounds
        path.reset()
        path.addRoundRect(
            RoundRect(
                rect,
                topLeft = CornerRadius(top), topRight = CornerRadius(top),
                bottomRight = CornerRadius(bottom), bottomLeft = CornerRadius(bottom),
            ),
        )
        return path
    }
}

@Composable
private fun flightProgress(): State<Float> {
    val scope = LocalNavAnimatedContentScope.current
    val instant = LocalInstantTransition.current
    val easing = LocalFlightEasing.current
    return scope.transition.animateFloat(
        transitionSpec = { if (instant) snap() else tween(TRANSITION_MS, easing = easing()) },
        label = "flight",
    ) { if (it == EnterExitState.Visible) 1f else 0f }
}

@Composable
private fun rememberListTop(detail: Boolean): State<() -> Float> {
    val ownTop = LocalListTop.current
    val tappedTop = LocalTappedListTop.current
    return rememberUpdatedState(if (detail) ({ tappedTop.floatValue }) else ownTop)
}

@Composable
private fun flightKey(key: String, detail: Boolean): String {
    val origin = if (detail) LocalCardOrigins.current[key].orEmpty() else LocalPageId.current
    return "$origin|$key"
}

/** 整张卡片与整个详情页之间的容器展开。[detail] 区分两端。 */
@Composable
internal fun Modifier.sharedContainer(key: String?, detail: Boolean): Modifier {
    val shared = LocalSharedScope.current
    if (shared == null || key == null || !LocalSharedCoverEnabled.current) return this
    val scope = LocalNavAnimatedContentScope.current
    val instant = LocalInstantTransition.current
    val easing = LocalFlightEasing.current
    val progress = flightProgress()
    val listTop = rememberListTop(detail)
    val fullKey = "container|" + flightKey(key, detail)
    val clip = remember(detail, progress) {
        FlightClip(
            listness = { if (detail) 1f - progress.value else progress.value },
            listTop = listTop,
            detailTop = 0.dp, detailBottom = 0.dp, cardTop = LIST_CORNER, cardBottom = LIST_CORNER,
        )
    }
    return with(shared) {
        val state = rememberSharedContentState(fullKey)
        val enter = if (detail && !instant) fadeIn(tween(CONTAINER_FADE_IN_MS, easing = LinearEasing)) else EnterTransition.None
        // 没有可收回的卡片时（从系列、播放页等进来）直接淡出
        val exit = if (!detail || instant) ExitTransition.None
        else fadeOut(
            tween(
                CONTAINER_FADE_OUT_MS,
                delayMillis = if (state.isMatchFound) TRANSITION_MS - CONTAINER_FADE_OUT_MS else 0,
                easing = LinearEasing,
            ),
        )
        this@sharedContainer.sharedBounds(
            sharedContentState = state,
            animatedVisibilityScope = scope,
            enter = enter,
            exit = exit,
            boundsTransform = { _, _ -> tween(TRANSITION_MS, easing = easing()) },
            // 内容按原尺寸排版、只被矩形裁切，不缩放也不重排
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.None, Alignment.TopCenter),
            zIndexInOverlay = if (detail) 1f else 0f,
            clipInOverlayDuringTransition = clip,
        )
    }
}

/**
 * 封面容器。列表端上圆角 12dp、下边直角（与卡片一致），详情端四角 20dp，飞行中连续过渡。
 * [key] 为空时只做静态圆角。
 */
@Composable
internal fun SharedCover(key: String?, detail: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    val shared = LocalSharedScope.current
    if (shared == null || key == null || !LocalSharedCoverEnabled.current) {
        // 列表端由 Card 自己裁圆角
        Box(if (detail) modifier.clip(RoundedCornerShape(DETAIL_COVER_CORNER)) else modifier, propagateMinConstraints = true) { content() }
        return
    }
    val scope = LocalNavAnimatedContentScope.current
    val easing = LocalFlightEasing.current
    val progress = flightProgress()
    val listTop = rememberListTop(detail)
    val fullKey = flightKey(key, detail)
    val listness = remember(detail, progress) { { if (detail) 1f - progress.value else progress.value } }
    val clip = remember(listness) {
        FlightClip(
            listness = listness,
            listTop = listTop,
            detailTop = DETAIL_COVER_CORNER, detailBottom = DETAIL_COVER_CORNER, cardTop = LIST_CORNER, cardBottom = 0.dp,
        )
    }
    val element = with(shared) {
        modifier.sharedElement(
            sharedContentState = rememberSharedContentState(fullKey),
            animatedVisibilityScope = scope,
            boundsTransform = { _, _ -> tween(TRANSITION_MS, easing = easing()) },
            zIndexInOverlay = 2f,
            clipInOverlayDuringTransition = clip,
        )
    }
    Box(
        element.graphicsLayer {
            val fraction = listness()
            val top = lerp(DETAIL_COVER_CORNER, LIST_CORNER, fraction)
            val bottom = lerp(DETAIL_COVER_CORNER, 0.dp, fraction)
            shape = RoundedCornerShape(topStart = top, topEnd = top, bottomEnd = bottom, bottomStart = bottom)
            this.clip = true
        },
        propagateMinConstraints = true,
    ) { content() }
}
