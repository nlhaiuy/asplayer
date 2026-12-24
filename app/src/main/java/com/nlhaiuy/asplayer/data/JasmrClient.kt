package com.nlhaiuy.asplayer.data

import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.JpChapter
import com.nlhaiuy.asplayer.core.SiteDetail
import com.nlhaiuy.asplayer.core.SitePage
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.core.SiteQuery
import com.nlhaiuy.asplayer.core.SiteStream
import com.nlhaiuy.asplayer.core.SiteTerm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import com.nlhaiuy.asplayer.R

/**
 * jasmr.net 的站内 JSON API（匿名可调，2026-12-18 实测）：
 * 列表/搜索 GET /api/v1/search，详情 GET /api/v1/videos?code={RJ}。
 * 一个作品一条媒体（m4a/mp4 直链无签名），章节在详情 tracks 里只有时长，起始累加。
 */
class JasmrClient(private val context: android.content.Context, private val http: Http) {
    companion object {
        const val BASE = "https://www.jasmr.net"
        const val PAGE_SIZE = 24
    }

    suspend fun search(text: String, sort: String, page: Int): SitePage =
        searchPage(text, sort, page) ?: SitePage(emptyList(), false)

    /** 同 [search]，但接口 404/返回解析不出时返回 null（系列查找判没查准，不当确定没有）。 */
    suspend fun searchPage(text: String, sort: String, page: Int): SitePage? {
        val url = "$BASE/api/v1/search".toHttpUrl().newBuilder()
            .addQueryParameter("search", text)
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", PAGE_SIZE.toString())
            .addQueryParameter("min", "0")
            .addQueryParameter("max", "6000")
            // date 必填且没有“全部时间”取值，year 实测覆盖全站
            .addQueryParameter("date", "year")
            .addQueryParameter("tracks", "true")
            .addQueryParameter("sort", sort)
            .addQueryParameter("type", "audio")
            .addQueryParameter("r18", "true")
            .addQueryParameter("r15", "true")
            .addQueryParameter("all", "true")
            .build()
        val root = getJson(url.toString()) ?: return null
        val results = root.arr("results")
        val total = root["totalCount"]?.jsonPrimitive?.intOrNull ?: 0
        return SitePage(results.mapNotNull { (it as? JsonObject)?.let(::post) }, page * PAGE_SIZE < total)
    }

    suspend fun detail(code: String): SiteDetail? {
        val url = "$BASE/api/v1/videos".toHttpUrl().newBuilder()
            .addQueryParameter("code", code).build()
        val d = getJson(url.toString()) ?: return null
        val title = d.localized("title") ?: return null
        val titleAlt = d.obj("title")?.str("chinese")
        val circle = d.obj("circle")
        val circleName = circle?.str("romaji") ?: circle?.str("kana")
        val tags = d.arr("tags").mapNotNull { it as? JsonObject }
        val voices = tags.filter { it.str("type") == "va" }
            .mapNotNull { it.localized() }
            .map { SiteTerm(it, SiteQuery.Search(it)) }
        val tagTerms = tags.filter { it.str("type") != "va" }
            .mapNotNull { it.localized() }
            .map { SiteTerm(it, SiteQuery.Search("+$it")) }
        var start = 0
        val chapters = d.arr("tracks").mapNotNull { el ->
            val track = el as? JsonObject ?: return@mapNotNull null
            val length = track["length"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val name = track.obj("title")?.localized() ?: context.getString(R.string.jasmr_client_name_1)
            JpChapter(name, start, track.obj("title")?.str("chinese")).also { start += length }
        }
        val source = d.str("source")?.takeIf { it.isNotBlank() }
        return SiteDetail(
            title = title,
            titleAlt = titleAlt,
            code = d.str("rjCode") ?: code,
            cover = d.str("thumbnail")?.let(::absolute),
            date = "",
            circles = listOfNotNull(circleName?.let { SiteTerm(it, SiteQuery.Search(it)) }),
            voices = voices,
            illustrators = emptyList(),
            tags = tagTerms,
            images = d.arr("images")
                .mapNotNull { (it as? JsonObject)?.str("source")?.let(::absolute) },
            streams = listOfNotNull(source?.let { SiteStream("", absolute(it)) }),
            chapters = chapters,
            pageUrl = "$BASE/watch/${d.str("rjCode") ?: code}",
            downloadUrl = null,
        )
    }

    private fun post(o: JsonObject): SitePost? {
        val code = o.str("rjCode") ?: return null
        val title = o.localized("title") ?: return null
        // 搜索结果的 circle 是 JSON 编码的字符串，需二次 parse
        val circle = o.str("circle")?.let { raw ->
            runCatching { AppJson.parseToJsonElement(raw) as JsonObject }.getOrNull()
        }
        return SitePost(
            key = "jasmr:$code",
            url = "$BASE/watch/$code",
            title = title,
            titleAlt = o.obj("title")?.str("chinese"),
            date = o.str("duration").orEmpty(),
            code = code,
            cv = null,
            circle = circle?.str("romaji") ?: circle?.str("kana"),
            cover = o.str("image")?.let(::absolute),
            adult = o.str("ageRating") == "r18",
        )
    }

    private suspend fun getJson(url: String): JsonObject? = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url)
            .header("Accept", "application/json")
            .header("Referer", "$BASE/")
            .build()
        http.client(10, 20).newCall(request).execute().use { response ->
            if (response.code == 404) return@use null
            if (response.code !in 200..299) throw JapaneseException(context.getString(R.string.emoe_client_root_3, response.code))
            val body = response.body?.string().orEmpty()
            runCatching { AppJson.parseToJsonElement(body) as JsonObject }.getOrNull()
        }
    }

    private fun absolute(path: String): String = if (path.startsWith("http")) path else BASE + path
}

private fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

/** 五语字段取日文原文优先，其次中文、英文；中文译文另存 titleAlt 切换。 */
private fun JsonObject.localized(key: String): String? =
    (this[key] as? JsonObject)?.localized()

private fun JsonObject.localized(): String? =
    str("japanese") ?: str("chinese") ?: str("english") ?: str("korean") ?: str("spanish")

/** 字段类型不保证时安全取：不是数组/对象就当没有，不让一个字段拖垮整个详情。 */
private fun JsonObject.arr(key: String): JsonArray = when (val v = this[key]) {
    is JsonArray -> v
    // tracks/tags/images 等字段是 JSON 编码的字符串，需二次 parse
    is JsonPrimitive -> v.contentOrNull
        ?.let { runCatching { AppJson.parseToJsonElement(it) as? JsonArray }.getOrNull() }
        ?: JsonArray(emptyList())
    else -> JsonArray(emptyList())
}
private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
