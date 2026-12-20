package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut

/*
 * 缩放加 fade through：400ms，缩放用 Material 3 的 Emphasized 缓动。
 * 缩放值与淡变分界取 Android 返回设计规范（整屏页面 90% / 110%，35% 分界），
 * 进入下级是返回的镜像。
 */

private const val SMALL_SCALE = 0.9f
private const val LARGE_SCALE = 1.1f

internal const val TRANSITION_MS = 400

/** 旧页面在前 35% 淡完，之后新页面才淡入。 */
private const val FADE_OUT_MS = TRANSITION_MS * 35 / 100
private const val FADE_IN_MS = TRANSITION_MS - FADE_OUT_MS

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

/**
 * 从播放器返回：进场与普通返回一致，退场淡出仍是前 140ms，但退场页的
 * 缩放拉长到 700ms 才结束转场——播放器页（歌词库、封面 pager 等）的销毁与
 * 下层页转场结束重组随之推迟到迷你栏 reveal spring 落底（约 600ms）之后，
 * 不与迷你栏快到底的下降段同帧抢主线程。淡出后退场页不可见，缩放不可见。
 */
internal fun playerPopTransform() = ContentTransform(
    scaleIn(tween(TRANSITION_MS, easing = EmphasizedEasing), initialScale = LARGE_SCALE) +
        fadeIn(tween(FADE_IN_MS, delayMillis = FADE_OUT_MS, easing = LinearEasing)),
    scaleOut(tween(700, easing = EmphasizedEasing), targetScale = SMALL_SCALE) +
        fadeOut(tween(FADE_OUT_MS, easing = LinearEasing)),
)

/** 进出详情页里的淡变：不回弹、比位移快。示例的 600ms 淡变会让两页长时间叠在一起，看着像残影。 */
internal fun <T> fadeSpring() = spring<T>(dampingRatio = 1f, stiffness = 1600f)

/**
 * 进出详情页：顺序淡变，总 150ms 与共享飞行同曲线。源页先用前半段淡完，
 * 目标页后半段才淡入，两页不重叠，避免标题/按钮交叉重影与整页发白；
 * 封面在共享覆盖层不透明飞行，不受页面 alpha 影响。
 */
internal fun detailTransform() = ContentTransform(
    fadeIn(tween(75, delayMillis = 75, easing = EmphasizedEnd)),
    fadeOut(tween(75, easing = EmphasizedEnd)),
    sizeTransform = SizeTransform { _, _ -> spring() },
)
