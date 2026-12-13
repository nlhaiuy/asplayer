package com.nlhaiuy.asplayer.data

import com.nlhaiuy.asplayer.diagnostics.DebugLog

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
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
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.room.withTransaction

/**
 * 一个网页站点的浏览状态：分区根列表（发现/收藏/历史小分区）、搜索下钻各自的列表、打开的作品。
 * 根列表与每个搜索目的地各持一份 [SiteListState]，嵌套搜索互不覆盖，返回不靠状态回滚。
 * 滚动状态放在列表状态里，离开页面再回来位置还在。
 */
class SiteBrowse(
    val site: Site,
    private val scope: CoroutineScope,
    private val store: Store,
    private val db: OnlineDb,
    /** 全局黑白名单：返回 true 的作品不出现在首页和搜索列表里（自己收藏、看过的不受影响）。 */
    private val hide: (SitePost) -> Boolean = { false },
) {
    /** 分区根列表状态（发现小分区的查询/页签/滚动）。 */
    val rootList = SiteListState(site, scope, hide)

    // 根列表的便捷转发：界面与 ViewModel 读法不变
    val items get() = rootList.items
    val grid get() = rootList.grid
    val query get() = rootList.query
    val tab get() = rootList.tab
    val loading get() = rootList.loading
    val error get() = rootList.error
    val hasNext get() = rootList.hasNext
    var challenge: String?
        get() = rootList.challenge
        set(value) { rootList.challenge = value }

    /** 搜索下钻目的地各自的列表状态，按目的地 id 持有，移除后清理。 */
    private val searchLists = mutableMapOf<Long, SiteListState>()

    fun searchList(id: Long, query: SiteQuery): SiteListState =
        searchLists.getOrPut(id) { SiteListState(site, scope, hide).also { it.show(query) } }

    fun closeSearch(id: Long) { searchLists.remove(id)?.cancel() }

    /** 根列表与各搜索列表的条目合集：详情目的地按 postKey 找回列表数据用。 */
    fun allItems(): List<SitePost> = rootList.items + searchLists.values.flatMap { it.items }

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
            if (store.siteShelfMigrated(site.key)) return@launch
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
            store.markSiteShelfMigrated(site.key)
        }
        scope.launch {
            db.siteShelfDao().flow(site.key, "favorites").collect { rows ->
                favorites.clear(); favorites.addAll(rows.map { it.toPost() })
                if (shelf == "favorites") { rootList.items.clear(); rootList.items.addAll(favorites) }
            }
        }
        scope.launch {
            db.siteShelfDao().flow(site.key, "history").collect { rows ->
                history.clear(); history.addAll(rows.map { it.toPost() })
                if (shelf == "history") { rootList.items.clear(); rootList.items.addAll(history) }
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
        if (shelf == "history") rootList.items.clear()
    }

    /** 看收藏或历史小分区：页内切换，列表来自本地，不请求网站、不产生导航历史。 */
    fun showShelf(name: String) {
        post = null
        shelf = name
        rootList.showLocal(if (name == "favorites") favorites else history)
    }

    /** 最近打开的作品（验证重试等用）；详情页渲染读 [details] 里自己那份。 */
    var post by mutableStateOf<SitePost?>(null)
        private set

    /** 详情页数据按 postKey 持有：系列/同站跳转时旧页面不被覆盖，退场动画中不提前清理。 */
    val details = mutableStateMapOf<String, SiteWorkDetail>()
    private val detailJobs = HashMap<String, Job>()

    /** 详情预取缓存：列表可见区及接下来几个提前取好，点进作品页直接显示，不再等加载。 */
    private val detailCache = LinkedHashMap<String, SiteDetail>()
    private val detailInFlight = HashMap<String, Deferred<SiteDetail?>>()
    private val prefetchJobs = HashMap<String, Job>()
    private val prefetchGate = Semaphore(2)

    private fun cacheDetail(key: String, d: SiteDetail) {
        detailCache[key] = d
        while (detailCache.size > 60) detailCache.remove(detailCache.keys.first())
    }

    /** 取详情：缓存命中直接返回；在途的同一作品只发一次请求（预取与点开共用）。 */
    private suspend fun fetchDetail(p: SitePost): SiteDetail? {
        detailCache[p.key]?.let { return it }
        val deferred = detailInFlight[p.key] ?: scope.async {
            try {
                withContext(Dispatchers.Default) { site.detail(p) }
                    ?.also { cacheDetail(p.key, it) }
            } finally {
                detailInFlight.remove(p.key)
            }
        }.also { detailInFlight[p.key] = it }
        return deferred.await()
    }

    /**
     * 预取一批作品详情（列表可见区 + 接下来几个）：限并发 2、已缓存/在途跳过；
     * 不在这一批里的旧预取取消，快速滑动时不堆积过期请求。失败静默，点开时正常加载。
     */
    fun prefetch(posts: List<SitePost>) {
        val wanted = posts.map { it.key }.toSet()
        prefetchJobs.entries.removeAll { (key, job) ->
            if (key !in wanted && key !in details) { job.cancel(); true } else false
        }
        for (p in posts) {
            if (p.key in detailCache || p.key in detailInFlight || prefetchJobs[p.key]?.isActive == true) continue
            prefetchJobs[p.key] = scope.launch {
                runCatching { prefetchGate.withPermit { fetchDetail(p) } }
            }
        }
    }

    /** 分区根换查询或页签（发现小分区内），从第一页重新开始。 */
    fun show(query: SiteQuery = this.query, tab: SiteTab = this.tab) {
        shelf = "home"
        post = null
        rootList.show(query, tab)
    }

    /** 黑白名单改了：把根列表与各搜索列表里新被挡掉的作品去掉（收藏、历史不动）。 */
    fun refilter() {
        if (shelf == "home") rootList.refilter()
        searchLists.values.forEach { it.refilter() }
    }

    fun more() = rootList.more()

    fun open(p: SitePost) {
        history.removeAll { it.key == p.key }
        history.add(0, p)
        if (history.size > 100) history.removeRange(100, history.size)
        saveShelf("history", history)
        post = p
        // 预取缓存命中直接显示；没命中先用列表数据渲染，详情回来再补全
        val old = details[p.key]
        details[p.key] = SiteWorkDetail(p, old?.detail ?: detailCache[p.key])
        loadDetail(p)
    }

    fun reloadDetail(postKey: String) {
        details[postKey]?.post?.let { loadDetail(it) }
    }

    private fun loadDetail(p: SitePost) {
        challenge = null
        if (details[p.key]?.detail != null) return
        detailJobs[p.key]?.cancel()
        detailJobs[p.key] = scope.launch {
            try {
                val d = fetchDetail(p)
                // 目的地已移除时不复活条目，结果已进 detailCache
                details[p.key]?.let {
                    details[p.key] = if (d == null) it.copy(error = "网站上没有这部作品") else it.copy(detail = d, error = null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: JapaneseChallenge) {
                challenge = e.url
            } catch (e: Exception) {
                details[p.key]?.let { details[p.key] = it.copy(error = e.message ?: "加载失败") }
            }
        }
    }

    /** 详情目的地真正移除后（Navigation 3 onPop）才清理该 postKey 的数据。 */
    fun close(postKey: String) {
        detailJobs.remove(postKey)?.cancel()
        details.remove(postKey)
        if (post?.key == postKey) post = null
    }

    /** 验证通过后：重新加载当前页或作品。 */
    fun retryAfterChallenge() {
        challenge = null
        post?.let { reloadDetail(it.key) } ?: more()
    }
}

/**
 * 一份站点列表状态：查询、页签、已加载条目、滚动、分页进度。
 * 分区根与每个搜索下钻目的地各一份，互不覆盖。
 */
class SiteListState(
    private val site: Site,
    private val scope: CoroutineScope,
    private val hide: (SitePost) -> Boolean,
) {
    val items = mutableStateListOf<SitePost>()
    val grid = LazyGridState()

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

    private var page = 0
    var hasNext by mutableStateOf(true)
        private set
    private var job: Job? = null

    fun cancel() { job?.cancel() }

    /** 本地列表（收藏/历史小分区）：不请求网站。 */
    fun showLocal(list: List<SitePost>) {
        job?.cancel()
        items.clear()
        items += list
        hasNext = false
        loading = false
        error = null
        challenge = null
        scope.launch { grid.scrollToItem(0) }
    }

    /** 换查询或页签，从第一页重新开始。 */
    fun show(query: SiteQuery = this.query, tab: SiteTab = this.tab) {
        job?.cancel()
        this.query = query
        this.tab = tab
        items.clear()
        page = 0
        hasNext = true
        loading = false
        error = null
        challenge = null
        scope.launch { grid.scrollToItem(0) }
        more()
    }

    /** 黑白名单改了：把当前列表里新被挡掉的作品去掉。 */
    fun refilter() {
        items.removeAll { hide(it) }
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
}

/** 一部站点作品的详情页数据，按 postKey 存放在 [SiteBrowse.details]。 */
data class SiteWorkDetail(
    val post: SitePost,
    val detail: SiteDetail? = null,
    val error: String? = null,
)
