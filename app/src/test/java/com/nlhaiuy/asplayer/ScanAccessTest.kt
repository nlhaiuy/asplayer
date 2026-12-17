package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.data.scanNeedsWarning
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 扫描弹窗只针对读不了文件夹；能读但没有音频不弹。 */
class ScanAccessTest {
    @Test
    fun inaccessibleAndEmptyWarns() {
        assertTrue(scanNeedsWarning(inaccessible = true, trackCount = 0))
    }

    @Test
    fun readableEmptyDoesNotWarn() {
        assertFalse(scanNeedsWarning(inaccessible = false, trackCount = 0))
    }

    @Test
    fun inaccessibleWithKeptTracksDoesNotWarn() {
        assertFalse(scanNeedsWarning(inaccessible = true, trackCount = 3))
    }
}
