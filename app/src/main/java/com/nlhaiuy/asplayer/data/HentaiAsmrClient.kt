package com.nlhaiuy.asplayer.data

import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.SiteDetail
import com.nlhaiuy.asplayer.core.SitePage
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.core.SiteQuery
import com.nlhaiuy.asplayer.core.SiteStream
import com.nlhaiuy.asplayer.core.SiteTerm
import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/**
 * hentaiasmr.moe：WordPress 站，列表/搜索走 REST /wp-json/wp/v2/posts（_embed 带封面与词条），
 * 详情音轨 REST 没有，抓详情 HTML 里的 CDN 直链补（cdn.hentaiasmr.moe/mf/<文章ID>/<序号>.mp3，
 * 播放必须带 Referer，见 MediaReferer）。社团/系列无结构化字段，只有声优/分类/标签。
 * 解析全容错：字段缺失或类型不对只丢该字段，不拖垮整页。
 */
class HentaiAsmrClient(context: Context, private val http: Http) {
    private val context: Context = context.applicationContext
    @Volatile private var cookie: String? = null

    /** 与 WebView 共用 UA（去掉 ; wv）：OkHttp 默认 UA 被 Cloudflare 直接 403，放行 cookie 也只认拿到它的 UA。 */
    @SuppressLint("SetJavaScriptEnabled")
    private fun userAgent(): String = WebSettings.getDefaultUserAgent(context).replace("; wv", "")

    companion object {
        const val BASE = "https://hentaiasmr.moe"
        const val PAGE_SIZE = 24
        private val RJ = Regex("""RJ\d{6,8}""", RegexOption.IGNORE_CASE)
        private val MP3 = Regex("""https?://cdn\.hentaiasmr\.moe/mf/(\d+)/(\d+)\.mp3""")
        private val IMG = Regex("""<img[^>]+(?:data-src|data-lazy-src|src)=["']([^"']+)["']""")
        private val OG_IMAGE = Regex("""<meta[^>]+property=["']og:image["'][^>]+content=["']([^"']+)["']|<meta[^>]+content=["']([^"']+)["'][^>]+property=["']og:image["']""")
    }

    suspend fun list(query: SiteQuery, sort: String, page: Int): SitePage {
        val builder = "$BASE/wp-json/wp/v2/posts".toHttpUrl().newBuilder()
            .addQueryParameter("_embed", "1")
            .addQueryParameter("per_page", PAGE_SIZE.toString())
            .addQueryParameter("page", page.toString())
        when (query) {
            SiteQuery.Home -> Unit
            is SiteQuery.Search -> builder.addQueryParameter("search", query.text)
            is SiteQuery.Term -> {
                val (taxonomy, slug) = query.path.split("/", limit = 2)
                    .let { it.first() to it.getOrElse(1) { "" } }
                val id = termId(taxonomy, slug) ?: return SitePage(emptyList(), false)
                builder.addQueryParameter(
                    when (taxonomy) {
                        "category" -> "categories"
                        "tag" -> "tags"
                        else -> taxonomy
                    },
                    id.toString(),
                )
            }
        }
        when (sort) {
            "random" -> builder.addQueryParameter("orderby", "rand")
            // 热门/最长 REST 无对应字段，带站内 filter 参数尝试，站不认就退回最新
            "popular", "longest" -> builder
                .addQueryParameter("filter", sort)
                .addQueryParameter("orderby", "date")
            else -> builder.addQueryParameter("orderby", "date")
        }
        val (root, totalPages) = getJsonArray(builder.build().toString())
            ?: return SitePage(emptyList(), false)
        var items = root.mapNotNull { (it as? JsonObject)?.let(::post) }
        // _embed 没带封面时按 featured_media 批量查 media 端点补
        val missing = root.mapNotNull { it as? JsonObject }
            .filter { cover(it) == null }
            .mapNotNull { it["featured_media"]?.jsonPrimitive?.intOrNull?.takeIf { id -> id > 0 } }
            .distinct()
        if (missing.isNotEmpty()) {
            val covers = mediaCovers(missing)
            if (covers.isNotEmpty()) {
                val byPost = root.mapNotNull { it as? JsonObject }.associate {
                    (it["id"]?.jsonPrimitive?.intOrNull ?: 0) to
                        covers[it["featured_media"]?.jsonPrimitive?.intOrNull]
                }
                items = items.map { post ->
                    if (post.cover == null) post.copy(cover = byPost[post.key.removePrefix("hentai:").toIntOrNull()]) else post
                }
            }
        }
        return SitePage(items, page < totalPages)
    }

