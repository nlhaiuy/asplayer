package com.nlhaiuy.asplayer.diagnostics

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.nlhaiuy.asplayer.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 崩溃记录：把未捕获异常的堆栈写到“下载/asplayer”目录，启动即闪退时不进应用也能拿到；
 * 同时写一份到应用文件目录 crash/（保留最近 [MAX] 次），设置页可查看/复制/分享，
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
            // 启动时清理超量旧文件（旧版本崩溃循环可能留了几百份）
            runCatching { logs(appContext).drop(MAX).forEach { it.delete() } }
            runCatching { pruneDownloads(appContext) }
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                // 记录本身出任何问题都不能影响原有的崩溃处理
                runCatching { write(appContext, report(thread, error)) }
                previous?.uncaughtException(thread, error)
            }
        }
    }

    /** “下载/asplayer”只保留最近 [MAX] 份崩溃文件，其余删除。 */
    private fun pruneDownloads(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            context.getExternalFilesDir(null)?.listFiles { f ->
                f.name.startsWith("crash-") && f.name.endsWith(".txt")
            }?.sortedByDescending { it.name }?.drop(MAX)?.forEach { it.delete() }
            return
        }
        val resolver = context.contentResolver
        val uris = mutableListOf<android.net.Uri>()
        resolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.RELATIVE_PATH} LIKE ? AND ${MediaStore.Downloads.DISPLAY_NAME} LIKE ?",
            arrayOf("${Environment.DIRECTORY_DOWNLOADS}/asplayer%", "crash-%.txt"),
            "${MediaStore.Downloads.DATE_ADDED} DESC",
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
            while (cursor.moveToNext()) {
                uris += android.content.ContentUris.withAppendedId(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI, cursor.getLong(idColumn),
                )
            }
        }
        uris.drop(MAX).forEach { runCatching { resolver.delete(it, null, null) } }
    }

    private fun report(thread: Thread, error: Throwable): String = buildString {
        appendLine("时间：${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())}")
        appendLine("asplayer ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("线程：${thread.name} (${thread.id})")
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
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            runCatching {
                context.getExternalFilesDir(null)?.let { File(it, name).writeText(text) }
                pruneDownloads(context)
            }
            return
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/asplayer")
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
        resolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
        runCatching { pruneDownloads(context) }
    }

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
