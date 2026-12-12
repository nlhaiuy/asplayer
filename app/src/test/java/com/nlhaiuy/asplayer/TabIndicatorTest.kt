package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.tabIndicatorInterpolation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.0.266 崩溃回归：ArrayIndexOutOfBounds length=4 index=4。
 * 发现页 4 个排序标签滑到末尾、或进度页 5 个分类切回发现页时，
 * currentPage + offset 超出标签数，指示器索引必须 clamp 到 0..lastIndex。
 */
class TabIndicatorTest {
    @Test
    fun lastPageWithPositiveOffsetStaysOnLastTab() {
        // 4 个标签、停在末页还往右滑：旧算法 from=3、to=4 直接越界
        val r = tabIndicatorInterpolation(currentPage = 3, offsetFraction = 0.9f, tabCount = 4)
        assertEquals(3, r.from)
        assertEquals(3, r.to)
        assertEquals(0f, r.fraction, 0.001f)
    }

    @Test
    fun stalePageBeyondTabCountIsClamped() {
        // 进度页第 5 个分类（page=4）切到发现页（4 个标签）瞬间页码还没重置
        val r = tabIndicatorInterpolation(currentPage = 4, offsetFraction = 0f, tabCount = 4)
        assertEquals(3, r.from)
        assertEquals(3, r.to)
        val r2 = tabIndicatorInterpolation(currentPage = 4, offsetFraction = 0.5f, tabCount = 4)
        assertTrue(r2.from in 0..3 && r2.to in 0..3)
    }

    @Test
    fun middleInterpolationUnchanged() {
        val r = tabIndicatorInterpolation(currentPage = 2, offsetFraction = 0.5f, tabCount = 5)
        assertEquals(2, r.from)
        assertEquals(3, r.to)
        assertEquals(0.5f, r.fraction, 0.001f)
    }

    @Test
    fun negativeAndEmptyBoundaries() {
        val r = tabIndicatorInterpolation(currentPage = 0, offsetFraction = -0.5f, tabCount = 4)
        assertEquals(0, r.from)
        assertTrue(r.to in 0..3)
        val empty = tabIndicatorInterpolation(currentPage = 0, offsetFraction = 0f, tabCount = 0)
        assertEquals(0, empty.from)
        assertEquals(0, empty.to)
        val nan = tabIndicatorInterpolation(currentPage = 1, offsetFraction = Float.NaN, tabCount = 4)
        assertEquals(1, nan.from)
    }
}
