package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.formatsOf
import com.nlhaiuy.asplayer.ui.siteStripShown
import com.nlhaiuy.asplayer.ui.trackGroupTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackGroupsTest {
    @Test fun formatsAreUppercasedDistinctAndSkipNoExtension() {
        assertEquals("MP3/WAV", formatsOf(listOf("a.mp3", "b.MP3", "c.wav", "readme")))
        assertEquals("", formatsOf(listOf("noext")))
    }

    @Test fun titleStripsWorkFolderAndSpacesSlashes() {
        assertEquals("mp3 / SEなし · MP3 · 12", trackGroupTitle("/root/RJ123/mp3/SEなし", 12, formats = "MP3", base = "RJ123"))
    }

    @Test fun emptyPathFallsBackToAudioOrVideo() {
        assertEquals("音频 · 3", trackGroupTitle("", 3))
        assertEquals("视频 · 2", trackGroupTitle("", 2, video = true))
        assertEquals("音频 · MP3 · 3", trackGroupTitle("/root/RJ123", 3, formats = "MP3", base = "RJ123"))
    }

    @Test fun onlineGroupTitleKeepsPathAsIs() {
        assertEquals("本編/mp3".replace("/", " / ") + " · 5", trackGroupTitle("本編/mp3", 5))
    }

    @Test fun siteStripOnlyWhereItHasContent() {
        assertTrue(siteStripShown("history", isTerm = false))
        assertTrue(siteStripShown("marked", isTerm = false))
        // 收藏页折叠后留小标题点回顶部，芯片带要显示
        assertTrue(siteStripShown("favorites", isTerm = false))
        assertTrue(siteStripShown("home", isTerm = true))
        assertFalse(siteStripShown("home", isTerm = false))
    }
}
