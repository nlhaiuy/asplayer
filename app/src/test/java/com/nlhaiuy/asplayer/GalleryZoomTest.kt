package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.DOUBLE_TAP_ZOOM_FACTOR
import com.nlhaiuy.asplayer.ui.MAX_ZOOM_FACTOR
import com.nlhaiuy.asplayer.ui.doubleTapShouldReset
import com.nlhaiuy.asplayer.ui.doubleTapZoomToFactor
import com.nlhaiuy.asplayer.ui.galleryZoomGestures
import com.nlhaiuy.asplayer.ui.initialScaleFactor
import com.nlhaiuy.asplayer.ui.maxZoomFactorForInitialScale
import com.nlhaiuy.asplayer.ui.shouldResetZoomBeforeClose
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
    fun doubleTapResetThreshold() {
        assertFalse(doubleTapShouldReset(1f))
        assertFalse(doubleTapShouldReset(2f))
        assertTrue(doubleTapShouldReset(2.5f))
        assertTrue(doubleTapShouldReset(5f))
        assertFalse(doubleTapShouldReset(Float.NaN))
    }

    @Test
    fun doubleTapReachesSameUserZoomForAnyImageWidth() {
        for (imageWidth in listOf(400f, 560f, 1200f, 3000f)) {
            val initialScale = initialScaleFactor(1080f, imageWidth)
            assertEquals(1080f / imageWidth, initialScale, 0.001f)
            val userZoomAfterDoubleTap = doubleTapZoomToFactor(initialScale) / initialScale
            assertEquals(DOUBLE_TAP_ZOOM_FACTOR, userZoomAfterDoubleTap, 0.001f)
        }
        assertEquals(2.5f, doubleTapZoomToFactor(0f), 0.001f)
        assertEquals(2.5f, doubleTapZoomToFactor(Float.NaN), 0.001f)
    }

    @Test
    fun pinchMaxIsFiveTimesFittedSizeForAnyImageWidth() {
        for (imageWidth in listOf(400f, 560f, 1200f, 3000f)) {
            val initialScale = initialScaleFactor(1080f, imageWidth)
            val absoluteMax = maxZoomFactorForInitialScale(initialScale)
            assertEquals(MAX_ZOOM_FACTOR, absoluteMax / initialScale, 0.001f)
        }
        assertEquals(1f, initialScaleFactor(0f, 0f), 0.001f)
        assertEquals(5f, maxZoomFactorForInitialScale(0f), 0.001f)
        assertEquals(5f, maxZoomFactorForInitialScale(Float.NaN), 0.001f)
    }

    @Test
    fun closeResetsOnlyWhenZoomed() {
        assertFalse(shouldResetZoomBeforeClose(1f))
        assertFalse(shouldResetZoomBeforeClose(1.01f))
        assertTrue(shouldResetZoomBeforeClose(2.5f))
        assertTrue(shouldResetZoomBeforeClose(5f))
        assertFalse(shouldResetZoomBeforeClose(Float.NaN))
    }

    @Test
    fun gesturesLockedWhileClosing() {
        // 关闭还原期全关手势，形变不被缩放手势干扰
        assertFalse(galleryZoomGestures(closing = true, resetting = false).zoom)
        assertFalse(galleryZoomGestures(closing = true, resetting = false).pan)
        // 双击复原期关平移、留缩放，捏合可打断还原动画
        assertTrue(galleryZoomGestures(closing = false, resetting = true).zoom)
        assertFalse(galleryZoomGestures(closing = false, resetting = true).pan)
        assertTrue(galleryZoomGestures(closing = false, resetting = false).zoom)
        assertTrue(galleryZoomGestures(closing = false, resetting = false).pan)
    }
}
