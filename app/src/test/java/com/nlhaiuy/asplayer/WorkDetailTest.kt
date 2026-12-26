package com.nlhaiuy.asplayer

import androidx.compose.ui.graphics.luminance

import com.nlhaiuy.asplayer.ui.AgeTone
import com.nlhaiuy.asplayer.ui.DetailMeta
import com.nlhaiuy.asplayer.core.PartitionNames
import com.nlhaiuy.asplayer.ui.PAGE_TITLE_FONT_SIZE_SP
import com.nlhaiuy.asplayer.ui.PAGE_TITLE_FONT_WEIGHT
import com.nlhaiuy.asplayer.ui.PAGE_TITLE_LARGE_FONT_SIZE_SP
import com.nlhaiuy.asplayer.ui.PAGE_TITLE_LARGE_LINE_HEIGHT_SP
import com.nlhaiuy.asplayer.ui.PAGE_TITLE_LINE_HEIGHT_SP
import com.nlhaiuy.asplayer.ui.SOURCES
import com.nlhaiuy.asplayer.ui.RADIX_AMBER_11
import com.nlhaiuy.asplayer.ui.RADIX_BLUE_11
import com.nlhaiuy.asplayer.ui.RADIX_GREEN_11
import com.nlhaiuy.asplayer.ui.RADIX_ORANGE_11
import com.nlhaiuy.asplayer.ui.RADIX_RED_11
import com.nlhaiuy.asplayer.ui.RADIX_VIOLET_11
import com.nlhaiuy.asplayer.ui.ageToneOf
import com.nlhaiuy.asplayer.ui.downloadsLabel
import com.nlhaiuy.asplayer.ui.sourceIcon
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

    @Test fun radixStep11TextColorsMeetContrast() {
        // 信息行语义色 step 11：浅色值对白底、暗色值对近黑底均须 ≥4.5:1（WCAG AA 小字）
        fun contrast(a: androidx.compose.ui.graphics.Color, b: androidx.compose.ui.graphics.Color): Double {
            val la = a.luminance().toDouble()
            val lb = b.luminance().toDouble()
            return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
        }
        val pairs = listOf(
            RADIX_AMBER_11, RADIX_BLUE_11, RADIX_VIOLET_11,
            RADIX_GREEN_11, RADIX_ORANGE_11, RADIX_RED_11,
        )
        pairs.forEach { (light, dark) ->
            assertTrue(contrast(light, androidx.compose.ui.graphics.Color.White) >= 4.5)
            assertTrue(contrast(dark, androidx.compose.ui.graphics.Color(0xFF111111)) >= 4.5)
        }
    }

    @Test fun downloadsOverTenThousandUsesWan() {
        assertEquals("9999", downloadsLabel(9_999))
        assertEquals("1.2万", downloadsLabel(12_000))
    }

    @Test fun emptyMetaShowsNothing() {
        assertTrue(DetailMeta().isEmpty)
        assertTrue(DetailMeta(age = null, release = "").isEmpty)
        assertFalse(DetailMeta(release = "2024-01-01").isEmpty)
        assertFalse(DetailMeta(durationSec = 60).isEmpty)
    }

    @Test fun pageTitleStyleIs18Over24() {
        // 页面标题共用档：18sp 字号 / 24sp 行高（用户定值，官方令牌无 18 档）
        assertEquals(18f, PAGE_TITLE_FONT_SIZE_SP, 0f)
        assertEquals(24f, PAGE_TITLE_LINE_HEIGHT_SP, 0f)
        // 页面分区标题/详情 RJ 号大一档：20sp 字号 / 26sp 行高（用户定值）
        assertEquals(20f, PAGE_TITLE_LARGE_FONT_SIZE_SP, 0f)
        assertEquals(26f, PAGE_TITLE_LARGE_LINE_HEIGHT_SP, 0f)
        // 字重 Regular 400（用户定值：整批含详情右上分区名统一 400）
        assertEquals(400, PAGE_TITLE_FONT_WEIGHT.weight)
    }

    @Test fun partitionBadgeCoversAllSixPartitions() {
        // 详情顶栏右上图标+名：六分区 key/名/图标齐全且互不重复，名与单一来源一致
        assertEquals(listOf("local", "asmr", "jp", "a18", "jasmr", "emoe"), SOURCES.map { it.first })
        SOURCES.forEach { (key, label) ->
            val expected = PartitionNames.label(key)?.let { com.nlhaiuy.asplayer.core.UiText.Raw(it) }
                ?: com.nlhaiuy.asplayer.core.UiText.Res(PartitionNames.LOCAL_RES)
            assertEquals(expected, label)
            assertTrue(sourceIcon(key) != 0)
        }
        assertEquals(SOURCES.size, SOURCES.map { sourceIcon(it.first) }.distinct().size)
        assertEquals(SOURCES.size, SOURCES.map { it.second }.distinct().size)
    }
}
