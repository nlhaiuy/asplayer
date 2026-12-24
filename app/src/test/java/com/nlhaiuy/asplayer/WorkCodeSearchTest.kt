package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.WorkCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 搜索推荐栏「全站搜索」入口的编号识别：复用 WorkCode 既有规则（RJ/VJ/BJ + 6 或 8 位）。 */
class WorkCodeSearchTest {
    @Test
    fun plainCodeTriggers() {
        assertEquals("RJ01528043", WorkCode.fromSearchText("RJ01528043"))
        assertEquals("RJ123456", WorkCode.fromSearchText("rj123456"))
        assertEquals("VJ123456", WorkCode.fromSearchText("VJ123456"))
        assertEquals("BJ01528043", WorkCode.fromSearchText("bj01528043"))
    }

    @Test
    fun pureDigitsTriggerAsRj() {
        assertEquals("RJ123456", WorkCode.fromSearchText("123456"))
        assertEquals("RJ01528043", WorkCode.fromSearchText("01528043"))
    }

    @Test
    fun codeWithSurroundingTextTriggers() {
        assertEquals("RJ01528043", WorkCode.fromSearchText("RJ01528043 标题"))
        assertEquals("RJ01528043", WorkCode.fromSearchText("【RJ01528043】标题"))
        assertEquals(
            "RJ01528043",
            WorkCode.fromSearchText("https://www.dlsite.com/maniax/work/=/product_id/RJ01528043.html"),
        )
        assertEquals("RJ01528043", WorkCode.fromSearchText("RJ01528043 "))
        // RJ 与数字分开打：纯数字词按 RJ 识别，同样触发
        assertEquals("RJ123456", WorkCode.fromSearchText("RJ 123456"))
    }

    @Test
    fun codeChipTriggers() {
        assertEquals("RJ01528043", WorkCode.fromSearchText("\$code:RJ01528043\$"))
        assertEquals("RJ01528043", WorkCode.fromSearchText("\$kw:RJ01528043\$"))
    }

    @Test
    fun lastCodeWins() {
        assertEquals("RJ222222", WorkCode.fromSearchText("RJ111111 RJ222222"))
    }

    @Test
    fun nonCodeDoesNotTrigger() {
        assertNull(WorkCode.fromSearchText(""))
        assertNull(WorkCode.fromSearchText("标题"))
        assertNull(WorkCode.fromSearchText("RJ12345"))
        assertNull(WorkCode.fromSearchText("RJ1234567"))
        assertNull(WorkCode.fromSearchText("12345"))
        assertNull(WorkCode.fromSearchText("1234567"))
        assertNull(WorkCode.fromSearchText("-RJ01528043"))
    }

    @Test
    fun typedChipNamesDoNotTrigger() {
        assertNull(WorkCode.fromSearchText("\$tag:RJ01528043\$"))
        assertNull(WorkCode.fromSearchText("\$va:RJ01528043\$"))
        assertNull(WorkCode.fromSearchText("\$circle:RJ01528043\$"))
    }
}
