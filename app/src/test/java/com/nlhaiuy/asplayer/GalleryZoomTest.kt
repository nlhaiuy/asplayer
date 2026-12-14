package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.DOUBLE_TAP_ZOOM_FACTOR
import com.nlhaiuy.asplayer.ui.doubleTapShouldReset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 双击固定放大到 2.5 倍；已达到或超过时双击还原。 */
class GalleryZoomTest {
    @Test
    fun doubleTapTargetIsTwoPointFive() {
        assertEquals(2.5f, DOUBLE_TAP_ZOOM_FACTOR, 0.001f)
    }

    @Test
    fun belowTargetZoomsIn() {
        assertFalse(doubleTapShouldReset(1f))
        assertFalse(doubleTapShouldReset(2f))
    }

    @Test
    fun atOrAboveTargetResets() {
        assertTrue(doubleTapShouldReset(2.5f))
        assertTrue(doubleTapShouldReset(5f))
    }
}
