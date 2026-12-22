package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.TrackState
import com.nlhaiuy.asplayer.ui.groupTitlesStripNumbers
import com.nlhaiuy.asplayer.ui.leadingTrackNumber
import com.nlhaiuy.asplayer.ui.stripLeadingTrackNumber
import com.nlhaiuy.asplayer.ui.trackNumberText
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
        // #序号 / No.序号 前缀（RJ01449837 型：#1.… 无空格）
        assertEquals(1, leadingTrackNumber("#1.ママメイド"))
        assertEquals(8, leadingTrackNumber("#8.おはよう"))
        assertEquals(2, leadingTrackNumber("#02 本編"))
        assertEquals(3, leadingTrackNumber("No.3 特典"))
        // TR+数字 前缀（RJ01575530 型：TR01_…）
        assertEquals(1, leadingTrackNumber("TR01_導入"))
        assertEquals(6, leadingTrackNumber("tr6.特典"))
        assertNull(leadingTrackNumber("TRACK 導入"))
        // Tr_数字 前缀（RJ01308037 型：Tr_01序章_…，tr 与数字间带下划线）
        assertEquals(1, leadingTrackNumber("Tr_01序章_導入"))
        assertEquals(2, leadingTrackNumber("Tr_02_本編"))
        assertEquals(7, leadingTrackNumber("tr-7 特典"))
        assertNull(leadingTrackNumber("Tr_ex 特典"))
        assertNull(leadingTrackNumber("#特典"))
        assertNull(leadingTrackNumber("North 1"))
    }

    @Test fun stripLeadingNumber() {
        assertEquals("導入", stripLeadingTrackNumber("01 導入"))
        assertEquals("本編", stripLeadingTrackNumber("【02】本編"))
        assertEquals("ママメイド", stripLeadingTrackNumber("#1.ママメイド"))
        assertEquals("導入", stripLeadingTrackNumber("TR01_導入"))
        assertEquals("序章_導入", stripLeadingTrackNumber("Tr_01序章_導入"))
        assertEquals("本編", stripLeadingTrackNumber("Tr_02_本編"))
        assertEquals("特典", stripLeadingTrackNumber("No.3 特典"))
        assertEquals("01", stripLeadingTrackNumber("01"))
        assertEquals("導入", stripLeadingTrackNumber("導入"))
    }

    @Test fun groupStripDecision() {
        assertTrue(groupTitlesStripNumbers(listOf("01 導入", "02 本編", "ex01 特典")))
        assertTrue(groupTitlesStripNumbers(listOf("1. 導入", "2. 本編")))
        // 从 00 开始连续递增也剥；track 前缀同理
        assertTrue(groupTitlesStripNumbers(listOf("00_タイトルコール", "01_プロローグ", "02_本編", "ex01_特典")))
        assertTrue(groupTitlesStripNumbers(listOf("track00_導入", "track01_本編")))
        // #序号整组连续也剥（左侧编号列已显示序号，不重复）
        assertTrue(groupTitlesStripNumbers(listOf("#1.導入", "#2.本編", "#3.特典")))
        assertTrue(groupTitlesStripNumbers(listOf("TR01_導入", "TR02_本編", "TR03_特典")))
        assertTrue(groupTitlesStripNumbers(listOf("Tr_01序章_導入", "Tr_02_本編", "Tr_03_特典")))
        // 序号断续不剥
        assertFalse(groupTitlesStripNumbers(listOf("01 導入", "02 本編", "05 特典", "06 添い寝", "09 後日談")))
        assertFalse(groupTitlesStripNumbers(listOf("導入", "本編", "特典")))
        assertFalse(groupTitlesStripNumbers(listOf("2024年", "2025年")))
        assertFalse(groupTitlesStripNumbers(emptyList()))
    }

    @Test fun numberTextPadsToTwoDigits() {
        assertEquals("01", trackNumberText(1))
        assertEquals("09", trackNumberText(9))
        assertEquals("10", trackNumberText(10))
        assertEquals("99", trackNumberText(99))
        assertEquals("100", trackNumberText(100))
    }

    @Test fun queueTitlesFromZeroStrip() {
        // 播放队列截图型：00_..08_ 从 00 开始连续，整组剥前缀
        val titles = listOf(
            "00_タイトルコール", "01_プロローグ", "02_本編", "03_耳かき",
            "04_マッサージ", "05_添い寝", "06_後日談", "07_特典", "08_フリートーク",
        )
        assertTrue(groupTitlesStripNumbers(titles))
        assertEquals("タイトルコール", stripLeadingTrackNumber(titles[0]))
        assertEquals("プロローグ", stripLeadingTrackNumber(titles[1]))
    }
}
