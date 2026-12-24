package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.update.updatePercent
import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateNotifierTest {
    @Test
    fun percentClampsToRange() {
        assertEquals(0, updatePercent(0f))
        assertEquals(42, updatePercent(0.42f))
        assertEquals(100, updatePercent(1f))
        assertEquals(100, updatePercent(1.5f))
        assertEquals(0, updatePercent(-0.2f))
    }
}
