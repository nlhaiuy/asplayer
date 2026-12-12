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
 * 转场诊断，只在“诊断”调试日志开启时工作，日志标签 anim。记录每页每次转场的
 * 耗时、帧数、最长帧间隔与最小缩放；下列情况记为 E 级：
 * 转场超过 2 秒未结束（手势返回时按住不放也会触发）、静止后页面仍被缩放或偏移、
 * 静止后仍有多页叠在一起。透明度无法从布局读出，淡入淡出卡住表现为“未结束”或“多页”。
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

/** 逐帧采样直到转场结束（协程被取消），结束时汇总一行。 */
private suspend fun record(probe: Probe, direction: String) {
    var first = 0L
    var last = 0L
    var frames = 0
    var longest = 0L
    var minScale = 1f
    var stuck = false
    try {
        while (true) {
            withFrameNanos { now ->
                if (first == 0L) first = now else longest = maxOf(longest, now - last)
                last = now
                frames++
                probe.frame()?.let { minScale = minOf(minScale, it.first) }
            }
            if (!stuck && last - first > 2_000_000_000L) {
                stuck = true
                DebugLog.log("anim", "E") { "${probe.name} $direction 超过 2 秒未结束 ${describe(probe)}" }
            }
        }
    } finally {
        DebugLog.log("anim") {
            "${probe.name} $direction 耗时=${(last - first) / 1_000_000}ms 帧=$frames " +
                "最长帧间隔=${longest / 1_000_000}ms 最小缩放=${"%.2f".format(minScale)}"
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
