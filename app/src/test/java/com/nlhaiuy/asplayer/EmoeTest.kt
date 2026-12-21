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
        assertEquals("BonusTrack/Bonus.mp3", d.streams[0].label)
        assertEquals("ASMRONE", d.streams[0].source)
        assertTrue(d.streams[0].subtitleUrl!!.endsWith("Bonus.vtt"))
        assertEquals("ASMR18", d.streams[1].source)
        assertEquals("https://asmr.emoe.top/api/online/hls/1744332/0", d.streams[1].url)
        assertEquals(1, d.images.size)
        assertEquals(listOf("ASMR"), d.tags.map { it.name })
    }

    @Test
    fun unknownSourceKeptAndEmpty() {
        assertEquals("other", Emoe.sourceLabel("other"))
        assertNull(Emoe.sourceLabel(null))
        val page = Emoe.parsePage(AppJson.parseToJsonElement("""{"works":[],"pagination":{"currentPage":1,"totalCount":0}}""") as JsonObject)
        assertFalse(page.hasNext)
        assertTrue(page.items.isEmpty())
    }
}
