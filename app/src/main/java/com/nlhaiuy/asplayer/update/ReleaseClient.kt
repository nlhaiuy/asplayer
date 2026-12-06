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
    private const val SITE = "https://github.com/nlhaiuy/asplayer"
    private const val LATEST = "https://api.github.com/repos/nlhaiuy/asplayer/releases/latest"

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "ASPlayer")
        }

    /** 尚无任何发布时返回 null。API 被限流时改走网页上的最新发布页。 */
    fun latest(): Release? = try {
        fromApi()
    } catch (e: IOException) {
        runCatching { fromRedirect() }.getOrNull() ?: throw e
    }

    private fun fromApi(): Release? {
        val connection = open(LATEST)
        try {
            val code = connection.responseCode
            if (code == 404) return null
            if (code != 200) throw IOException(if (code == 403 || code == 429) "请求过于频繁（$code）" else "HTTP $code")
            val json = JSONObject(connection.inputStream.bufferedReader().readText())
            val assets = json.getJSONArray("assets")
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                val apk = Files.apkVersionCode(asset.getString("name")) ?: continue
                return Release(apk, json.getString("tag_name"), asset.getString("browser_download_url"))
            }
            return null
        } finally {
            connection.disconnect()
        }
    }

    /** 不经过 API：/releases/latest 会跳转到 /tag/<版本>，再从资源列表里找安装包。 */
    private fun fromRedirect(): Release? {
        val head = open("$SITE/releases/latest").apply { instanceFollowRedirects = false }
        val tag = try {
            head.getHeaderField("Location")?.substringAfterLast("/tag/", "")?.takeIf { it.isNotEmpty() }
        } finally {
            head.disconnect()
        } ?: return null
        val page = open("$SITE/releases/expanded_assets/$tag")
        val html = try {
            if (page.responseCode != 200) return null
            page.inputStream.bufferedReader().readText()
        } finally {
            page.disconnect()
        }
        val match = Regex("""href="([^"]*/(asplayer-\d+\.apk))"""").find(html) ?: return null
        val code = Files.apkVersionCode(match.groupValues[2]) ?: return null
        val href = match.groupValues[1]
        return Release(code, tag, if (href.startsWith("http")) href else "https://github.com$href")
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

    /** 断点续传：数据写在 .part 里，旁边的 .tag 记录服务器给的校验值，续传时用 If-Range 确认文件没变。 */
    fun download(context: Context, release: Release, onProgress: (Float) -> Unit): File {
        val dir = updatesDir(context).apply { mkdirs() }
        val target = File(dir, "asplayer-${release.versionCode}.apk")
        if (target.exists() && isValid(context, target, release)) return target
        val part = File(dir, "${target.name}.part")
        val tag = File(dir, "${target.name}.part.tag")
        // 其他版本的残留没用了；本版本的半成品留着续传
        dir.listFiles()?.forEach { if (it != part && it != tag) it.delete() }

        var offset = if (part.exists() && tag.exists()) part.length() else 0L
        val validator = if (offset > 0) tag.readText() else null
        if (validator == null) offset = 0

        fun request(start: Long): HttpURLConnection = open(release.url).apply {
            setRequestProperty("Accept-Encoding", "identity")
            if (start > 0) {
                setRequestProperty("Range", "bytes=$start-")
                setRequestProperty("If-Range", validator.orEmpty())
            }
        }

        var connection = request(offset)
        try {
            if (connection.responseCode == 416 && offset > 0) {
                connection.disconnect()
                part.delete(); tag.delete()
                offset = 0
                connection = request(0)
            }
            val status = connection.responseCode
            if (status != 200 && status != 206) throw IOException("HTTP $status")
            if (status == 200) offset = 0
            var total = connection.contentLengthLong
            if (status == 206) {
                val range = Regex("""bytes (\d+)-(\d+)/(\d+)""").find(connection.getHeaderField("Content-Range").orEmpty())
                if (range == null || range.groupValues[1].toLong() != offset) {
                    part.delete(); tag.delete()
                    throw IOException("服务器返回了不匹配的下载范围，请重试")
                }
                total = range.groupValues[3].toLong()
            }
            val etag = connection.getHeaderField("ETag")?.takeIf { !it.startsWith("W/") }
                ?: connection.getHeaderField("Last-Modified")
            if (etag != null) tag.writeText(etag) else tag.delete()

            connection.inputStream.use { input ->
                java.io.FileOutputStream(part, offset > 0).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = offset
                    var shown = -1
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
            if (total > 0 && part.length() != total) throw IOException("下载不完整，请重试")
        } finally {
            connection.disconnect()
        }
        tag.delete()
        if (!part.renameTo(target) || !isValid(context, target, release)) {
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
