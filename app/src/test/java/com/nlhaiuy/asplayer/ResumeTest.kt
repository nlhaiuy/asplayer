package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.Resume
import com.nlhaiuy.asplayer.core.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumeTest {
    private val uris = listOf("a", "b", "c")

    @Test fun resumePrefersLastTrack() {
        // a、c 都有进度，上次听的是 c：选 c 而不是第一首有进度的 a
        val pos = mapOf("a" to 1000L, "c" to 2000L)
        assertEquals(2, Resume.resumeIndex(uris, "c", { pos[it] ?: 0L }, emptySet()))
    }

    @Test fun resumeFallsBackWhenLastMissingOrFinished() {
        val pos = mapOf("b" to 1000L)
        assertEquals(1, Resume.resumeIndex(uris, "gone", { pos[it] ?: 0L }, emptySet()))
        assertEquals(1, Resume.resumeIndex(uris, null, { pos[it] ?: 0L }, emptySet()))
        // 上次那首已听完且无进度：落到第一首有进度的
        assertEquals(1, Resume.resumeIndex(uris, "a", { pos[it] ?: 0L }, setOf("a")))
        // 无进度：第一首未听完；全听完回第一首；空列表 -1
        assertEquals(1, Resume.resumeIndex(uris, null, { 0L }, setOf("a")))
        assertEquals(0, Resume.resumeIndex(uris, null, { 0L }, uris.toSet()))
        assertEquals(-1, Resume.resumeIndex(emptyList(), null, { 0L }, emptySet()))
    }

    @Test fun workFinishedByVersionGroup() {
        fun track(uri: String, folder: String) = Track(uri = uri, folderPath = folder)
        val tracks = listOf(track("a", "wav"), track("b", "wav"), track("a2", "mp3"), track("b2", "mp3"))
        assertFalse(Resume.workFinished(tracks, setOf("a")))
        // wav 版全听完即算听完，不要求 mp3 版也听
        assertTrue(Resume.workFinished(tracks, setOf("a", "b")))
        assertFalse(Resume.workFinished(emptyList(), emptySet()))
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
    }
}
