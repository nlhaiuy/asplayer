package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.data.migrateSeedColor
import org.junit.Assert.assertEquals
import org.junit.Test

/** 种子色板回退 800 档：v2.0.895–898 存下的 500 值读时映射回同色系 800，其余原样。 */
class SeedColorTest {

    @Test fun stored500MapsBackTo800() {
        assertEquals(0xFF6750A4.toInt(), migrateSeedColor(0xFF9C27B0.toInt()))
        assertEquals(0xFF1565C0.toInt(), migrateSeedColor(0xFF2196F3.toInt()))
        assertEquals(0xFF00838F.toInt(), migrateSeedColor(0xFF00BCD4.toInt()))
        assertEquals(0xFF2E7D32.toInt(), migrateSeedColor(0xFF4CAF50.toInt()))
        assertEquals(0xFFE65100.toInt(), migrateSeedColor(0xFFFF9800.toInt()))
        assertEquals(0xFFC62828.toInt(), migrateSeedColor(0xFFF44336.toInt()))
        assertEquals(0xFFAD1457.toInt(), migrateSeedColor(0xFFE91E63.toInt()))
        assertEquals(0xFF546E7A.toInt(), migrateSeedColor(0xFF607D8B.toInt()))
    }

    @Test fun stored800AndUnknownUnchanged() {
        assertEquals(0xFF6750A4.toInt(), migrateSeedColor(0xFF6750A4.toInt()))
        assertEquals(0xFF123456.toInt(), migrateSeedColor(0xFF123456.toInt()))
    }
}
