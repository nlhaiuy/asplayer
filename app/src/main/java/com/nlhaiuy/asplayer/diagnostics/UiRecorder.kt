package com.nlhaiuy.asplayer.diagnostics

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 界面问题记录器的内存环形缓冲：只保留最近 [WINDOW_MS] 的界面事件（页面栈、返回手势、转场、
 * Pager、指示器、触摸、掉帧），看到异常时点“标记”才落盘。跟“调试日志”同一个开关，
 * 关闭时不记录、不拼字符串，并清空缓冲。
 */
object UiRecorder {
    const val WINDOW_MS = 30_000L
    const val MAX_ENTRIES = 3000

    private class Entry(val time: Long, val tag: String, val message: String)

    private val entries = ArrayDeque<Entry>()

    @Volatile
    var enabled: Boolean = false
        set(value) {
            field = value
            if (!value) clear()
        }

    inline fun record(tag: String, message: () -> String) {
        if (enabled) add(System.currentTimeMillis(), tag, message())
    }

    @Synchronized
    fun add(now: Long, tag: String, message: String) {
        entries.addLast(Entry(now, tag, message))
        trim(now)
    }

    /** 最近 [WINDOW_MS] 的事件，按时间顺序，每行带时分秒毫秒（和屏幕角标对得上）。 */
    @Synchronized
    fun snapshot(now: Long = System.currentTimeMillis()): List<String> {
        trim(now)
        val format = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        return entries.map { "${format.format(Date(it.time))} ${it.tag}: ${it.message}" }
    }

    @Synchronized
    fun clear() = entries.clear()

    private fun trim(now: Long) {
        while (entries.isNotEmpty() && (entries.size > MAX_ENTRIES || entries.first().time < now - WINDOW_MS)) {
            entries.removeFirst()
        }
    }
}
