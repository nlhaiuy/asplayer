package com.nlhaiuy.asplayer.data

import com.nlhaiuy.asplayer.diagnostics.DebugLog

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.nlhaiuy.asplayer.core.AppJson
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import com.nlhaiuy.asplayer.core.WorkCode
import com.nlhaiuy.asplayer.core.WorkInfo
import java.io.File
import kotlinx.coroutines.runBlocking
import okhttp3.Request

/** DLsite 作品资料与封面的获取和缓存。资料/系列缓存存 Room（work_info、series_cache 表），封面是图片文件。全部方法须在后台线程调用。 */
class WorkInfoRepository(private val http: Http, private val db: OnlineDb) {
    enum class Result { OK, NOT_FOUND, FAILED }

    private val RETRY_MISSING_MS = 7 * 24 * 60 * 60 * 1000L

    private fun infoDir(context: Context) = File(context.filesDir, "info").apply { mkdirs() }
    private fun coverDir(context: Context) = File(context.filesDir, "covers").apply { mkdirs() }
    private fun infoFile(context: Context, code: String, locale: String) = File(infoDir(context), "$code.$locale.json")
    private fun missingFile(context: Context, code: String) = File(infoDir(context), "$code.none")
    private fun coverFile(context: Context, code: String) = File(coverDir(context), "online-$code.jpg")

    private fun cached(context: Context, code: String, locale: String): WorkInfo? = runCatching {
        val row = runBlocking { db.workInfoDao().get(code, locale) }
        val decode = { text: String ->
            runCatching { AppJson.decodeFromString<WorkInfo>(text) }.getOrNull()
                ?.takeIf { it.code.isNotBlank() }
                ?.let { if (it.title.isBlank()) it.copy(title = it.code) else it }
                ?.takeUnless { it.series != null && it.seriesId == null }
        }
        if (row?.json != null) {
            decode(row.json)
        } else {
            // 旧版资料是 filesDir/info 下的 JSON 文件：读到就导入 Room，之后只读 Room
            val file = infoFile(context, code, locale)
            val legacy = if (file.exists()) decode(file.readText()) else null
            legacy?.also { saveInfo(code, locale, it); file.delete() }
        }
    }.getOrNull()

    private fun saveInfo(code: String, locale: String, info: WorkInfo) {
        runBlocking { db.workInfoDao().put(WorkInfoRow(code, locale, AppJson.encodeToString(info), System.currentTimeMillis())) }
    }

    /** 查不到的标记行：locale 用空串与正常资料区分。 */
    private fun missingAt(context: Context, code: String): Long? {
        val row = runCatching { runBlocking { db.workInfoDao().get(code, "") } }.getOrNull()
        if (row != null && row.json == null) return row.updatedAt
        val file = missingFile(context, code)
        if (!file.exists()) return null
        val at = file.lastModified()
        runCatching { runBlocking { db.workInfoDao().put(WorkInfoRow(code, "", null, at)) } }
        file.delete()
        return at
    }

    /**
     * 一次性清理旧版文件缓存：info 目录下的资料/系列 JSON 与 .none 标记已迁 Room，
     * 导入后删文件，只保留 Room 一套。封面图片文件是现行缓存，不动。
     */
    fun cleanupLegacyFiles(context: Context) {
        runCatching {
            var imported = 0
            var deleted = 0
            infoDir(context).listFiles()?.forEach { file ->
                when {
                    file.name.endsWith(".none") -> {
                        val code = file.name.removeSuffix(".none")
                        val at = file.lastModified()
                        runCatching { runBlocking { db.workInfoDao().put(WorkInfoRow(code, "", null, at)) } }
                        file.delete(); deleted++
                    }
                    file.name.startsWith("series.") && file.name.endsWith(".json") -> { file.delete(); deleted++ }
                    file.name.endsWith(".json") -> {
                        // 形如 CODE.locale.json：能解析就导入 Room 再删，解析不了直接删旧副本
                        val parts = file.name.removeSuffix(".json").split(".")
                        if (parts.size >= 2) {
                            val code = parts.dropLast(1).joinToString(".")
                            val locale = parts.last()
                            runCatching { AppJson.decodeFromString<WorkInfo>(file.readText()) }
                                .getOrNull()?.takeIf { it.code.isNotBlank() }
                                ?.let { saveInfo(code, locale, it); imported++ }
                        }
                        file.delete(); deleted++
                    }
                }
            }
            if (deleted > 0 || imported > 0) {
                DebugLog.log("migrate") { "旧资料文件清理：导入 Room $imported 个，删除旧文件 $deleted 个" }
            }
        }.onFailure { e ->
            DebugLog.log("migrate", "E") { "旧资料文件清理失败 ${e.javaClass.simpleName}: ${e.message}" }
        }
    }

    fun cachedAll(context: Context, codes: Collection<String>, localeOf: (String) -> String): Map<String, WorkInfo> =
        codes.mapNotNull { code -> cached(context, code, localeOf(code))?.let { code to it } }.toMap()

    fun covers(context: Context, codes: Collection<String>): Map<String, String> =
        codes.mapNotNull { code ->
            val file = coverFile(context, code)
            // 带上修改时间，重新下载后图片缓存才会刷新
            if (file.exists()) code to "${Uri.fromFile(file)}?v=${file.lastModified()}" else null
        }.toMap()

