package com.nlhaiuy.asplayer.data

import android.content.Context
import androidx.paging.ExperimentalPagingApi
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.filter
import androidx.paging.map
import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.PartitionNames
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
import kotlinx.coroutines.channels.Channel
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

/** 系列里的一部在某个站点找到了：ASMRONE 的是 [work]，网页站点的是 [post]。 */
class SeriesHit(
    val code: String,
    val siteKey: String,
    val siteName: String,
    val work: OnlineWork? = null,
    val post: SitePost? = null,
)

/** 全站搜索里一站的结果：[hit] 非空是收录；[unsure] 是超时/失败没查准；两者皆空是确定无结果。 */
class AllSiteResult(
    val siteKey: String,
    val siteName: String,
    val hit: SeriesHit? = null,
    val unsure: Boolean = false,
)

/** 三站统一的系列查找超时，不各站不同。 */
internal const val SERIES_LOOKUP_TIMEOUT_MS = 5_000L

/**
 * 系列查找结果三分类：找到（直接跳）、三站都确定没有、没查准（超时/网络错误/解析失败）。
 * ASMRONE 优先：查到直接跳；没有或没查准时 JPASMR 与 ASMR18 竞速，先查找到的直接跳，不弹选站框。
 * 没查准不能当作没有：全部没找到且任一站没查准时提示查询未完成可重试，不缓存。
 */
sealed interface SeriesLookupResult {
    /** 找到一部，直接跳。[cacheable] 为 false 表示 ASMRONE 没查准时网页站先找到：跳可以跳，
     *  但不缓存这个结果，下次仍先查 ASMRONE，不把没查准锁成“ASMRONE 没有”。 */
    data class Found(val hit: SeriesHit, val cacheable: Boolean = true) : SeriesLookupResult
    /** 三站都确定没有。 */
    data object NotFound : SeriesLookupResult
    /** 全部没找到且任一站没查准；[unsureSites] 是没查准的分区名。 */
    data class Unsure(val code: String, val unsureSites: List<String>) : SeriesLookupResult
}

/** 纯分类：竞速先找到的直接跳；都没找到时有没查准的站就是查询未完成，否则确定没有。 */
internal fun classifySeriesRace(
    code: String,
    firstFound: SeriesHit?,
    unsureSites: List<String>,
    priorityUnsure: Boolean = false,
): SeriesLookupResult = when {
    firstFound != null -> SeriesLookupResult.Found(firstFound, cacheable = !priorityUnsure)
    unsureSites.isNotEmpty() -> SeriesLookupResult.Unsure(code, unsureSites)
    else -> SeriesLookupResult.NotFound
}

/** 只有查准的结果（找到且 ASMRONE 已查准、或确定没有）才缓存；没查准不缓存，下次重查。 */
internal fun seriesLookupCacheable(result: SeriesLookupResult): Boolean = when (result) {
    is SeriesLookupResult.Found -> result.cacheable
    SeriesLookupResult.NotFound -> true
    is SeriesLookupResult.Unsure -> false
}

/** 上次在线播放的存档：作品与所在目录。 */
@Serializable
private data class OnlineResumeDto(val work: OnlineWorkDto, val group: String = "")

