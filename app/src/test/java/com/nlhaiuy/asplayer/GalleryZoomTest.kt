package com.nlhaiuy.asplayer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import com.nlhaiuy.asplayer.ui.DOUBLE_TAP_ZOOM_FACTOR
import com.nlhaiuy.asplayer.ui.MAX_ZOOM_FACTOR
import com.nlhaiuy.asplayer.ui.doubleTapShouldReset
import com.nlhaiuy.asplayer.ui.galleryCloseOffset
import com.nlhaiuy.asplayer.ui.galleryCloseScale
import com.nlhaiuy.asplayer.ui.galleryZoomIsTransformed
import com.nlhaiuy.asplayer.ui.galleryViewerContentSize
import com.nlhaiuy.asplayer.ui.galleryZoomTranslation
import com.nlhaiuy.asplayer.ui.galleryCloseTargetOffset
import com.nlhaiuy.asplayer.ui.galleryCloseTargetUserZoom
import com.nlhaiuy.asplayer.ui.galleryDoubleTapFinalZoom
import com.nlhaiuy.asplayer.ui.galleryMaxZoomFactor
import com.nlhaiuy.asplayer.ui.galleryMorphScale
import com.nlhaiuy.asplayer.ui.galleryZoomCentroidForTargetOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 一张图缩放变换数学：Telephoto contentTransformation 换算到唯一
 * 图片节点、双击适配大小 2.5 倍、捏合上限 5 倍、放大直接关闭同一
 * 变换收到源缩略图。手势本体（捏合/惯性/橡皮筋）是 Telephoto 的。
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
    fun translationMatchesTelephotoMapping() {
        // 静止恒等：scale=1、offset=0 不平移
        assertEquals(
            Offset.Zero,
            galleryZoomTranslation(Offset.Zero, Offset(0f, 600f), 1f),
        )
        // 横图 fitted 左上 (0,600)、放大 2.5、Telephoto offset (-100,200)：
        // translation = offset + fittedTopLeft*1.5 = (-100, 1100)
        assertEquals(
            Offset(-100f, 1100f),
            galleryZoomTranslation(Offset(-100f, 200f), Offset(0f, 600f), 2.5f),
        )
        // 竖图 fitted 左上 (90,0)、放大 5、offset (-300,-400)：
        // translation = (-300+360, -400) = (60,-400)
        assertEquals(
            Offset(60f, -400f),
            galleryZoomTranslation(Offset(-300f, -400f), Offset(90f, 0f), 5f),
        )
        // 节点内点映射与 Telephoto 一致：fittedTopLeft+scale*q+translation
        // == scale*(fittedTopLeft+q)+offset
        val topLeft = Offset(0f, 600f)
        val offset = Offset(-100f, 200f)
        val scale = 2.5f
        val q = Offset(540f, 405f)
        val viaNode = topLeft + q * scale +
            galleryZoomTranslation(offset, topLeft, scale)
        val viaTelephoto = (topLeft + q) * scale + offset
        assertEquals(viaTelephoto.x, viaNode.x, 0.001f)
        assertEquals(viaTelephoto.y, viaNode.y, 0.001f)
        // 非法倍数按 1 处理
        assertEquals(
            Offset(10f, 20f),
            galleryZoomTranslation(Offset(10f, 20f), Offset(0f, 600f), Float.NaN),
        )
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
    fun transformedOnlyWhenZoomedOrPanned() {
        assertFalse(galleryZoomIsTransformed(1f, Offset.Zero))
        assertFalse(galleryZoomIsTransformed(1.01f, Offset(1f, -1f)))
        assertTrue(galleryZoomIsTransformed(2.5f, Offset.Zero))
        assertTrue(galleryZoomIsTransformed(0.8f, Offset.Zero))
        assertTrue(galleryZoomIsTransformed(1f, Offset(40f, 0f)))
        assertFalse(galleryZoomIsTransformed(Float.NaN, Offset.Zero))
    }

    @Test
    fun subSamplingZoomFactorsScaleByInitialScale() {
        // 大图：原图 4000 宽 fitted 1080，initialScale=0.27
        // 捏合上限 finalZoom=1.35（userZoom 恒 5），双击 finalZoom=0.675
        assertEquals(1.35f, galleryMaxZoomFactor(0.27f), 0.001f)
        assertEquals(0.675f, galleryDoubleTapFinalZoom(0.27f), 0.001f)
        // 小图：原图 400 宽 fitted 1080，initialScale=2.7
        assertEquals(13.5f, galleryMaxZoomFactor(2.7f), 0.001f)
        assertEquals(6.75f, galleryDoubleTapFinalZoom(2.7f), 0.001f)
        // 普通图 initialScale=1 退化原值
        assertEquals(5f, galleryMaxZoomFactor(1f), 0.001f)
        assertEquals(2.5f, galleryDoubleTapFinalZoom(1f), 0.001f)
    }

    @Test
    fun subSamplingCloseTargetInterpolatesToFitted() {
        val fittedTopLeft = Offset(0f, 600f)
        val snapshotOffset = Offset(-300f, -200f)
        assertEquals(5f, galleryCloseTargetUserZoom(5f, 1f), 0.001f)
        assertEquals(1f, galleryCloseTargetUserZoom(5f, 0f), 0.001f)
        assertEquals(3f, galleryCloseTargetUserZoom(5f, 0.5f), 0.001f)
        assertEquals(
            snapshotOffset,
            galleryCloseTargetOffset(snapshotOffset, fittedTopLeft, 1f),
        )
        assertEquals(
            fittedTopLeft,
            galleryCloseTargetOffset(snapshotOffset, fittedTopLeft, 0f),
        )
        assertEquals(
            Offset(-150f, 200f),
            galleryCloseTargetOffset(snapshotOffset, fittedTopLeft, 0.5f),
        )
    }

    @Test
    fun zoomCentroidLandsTargetOffset() {
        val currentOffset = Offset(-300f, -200f)
        val targetOffset = Offset(-150f, 200f)
        val ratio = 0.6f
        val centroid = galleryZoomCentroidForTargetOffset(
            currentOffset, targetOffset, ratio,
        )
        // offset' = c - r*(c-offset) 应恰为 targetOffset
        val landed = centroid - (centroid - currentOffset) * ratio
        assertEquals(targetOffset.x, landed.x, 0.001f)
        assertEquals(targetOffset.y, landed.y, 0.001f)
        // ratio=1 占位返回 targetOffset（靠 panBy 收尾）
        assertEquals(
            targetOffset,
            galleryZoomCentroidForTargetOffset(currentOffset, targetOffset, 1f),
        )
    }

    @Test
    fun viewerContentSizeIgnoresLookaheadTarget() {
        // 关闭首帧 scaleToBounds 用源方形格约束 lookahead 重测：
        // 内容报告尺寸必须仍是 fitted，否则放大画面先裁成方形
        val fitted = IntSize(1080, 810)
        assertEquals(
            fitted,
            galleryViewerContentSize(fitted, IntSize(312, 312)),
        )
        // 打开/稳态约束为 fitted 本身时不变
        assertEquals(fitted, galleryViewerContentSize(fitted, fitted))
        // 竖图 fitted、方形目标同理
        val portrait = IntSize(900, 2400)
        assertEquals(
            portrait,
            galleryViewerContentSize(portrait, IntSize(312, 312)),
        )
    }

    @Test
    fun morphScaleFirstMidLastFrame() {
        // 横图 fitted 1080x810、全屏 1080x2400、源格 312x312：
        // crop=max(312/1080,312/810)=0.385，首帧图片高=312 恰填源格
        val viewport = Size(1080f, 2400f)
        val fitted = Size(1080f, 810f)
        val source = Size(312f, 312f)
        fun animated(p: Float) = Size(
            source.width + (viewport.width - source.width) * p,
            source.height + (viewport.height - source.height) * p,
        )
        assertEquals(312f / 810f, galleryMorphScale(animated(0f), viewport, fitted, 0f), 0.001f)
        assertEquals(1f, galleryMorphScale(animated(1f), viewport, fitted, 1f), 0.001f)
        // 中途单调，裁剪矩形=animated(p) 本身（全屏到源格同步收）
        var previous = galleryMorphScale(animated(0f), viewport, fitted, 0f)
        for (step in 1..10) {
            val p = step / 10f
            val current = galleryMorphScale(animated(p), viewport, fitted, p)
            assertTrue(current >= previous && current <= 1f)
            previous = current
        }
        // 竖图 fitted 810x1080、源格 312：crop=312/810 同理
        val fittedPortrait = Size(810f, 1080f)
        assertEquals(
            312f / 810f,
            galleryMorphScale(source, viewport, fittedPortrait, 0f),
            0.001f,
        )
        assertEquals(1f, galleryMorphScale(viewport, viewport, fittedPortrait, 1f), 0.001f)
        // 封面宽源格 1080x810=fitted：crop=1，全程不缩放
        assertEquals(1f, galleryMorphScale(fitted, viewport, fitted, 0f), 0.001f)
    }
}
