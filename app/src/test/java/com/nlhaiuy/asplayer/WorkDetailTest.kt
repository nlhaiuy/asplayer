package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.AgeTone
import com.nlhaiuy.asplayer.ui.DetailMeta
import com.nlhaiuy.asplayer.core.PartitionNames
import com.nlhaiuy.asplayer.ui.PAGE_TITLE_FONT_SIZE_SP
import com.nlhaiuy.asplayer.ui.PAGE_TITLE_FONT_WEIGHT
import com.nlhaiuy.asplayer.ui.PAGE_TITLE_LARGE_FONT_SIZE_SP
import com.nlhaiuy.asplayer.ui.PAGE_TITLE_LARGE_LINE_HEIGHT_SP
import com.nlhaiuy.asplayer.ui.PAGE_TITLE_LINE_HEIGHT_SP
import com.nlhaiuy.asplayer.ui.SOURCES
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

    @Test fun downloadsOverTenThousandUsesWan() {
        assertEquals("9999", downloadsLabel(9_999))
        assertEquals("1.2万", downloadsLabel(12_000))
        // 与 strings.xml 资源格式串一致的写法（位置占位符），过万必须填入数字
        assertEquals("1.2万", downloadsLabel(12_000, "%1$.1f万"))
        assertEquals("10.0万", downloadsLabel(100_000, "%1$.1f万"))
    }

    @Test fun stringResourcesHaveNoEscapedFormatSpecifier() {
        // %% 后紧跟格式说明（如 %%.1f）会被资源转义成字面量、占位符丢失，
        // 详情页销量曾因此显示「%.1f万」原文；合法的 %% 只出现在占位符之后表示百分号本身。
        val xml = java.io.File("src/main/res/values/strings.xml").readText()
        val bad = Regex("""%%[0-9.]*[a-zA-Z]""").findAll(xml).map { it.value }.toList()
        assertTrue("strings.xml 存在被转义吃掉的格式说明: $bad", bad.isEmpty())
        assertTrue(xml.contains("<string name=\"work_detail_downloads_label_1\">%1$.1f万</string>"))
    }

    @Test fun emptyMetaShowsNothing() {
        assertTrue(DetailMeta().isEmpty)
        assertTrue(DetailMeta(age = null, release = "").isEmpty)
        // 分级已移到标题后面，不再算信息行内容；只有分级时信息行不占位
        assertTrue(DetailMeta(age = com.nlhaiuy.asplayer.core.UiText.Raw("R18")).isEmpty)
        // 发售日回信息行，只有发售日时信息行占位
        assertFalse(DetailMeta(release = "2024-01-01").isEmpty)
        assertFalse(DetailMeta(durationSec = 60).isEmpty)
        // 价格 0 是免费照常显示，null 是没给价格
        assertFalse(DetailMeta(price = 0).isEmpty)
        assertFalse(DetailMeta(price = 1100).isEmpty)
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
