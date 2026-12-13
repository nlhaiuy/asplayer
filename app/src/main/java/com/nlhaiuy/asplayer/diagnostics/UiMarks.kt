package com.nlhaiuy.asplayer.diagnostics

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.nlhaiuy.asplayer.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 把缓冲区存成一份标记文件：应用内一份（设置页分享），“下载/asplayer”一份。 */
object UiMarks {
    /** 手动和自动各保留这么多份，自动记录不会把手动的挤掉。 */
    private const val MAX = 10
    private const val MANUAL = "ui-"
    private const val AUTO = "uiauto-"

    class Saved(val name: String, val file: File, val download: Uri?)

    /** 文件读写，须在 IO 线程调用。[events] 由调用方在触发瞬间取好。 */
    fun save(context: Context, reason: String, events: List<String>, auto: Boolean): Saved {
        val now = Date()
        val prefix = if (auto) AUTO else MANUAL
        val name = "$prefix${SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(now)}.txt"
        val text = buildString {
            appendLine("标记时间：${SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(now)}")
            appendLine("触发方式：$reason")
            appendLine("asplayer ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine(environment(context))
            appendLine()
            appendLine("== 摘要 ==")
            summarizeUiEvents(events).forEach(::appendLine)
            appendLine()
            appendLine("== 最近 ${UiRecorder.WINDOW_MS / 1000} 秒 ==")
            events.forEach(::appendLine)
        }
        val dir = dir(context).apply { mkdirs() }
        val file = File(dir, name).apply { writeText(text) }
        list(context).filter { it.name.startsWith(prefix) }.drop(MAX).forEach { it.delete() }
        val download = runCatching { DownloadFiles.write(context, name, text) }.getOrNull()
        runCatching { DownloadFiles.prune(context, prefix, MAX) }
        return Saved(name, file, download)
    }

    /** 事后补充问题类型，写在文件第一行。 */
    fun categorize(context: Context, saved: Saved, category: String) {
        val text = "问题类型：$category\n" + saved.file.readText()
        saved.file.writeText(text)
        saved.download?.let { DownloadFiles.overwrite(context, it, text) }
    }

    /** 影响界面表现的环境参数。 */
    private fun environment(context: Context): String {
        val metrics = context.resources.displayMetrics
        val animator = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        return "屏幕 ${metrics.widthPixels}x${metrics.heightPixels} 密度=${metrics.density} " +
            "字体缩放=${context.resources.configuration.fontScale} 动画时长缩放=$animator"
    }

    private fun dir(context: Context) = File(context.filesDir, "debug/marks")

    /** 应用内的标记文件（手动和自动），最新在前。 */
    fun list(context: Context): List<File> =
        dir(context).listFiles()?.sortedByDescending { it.name.substringAfter('-') }.orEmpty()
}
