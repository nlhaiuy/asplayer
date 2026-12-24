package com.nlhaiuy.asplayer.data

import com.nlhaiuy.asplayer.core.Asmr18
import com.nlhaiuy.asplayer.core.CatalogItem
import com.nlhaiuy.asplayer.core.PartitionNames
import com.nlhaiuy.asplayer.core.Asmr18Parser
import com.nlhaiuy.asplayer.core.Japanese
import com.nlhaiuy.asplayer.core.JapaneseParser
import com.nlhaiuy.asplayer.core.JpPost
import com.nlhaiuy.asplayer.core.JpQuery
import com.nlhaiuy.asplayer.core.JpSort
import com.nlhaiuy.asplayer.core.SiteDetail
import com.nlhaiuy.asplayer.core.SitePage
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.core.SiteQuery
import com.nlhaiuy.asplayer.core.SiteStream
import com.nlhaiuy.asplayer.core.SiteTab
import com.nlhaiuy.asplayer.core.SiteTerm

/** 按网页抓取的在线站点。界面、浏览状态和播放都只依赖这个接口，新增站点只需再写一个实现。 */
interface Site {
    /** 存进设置、站点切换菜单里用的标识。 */
    val key: String
    val name: String
    @get:androidx.annotation.StringRes val searchHintRes: Int

    /** 首页的分栏（排序或分区）。 */
    val tabs: List<SiteTab>

    /** 页签之外的筛选行（如 EMOE 来源筛选）；空表示没有。 */
    val filters: List<SiteTab> get() = emptyList()

    /** 年龄分级筛选（EMOE）；空表示没有。 */
    val ageFilters: List<SiteTab> get() = emptyList()

    /** 页签行「只看有字幕」开关（EMOE，照 ASMRONE）；没有字幕筛选接口的站点为 false。 */
    val subtitleToggle: Boolean get() = false

    suspend fun list(query: SiteQuery, tab: SiteTab, page: Int): SitePage
    suspend fun list(query: SiteQuery, tab: SiteTab, page: Int, filter: SiteTab?): SitePage = list(query, tab, page)
    suspend fun list(query: SiteQuery, tab: SiteTab, page: Int, filter: SiteTab?, ageFilter: SiteTab?): SitePage =
        list(query, tab, page, filter)
    suspend fun list(query: SiteQuery, tab: SiteTab, page: Int, filter: SiteTab?, ageFilter: SiteTab?, subtitleOnly: Boolean): SitePage =
        list(query, tab, page, filter, ageFilter)
    suspend fun detail(post: SitePost): SiteDetail?

    /**
     * 按 RJ 号精确查找收录（系列跳转/全站搜索用）：返回精确匹配的条目，空列表是确定没有；
     * 返回 null 是页面结构异常/空页没查准，不能当作没有。默认走站内搜索过滤，
     * 抓网页的站覆写以区分正常搜索页与反爬/改版空页。
     */
    suspend fun lookup(code: String): List<SitePost>? =
        list(SiteQuery.Search(code), tabs.first(), 1).items
            .filter { it.code.equals(code, ignoreCase = true) }

    /** 搜索框候选目录（标签/声优/社团带计数）；没有目录接口的站点为空，界面不显示候选。 */
    suspend fun catalog(): List<CatalogItem> = emptyList()
}

class Sites(context: android.content.Context, client: JapaneseClient, http: Http, emoeClient: EmoeClient = EmoeClient(context, http)) {
    val all: List<Site> = listOf(JapaneseSite(client), Asmr18Site(client), JasmrSite(JasmrClient(context, http)), EmoeSite(emoeClient))
    fun find(key: String): Site? = all.firstOrNull { it.key == key }
}

class JapaneseSite(private val client: JapaneseClient) : Site {
    override val key = "jp"
    override val name = PartitionNames.JP
    override val searchHintRes = com.nlhaiuy.asplayer.R.string.search_hint_full
    override val tabs = JpSort.entries.map { SiteTab(it.name, it.labelRes) }

    private fun post(p: JpPost) = SitePost(
        key = "jp:${p.id}",
        url = "${Japanese.BASE}/${p.id}/",
        title = p.title,
        date = p.date,
        code = p.rjCode,
        cv = p.cv,
        circle = p.circle,
        cover = p.cover,
        adult = p.nsfw,
    )

    override suspend fun list(query: SiteQuery, tab: SiteTab, page: Int): SitePage {
        val q = when (query) {
            SiteQuery.Home -> JpQuery.Latest
            is SiteQuery.Search -> JpQuery.Search(query.text)
            is SiteQuery.Term -> JpQuery.Tag(query.path.removePrefix("tag/"), query.label)
        }
        val sort = JpSort.entries.firstOrNull { it.name == tab.key } ?: JpSort.Newest
        val result = client.page(q, page, sort)
        return SitePage(result.items.map(::post), result.hasNext)
    }

    override suspend fun lookup(code: String): List<SitePost>? {
        // 搜索页 404/结构异常按没查准：正常搜索页（有结果或无结果）带 WordPress 搜索标记，
        // Cloudflare 验证页与空页没有，不能误判确定没有
        val html = client.html(JapaneseParser.listUrl(JpQuery.Search(code))) ?: return null
        val items = JapaneseParser.parseList(html, 1).items.map(::post)
        if (items.isEmpty() && !JapaneseParser.looksLikeSearchPage(html)) return null
        return items.filter { it.code.equals(code, ignoreCase = true) }
    }

