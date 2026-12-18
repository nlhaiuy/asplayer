package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.AudioHeader
import com.nlhaiuy.asplayer.core.DspSettings
import com.nlhaiuy.asplayer.core.Extra
import com.nlhaiuy.asplayer.core.ExtraKind
import com.nlhaiuy.asplayer.core.Files
import com.nlhaiuy.asplayer.core.AppJson
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import com.nlhaiuy.asplayer.core.LibraryBuilder
import com.nlhaiuy.asplayer.core.OnlineNode
import com.nlhaiuy.asplayer.core.OnlineWork
import com.nlhaiuy.asplayer.core.OnlineTracks
import com.nlhaiuy.asplayer.core.PcmDsp
import com.nlhaiuy.asplayer.core.SampleType
import com.nlhaiuy.asplayer.core.Subtitles
import com.nlhaiuy.asplayer.core.Text
import com.nlhaiuy.asplayer.core.Track
import com.nlhaiuy.asplayer.core.WorkCode
import com.nlhaiuy.asplayer.core.WorkInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

class CoreTest {
    private val sample = "﻿WEBVTT\r\n\r\nNOTE 注释\r\n\r\n1\r\n00:01.500 --> 00:03.000 align:start\r\n" +
        "<v 声优>こんばんは</v>\r\n晚上好 &amp; 晚安\r\n\r\n01:02:03,004 --> 01:02:05,000\r\n最后一句\r\n"

    @Test
    fun parsesVttAndLrc() {
        val cues = Subtitles.parse("a.vtt", sample)
        assertEquals(2, cues.size)
        assertEquals(1500L, cues[0].startMs)
        assertEquals("こんばんは\n晚上好 & 晚安", cues[0].text)
        assertEquals(3_723_004L, cues[1].startMs)
        val lrc = Subtitles.parse("a.LRC", "[ti:x]\n[00:02.50][00:08]重复\n[00:05.00]中间\n[00:09.00]\n")
        assertEquals(listOf(2500L, 5000L, 8000L), lrc.map { it.startMs })
        assertEquals(9000L, lrc[2].endMs)
        assertEquals(-1, Subtitles.indexAt(lrc, 0))
        assertEquals(1, Subtitles.indexAt(lrc, 6000))
    }

    @Test
    fun decodesAndRepairsText() {
        val japanese = "こんばんは、耳かきです"
        assertEquals(japanese, Text.decode(japanese.toByteArray(Charset.forName("windows-31j"))))
        val broken = String(japanese.toByteArray(Charset.forName("windows-31j")), Charsets.ISO_8859_1)
        assertEquals(japanese, Text.fixMojibake(broken))
        val chinese = "晚安，好梦"
        assertEquals(chinese, Text.fixMojibake(String(chinese.toByteArray(Charset.forName("GB18030")), Charsets.ISO_8859_1)))
        assertEquals("Café Déjà", Text.fixMojibake("Café Déjà"))
        assertEquals("Beyoncé", Text.fixMojibake("Beyoncé"))
        assertTrue(Text.naturalOrder.compare("track2", "track10") < 0)
        assertEquals("1:02:03", Text.time(3_723_000))
    }

    @Test
    fun matchesFiles() {
        assertEquals("01.mp3.vtt", Files.matchSubtitle("01.mp3", listOf("02.vtt", "01.mp3.vtt")))
        assertEquals("01.vtt", Files.matchSubtitle("01.mp3", listOf("01.lrc", "01.vtt")))
        assertEquals("01.wav.vtt", Files.matchSubtitle("01.mp3", listOf("01.wav.vtt")))
        assertEquals("RJ01234567", WorkCode.find("[社团] rj01234567 标题"))
        assertEquals("RJ123456", WorkCode.fromInput(" 123456 "))
        assertNull(WorkCode.find("XRJ123456"))
        assertEquals(
            "https://img.dlsite.jp/modpub/images2/work/doujin/RJ300000/RJ299717_img_main.jpg",
            WorkCode.coverUrl("RJ299717"),
        )
        assertEquals(42, Files.apkVersionCode("asplayer-42.apk"))
    }

    @Test
    fun parsesProductInfo() {
        val json = """[{"work_name":"标题あ","maker_name":"社团","age_category":3,
            "regist_date":"2020-10-05 00:00:00","creaters":{"voice_by":[{"id":"1","name":"声优A"}]},
            "genres":[{"name":"ASMR"},{"name":"耳语"}],"image_main":{"url":"//img.dlsite.jp/a.jpg"},"title_name":null}]"""
        val info = WorkInfo.fromProductJson("RJ299717", json)!!
        assertEquals("标题あ", info.title)
        assertEquals(listOf("声优A"), info.voices)
        assertEquals(listOf("ASMR", "耳语"), info.tags)
        assertEquals("R18", info.ageRating)
        assertEquals("2020-10-05", info.releaseDate)
        assertEquals("https://img.dlsite.jp/a.jpg", info.coverUrl)
        assertEquals(info, AppJson.decodeFromString<WorkInfo>(AppJson.encodeToString(info)))
        assertNull(WorkInfo.fromProductJson("RJ1", "[]"))
        assertEquals(emptyList<String>(), WorkInfo.fromProductJson("RJ1", """[{"work_name":"x","creaters":[]}]""")!!.voices)
    }

