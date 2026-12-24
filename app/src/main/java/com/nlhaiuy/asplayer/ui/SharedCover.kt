package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.navigation3.ui.LocalNavAnimatedContentScope

/*
 * 列表卡片到详情页的容器变换，设置照 AndroidX 官方示例 ContainerTransformDemo：
 * 整张卡片与整个详情页是同一个 sharedBounds，详情端按 Crop 缩放、圆角 20dp；
 * 封面是 sharedElement，标题是 sharedBounds；位置与大小固定 250ms emphasized decelerate；列表顶栏画在覆盖层里淡出。
 * 页面切换本身由 NavContent 的 AnimatedContent 完成。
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

/** 本次切换是否进出详情页。列表端的淡变和顶栏滑动只在这种切换里生效。 */
internal val LocalDetailFlight = compositionLocalOf { false }

internal fun localCoverKey(workKey: String) = "cover_local_$workKey"
internal fun onlineCoverKey(id: Long) = "cover_asmr_$id"
internal fun siteCoverKey(site: String, postKey: String) = "cover_${site}_$postKey"

private val DETAIL_CORNER = 20.dp
private val CARD_COVER_SHAPE = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
private val DETAIL_SHAPE = RoundedCornerShape(DETAIL_CORNER)

// 每卡三处共享修饰符的规格按布尔组合只有有限种，提为常量复用（审计 16）：
// 逐卡重组不再新建 BoundsTransform/淡变/裁剪/缩放规格。规格本身不可变，可跨组合共用。
private val SharedBoundsTween = tween<Rect>(SHARED_BOUNDS_MS, easing = EmphasizedEnd)
private val SharedBoundsSnap = snap<Rect>()
private val NormalBoundsTransform = BoundsTransform { _, _ -> SharedBoundsTween }
private val InstantBoundsTransform = BoundsTransform { _, _ -> SharedBoundsSnap }
private val DetailFadeIn = fadeIn(detailFadeSpec())
private val DetailFadeOut = fadeOut(detailFadeSpec())
private val DetailResizeMode =
    SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.Crop, Alignment.Center)

private enum class SharedPart { Bounds, Image, Title }

/**
 * 官方动态开关（SharedContentConfig.isEnabled）：修饰符常驻，只切是否参与匹配，
 * 不再整段增删修饰符——增删会让两页所有卡片在选中切换帧同时注销/注册，卡 33-50ms。
 */
// isEnabled 只有开/关两态，config 用两个单例：翻转时换实例与旧 remember(enabled)
// 重建语义一致，逐卡不再各记一份 config 对象（审计 16）。
private val EnabledSharedConfig = object : SharedTransitionScope.SharedContentConfig {
    override val SharedTransitionScope.SharedContentState.isEnabled: Boolean get() = true
}
private val DisabledSharedConfig = object : SharedTransitionScope.SharedContentConfig {
    override val SharedTransitionScope.SharedContentState.isEnabled: Boolean get() = false
}

@Composable
private fun sharedConfig(): SharedTransitionScope.SharedContentConfig =
    if (LocalSharedCoverEnabled.current) EnabledSharedConfig else DisabledSharedConfig

private data class SharedKey(val work: String, val origin: String, val part: SharedPart)

@Composable
private fun sharedKey(work: String, detail: Boolean, part: SharedPart): SharedKey {
    val origin = if (detail) LocalCardOrigins.current[work].orEmpty() else LocalPageId.current
    // key 身份稳定：逐卡重组不新建，rememberSharedContentState 也不必比对新实例
    return androidx.compose.runtime.remember(work, origin, part) { SharedKey(work, origin, part) }
}

/** 淡变是否参与：列表端只在进出详情时淡，其它页面切换由页面自身的转场负责。[instant] 由调用方读一次传入。 */
@Composable
private fun fades(detail: Boolean, instant: Boolean): Boolean =
    !instant && (detail || LocalDetailFlight.current)