    override suspend fun detail(post: SitePost): SiteDetail? {
        val id = post.key.removePrefix("jp:").toIntOrNull() ?: return null
        val d = client.post(id) ?: return null
        val voices = d.cv?.split(Regex("""\s*[,，、]\s*""")).orEmpty().filter { it.isNotBlank() }
        return SiteDetail(
            title = d.title,
            code = d.rjCode,
            cover = d.cover,
            date = post.date,
            circles = listOfNotNull(d.circle?.let { SiteTerm(it, SiteQuery.Search(it)) }),
            voices = voices.map { SiteTerm(it, SiteQuery.Search(it)) },
            illustrators = emptyList(),
            tags = d.tags.map { SiteTerm(it.name, SiteQuery.Term("tag/${it.slug}", it.name)) },
            images = d.images,
            streams = d.streams.map { SiteStream("", it) },
            chapters = d.chapters,
            pageUrl = d.url,
            downloadUrl = d.downloadUrl,
        )
    }
}

class Asmr18Site(private val client: JapaneseClient) : Site {
    override val key = "a18"
    override val name = PartitionNames.A18
    override val searchHintRes = com.nlhaiuy.asplayer.R.string.search_hint_no_tag
    override val tabs = Asmr18.tabs.map { SiteTab(it.key, it.labelRes) }

    override suspend fun list(query: SiteQuery, tab: SiteTab, page: Int): SitePage {
        val section = Asmr18.tabs.firstOrNull { it.key == tab.key } ?: Asmr18.tabs.first()
        val (url, paged) = when (query) {
            SiteQuery.Home -> Asmr18Parser.pathUrl(section.path, page, section.paged) to section.paged
            // 搜索一次给出全部结果，没有第二页
            is SiteQuery.Search -> (if (page == 1) Asmr18Parser.searchUrl(query.text) else null) to false
            is SiteQuery.Term -> Asmr18Parser.pathUrl(query.path, page) to true
        }
        if (url == null) return SitePage(emptyList(), false)
        val html = client.html(url) ?: return SitePage(emptyList(), false)
        val result = Asmr18Parser.parseList(html)
        return if (paged) result else result.copy(hasNext = false)
    }

    override suspend fun lookup(code: String): List<SitePost>? {
        // 搜索页 404/结构异常按没查准：正常无结果页有「見つかりませんでした」，
        // 反爬/改版空页没有，不能误判确定没有
        val html = client.html(Asmr18Parser.searchUrl(code)) ?: return null
        val items = Asmr18Parser.parseList(html).items
        if (items.isEmpty() && !Asmr18Parser.looksLikeSearchPage(html)) return null
        return items.filter { it.code.equals(code, ignoreCase = true) }
    }

    override suspend fun detail(post: SitePost): SiteDetail? =
        client.html(post.url)?.let { Asmr18Parser.parseDetail(it, post.url) }
}

class JasmrSite(private val client: JasmrClient) : Site {
    override val key = "jasmr"
    override val name = PartitionNames.JASMR
    override val searchHintRes = com.nlhaiuy.asplayer.R.string.search_hint_jasmr
    override val tabs = listOf(
        SiteTab("uploadDateDescending", com.nlhaiuy.asplayer.R.string.sort_latest),
        SiteTab("viewsDescending", com.nlhaiuy.asplayer.R.string.sort_views),
        SiteTab("likesDescending", com.nlhaiuy.asplayer.R.string.sort_likes),
    )

    override suspend fun list(query: SiteQuery, tab: SiteTab, page: Int): SitePage {
        val text = when (query) {
            SiteQuery.Home -> ""
            is SiteQuery.Search -> query.text
            is SiteQuery.Term -> query.path
        }
        return client.search(text, tab.key, page)
    }

    override suspend fun lookup(code: String): List<SitePost>? =
        // JSON API 返回 404/解析不出按没查准，不当确定没有
        client.searchPage(code, tabs.first().key, 1)?.items
            ?.filter { it.code.equals(code, ignoreCase = true) }

    override suspend fun detail(post: SitePost): SiteDetail? {
        val code = post.code ?: post.key.removePrefix("jasmr:")
        return client.detail(code)
    }
}

class EmoeSite(private val client: EmoeClient) : Site {
    override val key = "emoe"
    override val name = PartitionNames.EMOE
    override val searchHintRes = com.nlhaiuy.asplayer.R.string.search_hint_full
    override val tabs = listOf(
        SiteTab("release", com.nlhaiuy.asplayer.R.string.sort_latest),
        SiteTab("dl_count", com.nlhaiuy.asplayer.R.string.sort_sales),
        SiteTab("rate_average_2dp", com.nlhaiuy.asplayer.R.string.sort_rating),
    )

    override val filters = com.nlhaiuy.asplayer.core.Emoe.sourceFilters
    override val ageFilters = com.nlhaiuy.asplayer.core.Emoe.ageFilters
    override val subtitleToggle = true

    override suspend fun list(query: SiteQuery, tab: SiteTab, page: Int): SitePage =
        client.list(query, tab.key, page)

    override suspend fun list(query: SiteQuery, tab: SiteTab, page: Int, filter: SiteTab?, ageFilter: SiteTab?, subtitleOnly: Boolean): SitePage =
        client.list(query, tab.key, page, filter?.key ?: "all", ageFilter?.key ?: "0", subtitleOnly)

    override suspend fun detail(post: SitePost): SiteDetail? = client.detail(post)

    override suspend fun catalog(): List<CatalogItem> = client.catalog()
}
