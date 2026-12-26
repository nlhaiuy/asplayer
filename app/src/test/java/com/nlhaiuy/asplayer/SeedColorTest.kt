package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.data.RADIX_SEED_COLORS
import com.nlhaiuy.asplayer.data.migrateSeedColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 种子色板定案 Radix 十四色：旧存档色按 RGB 距离映射到最接近的 Radix 色。 */
class SeedColorTest {

    @Test fun radixColorsUnchanged() {
        RADIX_SEED_COLORS.forEach { assertEquals(it, migrateSeedColor(it)) }
        assertEquals(14, RADIX_SEED_COLORS.size)
    }

    @Test fun legacyColorsMapToNearestRadix() {
        // 旧 Material 800 紫 → Radix Violet；蓝 → Indigo
        assertEquals(0xFF6E56CF.toInt(), migrateSeedColor(0xFF6750A4.toInt()))
        assertEquals(0xFF3E63DD.toInt(), migrateSeedColor(0xFF1565C0.toInt()))
        // 500 档旧值同样映射进 Radix 集
        assertEquals(0xFF8E4EC6.toInt(), migrateSeedColor(0xFF9C27B0.toInt()))
        assertEquals(0xFF0090FF.toInt(), migrateSeedColor(0xFF2196F3.toInt()))
        // 旧 Amber 值 FFB224（非官方 step 9）映射到修正后的 FFC53D
        assertEquals(0xFFFFC53D.toInt(), migrateSeedColor(0xFFFFB224.toInt()))
        // 任意未知色也落进 Radix 集，选中态不丢
        assertTrue(migrateSeedColor(0xFF123456.toInt()) in RADIX_SEED_COLORS)
    }
}
