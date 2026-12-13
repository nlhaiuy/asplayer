package com.nlhaiuy.asplayer.diagnostics

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.nlhaiuy.asplayer.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 点“标记”时把缓冲区存成一份文件：应用内一份（设置页分享），“下载/asplayer”一份。 */
object UiMarks {
    private const val MAX = 10
    private const val PREFIX = "ui-"

    class Saved(val name: String, val inDownloads: Boolean)

    /** 文件读写，须在 IO 线程调用。[events] 由调用方在点击瞬间取好。 */
    fun save(context: Context, events: List<String>): Saved {
        val now = Date()
        val name = "$PREFIX${SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(now)}.txt"
        val text = buildString {
            appendLine("标记时间：${SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(now)}")
            appendLine("asplayer ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine(environment(context))
            appendLine()
            events.forEach(::appendLine)
        }
        val dir = dir(context).apply { mkdirs() }
        File(dir, name).writeText(text)
        list(context).drop(MAX).forEach { it.delete() }
        val inDownloads = runCatching { DownloadFiles.write(context, name, text) }.isSuccess
        runCatching { DownloadFiles.prune(context, PREFIX, MAX) }
        return Saved(name, inDownloads)
    }

    /** 影响界面表现的环境参数。 */
    private fun environment(context: Context): String {
        val metrics = context.resources.displayMetrics
        val animator = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        return "屏幕 ${metrics.widthPixels}x${metrics.heightPixels} 密度=${metrics.density} " +
            "字体缩放=${context.resources.configuration.fontScale} 动画时长缩放=$animator"
    }

    private fun dir(context: Context) = File(context.filesDir, "debug/marks")

    /** 应用内的标记文件，最新在前。 */
    fun list(context: Context): List<File> =
        dir(context).listFiles { f -> f.name.startsWith(PREFIX) }?.sortedByDescending { it.name }.orEmpty()
}
