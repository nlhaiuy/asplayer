package com.nlhaiuy.asplayer.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.paging.ExperimentalPagingApi
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.flatMap
import androidx.paging.map
import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import com.nlhaiuy.asplayer.core.AccountScope
import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.PartitionNames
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
import kotlinx.coroutines.delay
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
import com.nlhaiuy.asplayer.R

/** 系列里的一部在某个站点找到了：ASMRONE 的是 [work]，网页站点的是 [post]。 */
class SeriesHit(
    val code: String,
    val siteKey: String,
    val siteName: String,
    val work: OnlineWork? = null,
    val post: SitePost? = null,
)

/**
 * 全站搜索里一站的结果：[hits] 非空是收录（同站多命中全带回，界面全显示）；
 * [unsureKind] 非空是超时/失败没查准并带原因；两者皆空是确定无结果。
 * [fromCache] 表示这份结果来自系列缓存预填、不是本轮现查，界面要注明。
 */
class AllSiteResult(
    val siteKey: String,
    val siteName: String,
    val hits: List<SeriesHit> = emptyList(),
    val unsureKind: SeriesFailKind? = null,
    val fromCache: Boolean = false,
) {
    val unsure: Boolean get() = unsureKind != null
}

/** 全站搜索一轮的回调事件：单站结果陆续到，[offline] 是无网络未发查询，[done] 是本轮结束。 */
class AllSitesUpdate(
    val result: AllSiteResult? = null,
    val offline: Boolean = false,
    val done: Boolean = false,
)

