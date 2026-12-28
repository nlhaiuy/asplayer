package com.nlhaiuy.asplayer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import com.nlhaiuy.asplayer.ui.DOUBLE_TAP_ZOOM_FACTOR
import com.nlhaiuy.asplayer.ui.MAX_ZOOM_FACTOR
import com.nlhaiuy.asplayer.ui.doubleTapShouldReset
import com.nlhaiuy.asplayer.ui.galleryViewerContentSize
import com.nlhaiuy.asplayer.ui.galleryZoomTranslation
import com.nlhaiuy.asplayer.ui.galleryDoubleTapFinalZoom
import com.nlhaiuy.asplayer.ui.galleryMaxZoomFactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 一张图缩放变换数学：Telephoto contentTransformation 换算到唯一
 * 图片节点、双击适配大小 2.5 倍、捏合上限 5 倍。手势本体
 * （捏合/惯性/橡皮筋）是 Telephoto 的。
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
    fun viewerContentSizeIgnoresLookaheadTarget() {
        // lookahead 用源方形格约束重测：内容报告尺寸必须仍是 fitted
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

}
