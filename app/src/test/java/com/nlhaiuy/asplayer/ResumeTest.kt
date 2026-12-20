package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.Resume
import com.nlhaiuy.asplayer.core.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumeTest {
    private val uris = listOf("a", "b", "c")
    private val tracks = uris.map { Track(uri = it, folderPath = "wav") }

    @Test fun resumePrefersLastTrack() {
        // a、c 都有进度，上次听的是 c：选 c 而不是第一首有进度的 a
        val pos = mapOf("a" to 1000L, "c" to 2000L)
        assertEquals(2, Resume.resumeIndex(tracks, "c", { pos[it] ?: 0L }, emptySet()))
    }

    @Test fun resumeFallsBackWhenLastMissingOrFinished() {
        val pos = mapOf("b" to 1000L)
        assertEquals(1, Resume.resumeIndex(tracks, "gone", { pos[it] ?: 0L }, emptySet()))
        assertEquals(1, Resume.resumeIndex(tracks, null, { pos[it] ?: 0L }, emptySet()))
        // 上次那首已听完且无进度：同文件夹下一首未听完
        assertEquals(1, Resume.resumeIndex(tracks, "a", { pos[it] ?: 0L }, setOf("a")))
        // 无进度：第一首未听完；全听完回第一首；空列表 -1
        assertEquals(1, Resume.resumeIndex(tracks, null, { 0L }, setOf("a")))
        assertEquals(0, Resume.resumeIndex(tracks, null, { 0L }, uris.toSet()))
        assertEquals(-1, Resume.resumeIndex(emptyList(), null, { 0L }, emptySet()))
    }

    @Test fun resumeUsesRecordedFolderInMultiFolderWork() {
        fun track(uri: String, folder: String) = Track(uri = uri, folderPath = folder)
        // wav 在前、mp3 在后；该作品记录在 mp3 版第二首，即使 wav 版也有进度也选 mp3 版
        val multi = listOf(
            track("w1", "wav"), track("w2", "wav"),
            track("m1", "mp3"), track("m2", "mp3"), track("m3", "mp3"),
        )
        val pos = mapOf("w1" to 1000L, "m2" to 2000L)
        assertEquals(3, Resume.resumeIndex(multi, "m2", { pos[it] ?: 0L }, emptySet()))
        // 记录曲目已听完：同文件夹下一首未听完，不跳回 wav 版
        assertEquals(4, Resume.resumeIndex(multi, "m2", { 0L }, setOf("m1", "m2")))
        // 记录版本全听完（听完保留在继续收听）：回该版本第一首重播，不选 wav 版
        assertEquals(2, Resume.resumeIndex(multi, "m3", { 0L }, setOf("m1", "m2", "m3")))
        // 记录失效（文件已删）：回退第一首有进度的
        assertEquals(0, Resume.resumeIndex(multi, "gone", { pos[it] ?: 0L }, emptySet()))
    }
    @Test fun nearEndMatchesServiceRule() {
        assertTrue(Resume.nearEnd(55_000, 60_000))
        assertFalse(Resume.nearEnd(40_000, 60_000))
        // 短曲目不适用近结尾判断
        assertFalse(Resume.nearEnd(19_000, 20_000))
        assertFalse(Resume.nearEnd(0, 0))
    }

    @Test fun progressFractionUsesResumeGroup() {
        fun track(uri: String, folder: String, dur: Long) = Track(uri = uri, folderPath = folder, durationMs = dur)
        val tracks = listOf(track("a", "wav", 100), track("b", "wav", 100), track("a2", "mp3", 100))
        val pos = mapOf("b" to 50L)
        assertEquals(0.75f, Resume.progressFraction(tracks, "b", { pos[it] ?: 0L }, setOf("a")), 0.001f)
        assertEquals(0f, Resume.progressFraction(tracks, null, { 0L }, emptySet()), 0.001f)
        // 版本全听完、重播落点在第一首：进度条满
        assertEquals(1f, Resume.progressFraction(tracks, "a", { 0L }, setOf("a", "b")), 0.001f)
    }
}
