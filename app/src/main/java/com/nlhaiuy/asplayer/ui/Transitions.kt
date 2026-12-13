package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically

/*
 * 缩放加 fade through：400ms，缩放用 Material 3 的 Emphasized 缓动。
 * 缩放值与淡变分界取 Android 预测性返回设计规范（整屏页面 90% / 110%，35% 分界），
 * 进入下级是返回的镜像。
 */

private const val SMALL_SCALE = 0.9f
private const val LARGE_SCALE = 1.1f

internal const val TRANSITION_MS = 400

/** 旧页面在前 35% 淡完，之后新页面才淡入。 */
private const val FADE_OUT_MS = TRANSITION_MS * 35 / 100
private const val FADE_IN_MS = TRANSITION_MS - FADE_OUT_MS

/** 手势返回的缩放缓动，取自同一规范。 */
private val PredictiveEasing = CubicBezierEasing(0.1f, 0.1f, 0f, 1f)

private const val EMPHASIZED_SPLIT_TIME = 0.166666f
private const val EMPHASIZED_SPLIT_VALUE = 0.4f
private val EmphasizedStart = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
private val EmphasizedEnd = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

/**
 * Material 3 Emphasized：由两段三次贝塞尔首尾相接。这里把两段各自归一化后拼接，
 * 不依赖 android.graphics.Path，可直接做单元测试。
 */
internal val EmphasizedEasing = Easing { fraction ->
    if (fraction < EMPHASIZED_SPLIT_TIME) {
        EMPHASIZED_SPLIT_VALUE * EmphasizedStart.transform(fraction / EMPHASIZED_SPLIT_TIME)
    } else {
        val rest = ((fraction - EMPHASIZED_SPLIT_TIME) / (1f - EMPHASIZED_SPLIT_TIME)).coerceAtMost(1f)
        EMPHASIZED_SPLIT_VALUE + (1f - EMPHASIZED_SPLIT_VALUE) * EmphasizedEnd.transform(rest)
    }
}

private fun zoomFadeThrough(enterFrom: Float, exitTo: Float, easing: Easing) = ContentTransform(
    scaleIn(tween(TRANSITION_MS, easing = easing), initialScale = enterFrom) +
        fadeIn(tween(FADE_IN_MS, delayMillis = FADE_OUT_MS, easing = LinearEasing)),
    scaleOut(tween(TRANSITION_MS, easing = easing), targetScale = exitTo) +
        fadeOut(tween(FADE_OUT_MS, easing = LinearEasing)),
)

/** 进入下级与按钮返回，页面与文件夹列表共用。 */
internal fun unifiedContentTransform(back: Boolean): ContentTransform =
    if (back) zoomFadeThrough(LARGE_SCALE, SMALL_SCALE, EmphasizedEasing)
    else zoomFadeThrough(SMALL_SCALE, LARGE_SCALE, EmphasizedEasing)

/** 手势返回：NavDisplay 按手势进度 seek，松手取消沿原路弹回。 */
internal fun predictiveBackTransform(): ContentTransform =
    zoomFadeThrough(LARGE_SCALE, SMALL_SCALE, PredictiveEasing)

/**
 * 进入详情页：整页不透明地从下方滑上来，封面同时飞到顶部（见 SharedCover.kt）。
 * 旧页原地不动、保持不透明，直到被完全盖住。
 */
internal fun detailEnterTransform() = ContentTransform(
    slideInVertically(tween(TRANSITION_MS, easing = EmphasizedEasing)) { it },
    fadeOut(tween(TRANSITION_MS), targetAlpha = 1f),
)

/**
 * 离开详情页：整页滑下去露出原地的旧页。手势返回传 [LinearEasing]，页面位置才跟手。
 */
internal fun detailPopTransform(easing: Easing = EmphasizedEasing) = ContentTransform(
    EnterTransition.None,
    slideOutVertically(tween(TRANSITION_MS, easing = easing)) { it },
)
