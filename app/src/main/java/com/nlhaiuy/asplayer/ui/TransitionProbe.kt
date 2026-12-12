package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.EnterExitState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import com.nlhaiuy.asplayer.diagnostics.DebugLog
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs

private class Probe(val name: String) {
    var coordinates: LayoutCoordinates? = null

    /** 页面当前在窗口里的实际缩放与左边缘（包含转场图层的变换）。 */
    fun frame(): Pair<Float, Float>? {
        val c = coordinates?.takeIf { it.isAttached && it.size.width > 0 } ?: return null
        val left = c.localToWindow(Offset.Zero).x
        val right = c.localToWindow(Offset(c.size.width.toFloat(), 0f)).x
        return (right - left) / c.size.width to left
    }
}

/** 正在组合中的页面：静止后应当只剩一页。 */
private val composedPages = mutableSetOf<Probe>()

/**
 * TEMP-DIAG 转场检测工具，定位“官方默认转场缩放后停留一会儿才消失”，
 * 只在“诊断”调试日志开启时工作，日志标签 anim，定位后删除本文件与 AppRoot 的调用。
 *
 * 每页每次转场逐帧采样缩放/左偏移并汇总一行：耗时、帧数、最长帧间隔、
 * >50ms 卡顿帧数、最小/结束缩放、缩放停滞（缩小状态下缩放不变）最长时长。
 * 判读（汇总行末尾“判读=”）：
 * - 帧卡顿：最长帧间隔 >50ms，主线程被占，动画被帧拖住；
 * - 缩放停滞：帧正常但缩小后缩放不变 ≥120ms，动画本身停住（被打断/进度卡住）；
 * - 超时未结束：转场 >2 秒（手势返回按住不放也会触发）；
 * - 静止残留/多页叠加：结束后页面仍缩放偏移或多页未移除；
 * - 正常：以上皆无，停留感是默认转场参数（时长/缩放幅度）本身。
 * 透明度无法从布局读出，淡入淡出卡住表现为超时或多页叠加。
 */
@Composable
internal fun Modifier.transitionProbe(name: String): Modifier {
    if (!DebugLog.enabled) return this
    val transition = LocalNavAnimatedContentScope.current.transition
    val probe = remember(name) { Probe(name) }
    DisposableEffect(probe) {
        composedPages += probe
        onDispose { composedPages -= probe }
    }
    LaunchedEffect(transition, probe) {
        snapshotFlow { Triple(transition.currentState, transition.targetState, transition.isRunning) }
            .collectLatest { (from, to, running) ->
                if (running) {
                    DebugLog.log("anim") {
                        "${probe.name} $from→$to 开始 组合中=${composedPages.joinToString { it.name }}"
                    }
                    record(probe, "$from→$to")
                } else if (to == EnterExitState.Visible) {
                    // 等退出页移除后再检查
                    delay(500)
                    checkSettled(probe)
                }
            }
    }
    return onGloballyPositioned { probe.coordinates = it }
}

/** 逐帧采样直到转场结束（协程被取消），结束时汇总一行并给出判读。 */
private suspend fun record(probe: Probe, direction: String) {
    var first = 0L
    var last = 0L
    var frames = 0
    var longest = 0L
    var jankFrames = 0
    var minScale = 1f
    var endScale = 1f
    var prevScale = Float.NaN
    var plateauStart = 0L
    var plateauScale = 1f
    var longestPlateau = 0L
    var plateauReported = false
    var stuck = false
    try {
        while (true) {
            withFrameNanos { now ->
                if (first == 0L) {
                    first = now
                } else {
                    val gap = now - last
                    longest = maxOf(longest, gap)
                    if (gap > 50_000_000L) jankFrames++
                }
                last = now
                frames++
                probe.frame()?.let { (scale, _) ->
                    minScale = minOf(minScale, scale)
                    endScale = scale
                    // 缩小状态下缩放几乎不变 = 停留在画面中；正常动画每帧都变
                    val shrunk = scale < 0.995f
                    val unchanged = !prevScale.isNaN() && abs(scale - prevScale) < 0.001f
                    if (shrunk && unchanged) {
                        if (plateauStart == 0L) {
                            plateauStart = now
                            plateauScale = scale
                            plateauReported = false
                        }
                        val held = now - plateauStart
                        longestPlateau = maxOf(longestPlateau, held)
                        if (!plateauReported && held >= 120_000_000L) {
                            plateauReported = true
                            DebugLog.log("anim", "E") {
                                "${probe.name} $direction 缩放停滞 缩放=${"%.3f".format(plateauScale)} " +
                                    "已停=${held / 1_000_000}ms 转场已进行=${(now - first) / 1_000_000}ms " +
                                    "最长帧间隔=${longest / 1_000_000}ms"
                            }
                        }
                    } else {
                        plateauStart = 0L
                    }
                    prevScale = scale
                }
            }
            if (!stuck && last - first > 2_000_000_000L) {
                stuck = true
                DebugLog.log("anim", "E") { "${probe.name} $direction 超过 2 秒未结束 ${describe(probe)}" }
            }
        }
    } finally {
        val durationMs = (last - first) / 1_000_000
        val verdict = when {
            stuck -> "超时未结束"
            longestPlateau >= 120_000_000L && longest > 50_000_000L -> "缩放停滞+帧卡顿"
            longestPlateau >= 120_000_000L -> "缩放停滞（帧正常，动画被打断/进度卡住）"
            longest > 50_000_000L -> "帧卡顿（主线程被占）"
            else -> "正常（停留感来自默认转场参数）"
        }
        DebugLog.log("anim", if (verdict.startsWith("正常")) "D" else "E") {
            "${probe.name} $direction 结束 耗时=${durationMs}ms 帧=$frames " +
                "最长帧间隔=${longest / 1_000_000}ms 卡顿帧=$jankFrames " +
                "最小缩放=${"%.3f".format(minScale)} 结束缩放=${"%.3f".format(endScale)} " +
                "最长停滞=${longestPlateau / 1_000_000}ms 判读=$verdict"
        }
    }
}

private fun checkSettled(probe: Probe) {
    val (scale, left) = probe.frame() ?: return
    if (abs(scale - 1f) > 0.01f || abs(left) > 1f) {
        DebugLog.log("anim", "E") { "${probe.name} 静止后残留 ${describe(probe)}" }
    }
    if (composedPages.size > 1) {
        DebugLog.log("anim", "E") { "静止后仍叠着 ${composedPages.size} 页：${composedPages.joinToString { it.name }}" }
    }
}

private fun describe(probe: Probe): String =
    probe.frame()?.let { (scale, left) -> "缩放=${"%.2f".format(scale)} 左偏移=${left.toInt()}px" } ?: "（无布局信息）"
