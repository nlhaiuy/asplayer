package com.nlhaiuy.asplayer.update
import kotlinx.serialization.decodeFromString

import android.content.Context
import com.nlhaiuy.asplayer.BuildConfig
import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.Files
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import com.nlhaiuy.asplayer.data.Http
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException

data class Release(val versionCode: Int, val name: String, val url: String)

@Serializable
private data class GithubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val assets: List<AssetDto> = emptyList(),
) {
    @Serializable
    data class AssetDto(
        val name: String = "",
        @SerialName("browser_download_url") val downloadUrl: String = "",
    )
}

/** 阻塞式网络操作，须在后台线程调用。 */
class ReleaseClient(private val http: Http) {
    private val SITE = "https://github.com/nlhaiuy/asplayer"
    private val LATEST = "https://api.github.com/repos/nlhaiuy/asplayer/releases/latest"

    private fun open(url: String, followRedirects: Boolean = true, configure: Request.Builder.() -> Unit = {}): Response {
        val request = Request.Builder().url(url).header("User-Agent", "ASPlayer").apply(configure).build()
        val client = http.client(15, 30).newBuilder().followRedirects(followRedirects).build()
        return client.newCall(request).execute()
    }

    /** 尚无任何发布时返回 null。API 被限流时改走网页上的最新发布页。 */
    fun latest(): Release? = try {
        fromApi()
    } catch (e: IOException) {
        runCatching { fromRedirect() }.getOrNull() ?: throw e
    }

    private fun fromApi(): Release? {
        open(LATEST).use { response ->
            val code = response.code
            if (code == 404) return null
            if (code != 200) throw IOException(if (code == 403 || code == 429) "请求过于频繁（$code）" else "HTTP $code")
            val release = runCatching {
                AppJson.decodeFromString<GithubReleaseDto>(response.body?.string().orEmpty())
            }.getOrNull() ?: return null
            for (asset in release.assets) {
                // 只认本渠道的安装包：正式版 asplayer-<code>.apk，测试版 asplayer-test-<code>.apk
                val apk = channelVersionCode(asset.name) ?: continue
                return Release(apk, release.tagName, asset.downloadUrl)
            }
            return null
        }
    }

    /** 不经过 API：/releases/latest 会跳转到 /tag/<版本>，再从资源列表里找安装包。 */
    private fun fromRedirect(): Release? {
        val tag = open("$SITE/releases/latest", followRedirects = false).use { response ->
            response.header("Location")?.substringAfterLast("/tag/", "")?.takeIf { it.isNotEmpty() }
        } ?: return null
        val html = open("$SITE/releases/expanded_assets/$tag").use { response ->
            if (response.code != 200) return null
            response.body?.string().orEmpty()
        }
        val namePattern = if (BuildConfig.IS_BETA) "asplayer-test-\\d+\\.apk" else "asplayer-\\d+\\.apk"
        val match = Regex("""href="([^"]*/($namePattern))""").find(html) ?: return null
        val code = channelVersionCode(match.groupValues[2]) ?: return null
        val href = match.groupValues[1]
        return Release(code, tag, if (href.startsWith("http")) href else "https://github.com$href")
    }

    private fun updatesDir(context: Context) = File(context.cacheDir, "updates")

    private fun channelApkName(versionCode: Int): String =
        if (BuildConfig.IS_BETA) "asplayer-test-$versionCode.apk" else "asplayer-$versionCode.apk"

    private fun channelVersionCode(fileName: String): Int? =
        if (BuildConfig.IS_BETA) {
            Regex("""asplayer-test-(\d+)\.apk""").matchEntire(fileName)?.groupValues?.get(1)?.toIntOrNull()
        } else {
            Files.apkVersionCode(fileName)
        }

    /** 缓存里比当前版本新的完整安装包：版本名与文件；过期的顺手删掉。 */
    fun pending(context: Context): Pair<String, File>? {
        for (apk in updatesDir(context).listFiles().orEmpty()) {
            val code = channelVersionCode(apk.name) ?: continue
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
        val target = File(dir, channelApkName(release.versionCode))
        if (target.exists() && isValid(context, target, release)) return target
        val part = File(dir, "${target.name}.part")
        val tag = File(dir, "${target.name}.part.tag")
        // 其他版本的残留没用了；本版本的半成品留着续传
        dir.listFiles()?.forEach { if (it != part && it != tag) it.delete() }

        var offset = if (part.exists() && tag.exists()) part.length() else 0L
        val validator = if (offset > 0) tag.readText() else null
        if (validator == null) offset = 0

        fun request(start: Long): Response = open(release.url) {
            header("Accept-Encoding", "identity")
            if (start > 0) {
                header("Range", "bytes=$start-")
                header("If-Range", validator.orEmpty())
            }
        }

        var connection = request(offset)
        try {
            if (connection.code == 416 && offset > 0) {
                connection.close()
                part.delete(); tag.delete()
                offset = 0
                connection = request(0)
            }
            val status = connection.code
            if (status != 200 && status != 206) throw IOException("HTTP $status")
            if (status == 200) offset = 0
            var total = connection.body?.contentLength() ?: -1L
            if (status == 206) {
                val range = Regex("""bytes (\d+)-(\d+)/(\d+)""").find(connection.header("Content-Range").orEmpty())
                if (range == null || range.groupValues[1].toLong() != offset) {
                    part.delete(); tag.delete()
                    throw IOException("服务器返回了不匹配的下载范围，请重试")
                }
                total = range.groupValues[3].toLong()
            }
            val etag = connection.header("ETag")?.takeIf { !it.startsWith("W/") }
                ?: connection.header("Last-Modified")
            if (etag != null) tag.writeText(etag) else tag.delete()

            connection.body!!.byteStream().use { input ->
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
            connection.close()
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
