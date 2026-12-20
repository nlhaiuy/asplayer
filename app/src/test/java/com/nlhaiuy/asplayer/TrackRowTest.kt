package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.TrackState
import com.nlhaiuy.asplayer.ui.groupTitlesStripNumbers
import com.nlhaiuy.asplayer.ui.leadingTrackNumber
import com.nlhaiuy.asplayer.ui.stripLeadingTrackNumber
import com.nlhaiuy.asplayer.ui.trackStateOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackRowTest {
    @Test fun playingWinsOverFinished() {
        assertEquals(TrackState.Playing, trackStateOf(playing = true, finished = true))
        assertEquals(TrackState.Playing, trackStateOf(playing = true, finished = false))
    }

    @Test fun finishedWhenNotPlaying() {
        assertEquals(TrackState.Finished, trackStateOf(playing = false, finished = true))
    }

    @Test fun normalOtherwise() {
        assertEquals(TrackState.Normal, trackStateOf(playing = false, finished = false))
    }

    @Test fun leadingNumberFormats() {
        assertEquals(1, leadingTrackNumber("01 導入"))
        assertEquals(2, leadingTrackNumber("2. 本編"))
        assertEquals(3, leadingTrackNumber("【03】特典"))
        assertEquals(4, leadingTrackNumber("track04_耳かき"))
        assertEquals(5, leadingTrackNumber("05-添い寝"))
        assertNull(leadingTrackNumber("導入"))
        assertNull(leadingTrackNumber("2024年作品"))
    }

    @Test fun stripLeadingNumber() {
        assertEquals("導入", stripLeadingTrackNumber("01 導入"))
        assertEquals("本編", stripLeadingTrackNumber("【02】本編"))
        assertEquals("01", stripLeadingTrackNumber("01"))
        assertEquals("導入", stripLeadingTrackNumber("導入"))
    }

    @Test fun groupStripDecision() {
        assertTrue(groupTitlesStripNumbers(listOf("01 導入", "02 本編", "ex01 特典")))
        assertTrue(groupTitlesStripNumbers(listOf("1. 導入", "2. 本編")))
        // 从 00 开始连续递增也剥；track 前缀同理
        assertTrue(groupTitlesStripNumbers(listOf("00_タイトルコール", "01_プロローグ", "02_本編", "ex01_特典")))
        assertTrue(groupTitlesStripNumbers(listOf("track00_導入", "track01_本編")))
        // 序号断续不剥
        assertFalse(groupTitlesStripNumbers(listOf("01 導入", "02 本編", "05 特典", "06 添い寝", "09 後日談")))
        assertFalse(groupTitlesStripNumbers(listOf("導入", "本編", "特典")))
        assertFalse(groupTitlesStripNumbers(listOf("2024年", "2025年")))
        assertFalse(groupTitlesStripNumbers(emptyList()))
    }
}
