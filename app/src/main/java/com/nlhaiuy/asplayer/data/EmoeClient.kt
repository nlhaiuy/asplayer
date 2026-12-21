package com.nlhaiuy.asplayer.data

import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.Emoe
import com.nlhaiuy.asplayer.core.SiteDetail
import com.nlhaiuy.asplayer.core.SitePage
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.core.SiteQuery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/** EMOE 匿名 JSON 接口；字段解析在 core/Emoe.kt。 */
class EmoeClient(private val http: Http) {
    suspend fun list(query: SiteQuery, order: String, page: Int, source: String = "all"): SitePage {
        val keyword = when (query) {
            SiteQuery.Home -> null
            is SiteQuery.Search -> query.text
            is SiteQuery.Term -> query.label
        }
        val url = (Emoe.BASE + if (keyword == null) "/api/works" else "/api/search").toHttpUrl().newBuilder()
            .apply { if (keyword != null) addQueryParameter("keyword", keyword) }
            .addQueryParameter("order", order)
            .apply { if (source != "all") addQueryParameter("source", source) }
            .addQueryParameter("sort", "desc")
            .addQueryParameter("page", page.toString())
            .build()
        val root = getJson(url.toString()) as? JsonObject ?: return SitePage(emptyList(), false)
        return Emoe.parsePage(root, source)
    }

    suspend fun detail(post: SitePost): SiteDetail? {
        val id = post.key.removePrefix("emoe:").toLongOrNull() ?: return null
        val work = getJson("${Emoe.BASE}/api/work/$id") as? JsonObject ?: return null
        val tracks = getJson("${Emoe.BASE}/api/tracks/$id") as? JsonArray ?: JsonArray(emptyList())
        return Emoe.detail(work, tracks, post)
    }

    private suspend fun getJson(url: String) = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url)
            .header("Accept", "application/json")
            .header("Referer", Emoe.BASE + "/")
            .build()
        http.client(10, 20).newCall(request).execute().use { response ->
            if (response.code == 404) return@use null
            if (response.code !in 200..299) throw JapaneseException("网站返回 ${response.code}")
            val body = response.body?.string().orEmpty()
            runCatching { AppJson.parseToJsonElement(body) }.getOrNull()
        }
    }
}
