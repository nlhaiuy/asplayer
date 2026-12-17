package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.SourceMenuState
import com.nlhaiuy.asplayer.ui.sourceIndexAt
import com.nlhaiuy.asplayer.ui.sourceMenuHeightPx
import com.nlhaiuy.asplayer.ui.sourceMenuItems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class SourceMenuTest {
    private val item = 64f
    private val bar = 64f
    private val full = 10_000f

    private fun at(y: Float, heading: Float = 0f, count: Int = 3, revealed: Float = full) =
        sourceIndexAt(y, heading, item, bar, count, revealed)

    @Test fun fingerOnTheTitleRowSelectsNothing() {
        assertNull(at(0f))
        assertNull(at(bar - 1f))
    }

    @Test fun eachItemOwnsItsBand() {
        assertEquals(0, at(bar + 1f))
        assertEquals(0, at(bar + item - 1f))
        assertEquals(1, at(bar + item))
        assertEquals(2, at(bar + 2 * item + 10f))
    }

    @Test fun belowTheLastItemSelectsNothing() {
        assertNull(at(bar + 3 * item))
        assertNull(at(bar + 3 * item + 500f))
    }

    @Test fun headingMovesTheHighlightAheadOfTheFinger() {
        val y = bar + item - 10f
        assertEquals(1, at(y, heading = 1f))
        assertEquals(0, at(y, heading = -1f))
    }

    @Test fun movingBackTowardTheTitleLeavesTheFirstItemEarly() {
        assertNull(at(bar + 10f, heading = -1f))
        assertEquals(0, at(bar + 10f, heading = 1f))
    }

    @Test fun itemsNotRevealedYetCannotBePicked() {
        assertNull(at(bar + 1f, revealed = 0f))
        assertNull(at(bar + 1f, revealed = item / 4f - 1f))
        assertEquals(0, at(bar + 1f, revealed = item / 4f))
        // 第二项要露出它的上四分之一
        assertNull(at(bar + item + 1f, revealed = item + item / 4f - 1f))
        assertEquals(1, at(bar + item + 1f, revealed = item + item / 4f))
    }

    @Test fun degenerateSizesSelectNothing() {
        assertNull(sourceIndexAt(100f, 1f, 0f, bar, 3, full))
        assertNull(sourceIndexAt(100f, 1f, item, bar, 0, full))
    }

    @Test fun menuHeightIsItemsPlusBottomPadding() {
        assertEquals(200f, sourceMenuHeightPx(3, item, 8f), 0f)
    }

    @Test fun closeCollapsesAndClearsTheHighlight() {
        val menu = SourceMenuState()
        menu.expanded = true
        menu.hovered = 1
        menu.close()
        assertFalse(menu.expanded)
        assertNull(menu.hovered)
    }

    @Test fun itemsFollowLiveWhileExpanded() {
        assertEquals(listOf("b", "c"), sourceMenuItems(true, listOf("b", "c"), listOf("a", "c")))
    }

    @Test fun itemsStayFrozenWhileCollapsing() {
        // 松手选了 a：当前分区变了，live 已经是别的列表，收起动画里仍显示展开时的那份
        assertEquals(listOf("a", "c"), sourceMenuItems(false, listOf("b", "c"), listOf("a", "c")))
    }

    @Test fun firstCompositionWithNothingRememberedUsesLive() {
        assertEquals(listOf("b", "c"), sourceMenuItems(false, listOf("b", "c"), null))
    }
}
