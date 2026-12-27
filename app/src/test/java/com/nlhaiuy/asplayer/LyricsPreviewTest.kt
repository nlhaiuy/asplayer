package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.Cue
import com.nlhaiuy.asplayer.ui.LYRICS_ITEM_SPACING_DP
import com.nlhaiuy.asplayer.ui.LYRICS_TRANSLATION_GAP_DP
import com.nlhaiuy.asplayer.ui.LyricStep
import com.nlhaiuy.asplayer.ui.currentStepIndex
import com.nlhaiuy.asplayer.ui.cuesToLyricLines
import com.nlhaiuy.asplayer.ui.lyricLineHeightSp
import com.nlhaiuy.asplayer.ui.lyricStepBottomPaddingDp
import com.nlhaiuy.asplayer.ui.lyricTranslationLineHeightSp
import com.nlhaiuy.asplayer.ui.previewSteps
import com.nlhaiuy.asplayer.ui.subtitleCommonDirPrefix
import com.nlhaiuy.asplayer.ui.subtitleRowParts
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
    fun lyricSpacingAndLineHeightsAreConstantAcrossSizes() {
        // 条目间隔恒定 16dp（文本盒内缩裁掉后即墨迹间距），不随字号/条目形态变
        assertEquals(16f, LYRICS_ITEM_SPACING_DP, 0f)
        assertEquals(8f, LYRICS_TRANSLATION_GAP_DP, 0f)
        // 行高显式 1.35 倍字号，三档字号同倍率；翻译 0.55 倍字号同行高倍率
        for (size in listOf(18f, 22f, 28f)) {
            assertEquals(size * 1.35f, lyricLineHeightSp(size), 0.001f)
            assertEquals(size * 0.55f * 1.35f, lyricTranslationLineHeightSp(size), 0.001f)
        }
    }

    @Test
    fun pauseStepAddsNoExtraSpacing() {
        // 条目间间隔只由歌词行底部 padding 给；停顿步零高且不带间隔，
        // 长停顿处与普通相邻行同距（此前停顿步占一行高，截图墨迹间距 70dp 对 24.5dp）
        assertEquals(16f, lyricStepBottomPaddingDp(isPause = false, isLast = false), 0f)
        assertEquals(0f, lyricStepBottomPaddingDp(isPause = true, isLast = false), 0f)
        assertEquals(0f, lyricStepBottomPaddingDp(isPause = false, isLast = true), 0f)
        // 条目内换行行距是行高 1.35 倍，与条目间 16dp 间隔是两回事，不互改
        assertEquals(22f * 1.35f, lyricLineHeightSp(22f), 0.001f)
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

    @Test
    fun subtitleRowPartsSplitsFileNameAndDir() {
        // 无目录：标题即文件名，无副标题
        assertEquals("Tr_01.vtt" to null, subtitleRowParts("Tr_01.vtt", ""))
        // 单层目录且为共同根目录：副标题去掉根目录后为空
        assertEquals(
            "Tr_01.vtt" to null,
            subtitleRowParts("作品标题/Tr_01.vtt", "作品标题"),
        )
        // 多层：副标题保留根目录之下的目录
        assertEquals(
            "Tr_01.vtt" to "本篇/第一章",
            subtitleRowParts("作品标题/本篇/第一章/Tr_01.vtt", "作品标题"),
        )
        // 无共同前缀时副标题为完整目录
        assertEquals(
            "Tr_01.vtt" to "甲/乙",
            subtitleRowParts("甲/乙/Tr_01.vtt", ""),
        )
    }

    @Test
    fun subtitleCommonDirPrefixFindsSharedRoot() {
        // 根目录同名（作品标题）为共同前缀
        assertEquals(
            "作品标题",
            subtitleCommonDirPrefix(
                listOf("作品标题/本篇/Tr_01.vtt", "作品标题/特典/Tr_02.vtt"),
            ),
        )
        // 全部同目录：共同前缀即该目录，副标题全空、靠文件名区分
        assertEquals(
            "作品标题/本篇",
            subtitleCommonDirPrefix(listOf("作品标题/本篇/Tr_01.vtt", "作品标题/本篇/Tr_02.vtt")),
        )
        // 无共同目录 / 空表 / 无目录文件混入
        assertEquals("", subtitleCommonDirPrefix(listOf("甲/Tr_01.vtt", "乙/Tr_02.vtt")))
        assertEquals("", subtitleCommonDirPrefix(emptyList()))
        assertEquals("", subtitleCommonDirPrefix(listOf("Tr_01.vtt", "甲/Tr_02.vtt")))
        // 目录名互为前缀但非同一层（甲 vs 甲乙）不算共同
        assertEquals("", subtitleCommonDirPrefix(listOf("甲/Tr_01.vtt", "甲乙/Tr_02.vtt")))
    }
}