/**
 * 在线浏览的单一数据源：ASMRONE 客户端、Room 列表缓存、网页站点浏览状态、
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
    private val emoeAccount: EmoeAccountRepository? = null,
) {
    /** 网页站点的浏览状态；ASMRONE 没有。黑白名单从设置实时读。云端账号同步只 EMOE 有。 */
    private val browses: Map<String, SiteBrowse> =
        sites.all.associate {
            it.key to SiteBrowse(it, scope, store, db, hide = ::isHidden,
                cloud = emoeAccount.takeIf { _ -> it.key == "emoe" })
        }

    init {
        // 旧版 DLsite 资料文件已迁 Room：后台导入并删除旧文件，只保留一套数据源
        scope.launch(Dispatchers.IO) { runCatching { workInfo.cleanupLegacyFiles(context) } }
    }

    fun browse(key: String): SiteBrowse? = browses[key]

    fun refilterBrowses() = browses.values.forEach { it.refilter() }

    /** 站点列表里的作品是否被全局黑白名单挡掉：按标题、编号、社团、声优、标签（列表带标签的站）判。 */
    private fun isHidden(post: SitePost): Boolean {
        val block = SearchSyntax.parse(settings.current.blockWords)
        if (block.isEmpty()) return false
        val fields = Fields(post.title, post.code, post.circle, listOfNotNull(post.cv), post.tags)
        return SearchSyntax.blocked(block, SearchSyntax.parse(settings.current.allowWords), fields)
    }

    /** 是否停留在在线模式、上次用的站点（存盘，启动时恢复）。 */
    var onlineMode: Boolean
        get() = store.onlineMode
        set(value) { store.onlineMode = value }

    var onlineSite: String
        // 旧存档站点值异常时回退 ASMRONE，避免启动恢复到不存在的站点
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

    /** 系列里每一部的“哪里能看”：RJ 号 → 收录它的站点（ASMRONE 有就只记它；都没有是空列表）。封面上的标记读这个。 */
    private val _seriesLookup = MutableStateFlow<Map<String, List<SeriesHit>>>(emptyMap())
    val seriesLookup: StateFlow<Map<String, List<SeriesHit>>> = _seriesLookup.asStateFlow()

    private val lookupAt = mutableMapOf<String, Long>()
    private val lookupJobs = mutableMapOf<String, Deferred<SeriesLookupResult>>()


    /** 提前查的并发上限：系列一栏只在后台查看得到的几部，不一口气全发出去。 */
    private val lookupGate = Semaphore(3)

    private companion object {
        const val FOUND_TTL_MS = 24 * 60 * 60 * 1000L
        const val MISSING_TTL_MS = 60 * 60 * 1000L
    }

    private sealed interface SiteOutcome {
        val siteName: String
        data class Found(val hit: SeriesHit) : SiteOutcome { override val siteName = hit.siteName }
        data class Missing(override val siteName: String) : SiteOutcome
        data class Unsure(override val siteName: String) : SiteOutcome
    }

    /**
     * 查一部作品先在哪个站点找到：ASMRONE 查到直接跳；确定没有或没查准时 JPASMR 与 ASMR18
     * 并发竞速，先查找到的直接跳，不等另一站、不弹选站框，迟到结果忽略、不覆盖已缓存状态。
     * 三站统一超时 [SERIES_LOOKUP_TIMEOUT_MS]。只有 404 算 ASMRONE 确定没有，超时/其他错误/
     * 解析失败算没查准。缓存：找到 24 小时、确定没有 1 小时；没查准不缓存，预查同样。
     */
    suspend fun lookupSeries(code: String): SeriesLookupResult {
        val id = code.filter { it.isDigit() }.toLongOrNull() ?: return SeriesLookupResult.NotFound
        val now = System.currentTimeMillis()
        _seriesLookup.value[code]?.let { cached ->
            val ttl = if (cached.isEmpty()) MISSING_TTL_MS else FOUND_TTL_MS
            if (now - (lookupAt[code] ?: 0L) < ttl) {
                return cached.firstOrNull()?.let { SeriesLookupResult.Found(it) }
                    ?: SeriesLookupResult.NotFound
            }
        }
        val job = lookupJobs.getOrPut(code) {
            scope.async {
                // ASMRONE 优先。阻塞式 HTTP 取消不掉：查询放独立协程，超时只放弃等待、忽略迟到结果。
                val asmrDeferred = scope.async(Dispatchers.IO) { runCatching { client.work(id) } }
                val asmrOutcome = withTimeoutOrNull(SERIES_LOOKUP_TIMEOUT_MS) { asmrDeferred.await() }
                val asmr = asmrOutcome?.getOrNull()
                if (asmr != null) {
                    return@async SeriesLookupResult.Found(SeriesHit(code, "asmr", PartitionNames.ASMR, work = asmr))
                }
                val priorityUnsure = when {
                    asmrOutcome == null -> true // 超时
                    asmrOutcome.isFailure ->
                        (asmrOutcome.exceptionOrNull() as? OnlineException)?.httpCode != 404
                    else -> true // 成功返回 null：解析失败
                }
                val unsureSites = mutableListOf<String>()
                if (priorityUnsure) unsureSites += PartitionNames.ASMR
                // 网页站竞速：查询放独立协程往 channel 汇结果，先找到就返回，另一站迟到结果进
                // 缓冲 channel 后被忽略，不覆盖已跳转/已缓存状态。
                val channel = Channel<SiteOutcome>(sites.all.size)
                sites.all.forEach { site ->
                    scope.launch {
                        val outcome = try {
                            val items = site.list(SiteQuery.Search(code), site.tabs.first(), 1).items
                            items.firstOrNull { it.code.equals(code, true) }
                                ?.let { SiteOutcome.Found(SeriesHit(code, site.key, site.name, post = it)) }
                                ?: SiteOutcome.Missing(site.name)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            SiteOutcome.Unsure(site.name)
                        }
                        channel.trySend(outcome)
                    }
                }
                var firstFound: SeriesHit? = null
                val reported = mutableSetOf<String>()
                withTimeoutOrNull(SERIES_LOOKUP_TIMEOUT_MS) {
                    while (reported.size < sites.all.size && firstFound == null) {
                        when (val outcome = channel.receive()) {
                            is SiteOutcome.Found -> { firstFound = outcome.hit; reported += outcome.siteName }
                            is SiteOutcome.Missing -> reported += outcome.siteName
                            is SiteOutcome.Unsure -> { unsureSites += outcome.siteName; reported += outcome.siteName }
                        }
                    }
                }
                if (firstFound == null) {
                    // 竞速超时还没回报的站按没查准算
                    sites.all.forEach { if (it.name !in reported) unsureSites += it.name }
                }
                classifySeriesRace(code, firstFound, unsureSites.toList(), priorityUnsure)
            }
        }
        return try {
            val result = job.await()
            if (seriesLookupCacheable(result)) {
                val hits = (result as? SeriesLookupResult.Found)?.let { listOf(it.hit) }.orEmpty()
                _seriesLookup.update { it + (code to hits) }
                lookupAt[code] = System.currentTimeMillis()
            }
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SeriesLookupResult.Unsure(code, listOf(PartitionNames.ASMR))
        } finally {
            if (job.isCompleted) lookupJobs.remove(code)
        }
    }


    /**
     * 全站搜索：四在线站并发搜一个 RJ 号，哪站先回先回调哪站，不等全部。
     * 单站超时与系列查找统一 [SERIES_LOOKUP_TIMEOUT_MS]；ASMRONE 只有 404 算确定没有，
     * 其余失败/超时算没查准。回调切回主线程，界面可直接写状态。
     */
    fun searchAllSites(code: String, onResult: (AllSiteResult) -> Unit) {
        listOf("asmr").plus(sites.all.map { it.key }).forEach { key ->
            searchSite(code, key, onResult)
        }
    }

    /** 全站搜索查一站（重试未查准的站也走这里）：结果经 [onResult] 主线程回调。 */
    fun searchSite(code: String, siteKey: String, onResult: (AllSiteResult) -> Unit) {
        scope.launch {
            val result = try {
                withTimeoutOrNull(SERIES_LOOKUP_TIMEOUT_MS) {
                    if (siteKey == "asmr") {
                        val id = code.filter { it.isDigit() }.toLongOrNull()
                        if (id == null) {
                            AllSiteResult(siteKey, PartitionNames.ASMR)
                        } else {
                            val outcome = scope.async(Dispatchers.IO) { runCatching { client.work(id) } }.await()
                            val work = outcome.getOrNull()
                            when {
                                work != null -> AllSiteResult(
                                    siteKey, PartitionNames.ASMR,
                                    hit = SeriesHit(code, "asmr", PartitionNames.ASMR, work = work),
                                )
                                outcome.isFailure &&
                                    (outcome.exceptionOrNull() as? OnlineException)?.httpCode == 404 ->
                                    AllSiteResult(siteKey, PartitionNames.ASMR)
                                else -> AllSiteResult(siteKey, PartitionNames.ASMR, unsure = true)
                            }
                        }
                    } else {
                        val site = sites.find(siteKey)
                        if (site == null) {
                            AllSiteResult(siteKey, PartitionNames.label(siteKey), unsure = true)
                        } else {
                            val items = site.list(SiteQuery.Search(code), site.tabs.first(), 1).items
                            val post = items.firstOrNull { it.code.equals(code, true) }
                            AllSiteResult(
                                siteKey, site.name,
                                hit = post?.let { SeriesHit(code, site.key, site.name, post = it) },
                            )
                        }
                    }
                } ?: AllSiteResult(siteKey, PartitionNames.label(siteKey), unsure = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AllSiteResult(siteKey, PartitionNames.label(siteKey), unsure = true)
            }
            withContext(Dispatchers.Main) { onResult(result) }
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