    fun needsFetch(context: Context, code: String, locale: String): Boolean {
        val missing = missingAt(context, code)
        if (missing != null && System.currentTimeMillis() - missing < RETRY_MISSING_MS) return false
        return cached(context, code, locale) == null || !coverFile(context, code).exists()
    }

    fun forget(context: Context, code: String) {
        runCatching { runBlocking { db.workInfoDao().deleteCode(code) } }
        missingFile(context, code).delete()
        coverFile(context, code).delete()
        infoDir(context).listFiles()?.filter { it.name.startsWith("$code.") }?.forEach { it.delete() }
    }

    /** 只取资料，不下载封面；在线作品页用它补充剧本、插画。联网失败降级用任意语言的旧缓存。 */
    fun info(context: Context, code: String, locale: String): WorkInfo? = try {
        cached(context, code, locale) ?: get("https://www.dlsite.com/maniax/api/=/product.json?workno=$code&locale=$locale")
            ?.let { WorkInfo.fromProductJson(code, String(it)) }
            ?.also { saveInfo(code, locale, it) }
            ?: staleCached(context, code)
    } catch (e: Exception) {
        staleCached(context, code)
    }

    /** 任意语言的旧资料缓存：DLsite 连不上时降级用它，不让系列/资料整栏消失。 */
    private fun staleCached(context: Context, code: String): WorkInfo? =
        listOf("ja_JP", "zh_CN", "zh_TW", "en_US").firstNotNullOfOrNull { cached(context, code, it) }

    private val SERIES_TTL_MS = 24 * 60 * 60 * 1000L

    /** 同一系列的全部作品（新的在前），一天内用缓存。失败或没有返回空列表。 */
    fun series(context: Context, titleId: String, locale: String): List<WorkInfo> = try {
        val row = runBlocking { db.workInfoDao().series(titleId, locale) }
        val legacy = File(infoDir(context), "series.$titleId.$locale.json")
        val text = when {
            row != null && System.currentTimeMillis() - row.updatedAt < SERIES_TTL_MS -> row.json
            // 旧版系列缓存是文件：新鲜就导入 Room 用
            legacy.exists() && System.currentTimeMillis() - legacy.lastModified() < SERIES_TTL_MS ->
                legacy.readText().also {
                    runBlocking { db.workInfoDao().putSeries(SeriesRow(titleId, locale, it, legacy.lastModified())) }
                    legacy.delete()
                }
            else -> get("https://www.dlsite.com/maniax/api/=/product.json?title_id=$titleId&locale=$locale")
                ?.let { String(it) }
                ?.also {
                    runBlocking { db.workInfoDao().putSeries(SeriesRow(titleId, locale, it, System.currentTimeMillis())) }
                }
        }
        text?.let(WorkInfo::listFromProductJson).orEmpty()
    } catch (e: Exception) {
        // 联网失败降级用过期的系列缓存，不让系列栏整栏消失
        runCatching {
            runBlocking { db.workInfoDao().series(titleId, locale) }?.json
                ?.let(WorkInfo::listFromProductJson).orEmpty()
        }.getOrDefault(emptyList())
    }

    fun fetch(context: Context, code: String, locale: String): Result = try {
        var info = cached(context, code, locale)
        if (info == null) {
            val product = get("https://www.dlsite.com/maniax/api/=/product.json?workno=$code&locale=$locale")
            info = product?.let { WorkInfo.fromProductJson(code, String(it)) }
                ?: get("https://www.dlsite.com/maniax/product/info/ajax?product_id=$code")
                    ?.let { runCatching { WorkInfo.fromAjaxJson(code, String(it)) }.getOrNull() }
            info?.let { saveInfo(code, locale, it) }
        }
        if (!coverFile(context, code).exists()) {
            val urls = listOfNotNull(info?.coverUrl, WorkCode.coverUrl(code)).distinct()
            for (url in urls) {
                if (saveImage(context, code, url)) break
            }
        }
        if (info == null && !coverFile(context, code).exists()) {
            runBlocking { db.workInfoDao().put(WorkInfoRow(code, "", null, System.currentTimeMillis())) }
            Result.NOT_FOUND
        } else {
            runCatching { runBlocking { db.workInfoDao().deleteMissing(code) } }
            missingFile(context, code).delete()
            Result.OK
        }
    } catch (e: Exception) {
        Result.FAILED
    }

    private fun saveImage(context: Context, code: String, url: String): Boolean {
        val bytes = get(url) ?: return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return false
        val temp = File(coverDir(context), "online-$code.tmp")
        temp.writeBytes(bytes)
        return temp.renameTo(coverFile(context, code))
    }

    /**
     * 404 返回 null，其他错误抛异常（下次再试）。
     * SSL 握手被关（SSLHandshakeException: connection closed）等瞬时网络错误重试一次：
     * DLsite/代理偶发断连，重试多半就通，不让资料整栏因一次抖动消失。
     */
    private fun get(url: String): ByteArray? {
        var failure: java.io.IOException? = null
        repeat(2) { attempt ->
            try {
                val request = Request.Builder().url(url)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android) ASPlayer")
                    .header("Cookie", "adultchecked=1")
                    .build()
                return http.client(10, 15).newCall(request).execute().use { response ->
                    when (response.code) {
                        200 -> response.body?.bytes()
                        404 -> null
                        else -> throw java.io.IOException("HTTP ${response.code}")
                    }
                }
            } catch (e: java.io.IOException) {
                failure = e
                if (attempt == 0) Thread.sleep(400)
            }
        }
        throw failure ?: java.io.IOException("请求失败")
    }

}
