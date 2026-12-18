@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nlhaiuy.asplayer.ui

import android.view.animation.DecelerateInterpolator
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalOverscrollFactory
import com.nlhaiuy.asplayer.diagnostics.DebugLog
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * 橡皮筋 overscroll（照 Sona 的数值与结构自写实现，GPL 只借参数不抄代码）：
 * 全应用滚动列表拉过端点时内容跟手指、阻力递增，替代系统拉伸。
 * 顶端下拉上限为列表长度的 30%（要拉过刷新阈值），松手 240ms 减速弹回（张力 1.6）。
 * 底端上滑是与 Sona 的一处偏离：没有新内容时只限制移动一小段（见 [BOTTOM_STRETCH_MAX_DP]），
 * 松手回弹，不整片滑过顶部。
 */
internal const val RUBBER_BAND_REACH = 0.3f
internal const val RUBBER_BAND_SETTLE_MS = 240

/** 底端上滑内容位移的上限（dp）：前一半 1:1 跟手，之后阻力递增、渐近这个上限。 */
internal const val BOTTOM_STRETCH_MAX_DP = 48
private const val MOVEMENT_THRESHOLD = 0.5f

private val RubberBandSettleEasing = Easing(DecelerateInterpolator(1.6f)::getInterpolation)

/** 手指拉过端点的行程 [pull] 换算成内容实际位移：双曲线阻力，渐近 [limit]，起点斜率 1。 */
internal fun rubberBandStretch(pull: Float, limit: Float): Float {
    if (limit <= 0f) return 0f
    val distance = abs(pull)
    return pull.sign * (limit * distance / (distance + limit))
}

/** [rubberBandStretch] 的逆函数：给定内容位移反推手指行程，弹回动画中途被抓住时从原地接续。 */
internal fun rubberBandPullFor(stretch: Float, limit: Float): Float {
    if (limit <= 0f) return 0f
    val distance = abs(stretch).coerceAtMost(limit * 0.99f)
    return stretch.sign * (limit * distance / (limit - distance))
}

/**
 * 纵向列表的位移换算：顶端下拉（[pull] 为正）同 [rubberBandStretch]；
 * 底端上滑（[pull] 为负）位移渐近 [capPx]，前一半行程 1:1 跟手，
 * 超过后双曲线阻力，手指滑再远内容也不超过 [capPx]，松手回弹。
 */
internal fun rubberBandStretchCapped(pull: Float, limit: Float, capPx: Float): Float {
    if (pull >= 0f || capPx <= 0f) return rubberBandStretch(pull, limit)
    val arm = capPx / 2f
    val distance = -pull
    if (distance <= arm) return pull
    val over = distance - arm
    return -(arm + arm * over / (over + arm))
}

/** [rubberBandStretchCapped] 的逆函数，底端回弹动画按它反推行程，不跳变。 */
internal fun rubberBandPullForCapped(stretch: Float, limit: Float, capPx: Float): Float {
    if (stretch >= 0f || capPx <= 0f) return rubberBandPullFor(stretch, limit)
    val arm = capPx / 2f
    val distance = -stretch
    if (distance <= arm) return stretch
    val over = (distance - arm).coerceAtMost(arm * 0.99f)
    return -(arm + arm * over / (arm - over))
}

/** 下拉刷新进度：0 静止，1 到达触发阈值，超过 1 继续拉。 */
internal fun pullRefreshFraction(stretch: Float, thresholdPx: Float): Float =
    if (thresholdPx <= 0f) 0f else stretch / thresholdPx

/** 松手是否触发刷新：拉过阈值且当前不在刷新中。 */
internal fun pullRefreshArmed(stretch: Float, thresholdPx: Float, isRefreshing: Boolean, isDragged: Boolean): Boolean =
    !isRefreshing && isDragged && pullRefreshFraction(stretch, thresholdPx) >= 1f

/** 列表端点被拉开后由谁决定停在哪：下拉刷新在刷新期间把列表撑开在指示器下方。 */
internal interface OverscrollHold {
    /** 手指在拉伸 [stretch] 处松开（甩动的回弹不算）。 */
    fun onRelease(stretch: Float)

