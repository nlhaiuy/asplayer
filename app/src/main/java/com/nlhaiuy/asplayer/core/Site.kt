package com.nlhaiuy.asplayer.core

import kotlinx.serialization.Serializable

/** 在线页里“按网页抓取”的站点共用的数据：各站各自解析成这些，界面和播放只认它们。 */
sealed interface SiteQuery {
    data object Home : SiteQuery
    data class Search(val text: String) : SiteQuery

    /** 站内的分类页：[path] 是站点根之后的路径（如 cv/xxx、tag/xxx），[label] 给界面显示。 */
    data class Term(val path: String, val label: String) : SiteQuery
}

data class SiteTab(val key: String, @androidx.annotation.StringRes val labelRes: Int)

data class SiteTerm(val name: String, val query: SiteQuery)

@Serializable
data class SitePost(
    /** 站内唯一的标识，列表去重和滚动位置用。 */
    val key: String = "",
    val url: String = "",
    val title: String = "",
    val date: String = "",
    val code: String? = null,
    val cv: String? = null,
    val circle: String? = null,
    val cover: String? = null,
    val adult: Boolean = false,
    /** 译文标题（JASMR 中文），界面切换显示用。 */
    val titleAlt: String? = null,
    /** 来源标签（EMOE 的本地/ASMRONE/ASMR18/质量筛出），卡片显示。 */
    val source: String? = null,
    val rating: Double = 0.0,
    val ratingCount: Long = 0,
    val downloads: Long = 0,
    val durationSec: Long = 0,
    val hasSubtitle: Boolean = false,
    val tags: List<String> = emptyList(),
    /** 本地进度标记（想听/在听/听过/重听/搁置，PROGRESS 的 key）；只存进度架。 */
    val progress: String? = null,
    /** 封面兜底候选（EMOE 译版号图床 404 时退原版号），加载失败依次试。 */
    val coverFallbacks: List<String> = emptyList(),
    /** 价格（日元，EMOE 接口 price 字段）；null 是该站没给价格，不显示。0 是免费。 */
    val price: Long? = null,
)

data class SitePage(val items: List<SitePost>, val hasNext: Boolean)

data class SiteStream(
    val label: String,
    val url: String,
    val subtitleUrl: String? = null,
    val subtitleName: String? = null,
    val source: String? = null,
    /** 文件夹路径（曲目树层级分组用），根目录为空。 */
    val folder: String = "",
    val durationSec: Long = 0,
    val size: Long = 0,
)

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
    /** 图片按文件夹分组（文件树站点 EMOE 用；章节型站点为空，走 [images] 平铺）。 */
    val imageGroups: List<FileTree.ImageGroup> = emptyList(),
    /** 台本与说明 txt/pdf（文件树站点用，与 ASMRONE/本地同一节）。 */
    val documents: List<Extra> = emptyList(),
    val streams: List<SiteStream>,
    val chapters: List<JpChapter>,
    val pageUrl: String,
    val downloadUrl: String?,
    val titleAlt: String? = null,
    val rating: Double = 0.0,
    val ratingCount: Long = 0,
    val downloads: Long = 0,
    val durationSec: Long = 0,
    /** 作品级来源（EMOE 按音轨来源汇总）。 */
    val source: String? = null,
    val coverFallbacks: List<String> = emptyList(),
    /** 价格（日元，EMOE）；null 是没给，不显示。0 是免费。 */
    val price: Long? = null,
) {
    val artist: String? get() = voices.joinToString("、") { it.name }.ifEmpty { null } ?: circles.firstOrNull()?.name
}

/** 各站的图片和音频域名没有来源页就返回 403：按域名给出该带的 Referer，别的域名返回 null。 */
object MediaReferer {
    fun forHost(host: String?): String? = when {
        Japanese.isMediaHost(host) -> Japanese.REFERER
        Asmr18.isMediaHost(host) -> Asmr18.REFERER
        host == "www.jasmr.net" || host == "jasmr.net" -> "https://www.jasmr.net/"
        host == "asmr.emoe.top" || host == "raw.kiko-play-niptan.one" || host == "kiko-play-niptan.one" ||
            host == "fast.kiko-play-niptan.one" || host == "large.kiko-play-niptan.one" ||
            (host != null && host.endsWith(".cloudintech.net")) -> "https://asmr.emoe.top/"
        else -> null
    }
}
