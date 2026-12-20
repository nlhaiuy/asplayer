package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
 * 封面是 sharedElement，标题是 sharedBounds；位置与大小用固定时长 150ms 缓动（照谷歌相册观感量测）；列表顶栏画在覆盖层里淡出。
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

/** 系列卡封面地址 → 目标详情占位：落地不换图。key 为目标 coverKey。 */
internal val SeriesCoverPlaceholders = mutableMapOf<String, String>()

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
private fun SharedTransitionScope.sharedConfig(extraEnabled: Boolean = true): SharedTransitionScope.SharedContentConfig {
    val enabled = LocalSharedCoverEnabled.current && extraEnabled
    return remember(enabled) {
        object : SharedTransitionScope.SharedContentConfig {
            override val SharedTransitionScope.SharedContentState.isEnabled: Boolean get() = enabled
        }
    }
}

/**
 * 详情端封面/标题的离屏门控：上滑到可见不足一半时 isEnabled=false，返回只剩容器变换，
 * 不再从屏幕上方飞出幽灵封面、也不露出被顶栏裁掉的大半。修饰符常驻不摘，
 * onVisibilityChanged 只作开关信号。曾经可见过才开始门控：进入方向目标端尚未布局/可见
 * 回调未到时保持启用，不误杀进入飞行；动画途中禁用由 shouldKeepEnabledForOngoingAnimation
 * 默认值保住当前飞行。阈值 50%：略微上滑仍飞行，过半离屏才降级。
 */
@Composable
private fun Modifier.detailFlightGate(detail: Boolean): Pair<Modifier, Boolean> {
    if (!detail) return this to true
    var seenVisible by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(true) }
    val gated = this.onVisibilityChanged(minFractionVisible = 0.5f) {
        visible = it
        if (it) seenVisible = true
    }
    return gated to (!seenVisible || visible)
}

private data class SharedKey(val work: String, val origin: String, val part: SharedPart)

@Composable
private fun sharedKey(work: String, detail: Boolean, part: SharedPart): SharedKey {
    val origin = if (detail) LocalCardOrigins.current[work].orEmpty() else LocalPageId.current
    return SharedKey(work, origin, part)
}

/** Material emphasized decelerate 缓动；固定时长 150ms，远近同速。同级分区切换时直接到位。 */
private val SharedEasing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private const val SHARED_DURATION_MS = 150

@Composable
private fun boundsTransform(): BoundsTransform {
    val instant = LocalInstantTransition.current
    return BoundsTransform { _, _ ->
        if (instant) snap<Rect>()
        else tween(durationMillis = SHARED_DURATION_MS, easing = SharedEasing)
    }
}

/** 淡变与飞行同步：同为 150ms 同曲线，避免淡变拖尾。 */
private fun <T> sharedFade() = tween<T>(durationMillis = SHARED_DURATION_MS, easing = SharedEasing)

/** 淡变是否参与：列表端只在进出详情时淡，其它页面切换由页面自身的转场负责。 */
@Composable
private fun fades(detail: Boolean): Boolean = !LocalInstantTransition.current && (detail || LocalDetailFlight.current)

/** 整张卡片与整个详情页。[detail] 区分两端。 */
@Composable
internal fun Modifier.sharedContainer(work: String?, detail: Boolean, corner: androidx.compose.ui.unit.Dp = 12.dp): Modifier {
    val shared = LocalSharedScope.current
    if (shared == null || work == null) return this
    val scope = LocalNavAnimatedContentScope.current
    // 容器只变换不淡变：整页淡变由 detailTransform 同步承担，避免双重淡白。
    val enter = EnterTransition.None
    val exit = ExitTransition.None
    val key = sharedKey(work, detail, SharedPart.Bounds)
    val transform = boundsTransform()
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
                // 与详情端对称：覆盖层裁剪跟随目的地形状（网格卡 12dp、系列卡 20dp），
                // 返回时容器缩回卡片圆角，不再方角落地再跳圆角。
                clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape(corner)),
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
    val key = sharedKey(work, detail, SharedPart.Title)
    val transform = boundsTransform()
    val (base, flightEnabled) = this.detailFlightGate(detail)
    return with(shared) {
        // sharedElement 只渲染目标端标题，避免双标题重叠（官方行为）。
        base.sharedElement(
            sharedContentState = rememberSharedContentState(key, config = sharedConfig(flightEnabled)),
            animatedVisibilityScope = scope,
            boundsTransform = transform,
            placeholderSize = SharedTransitionScope.PlaceholderSize.AnimatedSize,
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
    val (gate, flightEnabled) = Modifier.detailFlightGate(detail)
    val element = with(shared) {
        gate.sharedElement(
            sharedContentState = rememberSharedContentState(key, config = sharedConfig(flightEnabled)),
            animatedVisibilityScope = scope,
            boundsTransform = transform,
            placeholderSize = SharedTransitionScope.PlaceholderSize.AnimatedSize,
        )
    }
    // modifier 在共享修饰符之前：详情封面的 top padding 不算进共享 bounds，与标题接法一致。
    Box(modifier.then(element).clip(shape), propagateMinConstraints = true) { content() }
}

/** 系列卡 overlay（RJ/渐变/标题/声优/日期）：进出详情时快速淡出/淡入，不参与缩放。
 * 系列跳转只封面单层飞，overlay 若留在容器变换里会被整页缩放放大。 */
@Composable
internal fun Modifier.seriesOverlayFade(): Modifier {
    val scope = LocalNavAnimatedContentScope.current
    val flight = LocalDetailFlight.current && !LocalInstantTransition.current
    return with(scope) {
        this@seriesOverlayFade.animateEnterExit(
            enter = if (flight) fadeIn(sharedFade()) else EnterTransition.None,
            exit = if (flight) fadeOut(sharedFade()) else ExitTransition.None,
        )
    }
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
            enter = if (flight) fadeIn(sharedFade()) else EnterTransition.None,
            exit = if (flight) fadeOut(sharedFade()) else ExitTransition.None,
        )
    }
}
