package com.nlhaiuy.asplayer.ui

import android.view.View
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import com.nlhaiuy.asplayer.diagnostics.UiProblem
import com.nlhaiuy.asplayer.diagnostics.UiRecorder
import com.nlhaiuy.asplayer.diagnostics.UiWatch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

// 各界面部件的记录点和检查项。调试关闭时不挂任何副作用。

/** 界面事件记录是否开启（跟“调试日志”开关）。 */
internal val LocalUiTracing = staticCompositionLocalOf { false }

/** 当前导航目的地的简称，用来区分各页面的列表和头部。 */
internal val LocalPageName = staticCompositionLocalOf { "" }

/** 挂载期间持续检查 [check]。 */
@Composable
private fun Watch(vararg keys: Any?, check: () -> UiProblem?) {
    DisposableEffect(*keys) {
        val unregister = UiWatch.register(check)
        onDispose { unregister() }
    }
}

/** 记录一个浮层或部件的出现和消失。 */
@Composable
internal fun TraceShown(name: String) {
    if (!LocalUiTracing.current) return
    DisposableEffect(name) {
        UiRecorder.record("显示") { "$name 出现" }
        onDispose { UiRecorder.record("显示") { "$name 消失" } }
    }
}

/**
 * 记录一个导航页面的进出场状态，以及转场期间它在屏幕上的实际位置和缩放宽度（逐帧，只记变化）；
 * 检查转场卡住、静止后页面没回到原位。必须在 NavDisplay 的目的地内调用。
 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun Modifier.traceTransition(page: String): Modifier {
    if (!LocalUiTracing.current) return this
    val transition = LocalNavAnimatedContentScope.current.transition
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }

    /** 页面在窗口里的左边缘（px）和缩放后的宽度占比（%）。 */
    fun bounds(): Pair<Float, Int>? {
        val current = coordinates[0]?.takeIf { it.isAttached } ?: return null
        val rootWidth = current.findRootCoordinates().size.width.coerceAtLeast(1)
        val left = current.localToWindow(Offset.Zero).x
        val right = current.localToWindow(Offset(current.size.width.toFloat(), 0f)).x
        return left to ((right - left) * 100 / rootWidth).roundToInt()
    }

    DisposableEffect(page) {
        UiRecorder.record("页面") { "$page 加入" }
        onDispose { UiRecorder.record("页面") { "$page 移除" } }
    }
    Watch(page, transition) {
        val from = transition.currentState
        val to = transition.targetState
        if (from != to || transition.isRunning) {
            UiProblem("转场:$page", "$page 转场超过 1.5 秒没结束（$from→$to）", holdMs = 1_500)
        } else if (to == EnterExitState.Visible) {
            bounds()?.takeIf { (left, width) -> abs(left) > 2f || abs(width - 100) > 1 }
                ?.let { (left, width) -> UiProblem("页面位置:$page", "$page 静止后没复位：左=${left.roundToInt()} 宽=$width%") }
        } else {
            null
        }
    }
    LaunchedEffect(page, transition) {
        launch {
            snapshotFlow { transition.currentState to transition.targetState }.collect { (from, to) ->
                UiRecorder.record("转场") { "$page $from→$to" }
            }
        }
        // TEMP-DIAG（定位预测性返回不跟手，定位后删除）：转场运行或返回手势
        // 进行中逐帧记 seek 实际效果（左边缘/缩放宽度%）。判读：progress 在动
        // 而这里宽度恒 100%，就是 NavDisplay 没把进度 seek 到页面上。
        var last = ""
        while (true) {
            val active = transition.isRunning ||
                transition.currentState != transition.targetState || UiWatch.backGesture
            if (!active) {
                last = ""
                delay(100)
                continue
            }
            withFrameNanos { }
            val (left, width) = bounds() ?: continue
            val line = "$page 左=${left.roundToInt()} 宽=$width%"
            if (line != last) {
                last = line
                UiRecorder.record("转场帧") { line }
                UiRecorder.record("TEMP-DIAG") {
                    "seek $line 状态=${transition.currentState}→${transition.targetState} 运行中=${transition.isRunning} 手势中=${UiWatch.backGesture}"
                }
            }
        }
    }
    return onPlaced { coordinates[0] = it }
}

