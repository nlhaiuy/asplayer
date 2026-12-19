package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.nlhaiuy.asplayer.diagnostics.DebugLog
import kotlin.math.roundToInt

/** 页签诊断开关，设置「诊断」里控制，默认关。 */
internal val LocalTabHudEnabled = androidx.compose.runtime.compositionLocalOf { false }

/** 诊断消融模式（点 HUD 切换）：0 正常 1 无封面图 2 无卡片动画项 3 空页。哪档不卡，卡因就在被关掉的那部分。 */
internal object TabDiagMode {
    var mode by androidx.compose.runtime.mutableIntStateOf(0)
    val names = listOf("正常", "无封面图", "无卡片动画项", "空页", "无共享元素")
}

/**
 * 页签滑动/点击诊断工具：记录一次页签动画（点击 animateScrollToPage 或手势滑动+落定）
 * 全程的帧间隔、页位置轨迹、选中切换时刻、胶囊位置、页签行重组次数与边界更新次数，
 * 落定后汇总写调试日志（标签 tabs）并在页签行下方显示读数，点按清零。
 * 判读：帧间隔大且集中在动画前段=相邻页组合/数据加载卡主线程；
 * 全程均匀偏大=每帧重组太重；帧正常但轨迹跳变=状态接法问题（选中/胶囊与页位置不同步）。
 */
