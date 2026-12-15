package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.emptyPullConsumed
import com.nlhaiuy.asplayer.ui.pullRefreshArmed
import com.nlhaiuy.asplayer.ui.pullDiagSampled
import com.nlhaiuy.asplayer.ui.pullRefreshFraction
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
    fun emptyPullFeedsRubberBandAndStopsAtRest() {
        val limit = 600f
        // 下拉全喂橡皮筋
        assertEquals(120f, emptyPullConsumed(120f, pull = 0f, limit), 0.001f)
        assertEquals(80f, emptyPullConsumed(80f, pull = 120f, limit), 0.001f)
        // 上推只收回到静止点，余量留给折叠头收起
        assertEquals(-50f, emptyPullConsumed(-50f, pull = 120f, limit), 0.001f)
        assertEquals(-120f, emptyPullConsumed(-200f, pull = 120f, limit), 0.001f)
        assertEquals(0f, emptyPullConsumed(-50f, pull = 0f, limit), 0.001f)
        // 未测量（limit=0）不接管
        assertEquals(0f, emptyPullConsumed(120f, pull = 0f, limit = 0f), 0.001f)
    }

    @Test
    fun pullDiagSamplesFirstThenEvery80px() {
        assertTrue(pullDiagSampled(0f, Float.NaN))
        assertFalse(pullDiagSampled(79f, 0f))
        assertTrue(pullDiagSampled(80f, 0f))
        assertTrue(pullDiagSampled(-80f, 0f))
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