    suspend fun detail(post: SitePost): SiteDetail? {
        val id = post.key.removePrefix("hentai:").toLongOrNull() ?: return null
        val url = "$BASE/wp-json/wp/v2/posts/$id".toHttpUrl().newBuilder()
            .addQueryParameter("_embed", "1").build()
        val d = getJsonObject(url.toString()) ?: return null
        val title = d.rendered("title") ?: post.title
        val link = d.str("link") ?: post.url
        val terms = terms(d)
        val content = d.rendered("content").orEmpty()
        val html = getText(link).orEmpty()
        val unescaped = html.replace("\\/", "/") + content.replace("\\/", "/")
        var streams = MP3.findAll(unescaped)
            .map { it.value to (it.groupValues[2].toIntOrNull() ?: 0) }
            .distinctBy { it.first }
            .sortedBy { it.second }
            .map { SiteStream("Track ${it.second}", it.first) }
            .toList()
        // HTML 里没有直链（播放器懒加载）：按 mf/<文章ID>/<序号>.mp3 逐轨探测
        if (streams.isEmpty()) streams = probeStreams(id)
        return SiteDetail(
            title = title,
            code = RJ.find(title)?.value?.uppercase() ?: RJ.find(content)?.value?.uppercase() ?: post.code,
            cover = cover(d) ?: d["featured_media"]?.jsonPrimitive?.intOrNull
                ?.takeIf { it > 0 }?.let { mediaCovers(listOf(it))[it] }
                ?: OG_IMAGE.find(html)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }
                ?: IMG.findAll(html).map { it.groupValues[1] }
                    .firstOrNull { "placeholder" !in it && (".webp" in it || ".jpg" in it || ".png" in it) }
                ?: post.cover,
            date = d.str("date")?.take(10).orEmpty(),
            circles = emptyList(),
            voices = terms.filter { it.first in ACTOR_TAXONOMIES }
                .map { SiteTerm(it.second, SiteQuery.Term("actor/${it.third}", it.second)) },
            illustrators = emptyList(),
            tags = terms.filter { it.first !in ACTOR_TAXONOMIES }
                .map {
                    val prefix = if (it.first == "category") "category" else "tag"
                    SiteTerm(it.second, SiteQuery.Term("$prefix/${it.third}", it.second))
                },
            images = IMG.findAll(content).map { it.groupValues[1] }.distinct().toList(),
            streams = streams,
            chapters = emptyList(),
            pageUrl = link,
            downloadUrl = null,
        )
    }

    private fun post(o: JsonObject): SitePost? {
        val id = o["id"]?.jsonPrimitive?.intOrNull ?: return null
        val title = o.rendered("title") ?: return null
        val voices = terms(o).filter { it.first in ACTOR_TAXONOMIES }.map { it.second }
        return SitePost(
            key = "hentai:$id",
            url = o.str("link") ?: "$BASE/?p=$id",
            title = title,
            date = o.str("date")?.take(10).orEmpty(),
            code = RJ.find(title)?.value?.uppercase(),
            cv = voices.joinToString("、").ifEmpty { null },
            circle = null,
            cover = cover(o),
            adult = true,
        )
    }

    private fun cover(o: JsonObject): String? {
        val media = (o.obj("_embedded")?.arr("wp:featuredmedia")?.firstOrNull() as? JsonObject)
        return media?.let(::mediaUrl)
            ?: o.obj("yoast_head_json")?.arr("og_image")?.firstOrNull()
                ?.let { (it as? JsonObject)?.str("url") }
            ?: o.rendered("content")?.let { IMG.find(it)?.groupValues?.get(1) }
                ?.takeIf { "placeholder" !in it }
    }

    private fun mediaUrl(media: JsonObject): String? {
        media.str("source_url")?.let { return it }
        val sizes = media.obj("media_details")?.obj("sizes")
        if (sizes != null) {
            for (name in listOf("full", "large", "medium_large", "medium", "thumbnail")) {
                sizes.obj(name)?.str("source_url")?.let { return it }
            }
            sizes.values.firstOrNull()?.let { (it as? JsonObject)?.str("source_url")?.let { url -> return url } }
        }
        return media.rendered("guid")
    }

    /** featured_media id 批量换封面 URL。 */
    private suspend fun mediaCovers(ids: List<Int>): Map<Int, String> {
        val url = "$BASE/wp-json/wp/v2/media".toHttpUrl().newBuilder()
            .addQueryParameter("include", ids.joinToString(","))
            .addQueryParameter("per_page", ids.size.toString())
            .build()
        val (root, _) = getJsonArray(url.toString()) ?: return emptyMap()
        return root.mapNotNull { it as? JsonObject }.mapNotNull { media ->
            val id = media["id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            mediaUrl(media)?.let { id to it }
        }.toMap()
    }

    /** mf/<id>/<n>.mp3 逐轨探测（带 Referer/UA/cookie），404 即止，上限 50 轨。 */
    private suspend fun probeStreams(id: Long): List<SiteStream> = withContext(Dispatchers.IO) {
        val found = mutableListOf<SiteStream>()
        for (n in 1..50) {
            val url = "https://cdn.hentaiasmr.moe/mf/$id/$n.mp3"
            CookieManager.getInstance().getCookie(BASE)
                ?.takeIf { it.contains("cf_clearance=") }?.let { cookie = it }
            val code = runCatching {
                val req = Request.Builder().url(url).head()
                    .header("User-Agent", userAgent())
                    .header("Referer", "$BASE/")
                    .apply { cookie?.let { header("Cookie", it) } }
                    .build()
                http.client(10, 20).newCall(req).execute().use { it.code }
            }.getOrNull()
            if (code == 200 || code == 206) found += SiteStream("Track $n", url) else break
        }
        found
    }

    /** _embedded 的 wp:term 是按 taxonomy 分组的数组：摊平成 (taxonomy, name, slug)。 */
    private fun terms(o: JsonObject): List<Triple<String, String, String>> {
        val groups = o.obj("_embedded")?.arr("wp:term") ?: return emptyList()
        return groups.flatMap { group ->
            (group as? JsonArray).orEmpty().mapNotNull { el ->
                val term = el as? JsonObject ?: return@mapNotNull null
                val name = term.str("name")?.let(::decode) ?: return@mapNotNull null
                Triple(term.str("taxonomy").orEmpty(), name, term.str("slug") ?: name)
            }
        }
    }

    /** 分类/标签/声优 slug 换 term id：先 slug 精确查，声优查不到再按名字搜。 */
    private suspend fun termId(taxonomy: String, slug: String): Int? {
        val endpoints = when (taxonomy) {
            "category" -> listOf("categories")
            "tag" -> listOf("tags")
            else -> listOf("actors", "actor")
        }
        for (endpoint in endpoints) {
            for (param in listOf("slug", "search")) {
                val url = "$BASE/wp-json/wp/v2/$endpoint".toHttpUrl().newBuilder()
                    .addQueryParameter(param, slug).build()
                val (root, _) = getJsonArray(url.toString()) ?: continue
                val hit = root.mapNotNull { it as? JsonObject }
                    .firstOrNull { param == "slug" || it.str("name") == slug || it.str("slug") == slug }
                    ?: root.firstOrNull() as? JsonObject
                hit?.get("id")?.jsonPrimitive?.intOrNull?.let { return it }
            }
        }
        return null
    }

    private suspend fun getJsonArray(url: String): Pair<JsonArray, Int>? = withContext(Dispatchers.IO) {
        request(url) { code, body, totalPages ->
            if (code == 404) return@request null
            if (code !in 200..299) throw JapaneseException("网站返回 $code")
            val root = runCatching { AppJson.parseToJsonElement(body) as? JsonArray }.getOrNull()
                ?: return@request null
            root to totalPages
        }
    }

    private suspend fun getJsonObject(url: String): JsonObject? = withContext(Dispatchers.IO) {
        request(url) { code, body, _ ->
            if (code == 404) return@request null
            if (code !in 200..299) throw JapaneseException("网站返回 $code")
            runCatching { AppJson.parseToJsonElement(body) as? JsonObject }.getOrNull()
        }
    }

    private suspend fun getText(url: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            request(url) { code, body, _ -> body.takeIf { code in 200..299 } }
        }.getOrNull()
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T> request(url: String, parse: (Int, String, Int) -> T?): T? {
        // 可见验证弹窗通过后 cookie 在 WebView 的 CookieManager 里，必须同步过来再重试，
        // 否则重试不带 cf_clearance 又被拦，形成「去验证→跳回来」循环
        CookieManager.getInstance().getCookie(BASE)
            ?.takeIf { it.contains("cf_clearance=") }?.let { cookie = it }
        val first = plain(url, parse)
        if (first !== CHALLENGED) return first as T?
        // Cloudflare 挑战：后台 WebView 过验证拿 cookie，再带 cookie 重试；还不行抛验证异常走可见 WebView
        cookie = try { withTimeout(25_000) { clearance() } } catch (e: TimeoutCancellationException) { null }
            ?: throw JapaneseChallenge(BASE)
        val retry = plain(url, parse)
        if (retry === CHALLENGED) throw JapaneseChallenge(BASE)
        return retry as T?
    }

    private val CHALLENGED = Any()

    private fun <T> plain(url: String, parse: (Int, String, Int) -> T?): Any? {
        val req = Request.Builder().url(url)
            .header("User-Agent", userAgent())
            .header("Accept", "application/json, text/html,application/xhtml+xml")
            .header("Accept-Language", "ja,en;q=0.8,zh;q=0.6")
            .header("Referer", "$BASE/")
            .apply { cookie?.let { header("Cookie", it) } }
            .build()
        return http.client(10, 20).newCall(req).execute().use { response ->
            if (response.code == 403 && response.header("cf-mitigated") == "challenge") return CHALLENGED
            val totalPages = response.header("X-WP-TotalPages")?.toIntOrNull() ?: 1
            parse(response.code, response.body?.string().orEmpty(), totalPages)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun clearance(): String? = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val web = WebView(context)
            web.settings.javaScriptEnabled = true
            web.settings.userAgentString = userAgent()
            fun check(view: WebView) {
                if (!cont.isActive) return
                val c = CookieManager.getInstance().getCookie(BASE)
                // 只认 cf_clearance：验证页标题随语言变（Just a moment/请稍候），
                // 拿标题判定会提前返回空 cookie，重试必被拦
                if (c.orEmpty().contains("cf_clearance=")) {
                    CookieManager.getInstance().flush()
                    cont.resume(c)
                    view.destroy()
                }
            }
            web.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, finished: String) {
                    check(view)
                    // 验证通过后页面会自己重载，cookie 也可能晚于 onPageFinished 落盘，轮询兜底
                    view.postDelayed({ check(view) }, 1_000)
                    view.postDelayed({ check(view) }, 2_500)
                }
            }
            cont.invokeOnCancellation { web.post { web.destroy() } }
            web.loadUrl(BASE)
        }
    }

    private fun decode(text: String): String = text
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#039;", "'").replace("&apos;", "'")
        .replace(Regex("""&#(\d+);""")) { it.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: it.value }
        .trim()
}

private val ACTOR_TAXONOMIES = setOf("actor", "actors", "cv", "voice_actor")

private fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

/** WP 的 title/content 是 {rendered: "..."}，标题带 HTML 实体。 */
private fun JsonObject.rendered(key: String): String? =
    obj(key)?.str("rendered")?.let { raw ->
        raw.replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#039;", "'").replace("&nbsp;", " ")
            .replace(Regex("""&#(\d+);""")) { it.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: it.value }
            .replace(Regex("""\s+"""), " ")
            .trim()
            .ifEmpty { null }
    }
