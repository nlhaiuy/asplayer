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
 * 崩溃记录：把未捕获异常的堆栈写到“下载/asplayer”目录，启动即闪退时不进应用也能拿到。
 * 写完仍交给系统原来的处理器，闪退行为和系统记录不变。只覆盖 Java/Kotlin 异常，不含 native 崩溃与 ANR。
 * Android 10 以下没有免权限写下载目录的接口，写到应用的外部文件目录。
 */
object CrashLog {
    fun install(context: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // 记录本身出任何问题都不能影响原有的崩溃处理
            runCatching { write(context, report(thread, error)) }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun report(thread: Thread, error: Throwable): String = buildString {
        appendLine("asplayer ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("线程：${thread.name}")
        appendLine()
        append(error.stackTraceToString())
    }

    private fun write(context: Context, text: String) {
        val name = "crash-${SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date())}.txt"
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            context.getExternalFilesDir(null)?.let { File(it, name).writeText(text) }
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
    }
}
