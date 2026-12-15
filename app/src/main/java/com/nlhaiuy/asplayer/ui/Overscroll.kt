@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nlhaiuy.asplayer.ui

import android.view.animation.DecelerateInterpolator
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalOverscrollFactory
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
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import com.nlhaiuy.asplayer.diagnostics.DebugLog
import java.util.Locale

/**
 * 橡皮筋 overscroll（照 Sona 的数值与结构自写实现，GPL 只借参数不抄代码）：
 * 全应用滚动列表拉过端点时内容跟手指、阻力递增，替代系统拉伸。
 * 拉伸上限为列表长度的 30%，松手 240ms 减速弹回（张力 1.6）。
 */
internal const val RUBBER_BAND_REACH = 0.3f
internal const val RUBBER_BAND_SETTLE_MS = 240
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

/** 下拉刷新进度：0 静止，1 到达触发阈值，超过 1 继续拉。 */
internal fun pullRefreshFraction(stretch: Float, thresholdPx: Float): Float =
    if (thresholdPx <= 0f) 0f else stretch / thresholdPx

/** 空状态兜底拖拽的量分配：下拉全喂橡皮筋，上推只收回到静止点，余量留给折叠头。 */
internal fun emptyPullConsumed(delta: Float, pull: Float, limit: Float): Float =
    if (limit <= 0f) 0f else (pull + delta).coerceAtLeast(0f) - pull

/** 空状态兜底手势方向判定：未过 slop 不定，纵向占优抢下拉，横向占优放行给 Pager 切页签。 */
internal enum class EmptyPullDecision { Undecided, Vertical, Horizontal }

internal fun emptyPullDecision(totalX: Float, totalY: Float, touchSlop: Float): EmptyPullDecision = when {
    abs(totalY) > touchSlop && abs(totalY) > abs(totalX) -> EmptyPullDecision.Vertical
    abs(totalX) > touchSlop && abs(totalX) >= abs(totalY) -> EmptyPullDecision.Horizontal
    else -> EmptyPullDecision.Undecided
}

/** 空状态下拉诊断采样：首个必记，其后累计量变化 ≥80px 才记，避免逐帧刷屏。 */
internal fun pullDiagSampled(total: Float, lastLogged: Float): Boolean =
    lastLogged.isNaN() || abs(total - lastLogged) >= 80f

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
    private var releaseJob: Job? = null

    /** 被撑开停住时不算进行中：列表照常响应点按与横滑，不被橡皮筋抢走手势。 */
    private var isRestingOpen = false

    var startHold: OverscrollHold? = null
    var endHold: OverscrollHold? = null

    var isDragged by mutableStateOf(false)
        private set

    // 空状态下拉诊断（tag pull）读数：区分兜底没拿到手势 / 拿到但 limit=0 喂不进
    internal val debugPull: Float get() = pull
    internal val debugStretchLimit: Float get() = stretchLimit
    internal val debugHeightPx: Int get() = heightPx
    private var lastLoggedPull = Float.NaN

    private val stretchLimit: Float
        get() = (if (isHorizontal) widthPx else heightPx) * RUBBER_BAND_REACH

    /** 内容当前被拉开的位移（像素）：正为拉过顶端，负为拉过底端。 */
    val stretch: Float
        get() = rubberBandStretch(pull, stretchLimit)

    override val isInProgress: Boolean
        get() = pull != 0f && !isRestingOpen

    override fun applyToScroll(
        delta: Offset,
        source: NestedScrollSource,
        performScroll: (Offset) -> Offset,
    ): Offset {
        if (source == NestedScrollSource.UserInput) {
            releaseJob?.cancel()
            isDragged = true
        }
        isRestingOpen = false
        if (pull == 0f) {
            if (delta.x != 0f) isHorizontal = true else if (delta.y != 0f) isHorizontal = false
        }
        val scroll = delta.along()

        // 已拉开时，朝静止方向的移动先还给橡皮筋，不越过静止点
        val released = when {
            pull == 0f || sign(scroll) == sign(pull) -> 0f
            abs(scroll) >= abs(pull) -> -pull
            else -> scroll
        }
        pull += released

        val consumed = performScroll(axisOffset(scroll - released))
        // 列表吃不下的余量拉开橡皮筋；只认手指拖动，甩动的余量按速度回弹处理
        val leftover = scroll - released - consumed.along()
        if (source == NestedScrollSource.UserInput && abs(leftover) > MOVEMENT_THRESHOLD && stretchLimit > 0f) {
            pull += leftover
            if (pullDiagSampled(pull, lastLoggedPull)) {
                lastLoggedPull = pull
                DebugLog.log("pull") {
                    String.format(
                        Locale.US,
                        "overscroll 喂入 leftover=%.0f pull=%.0f stretch=%.0f limit=%.0f height=%d",
                        leftover, pull, stretch, stretchLimit, heightPx,
                    )
                }
            }
        }
        return axisOffset(released) + consumed
    }

    override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) {
        isDragged = false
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

    /**
     * 空状态兜底拖拽：内容为空/太短时列表自身不产生 overscroll 下拉量
     * （canScroll 两向皆假，scrollable 不接管拖拽），且外层折叠头拖拽先 claim 手势、
     * 展开头部后余量被丢弃。壳层自己接纵向拖拽时用这个把下拉量喂给橡皮筋：
     * 正为下拉拉开，负为上推收回（不越过静止点），返回实际用掉的量。
     */
    fun dragPull(delta: Float): Float {
        if (stretchLimit <= 0f) return 0f
        isHorizontal = false
        isDragged = true
        isRestingOpen = false
        releaseJob?.cancel()
        val consumed = emptyPullConsumed(delta, pull, stretchLimit)
        pull += consumed
        return consumed
    }

    /** 兜底拖拽松手：同列表松手，通知 hold 判定触发并 settle。 */
    suspend fun releasePull() {
        applyToFling(Velocity.Zero) { Velocity.Zero }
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
        ) { value, _ -> pull = rubberBandPullFor(value, stretchLimit) }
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
