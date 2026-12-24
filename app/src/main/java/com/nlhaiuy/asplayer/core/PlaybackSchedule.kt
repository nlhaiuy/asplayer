package com.nlhaiuy.asplayer.core

import kotlin.math.ceil

/**
 * 播放服务定点调度推算：定时关闭、A-B 循环、进度保存与下一首预加载
 * 都按「距目标还有多久」算一次唤醒，不再 200ms 轮询监控。
 * 事件（播放/暂停/拖动/倍速/切歌/设置变化）到达时重排。
 */
object PlaybackSchedule {
    /** 播放中进度低频定点保存间隔：事件保存之外防进程被杀丢进度，5 秒一次足够。 */
    const val SAVE_INTERVAL_MS = 5_000L

    /** 定时关闭淡出音量：剩余时间占淡出时长的比例，淡出窗外为 1。 */
    fun sleepVolume(leftMs: Long, fadeMs: Long): Float =
        if (fadeMs <= 0) 1f else (leftMs.toFloat() / fadeMs).coerceIn(0f, 1f)

    /**
     * 距播放位置到达 [targetMs] 还有多久（真实时间，已除倍速，向上取整防提前唤醒）。
     * 没在播或倍速无效返回 null（等事件重排）；已到达返回 0。
     */
    fun delayUntilPosition(
        targetMs: Long,
        positionMs: Long,
        speed: Float,
        playing: Boolean,
    ): Long? {
        if (!playing || speed <= 0f) return null
        if (positionMs >= targetMs) return 0L
        return ceil((targetMs - positionMs) / speed.toDouble()).toLong().coerceAtLeast(1L)
    }

    /**
     * 秒级倒计时下一次刷新还要等多久（审计 44）：显示是剩余毫秒向下取整到秒，
     * 只在跨过整秒边界时才变化，睡到边界后 1ms 再醒，不逐帧重组。
     * 剩余已到 0 时显示恒为 0，返回 1000 让调用方低频确认即可。
     */
    fun countdownDelayMs(remainingMs: Long): Long =
        if (remainingMs <= 0L) 1_000L else remainingMs % 1_000L + 1L

    /** 距下一次定点保存还有多久；从未保存过（lastSaveElapsedMs=0）立即到期。 */
    fun saveDelayMs(lastSaveElapsedMs: Long, nowElapsedMs: Long, intervalMs: Long = SAVE_INTERVAL_MS): Long =
        if (lastSaveElapsedMs <= 0L) 0L
        else (lastSaveElapsedMs + intervalMs - nowElapsedMs).coerceAtLeast(0L)
}
