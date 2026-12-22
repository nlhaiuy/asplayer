package com.nlhaiuy.asplayer.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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
import com.nlhaiuy.asplayer.core.WorkInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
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
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.serialization.SerializationException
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

/** 五站统一的系列查找超时，不各站不同。 */
internal const val SERIES_LOOKUP_TIMEOUT_MS = 5_000L

/** 找到结果的缓存有效期（内存与 Room 共用）。 */
internal const val SERIES_FOUND_TTL_MS = 24 * 60 * 60 * 1000L

/** 确定没有的缓存有效期（内存与 Room 共用）。 */
internal const val SERIES_MISSING_TTL_MS = 60 * 60 * 1000L

/** 没查准的预查退避：自选数值，5 分钟内同一部不重复后台预查（点击不受限）。 */
internal const val SERIES_UNSURE_BACKOFF_MS = 5 * 60 * 1000L

/** 每站结果保留时长（重试只查没查准站用）：自选数值，超过按全量重查。 */
internal const val SERIES_OUTCOME_RETAIN_MS = 30 * 60 * 1000L

/** 一站没查准的原因分类，弹窗文案分级用。 */
enum class SeriesFailKind { TIMEOUT, NETWORK, HTTP, PARSE }

/** 没查准的一站：标识、显示名与失败种类。 */
data class SeriesUnsureSite(val siteKey: String, val siteName: String, val kind: SeriesFailKind)

/**
 * 系列查找结果分类：找到（直接跳）、五站都确定没有、没查准（超时/网络错误/解析失败）、无网络。
 * 五站并行查，跳转等 ASMRONE 定案：ASMRONE 有货跳 ASMRONE；ASMRONE 没结果（确定没有或
 * 没查准）才放行其他站已找到的结果，不弹选站框。没查准不能当作没有：全部没找到且任一站
 * 没查准时提示查询未完成可重试，不缓存为定案。
 */
sealed interface SeriesLookupResult {
    /** 找到一部，直接跳。[cacheable] 为 false 表示 ASMRONE 没查准时其他站找到：跳可以跳，
     *  但不缓存这个结果，下次仍先查 ASMRONE，不把没查准锁成“ASMRONE 没有”。 */
    data class Found(val hit: SeriesHit, val cacheable: Boolean = true) : SeriesLookupResult
    /** 五站都确定没有。 */
    data object NotFound : SeriesLookupResult
    /** 全部没找到且任一站没查准；[unsure] 是没查准的站与原因，[missingSites] 是已确认没有的站名。 */
    data class Unsure(
        val code: String,
        val unsure: List<SeriesUnsureSite>,
        val missingSites: List<String>,
    ) : SeriesLookupResult
    /** 点击时无活动网络：没发任何查询，直接提示，不缓存。 */
    data object Offline : SeriesLookupResult
}

/** 一站的查找结果：找到 / 确定没有 / 没查准（带原因）。 */
internal sealed interface SeriesSiteOutcome {
    val siteKey: String
    val siteName: String
    data class Found(val hit: SeriesHit) : SeriesSiteOutcome {
        override val siteKey: String get() = hit.siteKey
        override val siteName: String get() = hit.siteName
    }
    data class Missing(override val siteKey: String, override val siteName: String) : SeriesSiteOutcome
    data class Unsure(
        override val siteKey: String,
        override val siteName: String,
        val kind: SeriesFailKind,
    ) : SeriesSiteOutcome
}

/**
 * 纯定案：ASMRONE 绝对优先——ASMRONE 找到跳它；ASMRONE 没结果才看其他站
 * （[others] 按到达顺序，先找到的先跳）；都没找到时有没查准的站就是查询未完成，
 * 否则确定没有。ASMRONE 没查准时其他站找到可跳但不可缓存。
 */
