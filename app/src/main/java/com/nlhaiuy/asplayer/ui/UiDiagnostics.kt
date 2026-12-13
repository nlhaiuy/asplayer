package com.nlhaiuy.asplayer.ui

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.metrics.performance.JankStats
import androidx.navigationevent.NavigationEventTransitionState
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.nlhaiuy.asplayer.diagnostics.AnomalyDetector
import com.nlhaiuy.asplayer.diagnostics.UiMarks
import com.nlhaiuy.asplayer.diagnostics.UiRecorder
import com.nlhaiuy.asplayer.diagnostics.UiWatch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val WATCH_INTERVAL_MS = 250L
private const val CATEGORY_TIMEOUT_MS = 8_000L
private val CATEGORIES = listOf("转场", "指示器", "跳转", "滑动", "其他")

/**
 * 调试开启时的全局部分：页面栈、返回手势、焦点、掉帧记录，异常自动检测，截屏即标记，
 * 以及可拖动的“标记”按钮。按钮上的时间和记录里的时间一致，录屏时用来对齐。
 * 弹窗与底部面板是独立窗口，会盖住按钮，这时用系统截屏触发。
 */
@Composable
internal fun BoxScope.UiDiagnostics(navigator: Navigator) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    // 最近一次手动标记，等用户点选问题类型
    var pending by remember { mutableStateOf<UiMarks.Saved?>(null) }
    val manualMark: (String) -> Unit = { reason ->
        scope.launch { pending = mark(context, reason, auto = false) }
    }

    TraceBackStack(navigator)
    TraceBackGesture(navigator)
    TraceFocus()
    TraceJank()
    DetectAnomalies { description -> scope.launch { mark(context, "自动：$description", auto = true) } }
    DetectScreenshot { manualMark("系统截屏") }

    LaunchedEffect(pending) {
        if (pending != null) {
            delay(CATEGORY_TIMEOUT_MS)
            pending = null
        }
    }
    MarkPanel(
        Modifier.align(Alignment.CenterEnd),
        categories = if (pending != null) CATEGORIES else emptyList(),
        onCategory = { category ->
            val saved = pending ?: return@MarkPanel
            pending = null
            scope.launch {
                withContext(Dispatchers.IO) { runCatching { UiMarks.categorize(context, saved, category) } }
                    .onFailure { toast(context, "写入问题类型失败：${it.message}") }
            }
        },
        onMark = { manualMark("标记按钮") },
    )
}

/** 存一份标记；事件快照在调用瞬间取，写文件期间的新事件不混进来。 */
private suspend fun mark(context: Context, reason: String, auto: Boolean): UiMarks.Saved? {
    UiRecorder.record("标记") { reason }
    val events = UiRecorder.snapshot()
    return withContext(Dispatchers.IO) { runCatching { UiMarks.save(context, reason, events, auto) } }
        .onSuccess {
            val where = if (it.download != null) "下载/asplayer/${it.name}" else "应用内（写下载目录失败）"
            toast(context, if (auto) "检测到界面异常，已记录到 $where" else "已存到 $where")
        }
        .onFailure { toast(context, "标记失败：${it.message}") }
        .getOrNull()
}

private fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

/** 前台时定期跑一遍各部件的检查项。 */
@Composable
private fun DetectAnomalies(onAnomaly: (String) -> Unit) {
    val owner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(onAnomaly)
    val detector = remember { AnomalyDetector() }
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            detector.reset()
            while (true) {
                delay(WATCH_INTERVAL_MS)
                val found = detector.evaluate(SystemClock.uptimeMillis(), UiWatch.problems())
                if (found.isNotEmpty()) {
                    found.forEach { problem -> UiRecorder.record("异常") { problem.description } }
                    latest(found.joinToString("；") { it.description })
                }
            }
        }
    }
}

/** Android 14 起系统提供截屏回调（只响应用户按键或手势截屏）。 */
@Composable
private fun DetectScreenshot(onScreenshot: () -> Unit) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
    val activity = LocalActivity.current ?: return
    val latest by rememberUpdatedState(onScreenshot)
    LifecycleStartEffect(activity) {
        val callback = Activity.ScreenCaptureCallback { latest() }
        activity.registerScreenCaptureCallback(activity.mainExecutor, callback)
        onStopOrDispose { activity.unregisterScreenCaptureCallback(callback) }
    }
}

@Composable
private fun TraceBackStack(navigator: Navigator) {
    LaunchedEffect(navigator) {
        snapshotFlow { navigator.topLevel to navigator.stack.map(::describeKey) }
            .distinctUntilChanged()
            .collect { (top, stack) -> UiRecorder.record("页面栈") { "顶层=$top $stack" } }
    }
}

