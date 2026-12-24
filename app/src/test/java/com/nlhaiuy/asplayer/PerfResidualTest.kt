package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.largeImageDecodePx
import com.nlhaiuy.asplayer.ui.quantizeSliderValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 性能残余第一批（Perfetto 实证两项）纯逻辑回归：
 * 滑块无障碍值量化（整秒步长）与大图统一解码框（详情封面/看图同尺寸）。
 */
class PerfResidualTest {

    @Test
    fun quantizeNoStepKeepsExact() {
        assertEquals(0.1234f, quantizeSliderValue(0.1234f, 0f), 0f)
        assertEquals(0.1234f, quantizeSliderValue(0.1234f, -1f), 0f)
    }

    @Test
    fun quantizeFloorsToStep() {
        // 整秒步长：60 秒曲目步长 1/60，30.9 秒处量化到 30 秒
        val step = 1000f / 60_000f
        assertEquals(0.5f, quantizeSliderValue(30_900f / 60_000f, step), 1e-6f)
        assertEquals(0.12f, quantizeSliderValue(0.1234f, 0.01f), 1e-6f)
        assertEquals(0f, quantizeSliderValue(0.0009f, 0.001f), 0f)
    }

    @Test
    fun quantizeEndsAndDegenerate() {
        assertEquals(1f, quantizeSliderValue(1f, 1000f / 61_000f), 0f)
        assertEquals(1f, quantizeSliderValue(1.5f, 0.01f), 0f)
        assertEquals(0f, quantizeSliderValue(-0.5f, 0.01f), 0f)
        assertTrue(quantizeSliderValue(Float.NaN, 0.01f).isNaN())
    }

    @Test
    fun largeImageDecodePortraitIsScreenBox() {
        // 竖屏 411x915dp、密度 3：宽=屏宽，高=屏高（> 屏宽×3/4）
        assertEquals(1233 to 2745, largeImageDecodePx(411, 915, 3f))
    }

    @Test
    fun largeImageDecodeLandscapeCoversDetailHeight() {
        // 横屏 915x411dp、密度 3：高取屏宽×3/4=686.25dp（详情封面高上限），
        // 不低于详情与看图任一显示框
        assertEquals(2745 to 2059, largeImageDecodePx(915, 411, 3f))
    }

    @Test
    fun largeImageDecodeDegenerate() {
        assertEquals(1 to 1, largeImageDecodePx(0, 0, 3f))
    }
}
