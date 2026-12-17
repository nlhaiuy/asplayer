package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.carouselMask
import org.junit.Assert.assertEquals
import org.junit.Test

class CoverCarouselTest {
    @Test fun currentPageIsFull() {
        val m = carouselMask(0f, 1000f)
        assertEquals(0f, m.left, 0.01f); assertEquals(1000f, m.right, 0.01f)
    }
    @Test fun halfwayLeavesGap() {
        val out = carouselMask(-0.5f, 1000f)
        val inc = carouselMask(0.5f, 1000f)
        assertEquals(460f, out.right, 0.01f)
        assertEquals(540f, inc.left, 0.01f)
        assertEquals(80f, inc.left - out.right, 0.01f)
    }
    @Test fun fullyOutIsEmpty() {
        assertEquals(0f, carouselMask(-1f, 1000f).right, 0.01f)
        assertEquals(1000f, carouselMask(1f, 1000f).left, 0.01f)
    }
}