    /** 现在松手后应停住的拉伸量：0 为弹回原位。 */
    val restingStretch: Float
}

/** 在组合根部提供橡皮筋 overscroll，全应用滚动列表统一替代系统拉伸；弹窗/表单继承同一工厂。 */
@Composable
internal fun ProvideRubberBandOverscroll(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalOverscrollFactory provides RubberBandOverscrollFactory, content = content)
}

private data object RubberBandOverscrollFactory : OverscrollFactory {
    override fun createOverscrollEffect(): OverscrollEffect = RubberBandOverscrollEffect()
}

/** 需要被外部跟随的列表（下拉刷新触发器）显式持有一份，传给列表的 overscrollEffect。 */
@Composable
internal fun rememberRubberBandOverscroll(): RubberBandOverscrollEffect =
    remember { RubberBandOverscrollEffect() }

@Stable
internal class RubberBandOverscrollEffect : OverscrollEffect {
    /** 手指拉过端点的行程（带符号，与滚动方向一致）；0 为静止。内容位移见 [stretch]。 */
    private var pull by mutableFloatStateOf(0f)
    private var isHorizontal = false
    private var widthPx = 0
    private var heightPx = 0

    /** 底端上滑位移上限（像素），测量时按密度换算 [BOTTOM_STRETCH_MAX_DP]。 */
    private var bottomCapPx = 0f
    private var releaseJob: Job? = null

    /** 被撑开停住时不算进行中：列表照常响应点按与横滑，不被橡皮筋抢走手势。 */
    private var isRestingOpen = false

    var startHold: OverscrollHold? = null
    var endHold: OverscrollHold? = null

    var isDragged by mutableStateOf(false)
        private set

    private val stretchLimit: Float
        get() = (if (isHorizontal) widthPx else heightPx) * RUBBER_BAND_REACH

    /** 内容当前被拉开的位移（像素）：正为拉过顶端，负为拉过底端（纵向底端封顶，见 [BOTTOM_STRETCH_MAX_DP]）。 */
    val stretch: Float
        get() = if (isHorizontal) rubberBandStretch(pull, stretchLimit)
        else rubberBandStretchCapped(pull, stretchLimit, bottomCapPx)

    override val isInProgress: Boolean
        get() = pull != 0f && !isRestingOpen

    /** 测试工具读数：手指行程、底端封顶、列表高（像素）。 */
    val debugPullPx: Float get() = pull
    val debugBottomCapPx: Float get() = bottomCapPx
    val debugHeightPx: Int get() = heightPx
    /** 本次拖动手指总行程与列表/折叠头吃掉的量（像素），测试日志用。 */
    private var debugDragPx = 0f
    private var debugConsumedPx = 0f

    override fun applyToScroll(
        delta: Offset,
        source: NestedScrollSource,
        performScroll: (Offset) -> Offset,
    ): Offset {
        val dragStart = source == NestedScrollSource.UserInput && !isDragged
        if (source == NestedScrollSource.UserInput) {
            releaseJob?.cancel()
            isDragged = true
        }
        isRestingOpen = false
        if (pull == 0f) {
            if (delta.x != 0f) isHorizontal = true else if (delta.y != 0f) isHorizontal = false
        }
        val scroll = delta.along()
        if (dragStart) { debugDragPx = 0f; debugConsumedPx = 0f }
        if (source == NestedScrollSource.UserInput && !isHorizontal) debugDragPx += scroll
        // 每次拖动只记一笔：这个列表有没有挂刷新壳（顶端/底端），用来区分“手势没到刷新壳”和“到了但没触发”
        if (dragStart && !isHorizontal) {
            DebugLog.log("pull") { "拖动开始 刷新壳=${startHold != null} 端点余量=${pull.toInt()} 下拉=${scroll > 0f}" }
        }

        // 已拉开时，朝静止方向的移动先还给橡皮筋，不越过静止点
        val released = when {
            pull == 0f || sign(scroll) == sign(pull) -> 0f
            abs(scroll) >= abs(pull) -> -pull
            else -> scroll
        }
        pull += released

        val consumed = performScroll(axisOffset(scroll - released))
        if (source == NestedScrollSource.UserInput && !isHorizontal) debugConsumedPx += consumed.along()
        // 列表吃不下的余量拉开橡皮筋；只认手指拖动，甩动的余量按速度回弹处理
        val leftover = scroll - released - consumed.along()
        if (source == NestedScrollSource.UserInput && abs(leftover) > MOVEMENT_THRESHOLD && stretchLimit > 0f) {
            if (pull == 0f && !isHorizontal) {
                DebugLog.log("pull") { "列表到端点，开始拉开 余量=${leftover.toInt()} 刷新壳=${if (leftover > 0f) startHold != null else endHold != null}" }
            }
            pull += leftover
        }
        return axisOffset(released) + consumed
    }

