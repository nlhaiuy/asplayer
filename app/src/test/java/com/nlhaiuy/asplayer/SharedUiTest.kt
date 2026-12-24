package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.ShortcutShapes
import com.nlhaiuy.asplayer.ui.pagerSyncTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 共享 UI 收拢回归：页签 Pager 同步判定与快捷卡片形状单一来源。 */
class SharedUiTest {
    @Test
    fun pagerSyncsToExternalSelection() {
        assertEquals(2, pagerSyncTarget(selected = 2, current = 0, pageCount = 4, scrolling = false, enabled = true))
    }

    @Test
    fun pagerDoesNotFightGestureOrDisabledSurface() {
        assertNull(pagerSyncTarget(selected = 2, current = 0, pageCount = 4, scrolling = true, enabled = true))
        assertNull(pagerSyncTarget(selected = 2, current = 0, pageCount = 4, scrolling = false, enabled = false))
    }

    @Test
    fun pagerSyncIgnoresSamePageAndOutOfRange() {
        assertNull(pagerSyncTarget(selected = 1, current = 1, pageCount = 4, scrolling = false, enabled = true))
        assertNull(pagerSyncTarget(selected = -1, current = 0, pageCount = 4, scrolling = false, enabled = true))
        assertNull(pagerSyncTarget(selected = 4, current = 0, pageCount = 4, scrolling = false, enabled = true))
    }

    @Test
    fun shortcutShapesAreFourDistinct() {
        // 收藏与进度有意共用 Square（favoritesTile 用 ShortcutShapes.progress），全应用四形
        val shapes = listOf(
            ShortcutShapes.discover, ShortcutShapes.progress,
            ShortcutShapes.list, ShortcutShapes.history,
        )
        assertEquals(4, shapes.distinct().size)
    }
}
