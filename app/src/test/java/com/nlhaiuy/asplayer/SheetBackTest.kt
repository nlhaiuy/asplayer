package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.sheetBackEasing
import com.nlhaiuy.asplayer.ui.sheetBackScale
import com.nlhaiuy.asplayer.ui.sheetBackTransformOriginY
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 模态底部表单预测返回收缩参数回归：照 Material3 1.5.0 内置公式，
 * 横向最多缩 48dp、纵向最多缩 24dp，进度经 CubicBezier(0.1,0.1,0,1) 缓动。
 * 密度按 2.33px/dp（林原真机校准值）换算。
 */
class SheetBackTest {
    private val density = 2.33f
    private val maxX = 48f * density
    private val maxY = 24f * density

    @Test
    fun noProgressNoScale() {
        assertEquals(1f, sheetBackScale(0f, 921f, maxX), 0f)
        assertEquals(1f, sheetBackScale(0f, 2048f, maxY), 0f)
    }

    @Test
    fun fullProgressShrinksByMaxDistance() {
        // 921px 宽全进度：缩掉 48dp，scaleX = 1 - 111.84/921。
        assertEquals(1f - maxX / 921f, sheetBackScale(1f, 921f, maxX), 1e-6f)
        // 2048px 高全进度：缩掉 24dp。
        assertEquals(1f - maxY / 2048f, sheetBackScale(1f, 2048f, maxY), 1e-6f)
    }

    @Test
    fun halfProgressHalfDistance() {
        assertEquals(1f - maxX / 2f / 921f, sheetBackScale(0.5f, 921f, maxX), 1e-6f)
    }

    @Test
    fun smallSheetNeverShrinksPastZero() {
        // 容器比最大缩距还小：按自身尺寸封顶，进度 1 时 scale 为 0 而非负数。
        assertEquals(0f, sheetBackScale(1f, 50f, maxX), 1e-6f)
        assertEquals(0.5f, sheetBackScale(0.5f, 50f, maxX), 1e-6f)
    }

    @Test
    fun degenerateSizeKeepsIdentity() {
        assertEquals(1f, sheetBackScale(1f, 0f, maxX), 0f)
        assertEquals(1f, sheetBackScale(1f, Float.NaN, maxX), 0f)
    }

    @Test
    fun progressClamped() {
        assertEquals(sheetBackScale(1f, 921f, maxX), sheetBackScale(1.5f, 921f, maxX), 0f)
        assertEquals(1f, sheetBackScale(-0.5f, 921f, maxX), 0f)
    }

    @Test
    fun originYExpandedIsBottom() {
        // 全展开 offset=0：原点在底部中心。
        assertEquals(1f, sheetBackTransformOriginY(0f, 2048f), 0f)
    }

    @Test
    fun originYPartialMatchesM3WindowPoint() {
        // 半展开 offset=1024、height=2048：M3 内置层原点分数 (1024+2048)/2048=1.5，
        // 窗口坐标 1024+1.5*2048=4096；外侧层分数应为 4096/2048=2。
        assertEquals(2f, sheetBackTransformOriginY(1024f, 2048f), 0f)
    }

    @Test
    fun easingEndpointsAndMonotonic() {
        assertEquals(0f, sheetBackEasing.transform(0f), 1e-6f)
        assertEquals(1f, sheetBackEasing.transform(1f), 1e-6f)
        var prev = 0f
        for (i in 1..10) {
            val v = sheetBackEasing.transform(i / 10f)
            assertTrue(v > prev)
            prev = v
        }
    }
}
