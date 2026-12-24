package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.UiText
import com.nlhaiuy.asplayer.ui.scanSummary
import org.junit.Assert.assertEquals
import org.junit.Test

/** 下拉重新扫描后的提示：总数加新增/移除，没变化明说。 */
class ScanSummaryTest {
    @Test
    fun unchangedSaysNoChange() {
        val tracks = setOf("a", "b", "c")
        assertEquals(
            UiText.Join(listOf(
                UiText.Res(R.string.library_change_4, listOf(2, 3)),
                UiText.Res(R.string.library_change_1),
            )),
            scanSummary(2, tracks, tracks),
        )
    }

    @Test
    fun addedAndRemovedAreCounted() {
        val before = setOf("a", "b", "c")
        val now = setOf("b", "c", "d", "e")
        assertEquals(
            UiText.Join(listOf(
                UiText.Res(R.string.library_change_4, listOf(2, 4)),
                UiText.Join(listOf(
                    UiText.Res(R.string.library_change_2, listOf(2)),
                    UiText.Raw("，"),
                    UiText.Res(R.string.library_change_3, listOf(1)),
                )),
            )),
            scanSummary(2, before, now),
        )
    }

    @Test
    fun onlyAddedOrOnlyRemoved() {
        assertEquals(
            UiText.Join(listOf(
                UiText.Res(R.string.library_change_4, listOf(1, 2)),
                UiText.Join(listOf(UiText.Res(R.string.library_change_2, listOf(1)))),
            )),
            scanSummary(1, setOf("a"), setOf("a", "b")),
        )
        assertEquals(
            UiText.Join(listOf(
                UiText.Res(R.string.library_change_4, listOf(0, 0)),
                UiText.Join(listOf(UiText.Res(R.string.library_change_3, listOf(1)))),
            )),
            scanSummary(0, setOf("a"), emptySet()),
        )
    }
}
