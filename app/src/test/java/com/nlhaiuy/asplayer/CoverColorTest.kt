package com.nlhaiuy.asplayer

import androidx.compose.ui.graphics.toArgb
import com.nlhaiuy.asplayer.ui.CoverSchemeStyle
import com.nlhaiuy.asplayer.ui.coverColorScheme
import com.nlhaiuy.asplayer.ui.coverSchemeStyle
import com.nlhaiuy.asplayer.ui.coverSeedFromPixels
import com.nlhaiuy.asplayer.ui.lerpColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 封面取色：Sona 管线（Celebi 量化 + Score 选种子 + chroma 自适应 style）+ SPEC_2025 规格。
 * 守种子选择、style 阈值、无可用色回退与 scheme 映射。
 */
class CoverColorTest {

    private fun pixels(argb: Int, count: Int) = IntArray(count) { argb }

    @Test
    fun seedPicksDominantColorfulHue() {
        // 大面积绿色 + 少量红色细节：种子应落在绿色色相（Sona 注释的同例）
        val green = 0xFF2E7D32.toInt()
        val red = 0xFFC62828.toInt()
        val seed = coverSeedFromPixels(pixels(green, 900) + pixels(red, 100))
        assertNotNull(seed)
        val hue = com.materialkolor.hct.Hct.fromInt(seed!!).hue
        assertTrue("种子色相 $hue 应在绿色区", hue in 120.0..180.0)
    }

    @Test
    fun seedNullWhenNoUsableColor() {
        // 纯黑/纯白被 Score filter 掉，无可用种子 → null 回退壁纸动态色
        assertNull(coverSeedFromPixels(pixels(0xFF000000.toInt(), 256)))
        assertNull(coverSeedFromPixels(pixels(0xFFFFFFFF.toInt(), 256)))
        assertNull(coverSeedFromPixels(IntArray(0)))
    }

    @Test
    fun styleAdaptsToChroma() {
        // 阈值来自 Sona：<4 Monochrome、<12 Neutral、其余 TonalSpot
        assertEquals(CoverSchemeStyle.MONOCHROME, coverSchemeStyle(0.0))
        assertEquals(CoverSchemeStyle.MONOCHROME, coverSchemeStyle(3.9))
        assertEquals(CoverSchemeStyle.NEUTRAL, coverSchemeStyle(4.0))
        assertEquals(CoverSchemeStyle.NEUTRAL, coverSchemeStyle(11.9))
        assertEquals(CoverSchemeStyle.TONAL_SPOT, coverSchemeStyle(12.0))
        assertEquals(CoverSchemeStyle.TONAL_SPOT, coverSchemeStyle(60.0))
    }

    @Test
    fun schemeLightDarkDifferAndFollowSeedHue() {
        val seed = 0xFF2E7D32.toInt()
        val light = coverColorScheme(seed, dark = false)
        val dark = coverColorScheme(seed, dark = true)
        assertNotEquals(light.primary, dark.primary)
        assertNotEquals(light.surface, dark.surface)
        // primary 色相跟种子走（绿色区），不是默认紫
        val hue = com.materialkolor.hct.Hct.fromInt(
            light.primary.toArgb(),
        ).hue
        assertTrue("primary 色相 $hue 应在绿色区", hue in 100.0..200.0)
    }

    @Test
    fun graySeedGivesCalmScheme() {
        // 近灰种子走 Monochrome/Neutral，不被硬拉饱和：primary chroma 应很低
        val scheme = coverColorScheme(0xFF808080.toInt(), dark = false)
        val chroma = com.materialkolor.hct.Hct.fromInt(
            scheme.primary.toArgb(),
        ).chroma
        assertTrue("灰种子 primary chroma $chroma 应低", chroma < 20.0)
    }

    @Test
    fun lerpEndpoints() {
        val a = coverColorScheme(0xFF2E7D32.toInt(), dark = false)
        val b = coverColorScheme(0xFF6A1B9A.toInt(), dark = false)
        assertEquals(a, lerpColorScheme(a, b, 0f))
        assertEquals(b, lerpColorScheme(a, b, 1f))
        val mid = lerpColorScheme(a, b, 0.5f)
        assertNotEquals(a.primary, mid.primary)
        assertNotEquals(b.primary, mid.primary)
    }
}
