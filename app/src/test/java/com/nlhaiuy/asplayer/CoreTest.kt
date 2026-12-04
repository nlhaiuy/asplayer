package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.data.Files
import com.nlhaiuy.asplayer.data.Vtt
import com.nlhaiuy.asplayer.data.WorkCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.charset.Charset

class CoreTest {
    private val sample = "﻿WEBVTT\r\n\r\nNOTE 注释\r\n\r\n1\r\n00:01.500 --> 00:03.000 align:start\r\n" +
        "<v 声优>こんばんは</v>\r\n晚上好 &amp; 晚安\r\n\r\n01:02:03,004 --> 01:02:05,000\r\n最后一句\r\n"

    @Test
    fun parsesCues() {
        val cues = Vtt.parse(sample)
        assertEquals(2, cues.size)
        assertEquals(1500L, cues[0].startMs)
        assertEquals(3000L, cues[0].endMs)
        assertEquals("こんばんは\n晚上好 & 晚安", cues[0].text)
        assertEquals(3_723_004L, cues[1].startMs)
    }

    @Test
    fun findsActiveCue() {
        val cues = Vtt.parse(sample)
        assertEquals(-1, Vtt.indexAt(cues, 0))
        assertEquals(0, Vtt.indexAt(cues, 1500))
        assertEquals(0, Vtt.indexAt(cues, 10_000))
        assertEquals(1, Vtt.indexAt(cues, 4_000_000))
    }

    @Test
    fun buildsFloatingLines() {
        val cues = Vtt.parse(sample)
        assertEquals("♪ 曲目" to cues[0].text, Vtt.floatingLines(cues, 0, "曲目"))
        assertEquals(cues[0].text to "最后一句", Vtt.floatingLines(cues, 2000, "曲目"))
        assertEquals("最后一句" to null, Vtt.floatingLines(cues, 4_000_000, "曲目"))
        assertEquals("♪ 曲目" to null, Vtt.floatingLines(emptyList(), 0, "曲目"))
    }

    @Test
    fun parsesApkVersion() {
        assertEquals(105, Files.apkVersionCode("asplayer-105.apk"))
        assertNull(Files.apkVersionCode("app-release.apk"))
    }

    @Test
    fun parsesWorkCodes() {
        assertEquals("RJ01768437", WorkCode.find("[社团] rj01768437 本编"))
        assertEquals("RJ123456", WorkCode.find("primary:ASMR/RJ123456/mp3"))
        assertNull(WorkCode.find("RJ12345"))
        assertEquals(
            "https://img.dlsite.jp/modpub/images2/work/doujin/RJ01769000/RJ01768437_img_main.jpg",
            WorkCode.coverUrl("RJ01768437"),
        )
        assertEquals(
            "https://img.dlsite.jp/modpub/images2/work/doujin/RJ124000/RJ123456_img_main.jpg",
            WorkCode.coverUrl("RJ123456"),
        )
    }

    @Test
    fun decodesCommonEncodings() {
        val japanese = "WEBVTT\n\nおやすみなさい、ゆっくり眠ってね"
        val chinese = "WEBVTT\n\n晚安，好好睡一觉吧"
        assertEquals(japanese, Vtt.decode(japanese.toByteArray(Charsets.UTF_8)))
        assertEquals(japanese, Vtt.decode(japanese.toByteArray(Charset.forName("Shift_JIS"))))
        assertEquals(chinese, Vtt.decode(chinese.toByteArray(Charset.forName("GBK"))))
        assertEquals(chinese, Vtt.decode(byteArrayOf(-1, -2) + chinese.toByteArray(Charsets.UTF_16LE)))
    }

    @Test
    fun matchesSubtitles() {
        val subs = listOf("01.mp3.vtt", "02.VTT")
        assertEquals("01.mp3.vtt", Files.matchSubtitle("01.mp3", subs))
        assertEquals("02.VTT", Files.matchSubtitle("02.wav", subs))
        assertNull(Files.matchSubtitle("03.mp3", subs))
    }

    @Test
    fun sortsAndFormats() {
        assertEquals(listOf("t1", "t2", "t10"), listOf("t10", "t2", "t1").sortedWith(Files.naturalOrder))
        assertEquals("cover.png", Files.pickCover(listOf("a.jpg", "cover.png")))
        assertEquals("1:05", Files.formatTime(65_000))
        assertEquals("1:02:03", Files.formatTime(3_723_000))
    }
}
