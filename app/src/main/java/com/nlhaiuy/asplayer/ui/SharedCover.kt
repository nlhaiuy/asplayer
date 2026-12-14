package com.nlhaiuy.asplayer.ui

import androidx.navigation3.runtime.NavKey
import androidx.compose.ui.layout.layout
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.navigation3.ui.LocalNavAnimatedContentScope

/*
 * 列表卡片到详情页的容器展开，结构与参数照 Google 官方示例 Jetsnack（android/compose-samples）：
 * 整张卡片与整个详情页是同一个 sharedBounds，封面和标题是里面的共享元素，内容交叉淡变，
 * 位置与大小用空间弹簧，圆角随进度过渡；列表顶栏画在覆盖层里向上滑出。
 * 迷你播放条在覆盖层之上，两页共用，保持不动。
 */

internal val LocalSharedScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

/** Pager 预组合的相邻页置为 false：同一作品出现在两页时，只有当前页参与匹配。 */
internal val LocalSharedCoverEnabled = compositionLocalOf { true }

/** 当前目的地的标识。卡片的 key 带上它，只有点开详情的那一页能和详情配对。 */
internal val LocalPageId = compositionLocalOf { "" }

/** 作品 → 点开它的卡片所在目的地。 */
internal val LocalCardOrigins = staticCompositionLocalOf<MutableMap<String, String>> { mutableMapOf() }

/** 本次切换是否无转场（同级分区切换）。 */
internal val LocalInstantTransition = compositionLocalOf { false }

/** 目的地是否还在某个返回栈里；false 表示它已被弹出、正在退场。 */
internal val LocalIsOnStack = staticCompositionLocalOf<(NavKey) -> Boolean> { { true } }

/** 本次切换是否进出详情页。列表端的淡变和顶栏滑动只在这种切换里生效。 */
internal val LocalDetailFlight = compositionLocalOf { false }

internal fun localCoverKey(workKey: String) = "cover_local_$workKey"
internal fun onlineCoverKey(id: Long) = "cover_asmr_$id"
internal fun siteCoverKey(site: String, postKey: String) = "cover_${site}_$postKey"

private val CARD_CORNER = 12.dp
private val DETAIL_COVER_CORNER = 20.dp

private enum class SharedPart { Bounds, Image, Title }

private data class SharedKey(val work: String, val origin: String, val part: SharedPart)

@Composable
private fun sharedKey(work: String, detail: Boolean, part: SharedPart): SharedKey {
    val origin = if (detail) LocalCardOrigins.current[work].orEmpty() else LocalPageId.current
    return SharedKey(work, origin, part)
}

@Composable
private fun boundsTransform(): BoundsTransform {
    val instant = LocalInstantTransition.current
    return BoundsTransform { _, _ -> if (instant) snap<Rect>() else boundsSpring(Rect.VisibilityThreshold) }
}

/** 随进出过渡的圆角：[resting] 是本页完全显示时的值。 */
@Composable
private fun flightCorner(entering: Dp, resting: Dp, leaving: Dp): Dp {
    val corner by LocalNavAnimatedContentScope.current.transition.animateDp(label = "corner") {
        when (it) {
            EnterExitState.PreEnter -> entering
            EnterExitState.Visible -> resting
            EnterExitState.PostExit -> leaving
        }
    }
    // 弹簧会过冲，圆角不能为负
    return corner.coerceAtLeast(0.dp)
}

/** 淡变是否参与：列表端只在进出详情时淡，其它页面切换由页面自身的转场负责。 */
@Composable
private fun fades(detail: Boolean): Boolean = !LocalInstantTransition.current && (detail || LocalDetailFlight.current)

/**
 * 整张卡片与整个详情页。[detail] 区分两端。
 * [dismissed] 为 true 表示详情页已被弹出：NavDisplay 返回时把它排在列表上层，会接住点击，
 * 因此把它的布局位置移出屏幕，让触摸落到下面的列表。画面不受影响：飞行中的内容画在覆盖层上。
 * 只在找到对应卡片且转场进行中时移开：此时内容在覆盖层绘制；否则移开会让画面直接消失。
 */
