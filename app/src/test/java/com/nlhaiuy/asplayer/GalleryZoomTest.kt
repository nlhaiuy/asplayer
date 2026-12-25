package com.nlhaiuy.asplayer

import androidx.compose.ui.geometry.Offset
import com.nlhaiuy.asplayer.ui.DOUBLE_TAP_ZOOM_FACTOR
import com.nlhaiuy.asplayer.ui.MAX_RUBBER_BAND_ZOOM
import com.nlhaiuy.asplayer.ui.MAX_ZOOM_FACTOR
import com.nlhaiuy.asplayer.ui.MIN_RUBBER_BAND_ZOOM
import com.nlhaiuy.asplayer.ui.doubleTapShouldReset
import com.nlhaiuy.asplayer.ui.galleryCloseClipExpandPx
import com.nlhaiuy.asplayer.ui.galleryCloseOffset
import com.nlhaiuy.asplayer.ui.galleryCloseScale
import com.nlhaiuy.asplayer.ui.galleryZoomAnchoredOffset
import com.nlhaiuy.asplayer.ui.galleryZoomClampOffset
import com.nlhaiuy.asplayer.ui.galleryZoomDoubleTapOffset
import com.nlhaiuy.asplayer.ui.galleryZoomIsTransformed
import com.nlhaiuy.asplayer.ui.galleryZoomMaxOffset
import com.nlhaiuy.asplayer.ui.galleryZoomRubberBandOffset
import com.nlhaiuy.asplayer.ui.galleryZoomRubberBandScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 一张图缩放变换数学：双击适配大小 2.5 倍、捏合上限 5 倍、质心锚定、
 * 平移钳制/橡皮筋、放大直接关闭同一变换收到源缩略图。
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
    fun rubberBandScaleCompressesBeyondBounds() {
        assertEquals(1f, galleryZoomRubberBandScale(1f), 0.001f)
        assertEquals(2.5f, galleryZoomRubberBandScale(2.5f), 0.001f)
        assertEquals(5f, galleryZoomRubberBandScale(5f), 0.001f)
        // 界外只显示 35% 并封顶
        assertEquals(5.35f, galleryZoomRubberBandScale(6f), 0.001f)
        assertEquals(MAX_RUBBER_BAND_ZOOM, galleryZoomRubberBandScale(20f), 0.001f)
        assertEquals(0.825f, galleryZoomRubberBandScale(0.5f), 0.001f)
        assertEquals(MIN_RUBBER_BAND_ZOOM, galleryZoomRubberBandScale(0.1f), 0.001f)
        assertEquals(1f, galleryZoomRubberBandScale(Float.NaN), 0.001f)
    }

    @Test
    fun maxOffsetAlignsImageEdgeWithScreenEdge() {
        // 横图 fitted 1080x810、视口 1080x2400：2.5 倍后横向可平移
        // (2700-1080)/2=810，纵向内容 2025<2400 不许平移
        val max = galleryZoomMaxOffset(2.5f, 1080f, 810f, 1080f, 2400f)
        assertEquals(810f, max.x, 0.001f)
        assertEquals(0f, max.y, 0.001f)
        // 竖图 fitted 900x2400、5 倍：两轴都可平移
        val tall = galleryZoomMaxOffset(5f, 900f, 2400f, 1080f, 2400f)
        assertEquals(1710f, tall.x, 0.001f)
        assertEquals(4800f, tall.y, 0.001f)
        // 未放大不许平移
        assertEquals(
            Offset.Zero,
            galleryZoomMaxOffset(1f, 1080f, 810f, 1080f, 2400f),
        )
    }

    @Test
    fun clampAndRubberBandOffset() {
        val clamped = galleryZoomClampOffset(
            Offset(1000f, -100f), 2.5f, 1080f, 810f, 1080f, 2400f,
        )
        assertEquals(810f, clamped.x, 0.001f)
        assertEquals(0f, clamped.y, 0.001f)
        // 界外 190px 只显示 35%：810+66.5
        val rubber = galleryZoomRubberBandOffset(
            Offset(1000f, 0f), 2.5f, 1080f, 810f, 1080f, 2400f,
        )
        assertEquals(876.5f, rubber.x, 0.001f)
        assertEquals(0f, rubber.y, 0.001f)
    }

    @Test
    fun anchoredOffsetKeepsCentroidPointStill() {
        // 质心在中心右 200px、未平移，1→2.5 倍：锚定平移 -300，
        // 质心下图片点缩放前后屏幕位置不变
        val offset = galleryZoomAnchoredOffset(
            centroid = Offset(200f, 0f),
            pan = Offset.Zero,
            oldScale = 1f,
            newScale = 2.5f,
            oldOffset = Offset.Zero,
        )
        assertEquals(-300f, offset.x, 0.001f)
        assertEquals(0f, offset.y, 0.001f)
        // 带 pan：质心从 180 移到 200，倍数不变则平移跟随 pan
        val panned = galleryZoomAnchoredOffset(
            centroid = Offset(200f, 50f),
            pan = Offset(20f, 50f),
            oldScale = 2f,
            newScale = 2f,
            oldOffset = Offset(10f, 0f),
        )
        assertEquals(30f, panned.x, 0.001f)
        assertEquals(50f, panned.y, 0.001f)
    }

    @Test
    fun doubleTapOffsetAnchorsAndClamps() {
        // 点右边缘放大：锚定平移 -810 恰为钳制上限
        val edge = galleryZoomDoubleTapOffset(
            tap = Offset(540f, 0f),
            currentScale = 1f,
            targetScale = 2.5f,
            currentOffset = Offset.Zero,
            contentWidth = 1080f, contentHeight = 810f,
            viewportWidth = 1080f, viewportHeight = 2400f,
        )
        assertEquals(-810f, edge.x, 0.001f)
        // 点中心放大不平移
        val center = galleryZoomDoubleTapOffset(
            tap = Offset.Zero,
            currentScale = 1f,
            targetScale = 2.5f,
            currentOffset = Offset.Zero,
            contentWidth = 1080f, contentHeight = 810f,
            viewportWidth = 1080f, viewportHeight = 2400f,
        )
        assertEquals(Offset.Zero, center)
    }

    @Test
    fun closeTransformStartAndLanding() {
        // 不同倍数/平移：起帧（progress=1）与放大显示一致，
        // 落帧（progress=0）倍数 1、平移 0，即源缩略图几何
        for ((scale, offset) in listOf(
            2.5f to Offset.Zero,
            5f to Offset(-420f, 260f),
            1.4f to Offset(180f, -90f),
            0.8f to Offset(30f, 45f),
        )) {
            assertEquals(scale, galleryCloseScale(scale, 1f), 0.001f)
            assertEquals(offset, galleryCloseOffset(offset, 1f))
            assertEquals(1f, galleryCloseScale(scale, 0f), 0.001f)
            assertEquals(Offset.Zero, galleryCloseOffset(offset, 0f))
            var previous = galleryCloseScale(scale, 1f)
            for (step in 1..10) {
                val progress = 1f - step / 10f
                val current = galleryCloseScale(scale, progress)
                if (scale >= 1f) {
                    assertTrue(current <= previous && current >= 1f)
                } else {
                    assertTrue(current >= previous && current <= 1f)
                }
                previous = current
            }
        }
    }

    @Test
    fun closeClipExpandCoversOverflowAndLandsOnSource() {
        val scale = 2.5f
        val offset = Offset(-200f, 100f)
        for ((width, height) in listOf(
            360f to 270f,
            312f to 312f,
            340f to 340f,
            270f to 480f,
        )) {
            val startExpand = galleryCloseClipExpandPx(width, height, scale, offset, 1f)
            val overflowX = width * (2.5f - 1f) / 2f + 200f
            val overflowY = height * (2.5f - 1f) / 2f + 100f
            assertEquals(maxOf(overflowX, overflowY), startExpand, 0.001f)
            assertEquals(
                0f,
                galleryCloseClipExpandPx(width, height, scale, offset, 0f),
                0.001f,
            )
            var previous = startExpand
            for (step in 1..10) {
                val expand = galleryCloseClipExpandPx(
                    width, height, scale, offset, 1f - step / 10f,
                )
                assertTrue(expand <= previous)
                previous = expand
            }
        }
    }

    @Test
    fun transformedOnlyWhenZoomedOrPanned() {
        assertFalse(galleryZoomIsTransformed(1f, Offset.Zero))
        assertFalse(galleryZoomIsTransformed(1.01f, Offset(1f, -1f)))
        assertTrue(galleryZoomIsTransformed(2.5f, Offset.Zero))
        assertTrue(galleryZoomIsTransformed(0.8f, Offset.Zero))
        assertTrue(galleryZoomIsTransformed(1f, Offset(40f, 0f)))
        assertFalse(galleryZoomIsTransformed(Float.NaN, Offset.Zero))
    }
}
