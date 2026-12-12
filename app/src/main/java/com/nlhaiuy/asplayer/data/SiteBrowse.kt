package com.nlhaiuy.asplayer.data

import com.nlhaiuy.asplayer.diagnostics.DebugLog

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nlhaiuy.asplayer.core.AppJson
import kotlinx.serialization.decodeFromString
import com.nlhaiuy.asplayer.core.SiteDetail
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.core.SiteQuery
import com.nlhaiuy.asplayer.core.SiteTab
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.room.withTransaction

/** 一个网页站点的浏览状态：列表、分栏、搜索、打开的作品。滚动状态放在这里，离开页面再回来位置还在。 */
class SiteBrowse(
    val site: Site,
    private val scope: CoroutineScope,
    private val store: Store,
    private val db: OnlineDb,
    /** 全局黑白名单：返回 true 的作品不出现在首页和搜索列表里（自己收藏、看过的不受影响）。 */
    private val hide: (SitePost) -> Boolean = { false },
) {
    val items = mutableStateListOf<SitePost>()
    val grid = LazyGridState()

    /** 当前看的是首页（home）还是本站的收藏（favorites）、历史（history）。 */
    var shelf by mutableStateOf("home")
        private set
    /** 收藏与历史存 Room（site_shelf 表），这里是 Flow 的镜像，界面读法不变。 */
    val favorites = mutableStateListOf<SitePost>()
    val history = mutableStateListOf<SitePost>()

    init {
        // 旧版收藏/历史是 DataStore 里的 JSON：Room 为空时导入一次，导入后清掉旧键，
        // 免得用户清空历史后重启又被旧数据灌回来。
        scope.launch {
            for (name in listOf("favorites", "history")) {
                runCatching {
                    if (db.siteShelfDao().count(site.key, name) == 0) {
                        val legacy = loadLegacyShelf(name)
                        DebugLog.log("migrate") {
                            "站点收藏/历史旧 JSON 导入 site=${site.key} shelf=$name 条数=${legacy.size}"
                        }
                        if (legacy.isNotEmpty()) {
                            db.siteShelfDao().insertAll(
                                legacy.distinctBy { it.key }
                                    .mapIndexed { i, post -> SiteShelfRow.of(site.key, name, i, post) }
                            )
                        }
                    }
                    // Room 已是唯一数据源：旧 JSON 键删掉，不留双份
                    store.removeSiteShelf(site.key, name)
                }
            }
        }
        scope.launch {
            db.siteShelfDao().flow(site.key, "favorites").collect { rows ->
                favorites.clear(); favorites.addAll(rows.map { it.toPost() })
                if (shelf == "favorites") { items.clear(); items.addAll(favorites) }
            }
        }
        scope.launch {
            db.siteShelfDao().flow(site.key, "history").collect { rows ->
                history.clear(); history.addAll(rows.map { it.toPost() })
                if (shelf == "history") { items.clear(); items.addAll(history) }
            }
        }
    }

    private fun loadLegacyShelf(name: String): List<SitePost> =
        runCatching { AppJson.decodeFromString<List<SitePost>>(store.siteShelf(site.key, name)) }
            .getOrDefault(emptyList()).filter { it.key.isNotBlank() && it.url.isNotBlank() }

    /** 整架替换写回 Room（收藏/历史最多百来条，事务里删后插入即可）；本地镜像已先行更新。 */
    private fun saveShelf(name: String, list: List<SitePost>) {
        val rows = list.mapIndexed { i, post -> SiteShelfRow.of(site.key, name, i, post) }
        scope.launch {
            runCatching {
                db.withTransaction {
                    db.siteShelfDao().clear(site.key, name)
                    db.siteShelfDao().insertAll(rows)
                }
            }
        }
    }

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

    /** 黑白名单改了：把当前首页列表里新被挡掉的作品去掉（收藏、历史不动）。 */
    fun refilter() {
        if (shelf == "home") items.removeAll { hide(it) }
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
                var number = next
                var result = withContext(Dispatchers.Default) { site.list(query, tab, number) }
                var fresh = emptyList<SitePost>()
                var skipped = 0
                while (true) {
                    val known = items.map { it.key }.toSet()
                    // 同一页里也可能有重复条目：列表用 key 作网格键，重复会直接闪退
                    fresh = result.items.filter { it.key !in known && !hide(it) }.distinctBy { it.key }
                    // 一页全被屏蔽时接着取下一页，免得列表看起来到头了；最多往后看几页
                    if (fresh.isNotEmpty() || !result.hasNext || skipped >= 5) break
                    skipped++
                    number++
                    result = withContext(Dispatchers.Default) { site.list(query, tab, number) }
                }
                items += fresh
                page = number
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
