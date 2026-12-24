package com.nlhaiuy.asplayer.core

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLDecoder

/** japaneseasmr.com：没有 JSON 接口，列表和作品页都是服务器渲染的网页，这里把网页解析成数据。 */
object Japanese {
    const val BASE = "https://japaneseasmr.com"

    /** 图片和音频所在的域名没有这个来源页就返回 403。 */
    const val REFERER = "$BASE/"

    /** 媒体文件的域名（pic*.weeabo0.xyz 与 v.weeab0o.xyz）；站内故意把字母拼错，这里按特征匹配。 */
    fun isMediaHost(host: String?): Boolean = host != null && (host.endsWith("weeabo0.xyz") || host.endsWith("weeab0o.xyz"))
}

data class JpTerm(val name: String, val slug: String)

data class JpChapter(val title: String, val startSeconds: Int, val titleAlt: String? = null)

data class JpPost(
    val id: Int,
    val title: String,
    /** YYYY-MM-DD */
    val date: String,
    val rjCode: String?,
    val cv: String?,
    val cover: String?,
    val categories: List<JpTerm>,
    /** 分类里不是分级、“requested” 和题材的那一个。 */
    val circle: String?,
    val nsfw: Boolean,
    val tagSlugs: List<String>,
)

data class JpPage(val items: List<JpPost>, val page: Int, val hasNext: Boolean)

data class JpDetail(
    val id: Int,
    val title: String,
    /** “[YYMMDD][社团] 标题 [RJ…]” */
    val fullTitle: String?,
    val circle: String?,
    val rjCode: String?,
    val cv: String?,
    val cover: String?,
    val images: List<String>,
    /** 任意格式的音频地址，每个文件一条；播放时要带 [Japanese.REFERER]。 */
    val streams: List<String>,
    val chapters: List<JpChapter>,
    val tags: List<JpTerm>,
    val downloadUrl: String?,
) {
    val url: String get() = "${Japanese.BASE}/$id/"
}

enum class JpSort(@androidx.annotation.StringRes val labelRes: Int, val params: String) {
    Newest(com.nlhaiuy.asplayer.R.string.sort_latest, ""),
    PopularWeek(com.nlhaiuy.asplayer.R.string.jp_sort_week, "orderby=post_views&order=desc&date=week"),
    PopularMonth(com.nlhaiuy.asplayer.R.string.jp_sort_month, "orderby=post_views&order=desc&date=month"),
    PopularYear(com.nlhaiuy.asplayer.R.string.jp_sort_year, "orderby=post_views&order=desc&date=year"),
    PopularAll(com.nlhaiuy.asplayer.R.string.jp_sort_total, "orderby=post_views&order=desc"),
    Oldest(com.nlhaiuy.asplayer.R.string.jp_sort_oldest, "orderby=date&order=asc"),
}

sealed interface JpQuery {
    data object Latest : JpQuery
    data class Search(val text: String) : JpQuery
    data class Tag(val slug: String, val label: String = slug) : JpQuery
    data class Category(val slug: String) : JpQuery
}

object JapaneseParser {
    // 站内的分类里不是社团的：“requested”和题材；分级以 rating/ 开头，另外处理
    private val nonCircle = setOf("requested", "otokonoko", "futanari")
    private val nsfwRatings = setOf("rating/maniax", "rating/extreme")
    private val rjCode = Regex("""\[((?:RJ|VJ|BJ)\d+)]""")
    private val numeric = Regex("""^\d+$""")

    fun listUrl(query: JpQuery, page: Int = 1, sort: JpSort = JpSort.Newest): String {
        val p = if (page > 1) "page/$page/" else ""
        val qs = if (sort.params.isEmpty()) "" else "?${sort.params}"
        return when (query) {
            JpQuery.Latest -> "${Japanese.BASE}/$p$qs"
            // 用路径形式：带查询串的地址 Cloudflare 一律要验证；文字里的 / 会让地址 404
            is JpQuery.Search -> "${Japanese.BASE}/search/${encode(query.text.replace('/', ' '))}/$p$qs"
            is JpQuery.Tag -> "${Japanese.BASE}/tag/${encodePath(query.slug)}/$p$qs"
            is JpQuery.Category -> "${Japanese.BASE}/category/${encodePath(query.slug)}/$p$qs"
        }
    }

