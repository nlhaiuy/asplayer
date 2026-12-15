package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.scanSummary
import org.junit.Assert.assertEquals
import org.junit.Test

/** 下拉重新扫描后的提示：总数加新增/移除，没变化明说。 */
class ScanSummaryTest {
    @Test
    fun unchangedSaysNoChange() {
        val tracks = setOf("a", "b", "c")
        assertEquals("已重新扫描：2 部作品、3 首曲目，没有变化", scanSummary(2, tracks, tracks))
    }

    @Test
    fun addedAndRemovedAreCounted() {
        val before = setOf("a", "b", "c")
        val now = setOf("b", "c", "d", "e")
        assertEquals("已重新扫描：2 部作品、4 首曲目，新增 2 首，移除 1 首", scanSummary(2, before, now))
    }

    @Test
    fun onlyAddedOrOnlyRemoved() {
        assertEquals("已重新扫描：1 部作品、2 首曲目，新增 1 首", scanSummary(1, setOf("a"), setOf("a", "b")))
        assertEquals("已重新扫描：0 部作品、0 首曲目，移除 1 首", scanSummary(0, setOf("a"), emptySet()))
    }
}
