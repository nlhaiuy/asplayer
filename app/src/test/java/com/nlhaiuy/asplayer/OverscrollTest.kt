package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.pullRefreshArmed
import com.nlhaiuy.asplayer.ui.pullRefreshFraction
import com.nlhaiuy.asplayer.ui.rubberBandLimit
import com.nlhaiuy.asplayer.ui.rubberBandPullFor
import com.nlhaiuy.asplayer.ui.rubberBandStretch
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
    fun armedOnlyPastThresholdWhileDraggedAndNotRefreshing() {
        val threshold = 240f // 80dp @3x
        assertEquals(0.5f, pullRefreshFraction(120f, threshold), 0.001f)
        assertFalse(pullRefreshArmed(239f, threshold, isRefreshing = false, isDragged = true))
        assertTrue(pullRefreshArmed(240f, threshold, isRefreshing = false, isDragged = true))
        assertFalse(pullRefreshArmed(300f, threshold, isRefreshing = true, isDragged = true))
        assertFalse(pullRefreshArmed(300f, threshold, isRefreshing = false, isDragged = false))
    }

    @Test
    fun verticalEndUsesTheSmallFixedLimit() {
        val end = 150f
        // 竖向拉过底端：固定的小上限，和列表多长无关
        assertEquals(end, rubberBandLimit(-1f, false, 2400, end), 0f)
        assertEquals(end, rubberBandLimit(-1f, false, 800, end), 0f)
    }

    @Test
    fun topAndHorizontalKeepThirtyPercent() {
        val end = 150f
        // 顶端（下拉刷新）不受影响；静止（0）按顶端算
        assertEquals(720f, rubberBandLimit(1f, false, 2400, end), 0.001f)
        assertEquals(720f, rubberBandLimit(0f, false, 2400, end), 0.001f)
        // 横向两端都按宽度的 30%
        assertEquals(324f, rubberBandLimit(1f, true, 1080, end), 0.001f)
        assertEquals(324f, rubberBandLimit(-1f, true, 1080, end), 0.001f)
    }

    @Test
    fun endStretchNeverExceedsItsLimitAndTopCanStillReachRefreshThreshold() {
        val end = 150f
        val endLimit = rubberBandLimit(-1f, false, 2400, end)
        val topLimit = rubberBandLimit(1f, false, 2400, end)
        // 底端无论拉多长都不超过 56dp 对应的上限，且方向为负
        assertTrue(rubberBandStretch(-100_000f, endLimit) > -endLimit)
        assertTrue(rubberBandStretch(-600f, endLimit) < 0f)
        // 顶端拉出 80dp（约 210px）刷新阈值仍然做得到
        assertTrue(rubberBandStretch(600f, topLimit) > 210f)
    }

    @Test
    fun pullForInvertsStretchOnTheEndSide() {
        val limit = 150f
        for (pull in listOf(-20f, -150f, -600f)) {
            val stretch = rubberBandStretch(pull, limit)
            assertEquals(pull, rubberBandPullFor(stretch, limit), 0.5f)
        }
    }
}
