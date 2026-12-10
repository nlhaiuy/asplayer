package com.nlhaiuy.asplayer.data

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nlhaiuy.asplayer.core.Json
import com.nlhaiuy.asplayer.core.SiteDetail
import com.nlhaiuy.asplayer.core.list
import com.nlhaiuy.asplayer.core.obj
import com.nlhaiuy.asplayer.core.sitePostOf
import com.nlhaiuy.asplayer.core.toMap
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.core.SiteQuery
import com.nlhaiuy.asplayer.core.SiteTab
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

/** 一个网页站点的浏览状态：列表、分栏、搜索、打开的作品。滚动状态放在这里，离开页面再回来位置还在。 */
class SiteBrowse(val site: Site, private val scope: CoroutineScope, private val store: Store) {
    val items = mutableStateListOf<SitePost>()
    val grid = LazyGridState()

    /** 当前看的是首页（home）还是本站的收藏（favorites）、历史（history）。 */
    var shelf by mutableStateOf("home")
        private set
    val favorites = mutableStateListOf<SitePost>().also { it.addAll(loadShelf("favorites")) }
    val history = mutableStateListOf<SitePost>().also { it.addAll(loadShelf("history")) }

    private fun loadShelf(name: String): List<SitePost> =
        runCatching { Json.parse(store.siteShelf(site.key, name)).list().mapNotNull { it.obj()?.let(::sitePostOf) } }.getOrDefault(emptyList())

    private fun saveShelf(name: String, list: List<SitePost>) = store.saveSiteShelf(site.key, name, Json.write(list.map { it.toMap() }))

    fun isFavorite(p: SitePost) = favorites.any { it.key == p.key }

    fun toggleFavorite(p: SitePost) {
        if (!favorites.removeAll { it.key == p.key }) favorites.add(0, p)
        saveShelf("favorites", favorites)
    }

    fun clearHistory() {
        history.clear()
        saveShelf("history", history)
        if (shelf == "history") items.clear()
    }

    /** 看收藏或历史：列表来自本地，不请求网站。 */
    fun showShelf(name: String) {
        job?.cancel()
        post = null
        shelf = name
        items.clear()
        items += if (name == "favorites") favorites else history
        hasNext = false
        loading = false
        error = null
        challenge = null
        scope.launch { grid.scrollToItem(0) }
    }

    var query by mutableStateOf<SiteQuery>(SiteQuery.Home)
        private set
    var tab by mutableStateOf(site.tabs.first())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** 非空表示被 Cloudflare 拦住，需要在可见的浏览器里通过验证；值是要打开的地址。 */
    var challenge by mutableStateOf<String?>(null)
        private set

    private var page = 0
    var hasNext by mutableStateOf(true)
        private set
    private var job: Job? = null

    /** 当前打开的作品：先用列表里的信息撑起页面，详情加载好再补全。 */
    var post by mutableStateOf<SitePost?>(null)
        private set
    var detail by mutableStateOf<SiteDetail?>(null)
        private set
    var detailError by mutableStateOf<String?>(null)
        private set
    private var detailJob: Job? = null

    /** 换查询或分栏，从第一页重新开始，并回到列表。 */
    fun show(query: SiteQuery = this.query, tab: SiteTab = this.tab) {
        job?.cancel()
        this.query = query
        this.tab = tab
        shelf = "home"
        post = null
        items.clear()
        page = 0
        hasNext = true
        loading = false
        error = null
        challenge = null
        scope.launch { grid.scrollToItem(0) }
        more()
    }

    fun more() {
        if (job?.isActive == true || !hasNext) return
        val next = page + 1
        job = scope.launch {
            loading = true
            error = null
            challenge = null
            try {
                // 抓回来的网页解析放到后台线程：在主线程上解析一整页 HTML 会让界面顿一下
                val result = withContext(Dispatchers.Default) { site.list(query, tab, next) }
                val known = items.map { it.key }.toSet()
                items += result.items.filter { it.key !in known }
                page = next
                hasNext = result.hasNext
            } catch (e: CancellationException) {
                throw e
            } catch (e: JapaneseChallenge) {
                challenge = e.url
            } catch (e: Exception) {
                error = e.message ?: "加载失败"
            } finally {
                loading = false
            }
        }
    }

    fun open(p: SitePost) {
        history.removeAll { it.key == p.key }
        history.add(0, p)
        if (history.size > 100) history.removeRange(100, history.size)
        saveShelf("history", history)
        post = p
        loadDetail(p)
    }

    fun reloadDetail() {
        post?.let { loadDetail(it) }
    }

    private fun loadDetail(p: SitePost) {
        detailJob?.cancel()
        detail = null
        detailError = null
        challenge = null
        detailJob = scope.launch {
            try {
                val d = withContext(Dispatchers.Default) { site.detail(p) }
                if (d == null) detailError = "网站上没有这部作品" else detail = d
            } catch (e: CancellationException) {
                throw e
            } catch (e: JapaneseChallenge) {
                challenge = e.url
            } catch (e: Exception) {
                detailError = e.message ?: "加载失败"
            }
        }
    }

    fun close() {
        detailJob?.cancel()
        post = null
        detail = null
        detailError = null
    }

    /** 验证通过后：重新加载当前页或作品。 */
    fun retryAfterChallenge() {
        challenge = null
        if (post != null) reloadDetail() else more()
    }
}
