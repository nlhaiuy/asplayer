package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.emptyFillContentPx
import org.junit.Assert.assertEquals
import org.junit.Test

/** 空状态占位项的高度：视口去掉内容边距，不会为负。 */
class EmptyFillTest {
    @Test
    fun contentIsViewportMinusPadding() {
        // 视口 2000px，上边距 48px，下边距 180px（悬浮播放条避让加 16dp）
        assertEquals(1772, emptyFillContentPx(2000, 48, 180))
        assertEquals(2000, emptyFillContentPx(2000, 0, 0))
    }

    @Test
    fun neverNegativeBeforeFirstMeasure() {
        // 首次测量前视口为 0：高度归零，只剩 1dp 余量
        assertEquals(0, emptyFillContentPx(0, 48, 180))
        assertEquals(0, emptyFillContentPx(100, 48, 180))
    }
}
