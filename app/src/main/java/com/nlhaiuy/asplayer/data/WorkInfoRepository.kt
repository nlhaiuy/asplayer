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
import com.nlhaiuy.asplayer.R

/** DLsite 作品资料与封面的获取和缓存。资料/系列缓存存 Room（work_info、series_cache 表），封面是图片文件。全部方法须在后台线程调用。 */
class WorkInfoRepository(private val context: android.content.Context, private val http: Http, private val db: OnlineDb) {
    enum class Result { OK, NOT_FOUND, FAILED }

    private val RETRY_MISSING_MS = 7 * 24 * 60 * 60 * 1000L

    private fun infoDir(context: Context) = File(context.filesDir, "info").apply { mkdirs() }
    private fun coverDir(context: Context) = File(context.filesDir, "covers").apply { mkdirs() }
    private fun infoFile(context: Context, code: String, locale: String) = File(infoDir(context), "$code.$locale.json")
    private fun missingFile(context: Context, code: String) = File(infoDir(context), "$code.none")
    private fun coverFile(context: Context, code: String) = File(coverDir(context), "online-$code.jpg")

    private fun cached(context: Context, code: String, locale: String): WorkInfo? = runCatching {
        val row = runBlocking { db.workInfoDao().get(code, locale) }
        if (row?.json != null) {
            decodeWorkInfo(row.json)
        } else {
            // 旧版资料是 filesDir/info 下的 JSON 文件：读到就导入 Room，之后只读 Room
            val file = infoFile(context, code, locale)
            val legacy = if (file.exists()) decodeWorkInfo(file.readText()) else null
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

    /**
     * 批量读缓存资料（审计 19）：一次 IN 查询（分块防 SQLite 变量上限）+
     * 一次 info 目录列举，不再逐 code runBlocking 查库 + stat 旧文件。
     * 结果与逐个 [cached] 完全一致：同 code+locale 行优先，行无 json 时
     * 旧 JSON 文件导入 Room 后采用，解码/过滤规则同一份 [decodeWorkInfo]。
     */
    fun cachedAll(context: Context, codes: Collection<String>, localeOf: (String) -> String): Map<String, WorkInfo> {
        val distinct = codes.distinct()
        if (distinct.isEmpty()) return emptyMap()
        val rows = runCatching {
            runBlocking {
                distinct.chunked(400).flatMap { db.workInfoDao().getAll(it) }
            }
        }.getOrDefault(emptyList())
        val picked = pickWorkInfos(rows, distinct, localeOf)
        // 行里没有可用资料的才看旧文件（目录只列举一次）
        val missing = distinct.filter { it !in picked }
        if (missing.isEmpty()) return picked
        val legacyFiles = infoDir(context).listFiles()?.associateBy { it.name }.orEmpty()
        val result = LinkedHashMap(picked)
        for (code in missing) {
            val locale = localeOf(code)
            val file = legacyFiles["$code.$locale.json"] ?: continue
            val legacy = runCatching { decodeWorkInfo(file.readText()) }.getOrNull() ?: continue
            saveInfo(code, locale, legacy)
            file.delete()
            result[code] = legacy
        }
        // 与逐个 cached 的遍历顺序一致（codes 顺序），调用方按 code 取值不受影响
        return distinct.mapNotNull { code -> result[code]?.let { code to it } }.toMap()
    }

    /** 批量封面（审计 19）：covers 目录只列举一次，不逐 code stat。 */
    fun covers(context: Context, codes: Collection<String>): Map<String, String> {
        val files = coverDir(context).listFiles()?.associateBy { it.name }.orEmpty()
        return codes.mapNotNull { code ->
            val file = files["online-$code.jpg"] ?: return@mapNotNull null
            // 带上修改时间，重新下载后图片缓存才会刷新
            code to "${Uri.fromFile(file)}?v=${file.lastModified()}"
        }.toMap()
    }

    fun needsFetch(context: Context, code: String, locale: String): Boolean =
        needsFetchAll(context, listOf(code)) { locale }.isNotEmpty()

    /**
     * 批量判定哪些 code 还要联网补资料（审计 19）：一次 IN 查询 +
     * info/covers 各列举一次。语义与逐个旧 needsFetch 一致：
     * 查不到标记未过期（7 天）的不补；其余资料缺失或封面缺失才补。
     * 旧 .none/旧 JSON 的导入副作用与旧实现相同（见 [missingAt]/[cached]）。
     */
    fun needsFetchAll(
        context: Context,
        codes: Collection<String>,
        localeOf: (String) -> String,
    ): List<String> {
        val distinct = codes.distinct()
        if (distinct.isEmpty()) return emptyList()
        val rows = runCatching {
            runBlocking {
                distinct.chunked(400).flatMap { db.workInfoDao().getAll(it) }
            }
        }.getOrDefault(emptyList())
        val infoFiles = infoDir(context).listFiles()?.associateBy { it.name }.orEmpty()
        val coverNames = coverDir(context).listFiles()?.mapTo(HashSet()) { it.name }.orEmpty()
        val picked = pickWorkInfos(rows, distinct, localeOf)
        val now = System.currentTimeMillis()
        return distinct.filter { code ->
            val locale = localeOf(code)
            val missing = missingAtFrom(rows, infoFiles, code) { at ->
                // 旧 .none 标记导入 Room 并删文件，与 missingAt 同副作用
                runCatching { runBlocking { db.workInfoDao().put(WorkInfoRow(code, "", null, at)) } }
                infoFiles["$code.none"]?.delete()
            }
            if (missing != null && now - missing < RETRY_MISSING_MS) return@filter false
            val legacyFile = infoFiles["$code.$locale.json"]
            val legacy = legacyFile?.let {
                runCatching { decodeWorkInfo(it.readText()) }.getOrNull()
            }
            // 旧 JSON 命中即导入 Room 并删文件，与 cached 的副作用一致
            if (legacy != null && legacyFile != null) {
                saveInfo(code, locale, legacy)
                legacyFile.delete()
            }
            val hasInfo = code in picked || legacy != null
            !hasInfo || "online-$code.jpg" !in coverNames
        }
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
                    .header("User-Agent", com.nlhaiuy.asplayer.core.HttpIdentity.APP_UA)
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
        throw failure ?: java.io.IOException(context.getString(R.string.work_info_repository_request_1))
    }

}

/** 资料 JSON 解码与可用性过滤（单查/批量共用一份，审计 19 等价性靠它）。 */
internal fun decodeWorkInfo(text: String): WorkInfo? =
    runCatching { AppJson.decodeFromString<WorkInfo>(text) }.getOrNull()
        ?.takeIf { it.code.isNotBlank() }
        ?.let { if (it.title.isBlank()) it.copy(title = it.code) else it }
        ?.takeUnless { it.series != null && it.seriesId == null }

/**
 * 从批量查询行里挑每个 code 在其 locale 下的资料（纯逻辑，审计 19）：
 * 只认 code+locale 精确行且 json 可解码，与逐个 cached 的行路径等价；
 * 旧文件兜底不在这里（调用方对未挑中的再查一次列举结果）。
 */
internal fun pickWorkInfos(
    rows: List<WorkInfoRow>,
    codes: Collection<String>,
    localeOf: (String) -> String,
): Map<String, WorkInfo> {
    val byKey = rows.associateBy { it.code to it.locale }
    return codes.mapNotNull { code ->
        val json = byKey[code to localeOf(code)]?.json ?: return@mapNotNull null
        decodeWorkInfo(json)?.let { code to it }
    }.toMap()
}

/**
 * 查不到标记时刻（纯逻辑部分，审计 19）：Room 标记行优先，
 * 其次旧 .none 文件的修改时间（[onLegacy] 做导入/删文件副作用）。
 * 与 missingAt 的判定顺序一致。
 */
internal fun missingAtFrom(
    rows: List<WorkInfoRow>,
    infoFiles: Map<String, File>,
    code: String,
    onLegacy: (Long) -> Unit = {},
): Long? {
    val row = rows.firstOrNull { it.code == code && it.locale.isEmpty() }
    if (row != null && row.json == null) return row.updatedAt
    val file = infoFiles["$code.none"] ?: return null
    val at = file.lastModified()
    onLegacy(at)
    return at
}
