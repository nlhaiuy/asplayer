package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.googlePhotosDoubleTapZoomFactor
import org.junit.Assert.assertEquals
import org.junit.Test

/** Google Photos 双击目标倍数：放大到填满屏幕，下限 2 倍、上限 5 倍。 */
class GalleryZoomTest {
    // 竖屏手机视口宽高比约 0.45
    private val portraitViewport = 0.45f

    @Test
    fun squareImageFillsHeight() {
        // 方图 Fit 时宽铺满、高只占约 45%，填满倍数约 2.22
        assertEquals(2.222f, googlePhotosDoubleTapZoomFactor(portraitViewport, 1f), 0.01f)
    }

    @Test
    fun landscapeImageFillsHeight() {
        // 16:9 横图填满倍数约 3.95
        assertEquals(3.951f, googlePhotosDoubleTapZoomFactor(portraitViewport, 16f / 9f), 0.01f)
    }

    @Test
    fun portraitImageUsesFloor() {
        // 3:4 竖图填满倍数约 1.67，小于下限，取 2 倍
        assertEquals(2f, googlePhotosDoubleTapZoomFactor(portraitViewport, 3f / 4f), 0.001f)
        // 与屏幕同比例时填满倍数为 1，同样取下限 2 倍
        assertEquals(2f, googlePhotosDoubleTapZoomFactor(portraitViewport, portraitViewport), 0.001f)
    }

    @Test
    fun extremeAspectClampedToMax() {
        // 超宽图填满倍数远超 5，钳制到捏合上限
        assertEquals(5f, googlePhotosDoubleTapZoomFactor(portraitViewport, 4f), 0.001f)
    }

    @Test
    fun invalidAspectFallsBack() {
        assertEquals(2f, googlePhotosDoubleTapZoomFactor(0f, 1f), 0.001f)
        assertEquals(2f, googlePhotosDoubleTapZoomFactor(portraitViewport, Float.NaN), 0.001f)
    }
}
