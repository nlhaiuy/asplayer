package com.nlhaiuy.asplayer.update
import kotlinx.serialization.decodeFromString

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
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
import java.net.URI
import java.security.MessageDigest
import com.nlhaiuy.asplayer.R

data class Release(
    val versionCode: Int,
    val name: String,
    val url: String,
    /** GitHub release asset 的 sha256 digest（"sha256:<hex>"）；网页回退路径没有，为 null。 */
    val digest: String? = null,
)

@Serializable
private data class GithubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val prerelease: Boolean = false,
    val draft: Boolean = false,
    val assets: List<AssetDto> = emptyList(),
) {
    @Serializable
    data class AssetDto(
        val name: String = "",
        @SerialName("browser_download_url") val downloadUrl: String = "",
        val digest: String? = null,
    )
}

/** 一个 Release 的渠道选择所需信息（资产为文件名、下载地址、digest）。 */
internal data class ReleaseCandidate(
    val tag: String,
    val prerelease: Boolean,
    val draft: Boolean,
    val assets: List<Triple<String, String, String?>>,
)

/**
 * 更新包来源白名单（审计 54）：只认本仓库 GitHub Release 下载地址，
 * 重定向落点只认 GitHub 资产域名。其它主机一律不下载、不安装。
 */
internal fun isAllowedUpdateUrl(url: String): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    if (!uri.scheme.equals("https", ignoreCase = true)) return false
    if (uri.userInfo != null) return false
    return when (uri.host?.lowercase()) {
        "github.com" -> uri.path?.startsWith("/nlhaiuy/asplayer/releases/download/") == true
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com" -> true
        else -> false
    }
}

/** asset digest 校验判定（纯逻辑）：无 digest 时不靠它放行，签名指纹仍是硬门槛。 */
internal fun digestMatches(expected: String?, actualSha256Hex: String): Boolean {
    val hex = expected?.trim()?.lowercase()?.removePrefix("sha256:") ?: return true
    if (hex.length != 64 || hex.any { it !in "0123456789abcdef" }) return false
    return hex == actualSha256Hex.lowercase()
}

/** 已知签名证书 SHA-256 指纹（正式/测试同钥；换钥须随新版更新此值，旧版靠系统同签名强制也不会误装）。 */
internal const val KNOWN_SIGNER_SHA256 =
    "b901eda562d647872652a70798b576386986e2e634437b595309657181332b6d"

/** 签名指纹判定（纯逻辑）：安装包签名集合须含已知指纹。 */
internal fun signerMatches(signerSha256Hexes: Collection<String>): Boolean =
    signerSha256Hexes.any { it.lowercase().replace(":", "") == KNOWN_SIGNER_SHA256 }

/**
 * 按渠道从新到旧挑第一个可用的 Release：
 * 正式版只认非 pre-release 里的 asplayer-<code>.apk，测试版的预发布不打扰正式版；
 * 测试版按需发布，认含 asplayer-test-<code>.apk 的最新 Release（含 pre-release），
 * 只含正式包的正式 Release 没有测试包资产，自然跳过，不会把正式包当测试版更新。
 */
internal fun selectChannelRelease(candidates: List<ReleaseCandidate>, isBeta: Boolean): Release? {
    for (candidate in candidates) {
        if (candidate.draft) continue
        if (!isBeta && candidate.prerelease) continue
        for ((name, url, digest) in candidate.assets) {
            val code = channelVersionCode(name, isBeta) ?: continue
            // 来源不在白名单的资产不选（审计 54），继续看后面的 Release
            if (!isAllowedUpdateUrl(url)) continue
            return Release(code, candidate.tag, url, digest)
        }
    }
    return null
}

internal fun channelVersionCode(fileName: String, isBeta: Boolean): Int? =
    if (isBeta) {
        Regex("""asplayer-test-(\d+)\.apk""").matchEntire(fileName)?.groupValues?.get(1)?.toIntOrNull()
    } else {
        Files.apkVersionCode(fileName)
    }

