package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut

/*
 * 缩放加 fade through：250ms，缩放用 Material 3 的 Emphasized 缓动，
 * 淡入淡出用 emphasized decelerate（与详情淡变同曲线，前段快）。
 * 缩放值与淡变分界取 Android 返回设计规范（整屏页面 90% / 110%，35% 分界），
 * 进入下级是返回的镜像。
 */

private const val SMALL_SCALE = 0.9f
private const val LARGE_SCALE = 1.1f

internal const val TRANSITION_MS = 250

/** 元素转场（容器/封面/标题 boundsTransform）固定时长，不用弹簧。 */
internal const val SHARED_BOUNDS_MS = 250

/** 分区菜单展开、标题展开提示与页面遮罩淡入的时长：缩放用 Emphasized，淡变与遮罩用 emphasized decelerate。 */
internal const val MENU_EXPAND_MS = 200

/** 分区菜单遮罩淡出时长。 */
internal const val MENU_SCRIM_FADE_OUT_MS = 125

/** 旧页面在前 35% 淡完，之后新页面才淡入。 */
private const val FADE_OUT_MS = TRANSITION_MS * 35 / 100
private const val FADE_IN_MS = TRANSITION_MS - FADE_OUT_MS

private const val EMPHASIZED_SPLIT_TIME = 0.166666f
private const val EMPHASIZED_SPLIT_VALUE = 0.4f
private val EmphasizedStart = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
/** Material emphasized decelerate：元素转场、详情淡变与普通页面淡变共用曲线。 */
internal val EmphasizedEnd = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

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

/** 普通页面淡出：前 35%（87ms）emphasized decelerate。 */
internal fun pageFadeOutSpec() = tween<Float>(FADE_OUT_MS, easing = EmphasizedEnd)

/** 普通页面淡入：延迟淡出时长后 163ms emphasized decelerate。 */
internal fun pageFadeInSpec() = tween<Float>(FADE_IN_MS, delayMillis = FADE_OUT_MS, easing = EmphasizedEnd)

private fun zoomFadeThrough(enterFrom: Float, exitTo: Float, easing: Easing) = ContentTransform(
    scaleIn(tween(TRANSITION_MS, easing = easing), initialScale = enterFrom) +
        fadeIn(pageFadeInSpec()),
    scaleOut(tween(TRANSITION_MS, easing = easing), targetScale = exitTo) +
        fadeOut(pageFadeOutSpec()),
)

/** 进入下级与按钮返回，页面与文件夹列表共用。 */
internal fun unifiedContentTransform(back: Boolean): ContentTransform =
    if (back) zoomFadeThrough(LARGE_SCALE, SMALL_SCALE, EmphasizedEasing)
    else zoomFadeThrough(SMALL_SCALE, LARGE_SCALE, EmphasizedEasing)

/**
 * 从播放器返回：进场与普通返回一致，退场淡出仍是前 35%（87ms），但退场页的
 * 缩放拉长到 700ms 才结束转场——播放器页（歌词库、封面 pager 等）的销毁与
 * 下层页转场结束重组随之推迟到迷你栏 reveal spring 落底（约 600ms）之后，
 * 不与迷你栏快到底的下降段同帧抢主线程。淡出后退场页不可见，缩放不可见。
 */
internal fun playerPopTransform() = ContentTransform(
    scaleIn(tween(TRANSITION_MS, easing = EmphasizedEasing), initialScale = LARGE_SCALE) +
        fadeIn(pageFadeInSpec()),
    scaleOut(tween(700, easing = EmphasizedEasing), targetScale = SMALL_SCALE) +
        fadeOut(pageFadeOutSpec()),
)

/** 进出详情页：页面本身无动画，展开与收回只由共享元素承担（见 SharedCover.kt）。 */
internal fun detailTransform() = ContentTransform(
    EnterTransition.None,
    ExitTransition.None,
    sizeTransform = null,
)