internal fun decideSeriesLookup(
    code: String,
    asmr: SeriesSiteOutcome,
    others: List<SeriesSiteOutcome>,
): SeriesLookupResult {
    if (asmr is SeriesSiteOutcome.Found) return SeriesLookupResult.Found(asmr.hit)
    others.filterIsInstance<SeriesSiteOutcome.Found>().firstOrNull()?.let {
        return SeriesLookupResult.Found(it.hit, cacheable = asmr is SeriesSiteOutcome.Missing)
    }
    val all = listOf(asmr) + others
    val unsure = all.filterIsInstance<SeriesSiteOutcome.Unsure>()
        .map { SeriesUnsureSite(it.siteKey, it.siteName, it.kind) }
    if (unsure.isNotEmpty()) {
        return SeriesLookupResult.Unsure(
            code, unsure,
            all.filterIsInstance<SeriesSiteOutcome.Missing>().map { it.siteName },
        )
    }
    return SeriesLookupResult.NotFound
}

/** 重试只查上次没查准的站；已确认没有的不重查。 */
internal fun seriesRetryKeys(prior: Map<String, SeriesSiteOutcome>): Set<String> =
    prior.values.filterIsInstance<SeriesSiteOutcome.Unsure>().map { it.siteKey }.toSet()

/** 缓存是否还在有效期内：找到 24 小时、确定没有 1 小时。 */
internal fun seriesCacheFresh(found: Boolean, updatedAt: Long, now: Long): Boolean =
    now - updatedAt in 0 until if (found) SERIES_FOUND_TTL_MS else SERIES_MISSING_TTL_MS

/** 异常归类为失败种类，弹窗文案分级用；认不出的按解析失败，不冒充网络问题。 */
internal fun seriesFailKind(e: Throwable?): SeriesFailKind = when {
    e is TimeoutCancellationException || e is SocketTimeoutException -> SeriesFailKind.TIMEOUT
    e is OnlineException && e.httpCode != null -> SeriesFailKind.HTTP
    e is OnlineException && e.message?.contains("无法识别") == true -> SeriesFailKind.PARSE
    e is OnlineException -> SeriesFailKind.NETWORK
    e is JapaneseChallenge || e is JapaneseException -> SeriesFailKind.HTTP
    e is IOException -> SeriesFailKind.NETWORK
    e is SerializationException -> SeriesFailKind.PARSE
    else -> SeriesFailKind.PARSE
}

/** 没查准弹窗正文分级：全站没查准且以网络/超时为主说网络异常，部分没查准点名未查准站。 */
internal fun seriesUnsureMessage(result: SeriesLookupResult.Unsure): String {
    val networkLike = result.unsure.count {
        it.kind == SeriesFailKind.TIMEOUT || it.kind == SeriesFailKind.NETWORK
    }
    return when {
        result.missingSites.isEmpty() && networkLike * 2 > result.unsure.size ->
            "网络异常，${result.code} 还没查准，请检查网络后重试。"
        result.missingSites.isEmpty() ->
            "各站点都未查准，${result.code} 是否收录还没确认。可以重试，或在 DLsite 打开。"
        else ->
            "${result.unsure.joinToString("、") { it.siteName }} 未查准，其余站点未收录，" +
                "${result.code} 是否收录还没确认。可以重试，或在 DLsite 打开。"
    }
}

