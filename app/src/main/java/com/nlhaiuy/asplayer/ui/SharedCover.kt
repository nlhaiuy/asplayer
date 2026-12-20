package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.unit.dp
import androidx.navigation3.ui.LocalNavAnimatedContentScope

/*
 * 列表卡片到详情页的容器变换，设置照 AndroidX 官方示例 ContainerTransformDemo：
 * 整张卡片与整个详情页是同一个 sharedBounds，详情端按 Crop 缩放、圆角 20dp；
 * 封面是 sharedElement，标题是 sharedBounds；位置与大小用默认弹簧；列表顶栏画在覆盖层里淡出。
 * 页面切换本身由 NavContent 的 AnimatedContent 完成。
 */

internal val LocalSharedScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

/** Pager 预组合的相邻页置为 false：同一作品出现在两页时，只有当前页参与匹配。 */
internal val LocalSharedCoverEnabled = compositionLocalOf { true }

/** 返回残影消融策略：0 当前延迟挂载+全页启用；1 点过的卡常驻；2 当前页常驻非当前页 isEnabled 关；3 无延迟挂载。 */
internal val LocalSharedStrategy = compositionLocalOf { 0 }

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

private enum class SharedPart { Bounds, Image, Title }

/**
 * 官方动态开关（SharedContentConfig.isEnabled）：修饰符常驻，只切是否参与匹配，
 * 不再整段增删修饰符——增删会让两页所有卡片在选中切换帧同时注销/注册，卡 33-50ms。
 */
@Composable
private fun SharedTransitionScope.sharedConfig(): SharedTransitionScope.SharedContentConfig {
    val enabled = LocalSharedCoverEnabled.current
    return androidx.compose.runtime.remember(enabled) {
        object : SharedTransitionScope.SharedContentConfig {
            override val SharedTransitionScope.SharedContentState.isEnabled: Boolean get() = enabled
        }
    }
}

private data class SharedKey(val work: String, val origin: String, val part: SharedPart)

@Composable
private fun sharedKey(work: String, detail: Boolean, part: SharedPart): SharedKey {
    val origin = if (detail) LocalCardOrigins.current[work].orEmpty() else LocalPageId.current
    return SharedKey(work, origin, part)
}

/** 示例用的就是默认弹簧；同级分区切换时直接到位。 */
@Composable
private fun boundsTransform(): BoundsTransform {
    val instant = LocalInstantTransition.current
    return BoundsTransform { _, _ ->
        if (instant) snap<Rect>()
        else spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = Rect.VisibilityThreshold)
    }
}

/** 淡变是否参与：列表端只在进出详情时淡，其它页面切换由页面自身的转场负责。 */
@Composable
private fun fades(detail: Boolean): Boolean = !LocalInstantTransition.current && (detail || LocalDetailFlight.current)

/**
 * 官方延迟挂载：只给进入视口的项挂共享修饰符（onVisibilityChanged），
 * 预组合的屏外页/屏外卡片不付实例化与状态观察开销。详情端恒可见，直接挂。
 */
@Composable
private fun Modifier.deferSharedUntilVisible(detail: Boolean, work: String? = null): Pair<Modifier, Boolean> {
    if (detail) return this to true
    when (LocalSharedStrategy.current) {
        // 1：点过的卡（origin 指向本页）常驻注册，返回落点提前就绪；其余仍延迟
        1 -> if (work != null && LocalCardOrigins.current[work] == LocalPageId.current) return this to true
        // 2：全卡常驻，参与与否由 isEnabled 按页切；3：无延迟挂载，全页启用
        2, 3 -> return this to true
    }
    var visible by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val m = this.then(
        Modifier.onVisibilityChanged(minFractionVisible = 0.001f) { visible = it },
    )
    return m to visible
}

/** 整张卡片与整个详情页。[detail] 区分两端。 */
@Composable
internal fun Modifier.sharedContainer(work: String?, detail: Boolean): Modifier {
    val shared = LocalSharedScope.current
    if (shared == null || work == null) return this
    val scope = LocalNavAnimatedContentScope.current
    val fades = fades(detail)
    val enter = if (fades) fadeIn(fadeSpring()) else EnterTransition.None
    val exit = if (fades) fadeOut(fadeSpring()) else ExitTransition.None
    val key = sharedKey(work, detail, SharedPart.Bounds)
    val transform = boundsTransform()
    val (base, visible) = deferSharedUntilVisible(detail, work)
    if (!visible) return base
    return with(shared) {
        val state = rememberSharedContentState(key, config = sharedConfig())
        if (detail) {
            base.sharedBounds(
                sharedContentState = state,
                animatedVisibilityScope = scope,
                enter = enter,
                exit = exit,
                boundsTransform = transform,
                resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.Crop, Alignment.Center),
                clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape(DETAIL_CORNER)),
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
    val fades = fades(detail)
    val key = sharedKey(work, detail, SharedPart.Title)
    val transform = boundsTransform()
    val (base, visible) = deferSharedUntilVisible(detail, work)
    if (!visible) return base
    return with(shared) {
        base.sharedBounds(
            sharedContentState = rememberSharedContentState(key, config = sharedConfig()),
            animatedVisibilityScope = scope,
            enter = if (fades) fadeIn(fadeSpring()) else EnterTransition.None,
            exit = if (fades) fadeOut(fadeSpring()) else ExitTransition.None,
            boundsTransform = transform,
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
        detail -> RoundedCornerShape(DETAIL_CORNER)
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
    val transform = boundsTransform()
    val (base, visible) = Modifier.deferSharedUntilVisible(detail, work)
    if (!visible) {
        Box(base.then(modifier), propagateMinConstraints = true) { content() }
        return
    }
    val element = with(shared) {
        base.sharedElement(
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
            enter = if (flight) fadeIn(fadeSpring()) else EnterTransition.None,
            exit = if (flight) fadeOut(fadeSpring()) else ExitTransition.None,
        )
    }
}
