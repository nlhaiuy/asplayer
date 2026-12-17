package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.GridFooter
import com.nlhaiuy.asplayer.ui.ListLoad
import com.nlhaiuy.asplayer.ui.gridFooterOf
import com.nlhaiuy.asplayer.ui.gridItemOf
import com.nlhaiuy.asplayer.ui.gridKeyOf
import com.nlhaiuy.asplayer.ui.shouldRecordScroll
import com.nlhaiuy.asplayer.ui.shouldRestoreScroll
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorksGridTest {
    @Test fun footerErrorWinsOverEverything() {
        assertEquals(GridFooter.Error, gridFooterOf(true, ListLoad.Append, true, true))
    }

    @Test fun footerNoticeWinsOverError() {
        assertEquals(GridFooter.Notice, gridFooterOf(true, ListLoad.Append, true, true, notice = true))
    }

    @Test fun footerShowsSingleIndicatorWhileAppending() {
        assertEquals(GridFooter.Loading, gridFooterOf(false, ListLoad.Append, false, true))
    }

    @Test fun footerShowsTotalOnlyAtEndAndWhenEnabled() {
        assertEquals(GridFooter.Total, gridFooterOf(false, ListLoad.None, true, true))
        assertEquals(GridFooter.None, gridFooterOf(false, ListLoad.None, true, false))
        assertEquals(GridFooter.None, gridFooterOf(false, ListLoad.None, false, true))
    }

    @Test fun recordsScrollOnlyWithItemsAndNotWhileRefreshing() {
        assertTrue(shouldRecordScroll(5, false))
        assertFalse(shouldRecordScroll(0, false))
        assertFalse(shouldRecordScroll(5, true))
    }

    @Test fun restoresOnlyWhenClampedToTopAndEnoughItems() {
        assertTrue(shouldRestoreScroll(count = 20, savedIndex = 8, firstVisibleIndex = 0))
        assertFalse(shouldRestoreScroll(count = 20, savedIndex = 0, firstVisibleIndex = 0))
        assertFalse(shouldRestoreScroll(count = 5, savedIndex = 8, firstVisibleIndex = 0))
        assertFalse(shouldRestoreScroll(count = 20, savedIndex = 8, firstVisibleIndex = 3))
    }

    @Test fun keyFallsBackWhenListShrankAfterContentWasBuilt() {
        val live = mutableListOf("a", "b")
        val key: (Int) -> Any = { live[it] }
        assertEquals("a", gridKeyOf(0, key))
        live.clear()
        assertEquals("stale:0", gridKeyOf(0, key))
        // 备用 key 按下标区分，不会重复
        assertEquals("stale:1", gridKeyOf(1, key))
    }

    @Test fun itemIsNullWhenOutOfRange() {
        val live = mutableListOf("a")
        val at: (Int) -> String? = { live[it] }
        assertEquals("a", gridItemOf(0, at))
        live.clear()
        assertEquals(null, gridItemOf(0, at))
    }
}