/** 阻塞式网络操作，须在后台线程调用。 */
class ReleaseClient(private val context: android.content.Context, private val http: Http) {
    private val SITE = "https://github.com/nlhaiuy/asplayer"
    private val LATEST = "https://api.github.com/repos/nlhaiuy/asplayer/releases/latest"
    private val RELEASES = "https://api.github.com/repos/nlhaiuy/asplayer/releases?per_page=30"

    private fun open(url: String, followRedirects: Boolean = true, configure: Request.Builder.() -> Unit = {}): Response {
        val request = Request.Builder().url(url).header("User-Agent", com.nlhaiuy.asplayer.core.HttpIdentity.RELEASE_UA).apply(configure).build()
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
        // /releases/latest 本身就跳过 pre-release，正式版用它不会被测试版预发布打扰；
        // 测试版要看 pre-release，改走 releases 列表从新到旧挑。
        val url = if (BuildConfig.IS_BETA) RELEASES else LATEST
        open(url).use { response ->
            val code = response.code
            if (code == 404) return null
            if (code != 200) throw IOException(if (code == 403 || code == 429) context.getString(R.string.release_client_code_1, code) else "HTTP $code")
            val body = response.body?.string().orEmpty()
            val releases = if (BuildConfig.IS_BETA) {
                runCatching { AppJson.decodeFromString<List<GithubReleaseDto>>(body) }.getOrNull()
            } else {
                runCatching { listOf(AppJson.decodeFromString<GithubReleaseDto>(body)) }.getOrNull()
            } ?: return null
            return selectChannelRelease(
                releases.map { dto ->
                    ReleaseCandidate(
                        tag = dto.tagName,
                        prerelease = dto.prerelease,
                        draft = dto.draft,
                        assets = dto.assets.map { Triple(it.name, it.downloadUrl, it.digest) },
                    )
                },
                BuildConfig.IS_BETA,
            )
        }
    }

    /**
     * 不经过 API 的回退：正式版走 /releases/latest 跳转（跳过 pre-release）；
     * 测试版从 /releases 列表页按顺序取最近几个 tag，逐个看资源列表找测试包。
     */
    private fun fromRedirect(): Release? {
        val tags = if (BuildConfig.IS_BETA) {
            val html = open("$SITE/releases").use { response ->
                if (response.code != 200) return null
                response.body?.string().orEmpty()
            }
            Regex("""/nlhaiuy/asplayer/releases/tag/([^"/]+)""").findAll(html)
                .map { it.groupValues[1] }.distinct().take(20).toList()
        } else {
            val tag = open("$SITE/releases/latest", followRedirects = false).use { response ->
                response.header("Location")?.substringAfterLast("/tag/", "")?.takeIf { it.isNotEmpty() }
            } ?: return null
            listOf(tag)
        }
        val namePattern = if (BuildConfig.IS_BETA) "asplayer-test-\\d+\\.apk" else "asplayer-\\d+\\.apk"
        for (tag in tags) {
            val html = open("$SITE/releases/expanded_assets/$tag").use { response ->
                if (response.code != 200) return@use null
                response.body?.string().orEmpty()
            } ?: continue
            val match = Regex("""href="([^"]*/($namePattern))""").find(html) ?: continue
            val code = channelVersionCode(match.groupValues[2]) ?: continue
            val href = match.groupValues[1]
            val url = if (href.startsWith("http")) href else "https://github.com$href"
            if (!isAllowedUpdateUrl(url)) continue
            return Release(code, tag, url)
        }
        return null
    }

    private fun updatesDir(context: Context) = File(context.cacheDir, "updates")

    private fun channelApkName(versionCode: Int): String =
        if (BuildConfig.IS_BETA) "asplayer-test-$versionCode.apk" else "asplayer-$versionCode.apk"

    private fun channelVersionCode(fileName: String): Int? =
        channelVersionCode(fileName, BuildConfig.IS_BETA)

