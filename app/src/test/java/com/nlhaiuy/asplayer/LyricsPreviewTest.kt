package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.Cue
import com.nlhaiuy.asplayer.core.CueSyllable
import com.nlhaiuy.asplayer.core.Subtitles
import com.nlhaiuy.asplayer.ui.PreviewStep
import com.nlhaiuy.asplayer.ui.breathingDotLit
import com.nlhaiuy.asplayer.ui.breathingDotsEnter
import com.nlhaiuy.asplayer.ui.currentStepIndex
import com.nlhaiuy.asplayer.ui.cuesToLyricLines
import com.nlhaiuy.asplayer.ui.syllableFill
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
        // 句间 13s：保持原结束，中间呼吸点
        assertEquals(7_000L, lines[1].endMs)
        // 翻译与正文相同则不带翻译
        assertNull(lines[2].translation)
    }

    @Test
    fun enhancedLrcParsesWordTiming() {
        val cues = Subtitles.parse(
            "song.lrc",
            "[00:01.00]<00:01.00>あ<00:01.50>い<00:02.00>う\n[00:04.00]次の行",
        )
        assertEquals(2, cues.size)
        assertEquals("あいう", cues[0].text)
        assertEquals(
            listOf(
                CueSyllable(1_000, 1_500, "あ"),
                CueSyllable(1_500, 2_000, "い"),
                // 没有收尾时间的末字最多唱 1 秒（Sona）
                CueSyllable(2_000, 3_000, "う"),
            ),
            cues[0].syllables,
        )
        assertTrue(cues[1].syllables.isEmpty())
    }

    @Test
    fun vttInlineTimestampsParseWordTiming() {
        val cues = Subtitles.parse(
            "song.vtt",
            """
            WEBVTT

            00:00:01.000 --> 00:00:03.000
            <00:00:01.000>あ<00:00:01.500>い<00:00:02.000>う
            译文

            00:00:05.000 --> 00:00:06.000
            <v 声优>整行
            """.trimIndent(),
        )
        assertEquals(2, cues.size)
        assertEquals("あいう\n译文", cues[0].text)
        assertEquals(
            listOf(
                CueSyllable(1_000, 1_500, "あ"),
                CueSyllable(1_500, 2_000, "い"),
                CueSyllable(2_000, 3_000, "う"),
            ),
            cues[0].syllables,
        )
        assertEquals("整行", cues[1].text)
        assertTrue(cues[1].syllables.isEmpty())
    }

    @Test
    fun assKaraokeTagsParseWordTiming() {
        val cues = Subtitles.parse(
            "song.ass",
            """
            [Script Info]
            Title: test

            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,,{\k50}あ{\kf50}い{\ko100}う\N译文
            Dialogue: 0,0:00:05.00,0:00:06.00,Default,,0,0,0,,{\pos(10,10)}整行,含逗号
            """.trimIndent(),
        )
        assertEquals(2, cues.size)
        assertEquals("あいう\n译文", cues[0].text)
        assertEquals(
            listOf(
                CueSyllable(1_000, 1_500, "あ"),
                CueSyllable(1_500, 2_000, "い"),
                CueSyllable(2_000, 3_000, "う"),
            ),
            cues[0].syllables,
        )
        assertEquals("整行,含逗号", cues[1].text)
        assertTrue(cues[1].syllables.isEmpty())
    }

    @Test
    fun wordTimedCuesConvertToSyllableLines() {
        val lines = cuesToLyricLines(
            listOf(
                Cue(
                    1_000, 3_000, "あいう\n译文",
                    listOf(
                        CueSyllable(1_000, 1_500, "あ"),
                        CueSyllable(1_500, 2_000, "い"),
                        CueSyllable(2_000, 3_000, "う"),
                    ),
                ),
                Cue(5_000, 7_000, "整行"),
            ),
        )
        val karaoke = lines[0]
        assertEquals(3, karaoke.syllables.size)
        assertEquals("あいう", karaoke.content)
        assertEquals("译文", karaoke.translation)
        // heldUntilNext：行结束延到下一句，逐字时间不变
        assertEquals(5_000L, karaoke.endMs)
        assertEquals(3_000L, karaoke.syllables.last().endMs)
        // 无逐字时间的行整行计时，不均分冒充逐字
        assertTrue(lines[1].syllables.isEmpty())
        // 预览步进包含逐字行
        val steps = previewSteps(
            listOf(
                Cue(
                    1_000, 3_000, "あいう",
                    listOf(CueSyllable(1_000, 2_000, "あい"), CueSyllable(2_000, 3_000, "う")),
                ),
            ),
        )
        assertEquals(1, steps.size)
        assertTrue((steps[0] as PreviewStep.Line).line.syllables.isNotEmpty())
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

    @Test
    fun lrcLineEndsFollowSonaRules() {
        val cues = Subtitles.parse(
            "a.lrc",
            "[00:01.00]短间隔\n[00:03.00]长间奏前\n[00:30.00]原文\n[00:30.00]译文\n[00:32.00]最后",
        )
        assertEquals(listOf(2_999L, 7_000L, 31_999L, 36_000L), cues.map { it.endMs })
        assertEquals("原文\n译文", cues[2].text)
        // 长间奏：第二句 4 秒后结束，离下一句超过 5 秒，中间出呼吸点
        assertTrue(previewSteps(cues).any { it is PreviewStep.Pause && it.startMs == 7_000L })
    }

    @Test
    fun enhancedLrcTrailingStampClosesLastWordAndRepeatsShift() {
        val cues = Subtitles.parse("a.lrc", "[00:01.00][00:11.00]<00:01.00>la <00:01.40>la<00:02.50>")
        assertEquals(listOf(2_500L, 12_500L), cues.map { it.endMs })
        assertEquals(CueSyllable(11_400, 12_500, "la"), cues[1].syllables.last())
    }

    @Test
    fun syllableFillProgress() {
        val syllable = CueSyllable(1_000, 2_000, "あ")
        assertEquals(0f, syllableFill(syllable, 500), 0.001f)
        assertEquals(0.5f, syllableFill(syllable, 1_500), 0.001f)
        assertEquals(1f, syllableFill(syllable, 2_500), 0.001f)
    }

    @Test
    fun breathingDotsInvisibleAtPauseStartThenLightInOrder() {
        // 0:00 长前奏：整体显形为 0，槽位空白（同原库公式）
        assertEquals(0f, breathingDotsEnter(0, 8_000, 0), 0.001f)
        assertTrue(breathingDotsEnter(0, 8_000, 3_000) > 0.99f)
        // 三点依次点亮
        assertEquals(1f, breathingDotLit(0, 9_000, 3_000, 0), 0.001f)
        assertEquals(0f, breathingDotLit(0, 9_000, 3_000, 1), 0.001f)
        assertEquals(0.5f, breathingDotLit(0, 9_000, 4_500, 1), 0.001f)
        assertEquals(1f, breathingDotLit(0, 9_000, 9_000, 2), 0.001f)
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
        // 步序：呼吸点、第一句、第二句、呼吸点、第三句
        assertEquals(0, currentStepIndex(steps, 0))
        assertEquals(1, currentStepIndex(steps, 8_000))
        // 短停顿延尾：11s 仍是第一句
        assertEquals(1, currentStepIndex(steps, 11_000))
        assertEquals(2, currentStepIndex(steps, 12_000))
        assertEquals(3, currentStepIndex(steps, 20_000))
        assertEquals(4, currentStepIndex(steps, 99_000))
    }
}
