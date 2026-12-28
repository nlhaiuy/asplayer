package com.nlhaiuy.asplayer.diagnostics

import android.content.Context
import android.os.Build
import com.nlhaiuy.asplayer.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 崩溃记录：把未捕获异常的堆栈写到“下载/asplayer”目录，启动即闪退时不进应用也能拿到
 * （下载目录其他应用可读，该副本写前经 [redact] 脱敏，审计 64）；
 * 同时写一份完整版到应用文件目录 crash/（保留最近 [MAX] 次），设置页可查看/复制/分享，
 * 下次启动若有没看过的记录会提示。
 * 写完仍交给系统原来的处理器，闪退行为和系统记录不变。只覆盖 Java/Kotlin 异常，不含 native 崩溃与 ANR。
 * Android 10 以下没有免权限写下载目录的接口，写到应用的外部文件目录。
 */
object CrashLog {
    private const val MAX = 5
    private const val UNSEEN = ".unseen"

    fun install(context: Context) {
        // 日志本身绝不能拖垮启动：任何一步失败都静默放弃
        runCatching {
            val appContext = context.applicationContext ?: context
            // 冷启动治本：attachBaseContext 只装 handler，清理超量旧文件
            // （含 MediaStore 查询）延迟到后台线程，不挡首帧
            Thread {
                runCatching { logs(appContext).drop(MAX).forEach { it.delete() } }
                runCatching { pruneDownloads(appContext) }
            }.start()
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                // 记录本身出任何问题都不能影响原有的崩溃处理
                runCatching { write(appContext, report(appContext, thread, error)) }
                previous?.uncaughtException(thread, error)
            }
        }
    }

    private fun report(context: Context, thread: Thread, error: Throwable): String = buildString {
        appendLine(context.getString(com.nlhaiuy.asplayer.R.string.crash_time, SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())))
        appendLine("asplayer ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine(context.getString(com.nlhaiuy.asplayer.R.string.crash_thread, thread.name, thread.id.toString()))
        appendLine()
        append(error.stackTraceToString())
    }

    private fun write(context: Context, text: String) {
        val now = System.currentTimeMillis()
        val name = "crash-${SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date(now))}.txt"
        // 应用内一份：轮换保留最近 MAX 次，并标记未看（启动提示用）
        runCatching {
            val dir = dir(context).apply { mkdirs() }
            File(dir, "crash-$now.txt").writeText(text)
            File(dir, UNSEEN).writeText(name)
            logs(context).drop(MAX).forEach { it.delete() }
        }
        runCatching { DownloadFiles.write(context, name, redact(text)) }
        runCatching { pruneDownloads(context) }
    }

    /**
     * 下载目录副本脱敏（审计 64）：堆栈帧保留，异常消息里可能带的
     * 本机路径、URL、token 形态字符串抹掉。应用内完整版不动，
     * 设置页分享走完整版（用户主动分享，诊断需要原文）。
     */
    internal fun redact(text: String): String = text
        .replace(Regex("""(?i)\bBearer\s+\S+"""), "Bearer ***")
        .replace(Regex("""(?i)\b(token|password|passwd|secret|authorization|cookie)\b\s*[:=]\s*\S+"""), "$1=***")
        .replace(Regex("""https?://\S+"""), "https://***")
        .replace(Regex("""(?:/storage|/data|/sdcard|/mnt)/[^\s:'")\]]*"""), "/***")
        .replace(Regex("""\b[A-Za-z0-9_-]{40,}\b"""), "***")

    /** “下载/asplayer”只保留最近 [MAX] 份崩溃文件。 */
    private fun pruneDownloads(context: Context) = DownloadFiles.prune(context, "crash-", MAX)

    private fun dir(context: Context): File = File(context.filesDir, "crash")

    /** 应用内的崩溃日志，最新在前。 */
    fun logs(context: Context): List<File> = runCatching {
        dir(context).listFiles { f -> f.name.startsWith("crash-") && f.name.endsWith(".txt") }
            ?.sortedByDescending { it.name }
            .orEmpty()
    }.getOrDefault(emptyList())

    /** 上次崩溃后还没看过（启动提示用）。 */
    fun hasUnseen(context: Context): Boolean = runCatching {
        File(dir(context), UNSEEN).exists() && logs(context).isNotEmpty()
    }.getOrDefault(false)

    fun markSeen(context: Context) {
        runCatching { File(dir(context), UNSEEN).delete() }
    }

    fun clear(context: Context) {
        runCatching {
            logs(context).forEach { it.delete() }
            markSeen(context)
            pruneDownloads(context)
        }
    }

    /** 日志文件名里的时间，格式化给列表显示。 */
    fun label(file: File): String {
        val millis = file.name.removePrefix("crash-").removeSuffix(".txt").toLongOrNull()
            ?: return file.name
        return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(millis))
    }
}