/** 整张卡片与整个详情页。[detail] 区分两端。 */
@Composable
internal fun Modifier.sharedContainer(work: String?, detail: Boolean): Modifier {
    val shared = LocalSharedScope.current
    if (shared == null || work == null) return this
    val scope = LocalNavAnimatedContentScope.current
    val instant = LocalInstantTransition.current
    val fades = fades(detail, instant)
    val enter = if (fades) DetailFadeIn else EnterTransition.None
    val exit = if (fades) DetailFadeOut else ExitTransition.None
    val key = sharedKey(work, detail, SharedPart.Bounds)
    val transform = if (instant) InstantBoundsTransform else NormalBoundsTransform
    val base = this
    return with(shared) {
        val state = rememberSharedContentState(key, config = sharedConfig())
        if (detail) {
            base.sharedBounds(
                sharedContentState = state,
                animatedVisibilityScope = scope,
                enter = enter,
                exit = exit,
                boundsTransform = transform,
                resizeMode = DetailResizeMode,
                // OverlayClip 是 SharedTransitionScope 的成员工厂，只能在 scope 内建；
                // 详情端单处、形状已是常量
                clipInOverlayDuringTransition = OverlayClip(DETAIL_SHAPE),
            )
        } else {
            base.sharedBounds(
                sharedContentState = state,
                animatedVisibilityScope = scope,
                enter = enter,
                exit = exit,
                boundsTransform = transform,
            )
        }
    }
}

/** 标题：两端文字样式和行数不同，按边界缩放并交叉淡变。 */
@Composable
internal fun Modifier.sharedTitle(work: String?, detail: Boolean): Modifier {
    val shared = LocalSharedScope.current
    if (shared == null || work == null) return this
    val scope = LocalNavAnimatedContentScope.current
    val instant = LocalInstantTransition.current
    val fades = fades(detail, instant)
    val key = sharedKey(work, detail, SharedPart.Title)
    val base = this
    return with(shared) {
        base.sharedBounds(
            sharedContentState = rememberSharedContentState(key, config = sharedConfig()),
            animatedVisibilityScope = scope,
            enter = if (fades) DetailFadeIn else EnterTransition.None,
            exit = if (fades) DetailFadeOut else ExitTransition.None,
            boundsTransform = if (instant) InstantBoundsTransform else NormalBoundsTransform,
        )
    }
}

/** 封面。列表端上圆角 12dp（与卡片一致），详情端四角 20dp。[work] 为空时只做静态圆角。
 * [corner] 给四角等圆角的列表端封面用（系列卡片 20dp），不传走卡片的上圆角。 */
@Composable
internal fun SharedCover(
    work: String?,
    detail: Boolean,
    modifier: Modifier,
    corner: androidx.compose.ui.unit.Dp? = null,
    content: @Composable () -> Unit,
) {
    val shape = when {
        detail -> DETAIL_SHAPE
        corner == DETAIL_CORNER -> DETAIL_SHAPE
        corner != null -> RoundedCornerShape(corner)
        else -> CARD_COVER_SHAPE
    }
    val shared = LocalSharedScope.current
    if (shared == null || work == null) {
        // 列表端由 Card 自己裁圆角
        Box(if (detail) modifier.clip(shape) else modifier, propagateMinConstraints = true) { content() }
        return
    }
    val scope = LocalNavAnimatedContentScope.current
    val key = sharedKey(work, detail, SharedPart.Image)
    val transform = if (LocalInstantTransition.current) InstantBoundsTransform else NormalBoundsTransform
    val element = with(shared) {
        Modifier.sharedElement(
            sharedContentState = rememberSharedContentState(key, config = sharedConfig()),
            animatedVisibilityScope = scope,
            boundsTransform = transform,
            placeholderSize = SharedTransitionScope.PlaceholderSize.AnimatedSize,
        )
    }
    Box(element.then(modifier).clip(shape), propagateMinConstraints = true) { content() }
}

/** 列表顶栏：进出详情时画在展开的容器之上并淡出（示例里搜索栏的做法）。 */
@Composable
internal fun Modifier.fadesForDetail(): Modifier {
    val shared = LocalSharedScope.current ?: return this
    val scope = LocalNavAnimatedContentScope.current
    val flight = LocalDetailFlight.current && !LocalInstantTransition.current
    val overlaid = with(shared) {
        this@fadesForDetail.renderInSharedTransitionScopeOverlay(
            zIndexInOverlay = 2f,
            renderInOverlay = { flight && isTransitionActive },
        )
    }
    return with(scope) {
        overlaid.animateEnterExit(
            enter = if (flight) DetailFadeIn else EnterTransition.None,
            exit = if (flight) DetailFadeOut else ExitTransition.None,
        )
    }
}