    override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) {
        isDragged = false
        if (!isHorizontal) {
            DebugLog.log("swipe") {
                "松手 速度=${velocity.y.toInt()}px/s 手指总行程=${debugDragPx.toInt()}px " +
                    "被吃掉=${debugConsumedPx.toInt()}px 行程=${pull.toInt()}px 橡皮筋=${stretch.toInt()}px"
            }
        }
        if (pull != 0f) {
            performFling(Velocity.Zero)
            val hold = if (pull > 0f) startHold else endHold
            hold?.onRelease(stretch)
            release { settle(to = hold?.restingStretch ?: 0f) }
            return
        }
        val remaining = velocity.along() - performFling(velocity).along()
        if (abs(remaining) > MOVEMENT_THRESHOLD && stretchLimit > 0f) release { bounce(remaining) }
    }

    private suspend fun release(animation: suspend () -> Unit) = coroutineScope {
        releaseJob?.cancel()
        releaseJob = launch { animation() }
    }

    /** 刷新结束等外部时机：从撑开处弹回（手指正拖着时不动，松手时自然 settle）。 */
    suspend fun settleToRest() {
        if (isDragged || pull == 0f) return
        val hold = if (pull > 0f) startHold else endHold
        release { settle(to = hold?.restingStretch ?: 0f) }
    }

    private suspend fun settle(to: Float) {
        isRestingOpen = false
        animate(
            initialValue = stretch,
            targetValue = to,
            animationSpec = tween(RUBBER_BAND_SETTLE_MS, easing = RubberBandSettleEasing),
        ) { value, _ ->
            pull = if (isHorizontal) rubberBandPullFor(value, stretchLimit)
            else rubberBandPullForCapped(value, stretchLimit, bottomCapPx)
        }
        isRestingOpen = to != 0f
    }

    /** 甩到端点的回弹：临界阻尼弹簧，速度即撞端时列表剩余速度。 */
    private suspend fun bounce(velocity: Float) {
        animate(
            initialValue = 0f,
            targetValue = 0f,
            initialVelocity = velocity,
            animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow),
        ) { value, _ -> pull = value }
    }

    private fun Offset.along(): Float = if (isHorizontal) x else y
    private fun Velocity.along(): Float = if (isHorizontal) x else y
    private fun axisOffset(value: Float): Offset = if (isHorizontal) Offset(value, 0f) else Offset(0f, value)

    override val node: DelegatableNode = object : Modifier.Node(), LayoutModifierNode {
        override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
            val placeable = measurable.measure(constraints)
            widthPx = placeable.width
            heightPx = placeable.height
            bottomCapPx = BOTTOM_STRETCH_MAX_DP.dp.toPx()
            return layout(placeable.width, placeable.height) {
                // 在 layer 块里读 stretch，拉伸变化只更新 layer，不重新测量/绘制内容
                placeable.placeWithLayer(0, 0) {
                    val stretch = stretch
                    translationX = if (isHorizontal) stretch else 0f
                    translationY = if (isHorizontal) 0f else stretch
                }
            }
        }

        override fun onDetach() {
            pull = 0f
            isRestingOpen = false
            isDragged = false
        }
    }
}