    private fun le(size: Int, block: ByteBuffer.() -> Unit): ByteArray =
        ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(block).array()

    @Test
    fun readsAudioHeaders() {
        val wav = ByteArrayOutputStream().apply {
            write("RIFF".toByteArray()); write(le(4) { putInt(0) }); write("WAVE".toByteArray())
            write("fmt ".toByteArray()); write(le(4) { putInt(16) })
            write(le(16) { putShort(1); putShort(2); putInt(96000); putInt(576000); putShort(6); putShort(24) })
            write("data".toByteArray()); write(le(4) { putInt(6) }); write(ByteArray(6))
            val title = "耳语".toByteArray()
            write("LIST".toByteArray()); write(le(4) { putInt(4 + 8 + title.size) })
            write("INFOINAM".toByteArray()); write(le(4) { putInt(title.size) }); write(title)
        }.toByteArray()
        val w = AudioHeader.read(ByteArrayInputStream(wav))!!
        assertEquals(96000, w.sampleRate)
        assertEquals(24, w.bitsPerSample)
        assertEquals("耳语", w.tags["title"])

        val packed = (192000L shl 44) or (1L shl 41) or (23L shl 36)
        val info = ByteArray(34)
        for (k in 0..7) info[10 + k] = (packed ushr (56 - 8 * k)).toByte()
        val flac = "fLaC".toByteArray() + byteArrayOf(0x80.toByte(), 0, 0, 34) + info
        val f = AudioHeader.read(ByteArrayInputStream(flac))!!
        assertEquals(listOf(192000, 24, 2), listOf(f.sampleRate, f.bitsPerSample, f.channels))

        val mp3 = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x64)
        assertEquals(44100, AudioHeader.read(ByteArrayInputStream(mp3))!!.sampleRate)
        assertNull(AudioHeader.read(ByteArrayInputStream(byteArrayOf(1, 2))))
    }

    private fun run(type: SampleType, input: ByteArray, settings: DspSettings): ByteArray {
        val out = ByteBuffer.allocate(input.size)
        PcmDsp.process(ByteBuffer.wrap(input), out, type, 2, settings)
        return out.array()
    }

    @Test
    fun processesPcm() {
        val s16 = le(4) { putShort(1000); putShort(-2000) }
        val swapped = ByteBuffer.wrap(run(SampleType.PCM16, s16, DspSettings(swap = true))).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(-2000, swapped.short.toInt())
        assertEquals(1000, swapped.short.toInt())
        val mono = ByteBuffer.wrap(run(SampleType.PCM16, s16, DspSettings(mono = true))).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(-500, mono.short.toInt())
        // 24 位负数往返不失真
        val s24 = byteArrayOf(0x01, 0x00, 0x80.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x7F)
        assertTrue(s24.contentEquals(run(SampleType.PCM24, s24, DspSettings())))
        val f = le(8) { putFloat(0.9f); putFloat(-0.9f) }
        val loud = ByteBuffer.wrap(run(SampleType.FLOAT, f, DspSettings(boostDb = 12f))).order(ByteOrder.LITTLE_ENDIAN)
        val l = loud.float
        assertTrue(l > 0.9f && l <= 1f)
        assertTrue(loud.float >= -1f)
        val right = ByteBuffer.wrap(run(SampleType.FLOAT, f, DspSettings(balance = 1f))).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0f, right.float, 0f)
    }

    @Test
    fun groupsWorks() {
        fun track(path: String, file: String, no: Int = 0) = Track("u:$path/$file", file, path, file, trackNo = no)
        val tracks = listOf(
            track("库/RJ123456 作品/mp3", "10.mp3"),
            track("库/RJ123456 作品/mp3", "2.mp3"),
            track("库/RJ123456 作品/wav", "2.wav"),
            track("库/杂项", "a.mp3"),
        )
        val extras = listOf(
            Extra("s", "2.wav.vtt", "库/RJ123456 作品/字幕", ExtraKind.SUBTITLE),
            Extra("i", "cover.jpg", "库/RJ123456 作品", ExtraKind.IMAGE),
        )
        val attached = LibraryBuilder.attachSubtitles(tracks, extras)
        assertEquals("s", attached[1].subtitleUri)
        assertEquals("s", attached[2].subtitleUri)
        assertNull(attached[3].subtitleUri)
        val works = LibraryBuilder.works(attached, extras)
        assertEquals(2, works.size)
        val work = works.first { it.code == "RJ123456" }
        assertEquals("RJ123456 作品", work.folderName)
        assertEquals(listOf("2.mp3", "10.mp3", "2.wav"), work.tracks.map { it.fileName })
        assertEquals(1, work.images.size)
        assertEquals(tracks[0], AppJson.decodeFromString<Track>(AppJson.encodeToString(tracks[0])))
    }

    @Test
    fun parsesOnlineTracksWithFlexibleNumbers() {
        // 接口 duration 可能是小数、size 可能是字符串；单个坏节点不拖垮整表
        val text = """
            [
              {"title":"01.mp3","type":"audio","mediaStreamUrl":"https://example.com/01.mp3","size":"1234567","duration":3723.45},
              {"title":"坏节点","type":"audio","mediaStreamUrl":123,"size":{},"duration":"abc"},
              {"title":"子目录","type":"folder","children":[
                {"title":"02.flac","type":"audio","mediaStreamUrl":"https://example.com/02.flac","size":9876543.0,"duration":"61.5"}
              ]}
            ]
        """.trimIndent()
        val nodes = OnlineNode.parse(text)
        assertEquals(3, nodes.size)
        val first = nodes[0] as OnlineNode.File
        assertEquals(1234567L, first.size)
        assertEquals(3723L, first.durationSec)
        val folder = nodes[2] as OnlineNode.Folder
        val child = folder.children.single() as OnlineNode.File
        assertEquals(9876543L, child.size)
        assertEquals(61L, child.durationSec)
    }

    @Test
    fun collectsOnlineTextsForDetailSection() {
        val nodes = OnlineNode.parse(
            """
            [
              {"title":"01.mp3","type":"audio","mediaStreamUrl":"https://example.com/01.mp3"},
              {"title":"台本.txt","type":"other","mediaStreamUrl":"https://example.com/script.txt"},
              {"title":"子目录","type":"folder","children":[
                {"title":"说明.txt","type":"other","mediaStreamUrl":"https://example.com/readme.txt"},
                {"title":"字幕.vtt","type":"other","mediaStreamUrl":"https://example.com/sub.vtt"}
              ]}
            ]
            """.trimIndent(),
        )
        assertEquals(listOf("台本.txt", "说明.txt"), OnlineTracks.texts(nodes).map { it.title })
    }

    @Test
    fun splitsEmoeVariantGroupsWithoutTruncatingMp3() {
        // EMOE 根目录平铺四套版本：前缀不能在 MP3 的 3 处截断成 "MP" 把有/无音效并组；
        // 默认组有音效+压缩格式，WAV 最后；字幕同名关联；HLS 章节（无扩展名）也成组
        fun audio(title: String, url: String = "https://example.com/$title") =
            OnlineNode.File(title, "audio", url, 0, 60)
        val work = OnlineWork(
            id = 1414690, title = "t", code = "RJ01414690", circle = null, voices = emptyList(),
            tags = emptyList(), release = null, downloads = 0, rating = 0.0,
            ratingCount = 0, hasSubtitle = false, durationSec = 0, editions = emptyList(),
        )
        val nodes = listOf(
            audio("MP3-无音效-01.相遇.mp3"), audio("MP3-无音效-02.诊察.mp3"),
            OnlineNode.File("MP3-无音效-01.相遇.mp3.vtt", "text", "https://example.com/1.vtt", 0, 60),
            audio("MP3-有音效-01.相遇.mp3"), audio("MP3-有音效-02.诊察.mp3"),
            audio("WAV-无音效-01.相遇.wav"), audio("WAV-无音效-02.诊察.wav"),
            audio("WAV-有音效-01.相遇.wav"), audio("WAV-有音效-02.诊察.wav"),
        )
        val groups = OnlineTracks.groups(work, nodes, "cover", splitVariants = true, streamFirst = true)
        assertEquals(
            listOf("MP3-有音效", "WAV-有音效", "MP3-无音效", "WAV-无音效"),
            groups.map { it.path },
        )
        assertTrue(groups.all { it.tracks.size == 2 })
        assertEquals(
            "https://example.com/1.vtt",
            groups.first { it.path == "MP3-无音效" }.tracks[0].subtitleUri,
        )
        val hls = OnlineTracks.groups(
            work,
            listOf(
                audio("トラック0", "https://asmr.emoe.top/api/online/hls/1789808/0"),
                audio("トラック1", "https://asmr.emoe.top/api/online/hls/1789808/1"),
            ),
            "cover", splitVariants = true, streamFirst = true,
        )
        assertEquals(1, hls.size)
        assertEquals(2, hls[0].tracks.size)
    }
}