/**
 * 系统返回手势的进度（预测性返回），按 5% 记一次；进行中暂停异常检测。
 *
 * TEMP-DIAG（定位预测性返回不跟手，定位后删除）：另记原始 progress/touchX/
 * touchY/边/方向的每一次下发、100ms 轮询采样与手势汇总，并记 SceneState
 * 代理（backStack 重载不暴露内部 SceneState，栈顶/次顶即其 current/previous
 * 场景的输入）。判读：
 * - touchX 在动而 progress 恒 0 / 下发次数=1：系统或 dispatcher 没把进度
 *   给到应用（handler 抢占或 OEM 手势问题），与转场无关；
 * - progress 在动而 TEMP-DIAG seek 宽度恒 100%：NavDisplay 没把进度
 *   seek 到转场（SceneState/spec 层）；
 * - progress 动、宽度也缩：其实跟手，问题在别处。
 */
@Composable
private fun TraceBackGesture(navigator: Navigator) {
    val dispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher ?: return
    DisposableEffect(dispatcher) { onDispose { UiWatch.backGesture = false } }
    LaunchedEffect(dispatcher) {
        // TEMP-DIAG 轮询采样：手势进行中每 100ms 记一次当前值，
        // 下发停了也能看出 progress 卡在哪。
        launch {
            while (true) {
                delay(100)
                val state = dispatcher.transitionState.value
                if (state is NavigationEventTransitionState.InProgress) {
                    val e = state.latestEvent
                    UiRecorder.record("TEMP-DIAG") {
                        "轮询 progress=${e.progress} touchX=${e.touchX.roundToInt()} 边=${e.swipeEdge} 方向=${state.direction}"
                    }
                }
            }
        }
        var last = ""
        var emissions = 0
        var maxProgress = 0f
        var startedAt = 0L
        dispatcher.transitionState.collect { state ->
            UiWatch.backGesture = state is NavigationEventTransitionState.InProgress
            when (state) {
                is NavigationEventTransitionState.InProgress -> {
                    val e = state.latestEvent
                    if (emissions == 0) {
                        startedAt = SystemClock.uptimeMillis()
                        val stack = navigator.stack
                        UiRecorder.record("TEMP-DIAG") {
                            "手势开始 SceneState代理 顶层=${navigator.topLevel} 栈深=${stack.size} " +
                                "current=${describeKey(stack.lastOrNull())} previous=${describeKey(stack.getOrNull(stack.lastIndex - 1))}"
                        }
                    }
                    emissions++
                    if (e.progress > maxProgress) maxProgress = e.progress
                    UiRecorder.record("TEMP-DIAG") {
                        "下发#$emissions progress=${e.progress} touchX=${e.touchX.roundToInt()} " +
                            "touchY=${e.touchY.roundToInt()} 边=${e.swipeEdge} 方向=${state.direction} frameTime=${e.frameTimeMillis}"
                    }
                    val line = "进度=${(e.progress * 20).roundToInt() * 5}% 边=${e.swipeEdge}"
                    if (line != last) UiRecorder.record("返回手势") { line }
                    last = line
                }
                else -> {
                    if (last.isNotEmpty()) {
                        UiRecorder.record("返回手势") { "结束（完成还是取消看页面栈有没有变化）" }
                        UiRecorder.record("TEMP-DIAG") {
                            "手势结束 汇总 时长=${SystemClock.uptimeMillis() - startedAt}ms 下发次数=$emissions " +
                                "最大progress=$maxProgress 栈=${navigator.stack.map(::describeKey)}"
                        }
                    }
                    last = ""
                    emissions = 0
                    maxProgress = 0f
                }
            }
        }
    }
}

/** 主窗口失去焦点：弹窗、底部面板、菜单或系统下拉栏盖在上面。 */
@Composable
private fun TraceFocus() {
    val window = LocalWindowInfo.current
    LaunchedEffect(window) {
        snapshotFlow { window.isWindowFocused }.distinctUntilChanged().drop(1)
            .collect { focused -> UiRecorder.record("焦点") { if (focused) "回到主界面" else "弹窗/面板/菜单盖住主界面" } }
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
private fun MarkPanel(modifier: Modifier, categories: List<String>, onCategory: (String) -> Unit, onMark: () -> Unit) {
    var drag by remember { mutableStateOf(Offset.Zero) }
    var time by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val format = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        while (true) {
            time = format.format(Date())
            delay(100)
        }
    }
    Column(
        modifier
            .offset { IntOffset(drag.x.roundToInt(), drag.y.roundToInt()) }
            .pointerInput(Unit) {
                detectDragGestures { change, amount ->
                    change.consume()
                    drag += amount
                }
            },
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        categories.forEach { category ->
            SuggestionChip(
                onClick = { onCategory(category) },
                label = { Text(category) },
                colors = SuggestionChipDefaults.suggestionChipColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
            )
        }
        Surface(
            onClick = onMark,
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.9f),
        ) {
            Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("标记", style = MaterialTheme.typography.labelLarge)
                Text(time, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace))
            }
        }
    }
}
