package com.nlhaiuy.asplayer.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.material3.MotionScheme

/*
 * 缩放转场，弹簧取主题的 Material 3 motion scheme：整屏切换用 slow 档。
 * 只有上层页面淡变，下层页面始终不透明：背景色不会在中途透出来造成闪烁，
 * 上层页面也不会突然出现或消失。
 */

private const val SMALL_SCALE = 0.8f
private const val LARGE_SCALE = 1.1f
private const val PREDICTIVE_EXIT_SCALE = 0.9f

/** 手势返回按进度 seek 的总时长，也决定松手后剩余动画的长短。 */
private const val PREDICTIVE_MS = 300

/** 手势返回中上层页面保持不透明的部分，之后才淡出。 */
private const val PREDICTIVE_OPAQUE_MS = PREDICTIVE_MS * 65 / 100

/** 进入下级与按钮返回，页面与文件夹列表共用。 */
internal fun unifiedContentTransform(motion: MotionScheme, back: Boolean): ContentTransform {
    val spatial = motion.slowSpatialSpec<Float>()
    val effects = motion.slowEffectsSpec<Float>()
    return if (back) {
        ContentTransform(
            scaleIn(spatial, initialScale = LARGE_SCALE),
            scaleOut(spatial, targetScale = SMALL_SCALE) + fadeOut(effects),
        )
    } else {
        ContentTransform(
            scaleIn(spatial, initialScale = SMALL_SCALE) + fadeIn(effects),
            scaleOut(spatial, targetScale = LARGE_SCALE),
        )
    }
}

/**
 * 手势返回：进度由手指决定，用线性 tween 才跟手（弹簧会让页面跑在手指前面）。
 * 滑动中上层页面不透明，接近末尾才淡出，停住手指时两页文字不会叠在一起。
 */
internal fun predictiveBackTransform(): ContentTransform = ContentTransform(
    scaleIn(tween(PREDICTIVE_MS, easing = LinearEasing), initialScale = LARGE_SCALE),
    scaleOut(tween(PREDICTIVE_MS, easing = LinearEasing), targetScale = PREDICTIVE_EXIT_SCALE) +
        fadeOut(tween(PREDICTIVE_MS - PREDICTIVE_OPAQUE_MS, delayMillis = PREDICTIVE_OPAQUE_MS, easing = LinearEasing)),
)
