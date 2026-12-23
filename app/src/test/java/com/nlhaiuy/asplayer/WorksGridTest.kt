package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.GridFooter
import com.nlhaiuy.asplayer.ui.ListLoad
import com.nlhaiuy.asplayer.ui.anchorIndexOf
import com.nlhaiuy.asplayer.ui.gridFooterOf
import com.nlhaiuy.asplayer.ui.memberListRefreshing
import com.nlhaiuy.asplayer.ui.gridItemOf
import com.nlhaiuy.asplayer.ui.gridKeyOf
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

    @Test fun keyFallsBackWhenListShrankAfterContentWasBuilt() {
        val live = mutableListOf("a", "b")
        val key: (Int) -> Any = { live[it] }
        assertEquals("a", gridKeyOf(0, key))
        live.clear()
        assertEquals("stale:0", gridKeyOf(0, key))
        // 备用 key 按下标区分，不会重复
        assertEquals("stale:1", gridKeyOf(1, key))
    }

    @Test fun anchorFollowsWorkWhenInsertedAbove() {
        // 表头插入一部：锚点下标 +1，界面按新下标对齐，画面不动
        assertEquals(3, anchorIndexOf(listOf(9L, 1L, 2L, 3L), 3L))
    }

    @Test fun anchorFollowsWorkWhenRemovedAbove() {
        assertEquals(1, anchorIndexOf(listOf(2L, 3L), 3L))
    }

    @Test fun anchorGoneOrMissingDoesNotMove() {
        // 锚点本身被移除 / 上一份为空：不锚定，下一张自然顶上
        assertEquals(-1, anchorIndexOf(listOf(1L, 2L), 3L))
        assertEquals(-1, anchorIndexOf(listOf(1L, 2L), null))
    }

    @Test fun memberListNotLoadedYetCountsAsRefreshing() {
        // 第一份还没读到：按刷新中显示走首次加载，不挂空网格钳滚动索引到顶部
        assertTrue(memberListRefreshing(worksLoaded = false, syncRefreshing = false))
        assertTrue(memberListRefreshing(worksLoaded = true, syncRefreshing = true))
        assertFalse(memberListRefreshing(worksLoaded = true, syncRefreshing = false))
    }

    @Test fun itemIsNullWhenOutOfRange() {
        val live = mutableListOf("a")
        val at: (Int) -> String? = { live[it] }
        assertEquals("a", gridItemOf(0, at))
        live.clear()
        assertEquals(null, gridItemOf(0, at))
    }
}
