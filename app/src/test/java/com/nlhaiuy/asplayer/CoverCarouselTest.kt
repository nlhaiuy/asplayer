package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.pagerParallaxItemInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class CoverCarouselTest {
    @Test fun currentPageIsFull() {
        val m = pagerParallaxItemInfo(0f, 1000f)
        assertEquals(0f, m.maskStart, 0.01f); assertEquals(1000f, m.maskEnd, 0.01f)
        assertEquals(0f, m.parallax, 0.01f); assertEquals(0f, m.maskProgress, 0.01f)
    }
    @Test fun halfwayClipsToViewportWithParallax() {
        val out = pagerParallaxItemInfo(-0.5f, 1000f)
        val inc = pagerParallaxItemInfo(0.5f, 1000f)
        assertEquals(500f, out.maskStart, 0.01f); assertEquals(1000f, out.maskEnd, 0.01f)
        assertEquals(0f, inc.maskStart, 0.01f); assertEquals(500f, inc.maskEnd, 0.01f)
        assertEquals(100f, out.parallax, 0.01f); assertEquals(-100f, inc.parallax, 0.01f)
    }
    @Test fun fullyOutIsEmpty() {
        assertEquals(1000f, pagerParallaxItemInfo(-1f, 1000f).maskStart, 0.01f)
        assertEquals(0f, pagerParallaxItemInfo(1f, 1000f).maskEnd, 0.01f)
    }
}
