package com.nlhaiuy.asplayer.core

import org.jsoup.Jsoup
import java.net.URLEncoder

/** ASMR18：服务器渲染的网页，列表是卡片，作品页的播放器脚本经过打包混淆，这里还原出 m3u8 地址。 */
object Asmr18 {
    const val BASE = "https://asmr18.fans"

    /** 下载音频的 cdn 要求带这个来源页。 */
    const val REFERER = "$BASE/"

    fun isMediaHost(host: String?): Boolean = host != null && host.endsWith("cloudintech.net")

    /** 首页分区。girls（乙女向）不收：既不出现在标签里，列表和搜索结果里也会被过滤掉。 */
    val tabs = listOf(
        Section("boys", com.nlhaiuy.asplayer.R.string.a18_tab_boys, "boys", paged = true),
        Section("allages", com.nlhaiuy.asplayer.R.string.a18_tab_allages, "allages", paged = true),
        Section("trend", com.nlhaiuy.asplayer.R.string.a18_tab_trend, "trend", paged = false),
        Section("popularity", com.nlhaiuy.asplayer.R.string.a18_tab_popularity, "popularity", paged = false),
        Section("rated", com.nlhaiuy.asplayer.R.string.a18_tab_rated, "rated", paged = false),
    )

    data class Section(val key: String, @androidx.annotation.StringRes val labelRes: Int, val path: String, val paged: Boolean)
}

object Asmr18Parser {
    /** 只认男子向け与全年齢向け的作品页；girls 等别的分区不匹配。 */
    private val card = Regex("""^https://asmr18\.fans/(boys|allages)/(rj\d+)/?$""", RegexOption.IGNORE_CASE)
    private val dateText = Regex("""(\d{4})年(\d{1,2})月(\d{1,2})日""")
    private val rjOnly = Regex("""^RJ\d+$""", RegexOption.IGNORE_CASE)
    private val fallbackStream = Regex("""https?://cdn\d+\.cloudintech\.net/[^'"<>\s]+\.m3u8""")

