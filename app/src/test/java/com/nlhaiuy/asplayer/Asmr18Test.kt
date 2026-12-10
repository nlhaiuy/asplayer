package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.Asmr18Parser
import com.nlhaiuy.asplayer.core.JpChapter
import com.nlhaiuy.asplayer.core.SiteQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Asmr18Test {
    private fun fixture(name: String) =
        checkNotNull(javaClass.getResourceAsStream("/a18/$name")) { "缺少样本 $name" }.readBytes().toString(Charsets.UTF_8)

    @Test
    fun listSkipsGirlsAndDuplicates() {
        val page = Asmr18Parser.parseList(fixture("list.html"))
        assertEquals(listOf("RJ01000001", "RJ01000002"), page.items.map { it.code })
        assertTrue(page.hasNext)
        val first = page.items.first()
        assertEquals("作品その一", first.title)
        assertEquals("2026-12-05", first.date)
        assertEquals("https://asmr18.fans/boys/rj01000001/", first.url)
        assertEquals("https://img.dlsite.jp/a1.webp", first.cover)
        assertTrue(first.adult)
        assertFalse(page.items[1].adult)
    }

    @Test
    fun urls() {
        assertEquals("https://asmr18.fans/boys/", Asmr18Parser.pathUrl("boys", 1))
        assertEquals("https://asmr18.fans/boys/page/3/", Asmr18Parser.pathUrl("boys", 3))
        assertNull(Asmr18Parser.pathUrl("trend", 2, paged = false))
        assertEquals("https://asmr18.fans/?s=%E8%80%B3%20a", Asmr18Parser.searchUrl("耳 a"))
    }

    @Test
    fun detail() {
        val d = Asmr18Parser.parseDetail(fixture("work.html"), "https://asmr18.fans/boys/rj01772045/")
        assertEquals("テスト作品タイトル", d.title)
        assertEquals("RJ01772045", d.code)
        assertEquals("2026-12-05", d.date)
        assertEquals("https://cdn3.cloudintech.net/file/RJ01772045/RJ01772045.m3u8", d.streams.single().url)
        assertTrue(d.cover!!.endsWith("RJ01772045_img_main.jpg"))
        assertEquals(
            listOf(JpChapter("導入", 0), JpChapter("本編", 386), JpChapter("特典①", 1200)),
            d.chapters,
        )
        assertEquals(listOf("テスト声優"), d.voices.map { it.name })
        assertEquals(SiteQuery.Term("cv/%e3%83%86%e3%82%b9%e3%83%88", "テスト声優"), d.voices.single().query)
        assertEquals(listOf("テストサークル"), d.circles.map { it.name })
        assertEquals(listOf("絵師"), d.illustrators.map { it.name })
        assertEquals(listOf("テストシリーズ"), d.series.map { it.name })
        assertEquals(SiteQuery.Term("series/sr", "テストシリーズ"), d.series.single().query)
        assertEquals(listOf("耳かき", "密着"), d.tags.map { it.name })
    }
}
