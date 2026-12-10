package com.nlhaiuy.asplayer.core

/** 在线页里“按网页抓取”的站点共用的数据：各站各自解析成这些，界面和播放只认它们。 */
sealed interface SiteQuery {
    data object Home : SiteQuery
    data class Search(val text: String) : SiteQuery

    /** 站内的分类页：[path] 是站点根之后的路径（如 cv/xxx、tag/xxx），[label] 给界面显示。 */
    data class Term(val path: String, val label: String) : SiteQuery
}

data class SiteTab(val key: String, val label: String)

data class SiteTerm(val name: String, val query: SiteQuery)

data class SitePost(
    /** 站内唯一的标识，列表去重和滚动位置用。 */
    val key: String,
    val url: String,
    val title: String,
    val date: String,
    val code: String?,
    val cv: String?,
    val circle: String?,
    val cover: String?,
    val adult: Boolean,
)

fun SitePost.toMap(): Map<String, Any?> = mapOf(
    "key" to key, "url" to url, "title" to title, "date" to date, "code" to code,
    "cv" to cv, "circle" to circle, "cover" to cover, "adult" to adult,
)

fun sitePostOf(m: Map<*, *>): SitePost? {
    val key = m.str("key") ?: return null
    val url = m.str("url") ?: return null
    return SitePost(
        key = key,
        url = url,
        title = m.str("title").orEmpty(),
        date = m.str("date").orEmpty(),
        code = m.str("code"),
        cv = m.str("cv"),
        circle = m.str("circle"),
        cover = m.str("cover"),
        adult = m["adult"] == true,
    )
}

data class SitePage(val items: List<SitePost>, val hasNext: Boolean)

data class SiteStream(val label: String, val url: String)

data class SiteDetail(
    val title: String,
    val code: String?,
    val cover: String?,
    val date: String,
    val circles: List<SiteTerm>,
    val voices: List<SiteTerm>,
    val illustrators: List<SiteTerm>,
    val series: List<SiteTerm> = emptyList(),
    val tags: List<SiteTerm>,
    val images: List<String>,
    val streams: List<SiteStream>,
    val chapters: List<JpChapter>,
    val pageUrl: String,
    val downloadUrl: String?,
) {
    val artist: String? get() = voices.joinToString("、") { it.name }.ifEmpty { null } ?: circles.firstOrNull()?.name
}

/** 各站的图片和音频域名没有来源页就返回 403：按域名给出该带的 Referer，别的域名返回 null。 */
object MediaReferer {
    fun forHost(host: String?): String? = when {
        Japanese.isMediaHost(host) -> Japanese.REFERER
        Asmr18.isMediaHost(host) -> Asmr18.REFERER
        else -> null
    }
}
