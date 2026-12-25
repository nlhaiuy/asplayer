package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.DOUBLE_TAP_ZOOM_FACTOR
import com.nlhaiuy.asplayer.ui.GalleryDirectCloseSnapshot
import com.nlhaiuy.asplayer.ui.MAX_ZOOM_FACTOR
import com.nlhaiuy.asplayer.ui.doubleTapShouldReset
import com.nlhaiuy.asplayer.ui.doubleTapZoomToFactor
import com.nlhaiuy.asplayer.ui.galleryDirectCloseClipExpandPx
import com.nlhaiuy.asplayer.ui.galleryDirectCloseOffsetX
import com.nlhaiuy.asplayer.ui.galleryDirectCloseOffsetY
import com.nlhaiuy.asplayer.ui.galleryDirectCloseScale
import com.nlhaiuy.asplayer.ui.galleryZoomGestures
import com.nlhaiuy.asplayer.ui.initialScaleFactor
import com.nlhaiuy.asplayer.ui.maxZoomFactorForInitialScale
import com.nlhaiuy.asplayer.ui.shouldDirectCloseFromZoom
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
    fun directCloseOnlyWhenTransformed() {
        assertFalse(shouldDirectCloseFromZoom(1f, 0f, 0f))
        assertFalse(shouldDirectCloseFromZoom(1.01f, 1f, -1f))
        assertTrue(shouldDirectCloseFromZoom(2.5f, 0f, 0f))
        assertTrue(shouldDirectCloseFromZoom(5f, -300f, 120f))
        // 缩小橡皮筋/纯平移也走变换接管，不跳变
        assertTrue(shouldDirectCloseFromZoom(0.8f, 0f, 0f))
        assertTrue(shouldDirectCloseFromZoom(1f, 40f, 0f))
        assertFalse(shouldDirectCloseFromZoom(Float.NaN, 0f, 0f))
    }

    @Test
    fun directCloseTransformStartAndLanding() {
        // 不同倍数/平移：起帧（progress=1）与放大显示一致，
        // 落帧（progress=0）倍数 1、平移 0，即源缩略图几何
        for (snapshot in listOf(
            GalleryDirectCloseSnapshot(2.5f, 0f, 0f),
            GalleryDirectCloseSnapshot(5f, -420f, 260f),
            GalleryDirectCloseSnapshot(1.4f, 180f, -90f),
            GalleryDirectCloseSnapshot(0.8f, 30f, 45f),
        )) {
            assertEquals(snapshot.userZoom, galleryDirectCloseScale(snapshot, 1f), 0.001f)
            assertEquals(snapshot.offsetX, galleryDirectCloseOffsetX(snapshot, 1f), 0.001f)
            assertEquals(snapshot.offsetY, galleryDirectCloseOffsetY(snapshot, 1f), 0.001f)
            assertEquals(1f, galleryDirectCloseScale(snapshot, 0f), 0.001f)
            assertEquals(0f, galleryDirectCloseOffsetX(snapshot, 0f), 0.001f)
            assertEquals(0f, galleryDirectCloseOffsetY(snapshot, 0f), 0.001f)
            // 中途单调收向落点，不越界
            var previousScale = galleryDirectCloseScale(snapshot, 1f)
            for (step in 1..10) {
                val progress = 1f - step / 10f
                val scale = galleryDirectCloseScale(snapshot, progress)
                if (snapshot.userZoom >= 1f) {
                    assertTrue(scale <= previousScale && scale >= 1f)
                } else {
                    assertTrue(scale >= previousScale && scale <= 1f)
                }
                previousScale = scale
            }
        }
    }

    @Test
    fun directCloseClipExpandCoversOverflowAndLandsOnSource() {
        // 不同源矩形（封面 4:3、插画条方图、网格方图、本地竖图）：
        // 起帧扩张包住放大溢出，落帧为 0 裁剪收回源边界
        val snapshot = GalleryDirectCloseSnapshot(2.5f, -200f, 100f)
        for ((width, height) in listOf(
            360f to 270f,
            312f to 312f,
            340f to 340f,
            270f to 480f,
        )) {
            val startExpand = galleryDirectCloseClipExpandPx(width, height, snapshot, 1f)
            val overflowX = width * (2.5f - 1f) / 2f + 200f
            val overflowY = height * (2.5f - 1f) / 2f + 100f
            assertEquals(maxOf(overflowX, overflowY), startExpand, 0.001f)
            assertEquals(
                0f,
                galleryDirectCloseClipExpandPx(width, height, snapshot, 0f),
                0.001f,
            )
            // 中途扩张单调减小
            var previous = startExpand
            for (step in 1..10) {
                val expand = galleryDirectCloseClipExpandPx(
                    width, height, snapshot, 1f - step / 10f,
                )
                assertTrue(expand <= previous)
                previous = expand
            }
        }
    }

    @Test
    fun gesturesLockedWhileClosing() {
        // 关闭期全关手势，形变不被缩放手势干扰
        assertFalse(galleryZoomGestures(closing = true, resetting = false).zoom)
        assertFalse(galleryZoomGestures(closing = true, resetting = false).pan)
        // 双击复原期关平移、留缩放，捏合可打断还原动画
        assertTrue(galleryZoomGestures(closing = false, resetting = true).zoom)
        assertFalse(galleryZoomGestures(closing = false, resetting = true).pan)
        assertTrue(galleryZoomGestures(closing = false, resetting = false).zoom)
        assertTrue(galleryZoomGestures(closing = false, resetting = false).pan)
    }
}
