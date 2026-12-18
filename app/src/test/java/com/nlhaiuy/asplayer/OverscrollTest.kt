package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.pullRefreshArmed
import com.nlhaiuy.asplayer.ui.pullRefreshFraction
import com.nlhaiuy.asplayer.ui.rubberBandPullFor
import com.nlhaiuy.asplayer.ui.rubberBandPullForCapped
import com.nlhaiuy.asplayer.ui.rubberBandStretch
import com.nlhaiuy.asplayer.ui.rubberBandStretchCapped
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverscrollTest {
    @Test
    fun stretchResistsAndCapsAtLimit() {
        val limit = 600f // 列表长 2000px 的 30%
        assertEquals(0f, rubberBandStretch(0f, limit), 0.001f)
        // 起点斜率 1：小拉伸近似跟手指
        assertEquals(9.84f, rubberBandStretch(10f, limit), 0.01f)
        // 拉满 limit 行程只到一半上限
        assertEquals(300f, rubberBandStretch(600f, limit), 0.001f)
        // 无论拉多长不超过上限
        assertTrue(rubberBandStretch(100_000f, limit) < limit)
        assertEquals(-300f, rubberBandStretch(-600f, limit), 0.001f)
        assertEquals(0f, rubberBandStretch(100f, 0f), 0.001f)
    }

    @Test
    fun pullForInvertsStretch() {
        val limit = 600f
        for (pull in listOf(0f, 50f, 200f, 600f, 2000f, -200f)) {
            assertEquals(pull, rubberBandPullFor(rubberBandStretch(pull, limit), limit), 0.01f)
        }
    }

    @Test
    fun bottomStretchCapsAt48dpTopUnchanged() {
        val limit = 600f
        val cap = 144f // 48dp @3x
        // 顶端下拉不变：仍渐近列表长度 30%
        assertEquals(300f, rubberBandStretchCapped(600f, limit, cap), 0.001f)
        // 底端前一半（24dp）1:1 跟手
        assertEquals(-72f, rubberBandStretchCapped(-72f, limit, cap), 0.001f)
        // 手指滑 48dp，内容到 36dp；滑再远也不超过 48dp
        assertEquals(-108f, rubberBandStretchCapped(-144f, limit, cap), 0.001f)
        assertTrue(rubberBandStretchCapped(-100_000f, limit, cap) > -cap)
        // 逆函数往返一致，回弹不跳变
        for (pull in listOf(0f, -50f, -144f, -600f, 200f)) {
            assertEquals(pull, rubberBandPullForCapped(rubberBandStretchCapped(pull, limit, cap), limit, cap), 0.01f)
        }
    }

    @Test
    fun armedOnlyPastThresholdWhileDraggedAndNotRefreshing() {
        val threshold = 240f // 80dp @3x
        assertEquals(0.5f, pullRefreshFraction(120f, threshold), 0.001f)
        assertFalse(pullRefreshArmed(239f, threshold, isRefreshing = false, isDragged = true))
        assertTrue(pullRefreshArmed(240f, threshold, isRefreshing = false, isDragged = true))
        assertFalse(pullRefreshArmed(300f, threshold, isRefreshing = true, isDragged = true))
        assertFalse(pullRefreshArmed(300f, threshold, isRefreshing = false, isDragged = false))
    }
}
