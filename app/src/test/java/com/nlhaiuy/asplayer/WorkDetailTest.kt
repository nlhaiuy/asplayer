package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.AgeTone
import com.nlhaiuy.asplayer.ui.DetailMeta
import com.nlhaiuy.asplayer.ui.ageToneOf
import com.nlhaiuy.asplayer.ui.downloadsLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkDetailTest {
    @Test fun ageToneRecognisesAllSources() {
        assertEquals(AgeTone.All, ageToneOf("全年龄"))
        assertEquals(AgeTone.R15, ageToneOf("R15"))
        assertEquals(AgeTone.R15, ageToneOf("R-15"))
        assertEquals(AgeTone.R18, ageToneOf("R18"))
        assertEquals(AgeTone.R18, ageToneOf("18禁"))
        assertEquals(AgeTone.Other, ageToneOf("未知"))
    }

    @Test fun downloadsOverTenThousandUsesWan() {
        assertEquals("9999", downloadsLabel(9_999))
        assertEquals("1.2万", downloadsLabel(12_000))
    }

    @Test fun emptyMetaShowsNothing() {
        assertTrue(DetailMeta().isEmpty)
        assertTrue(DetailMeta(age = "", release = "").isEmpty)
        assertFalse(DetailMeta(release = "2024-01-01").isEmpty)
        assertFalse(DetailMeta(durationSec = 60).isEmpty)
    }
}