    private fun encode(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** 分区或分类页的地址；这个分区不分页时，第二页起返回 null。 */
    fun pathUrl(path: String, page: Int, paged: Boolean = true): String? = when {
        page <= 1 -> "${Asmr18.BASE}/$path/"
        paged -> "${Asmr18.BASE}/$path/page/$page/"
        else -> null
    }

    /** 站内搜索一次返回所有结果，没有第二页。 */
    fun searchUrl(text: String) = "${Asmr18.BASE}/?s=${encode(text)}"

    fun date(text: String): String {
        val m = dateText.find(text) ?: return text.trim()
        val (y, mo, d) = m.destructured
        return "%s-%02d-%02d".format(y, mo.toInt(), d.toInt())
    }

    /**
     * 是不是正常搜索页：无结果页正文有「作品が見つかりませんでした」（2026-12-22 实测
     * 搜不存在的 RJ 号），有结果页带作品列表结构。反爬/改版空页两者都没有，
     * 系列查找据此把空结果判没查准而非确定没有。
     */
    fun looksLikeSearchPage(html: String): Boolean =
        html.contains("作品が見つかりませんでした") || html.contains("post-list")

    fun parseList(html: String): SitePage {
        val doc = Jsoup.parse(html)
        val seen = HashSet<String>()
        val items = doc.select("a[href]").mapNotNull { a ->
            val href = a.attr("href")
            val m = card.find(href) ?: return@mapNotNull null
            val img = a.selectFirst("img") ?: return@mapNotNull null
            val code = m.groupValues[2].uppercase()
            if (!seen.add(code)) return@mapNotNull null
            val title = a.select("span").firstOrNull { s ->
                s.text().isNotBlank() && s.parents().none { it.hasClass("post-list-time") }
            }?.text()?.trim() ?: img.attr("alt").trim()
            SitePost(
                key = "a18:$code",
                url = "${Asmr18.BASE}/${m.groupValues[1].lowercase()}/${code.lowercase()}/",
                title = title,
                date = date(a.selectFirst(".post-list-time")?.text().orEmpty()),
                code = code,
                cv = null,
                circle = null,
                cover = img.attr("src").takeIf { it.isNotEmpty() },
                adult = m.groupValues[1].equals("boys", true),
            )
        }
        return SitePage(items, doc.selectFirst("link[rel=next]") != null)
    }

    fun parseDetail(html: String, url: String): SiteDetail {
        val doc = Jsoup.parse(html)
        val code = card.find(url)?.groupValues?.get(2)?.uppercase()
        val streams = ArrayList<SiteStream>()
        for (content in doc.select("div.tabs div.tab_content")) {
            val id = content.id().removeSuffix("_content")
            val label = doc.selectFirst("label.tab_item[for=$id]")?.text()?.trim().orEmpty()
            val script = content.select("script").map { it.data() }.firstOrNull { it.contains("eval(function(p,a,c,k,e,d)") }
            val link = script?.let { unpack(it) ?: fallbackStream.find(it)?.value }
                ?: label.takeIf { rjOnly.matches(it) }?.uppercase()?.let { "https://cdn3.cloudintech.net/file/$it/$it.m3u8" }
            if (link != null && streams.none { it.url == link }) streams += SiteStream(label.ifEmpty { code.orEmpty() }, link)
        }
        val terms = doc.select("#post-tag a[href]").mapNotNull { a ->
            val href = a.attr("href")
            if (!href.startsWith("${Asmr18.BASE}/")) return@mapNotNull null
            val path = href.removePrefix("${Asmr18.BASE}/").trim('/')
            if (path.isEmpty()) return@mapNotNull null
            path.substringBefore('/') to SiteTerm(a.text().trim(), SiteQuery.Term(path, a.text().trim()))
        }
        fun of(vararg kinds: String) = terms.filter { it.first in kinds }.map { it.second }
        return SiteDetail(
            title = doc.selectFirst("#post-data h1")?.text()?.trim().orEmpty(),
            code = code,
            cover = doc.selectFirst("video[poster]")?.attr("poster")?.takeIf { it.isNotEmpty() },
            date = date(doc.selectFirst("#post-time")?.text().orEmpty()),
            circles = of("circle"),
            voices = of("cv"),
            illustrators = of("illustrator"),
            series = of("series"),
            tags = of("genre"),
            images = emptyList(),
            streams = streams,
            chapters = chapters(doc),
            pageUrl = url,
            downloadUrl = null,
        )
    }

    /** 章节名前面粘着序号（“1导入”）：按 1、2、3 的顺序依次去掉；“特典①”这类没有序号的原样保留。 */
    private fun chapters(doc: org.jsoup.nodes.Document): List<JpChapter> {
        var expected = 1
        return doc.select("#chapter a[data-value]").map { a ->
            var title = a.ownText().trim()
            val prefix = expected.toString()
            if (title.startsWith(prefix) && title.length > prefix.length) {
                title = title.removePrefix(prefix).trim()
                expected++
            }
            JpChapter(title, a.attr("data-value").toIntOrNull() ?: 0)
        }
    }

    /** 还原 Dean Edwards 打包（eval(function(p,a,c,k,e,d)…)）的脚本，返回里面的 m3u8 地址。 */
    fun unpack(script: String): String? {
        val m = Regex("""\}\('((?:[^'\\]++|\\.)*+)',(\d+),(\d+),'((?:[^'\\]++|\\.)*+)'\.split\('\|'\)""").find(script) ?: return null
        val unescape = Regex("""\\(.)""")
        var payload = unescape.replace(m.groupValues[1]) { it.groupValues[1] }
        val radix = m.groupValues[2].toInt()
        var count = m.groupValues[3].toInt()
        val words = m.groupValues[4].split('|')
        if (radix < 2) return null
        fun word(c: Int): String {
            val head = if (c < radix) "" else word(c / radix)
            val d = c % radix
            return head + if (d > 35) (d + 29).toChar().toString() else d.toString(36)
        }
        while (count-- > 0) {
            val w = words.getOrNull(count)
            if (w.isNullOrEmpty()) continue
            payload = Regex("""\b${Regex.escape(word(count))}\b""").replace(payload, Regex.escapeReplacement(w))
        }
        return Regex("""https?://[^'"\s]+\.m3u8""").find(payload)?.value
    }
}
