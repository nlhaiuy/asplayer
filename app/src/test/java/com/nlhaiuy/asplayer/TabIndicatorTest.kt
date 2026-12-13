package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.tabIndicatorInterpolation
import com.nlhaiuy.asplayer.ui.tabIndicatorCapsuleX
import com.nlhaiuy.asplayer.ui.tabCapsuleGeometry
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
    fun capsuleXUsesFullRowWidthNotSingleTabWidth() {
        // v2.0.292 日志实测：发现页单页签宽 187px、胶囊宽 158px、整行 748px。
        // 旧代码按 constraints.maxWidth=187 钳制，中心在第 3 个页签（467px）时 x 也只有 29，
        // 胶囊永远停在最左。按整行钳制后 x 应随中心移动。
        assertEquals(14, tabIndicatorCapsuleX(centerPx = 93, widthPx = 158, rowWidthPx = 748))
        assertEquals(388, tabIndicatorCapsuleX(centerPx = 467, widthPx = 158, rowWidthPx = 748))
        assertEquals(575, tabIndicatorCapsuleX(centerPx = 654, widthPx = 158, rowWidthPx = 748))
        // 中心超出整行时钳制在行内
        assertEquals(590, tabIndicatorCapsuleX(centerPx = 900, widthPx = 158, rowWidthPx = 748))
        assertEquals(0, tabIndicatorCapsuleX(centerPx = 0, widthPx = 158, rowWidthPx = 748))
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

    @Test
    fun capsuleGeometrySameAlgorithmEveryScreen() {
        // 发现页 4 页签、进度页 5 页签行宽不同，同一算法：停稳时胶囊中心
        // 必须落在选中页签文字中心，不能停在两个页签之间或被左边缘截断
        val discoverCenters = listOf(93f, 280f, 467f, 654f)
        val discoverWidths = List(4) { 158f }
        val (c0, w0) = tabCapsuleGeometry(discoverCenters, discoverWidths, 0f)!!
        assertEquals(93f, c0, 0.001f)
        assertTrue(tabIndicatorCapsuleX(c0.toInt(), w0.toInt(), 748) >= 0)
        val (c1, _) = tabCapsuleGeometry(discoverCenters, discoverWidths, 1f)!!
        assertEquals(280f, c1, 0.001f)
        // 滑动中途在相邻页签间插值
        val (cm, _) = tabCapsuleGeometry(discoverCenters, discoverWidths, 0.5f)!!
        assertEquals(186.5f, cm, 0.001f)
        val progressCenters = listOf(102f, 307f, 512f, 717f, 922f)
        val progressWidths = listOf(170f, 170f, 205f, 170f, 170f)
        val (cp, wp) = tabCapsuleGeometry(progressCenters, progressWidths, 2f)!!
        assertEquals(512f, cp, 0.001f)
        assertEquals(205f, wp, 0.001f)
        // 越界页码钳制到末页签
        val (ce, _) = tabCapsuleGeometry(progressCenters, progressWidths, 9f)!!
        assertEquals(922f, ce, 0.001f)
    }
}
