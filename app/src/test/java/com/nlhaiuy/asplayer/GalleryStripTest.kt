package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.stripScrollTarget
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 详情缩略图条跟随查看器翻页：滚动到当前张居中，首尾钳制不越界。
 * 以 thumbSize 104dp、间隔 8dp、密度 3（thumb 312px、间隔 24px）、
 * 视口 1080px、共 10 张（总宽 10*312+9*24=3336，maxScroll=2256）为例。
 */
class GalleryStripTest {
    private fun target(index: Int) = stripScrollTarget(
        index = index,
        thumbPx = 312,
        gapPx = 24,
        viewportPx = 1080,
        maxScrollPx = 2256,
    )

    @Test
    fun firstItemsClampToStart() {
        assertEquals(0, target(0))
        assertEquals(0, target(1)) // 336 - 384 < 0，钳制到 0
    }

    @Test
    fun middleItemCenters() {
        // 第 5 张左缘 5*336=1680，居中余量 (1080-312)/2=384
        assertEquals(1680 - 384, target(5))
    }

    @Test
    fun lastItemsClampToEnd() {
        assertEquals(2256, target(9))
    }

    @Test
    fun invalidInputsStayAtStart() {
        assertEquals(0, stripScrollTarget(-1, 312, 24, 1080, 2256))
        assertEquals(0, stripScrollTarget(3, 0, 24, 1080, 2256))
        assertEquals(0, stripScrollTarget(3, 312, 24, 0, 2256))
        // 内容比视口窄（maxScroll 为负/0）不滚动
        assertEquals(0, stripScrollTarget(2, 312, 24, 1080, 0))
    }
}
