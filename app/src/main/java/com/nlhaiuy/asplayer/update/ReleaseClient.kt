package com.nlhaiuy.asplayer.update

import android.content.Context
import com.nlhaiuy.asplayer.BuildConfig
import com.nlhaiuy.asplayer.core.Files
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class Release(val versionCode: Int, val name: String, val url: String)

/** 阻塞式网络操作，须在后台线程调用。 */
object ReleaseClient {
    private const val LATEST = "https://api.github.com/repos/nlhaiuy/asplayer/releases/latest"

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "ASPlayer")
        }

    /** 尚无任何发布时返回 null。 */
    fun latest(): Release? {
        val connection = open(LATEST)
        try {
            if (connection.responseCode == 404) return null
            if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
            val json = JSONObject(connection.inputStream.bufferedReader().readText())
            val assets = json.getJSONArray("assets")
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                val code = Files.apkVersionCode(asset.getString("name")) ?: continue
                return Release(code, json.getString("tag_name"), asset.getString("browser_download_url"))
            }
            return null
        } finally {
            connection.disconnect()
        }
    }

    private fun updatesDir(context: Context) = File(context.cacheDir, "updates")

    /** 缓存里比当前版本新的完整安装包：版本名与文件；过期的顺手删掉。 */
    fun pending(context: Context): Pair<String, File>? {
        for (apk in updatesDir(context).listFiles().orEmpty()) {
            val code = Files.apkVersionCode(apk.name) ?: continue
            if (code <= BuildConfig.VERSION_CODE) {
                apk.delete()
                continue
            }
            val info = context.packageManager.getPackageArchiveInfo(apk.path, 0) ?: continue
            if (isValid(context, apk, Release(code, "", ""))) return "v${info.versionName}" to apk
        }
        return null
    }

    fun download(context: Context, release: Release, onProgress: (Float) -> Unit): File {
        val dir = updatesDir(context).apply { mkdirs() }
        val target = File(dir, "asplayer-${release.versionCode}.apk")
        if (target.exists() && isValid(context, target, release)) return target
        dir.listFiles()?.forEach { it.delete() }
        val temp = File(dir, "download.tmp")
        val connection = open(release.url)
        try {
            if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var shown = 0
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        val percent = if (total > 0) (done * 100 / total).toInt() else 0
                        if (percent != shown) {
                            shown = percent
                            onProgress(percent / 100f)
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        if (!temp.renameTo(target) || !isValid(context, target, release)) {
            target.delete()
            throw IOException("安装包校验失败")
        }
        return target
    }

    /** 包名和版本须相符；签名一致性由系统在安装时强制检查。 */
    @Suppress("DEPRECATION")
    private fun isValid(context: Context, apk: File, release: Release): Boolean {
        val info = context.packageManager.getPackageArchiveInfo(apk.path, 0) ?: return false
        return info.packageName == context.packageName && info.versionCode == release.versionCode
    }
}
