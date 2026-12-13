package com.nlhaiuy.asplayer.diagnostics

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 可选调试日志：设置「诊断」里开关，默认关。开启后关键路径（导航、网络、
 * 数据迁移/清理、在线列表刷新/过滤）写到应用文件目录 debug/debug.log，
 * 带时间戳/级别/标签，超过 1MB 轮换一份 debug.1.log。
 * 关闭时零开销：[log] 先判开关，消息用 lambda 传入，关时不拼字符串。
 * 网络日志只记方法/主机/路径/状态码/耗时，不记查询参数与请求头，
 * 因此不会带上 token、密码等敏感信息。与崩溃日志（[CrashLog]）分开存。
 */
object DebugLog {
    private const val MAX_BYTES = 1024 * 1024L

    @Volatile
    var enabled: Boolean = false

    @Volatile
    private var dir: File? = null

    fun init(context: Context) {
        // 日志初始化绝不能拖垮启动：attachBaseContext 阶段 Context 可能尚未就绪
        runCatching { dir = File(context.filesDir, "debug") }
    }

    /** 关时直接返回，[message] 不求值。 */
    inline fun log(tag: String, level: String = "D", message: () -> String) {
        if (!enabled) return
        write(tag, level, message())
    }

    @PublishedApi
    @Synchronized
    internal fun write(tag: String, level: String, message: String) {
        // 同一条也进记录器，标记文件里能看到当时的导航、网络与列表刷新
        UiRecorder.record(tag) { message }
        val directory = dir ?: return
        runCatching {
            directory.mkdirs()
            val file = File(directory, "debug.log")
            if (file.length() > MAX_BYTES) {
                val rotated = File(directory, "debug.1.log")
                rotated.delete()
                file.renameTo(rotated)
            }
            val time = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
            file.appendText("$time $level/$tag: $message\n")
        }
    }

    /** 全部日志文本（轮换份在前），没有则空串。 */
    fun read(): String {
        val directory = dir ?: return ""
        return listOf("debug.1.log", "debug.log")
            .map { File(directory, it) }
            .filter { it.exists() }
            .joinToString("") { runCatching { it.readText() }.getOrDefault("") }
    }

    fun sizeBytes(): Long {
        val directory = dir ?: return 0
        return listOf("debug.1.log", "debug.log").sumOf { File(directory, it).length() }
    }

    @Synchronized
    fun clear() {
        val directory = dir ?: return
        listOf("debug.1.log", "debug.log").forEach { File(directory, it).delete() }
    }
}
