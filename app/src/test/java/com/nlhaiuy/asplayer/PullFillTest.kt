package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.contentFitsViewport
import com.nlhaiuy.asplayer.ui.pullFillExtraPx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 内容比视口短时补底部空白，让列表刚好能滚一点；滚得动的、空的列表不补。 */
class PullFillTest {
    @Test
    fun shortListIsPaddedToViewportPlusSlack() {
        // 视口 2000，底部内边距 150，两行内容到 600：补 2000-150-600 再加 1dp(3px)
        assertEquals(1253, pullFillExtraPx(2000, 150, totalItems = 2, visibleItems = 2, contentEndPx = 600, slackPx = 3))
    }

    @Test
    fun scrollableListIsLeftAlone() {
        // 10 个条目只露出 6 个：本来就能滚
        assertEquals(0, pullFillExtraPx(2000, 150, totalItems = 10, visibleItems = 6, contentEndPx = 1990, slackPx = 3))
    }

    @Test
    fun emptyListIsHandledByPlaceholder() {
        assertEquals(0, pullFillExtraPx(2000, 150, totalItems = 0, visibleItems = 0, contentEndPx = 0, slackPx = 3))
    }

    @Test
    fun fitsViewportOnlyWhenAllVisibleAndEndInside() {
        // 全部可见、末端加底部内边距没超出视口：装得下
        assertTrue(contentFitsViewport(viewportPx = 2000, baseBottomPx = 150, totalItems = 3, visibleItems = 3, contentEndPx = 600))
        // 刚好撑满也算装得下
        assertTrue(contentFitsViewport(viewportPx = 2000, baseBottomPx = 150, totalItems = 3, visibleItems = 3, contentEndPx = 1850))
        // 末端超出：装不下，本来就能滚
        assertFalse(contentFitsViewport(viewportPx = 2000, baseBottomPx = 150, totalItems = 3, visibleItems = 3, contentEndPx = 1900))
        // 条目没全露出：装不下
        assertFalse(contentFitsViewport(viewportPx = 2000, baseBottomPx = 150, totalItems = 10, visibleItems = 6, contentEndPx = 600))
        // 空列表不算
        assertFalse(contentFitsViewport(viewportPx = 2000, baseBottomPx = 150, totalItems = 0, visibleItems = 0, contentEndPx = 0))
    }

    @Test
    fun exactlyFullStillGetsSlack() {
        // 全部可见且刚好撑满（或略超）：不再补空白，但仍多 1dp，保证可滚
        assertEquals(3, pullFillExtraPx(2000, 150, totalItems = 4, visibleItems = 4, contentEndPx = 1850, slackPx = 3))
        assertEquals(3, pullFillExtraPx(2000, 150, totalItems = 4, visibleItems = 4, contentEndPx = 1900, slackPx = 3))
    }
}
