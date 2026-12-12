package com.nlhaiuy.asplayer.data

import android.content.Context
import androidx.paging.ExperimentalPagingApi
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.filter
import androidx.paging.map
import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.Fields
import com.nlhaiuy.asplayer.core.OnlinePage
import com.nlhaiuy.asplayer.core.OnlineWork
import com.nlhaiuy.asplayer.core.OnlineWorkDto
import com.nlhaiuy.asplayer.core.SearchSyntax
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.core.SiteQuery
import com.nlhaiuy.asplayer.core.WorkInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/** 系列里的一部在某个站点找到了：asmr.one 的是 [work]，网页站点的是 [post]。 */
class SeriesHit(
    val code: String,
    val siteKey: String,
    val siteName: String,
    val work: OnlineWork? = null,
    val post: SitePost? = null,
)

/** 上次在线播放的存档：作品与所在目录。 */
@Serializable
private data class OnlineResumeDto(val work: OnlineWorkDto, val group: String = "")

/**
 * 在线浏览的单一数据源：asmr.one 客户端、Room 列表缓存、网页站点浏览状态、
 * 历史、快捷卡片封面、系列跨站查找。ViewModel 只持有界面状态并转发事件。
 */
class OnlineRepository(
    private val context: Context,
    private val store: Store,
    val client: OnlineClient,
    private val japaneseClient: JapaneseClient,
    private val sites: Sites,
    private val db: OnlineDb,
    private val settings: SettingsRepository,
    private val workInfo: WorkInfoRepository,
    private val scope: CoroutineScope,
) {
    /** 网页站点的浏览状态（jp、a18）；asmr.one 没有。黑白名单从设置实时读。 */
    private val browses: Map<String, SiteBrowse> =
        sites.all.associate { it.key to SiteBrowse(it, scope, store, db, hide = ::isHidden) }

    init {
        // 旧版 DLsite 资料文件已迁 Room：后台导入并删除旧文件，只保留一套数据源
        scope.launch(Dispatchers.IO) { runCatching { workInfo.cleanupLegacyFiles(context) } }
    }

    fun browse(key: String): SiteBrowse? = browses[key]

    fun refilterBrowses() = browses.values.forEach { it.refilter() }

    /** 站点列表里的作品是否被全局黑白名单挡掉：列表里只有标题、编号、社团、声优，没有标签。 */
    private fun isHidden(post: SitePost): Boolean {
        val block = SearchSyntax.parse(settings.current.blockWords)
        if (block.isEmpty()) return false
        val fields = Fields(post.title, post.code, post.circle, listOfNotNull(post.cv), emptyList())
        return SearchSyntax.blocked(block, SearchSyntax.parse(settings.current.allowWords), fields)
    }

    /** 是否停留在在线模式、上次用的站点（存盘，启动时恢复）。 */
    var onlineMode: Boolean
        get() = store.onlineMode
        set(value) { store.onlineMode = value }

    var onlineSite: String
        // 旧存档站点值异常时回退 asmr.one，避免启动恢复到不存在的站点
        get() = store.onlineSite.takeIf { it == "asmr" || browses.containsKey(it) } ?: "asmr"
        set(value) { store.onlineSite = value }

    fun cover(id: Long): String = client.cover(id)

    fun toast(text: String) {
        android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show()
    }

    fun japaneseUserAgent(): String = japaneseClient.userAgent()

    // ---- 快捷卡片封面 ----

    /**
     * 在线页快捷卡片的封面：来源 → 作品编号。各来源加载数据时更新并存盘，
     * 界面只读；下次启动直接用存下来的，不用先进一遍对应页面。
     */
    private val _tileCovers = MutableStateFlow(store.tileCovers())
    val tileCovers: StateFlow<Map<String, Long>> = _tileCovers.asStateFlow()

    fun noteTileCover(source: String, id: Long?) {
        if (_tileCovers.value[source] == id) return
        _tileCovers.update { if (id == null) it - source else it + (source to id) }
        store.saveTileCover(source, id)
    }

    // ---- 历史与在线恢复存档 ----

    fun historyWorks(): List<OnlineWork> =
        runCatching { AppJson.decodeFromString<List<OnlineWorkDto>>(store.onlineHistory) }
            .getOrDefault(emptyList()).mapNotNull { it.toWork() }.distinctBy { it.id }

    fun recordHistory(work: OnlineWork): List<OnlineWork> {
        val list = (listOf(work) + historyWorks().filter { it.id != work.id }).take(100)
        store.onlineHistory = AppJson.encodeToString(list.map { OnlineWorkDto.fromWork(it) })
        noteTileCover("history", list.firstOrNull()?.id)
        return list
    }

    fun clearHistory() {
        store.onlineHistory = "[]"
    }

    fun saveResume(work: OnlineWork, group: String) {
        store.onlineResume = AppJson.encodeToString(OnlineResumeDto(OnlineWorkDto.fromWork(work), group))
    }

    /** 上次在线播放的作品与所在目录；没有存档返回 null。 */
    fun resume(): Pair<OnlineWork, String>? {
        val saved = store.onlineResume?.let {
            runCatching { AppJson.decodeFromString<OnlineResumeDto>(it) }.getOrNull()
        } ?: return null
        val work = saved.work.toWork() ?: return null
        return work to saved.group
    }

    fun hasOnlineQueue(): Boolean = store.queue.any { it.startsWith("http") }

    // ---- 列表缓存（Room + Paging） ----

    fun totalFlow(key: String): Flow<Int?> = db.dao().total(key)

    /** 让某类缓存过期（[prefix] 为空是全部）：下次显示时重新取第一页，内容在新数据回来之前继续显示。 */
    suspend fun expire(prefix: String? = null) {
        withContext(Dispatchers.IO) {
            if (prefix == null) db.dao().expireAll() else db.dao().expire(prefix)
        }
    }

    /** 账号相关的列表（标记、进度、目录）连内容一起清掉：换账号或退出登录时不能留给下一个人看。 */
    suspend fun clearAccountLists() {
        withContext(Dispatchers.IO) {
            listOf("fav", "marks|", "pl|").forEach { db.dao().expire(it); db.dao().clearPrefix(it) }
        }
    }

    /**
     * 某个缓存键对应的分页数据：Paging 从 Room 读，缓存过期时由 [OnlineMediator] 向站内取。
     * [keep] 决定哪些作品进缓存（屏蔽规则），[fetch] 按页取数据，[onFirstPage] 收到第一页保留下来的作品。
     */
    @OptIn(ExperimentalPagingApi::class)
    fun pager(
        key: String,
        keep: (OnlineWork) -> Boolean,
        onFirstPage: (List<OnlineWork>) -> Unit,
        fetch: suspend (page: Int) -> OnlinePage,
    ): Flow<PagingData<OnlineWork>> {
        val mediator = OnlineMediator(db = db, key = key, keep = keep, onFirstPage = onFirstPage, fetch = fetch)
        return Pager(
            // 必须开 placeholders：Room 分页源在追加插入后会失效重载，关掉时 itemCount
            // 只剩当前加载窗口（initialLoadSize 条），索引整体错位，滑着滑着作品就消失/跳位。
            // 开启后 itemCount 恒为缓存总行数、索引与 pos 对齐，未加载处先占位。
            PagingConfig(pageSize = 20, prefetchDistance = 6, enablePlaceholders = true, initialLoadSize = 40),
            remoteMediator = mediator,
            pagingSourceFactory = { db.dao().pagingSource(key) },
        ).flow.map { data -> data.filter { row -> row.decode() != null }.map { row -> row.decode()!! } }
    }

    // ---- DLsite 资料（系列、剧本、插画等站内没有的信息） ----

    /** 系列里的全部作品；须在后台线程调用。 */
    fun seriesWorks(titleId: String, locale: String): List<WorkInfo> =
        workInfo.series(context, titleId, locale)

    /** 一部作品的 DLsite 资料；须在后台线程调用。 */
    fun workInfo(code: String, locale: String): WorkInfo? =
        workInfo.info(context, code, locale)

    // ---- 系列跨站查找 ----

    /** 系列里每一部的“哪里能看”：RJ 号 → 收录它的站点（asmr.one 有就只记它；都没有是空列表）。封面上的标记读这个。 */
    private val _seriesLookup = MutableStateFlow<Map<String, List<SeriesHit>>>(emptyMap())
    val seriesLookup: StateFlow<Map<String, List<SeriesHit>>> = _seriesLookup.asStateFlow()

    private val lookupAt = mutableMapOf<String, Long>()
    /** 结果为 null 表示这次没查准（站点出错或超时），不缓存。 */
    private val lookupJobs = mutableMapOf<String, Deferred<List<SeriesHit>?>>()


    /** 提前查的并发上限：系列一栏只在后台查看得到的几部，不一口气全发出去。 */
    private val lookupGate = Semaphore(3)

    private companion object {
        const val FOUND_TTL_MS = 24 * 60 * 60 * 1000L
        const val MISSING_TTL_MS = 60 * 60 * 1000L
        const val SITE_TIMEOUT_MS = 4_000L
        const val ASMR_TIMEOUT_MS = 6_000L
    }

    /** 查一部作品在哪些站点有：先 asmr.one，有就不再往下；没有才并发查各网页站点，每个站点有超时。结果缓存。 */
    suspend fun lookupSeries(code: String): List<SeriesHit> {
        val id = code.filter { it.isDigit() }.toLongOrNull() ?: return emptyList()
        val now = System.currentTimeMillis()
        _seriesLookup.value[code]?.let { cached ->
            val ttl = if (cached.isEmpty()) MISSING_TTL_MS else FOUND_TTL_MS
            if (now - (lookupAt[code] ?: 0L) < ttl) return cached
        }
        val job = lookupJobs.getOrPut(code) {
            scope.async {
                val asmr = withContext(Dispatchers.IO) {
                    withTimeoutOrNull(ASMR_TIMEOUT_MS) { runCatching { client.work(id) }.getOrNull() }
                }
                if (asmr != null) return@async listOf(SeriesHit(code, "asmr", "asmr.one", work = asmr))
                // 各站点的错误和超时只当作“这次没查到”，不缓存成“没有”，下次还会再查
                var unsure = false
                val found = coroutineScope {
                    sites.all.map { site ->
                        async {
                            val result = withTimeoutOrNull(SITE_TIMEOUT_MS) {
                                runCatching { site.list(SiteQuery.Search(code), site.tabs.first(), 1).items }
                            }
                            if (result == null || result.isFailure) unsure = true
                            result?.getOrNull()?.firstOrNull { it.code.equals(code, true) }
                                ?.let { SeriesHit(code, site.key, site.name, post = it) }
                        }
                    }.awaitAll().filterNotNull()
                }
                if (found.isEmpty() && unsure) null else found
            }
        }
        return try {
            val result = job.await()
            if (result != null) {
                _seriesLookup.update { it + (code to result) }
                lookupAt[code] = System.currentTimeMillis()
            }
            result.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        } finally {
            if (job.isCompleted) lookupJobs.remove(code)
        }
    }


    /** 系列一栏里看得到的几部，后台提前查好并缓存，点的时候就是现成的（封面不显示查询标记）。 */
    fun prefetchSeries(codes: List<String>) {
        codes.forEach { code ->
            if (code in _seriesLookup.value || code in lookupJobs) return@forEach
            scope.launch { lookupGate.withPermit { runCatching { lookupSeries(code) } } }
        }
    }
}
