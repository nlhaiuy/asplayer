package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.sourceMenuIndexAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 分区菜单滑开选择的命中判断：磁吸提前量与首尾缓冲。 */
class SourceMenuHitTest {
    // 标题下沿 88，列表上沿 100，每项 48、共 6 项（列表下沿 388），提前量 16.8（0.35 项）
    private fun at(y: Float, heading: Float) =
        sourceMenuIndexAt(y, titleBottom = 88f, listTop = 100f, itemPx = 48f, count = 6, leadPx = 16.8f, heading = heading)

    @Test fun insideTitleSelectsNothing() {
        assertNull(at(60f, 1f))
        assertNull(at(87.9f, 1f))
    }

    @Test fun titleBottomEdgeSnapsToFirstItem() {
        assertEquals(0, at(88f, 1f))
    }

    @Test fun middleFollowsHeading() {
        // 手指在第 3 项（序号 2）靠下处：向下走提前吸到序号 3，向上走留在序号 2
        assertEquals(3, at(234.4f, 1f))
        assertEquals(2, at(234.4f, -1f))
        assertEquals(2, at(234.4f, 0f))
    }

    @Test fun lastItemLowerPartKeepsHighlightWhenMovingDown() {
        // 以前提前量会把它算到列表外而丢掉高亮
        assertEquals(5, at(380f, 1f))
        assertEquals(5, at(388f, 1f))
    }

    @Test fun firstItemUpperPartKeepsHighlightWhenMovingUp() {
        assertEquals(0, at(105f, -1f))
    }

    @Test fun belowListWithinLeadBufferSnapsToLast() {
        assertEquals(5, at(404f, 1f))
    }

    @Test fun beyondLeadBufferCancels() {
        assertNull(at(406f, 1f))
        assertNull(at(500f, 1f))
    }
}
