package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.navigation3.ui.LocalNavAnimatedContentScope

/*
 * 列表卡片封面与详情页顶部封面的共享元素转场。
 * 两端用同一个 key；飞行中的封面画在 SharedTransitionLayout 的覆盖层里，
 * 父容器的 clip 管不到它，所以圆角和列表可视区裁切在这里单独处理。
 * 迷你播放条在覆盖层之上，封面自然从它下面穿过。
 */

internal val LocalSharedScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

/** Pager 预组合的相邻页置为 false：同一作品出现在两页时，只有当前页参与匹配。 */
internal val LocalSharedCoverEnabled = compositionLocalOf { true }

/** 当前列表可视区的顶部（根坐标）。 */
internal val LocalListTop = compositionLocalOf<() -> Float> { { 0f } }

/** 最近一次点开的卡片所在列表的可视区顶部，详情端起飞时按它裁切。 */
internal val LocalTappedListTop = staticCompositionLocalOf<MutableFloatState> { mutableFloatStateOf(0f) }

private val LIST_CORNER = 12.dp
private val DETAIL_CORNER = 20.dp

internal fun localCoverKey(workKey: String) = "cover_local_$workKey"
internal fun onlineCoverKey(id: Long) = "cover_asmr_$id"
internal fun siteCoverKey(site: String, postKey: String) = "cover_${site}_$postKey"

/**
 * 封面容器。[detail] 区分两端：列表端上圆角 12dp、下边直角（与卡片一致），
 * 详情端四角 20dp，飞行中连续过渡。[key] 为空时只做静态圆角。
 */
@Composable
internal fun SharedCover(key: String?, detail: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    val shared = LocalSharedScope.current
    if (shared == null || key == null || !LocalSharedCoverEnabled.current) {
        // 列表端由 Card 自己裁圆角
        Box(if (detail) modifier.clip(RoundedCornerShape(DETAIL_CORNER)) else modifier, propagateMinConstraints = true) { content() }
        return
    }
    val scope = LocalNavAnimatedContentScope.current
    // 1 = 列表卡片的样子，0 = 详情页的样子
    val progress = scope.transition.animateFloat(
        transitionSpec = { tween(TRANSITION_MS, easing = EmphasizedEasing) },
        label = "coverShape",
    ) { if (it == EnterExitState.Visible) 1f else 0f }
    val ownTop = LocalListTop.current
    val tappedTop = LocalTappedListTop.current
    val listTop = rememberUpdatedState(if (detail) ({ tappedTop.floatValue }) else ownTop)
    val clip = remember(detail, progress) {
        object : SharedTransitionScope.OverlayClip {
            private val path = Path()

            override fun getClipPath(
                sharedContentState: SharedTransitionScope.SharedContentState,
                bounds: Rect,
                layoutDirection: LayoutDirection,
                density: Density,
            ): Path? {
                // 被列表头部遮住一部分的卡片：起落时裁在可视区内，飞向详情页途中逐渐放开
                val listness = if (detail) 1f - progress.value else progress.value
                val top = listTop.value() * listness
                if (bounds.top >= top) return null
                path.reset()
                path.addRect(Rect(bounds.left, top.coerceAtMost(bounds.bottom), bounds.right, bounds.bottom))
                return path
            }
        }
    }
    val element = with(shared) {
        modifier.sharedElement(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = scope,
            boundsTransform = { _, _ -> tween(TRANSITION_MS, easing = EmphasizedEasing) },
            clipInOverlayDuringTransition = clip,
        )
    }
    Box(
        element.graphicsLayer {
            val listness = if (detail) 1f - progress.value else progress.value
            val top = lerp(DETAIL_CORNER, LIST_CORNER, listness)
            val bottom = lerp(DETAIL_CORNER, 0.dp, listness)
            shape = RoundedCornerShape(topStart = top, topEnd = top, bottomEnd = bottom, bottomStart = bottom)
            this.clip = true
        },
        propagateMinConstraints = true,
    ) { content() }
}

/** 详情页封面以下的内容：进入时轻微上移（整页的淡入由转场给出）。 */
@Composable
internal fun Modifier.detailContentEnter(instant: Boolean): Modifier {
    if (instant || LocalSharedScope.current == null) return this
    return with(LocalNavAnimatedContentScope.current) {
        this@detailContentEnter.animateEnterExit(
            enter = slideInVertically(tween(DETAIL_FADE_IN_MS, delayMillis = DETAIL_FADE_OUT_MS, easing = LinearEasing)) { fullHeight -> minOf(fullHeight, 64) },
            exit = ExitTransition.None,
        )
    }
}
