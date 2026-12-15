package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.Cue
import com.nlhaiuy.asplayer.ui.PreviewStep
import com.mocharealm.accompanist.lyrics.core.model.synced.SyncedLine
import com.nlhaiuy.asplayer.ui.cuesToSyncedLyrics
import com.nlhaiuy.asplayer.ui.isRtlText
import com.nlhaiuy.asplayer.ui.previewSteps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 歌词预览步进（Sona steps）：首行前/句间间隔 >5s 才插入呼吸点步。 */
class LyricsPreviewTest {
    @Test
    fun longIntroAndGapGetPauseSteps() {
        val steps = previewSteps(
            listOf(
                Cue(8_000, 10_000, "第一句"),
                Cue(12_000, 14_000, "第二句"),
                Cue(25_000, 27_000, "第三句"),
            ),
        )
        assertEquals(5, steps.size)
        assertTrue(steps[0] is PreviewStep.Pause)
        assertEquals(0L, steps[0].startMs)
        assertTrue(steps[1] is PreviewStep.Line)
        // 句间 2s 不插呼吸点，上一句转暗留在原地
        assertTrue(steps[2] is PreviewStep.Line)
        assertTrue(steps[3] is PreviewStep.Pause)
        assertEquals(14_000L, steps[3].startMs)
        assertTrue(steps[4] is PreviewStep.Line)
    }

    @Test
    fun shortIntroStartsWithLineAndBlankCuesSkipped() {
        val steps = previewSteps(listOf(Cue(3_000, 5_000, " "), Cue(4_000, 6_000, "一句")))
        assertEquals(1, steps.size)
        assertTrue(steps[0] is PreviewStep.Line)
    }

    @Test
    fun cuesConvertToSyncedLinesWithTranslationAndHeldEnd() {
        val lines = cuesToSyncedLyrics(
            listOf(
                Cue(1_000, 3_000, "第一句\n译文"),
                Cue(5_000, 7_000, "第二句"),
                Cue(20_000, 22_000, "第三句\n第三句"),
                Cue(23_000, 24_000, " "),
            ),
        ).lines.filterIsInstance<SyncedLine>()
        assertEquals(3, lines.size)
        assertEquals("第一句", lines[0].content)
        assertEquals("译文", lines[0].translation)
        // 句间 2s：结束延到下一句开始，不提前切行
        assertEquals(5_000, lines[0].end)
        assertNull(lines[1].translation)
        // 句间 13s：保持原结束，中间呼吸点
        assertEquals(7_000, lines[1].end)
        // 翻译与正文相同则不带翻译
        assertNull(lines[2].translation)
    }

    @Test
    fun rtlLineGetsRightAlignedPauseDots() {
        val steps = previewSteps(listOf(Cue(8_000, 10_000, "مرحبا بالعالم")))
        assertTrue(steps[0] is PreviewStep.Pause)
        assertTrue((steps[0] as PreviewStep.Pause).isRightAligned)
        assertTrue(isRtlText("مرحبا"))
        assertFalse(isRtlText("こんにちは"))
        assertFalse(isRtlText("123 一句"))
    }
}
