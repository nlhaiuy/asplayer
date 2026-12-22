package com.nlhaiuy.asplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class MarksUpdateTest {
    @Test fun progressCountsAdjustInPlace() {
        val counts = mapOf("marked" to 3, "listening" to 2)
        assertEquals(mapOf("marked" to 2, "listening" to 3),
            progressCountsAfter(counts, "marked", "listening"))
        assertEquals(mapOf("marked" to 4, "listening" to 2),
            progressCountsAfter(counts, null, "marked"))
        assertEquals(mapOf("marked" to 2, "listening" to 2),
            progressCountsAfter(counts, "marked", null))
    }

    @Test fun progressCountsUnknownTierNotInvented() {
        val counts = mapOf("marked" to 3)
        assertEquals(counts, progressCountsAfter(counts, "marked", "marked"))
        assertEquals(mapOf("marked" to 2), progressCountsAfter(counts, "marked", "listening"))
        assertEquals(emptyMap<String, Int>(), progressCountsAfter(emptyMap(), null, "marked"))
    }
}
