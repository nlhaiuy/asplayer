package com.nlhaiuy.asplayer.ui

import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.metrics.performance.JankStats
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigationevent.NavigationEventTransitionState
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.nlhaiuy.asplayer.diagnostics.UiMarks
import com.nlhaiuy.asplayer.diagnostics.UiRecorder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 界面事件记录是否开启（跟“调试日志”开关）。关闭时下面的记录点不挂任何副作用。 */
internal val LocalUiTracing = staticCompositionLocalOf { false }

/**
 * 调试开启时的全局部分：页面栈、返回手势、掉帧记录，以及可拖动的“标记”按钮。
 * 按钮上的时间和记录里的时间一致，录屏时用来对齐。弹窗与底部面板是独立窗口，会盖住按钮。
 */
@Composable
internal fun BoxScope.UiDiagnostics(navigator: Navigator) {
    TraceBackStack(navigator)
    TraceBackGesture()
    TraceJank()
    MarkButton(Modifier.align(Alignment.CenterEnd))
}

@Composable
private fun TraceBackStack(navigator: Navigator) {
    LaunchedEffect(navigator) {
        snapshotFlow { navigator.topLevel to navigator.stack.map(::describeKey) }
            .distinctUntilChanged()
            .collect { (top, stack) -> UiRecorder.record("页面栈") { "顶层=$top $stack" } }
    }
}

/** 系统返回手势的进度（预测性返回），按 5% 记一次。 */
@Composable
private fun TraceBackGesture() {
    val dispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher ?: return
    LaunchedEffect(dispatcher) {
        var last = ""
        dispatcher.transitionState.collect { state ->
            val line = when (state) {
                is NavigationEventTransitionState.InProgress ->
                    "进度=${(state.latestEvent.progress * 20).roundToInt() * 5}% 边=${state.latestEvent.swipeEdge}"
                else -> if (last.isEmpty()) "" else "结束（完成还是取消看页面栈有没有变化）"
            }
            if (line.isNotEmpty() && line != last) UiRecorder.record("返回手势") { line }
            last = if (state is NavigationEventTransitionState.InProgress) line else ""
        }
    }
}

/** Jetpack JankStats：记录超时帧，用来区分“卡了”和“逻辑错了”。 */
@Composable
private fun TraceJank() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val stats = JankStats.createAndTrack(window) { frame ->
            if (frame.isJank) UiRecorder.record("掉帧") { "UI 耗时 ${frame.frameDurationUiNanos / 1_000_000} ms" }
        }
        onDispose { stats.isTrackingEnabled = false }
    }
}

@Composable
private fun MarkButton(modifier: Modifier) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var drag by remember { mutableStateOf(Offset.Zero) }
    var time by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val format = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        while (true) {
            time = format.format(Date())
            delay(100)
        }
    }
    Surface(
        onClick = {
            // 点击瞬间取快照，写文件期间的新事件不混进来
            UiRecorder.record("标记") { "用户标记" }
            val events = UiRecorder.snapshot()
            scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { UiMarks.save(context, events) } }
                val text = result.fold(
                    { if (it.inDownloads) "已存到 下载/asplayer/${it.name}" else "已存在应用内，写下载目录失败" },
                    { "标记失败：${it.message}" },
                )
                Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
            }
        },
        modifier = modifier
            .offset { IntOffset(drag.x.roundToInt(), drag.y.roundToInt()) }
            .pointerInput(Unit) {
                detectDragGestures { change, amount ->
                    change.consume()
                    drag += amount
                }
            },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.9f),
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("标记", style = MaterialTheme.typography.labelLarge)
            Text(time, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace))
        }
    }
}

/** 记录每次触摸的起止位置、时长和是否被子组件消费；只旁听，不拦截。 */
internal fun Modifier.recordTouches(enabled: Boolean): Modifier = if (!enabled) this else pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var last = down
        var consumed = false
        var fingers = 1
        do {
            // Final 阶段能看到子组件有没有消费这次事件
            val event = awaitPointerEvent(PointerEventPass.Final)
            fingers = maxOf(fingers, event.changes.size)
            event.changes.firstOrNull { it.id == down.id }?.let {
                last = it
                consumed = consumed || it.isConsumed
            }
        } while (event.changes.any { it.pressed })
        UiRecorder.record("触摸") {
            "(${down.position.x.toInt()},${down.position.y.toInt()})→(${last.position.x.toInt()},${last.position.y.toInt()}) " +
                "${last.uptimeMillis - down.uptimeMillis}ms 手指=$fingers ${if (consumed) "已消费" else "无人消费"}"
        }
    }
}

/**
 * 记录一个导航页面的进出场状态，以及转场期间它在屏幕上的实际位置和缩放宽度（逐帧，只记变化）。
 * 必须在 NavDisplay 的目的地内调用。
 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun Modifier.traceTransition(page: String): Modifier {
    if (!LocalUiTracing.current) return this
    val transition = LocalNavAnimatedContentScope.current.transition
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    DisposableEffect(page) {
        UiRecorder.record("页面") { "$page 加入" }
        onDispose { UiRecorder.record("页面") { "$page 移除" } }
    }
    LaunchedEffect(page, transition) {
        var last = ""
        snapshotFlow { transition.currentState to transition.targetState }.collectLatest { (from, to) ->
            UiRecorder.record("转场") { "$page $from→$to" }
            do {
                withFrameNanos { }
                val current = coordinates[0]?.takeIf { it.isAttached } ?: break
                val rootWidth = current.findRootCoordinates().size.width.coerceAtLeast(1)
                val left = current.localToWindow(Offset.Zero).x
                val right = current.localToWindow(Offset(current.size.width.toFloat(), 0f)).x
                val line = "$page 左=${left.roundToInt()} 宽=${((right - left) * 100 / rootWidth).roundToInt()}%"
                if (line != last) {
                    last = line
                    UiRecorder.record("转场帧") { line }
                }
            } while (from != to || transition.isRunning)
        }
    }
    return onPlaced { coordinates[0] = it }
}

/** 记录 Pager 的页码、偏移和手指拖动。 */
@Composable
internal fun TracePager(name: String, state: PagerState) {
    if (!LocalUiTracing.current) return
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