/** 记录 Pager 的页码、偏移和手指拖动；检查停在两页中间。 */
@Composable
internal fun TracePager(name: String, state: PagerState) {
    if (!LocalUiTracing.current) return
    Watch(name, state) {
        val offset = state.currentPageOffsetFraction
        if (!state.isScrollInProgress && abs(offset) > 0.01f) {
            UiProblem("Pager:$name", "$name 停在两页中间：当前=${state.currentPage} 偏移=$offset")
        } else {
            null
        }
    }
    LaunchedEffect(name, state) {
        launch {
            snapshotFlow {
                "当前=${state.currentPage} 目标=${state.targetPage} 停稳=${state.settledPage} " +
                    "偏移=${(state.currentPageOffsetFraction * 10).roundToInt() / 10f} 滚动中=${state.isScrollInProgress}"
            }.distinctUntilChanged().collect { UiRecorder.record("Pager") { "$name $it" } }
        }
        state.interactionSource.interactions.collect { interaction ->
            val action = when (interaction) {
                is DragInteraction.Start -> "手指开始拖动"
                is DragInteraction.Stop -> "松手"
                is DragInteraction.Cancel -> "拖动被打断"
                else -> return@collect
            }
            UiRecorder.record("Pager") { "$name $action" }
        }
    }
}

/** 页签行的实测节点，由 [SonaTabs] 填写。 */
internal class TabProbe(count: Int) {
    var row: LayoutCoordinates? = null
    var capsule: LayoutCoordinates? = null
    val texts = arrayOfNulls<LayoutCoordinates>(count)
}

/** 记录指示器胶囊的位置；检查静止时胶囊是否对准选中页签（按两者在屏幕上的实际位置比）。 */
@Composable
internal fun TraceTabs(name: String, state: PagerState, probe: TabProbe) {
    if (!LocalUiTracing.current) return
    val label = "页签[$name]"

    /** 胶囊相对页签行的左边缘和宽度（px）。 */
    fun capsule(): Pair<Int, Int>? {
        val row = probe.row?.takeIf { it.isAttached } ?: return null
        val capsule = probe.capsule?.takeIf { it.isAttached } ?: return null
        return (capsule.positionInRoot().x - row.positionInRoot().x).roundToInt() to capsule.size.width
    }

    val tolerance = with(androidx.compose.ui.platform.LocalDensity.current) { 4.dp.toPx() }
    Watch(state, probe) {
        val row = probe.row?.takeIf { it.isAttached } ?: return@Watch null
        val text = probe.texts.getOrNull(state.currentPage)?.takeIf { it.isAttached } ?: return@Watch null
        if (state.isScrollInProgress) return@Watch null
        val (x, width) = capsule() ?: return@Watch UiProblem("指示器:$name", "$label 选中胶囊没有显示")
        val center = text.positionInRoot().x - row.positionInRoot().x + text.size.width / 2f
        val expected = tabIndicatorCapsuleX(center.roundToInt(), width, row.size.width)
        if (abs(x - expected) > tolerance) {
            UiProblem("指示器:$name", "$label 胶囊没对准：实际 x=$x，应为 $expected，当前页=${state.currentPage}")
        } else {
            null
        }
    }
    LaunchedEffect(state, probe) {
        var last = ""
        snapshotFlow { state.currentPage + state.currentPageOffsetFraction }.collect { page ->
            withFrameNanos { }
            val (x, width) = capsule() ?: return@collect
            val line = "$label x=$x 宽=$width 页位置=${(page * 100).roundToInt() / 100f}"
            if (line != last) {
                last = line
                UiRecorder.record("指示器") { line }
            }
        }
    }
}

