package com.nlhaiuy.asplayer.data

import com.nlhaiuy.asplayer.diagnostics.DebugLog

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.nlhaiuy.asplayer.core.AccountScope
import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.Emoe
import com.nlhaiuy.asplayer.core.PROGRESS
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
import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import com.nlhaiuy.asplayer.R

/**
 * 一个网页站点的浏览状态：分区根列表（发现/收藏/历史小分区）、搜索下钻各自的列表、打开的作品。
 * 根列表与每个搜索目的地各持一份 [SiteListState]，嵌套搜索互不覆盖，返回不靠状态回滚。
 * 滚动状态放在列表状态里，离开页面再回来位置还在。
 */
class SiteBrowse(
    private val context: android.content.Context,
    val site: Site,
    private val scope: CoroutineScope,
    private val store: Store,
    private val db: OnlineDb,
    /** 全局黑白名单：返回 true 的作品不出现在首页和搜索列表里（自己收藏、看过的不受影响）。 */
    private val hide: (SitePost) -> Boolean = { false },
    /** 云端账号同步（只有 EMOE 有）：登录后收藏/进度/历史与云端合并，未登录保持本地架。 */
    private val cloud: EmoeAccountRepository? = null,
) {
    /** 分区根列表状态（发现小分区的查询/页签/滚动）。 */
    val rootList = SiteListState({ context.getString(R.string.online_view_model_merged_1) }, site, scope, RoomSiteListCache(db), hide)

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
        searchLists.getOrPut(id) {
            // 照 ASMRONE：搜索目的地首次打开以发现根部当前字幕开关快照初始化，之后各自独立
            SiteListState({ context.getString(R.string.online_view_model_merged_1) }, site, scope, RoomSiteListCache(db), hide)
                .also { it.initSubtitleOnly(rootList.subtitleOnly); it.show(query) }
        }

    /**
     * 切换「只看有字幕」。发现根部与根部原地搜索是同一份状态（照 ASMRONE 根部共享），
     * 两边同步、非可见那份只作废不预加载；搜索下钻目的地只动自己那份。
     */
    fun toggleSubtitle(list: SiteListState) {
        val on = !list.subtitleOnly
        list.setSubtitleOnly(on)
        when (list) {
            rootList -> searchLists[LOCAL_SEARCH_LIST_ID]?.setSubtitleOnly(on, ensureNow = false)
            searchLists[LOCAL_SEARCH_LIST_ID] -> rootList.setSubtitleOnly(on, ensureNow = false)
        }
    }

    fun closeSearch(id: Long) { searchLists.remove(id)?.cancel() }

    /** 根列表与各搜索列表的条目合集：详情目的地按 postKey 找回列表数据用。 */
    fun allItems(): List<SitePost> = rootList.allItems() + searchLists.values.flatMap { it.allItems() } + favorites + history + marked

    /** 当前看的是首页（home）还是本站的收藏（favorites）、历史（history）。 */
    /** JASMR 标题/章节显示中文译文（默认日文原文），页签与详情共用。 */
    var chineseTitle by mutableStateOf(false)

    var shelf by mutableStateOf("home")
        private set
    /** 收藏与历史存 Room（site_shelf 表），这里是 Flow 的镜像，界面读法不变。 */
    val favorites = mutableStateListOf<SitePost>()
    val history = mutableStateListOf<SitePost>()
    /** EMOE 进度架（想听/在听/听过/重听/搁置）：与 ASMRONE 同一套 PROGRESS，登录后与云端同步；其他站点不用进度，恒空。 */
    val marked = mutableStateListOf<SitePost>()

    /** 云端同步失败提示（界面弹一次就清）；null 表示没有。 */
    var syncError by mutableStateOf<String?>(null)
        private set

    fun clearSyncError() { syncError = null }

    /** 进度架当前档位筛选，默认第一档（想听），与 ASMRONE 进度页签同语义，没有「全部」。 */
    var markedFilter by mutableStateOf(PROGRESS.first().first)
        private set

    fun selectMarkedFilter(progress: String) {
        markedFilter = progress
        if (shelf == "marked") rootList.updateLocal(markedShown())
    }

    /** 进度架按当前档位筛选后要显示的列表。 */
    fun markedShown(): List<SitePost> = marked.filter { it.progress == markedFilter }

    /**
     * EMOE 本地架的账号数据空间（与 ASMRONE 的 AccountScope 同模式）：
     * 登录/退出/换账号只切换空间不删数据，切回原样；未登录独立空间。
     * 其他站点无账号，恒为站点 key。
     */
    private var shelfScope: String = currentShelfScope()
    private var shelfJobs: List<Job> = emptyList()
    /** 当前空间三架是否都已从 Room 载入（同步合并前等它，免得把本地独有当不存在）。 */
    private var shelvesReadyScope: String? = null
    private var syncing = false
    private var pendingSync = false
    private var lastSyncAt = 0L

    private fun currentShelfScope(): String =
        if (site.key == "emoe") AccountScope.of(Emoe.BASE, cloud?.current) else site.key

    /** 本地架在 Room 里的 site 列值（EMOE 带账号空间）。 */
    private fun shelfSiteKey(scope: String = shelfScope): String =
        AccountScope.shelfSiteKey(site.key, scope)

    init {
        // 旧版收藏/历史是 DataStore 里的 JSON：Room 为空时导入一次，导入后清掉旧键，
        // 免得用户清空历史后重启又被旧数据灌回来。EMOE 导入当前账号空间。
        scope.launch {
            migrateLegacyShelves()
            observeShelves(shelfScope)
        }
        if (site.key == "emoe") {
            // 账号变化即切架子空间：取消旧空间观察，载入新空间（数据不删，切回还在）
            scope.launch {
                cloud?.account?.collect { account ->
                    val target = AccountScope.of(Emoe.BASE, account)
                    if (target != shelfScope) {
                        // 详情缓存里的媒体地址带旧账号令牌，换账号/登录/退出即作废重取
                        detailCache.clear()
                        details.values.forEach { if (it.detail != null) details[it.post.key] = it.copy(detail = null) }
                        shelfScope = target
                        shelvesReadyScope = null
                        lastSyncAt = 0L
                        observeShelves(target)
                        if (cloud.loggedIn) syncCloud(force = true)
                    }
                }
            }
        } else {
            // JPASMR/ASMR18/JASMR 不用进度：旧进度架数据一次性清掉（Room 行 + 旧 JSON 键），幂等
            scope.launch {
                runCatching {
                    db.siteShelfDao().clear(site.key, "marked")
                    store.removeSiteShelf(site.key, "marked")
                }
            }
        }
        // 启动时已登录：本地架载入后拉云端合并一次
        if (cloud?.loggedIn == true) scope.launch { syncCloud(force = true) }
    }

    /**
     * 旧数据迁移（只跑一次，幂等）：
     * - DataStore 旧 JSON 收藏/历史导入 Room 当前空间；
     * - EMOE 旧无空间行（site="emoe"）归入升级时当前账号空间（已登录）或未登录空间，
     *   与目标空间已有行按 postKey 合并（目标已有优先），迁完删旧行，不丢数据。
     */
    private suspend fun migrateLegacyShelves() {
        // EMOE 旧架迁入当前账号空间：secrets 未灌入时账号未知，
        // 先等真值再定目标空间，不把旧架迁进未登录空间
        if (site.key == "emoe") store.awaitSecrets()
        val key = shelfSiteKey()
        if (site.key == "emoe") {
            // EMOE 不要收藏（进度够用，入口已摘，审计 36）：旧收藏 JSON 与
            // 全部空间的 favorites 行一次性清掉，不观察、不迁移、不恢复功能；
            // 幂等，每次启动执行也只是删空集
            runCatching {
                store.removeSiteShelf(site.key, "favorites")
                db.siteShelfDao().clearShelfForSite(site.key, "favorites")
            }
        }
        if (!store.siteShelfMigrated(site.key)) {
            // EMOE 只迁历史；收藏架已删（见上），不把旧收藏灌进任何空间
            val names = if (site.key == "emoe") listOf("history") else listOf("favorites", "history")
            for (name in names) {
                runCatching {
                    if (db.siteShelfDao().count(key, name) == 0 &&
                        db.siteShelfDao().count(site.key, name) == 0
                    ) {
                        val legacy = loadLegacyShelf(name)
                        DebugLog.log("migrate") {
                            "站点收藏/历史旧 JSON 导入 site=$key shelf=$name 条数=${legacy.size}"
                        }
                        if (legacy.isNotEmpty()) {
                            db.siteShelfDao().insertAll(
                                legacy.distinctBy { it.key }
                                    .mapIndexed { i, post -> SiteShelfRow.of(key, name, i, post) }
                            )
                        }
                    }
                    // Room 已是唯一数据源：旧 JSON 键删掉，不留双份
                    store.removeSiteShelf(site.key, name)
                }
            }
            store.markSiteShelfMigrated(site.key)
        }
        if (site.key == "emoe") {
            for (name in listOf("history", "marked")) {
                runCatching {
                    val old = db.siteShelfDao().rows(site.key, name)
                    if (old.isNotEmpty()) {
                        val existing = db.siteShelfDao().rows(key, name).map { it.postKey }.toSet()
                        val moved = old.filter { it.postKey !in existing }
                            .map { it.copy(site = key) }
                        if (moved.isNotEmpty()) db.siteShelfDao().insertAll(moved)
                        db.siteShelfDao().clear(site.key, name)
                        DebugLog.log("migrate") {
                            "EMOE 旧架子行迁入账号空间 shelf=$name 条数=${moved.size}"
                        }
                    }
                }
            }
        }
    }

    /** 观察当前空间三架（收藏/历史/EMOE 进度）：切空间时取消旧观察、镜像换成新空间数据。 */
    private fun observeShelves(scopeKey: String) {
        shelfJobs.forEach { it.cancel() }
        val key = shelfSiteKey(scopeKey)
        val loaded = mutableSetOf<String>()
        fun markLoaded(name: String) {
            loaded += name
            if (shelfScope == scopeKey && loaded.size >= 3) shelvesReadyScope = scopeKey
        }
        shelfJobs = listOf(
            scope.launch {
                // EMOE 无收藏架（审计 36）：不观察 favorites，残留行已在迁移时清掉
                if (site.key == "emoe") {
                    favorites.clear()
                    markLoaded("favorites")
                } else {
                    db.siteShelfDao().flow(key, "favorites").collect { rows ->
                        if (shelfScope != scopeKey) return@collect
                        favorites.clear(); favorites.addAll(rows.map { it.toPost() })
                        if (shelf == "favorites") rootList.updateLocal(favorites)
                        markLoaded("favorites")
                    }
                }
            },
            scope.launch {
                db.siteShelfDao().flow(key, "history").collect { rows ->
                    if (shelfScope != scopeKey) return@collect
                    history.clear(); history.addAll(rows.map { it.toPost() })
                    if (shelf == "history") rootList.updateLocal(history)
                    markLoaded("history")
                }
            },
            scope.launch {
                if (site.key == "emoe") {
                    db.siteShelfDao().flow(key, "marked").collect { rows ->
                        if (shelfScope != scopeKey) return@collect
                        marked.clear(); marked.addAll(rows.map { it.toPost() })
                        if (shelf == "marked") rootList.updateLocal(markedShown())
                        markLoaded("marked")
                    }
                } else {
                    markLoaded("marked")
                }
            },
        )
    }

    private fun loadLegacyShelf(name: String): List<SitePost> =
        runCatching { AppJson.decodeFromString<List<SitePost>>(store.siteShelf(site.key, name)) }
            .getOrDefault(emptyList()).filter { it.key.isNotBlank() && it.url.isNotBlank() }

    /**
     * 整架替换写回 Room（收藏/历史最多百来条，事务里删后插入即可）；本地镜像已先行更新。
     * 空间键在调用时捕获：异步落盘途中切账号也写回原空间，不串号。
     */
    private fun saveShelf(name: String, list: List<SitePost>, siteKey: String = shelfSiteKey()) {
        val rows = list.mapIndexed { i, post -> SiteShelfRow.of(siteKey, name, i, post) }
        scope.launch {
            runCatching {
                db.useWriterConnection { it.immediateTransaction {
                    db.siteShelfDao().clear(siteKey, name)
                    db.siteShelfDao().insertAll(rows)
                } }
            }
        }
    }

    fun isFavorite(p: SitePost) = favorites.any { it.key == p.key }

    fun toggleFavorite(p: SitePost) {
        // EMOE 不要收藏（进度够用），入口已摘；这里兜底不让收藏映射到云端 marked
        if (site.key == "emoe") return
        if (!favorites.removeAll { it.key == p.key }) favorites.add(0, p)
        saveShelf("favorites", favorites)
    }

    fun progressOf(p: SitePost): String? =
        if (site.key == "emoe") marked.firstOrNull { it.key == p.key }?.progress else null

    /**
     * 设/清进度（null 清除）；想听就是 progress=marked，与 ASMRONE 一致。
     * EMOE 登录后先乐观更新本地架（收藏架同步为 marked 子集）再推云端，
     * 推送失败回滚本地并给出提示，不留假状态。
     */
    fun setProgress(p: SitePost, progress: String?) {
        // 进度只 EMOE 保留，其他站点兜底不写
        if (site.key != "emoe") return
        val prevMarked = marked.toList()
        val scopeAtEdit = shelfScope
        marked.removeAll { it.key == p.key }
        if (progress != null) marked.add(0, p.copy(progress = progress))
        saveShelf("marked", marked)
        if (cloud?.loggedIn == true) {
            val account = cloud ?: return
            val userAtEdit = account.current
            scope.launch {
                try {
                    // 推送途中切账号：不把旧账号的改动推到新账号令牌下
                    if (account.current != userAtEdit) throw IllegalStateException(context.getString(R.string.emoe_account_check_same_account_1))
                    account.pushProgress(p, progress)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // 回滚只写回编辑时那个空间；界面已切走则不动新空间镜像
                    saveShelf("marked", prevMarked, shelfSiteKey(scopeAtEdit))
                    if (shelfScope == scopeAtEdit) {
                        marked.clear(); marked.addAll(prevMarked)
                        if (shelf == "marked") rootList.updateLocal(markedShown())
                        syncError = context.getString(R.string.site_browse_user_at_edit_2, e.message ?: context.getString(R.string.site_browse_user_at_edit_1))
                    }
                }
            }
        }
        if (shelf == "marked") rootList.updateLocal(markedShown())
    }

    /** EMOE 登录后播放上报云端历史（失败静默，不打扰播放）；本地历史在 open 时已记。 */
    fun reportPlayed(p: SitePost, titles: List<String>, index: Int, seconds: Int) {
        val account = cloud ?: return
        if (!account.loggedIn) return
        val user = account.current
        scope.launch {
            runCatching {
                if (account.current == user) account.pushHistory(p, titles, index, seconds)
            }
        }
    }

    fun clearHistory() {
        // 云端历史无删除接口：清掉的记进隐藏集，合并时不再灌回来（云端本身不动）
        if (cloud != null && history.isNotEmpty()) {
            val hidden = historyHidden().toMutableSet()
            hidden += history.map { it.key }
            store.setEmoeHistoryHidden(shelfScope, hidden.joinToString(","))
        }
        history.clear()
        saveShelf("history", history)
        if (shelf == "history") rootList.updateLocal(emptyList())
    }

    private fun historyHidden(): Set<String> =
        store.emoeHistoryHidden(shelfScope).split(',').filter { it.isNotBlank() }.toSet()

    /**
     * 与云端合并（登录后、启动已登录、进收藏/进度/历史架时，60 秒内不重复）。
     * 策略：云端为准；本地独有的标记/收藏推上云端（收藏按 marked），
     * 同一部档位冲突时云端胜出；历史云端在前、本地独有接在后面，
     * 被用户清掉的云端历史不回来。合并结果落当前账号空间的 Room，
     * 退出/换账号只切空间不删数据；未登录空间的标记登录后不串入账号空间，
     * 账号空间里删掉的标记下次同步会被云端带回来（无墓碑，云端为准）。
     */
    suspend fun syncCloud(force: Boolean = false) {
        val account = cloud ?: return
        if (!account.loggedIn) return
        if (syncing) {
            // 同步途中切账号/重新登录：记下待同步，当前这轮结束立刻补一轮新空间的
            if (force) pendingSync = true
            return
        }
        val now = System.currentTimeMillis()
        if (!force && now - lastSyncAt < 60_000) return
        syncing = true
        // 本轮同步绑定的账号空间：途中切换就中止，旧结果不写进新空间
        val scopeAtSync = shelfScope
        val userAtSync = account.current
        fun stillSameSpace() = shelfScope == scopeAtSync && account.current == userAtSync
        try {
            // 等当前空间本地架先从 Room 载入，免得把本地独有条目当不存在覆盖掉
            var waited = 0
            while (shelvesReadyScope != scopeAtSync && waited < 5_000) {
                kotlinx.coroutines.delay(50)
                waited += 50
            }
            if (!stillSameSpace()) return
            if (!account.verify()) return
            if (!stillSameSpace()) return
            val cloudMarked = account.fetchMarked()
            if (!stillSameSpace()) return
            val cloudKeys = cloudMarked.map { it.key }.toSet()
            val localMarked = marked.toList()
            val pushed = mutableListOf<SitePost>()
            for (post in localMarked) {
                if (post.key in cloudKeys) continue
                if (!stillSameSpace()) return
                val progress = post.progress ?: "marked"
                account.pushProgress(post, progress)
                pushed += post.copy(progress = progress)
            }
            val mergedMarked = (cloudMarked + pushed).distinctBy { it.key }
            val hidden = historyHidden()
            val cloudHistory = account.fetchHistory().filter { it.key !in hidden }
            if (!stillSameSpace()) return
            val cloudHistoryKeys = cloudHistory.map { it.key }.toSet()
            val mergedHistory = (cloudHistory + history.filter { it.key !in cloudHistoryKeys })
                .distinctBy { it.key }.take(100)
            marked.clear(); marked.addAll(mergedMarked)
            history.clear(); history.addAll(mergedHistory)
            saveShelf("marked", marked, shelfSiteKey(scopeAtSync))
            // EMOE 无收藏架（审计 36）：同步不再清/写 favorites 残留行
            saveShelf("history", history, shelfSiteKey(scopeAtSync))
            when (shelf) {
                "marked" -> rootList.updateLocal(markedShown())
                "history" -> rootList.updateLocal(history)
            }
            lastSyncAt = System.currentTimeMillis()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 切账号中止的同步不报错给新空间
            if (stillSameSpace()) {
                syncError = context.getString(R.string.site_browse_user_at_edit_2, e.message ?: context.getString(R.string.site_browse_user_at_edit_1))
            }
        } finally {
            syncing = false
            if (pendingSync) {
                pendingSync = false
                if (account.loggedIn) scope.launch { syncCloud(force = true) }
            }
        }
    }

    /** 看收藏或历史小分区：页内切换，列表来自本地，不请求网站、不产生导航历史。 */
    fun showShelf(name: String) {
        if (name == "marked" && site.key != "emoe") return
        post = null
        shelf = name
        rootList.showLocal(when (name) { "favorites" -> favorites; "marked" -> markedShown(); else -> history })
        if (cloud?.loggedIn == true) scope.launch { syncCloud() }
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

    /** 系列预查暖详情的任务，与列表预取分开记，互不取消。 */
    private val warmJobs = HashMap<String, Job>()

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

    /**
     * 暖一部作品的详情缓存（系列预查命中时）：与列表预取共用并发名额（2）与在途去重，
     * 已缓存/在途跳过，失败静默、点开时正常加载。不取消列表预取的任务。
     */
    fun warmDetail(post: SitePost) {
        if (post.key in detailCache || post.key in detailInFlight ||
            warmJobs[post.key]?.isActive == true || prefetchJobs[post.key]?.isActive == true
        ) return
        warmJobs[post.key] = scope.launch {
            runCatching { prefetchGate.withPermit { fetchDetail(post) } }
        }
    }

    /** 分区根换查询或页签（发现小分区内），从第一页重新开始。 */
    fun show(query: SiteQuery = this.query, tab: SiteTab = this.tab) {
        shelf = "home"
        post = null
        rootList.show(query, tab)
    }

    fun more() = rootList.more()

    /** 登录成功后重取当前列表（未登录时那次 401 的错误态不留着）。 */
    fun refreshCurrent() {
        if (shelf == "home") rootList.refresh(tab)
    }

    fun open(p: SitePost) {
        if (cloud != null && p.key in historyHidden()) {
            store.setEmoeHistoryHidden(shelfScope, (historyHidden() - p.key).joinToString(","))
        }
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
                    details[p.key] = if (d == null) it.copy(error = context.getString(R.string.site_browse_d_1)) else it.copy(detail = d, error = null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: JapaneseChallenge) {
                challenge = e.url
            } catch (e: Exception) {
                details[p.key]?.let { details[p.key] = it.copy(error = e.message ?: context.getString(R.string.online_view_model_merged_1)) }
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
        post?.let { reloadDetail(it.key) } ?: rootList.retryChallenge()
    }
}

/**
 * 一个页签页的列表状态：条目、滚动、分页进度、加载/错误各自独立。
 * HorizontalPager 真分页时每页一份，相邻页预组合就有自己的内容，
 * 滑动中能看到相邻页，不再是单数据集停稳后才加载的假分页。
 */
class SiteTabPage(val tab: SiteTab) {
    val items = mutableStateListOf<SitePost>()
    val grid = LazyGridState()
    var loading by mutableStateOf(false)
        internal set
    /** 本次加载是从头刷新（手动下拉，或缓存过期后的后台刷新），不是加载下一页；[loading] 为真时才有意义。 */
    var refreshing by mutableStateOf(false)
        internal set
    var error by mutableStateOf<String?>(null)
        internal set
    var hasNext by mutableStateOf(true)
        internal set

    internal var page = 0
    internal var job: Job? = null
    /** 是否已为当前查询启动过首屏加载（去重：预组合与停稳回调不重复请求）。 */
    internal var started = false
    /** 查询切换时递增：旧请求回来发现代次变了就丢弃，不覆盖新查询的列表。 */
    internal var generation = 0
}

/**
 * 一份站点列表状态（分区根或一个搜索下钻目的地）：查询一份，
 * 页签每页一份 [SiteTabPage]；收藏/历史小分区是本地列表，单独一份，
 * 切回发现时各页签数据与滚动位置都还在。
 */
class SiteListState(
    private val loadFailed: () -> String,
    private val site: Site,
    private val scope: CoroutineScope,
    private val cache: SiteListCache? = null,
    private val hide: (SitePost) -> Boolean,
) {
    var query by mutableStateOf<SiteQuery>(SiteQuery.Home)
        private set
    /** 当前选中的页签（Pager 当前页同步过来）；各页数据不依赖它。 */
    var tab by mutableStateOf(site.tabs.first())
        private set
    /** 筛选行选中项（EMOE 来源筛选）；没有筛选行的站点为 null。 */
    var filter by mutableStateOf(site.filters.firstOrNull())
        private set
    /** 年龄分级筛选选中项（EMOE）；没有分级筛选的站点为 null。 */
    var ageFilter by mutableStateOf(site.ageFilters.firstOrNull())
        private set
    /** 只看有字幕（EMOE 页签行开关，不区分 AI/本地）。 */
    var subtitleOnly by mutableStateOf(false)
        private set

    /** 搜索目的地创建时快照根部开关（不触发加载，show 时按此取数）。 */
    internal fun initSubtitleOnly(on: Boolean) { subtitleOnly = on }

    /** 非空表示被 Cloudflare 拦住，需要在可见的浏览器里通过验证；值是要打开的地址。验证是站点级的，不按页分。 */
    var challenge by mutableStateOf<String?>(null)
    private var challengeTab: SiteTab? = null

    private val pages = mutableMapOf<String, SiteTabPage>()
    /** 收藏/历史本地列表页（不请求网站）。 */
    private val localPage = SiteTabPage(site.tabs.first())
    var localMode by mutableStateOf(false)
        private set

    fun pageFor(tab: SiteTab): SiteTabPage = pages.getOrPut(tab.key) { SiteTabPage(tab) }

    /** 当前页（本地小分区或选中页签页）：界面与 ViewModel 的便捷读法。 */
    val currentPage: SiteTabPage get() = if (localMode) localPage else pageFor(tab)
    val items get() = currentPage.items
    val grid get() = currentPage.grid
    val loading get() = currentPage.loading
    val error get() = currentPage.error
    val hasNext get() = currentPage.hasNext

    /** 各页签页条目合集：详情目的地按 postKey 找回列表数据用。 */
    fun allItems(): List<SitePost> = pages.values.flatMap { it.items }

    fun cancel() {
        pages.values.forEach { it.job?.cancel() }
        localPage.job?.cancel()
    }

    /** 本地列表（收藏/历史小分区）：不请求网站，不动各页签页。 */
    fun showLocal(list: List<SitePost>) {
        localMode = true
        updateLocal(list)
        scope.launch { localPage.grid.scrollToItem(0) }
    }

    /** 本地列表内容更新（收藏/历史 Flow 镜像变化时）。 */
    fun updateLocal(list: List<SitePost>) {
        if (!localMode) return
        // 原子替换：不先清空再填充，避免中间帧整表空白/位置跳
        Snapshot.withMutableSnapshot {
            localPage.items.clear()
            localPage.items += list
        }
        localPage.hasNext = false
        localPage.loading = false
        localPage.error = null
    }

    /**
     * 换查询或页签。查询变了才重置各页（旧请求作废）；查询没变
     * （切回发现、重复点发现）保留各页数据与滚动，只确保当前页已加载。
     */
    fun show(query: SiteQuery = this.query, tab: SiteTab = this.tab) {
        if (query != this.query) {
            pages.values.forEach { it.job?.cancel(); it.generation++ }
            pages.clear()
            challenge = null
            challengeTab = null
        }
        this.query = query
        this.tab = tab
        localMode = false
        ensure(tab)
    }

    /** 换筛选：各页作废重取（与换查询同理）。 */
    fun selectFilter(target: SiteTab) {
        if (target == filter) return
        filter = target
        pages.values.forEach { it.job?.cancel(); it.generation++ }
        pages.clear()
        if (!localMode) ensure(tab)
    }

    /** 换年龄分级筛选：同换筛选，各页作废重取。 */
    fun selectAgeFilter(target: SiteTab) {
        if (target == ageFilter) return
        ageFilter = target
        pages.values.forEach { it.job?.cancel(); it.generation++ }
        pages.clear()
        if (!localMode) ensure(tab)
    }

    /** 换字幕开关：同换筛选，各页作废重取；[ensureNow] 为假时等回到该列表 show 时再取。 */
    fun setSubtitleOnly(on: Boolean, ensureNow: Boolean = true) {
        if (on == subtitleOnly) return
        subtitleOnly = on
        pages.values.forEach { it.job?.cancel(); it.generation++ }
        pages.clear()
        if (ensureNow && !localMode) ensure(tab)
    }

    /** Pager 滑到/点到某页：记下选中页签并按需加载该页（已加载的不重发）。 */
    fun selectTab(tab: SiteTab) {
        this.tab = tab
        if (!localMode) ensure(tab)
    }

    /** 确保某页已启动首屏加载：预组合相邻页时调用，重复调用不重复请求。 */
    fun ensure(tab: SiteTab) {
        val page = pageFor(tab)
        if (!page.started) loadMore(page)
    }

    /** 当前页加载下一页（滚到底、重试、验证后重试）。 */
    fun more() {
        if (!localMode) loadMore(pageFor(tab))
    }

    /** 指定页加载下一页（该页滚到底或该页重试）。 */
    fun more(tab: SiteTab) = loadMore(pageFor(tab))

    /** 手动刷新指定页：绕过缓存新鲜期强制取第一页，成功才替换，失败保留现有列表。 */
    fun refresh(tab: SiteTab) {
        if (!localMode) loadMore(pageFor(tab), force = true)
    }

    /** 验证通过后重试被拦住的那一页（不一定是当前页）。 */
    fun retryChallenge() {
        challenge = null
        val target = challengeTab
        challengeTab = null
        if (!localMode) loadMore(pageFor(target ?: tab))
    }

    private fun loadMore(pageState: SiteTabPage, force: Boolean = false) {
        if (pageState.job?.isActive == true || (!force && !pageState.hasNext)) return
        pageState.started = true
        val generation = pageState.generation
        val query = this.query
        pageState.job = scope.launch {
            pageState.loading = true
            pageState.refreshing = force
            pageState.error = null
            try {
                var replace = force
                // 首屏先显示 Room 缓存：新鲜期内不再请求；过期则显示缓存同时后台刷新，
                // 刷新成功才替换，失败保留缓存列表并给出错误/重试。
                if (!force && pageState.page == 0 && pageState.items.isEmpty() && cache != null) {
                    val cached = runCatching {
                        cache.load(SiteCachePolicy.cacheKey(site.key, query, pageState.tab.key + (filter?.let { "|" + it.key } ?: "") + (ageFilter?.let { "|age" + it.key } ?: "") + (if (subtitleOnly) "|sub" else "")))
                    }.getOrNull()
                    if (generation != pageState.generation || query != this@SiteListState.query) return@launch
                    if (cached != null) {
                        pageState.items += cached.items.filter { !hide(it) }.distinctBy { it.key }
                        pageState.page = cached.page
                        pageState.hasNext = cached.hasNext
                        if (SiteCachePolicy.isFresh(cached.updatedAt, System.currentTimeMillis())) return@launch
                        replace = true
                        pageState.refreshing = true
                    }
                }
                // 抓回来的网页解析放到后台线程：在主线程上解析一整页 HTML 会让界面顿一下
                var number = if (replace) 1 else pageState.page + 1
                var result = withContext(Dispatchers.Default) { site.list(query, pageState.tab, number, filter, ageFilter, subtitleOnly) }
                var fresh = emptyList<SitePost>()
                var skipped = 0
                while (true) {
                    // 查询已切换：旧结果丢弃，不覆盖新查询的列表
                    if (generation != pageState.generation || query != this@SiteListState.query) return@launch
                    val known = if (replace) emptySet() else pageState.items.map { it.key }.toSet()
                    // 同一页里也可能有重复条目：列表用 key 作网格键，重复会直接闪退
                    fresh = result.items.filter { it.key !in known && !hide(it) }.distinctBy { it.key }
                    // 一页全被屏蔽时接着取下一页，免得列表看起来到头了；最多往后看几页
                    if (fresh.isNotEmpty() || !result.hasNext || skipped >= 5) break
                    skipped++
                    number++
                    result = withContext(Dispatchers.Default) { site.list(query, pageState.tab, number, filter, ageFilter, subtitleOnly) }
                }
                if (generation != pageState.generation || query != this@SiteListState.query) return@launch
                // 刷新语义对齐官方 PullToRefresh：旧数据保留到新数据取回，
                // 原子替换（不先清空），失败保留旧列表，滚动位置不跳
                Snapshot.withMutableSnapshot {
                    if (replace) pageState.items.clear()
                    pageState.items += fresh
                }
                pageState.page = number
                pageState.hasNext = result.hasNext
                // 落 Room：杀进程重开/切分区先显示这份缓存
                if (cache != null) {
                    runCatching {
                        cache.save(
                            SiteCachePolicy.cacheKey(site.key, query, pageState.tab.key + (filter?.let { "|" + it.key } ?: "") + (ageFilter?.let { "|age" + it.key } ?: "") + (if (subtitleOnly) "|sub" else "")),
                            site.key, query, pageState.tab.key,
                            pageState.items.toList(), pageState.page, pageState.hasNext,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: JapaneseChallenge) {
                if (generation == pageState.generation) {
                    challenge = e.url
                    challengeTab = pageState.tab
                }
            } catch (e: Exception) {
                // 失败保留已有/缓存列表，只在页脚显示错误与重试
                if (generation == pageState.generation) pageState.error = e.message ?: loadFailed()
            } finally {
                pageState.loading = false
                pageState.refreshing = false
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

/** 根部原地搜索列表的 id（与 SiteScreen 的 LOCAL_SEARCH_ID 同值）。 */
internal const val LOCAL_SEARCH_LIST_ID = -1L