    private fun encode(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    private fun encodePath(s: String) = s.split('/').joinToString("/") { encode(it) }

    /** 解码路径片段；不合法的编码返回 null，该链接跳过而不是让整页失败。 */
    private fun decode(s: String): String? = try {
        URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun trimSlash(s: String) = s.removeSuffix("/")

    /** `/<base>/` 下 rel 完全一致的链接。 */
    private fun terms(scope: Element, rel: String, base: String): List<JpTerm> {
        val prefix = "${Japanese.BASE}/$base/"
        return scope.select("a[href]").mapNotNull { a ->
            val href = a.attr("href")
            if (a.attr("rel") != rel || !href.startsWith(prefix)) return@mapNotNull null
            val slug = decode(trimSlash(href.removePrefix(prefix))) ?: return@mapNotNull null
            JpTerm(a.text().trim(), slug)
        }
    }

    private fun cv(scope: Element): String? =
        scope.select("*").firstOrNull { it.children().isEmpty() && it.text().trim().startsWith("CV:") }
            ?.text()?.trim()?.removePrefix("CV:")?.trim()

    /**
     * 是不是正常搜索页：WordPress 在 body class 带 search-results（有结果）或
     * search-no-results（无结果），列表容器带 site-archive-posts。Cloudflare 验证页、
     * 空页、改版后的陌生结构都没有这些标记，系列查找据此把空结果判没查准而非确定没有。
     */
    fun looksLikeSearchPage(html: String): Boolean =
        html.contains("search-results") || html.contains("search-no-results") ||
            html.contains("site-archive-posts")

    fun parseList(html: String, page: Int): JpPage {
        val doc = Jsoup.parse(html)
        val postClass = Regex("""^post-(\d+)$""")
        val items = doc.select("li.site-archive-post").mapNotNull { li ->
            val id = li.classNames().firstNotNullOfOrNull { postClass.find(it)?.groupValues?.get(1)?.toIntOrNull() }
                ?: return@mapNotNull null
            val categories = terms(li, "category tag", "category")
            val tagSlugs = li.classNames().filter { it.startsWith("tag-") }
                .mapNotNull { decode(it.removePrefix("tag-")) }
                .filter { !numeric.matches(it) }
            JpPost(
                id = id,
                title = li.selectFirst("h2.entry-title a")?.text()?.trim().orEmpty(),
                date = li.selectFirst("time[datetime]")?.attr("datetime").orEmpty(),
                rjCode = rjCode.find(li.text())?.groupValues?.get(1),
                cv = cv(li),
                cover = li.selectFirst("[data-src]")?.attr("data-src"),
                categories = categories,
                circle = categories.firstOrNull { it.slug !in nonCircle && !it.slug.startsWith("rating/") }?.name,
                nsfw = categories.any { it.slug in nsfwRatings },
                tagSlugs = tagSlugs,
            )
        }
        return JpPage(items, page, doc.selectFirst(".next.page-numbers") != null)
    }

    /** 同一首的多种格式、多个播放器会重复：按去掉扩展名的文件名去重，留第一个；文件名里的空格要编码。 */
    private fun streams(doc: Document): List<String> {
        val seen = HashSet<String>()
        val out = ArrayList<String>()
        for (e in doc.select("source, audio, video")) {
            val src = e.attr("src")
            if (src.isEmpty()) continue
            val url = src.replace(" ", "%20")
            if (seen.add(url.replace(Regex("""\.\w+$"""), ""))) out += url
        }
        return out
    }

    fun parsePost(html: String, id: Int): JpDetail {
        val doc = Jsoup.parse(html)
        val fullTitle = doc.selectFirst("#work_title_jp")?.text()?.trim()
        val voice = doc.selectFirst("#voice_actors")?.text()?.trim()
        // 章节表每个播放器都渲染一遍，只读第一张
        val chapterTable = doc.selectFirst("table#plyr-chapter-playlist")
        return JpDetail(
            id = id,
            title = doc.selectFirst("h1.page-title")?.text()?.trim().orEmpty(),
            fullTitle = fullTitle,
            circle = fullTitle?.let { Regex("""^\[\d+]\[([^\]]+)]""").find(it)?.groupValues?.get(1) },
            rjCode = Regex("""rjcode='([^']+)'""").find(html)?.groupValues?.get(1)
                ?: fullTitle?.let { Regex("""\[((?:RJ|VJ|BJ)\d+)]$""").find(it)?.groupValues?.get(1) },
            // 较早的作品把同样的 “CV:” 行写在正文里，没有 voice_actors
            cv = if (voice != null && voice.startsWith("CV:")) voice.removePrefix("CV:").trim()
            else cv(doc.selectFirst(".entry-content") ?: doc),
            cover = doc.selectFirst("a#img_cover")?.attr("href")?.takeIf { it.isNotEmpty() },
            images = doc.select("a[id^=img_]").map { it.attr("href") }.filter { it.isNotEmpty() },
            streams = streams(doc),
            chapters = chapterTable?.select("a[data-track-title]").orEmpty().map { a ->
                JpChapter(a.attr("data-track-title").trim(), a.attr("data-value").toIntOrNull() ?: 0)
            },
            tags = terms(doc, "tag", "tag"),
            downloadUrl = doc.select("a[href]").map { it.attr("href") }
                .firstOrNull { it.startsWith("${Japanese.BASE}/dlc.php?f=") },
        )
    }
}
