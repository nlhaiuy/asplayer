package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.Cue
import com.nlhaiuy.asplayer.ui.LyricStep
import com.nlhaiuy.asplayer.ui.currentStepIndex
import com.nlhaiuy.asplayer.ui.cuesToLyricLines
import com.nlhaiuy.asplayer.ui.previewSteps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 歌词预览步进（Sona steps）：首行前/句间间隔 >5s 才插入空白停顿步。 */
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
        assertTrue(steps[0] is LyricStep.Pause)
        assertEquals(0L, steps[0].startMs)
        assertTrue(steps[1] is LyricStep.Line)
        // 句间 2s 不插停顿步，上一句转暗留在原地
        assertTrue(steps[2] is LyricStep.Line)
        assertTrue(steps[3] is LyricStep.Pause)
        assertEquals(14_000L, steps[3].startMs)
        assertTrue(steps[4] is LyricStep.Line)
    }

    @Test
    fun shortIntroStartsWithLineAndBlankCuesSkipped() {
        val steps = previewSteps(listOf(Cue(3_000, 5_000, " "), Cue(4_000, 6_000, "一句")))
        assertEquals(1, steps.size)
        assertTrue(steps[0] is LyricStep.Line)
    }

    @Test
    fun cuesConvertToLyricLinesWithTranslationAndHeldEnd() {
        val lines = cuesToLyricLines(
            listOf(
                Cue(1_000, 3_000, "第一句\n译文"),
                Cue(5_000, 7_000, "第二句"),
                Cue(20_000, 22_000, "第三句\n第三句"),
                Cue(23_000, 24_000, " "),
            ),
        )
        assertEquals(3, lines.size)
        assertEquals("第一句", lines[0].content)
        assertEquals("译文", lines[0].translation)
        // 句间 2s：结束延到下一句开始，不提前切行
        assertEquals(5_000L, lines[0].endMs)
        assertNull(lines[1].translation)
        // 句间 13s：保持原结束，中间空白停顿步
        assertEquals(7_000L, lines[1].endMs)
        // 翻译与正文相同则不带翻译
        assertNull(lines[2].translation)
    }

    @Test
    fun currentStepFollowsPosition() {
        val steps = previewSteps(
            listOf(
                Cue(8_000, 10_000, "第一句"),
                Cue(12_000, 14_000, "第二句"),
                Cue(25_000, 27_000, "第三句"),
            ),
        )
        // 步序：停顿步、第一句、第二句、停顿步、第三句
        assertEquals(0, currentStepIndex(steps, 0))
        assertEquals(1, currentStepIndex(steps, 8_000))
        // 短停顿延尾：11s 仍是第一句
        assertEquals(1, currentStepIndex(steps, 11_000))
        assertEquals(2, currentStepIndex(steps, 12_000))
        assertEquals(3, currentStepIndex(steps, 20_000))
        assertEquals(4, currentStepIndex(steps, 99_000))
    }
}
