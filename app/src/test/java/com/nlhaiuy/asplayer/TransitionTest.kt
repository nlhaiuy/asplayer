package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.NAV_PAGE_SCALE
import com.nlhaiuy.asplayer.ui.NAV_TRANSITION_MS
import com.nlhaiuy.asplayer.ui.PREDICTIVE_ENTER_SCALE
import com.nlhaiuy.asplayer.ui.PREDICTIVE_EXIT_SCALE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 预测性返回缩放预览回归：官方默认 scaleOut(0.7) 轻滑即缩成一截停留，
 * 预览缩放必须温和且上下层同向收敛，前进/按钮返回与手势共用同一时长。
 */
class TransitionTest {
    @Test
    fun predictiveScaleIsGentlePreview() {
        // 上层缩到 0.85~0.95 露出下层即可，不许回到 0.7 的停留式大缩放
        assertTrue(PREDICTIVE_EXIT_SCALE in 0.85f..0.95f)
        // 下层从略小于 1 放大到位，与上层缩小同向、不交叉
        assertTrue(PREDICTIVE_ENTER_SCALE in PREDICTIVE_EXIT_SCALE..1f)
    }

    @Test
    fun pageTransitionScaleIsOpaqueZoomNotFade() {
        // 前进/返回只做温和缩放、全程不透明；整页淡入会让上层半透明、
        // 下层透出重叠成重影，缩放幅度过大又会露出大片下层像停留。
        assertTrue(NAV_PAGE_SCALE in 0.95f..1f)
    }

    @Test
    fun linearSeekScaleFollowsGestureProgress() {
        // 线性 tween 下 seek 分数 = 手势进度：轻滑 10% 只缩 1%，不跳到终点
        val lightSwipeScale = 1f - (1f - PREDICTIVE_EXIT_SCALE) * 0.1f
        assertEquals(0.99f, lightSwipeScale, 0.001f)
        assertEquals(300, NAV_TRANSITION_MS)
    }
}