/** 启动后台活延迟（自选数值）：首帧后 3 秒再跑，不与首屏抢 IO。 */
internal const val STARTUP_DEFER_MS = 3_000L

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
    /** 找到：[hits] 是该站全部命中（网页站同 RJ 可能多条），[hit] 是系列跳转用的第一条。 */
    data class Found(val hits: List<SeriesHit>) : SeriesSiteOutcome {
        constructor(hit: SeriesHit) : this(listOf(hit))
        val hit: SeriesHit get() = hits.first()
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

/** 全站搜索进页预填：已定案站的结果、还要现查的站、其中哪些来自系列缓存。 */
internal class AllSitesPrefill(
    val settled: Map<String, SeriesSiteOutcome>,
    val toQuery: List<String>,
    val fromCacheKeys: Set<String>,
)

/**
 * 全站搜索与系列缓存双向复用的预填定案（纯函数，单测覆盖）：
 * 系列缓存只存定案一家——缓存全没有则五站直接无结果；缓存找到网页站时 ASMRONE
 * 已确认没有（缓存定案的前提）一并预填，其余站未知照查，绝不把未知站显示成无结果；
 * 缓存找到 ASMRONE 时其余站同样未知照查。[last] 是上次每站结果，已定案站预填、
 * 没查准/未知站现查。两份来源冲突时新的一份赢（同刻 last 赢：它带同站多命中全表，
 * 缓存只有定案一条）；旧的一份只补新的一份没覆盖的站。
 */
internal fun allSitesPrefill(
    siteKeys: List<String>,
    cachedHit: SeriesHit?,
    cacheAllMissing: Boolean,
    cacheAt: Long,
    last: Map<String, SeriesSiteOutcome>?,
    lastAt: Long,
): AllSitesPrefill {
    val fromCache = mutableMapOf<String, SeriesSiteOutcome>()
    if (cacheAllMissing) {
        siteKeys.forEach { fromCache[it] = SeriesSiteOutcome.Missing(it, (PartitionNames.label(it) ?: it)) }
    } else if (cachedHit != null) {
        fromCache[cachedHit.siteKey] = SeriesSiteOutcome.Found(cachedHit)
        if (cachedHit.siteKey != "asmr") {
            fromCache["asmr"] = SeriesSiteOutcome.Missing("asmr", PartitionNames.ASMR)
        }
    }
    val fromLast = last?.values
        ?.filter { it !is SeriesSiteOutcome.Unsure }
        ?.associateBy { it.siteKey }
        .orEmpty()
    val settled = LinkedHashMap<String, SeriesSiteOutcome>()
    val cacheKeys = mutableSetOf<String>()
    fun putAll(source: Map<String, SeriesSiteOutcome>, isCache: Boolean) {
        source.forEach { (key, outcome) ->
            settled[key] = outcome
            if (isCache) cacheKeys += key else cacheKeys -= key
        }
    }
    if (lastAt >= cacheAt) {
        putAll(fromCache, isCache = true)
        putAll(fromLast, isCache = false)
    } else {
        putAll(fromLast, isCache = false)
        putAll(fromCache, isCache = true)
    }
    return AllSitesPrefill(
        settled = settled,
        toQuery = siteKeys.filter { it !in settled },
        fromCacheKeys = cacheKeys,
    )
}

/**
 * 全站搜索一轮查完的写回定案（纯函数，单测覆盖）：五站结果齐了才按系列同一套
 * [decideSeriesLookup] 定案（ASMRONE 没查准时其他站找到可显示但不缓存）；
 * 缺站（单站重试时其余站还未知）返回 null，只记每站结果、不动系列缓存。
 * [outcomes] 里其他站按 [siteKeys] 固定站序进定案，不按到达顺序抢跳。
 */
internal fun allSitesWriteback(
    code: String,
    siteKeys: List<String>,
    outcomes: Map<String, SeriesSiteOutcome>,
): SeriesLookupResult? {
    val asmr = outcomes["asmr"] ?: return null
    val others = siteKeys.filter { it != "asmr" }.map { outcomes[it] ?: return null }
    return decideSeriesLookup(code, asmr, others)
}

/** 缓存是否还在有效期内：找到 24 小时、确定没有 1 小时。 */
internal fun seriesCacheFresh(found: Boolean, updatedAt: Long, now: Long): Boolean =
    now - updatedAt in 0 until if (found) SERIES_FOUND_TTL_MS else SERIES_MISSING_TTL_MS

/** 异常归类为失败种类，弹窗文案分级用；认不出的按解析失败，不冒充网络问题。 */
internal fun seriesFailKind(e: Throwable?): SeriesFailKind = when {
    e is TimeoutCancellationException || e is SocketTimeoutException -> SeriesFailKind.TIMEOUT
    e is OnlineException && e.httpCode != null -> SeriesFailKind.HTTP
    e is OnlineException && e.kind == OnlineException.Kind.PARSE -> SeriesFailKind.PARSE
    e is OnlineException -> SeriesFailKind.NETWORK
    e is JapaneseChallenge || e is JapaneseException -> SeriesFailKind.HTTP
    e is IOException -> SeriesFailKind.NETWORK
    e is SerializationException -> SeriesFailKind.PARSE
    else -> SeriesFailKind.PARSE
}

/** 没查准弹窗正文分级：全站没查准且以网络/超时为主说网络异常，部分没查准点名未查准站。 */
internal fun seriesUnsureMessage(result: SeriesLookupResult.Unsure): com.nlhaiuy.asplayer.core.UiText {
    val networkLike = result.unsure.count {
        it.kind == SeriesFailKind.TIMEOUT || it.kind == SeriesFailKind.NETWORK
    }
    return when {
        result.missingSites.isEmpty() && networkLike * 2 > result.unsure.size ->
            com.nlhaiuy.asplayer.core.UiText.Res(R.string.online_repository_network_like_1, listOf(result.code))
        result.missingSites.isEmpty() ->
            com.nlhaiuy.asplayer.core.UiText.Res(R.string.online_repository_network_like_2, listOf(result.code))
        else ->
            com.nlhaiuy.asplayer.core.UiText.Join(listOf(
                com.nlhaiuy.asplayer.core.UiText.Res(R.string.online_repository_network_like_3, listOf(result.unsure.joinToString("、") { it.siteName })),
                com.nlhaiuy.asplayer.core.UiText.Res(R.string.online_repository_network_like_4, listOf(result.code)),
            ))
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
    /** ASMRONE 当前账号空间（站点地址+账号）：历史/封面/续播按它隔离（审计 12）。 */
    private val accountScope: () -> String = { AccountScope.of(client.defaults.first(), null) },
) {
    /**
     * 网页站点的浏览状态；ASMRONE 没有。黑白名单从设置实时读。云端账号同步只 EMOE 有。
     * 懒建（审计 45）：首次进该分区（或系列跳转/通知收藏真正用到）才构造，
     * 构造即跑的架迁移 + 三架 Room 观察随之延后；冷启动进 ASMRONE/本地
     * 不再为四个网页站付这份成本。已建集合经 [createdBrowses] 暴露，
     * 播放服务据此订阅收藏架，不为订阅提前构造。
     */
    private val browses = HashMap<String, SiteBrowse>()
    private val _createdBrowses = MutableStateFlow<Set<String>>(emptySet())
    val createdBrowses: StateFlow<Set<String>> = _createdBrowses.asStateFlow()

    init {
        // 冷启动治本：旧文件清理与系列缓存载回延迟分级到首帧后，
        // 不与首屏抢 IO；系列卡落点在载回前按无缓存处理，载回即恢复
        scope.launch(Dispatchers.IO) {
            delay(STARTUP_DEFER_MS)
            runCatching { workInfo.cleanupLegacyFiles(context) }
        }
        scope.launch {
            delay(STARTUP_DEFER_MS)
            runCatching { loadSeriesLookupCache() }
        }
    }

    /** 取站点浏览状态，没有就建（首次进分区才建，审计 45）；ASMRONE/未知站点返回 null。 */
    fun browse(key: String): SiteBrowse? {
        browses[key]?.let { return it }
        val site = sites.find(key) ?: return null
        val created = SiteBrowse(
            context, site, scope, store, db, hide = { post -> isHidden(site.key, post) },
            cloud = emoeAccount.takeIf { site.key == "emoe" },
        )
        browses[key] = created
        _createdBrowses.value = browses.keys.toSet()
        return created
    }

    /** 只看已建的，不构造（关闭清理、通知图标等不该触发建站的路径用）。 */
    fun browseIfCreated(key: String): SiteBrowse? = browses[key]

    /** ASMRONE 成员列表（进度/收藏/播放列表）的本地真源，见 MemberLists.kt。 */
    val members = MemberListRepository(db)

    /** 黑白名单只在 ASMRONE 生效，其他分区一律不屏蔽。 */
    private fun isHidden(partition: String, post: SitePost): Boolean =
        SearchSyntax.ruleAppliesTo(partition) && SearchSyntax.blockedById(
            SearchSyntax.parse(settings.current.blockWords),
            SearchSyntax.parse(settings.current.allowWords),
            emptyList(), null, emptyList(),
        )

    /** 是否停留在在线模式、上次用的站点（存盘，启动时恢复）。 */
    var onlineMode: Boolean
        get() = store.onlineMode
        set(value) { store.onlineMode = value }

    var onlineSite: String
        // 旧存档站点值异常时回退 ASMRONE，避免启动恢复到不存在的站点
        get() = store.onlineSite.takeIf { it == "asmr" || sites.find(it) != null } ?: "asmr"
        set(value) { store.onlineSite = value }

    fun cover(id: Long): String = client.cover(id)

    fun toast(text: String) {
        com.nlhaiuy.asplayer.core.AppMessages.show(text)
    }

    fun japaneseUserAgent(): String = japaneseClient.userAgent()

    // ---- 快捷卡片封面 ----

    /**
     * 在线页快捷卡片的封面：来源 → 作品编号。各来源加载数据时更新并存盘，
     * 界面只读；下次启动直接用存下来的，不用先进一遍对应页面。
     */
    private val _tileCovers = MutableStateFlow(store.tileCovers(accountScope()))
    val tileCovers: StateFlow<Map<String, Long>> = _tileCovers.asStateFlow()

    /** 账号空间切换后重读该空间的快捷封面（旧空间封面不带过去）。 */
    fun refreshTileCovers() {
        _tileCovers.value = store.tileCovers(accountScope())
    }

    /**
     * 记录快捷封面。[scope] 是数据所属空间（取数开始时捕获）：
     * 取数途中换了账号，封面写回原空间，不污染新空间；只有当前空间才更新界面流。
     */
    fun noteTileCover(source: String, id: Long?, scope: String = accountScope()) {
        store.saveTileCover(scope, source, id)
        if (scope != accountScope()) return
        if (_tileCovers.value[source] == id) return
        _tileCovers.update { if (id == null) it - source else it + (source to id) }
    }

    // ---- 历史与在线恢复存档（按账号空间，审计 12）----

    fun historyWorks(): List<OnlineWork> =
        runCatching { AppJson.decodeFromString<List<OnlineWorkDto>>(store.onlineHistory(accountScope())) }
            .getOrDefault(emptyList()).mapNotNull { it.toWork() }.distinctBy { it.id }

    fun recordHistory(work: OnlineWork): List<OnlineWork> {
        val scope = accountScope()
        val list = (listOf(work) + historyWorks().filter { it.id != work.id }).take(100)
        store.setOnlineHistory(scope, AppJson.encodeToString(list.map { OnlineWorkDto.fromWork(it) }))
        noteTileCover("history", list.firstOrNull()?.id, scope)
        return list
    }

    fun clearHistory() {
        store.setOnlineHistory(accountScope(), "[]")
    }

    fun saveResume(work: OnlineWork, group: String) {
        store.setOnlineResume(
            accountScope(),
            AppJson.encodeToString(OnlineResumeDto(OnlineWorkDto.fromWork(work), group)),
        )
    }

    /** 上次在线播放的作品与所在目录（当前账号空间）；没有存档返回 null。 */
    fun resume(): Pair<OnlineWork, String>? {
        val saved = store.onlineResume(accountScope())?.let {
            runCatching { AppJson.decodeFromString<OnlineResumeDto>(it) }.getOrNull()
        } ?: return null
        val work = saved.work.toWork() ?: return null
        return work to saved.group
    }

    fun hasOnlineQueue(): Boolean = store.queue.any { it.startsWith("http") }

    // ---- 列表缓存（Room + Paging） ----

    fun totalFlow(key: String): Flow<Int?> = db.dao().total(key)

    /**
     * 某个缓存键对应的分页数据：Paging 从 Room 读，缓存过期时由 [OnlineMediator] 向站内取。
     * 作品全量进缓存，黑白名单过滤在界面数据流上做（规则变化原地重新过滤）。
     * [visible] 只判断可见条数与第一页封面，[fetch] 按页取数据。
     */
    @OptIn(ExperimentalPagingApi::class)
    fun pager(
        key: String,
        visible: (OnlineWork) -> Boolean,
        onFirstPage: (List<OnlineWork>) -> Unit,
        fetch: suspend (page: Int) -> OnlinePage,
    ): Flow<PagingData<OnlineWork>> {
        val mediator = OnlineMediator(db = db, key = key, visible = visible, onFirstPage = onFirstPage, fetch = fetch)
        return Pager(
            // 必须开 placeholders：Room 分页源在追加插入后会失效重载，关掉时 itemCount
            // 只剩当前加载窗口（initialLoadSize 条），索引整体错位，滑着滑着作品就消失/跳位。
            // 开启后 itemCount 恒为缓存总行数、索引与 pos 对齐，未加载处先占位。
            PagingConfig(pageSize = 20, prefetchDistance = 6, enablePlaceholders = true, initialLoadSize = 40),
            remoteMediator = mediator,
            pagingSourceFactory = { db.dao().pagingSource(key) },
        // 单次解码（审计 42）：flatMap 每行只解一次，解不出就展开为空。
        // PagingData 没有 mapNotNull 扩展，且 map 的结果类型须非空，
        // flatMap 展开单元素/空列表是等价的单次解码写法。
        ).flow.map { data ->
            data.flatMap { row -> row.decode()?.let { listOf(it) } ?: emptyList() }
        }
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
        val name = siteName ?: (PartitionNames.label(key) ?: key) ?: key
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
     * 系列缓存里还新鲜的定案：找到返回单条列表、确定没有返回空列表、没缓存/已过期返回 null。
     * 内存先看，内存没有/过期再看 Room 并回填内存（启动预载还没跑完时也命中）。
     * 系列跳转与全站搜索预填共用这一份读法。
     */
    private suspend fun freshSeriesCache(code: String, now: Long): List<SeriesHit>? {
        _seriesLookup.value[code]?.let { cached ->
            if (seriesCacheFresh(cached.isNotEmpty(), lookupAt[code] ?: 0L, now)) return cached
        }
        val row = runCatching { db.seriesLookupDao().get(code) }.getOrNull() ?: return null
        val hit = row.toHit()
        if ((row.siteKey != null && hit == null) ||
            !seriesCacheFresh(hit != null, row.updatedAt, now)
        ) return null
        val cached = listOfNotNull(hit)
        _seriesLookup.update { it + (code to cached) }
        lookupAt[code] = row.updatedAt
        return cached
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
        freshSeriesCache(code, now)?.let { cached ->
            return cached.firstOrNull()?.let { SeriesLookupResult.Found(it) }
                ?: SeriesLookupResult.NotFound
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
        // 同站多命中全带回：系列跳转取第一条，全站搜索全显示
        return posts.takeIf { it.isNotEmpty() }
            ?.let { list ->
                SeriesSiteOutcome.Found(list.map { SeriesHit(code, site.key, site.name, post = it) })
            }
            ?: SeriesSiteOutcome.Missing(site.key, site.name)
    }

    /**
     * 一轮结果落状态：查准的双写内存+Room；没查准记退避并清掉过期旧命中。
     * 每站结果一律保留进 [lastOutcomes]（含查准的轮次）：系列重试只查没查准站、
     * 全站搜索进页预填已定案站都靠它；系列跳转先看缓存，不受保留影响。
     * 本轮有没查准的站就记退避时间戳（预查退避用，点击不受限）。
     */
    private suspend fun recordSeriesResult(
        code: String,
        result: SeriesLookupResult,
        outcomes: List<SeriesSiteOutcome>,
    ) {
        val now = System.currentTimeMillis()
        if (outcomes.isNotEmpty()) lastOutcomes[code] = now to outcomes.associateBy { it.siteKey }
        if (outcomes.any { it is SeriesSiteOutcome.Unsure }) unsureAt[code] = now
        when {
            seriesLookupCacheable(result) -> {
                val hit = (result as? SeriesLookupResult.Found)?.hit
                _seriesLookup.update { it + (code to listOfNotNull(hit)) }
                lookupAt[code] = now
                if (outcomes.none { it is SeriesSiteOutcome.Unsure }) unsureAt.remove(code)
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
                // ASMRONE 没查准、其他站找到：可跳不缓存，不把没查准锁成“ASMRONE 没有”；
                // 每站结果已保留，全站搜索重进只重查 ASMRONE
                _seriesLookup.update { it - code }
                lookupAt.remove(code)
            }
            result is SeriesLookupResult.Unsure -> {
                _seriesLookup.update { it - code }
                lookupAt.remove(code)
            }
            else -> Unit
        }
    }

    /** 全站搜索的五站固定站序（ASMRONE 在前，其余按站点表序），界面与定案共用。 */
    private val allSiteKeys: List<String> get() = listOf("asmr") + sites.all.map { it.key }

    private fun SeriesSiteOutcome.toAllSiteResult(fromCache: Boolean = false): AllSiteResult =
        when (this) {
            is SeriesSiteOutcome.Found -> AllSiteResult(siteKey, siteName, hits = hits, fromCache = fromCache)
            is SeriesSiteOutcome.Missing -> AllSiteResult(siteKey, siteName, fromCache = fromCache)
            is SeriesSiteOutcome.Unsure -> AllSiteResult(siteKey, siteName, unsureKind = kind)
        }

    /** 命中网页站顺带暖详情（并发名额与去重在 [SiteBrowse.warmDetail] 内），点过去章节直接出。 */
    private fun warmHits(outcome: SeriesSiteOutcome) {
        if (outcome is SeriesSiteOutcome.Found) {
            outcome.hits.forEach { hit -> hit.post?.let { browse(hit.siteKey)?.warmDetail(it) } }
        }
    }

    /**
     * 全站搜索一轮会话：五在线站搜一个 RJ 号，与系列查询同一套分类与缓存双向复用。
     * 进页先按 [allSitesPrefill] 预填（系列缓存 + 上次每站结果），只现查没查准/未知站；
     * [onlyKeys] 是单站/全部重试，只查指定站；[forceAll] 是下拉刷新，五站强制全查
     * （已有在查的共享任务时先等它定案、只补查它没定案的站，不重复打刚查完的站）。
     * 无网络不发查询：预填照常回调并报 [AllSitesUpdate.offline]，界面注明缓存结果。
     * 与系列 [lookupJobs] 去重：已有在查任务先等它，再补查未知站；本轮登记进
     * [lookupJobs]，系列点击可直接等本轮定案。返回的 Job 是本页会话：离开页面取消它
     * 只停回调转发，已登记的共享轮次不误取消（查完照常写回缓存，阻塞式 HTTP 本就取消不掉）。
     * 查完五站齐了按 [allSitesWriteback] 写回 Room series_lookup + 每站结果 + 退避；
     * 缺站只记每站结果。回调切主线程，界面可直接写状态。
     */
    fun searchAllSites(
        code: String,
        forceAll: Boolean = false,
        onlyKeys: Set<String>? = null,
        onUpdate: (AllSitesUpdate) -> Unit,
    ): kotlinx.coroutines.Job = scope.launch {
        suspend fun emit(update: AllSitesUpdate) = withContext(Dispatchers.Main) { onUpdate(update) }
        val id = code.filter { it.isDigit() }.toLongOrNull()
        if (id == null) {
            // 不是 RJ 号：五站直接无结果，不发查询（入口只传 RJ 号，这里兜底）
            allSiteKeys.forEach { emit(AllSitesUpdate(AllSiteResult(it, (PartitionNames.label(it) ?: it)))) }
            emit(AllSitesUpdate(done = true))
            return@launch
        }
        // 已有系列/全站共享任务在查：先等它定案（去重），再按最新缓存与每站结果补查
        val joined = lookupJobs[code]?.takeIf { it.isActive }
        if (joined != null) {
            try {
                joined.await()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 共享任务失败不连累本页：按没查准处理，下面照常补查未知站
            }
            if (lookupJobs[code] === joined && joined.isCompleted) lookupJobs.remove(code)
        }
        val now = System.currentTimeMillis()
        val cached = freshSeriesCache(code, now)
        val last = lastOutcomes[code]?.takeIf { now - it.first < SERIES_OUTCOME_RETAIN_MS }
        val prefill = allSitesPrefill(
            siteKeys = allSiteKeys,
            cachedHit = cached?.firstOrNull(),
            cacheAllMissing = cached?.isEmpty() == true,
            cacheAt = if (cached != null) lookupAt[code] ?: 0L else 0L,
            last = last?.second,
            lastAt = last?.first ?: 0L,
        )
        // 本轮底账：上次每站结果（含没查准）打底，预填定案覆盖；写回完整性靠它
        val base = LinkedHashMap<String, SeriesSiteOutcome>()
        last?.second?.let { base.putAll(it) }
        base.putAll(prefill.settled)
        // 下拉强制全查不预填（旧结果先留着、查完替换）；但等过共享任务时只补查未知站，定案站要预填出来
        val online = hasNetwork()
        if (onlyKeys == null && (!forceAll || joined != null)) {
            prefill.settled.values.forEach { outcome ->
                if (online) warmHits(outcome)
                emit(AllSitesUpdate(outcome.toAllSiteResult(fromCache = outcome.siteKey in prefill.fromCacheKeys)))
            }
        }
        val toQuery = when {
            onlyKeys != null -> allSiteKeys.filter { it in onlyKeys }
            forceAll && joined == null -> allSiteKeys
            else -> prefill.toQuery
        }
        if (!online) {
            // 无网络不发五站查询：预填照常显示，界面注明当前无网络并给重试
            emit(AllSitesUpdate(offline = true, done = true))
            return@launch
        }
        if (toQuery.isEmpty()) {
            emit(AllSitesUpdate(done = true))
            return@launch
        }
        val round = scope.async {
            runAllSitesRound(code, id, base, toQuery) { outcome ->
                emit(AllSitesUpdate(outcome.toAllSiteResult()))
            }
        }
        // 登记共享任务：系列点击/预查与本轮去重；已有更新的任务登记时不覆盖
        if (lookupJobs[code]?.isActive != true) lookupJobs[code] = round
        try {
            round.await()
        } finally {
            if (lookupJobs[code] === round && round.isCompleted) lookupJobs.remove(code)
        }
        emit(AllSitesUpdate(done = true))
    }

    /**
     * 全站搜索现查一轮：[toQuery] 五站内并行（与系列同一套 [queryAsmr]/[querySite] 分类、
     * 同一超时），哪站先回先回调哪站、命中顺带暖详情；不等先到定案，五站全齐才写回。
     * 返回系列定案供共享任务的等待方（系列点击）直接用。
     */
    private suspend fun runAllSitesRound(
        code: String,
        id: Long,
        base: Map<String, SeriesSiteOutcome>,
        toQuery: List<String>,
        onOutcome: suspend (SeriesSiteOutcome) -> Unit,
    ): SeriesLookupResult {
        val outcomes = LinkedHashMap(base)
        val channel = Channel<SeriesSiteOutcome>(toQuery.size)
        toQuery.forEach { key ->
            scope.launch {
                val outcome = if (key == "asmr") {
                    queryAsmr(code, id)
                } else {
                    sites.find(key)?.let { querySite(code, it) }
                        ?: SeriesSiteOutcome.Unsure(key, (PartitionNames.label(key) ?: key), SeriesFailKind.PARSE)
                }
                channel.trySend(outcome)
            }
        }
        repeat(toQuery.size) {
            val outcome = channel.receive()
            outcomes[outcome.siteKey] = outcome
            warmHits(outcome)
            onOutcome(outcome)
        }
        val ordered = allSiteKeys.mapNotNull { outcomes[it] }
        val result = allSitesWriteback(code, allSiteKeys, outcomes)
        if (result != null) {
            recordSeriesResult(code, result, ordered)
            return result
        }
        // 缺站（单站重试时其余站还未知）：只记每站结果与退避，不动系列缓存
        val now = System.currentTimeMillis()
        lastOutcomes[code] = now to outcomes
        if (ordered.any { it is SeriesSiteOutcome.Unsure }) unsureAt[code] = now
        return decideSeriesLookup(
            code,
            outcomes["asmr"] ?: SeriesSiteOutcome.Unsure("asmr", PartitionNames.ASMR, SeriesFailKind.PARSE),
            allSiteKeys.filter { it != "asmr" }.mapNotNull { outcomes[it] },
        )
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
