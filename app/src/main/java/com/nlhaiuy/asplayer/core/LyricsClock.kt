package com.nlhaiuy.asplayer.core

import kotlin.math.abs

/**
 * 某一瞬间播放器在哪里、如何移动（Sona Playhead 同机制）：
 * [jumps] 计 seek/切歌/循环等「去了别处」的次数，让跟随者区分跳变与播放器自身的小修正。
 */
data class Playhead(
    val positionMs: Long,
    /** 是否真正在推进：有声音输出才算，缓冲/未开始不算。 */
    val isAdvancing: Boolean,
    val speed: Float,
    /** 0 表示未知。 */
    val durationMs: Long,
    val jumps: Int,
)

/**
 * 歌词绘制用的时间，逐帧推进（Sona LyricsPlaybackClock 同机制、asplayer 自己的代码）。
 *
 * 播放器的读数是它上次写下的时刻，不是现在：逐帧直读会停几帧再跳一格，逐字填充随之
 * 一顿一顿。所以播放中这个时间随帧按播放器速度一直走，播放器读数只微调步速
 * （快/慢一点）与之对齐：只有刚变化的读数才说明播放器在哪，并按半帧前计。
 * 时间不停滞、不后退；后退只发生在播放器明说跳变（[Playhead.jumps] 变化）或拖进度时。
 * 停下时停在播放器处——保留停下瞬间超前一帧的位置。
 */
class LyricsPlaybackClock {
    private var previousFrameNanos = Long.MIN_VALUE
    private var positionMs = 0.0
    private var jumps = Int.MIN_VALUE
    private var previousReadingMs = Long.MIN_VALUE

    /** 比播放器速度快（负为慢）多少，用来与播放器对齐。 */
    private var trim = 0.0
    private var sinceFreshReadingMs = 0.0

    fun reset(playhead: Playhead, scrubPositionMs: Long?): Long {
        val reading = (scrubPositionMs ?: playhead.positionMs).coerceAtLeast(0L)
        positionMs = reading.toDouble()
        jumps = playhead.jumps
        previousReadingMs = reading
        previousFrameNanos = Long.MIN_VALUE
        trim = 0.0
        sinceFreshReadingMs = 0.0
        return reading
    }

    fun update(playhead: Playhead, frameTimeNanos: Long, scrubPositionMs: Long?): Long {
        val reading = (scrubPositionMs ?: playhead.positionMs).coerceAtLeast(0L)
        val previous = previousFrameNanos
        previousFrameNanos = frameTimeNanos
        val elapsedMs = if (previous == Long.MIN_VALUE || frameTimeNanos <= previous) {
            0.0
        } else {
            (frameTimeNanos - previous) / NANOS_PER_MILLISECOND
        }
        val jumped = playhead.jumps != jumps
        jumps = playhead.jumps
        val isFresh = reading != previousReadingMs
        previousReadingMs = reading
        when {
            scrubPositionMs != null || jumped -> {
                positionMs = reading.toDouble()
                trim = 0.0
            }
            !playhead.isAdvancing -> {
                trim = 0.0
                if (reading >= positionMs || positionMs - reading > IN_STEP_MS) {
                    positionMs = reading.toDouble()
                }
            }
            else -> {
                val speed = playhead.speed.takeIf { it.isFinite() && it > 0f }?.toDouble() ?: 1.0
                positionMs += elapsedMs * speed * (1.0 + trim)
                if (isFresh) {
                    sinceFreshReadingMs = 0.0
                    // 读数是自上一帧以来某刻写下的：按半帧前计。
                    val errorMs = reading + elapsedMs / 2 * speed - positionMs
                    if (abs(errorMs) > LOST_MS) {
                        positionMs = reading.toDouble()
                        trim = 0.0
                    } else {
                        trim = (errorMs / CATCH_UP_MS).coerceIn(-MAX_TRIM, MAX_TRIM)
                    }
                } else {
                    sinceFreshReadingMs += elapsedMs
                    if (sinceFreshReadingMs > STALE_MS) trim = 0.0
                }
            }
        }
        if (playhead.durationMs > 0L) {
            positionMs = positionMs.coerceAtMost(playhead.durationMs.toDouble())
        }
        return positionMs.toLong()
    }

    private companion object {
        const val NANOS_PER_MILLISECOND = 1_000_000.0

        /** 停下时最多可超前播放器多少——停下瞬间走到的位置。 */
        const val IN_STEP_MS = 150.0

        /** 无跳变通知却差这么多，视为跟丢：立刻回到播放器位置。 */
        const val LOST_MS = 1_000.0

        /** 与播放器的差用这么久补齐——不慌不忙，步速变化看不出来。 */
        const val CATCH_UP_MS = 500.0

        /** 步速微调上限：一个字唱快/慢 8% 看不出来。 */
        const val MAX_TRIM = 0.08

        /** 读数这么久不变就不再说明问题：步速回到播放器自身，直到新读数来。 */
        const val STALE_MS = 1_000.0
    }
}