/** 记录折叠头部的展开程度（10% 一档）；检查松手后停在一半。 */
@Composable
internal fun TraceHeader(state: CollapsingHeaderState) {
    if (!LocalUiTracing.current) return
    val page = LocalPageName.current
    Watch(state) {
        val fraction = state.fraction
        if (!UiWatch.touching && fraction > 0.02f && fraction < 0.98f) {
            UiProblem("头部:$page", "$page 头部停在一半：收起 ${(fraction * 100).roundToInt()}%", holdMs = 1_500)
        } else {
            null
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { (state.fraction * 10).roundToInt() * 10 }.distinctUntilChanged()
            .collect { UiRecorder.record("头部") { "$page 收起 $it%" } }
    }
}

@Composable
internal fun TraceList(kind: String, state: LazyListState) =
    TraceScroll(kind, state) { ScrollSample(state.firstVisibleItemIndex, state.layoutInfo.totalItemsCount, state.isScrollInProgress) }

@Composable
internal fun TraceList(kind: String, state: LazyGridState) =
    TraceScroll(kind, state) { ScrollSample(state.firstVisibleItemIndex, state.layoutInfo.totalItemsCount, state.isScrollInProgress) }

private data class ScrollSample(val first: Int, val total: Int, val scrolling: Boolean)

/** 记录滚动起止、条目数变化，以及没有滚动却换了首项（位置跳变）。 */
@Composable
private fun TraceScroll(kind: String, state: Any, sample: () -> ScrollSample) {
    if (!LocalUiTracing.current) return
    val name = "${LocalPageName.current} $kind"
    LaunchedEffect(state) {
        var previous: ScrollSample? = null
        snapshotFlow(sample).distinctUntilChanged().collect { now ->
            val before = previous
            previous = now
            val event = when {
                before == null -> "进入"
                before.scrolling != now.scrolling -> if (now.scrolling) "开始滚动" else "停止滚动"
                before.total != now.total -> "条目数 ${before.total}→${now.total}"
                !now.scrolling && before.first != now.first -> "位置跳变 ${before.first}→${now.first}"
                else -> return@collect
            }
            UiRecorder.record("列表") { "$name $event 首项=${now.first}/${now.total}" }
        }
    }
}

/** 记录每次触摸的起止位置、时长、点到的控件和是否被子组件消费；只旁听，不拦截。 */
internal fun Modifier.recordTouches(enabled: Boolean, view: View): Modifier = if (!enabled) this else pointerInput(view) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var last = down
        var consumed = false
        var fingers = 1
        UiWatch.touching = true
        try {
            do {
                // Final 阶段能看到子组件有没有消费这次事件
                val event = awaitPointerEvent(PointerEventPass.Final)
                fingers = maxOf(fingers, event.changes.size)
                event.changes.firstOrNull { it.id == down.id }?.let {
                    last = it
                    consumed = consumed || it.isConsumed
                }
            } while (event.changes.any { it.pressed })
        } finally {
            UiWatch.touching = false
        }
        val tap = (last.position - down.position).getDistance() < viewConfiguration.touchSlop
        UiRecorder.record("触摸") {
            "(${down.position.x.toInt()},${down.position.y.toInt()})→(${last.position.x.toInt()},${last.position.y.toInt()}) " +
                "${last.uptimeMillis - down.uptimeMillis}ms 手指=$fingers ${if (consumed) "已消费" else "无人消费"}" +
                if (tap) " 点到=${controlAt(view, down.position) ?: "无控件"}" else ""
        }
    }
}

/** 点击位置上最小的可点击控件的说明。输入框和密码框的内容不记。 */
private fun controlAt(view: View, position: Offset): String? = runCatching {
    val owner = (view as? RootForTest)?.semanticsOwner ?: return@runCatching null
    val node = owner.getAllSemanticsNodes(mergingEnabled = true)
        .filter { SemanticsActions.OnClick in it.config && it.boundsInRoot.contains(position) }
        .minByOrNull { it.boundsInRoot.width * it.boundsInRoot.height }
        ?: return@runCatching null
    val config = node.config
    if (SemanticsProperties.EditableText in config || SemanticsProperties.Password in config) return@runCatching "输入框"
    val label = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
        ?: config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
    "“${label.orEmpty().take(20)}”"
}.getOrNull()