    /** 缓存里比当前版本新的完整安装包：版本名与文件；过期的顺手删掉。 */
    fun pending(context: Context): Pair<String, File>? {
        for (apk in updatesDir(context).listFiles().orEmpty()) {
            val code = channelVersionCode(apk.name) ?: continue
            if (code <= BuildConfig.VERSION_CODE) {
                apk.delete()
                continue
            }
            val info = archiveInfo(context.packageManager, apk.path, 0)
            if (info != null && isValid(context, apk, Release(code, "", ""))) {
                return "v${info.versionName}" to apk
            }
            // 校验不过的缓存包删掉，不留着反复提示安装（审计 54）
            apk.delete()
        }
        return null
    }

    /** 断点续传：数据写在 .part 里，旁边的 .tag 记录服务器给的校验值，续传时用 If-Range 确认文件没变。 */
    fun download(context: Context, release: Release, onProgress: (Float) -> Unit): File {
        if (!isAllowedUpdateUrl(release.url)) throw IOException(context.getString(R.string.release_client_download_1))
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
            // 重定向落点也须在白名单内（审计 54）
            if (!isAllowedUpdateUrl(connection.request.url.toString())) {
                throw IOException(context.getString(R.string.release_client_download_1))
            }
            val status = connection.code
            if (status != 200 && status != 206) throw IOException("HTTP $status")
            if (status == 200) offset = 0
            var total = connection.body?.contentLength() ?: -1L
            if (status == 206) {
                val range = Regex("""bytes (\d+)-(\d+)/(\d+)""").find(connection.header("Content-Range").orEmpty())
                if (range == null || range.groupValues[1].toLong() != offset) {
                    part.delete(); tag.delete()
                    throw IOException(context.getString(R.string.release_client_range_1))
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
            if (total > 0 && part.length() != total) throw IOException(context.getString(R.string.release_client_percent_1))
        } finally {
            connection.close()
        }
        tag.delete()
        if (!part.renameTo(target) || !isValid(context, target, release)) {
            target.delete()
            throw IOException(context.getString(R.string.release_client_percent_2))
        }
        return target
    }

    /**
     * 读安装包信息（审计 63）：API 33+ 用 PackageInfoFlags 重载，
     * 旧重载已 deprecated；低版本无新 API，走旧重载。
     */
    @Suppress("DEPRECATION")
    private fun archiveInfo(pm: PackageManager, path: String, flags: Int) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            pm.getPackageArchiveInfo(path, flags)
        }

    /**
     * 安装包校验（审计 54）：包名、版本、签名指纹、asset digest 全过才算有效，
     * 任一不过不安装。系统同签名强制是底线，这里提前拦下并给出明确失败，
     * 静默安装（Shizuku）路径也不例外。
     */
    @Suppress("DEPRECATION")
    private fun isValid(context: Context, apk: File, release: Release): Boolean {
        val info = archiveInfo(context.packageManager, apk.path, 0) ?: return false
        if (info.packageName != context.packageName) return false
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode.toInt()
        } else {
            info.versionCode
        }
        if (code != release.versionCode) return false
        if (!signerMatches(signerSha256(context, apk))) return false
        if (release.digest != null && !digestMatches(release.digest, sha256Hex(apk))) return false
        return true
    }

    /** 安装前复验（缓存包可能被换过）：包名对、版本更新、签名指纹对才放行。 */
    fun isValidForInstall(context: Context, apk: File): Boolean {
        val code = channelVersionCode(apk.name) ?: return false
        if (code <= BuildConfig.VERSION_CODE) return false
        return isValid(context, apk, Release(code, "", ""))
    }

    @Suppress("DEPRECATION") // GET_SIGNATURES 只在 API < 28 分支用
    private fun signerSha256(context: Context, apk: File): List<String> {
        val pm = context.packageManager
        val certs: List<ByteArray> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = archiveInfo(pm, apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
                ?: return emptyList()
            val signing = info.signingInfo ?: return emptyList()
            val signers = if (signing.hasMultipleSigners()) {
                signing.apkContentsSigners
            } else {
                signing.signingCertificateHistory
            }
            signers?.map { it.toByteArray() }.orEmpty()
        } else {
            val info = archiveInfo(pm, apk.path, PackageManager.GET_SIGNATURES)
                ?: return emptyList()
            info.signatures?.map { it.toByteArray() }.orEmpty()
        }
        return certs.map { bytes ->
            MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }
        }
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
