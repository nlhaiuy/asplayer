package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.Emoe
import com.nlhaiuy.asplayer.core.SitePost
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmoeTest {
    @Test
    fun pageAndPost() {
        val root = AppJson.parseToJsonElement(
            """{"works":[{"id":1781605,"title":"T","release":"2026-12-17","nsfw":true,
            "circle":{"id":1,"name":"C"},"vas":[{"id":"x","name":"V"}],"tags":[]}],
            "pagination":{"currentPage":1,"pageSize":12,"totalCount":12788},"librarySource":"all"}"""
        ) as JsonObject
        val page = Emoe.parsePage(root)
        assertTrue(page.hasNext)
        val p = page.items.single()
        assertEquals("emoe:1781605", p.key)
        assertEquals("RJ01781605", p.code)
        assertEquals("C", p.circle)
        assertEquals("V", p.cv)
        assertTrue(p.cover!!.contains("RJ01782000/RJ01781605_img_main.jpg"))
    }

    @Test
    fun detailSourcesAndSubtitle() {
        val work = AppJson.parseToJsonElement(
            """{"id":1744332,"title":"W","release":"2026-01-31","circle":{"name":"C"},
            "vas":[],"tags":[{"name":"ASMR"},{"name":"ASMR"}]}"""
        ) as JsonObject
        val tracks = AppJson.parseToJsonElement(
            """[{"type":"folder","title":"BonusTrack","children":[
              {"type":"audio","title":"Bonus.mp3","source":"asmr-one","directSource":"asmr-one",
               "mediaStreamUrl":"https://raw.kiko-play-niptan.one/media/stream/x/Bonus.mp3"},
              {"type":"text","title":"Bonus.vtt","mediaStreamUrl":"https://raw.kiko-play-niptan.one/media/stream/x/Bonus.vtt"}]},
             {"type":"audio","title":"01","source":"online","mediaStreamUrl":"/api/online/hls/1744332/0"},
             {"type":"image","title":"cover.png","mediaStreamUrl":"https://raw.kiko-play-niptan.one/x/cover.png"}]"""
        ) as JsonArray
        val d = Emoe.detail(work, tracks, SitePost(key = "emoe:1744332"))!!
        assertEquals(2, d.streams.size)
        assertEquals("Bonus.mp3", d.streams[0].label)
        assertEquals("BonusTrack", d.streams[0].folder)
        assertEquals("ASMRONE", d.streams[0].source)
        assertTrue(d.streams[0].subtitleUrl!!.endsWith("Bonus.vtt"))
        assertEquals("ASMR18", d.streams[1].source)
        assertEquals("https://asmr.emoe.top/api/online/hls/1744332/0", d.streams[1].url)
        assertEquals(1, d.images.size)
        assertEquals(listOf("ASMR"), d.tags.map { it.name })
    }

    @Test
    fun sourceFilterAndMeta() {
        assertEquals(listOf("all", "local", "asmr18", "asmr-one"), Emoe.sourceFilters.map { it.key })
        assertEquals("本地", Emoe.sourceLabel("local"))
        assertEquals("ASMR18", Emoe.sourceLabel("online"))
        val root = AppJson.parseToJsonElement(
            """{"works":[{"id":1700041,"title":"T","release":"2026-12-17","nsfw":true,
            "dl_count":12,"rate_average_2dp":4.68,"rate_count":79,"lyric_status":"x",
            "memo":{"totalDuration":3600},"circle":{"id":1,"name":"C"},"vas":[],"tags":[{"id":6,"name":"ASMR"}]}],
            "pagination":{"currentPage":1,"totalCount":5841},"librarySource":"local"}"""
        ) as JsonObject
        val p = Emoe.parsePage(root, "local").items.single()
        assertEquals("本地", p.source)
        assertEquals(4.68, p.rating, 0.001)
        assertEquals(12L, p.downloads)
        assertEquals(3600L, p.durationSec)
        assertTrue(p.hasSubtitle)
        assertEquals(listOf("ASMR"), p.tags)
    }

    @Test
    fun coverFallbackToOriginal() {
        // 繁中版 RJ01729144 本号图床 404，原版 RJ01477152 有封面（2026-12-21 实测）
        val root = AppJson.parseToJsonElement(
            """{"works":[{"id":1729144,"title":"T","original_work_id":1477152,
            "relatedWorks":[{"id":1477152,"name":"原版"},{"id":1729144,"name":"繁中版"}]}],
            "pagination":{"currentPage":1,"totalCount":1}}"""
        ) as JsonObject
        val p = Emoe.parsePage(root).items.single()
        assertTrue(p.cover!!.contains("RJ01729144_img_main.jpg"))
        assertEquals(1, p.coverFallbacks.size)
        assertTrue(p.coverFallbacks.single().contains("RJ01477152_img_main.jpg"))
        val d = Emoe.detail(
            AppJson.parseToJsonElement(
                """{"id":1729144,"title":"T","original_work_id":1477152,
                "relatedWorks":[{"id":1477152,"name":"原版"}]}"""
            ) as JsonObject,
            JsonArray(emptyList()), p,
        )!!
        assertTrue(d.coverFallbacks.single().contains("RJ01477152_img_main.jpg"))
    }

    @Test
    fun unknownSourceKeptAndEmpty() {
        assertEquals("other", Emoe.sourceLabel("other"))
        assertNull(Emoe.sourceLabel(null))
        val page = Emoe.parsePage(AppJson.parseToJsonElement("""{"works":[],"pagination":{"currentPage":1,"totalCount":0}}""") as JsonObject)
        assertFalse(page.hasNext)
        assertTrue(page.items.isEmpty())
    }

    @Test
    fun multiSourceDirectoryOrder() {
        // 两来源根目录去掉、同目录合并；组按目录自然序（01 在 03 前），组内按序号
        val work = AppJson.parseToJsonElement(
            """{"id":251330,"title":"W","vas":[],"tags":[]}"""
        ) as JsonObject
        val tracks = AppJson.parseToJsonElement(
            """[{"type":"folder","title":"asmr18 在线","children":[
              {"type":"audio","title":"全編","source":"online","mediaStreamUrl":"/api/online/hls/251330/0"}]},
             {"type":"folder","title":"asmr.one 在线","children":[
              {"type":"folder","title":"03_サンプル","children":[
                {"type":"audio","title":"2_b.wav","source":"asmr-one","mediaStreamUrl":"https://x/2.wav"},
                {"type":"audio","title":"1_a.wav","source":"asmr-one","mediaStreamUrl":"https://x/1.wav"}]},
              {"type":"folder","title":"01_wave","children":[
                {"type":"audio","title":"Part2.wav","source":"asmr-one","mediaStreamUrl":"https://x/p2.wav"},
                {"type":"audio","title":"Part1.wav","source":"asmr-one","mediaStreamUrl":"https://x/p1.wav"}]}]}]"""
        ) as JsonArray
        val d = Emoe.detail(work, tracks, SitePost(key = "emoe:251330"))!!
        assertEquals(
            listOf("01_wave/Part1.wav", "01_wave/Part2.wav", "03_サンプル/1_a.wav", "03_サンプル/2_b.wav", "/全編"),
            d.streams.map { "${it.folder}/${it.label}" },
        )
    }
}