@Composable
internal fun Modifier.sharedContainer(work: String?, detail: Boolean, dismissed: () -> Boolean = { false }): Modifier {
    val shared = LocalSharedScope.current
    if (shared == null || work == null || !LocalSharedCoverEnabled.current) return this
    val scope = LocalNavAnimatedContentScope.current
    val corner = if (detail) flightCorner(CARD_CORNER, 0.dp, CARD_CORNER) else flightCorner(0.dp, CARD_CORNER, CARD_CORNER)
    val shape = RoundedCornerShape(corner)
    val fades = fades(detail)
    val key = sharedKey(work, detail, SharedPart.Bounds)
    val transform = boundsTransform()
    return with(shared) {
        val state = rememberSharedContentState(key)
        val base = if (!detail) this@sharedContainer else this@sharedContainer
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) {
                    // 在放置阶段读取，弹栈和匹配结果变化时只重新放置
                    val away = dismissed() && state.isMatchFound && shared.isTransitionActive
                    placeable.place(if (away) placeable.width else 0, 0)
                }
            }
            .clip(shape)
        base.sharedBounds(
            sharedContentState = state,
            animatedVisibilityScope = scope,
            enter = if (fades) fadeIn(fadeSpring()) else EnterTransition.None,
            exit = if (fades) fadeOut(fadeSpring()) else ExitTransition.None,
            boundsTransform = transform,
            clipInOverlayDuringTransition = OverlayClip(shape),
        )
    }
}

/** 标题：两端文字样式和行数不同，按边界缩放并交叉淡变。 */
@Composable
internal fun Modifier.sharedTitle(work: String?, detail: Boolean): Modifier {
    val shared = LocalSharedScope.current
    if (shared == null || work == null || !LocalSharedCoverEnabled.current) return this
    val scope = LocalNavAnimatedContentScope.current
    val fades = fades(detail)
    val key = sharedKey(work, detail, SharedPart.Title)
    val transform = boundsTransform()
    return with(shared) {
        this@sharedTitle.sharedBounds(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = scope,
            enter = if (fades) fadeIn(fadeSpring()) else EnterTransition.None,
            exit = if (fades) fadeOut(fadeSpring()) else ExitTransition.None,
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(),
            boundsTransform = transform,
        )
    }
}

/**
 * 封面容器。列表端上圆角 12dp、下边直角（与卡片一致），详情端四角 20dp，飞行中连续过渡。
 * [work] 为空时只做静态圆角。
 */
@Composable
internal fun SharedCover(work: String?, detail: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    val shared = LocalSharedScope.current
    if (shared == null || work == null || !LocalSharedCoverEnabled.current) {
        // 列表端由 Card 自己裁圆角
        Box(if (detail) modifier.clip(RoundedCornerShape(DETAIL_COVER_CORNER)) else modifier, propagateMinConstraints = true) { content() }
        return
    }
    val scope = LocalNavAnimatedContentScope.current
    val shape: Shape = if (detail) {
        RoundedCornerShape(
            topStart = flightCorner(CARD_CORNER, DETAIL_COVER_CORNER, CARD_CORNER),
            topEnd = flightCorner(CARD_CORNER, DETAIL_COVER_CORNER, CARD_CORNER),
            bottomEnd = flightCorner(0.dp, DETAIL_COVER_CORNER, 0.dp),
            bottomStart = flightCorner(0.dp, DETAIL_COVER_CORNER, 0.dp),
        )
    } else {
        val top = flightCorner(DETAIL_COVER_CORNER, CARD_CORNER, DETAIL_COVER_CORNER)
        val bottom = flightCorner(DETAIL_COVER_CORNER, 0.dp, DETAIL_COVER_CORNER)
        RoundedCornerShape(topStart = top, topEnd = top, bottomEnd = bottom, bottomStart = bottom)
    }
    val fades = fades(detail)
    val key = sharedKey(work, detail, SharedPart.Image)
    val transform = boundsTransform()
    val element = with(shared) {
        modifier.sharedBounds(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = scope,
            enter = if (fades) fadeIn(fadeSpring()) else EnterTransition.None,
            exit = if (fades) fadeOut(fadeSpring()) else ExitTransition.None,
            boundsTransform = transform,
            clipInOverlayDuringTransition = OverlayClip(shape),
        )
    }
    Box(element.clip(shape), propagateMinConstraints = true) { content() }
}

/** 列表顶栏：进出详情时画在展开的容器之上并向上滑出（Jetsnack 的 DestinationBar）。 */
@Composable
internal fun Modifier.slidesAwayForDetail(): Modifier {
    val shared = LocalSharedScope.current ?: return this
    val scope = LocalNavAnimatedContentScope.current
    val flight = LocalDetailFlight.current && !LocalInstantTransition.current
    val overlaid = with(shared) {
        this@slidesAwayForDetail.renderInSharedTransitionScopeOverlay(
            zIndexInOverlay = 1f,
            renderInOverlay = { flight && isTransitionActive },
        )
    }
    return with(scope) {
        overlaid.animateEnterExit(
            enter = if (flight) slideInVertically(boundsSpring(IntOffset.VisibilityThreshold)) { -it * 2 } else EnterTransition.None,
            exit = if (flight) slideOutVertically(boundsSpring(IntOffset.VisibilityThreshold)) { -it * 2 } else ExitTransition.None,
        )
    }
}
