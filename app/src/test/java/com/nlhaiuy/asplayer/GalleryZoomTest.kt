package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.DOUBLE_TAP_ZOOM_FACTOR
import com.nlhaiuy.asplayer.ui.MAX_ZOOM_FACTOR
import com.nlhaiuy.asplayer.ui.doubleTapShouldReset
import com.nlhaiuy.asplayer.ui.doubleTapZoomByFactor
import com.nlhaiuy.asplayer.ui.initialScaleFactor
import com.nlhaiuy.asplayer.ui.maxZoomFactorForInitialScale
import com.nlhaiuy.asplayer.ui.shouldResetZoomOnPageChange
import com.nlhaiuy.asplayer.ui.zoomGesturesWhileResetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 双击固定放大到适配大小的 2.5 倍、捏合上限适配大小的 5 倍。
 *
 * Telephoto 的 zoomTo / ZoomSpec.maximum 是相对图片原始像素的绝对倍数，
 * 这里验证换算后不同分辨率图片的实际倍数一致（以屏幕宽 1080、图片按
 * 宽度铺满估算，初始适配倍数 = 1080 / 图宽）。
 */
class GalleryZoomTest {
    @Test
    fun doubleTapTargetIsTwoPointFive() {
        assertEquals(2.5f, DOUBLE_TAP_ZOOM_FACTOR, 0.001f)
        assertEquals(5f, MAX_ZOOM_FACTOR, 0.001f)
    }

    @Test
    fun belowTargetZoomsIn() {
        assertFalse(doubleTapShouldReset(1f))
        assertFalse(doubleTapShouldReset(2f))
    }

    @Test
    fun atOrAboveTargetResets() {
        assertTrue(doubleTapShouldReset(2.5f))
        assertTrue(doubleTapShouldReset(5f))
    }

    @Test
    fun doubleTapReachesSameUserZoomForAnyImageWidth() {
        // 未放大时 userZoom 恒为 1，与图宽无关；zoomBy 比例乘回当前
        // userZoom 应恰好落到 2.5。旧写法 zoomTo(2.5) 是绝对倍数，
        // 400px 图会被误判已放大、3000px 图会放大到约 6.9 倍。
        for (imageWidth in listOf(400f, 560f, 1200f, 3000f)) {
            val initialScale = initialScaleFactor(1080f, imageWidth)
            assertEquals(1080f / imageWidth, initialScale, 0.001f)
            val userZoomAfterDoubleTap = 1f * doubleTapZoomByFactor(1f)
            assertEquals(DOUBLE_TAP_ZOOM_FACTOR, userZoomAfterDoubleTap, 0.001f)
        }
        // 已捏合到 2 倍时双击只需再放大 1.25 倍即达目标。
        assertEquals(2.5f, 2f * doubleTapZoomByFactor(2f), 0.001f)
        // userZoom 未就绪时按 1 算，不除零。
        assertEquals(2.5f, doubleTapZoomByFactor(0f), 0.001f)
        assertEquals(2.5f, doubleTapZoomByFactor(Float.NaN), 0.001f)
    }

    @Test
    fun pinchMaxIsFiveTimesFittedSizeForAnyImageWidth() {
        // DynamicZoomSpec 给库的绝对上限 = 初始适配倍数 × 5，换算回
        // userZoom（绝对倍数 / 初始适配倍数）恒为 5。旧写法固定传 5 时
        // 3000px 图上限约 14 倍；400px 小图靠库 recommend 修正本就是 5 倍，
        // 新换算与之相同。
        for (imageWidth in listOf(400f, 560f, 1200f, 3000f)) {
            val initialScale = initialScaleFactor(1080f, imageWidth)
            val absoluteMax = maxZoomFactorForInitialScale(initialScale)
            assertEquals(MAX_ZOOM_FACTOR, absoluteMax / initialScale, 0.001f)
        }
        // 尺寸未就绪时退回固定 5 倍，不产生 0 或 NaN 上限。
        assertEquals(1f, initialScaleFactor(0f, 0f), 0.001f)
        assertEquals(5f, maxZoomFactorForInitialScale(0f), 0.001f)
        assertEquals(5f, maxZoomFactorForInitialScale(Float.NaN), 0.001f)
    }

    @Test
    fun nonSettledPageResetsZoom() {
        // Telephoto 状态是 rememberSaveable，不重置的话翻走再翻回仍是
        // 放大状态，平移锁住翻页。当前页不重置，相邻/离开的页重置。
        assertFalse(shouldResetZoomOnPageChange(settledPage = 2, page = 2))
        assertTrue(shouldResetZoomOnPageChange(settledPage = 2, page = 1))
        assertTrue(shouldResetZoomOnPageChange(settledPage = 2, page = 3))
        assertTrue(shouldResetZoomOnPageChange(settledPage = 0, page = 1))
    }

    @Test
    fun panDisabledWhileResetAnimationRuns() {
        // 双击复原动画约 0.59 秒才落定，期间 userZoom 仍大于 1，
        // 图片平移会消费横向拖动、Pager 翻不了页。复原期间关平移
        // 让拖动归 Pager；平时平移开启，放大后拖动先平移图片。
        assertFalse(zoomGesturesWhileResetting(isResetting = true).pan)
        assertTrue(zoomGesturesWhileResetting(isResetting = true).zoom)
        assertTrue(zoomGesturesWhileResetting(isResetting = false).pan)
    }
}
