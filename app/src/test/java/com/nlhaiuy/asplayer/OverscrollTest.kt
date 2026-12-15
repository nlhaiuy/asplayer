package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.EmptyPullDecision
import com.nlhaiuy.asplayer.ui.collapsingHeaderConsumed
import com.nlhaiuy.asplayer.ui.collapsingHeaderLayoutHeight
import com.nlhaiuy.asplayer.ui.emptyPullConsumed
import com.nlhaiuy.asplayer.ui.emptyPullDecision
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
    fun emptyPullDecisionPicksDominantAxisPastSlop() {
        val slop = 24f
        assertEquals(EmptyPullDecision.Undecided, emptyPullDecision(0f, 24f, slop))
        assertEquals(EmptyPullDecision.Undecided, emptyPullDecision(10f, -20f, slop))
        assertEquals(EmptyPullDecision.Vertical, emptyPullDecision(10f, 60f, slop))
        assertEquals(EmptyPullDecision.Vertical, emptyPullDecision(-10f, -60f, slop))
        assertEquals(EmptyPullDecision.Horizontal, emptyPullDecision(60f, 10f, slop))
        assertEquals(EmptyPullDecision.Horizontal, emptyPullDecision(-60f, 60f, slop))
    }

    @Test
    fun pullDiagSamplesFirstThenEvery80px() {
        assertTrue(pullDiagSampled(0f, Float.NaN))
        assertFalse(pullDiagSampled(79f, 0f))
        assertTrue(pullDiagSampled(80f, 0f))
        assertTrue(pullDiagSampled(-80f, 0f))
    }

    @Test
    fun collapsingHeaderConsumedClampsAtBothEnds() {
        val height = 220 // 快捷行高 80dp @2.75x，录屏日志头消费上限
        // 下拉展开：用掉多少偏移就减多少
        assertEquals(100f, collapsingHeaderConsumed(100f, offsetPx = 220f, height), 0.001f)
        // 展开完余量不吃，留给橡皮筋
        assertEquals(220f, collapsingHeaderConsumed(300f, offsetPx = 220f, height), 0.001f)
        assertEquals(0f, collapsingHeaderConsumed(50f, offsetPx = 0f, height), 0.001f)
        // 上推收起：负数，钳在完全收起
        assertEquals(-100f, collapsingHeaderConsumed(-100f, offsetPx = 30f, height), 0.001f)
        assertEquals(-190f, collapsingHeaderConsumed(-300f, offsetPx = 30f, height), 0.001f)
        assertEquals(0f, collapsingHeaderConsumed(-50f, offsetPx = 220f, height), 0.001f)
        // 未测高不接管
        assertEquals(0f, collapsingHeaderConsumed(100f, offsetPx = 0f, heightPx = 0), 0.001f)
    }

    @Test
    fun collapsingHeaderLayoutHeightMonotonicAndClamped() {
        val full = 220
        assertEquals(220, collapsingHeaderLayoutHeight(full, 0f))
        assertEquals(110, collapsingHeaderLayoutHeight(full, 110f))
        assertEquals(0, collapsingHeaderLayoutHeight(full, 220f))
        // 偏移越界钳制，布局高度不负、不超全高
        assertEquals(220, collapsingHeaderLayoutHeight(full, -30f))
        assertEquals(0, collapsingHeaderLayoutHeight(full, 300f))
        assertEquals(0, collapsingHeaderLayoutHeight(0, 0f))
        // 偏移单调增大时布局高度单调不增（下方页签只朝一个方向移动）
        var previous = Int.MAX_VALUE
        for (offset in 0..220 step 10) {
            val height = collapsingHeaderLayoutHeight(full, offset.toFloat())
            assertTrue(height <= previous)
            previous = height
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