@Composable
internal fun TabDiagHud(
    labels: List<String>,
    pagerState: androidx.compose.foundation.pager.PagerState,
    capsuleCenterPx: Float?,
    capsuleWidthPx: Float?,
    recompositions: Int,
    boundsUpdates: Int,
    clickCount: Int,
) {
    var report by remember { mutableStateOf("页签诊断：滑或点一次页签") }
    // LaunchedEffect 只启动一次，参数必须经 rememberUpdatedState 读最新值，否则色块/计数永远是初始值
    val capsuleCenter by androidx.compose.runtime.rememberUpdatedState(capsuleCenterPx)
    val capsuleWidth by androidx.compose.runtime.rememberUpdatedState(capsuleWidthPx)
    val recompNow by androidx.compose.runtime.rememberUpdatedState(recompositions)
    val boundsNow by androidx.compose.runtime.rememberUpdatedState(boundsUpdates)
    val clicksNow by androidx.compose.runtime.rememberUpdatedState(clickCount)
    // 卡帧栈采样：后台线程盯主线程帧间隔，超 20ms 就抓主线程栈（只留应用帧），
    // 汇总时附上，定位卡帧到底卡在哪个函数，不靠猜。
    val frameStamp = remember { java.util.concurrent.atomic.AtomicLong(System.nanoTime()) }
    val stallStacks = remember { java.util.Collections.synchronizedList(mutableListOf<String>()) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        val main = android.os.Looper.getMainLooper().thread
        val sampler = Thread {
            var lastCapture = 0L
            while (!Thread.currentThread().isInterrupted) {
                val now = System.nanoTime()
                if (now - frameStamp.get() > 20_000_000L && now - lastCapture > 15_000_000L) {
                    lastCapture = now
                    // R8 混淆后类名不是包名，不能按包过滤，取栈顶 14 帧原样记录
                    val frames = main.stackTrace
                        .take(14)
                        .joinToString(" <- ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
                    if (frames.isNotEmpty() && stallStacks.size < 12) stallStacks.add(frames)
                }
                try { Thread.sleep(3) } catch (e: InterruptedException) { break }
            }
        }
        sampler.isDaemon = true
        sampler.start()
        onDispose { sampler.interrupt() }
    }
    LaunchedEffect(pagerState) {
        var recording = false
        var startNanos = 0L
        var lastFrame = 0L
        var frames = 0
        var sumMs = 0.0
        var maxMs = 0.0
        var over16 = 0
        var over33 = 0
        var lastPage = pagerState.currentPage + pagerState.currentPageOffsetFraction
        var maxStep = 0f
        var lastCapsule = capsuleCenter ?: 0f
        var maxCapsuleStep = 0f
        var capsuleTravel = 0f
        var selectedSwitches = 0
        var lastSelected = pagerState.currentPage
        var startRecomp = 0
        var startBounds = 0
        var startClicks = 0
        var idleSince = 0L
        val trace = StringBuilder()
        while (true) {
            val now = withFrameNanos { it }
            frameStamp.set(System.nanoTime())
            val page = pagerState.currentPage + pagerState.currentPageOffsetFraction
            val active = pagerState.isScrollInProgress || kotlin.math.abs(page - page.roundToInt()) > 0.001f
            if (active && !recording) {
                recording = true
                startNanos = now
                lastFrame = now
                frames = 0; sumMs = 0.0; maxMs = 0.0; over16 = 0; over33 = 0
                maxStep = 0f; selectedSwitches = 0; lastSelected = pagerState.currentPage
                lastCapsule = capsuleCenter ?: 0f; maxCapsuleStep = 0f; capsuleTravel = 0f
                startRecomp = recompNow; startBounds = boundsNow; startClicks = clicksNow
                trace.clear()
                stallStacks.clear()
                idleSince = 0L
            }
            if (recording) {
                val frameMs = (now - lastFrame) / 1_000_000.0
                lastFrame = now
                if (frames > 0) {
                    sumMs += frameMs
                    if (frameMs > maxMs) maxMs = frameMs
                    if (frameMs > 16.7) over16++
                    if (frameMs > 33.4) over33++
                }
                frames++
                val step = kotlin.math.abs(page - lastPage)
                if (step > maxStep) maxStep = step
                val capsule = capsuleCenter ?: lastCapsule
                val capsuleStep = kotlin.math.abs(capsule - lastCapsule)
                if (capsuleStep > maxCapsuleStep) maxCapsuleStep = capsuleStep
                capsuleTravel += capsuleStep
                lastCapsule = capsule
                if (pagerState.currentPage != lastSelected) {
                    selectedSwitches++
                    lastSelected = pagerState.currentPage
                }
                // 色块逐帧记录：中心/宽/左边缘，残影看它有没有跳变或停滞后猛追
                trace.append(
                    "${(now - startNanos) / 1_000_000}ms 帧${"%.1f".format(frameMs)} 页${"%.3f".format(page)} " +
                        "选${pagerState.currentPage} 色块中心${capsuleCenter?.roundToInt() ?: -1} " +
                        "宽${capsuleWidth?.roundToInt() ?: -1} " +
                        "左${((capsuleCenter ?: 0f) - (capsuleWidth ?: 0f) / 2).roundToInt()}; ",
                )
                if (!active) {
                    if (idleSince == 0L) idleSince = now
                    if (now - idleSince > 120_000_000L) {
                        recording = false
                        val durationMs = (now - startNanos) / 1_000_000
                        val avg = if (frames > 1) sumMs / (frames - 1) else 0.0
                        val summary = "页签 ${labels.joinToString("/")} 模式=${TabDiagMode.names[TabDiagMode.mode]}\n" +
                            "时长 ${durationMs}ms 帧 $frames 平均 ${"%.1f".format(avg)}ms 最大 ${"%.1f".format(maxMs)}ms\n" +
                            "超16.7ms $over16 帧 超33.4ms $over33 帧 最大单帧页位移 ${"%.3f".format(maxStep)}\n" +
                            "选中切换 $selectedSwitches 次 点击 ${clicksNow - startClicks} 次\n" +
                            "色块行程 ${capsuleTravel.roundToInt()}px 最大单帧位移 ${maxCapsuleStep.roundToInt()}px\n" +
                            "页签行重组 ${recompNow - startRecomp} 次 边界更新 ${boundsNow - startBounds} 次"
                        report = summary
                        val stacks = synchronized(stallStacks) { stallStacks.toList() }
                        DebugLog.log("tabs") { "$summary\n卡帧栈:\n${stacks.joinToString("\n")}\n轨迹 $trace" }
                    }
                } else {
                    idleSince = 0L
                }
            }
            lastPage = page
        }
    }
    // Popup 悬浮绘制：不参与布局（不撑高页签行），也不被头部容器裁剪
    androidx.compose.ui.window.Popup(
        alignment = androidx.compose.ui.Alignment.TopStart,
        offset = androidx.compose.ui.unit.IntOffset(24, 132),
        properties = androidx.compose.ui.window.PopupProperties(focusable = false),
    ) {
    Box(
        Modifier
            .background(MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.9f), RoundedCornerShape(8.dp))
            .clickable {
                TabDiagMode.mode = (TabDiagMode.mode + 1) % TabDiagMode.names.size
                report = "诊断模式：${TabDiagMode.names[TabDiagMode.mode]}（点此切换）\n滑或点一次页签"
            }
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(
            report,
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.inverseOnSurface,
        )
    }
    }
}
