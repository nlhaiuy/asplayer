package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.JapaneseParser
import com.nlhaiuy.asplayer.core.JpChapter
import com.nlhaiuy.asplayer.core.JpQuery
import com.nlhaiuy.asplayer.core.JpSort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JapaneseTest {
    private fun fixture(name: String) =
        checkNotNull(javaClass.getResourceAsStream("/jp/$name")) { "缺少样本 $name" }.readBytes().toString(Charsets.UTF_8)

    @Test
    fun homePage() {
        val page = JapaneseParser.parseList(fixture("home.html"), 1)
        assertEquals(14, page.items.size)
        assertTrue(page.hasNext)
        val p = page.items.first()
        assertEquals(151348, p.id)
        assertEquals("2026-10-08", p.date)
        assertEquals("RJ01732047", p.rjCode)
        assertEquals("China Mugisawa", p.cv)
        assertEquals("https://pic.weeabo0.xyz/RJ01732047_img_main.jpg", p.cover)
        assertEquals(listOf("rating/maniax", "requested", "うこんちゃん☆かんぱにぃ"), p.categories.map { it.slug })
        assertTrue(p.title.startsWith("低音クールな猫耳執事"))
        assertEquals("うこんちゃん☆かんぱにぃ", p.circle)
        assertTrue(p.nsfw)
        assertEquals(listOf("beastkin", "binaural"), p.tagSlugs.take(2))
        assertTrue("china-mugisawa" in p.tagSlugs)
        assertFalse(p.tagSlugs.any { it.all(Char::isDigit) })
        assertFalse(page.items.first { p -> p.categories.any { it.slug == "rating/sfw" } }.nsfw)
    }

    @Test
    fun searchPage() {
        assertTrue(JapaneseParser.parseList(fixture("search.html"), 1).items.isNotEmpty())
    }

    @Test
    fun oddListItems() {
        val html = """<ul><li class="site-archive-post post-7 post-tag-fake tag-%E0%A4%A tag-asmr tag-123">
            <a href="https://japaneseasmr.com/category/requested/" rel="category tag">Requested</a>
            <a href="https://japaneseasmr.com/category/rating/sfw/" rel="category tag">SFW</a></li></ul>"""
        val p = JapaneseParser.parseList(html, 1).items.single()
        assertEquals(7, p.id)
        assertNull(p.circle)
        assertFalse(p.nsfw)
        assertEquals(listOf("asmr"), p.tagSlugs)

        fun cat(slug: String, name: String) = """<a href="https://japaneseasmr.com/category/$slug/" rel="category tag">$name</a>"""
        val genre = """<ul><li class="site-archive-post post-8">${cat("rating/extreme", "Extreme")}${cat("otokonoko", "Otoko no ko")}${cat("futanari", "Futanari")}${cat("raro", "RaRo")}</li></ul>"""
        val g = JapaneseParser.parseList(genre, 1).items.single()
        assertEquals("RaRo", g.circle)
        assertTrue(g.nsfw)

        val bad = """<ul><li class="site-archive-post post-9"><a href="https://japaneseasmr.com/category/%E0%A4%A/" rel="category tag">Bad</a><a href="https://japaneseasmr.com/category/raro/" rel="category tag">RaRo</a></li></ul>"""
        assertEquals(listOf("raro"), JapaneseParser.parseList(bad, 1).items.single().categories.map { it.slug })
        assertFalse(JapaneseParser.parseList("""<ul><li class="site-archive-post post-1"></li></ul>""", 3).hasNext)
    }

    @Test
    fun postPage() {
        val p = JapaneseParser.parsePost(fixture("post.html"), 150207)
        assertEquals("RJ01700554", p.rjCode)
        assertEquals("HONEY NOIR", p.circle)
        assertEquals("木蜜甜花", p.cv)
        assertEquals(listOf("https://v.weeab0o.xyz/RJ01700554.m3u8"), p.streams)
        assertEquals(15, p.chapters.size)
        assertEquals(JpChapter("02_下から耳を舐め上げる_右", 607), p.chapters[1])
        assertEquals(4, p.images.size)
        assertEquals("https://pic.weeabo0.xyz/RJ01700554_img_main.jpg", p.cover)
        assertTrue(p.tags.any { it.slug == "ear-licking" })
        assertEquals("https://japaneseasmr.com/dlc.php?f=RJ01700554", p.downloadUrl)
    }

    @Test
    fun olderPostKeepsOneUrlPerTrack() {
        assertEquals(listOf("https://v.weeab0o.xyz/RJ01264717.mp3"), JapaneseParser.parsePost(fixture("post_mp3.html"), 124598).streams)
    }

    @Test
    fun streamsAndFallbacks() {
        val html = """<h1 class="page-title">t</h1>
            <video><source src="https://v.weeab0o.xyz/RJ1.mp3" type="audio/mpeg"/><source src="https://v.weeab0o.xyz/RJ1.m4a"/></video>
            <audio><source id="a_mp3" src="https://v.weeab0o.xyz/RJ1.mp3"></audio>
            <audio src="https://v.weeab0o.xyz/RJ1 BGM.ogg"></audio>"""
        assertEquals(listOf("https://v.weeab0o.xyz/RJ1.mp3", "https://v.weeab0o.xyz/RJ1%20BGM.ogg"), JapaneseParser.parsePost(html, 1).streams)
        val old = """<div class="entry-content"><p>CV: Ryou Suzuki, Chiroru Oyama</p><p>裕子(CV:秋山はるる)</p></div>"""
        assertEquals("Ryou Suzuki, Chiroru Oyama", JapaneseParser.parsePost(old, 1).cv)
        val empty = JapaneseParser.parsePost("""<h1 class="page-title">Only text</h1>""", 2)
        assertEquals("Only text", empty.title)
        assertTrue(empty.streams.isEmpty() && empty.chapters.isEmpty())
    }

    @Test
    fun urls() {
        assertEquals("https://japaneseasmr.com/", JapaneseParser.listUrl(JpQuery.Latest))
        assertEquals("https://japaneseasmr.com/page/3/?orderby=post_views&order=desc&date=week", JapaneseParser.listUrl(JpQuery.Latest, 3, JpSort.PopularWeek))
        assertEquals("https://japaneseasmr.com/search/ear%20licking/", JapaneseParser.listUrl(JpQuery.Search("ear/licking")))
        assertEquals("https://japaneseasmr.com/tag/%E6%9C%A8%E8%9C%9C%E7%94%9C%E8%8A%B1/page/2/", JapaneseParser.listUrl(JpQuery.Tag("木蜜甜花"), 2))
    }
}
