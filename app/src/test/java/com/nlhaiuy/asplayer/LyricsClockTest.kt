package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.LyricsPlaybackClock
import com.nlhaiuy.asplayer.core.Playhead
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 歌词位置时钟（Sona LyricsPlaybackClock 同机制）：逐帧推进、读数微调、跳变跟跳、暂停保持。 */
class LyricsClockTest {
    private var frame = 0L

    private fun playhead(
        positionMs: Long,
        advancing: Boolean = true,
        speed: Float = 1f,
        durationMs: Long = 0L,
        jumps: Int = 0,
    ) = Playhead(positionMs, advancing, speed, durationMs, jumps)

    /** 推进一帧（16ms），返回时钟位置。 */
    private fun LyricsPlaybackClock.next(
        positionMs: Long,
        advancing: Boolean = true,
        speed: Float = 1f,
        durationMs: Long = 0L,
        jumps: Int = 0,
        scrubMs: Long? = null,
    ): Long {
        frame += 16_000_000L
        return update(playhead(positionMs, advancing, speed, durationMs, jumps), frame, scrubMs)
    }

    @Test
    fun movesEveryFrameEvenWhenReadingStandsStill() {
        val clock = LyricsPlaybackClock()
        frame = 0L
        assertEquals(1_000L, clock.reset(playhead(1_000), null))
        // 首帧只定帧时刻（elapsed 为 0），之后每帧推进
        var previous = clock.next(1_000)
        assertEquals(1_000L, previous)
        // 播放器读数 200ms 才写一次：帧间位置照样推进，不停滞
        repeat(12) {
            val now = clock.next(1_000)
            assertTrue(now > previous)
            previous = now
        }
    }

    @Test
    fun neverStepsBackOnSmallCorrections() {
        val clock = LyricsPlaybackClock()
        frame = 0L
        clock.reset(playhead(10_000), null)
        var previous = 10_000L
        // 真实位置每帧 +16，读数每 5 帧跳一次且带 ±30ms 抖动
        for (i in 1..100) {
            val reading = 10_000L + (i / 5) * 80L + if (i % 10 == 0) -30L else 0L
            val now = clock.next(reading)
            assertTrue("frame $i: $now < $previous", now >= previous)
            previous = now
        }
        // 100 帧 ≈ 1600ms，时钟应大致跟上真实位置
        assertTrue(previous in 11_400L..11_800L)
    }

    @Test
    fun trimIsCappedAndCatchesUpGradually() {
        val clock = LyricsPlaybackClock()
        frame = 0L
        clock.reset(playhead(0), null)
        // 播放器实际在 400ms 处（差 400，未到跟丢阈值）：不瞬移，步速最多 +8% 追赶
        var previous = clock.next(400)
        assertTrue(previous < 100L)
        repeat(200) { i ->
            val reading = 400L + (i + 2) * 16L
            val now = clock.next(reading)
            assertTrue(now >= previous)
            previous = now
        }
        // 约 3.2 秒后应基本追上（真实位置约 3632）
        assertTrue(previous in 3_400L..3_700L)
    }

    @Test
    fun lostReadingSnapsToPlayer() {
        val clock = LyricsPlaybackClock()
        frame = 0L
        clock.reset(playhead(1_000), null)
        clock.next(1_016)
        // 无跳变通知却差超过 1000ms：立刻回到播放器位置
        assertEquals(5_000L, clock.next(5_000))
    }

    @Test
    fun jumpGoesAtOnceBackwardsToo() {
        val clock = LyricsPlaybackClock()
        frame = 0L
        clock.reset(playhead(30_000, jumps = 3), null)
        clock.next(30_016, jumps = 3)
        assertEquals(5_000L, clock.next(5_000, jumps = 4))
    }

    @Test
    fun scrubIsFollowedExactly() {
        val clock = LyricsPlaybackClock()
        frame = 0L
        clock.reset(playhead(30_000), null)
        assertEquals(12_345L, clock.next(30_016, scrubMs = 12_345))
        assertEquals(12_000L, clock.next(30_032, scrubMs = 12_000))
    }

    @Test
    fun stoppingHoldsSlightlyAheadButNotFar() {
        val clock = LyricsPlaybackClock()
        frame = 0L
        clock.reset(playhead(10_000), null)
        repeat(5) { clock.next(10_000) }
        val held = clock.next(10_000, advancing = false)
        // 停下时超前约 5 帧（80ms），在 150ms 内：保持不回退
        assertTrue(held > 10_000L)
        assertEquals(held, clock.next(10_000, advancing = false))
        // 停下时播放器位置远在后面（>150ms）：回到播放器位置
        assertEquals(9_000L, clock.next(9_000, advancing = false))
        // 停下时播放器位置在前面：跟上
        assertEquals(9_500L, clock.next(9_500, advancing = false))
    }

    @Test
    fun speedScalesAdvanceAndDurationCaps() {
        val clock = LyricsPlaybackClock()
        frame = 0L
        clock.reset(playhead(0, speed = 2f, durationMs = 1_000), null)
        var now = 0L
        repeat(10) { i -> now = clock.next((i + 1) * 32L, speed = 2f, durationMs = 1_000) }
        // 10 帧 × 16ms × 2 倍速 ≈ 320ms
        assertTrue(now in 300L..340L)
        repeat(100) { i -> now = clock.next(320L + (i + 1) * 32L, speed = 2f, durationMs = 1_000) }
        assertEquals(1_000L, now)
    }

    @Test
    fun staleReadingDropsTrim() {
        val clock = LyricsPlaybackClock()
        frame = 0L
        clock.reset(playhead(0), null)
        // 先制造正微调（读数超前 200ms）
        clock.next(200)
        // 读数长时间不变（>1000ms）：微调清零，步速回到 1.0，不再越跑越快
        var previous = 0L
        var lastDelta = 0L
        repeat(100) {
            val now = clock.next(200)
            lastDelta = now - previous
            previous = now
        }
        assertTrue(lastDelta in 15L..17L)
    }
}