/** 只有查准的结果（找到且 ASMRONE 已查准、或确定没有）才缓存；没查准/无网络不缓存，下次重查。 */
internal fun seriesLookupCacheable(result: SeriesLookupResult): Boolean = when (result) {
    is SeriesLookupResult.Found -> result.cacheable
    SeriesLookupResult.NotFound -> true
    is SeriesLookupResult.Unsure -> false
    SeriesLookupResult.Offline -> false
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
        // 系列查找结果落 Room 后重启保留：启动先载回内存，系列卡共享元素落点与点击即跳都靠它
        scope.launch { runCatching { loadSeriesLookupCache() } }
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

    /** 没查准的时间戳：预查退避用，点击不受限。 */
    private val unsureAt = mutableMapOf<String, Long>()

    /** 上次每站结果（RJ 号 → 时间戳与各站结果）：重试只查没查准的站。 */
    private val lastOutcomes = mutableMapOf<String, Pair<Long, Map<String, SeriesSiteOutcome>>>()

    /** 已排队等预查并发名额的 RJ 号，避免可见集反复发射时重复排队。 */
    private val prefetchQueued = mutableSetOf<String>()

    /** 提前查的并发上限：系列一栏只在后台查看得到的几部，不一口气全发出去。 */
    private val lookupGate = Semaphore(3)

    /** 是否有活动网络（官方 ConnectivityManager）：无网时点击直接提示、预查静默跳过，
     *  不查五站干等超时。有网但站点不通预检查不出，仍走没查准路径。 */
    private fun hasNetwork(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** 启动把 Room 里的系列查找结果载回内存（过期不载）；内存已有更新的不覆盖。 */
    private suspend fun loadSeriesLookupCache() {
        val now = System.currentTimeMillis()
        val rows = withContext(Dispatchers.IO) { db.seriesLookupDao().all() }
        rows.forEach { row ->
            val hit = row.toHit()
            if (row.siteKey != null && hit == null) return@forEach
            if (!seriesCacheFresh(hit != null, row.updatedAt, now)) return@forEach
            if ((lookupAt[row.code] ?: 0L) >= row.updatedAt) return@forEach
            _seriesLookup.update { it + (row.code to listOfNotNull(hit)) }
            lookupAt[row.code] = row.updatedAt
        }
    }

    private fun SeriesLookupRow.toHit(): SeriesHit? {
        val key = siteKey ?: return null
        val name = siteName ?: PartitionNames.label(key)
        val body = json ?: return null
        return if (key == "asmr") {
            runCatching { AppJson.decodeFromString<OnlineWorkDto>(body) }.getOrNull()
                ?.toWork()?.let { SeriesHit(code, key, name, work = it) }
        } else {
            runCatching { AppJson.decodeFromString<SitePost>(body) }.getOrNull()
                ?.let { SeriesHit(code, key, name, post = it) }
        }
    }

    /**
     * 查一部作品先在哪个站点找到：五站并行查，跳转等 ASMRONE 定案——ASMRONE 有货跳
     * ASMRONE，ASMRONE 没结果（404 确定没有、或超时/失败没查准）才放行其他站已找到的
     * 结果，不弹选站框。五站统一超时 [SERIES_LOOKUP_TIMEOUT_MS]，最坏等待一个超时周期。
     * 缓存：找到 24 小时、确定没有 1 小时，内存与 Room 双写、重启保留；没查准不缓存为
     * 定案，只记退避时间戳与每站结果（重试只查没查准站）。无网络且无缓存直接返回
     * [SeriesLookupResult.Offline]，不发查询。同一 RJ 在查中共享一个任务，预查与点击共用。
     */
    suspend fun lookupSeries(code: String, retryOnlyUnsure: Boolean = false): SeriesLookupResult {
        val id = code.filter { it.isDigit() }.toLongOrNull() ?: return SeriesLookupResult.NotFound
        val now = System.currentTimeMillis()
        _seriesLookup.value[code]?.let { cached ->
            if (seriesCacheFresh(cached.isNotEmpty(), lookupAt[code] ?: 0L, now)) {
                return cached.firstOrNull()?.let { SeriesLookupResult.Found(it) }
                    ?: SeriesLookupResult.NotFound
            }
        }
        // 内存没有/过期再看 Room（启动预载还没跑完时点击也即跳）
        runCatching { db.seriesLookupDao().get(code) }.getOrNull()?.let { row ->
            val hit = row.toHit()
            if ((row.siteKey == null || hit != null) &&
                seriesCacheFresh(hit != null, row.updatedAt, now)
            ) {
                _seriesLookup.update { it + (code to listOfNotNull(hit)) }
                lookupAt[code] = row.updatedAt
                return hit?.let { SeriesLookupResult.Found(it) } ?: SeriesLookupResult.NotFound
            }
        }
        if (!hasNetwork()) return SeriesLookupResult.Offline
        val prior = if (retryOnlyUnsure) {
            lastOutcomes[code]?.takeIf { now - it.first < SERIES_OUTCOME_RETAIN_MS }?.second
        } else {
            null
        }
        val job = lookupJobs.getOrPut(code) {
            scope.async { runSeriesLookup(code, id, prior) }
        }
        return try {
            job.await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SeriesLookupResult.Unsure(
                code,
                listOf(SeriesUnsureSite("asmr", PartitionNames.ASMR, seriesFailKind(e))),
                emptyList(),
            )
        } finally {
            if (job.isCompleted) lookupJobs.remove(code)
        }
    }

    /**
     * 五站并行一轮：[prior] 非空是重试，只重查上次没查准的站，已确认没有的保留；
     * ASMRONE 没查准时重试仍等它定案才放行其他站结果（定案在 [decideSeriesLookup]）。
     * 阻塞式 HTTP 取消不掉：每站查询放独立协程，超时只放弃等待、忽略迟到结果。
     */
    private suspend fun runSeriesLookup(
        code: String,
        id: Long,
        prior: Map<String, SeriesSiteOutcome>?,
    ): SeriesLookupResult {
        val retryKeys = prior?.let { seriesRetryKeys(it) }
        fun shouldQuery(key: String): Boolean =
            retryKeys == null || key in retryKeys || prior?.containsKey(key) != true

        val asmrDeferred = if (shouldQuery("asmr")) scope.async { queryAsmr(code, id) } else null
        val channel = Channel<SeriesSiteOutcome>(sites.all.size)
        val otherJobs = sites.all.filter { shouldQuery(it.key) }.map { site ->
            scope.launch { channel.trySend(querySite(code, site)) }
        }
        val asmr = asmrDeferred?.await() ?: prior!!.getValue("asmr")
        val others = mutableListOf<SeriesSiteOutcome>()
        // 重试保留的上次结果（已确认没有的站）先入列，新结果按到达顺序追加
        prior?.values
            ?.filter { it.siteKey != "asmr" && it.siteKey !in (retryKeys ?: emptySet()) }
            ?.let { others += it }
        if (asmr !is SeriesSiteOutcome.Found) {
            var received = 0
            while (received < otherJobs.size) {
                val outcome = channel.receive()
                received++
                others += outcome
                // 其他站先找到即可定案（ASMRONE 已定案没结果），不等剩余站
                if (outcome is SeriesSiteOutcome.Found) break
            }
        }
        otherJobs.forEach { it.cancel() }
        val result = decideSeriesLookup(code, asmr, others)
        recordSeriesResult(code, result, listOf(asmr) + others)
        return result
    }

    /** 查 ASMRONE：404 算确定没有，其余失败/超时/解析不出算没查准并记原因。 */
    private suspend fun queryAsmr(code: String, id: Long): SeriesSiteOutcome {
        val deferred = scope.async(Dispatchers.IO) { runCatching { client.work(id) } }
        val outcome = withTimeoutOrNull(SERIES_LOOKUP_TIMEOUT_MS) { deferred.await() }
            ?: return SeriesSiteOutcome.Unsure("asmr", PartitionNames.ASMR, SeriesFailKind.TIMEOUT)
        val work = outcome.getOrNull()
        return when {
            work != null -> SeriesSiteOutcome.Found(
                SeriesHit(code, "asmr", PartitionNames.ASMR, work = work),
            )
            outcome.isSuccess ->
                SeriesSiteOutcome.Unsure("asmr", PartitionNames.ASMR, SeriesFailKind.PARSE)
            (outcome.exceptionOrNull() as? OnlineException)?.httpCode == 404 ->
                SeriesSiteOutcome.Missing("asmr", PartitionNames.ASMR)
            else -> SeriesSiteOutcome.Unsure(
                "asmr", PartitionNames.ASMR, seriesFailKind(outcome.exceptionOrNull()),
            )
        }
    }

    /** 查一个网页站：精确 RJ 匹配算找到；页面结构异常（[Site.lookup] 返回 null）算没查准不算没有。 */
    private suspend fun querySite(code: String, site: Site): SeriesSiteOutcome {
        val deferred = scope.async { runCatching { site.lookup(code) } }
        val outcome = withTimeoutOrNull(SERIES_LOOKUP_TIMEOUT_MS) { deferred.await() }
            ?: return SeriesSiteOutcome.Unsure(site.key, site.name, SeriesFailKind.TIMEOUT)
        if (outcome.isFailure) {
            return SeriesSiteOutcome.Unsure(
                site.key, site.name, seriesFailKind(outcome.exceptionOrNull()),
            )
        }
        val posts = outcome.getOrNull()
            ?: return SeriesSiteOutcome.Unsure(site.key, site.name, SeriesFailKind.PARSE)
        return posts.firstOrNull()
            ?.let { SeriesSiteOutcome.Found(SeriesHit(code, site.key, site.name, post = it)) }
            ?: SeriesSiteOutcome.Missing(site.key, site.name)
    }

    /** 一轮结果落状态：查准的双写内存+Room；没查准记退避与每站结果，并清掉过期旧命中。 */
    private suspend fun recordSeriesResult(
        code: String,
        result: SeriesLookupResult,
        outcomes: List<SeriesSiteOutcome>,
    ) {
        val now = System.currentTimeMillis()
        when {
            seriesLookupCacheable(result) -> {
                val hit = (result as? SeriesLookupResult.Found)?.hit
                _seriesLookup.update { it + (code to listOfNotNull(hit)) }
                lookupAt[code] = now
                unsureAt.remove(code)
                lastOutcomes.remove(code)
                val row = SeriesLookupRow(
                    code = code,
                    siteKey = hit?.siteKey,
                    siteName = hit?.siteName,
                    json = hit?.work?.let { AppJson.encodeToString(OnlineWorkDto.fromWork(it)) }
                        ?: hit?.post?.let { AppJson.encodeToString(it) },
                    updatedAt = now,
                )
                runCatching {
                    db.seriesLookupDao().put(row)
                    db.seriesLookupDao().prune(now - SERIES_FOUND_TTL_MS)
                }
            }
            result is SeriesLookupResult.Found -> {
                // ASMRONE 没查准、其他站找到：可跳不缓存；记退避防预查反复打 ASMRONE
                unsureAt[code] = now
                _seriesLookup.update { it - code }
                lookupAt.remove(code)
                lastOutcomes.remove(code)
            }
            result is SeriesLookupResult.Unsure -> {
                unsureAt[code] = now
                _seriesLookup.update { it - code }
                lookupAt.remove(code)
                lastOutcomes[code] = now to outcomes.associateBy { it.siteKey }
            }
            else -> Unit
        }
    }

    /**
     * 全站搜索：五在线站并发搜一个 RJ 号，哪站先回先回调哪站，不等全部。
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
                            val posts = site.lookup(code)
                            if (posts == null) {
                                AllSiteResult(siteKey, site.name, unsure = true)
                            } else {
                                AllSiteResult(
                                    siteKey, site.name,
                                    hit = posts.firstOrNull()
                                        ?.let { SeriesHit(code, site.key, site.name, post = it) },
                                )
                            }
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

    /**
     * 系列一栏里看得到的几部，后台提前查好并缓存，点的时候就是现成的（封面不显示查询标记）。
     * 过期条目可被预查刷新；没查准的在退避期内不重复预查；无网络静默跳过。
     * 网页站命中顺带暖详情缓存（只暖命中的那站、限并发在 SiteBrowse 内），
     * 点过去章节直接出；暖详情不占预查并发名额。
     */
    fun prefetchSeries(codes: List<String>) {
        if (codes.isEmpty()) return
        val now = System.currentTimeMillis()
        val online = hasNetwork()
        codes.forEach { code ->
            if (code in lookupJobs || code in prefetchQueued) return@forEach
            val cached = _seriesLookup.value[code]
            if (cached != null && seriesCacheFresh(cached.isNotEmpty(), lookupAt[code] ?: 0L, now)) {
                cached.firstOrNull()?.let { hit ->
                    hit.post?.let { browse(hit.siteKey)?.warmDetail(it) }
                }
                return@forEach
            }
            if (!online) return@forEach
            if (now - (unsureAt[code] ?: 0L) < SERIES_UNSURE_BACKOFF_MS) return@forEach
            prefetchQueued += code
            scope.launch {
                try {
                    val result = lookupGate.withPermit {
                        runCatching { lookupSeries(code) }.getOrNull()
                    }
                    val hit = (result as? SeriesLookupResult.Found)?.hit
                    hit?.post?.let { browse(hit.siteKey)?.warmDetail(it) }
                } finally {
                    prefetchQueued -= code
                }
            }
        }
    }
}
