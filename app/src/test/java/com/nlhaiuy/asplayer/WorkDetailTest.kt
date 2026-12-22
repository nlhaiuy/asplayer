package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.AgeTone
import com.nlhaiuy.asplayer.ui.DetailMeta
import com.nlhaiuy.asplayer.core.PartitionNames
import com.nlhaiuy.asplayer.ui.SOURCES
import com.nlhaiuy.asplayer.ui.ageToneOf
import com.nlhaiuy.asplayer.ui.downloadsLabel
import com.nlhaiuy.asplayer.ui.sourceIcon
import com.nlhaiuy.asplayer.ui.sourceLabel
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

    @Test fun partitionBadgeCoversAllSixPartitions() {
        // 详情顶栏右上图标+名：六分区 key/名/图标齐全且互不重复，名与单一来源一致
        assertEquals(listOf("local", "asmr", "jp", "a18", "jasmr", "emoe"), SOURCES.map { it.first })
        SOURCES.forEach { (key, label) ->
            assertEquals(PartitionNames.label(key), label)
            assertEquals(label, sourceLabel(key))
            assertTrue(sourceIcon(key) != 0)
        }
        assertEquals(SOURCES.size, SOURCES.map { sourceIcon(it.first) }.distinct().size)
        assertEquals(SOURCES.size, SOURCES.map { it.second }.distinct().size)
    }
}
