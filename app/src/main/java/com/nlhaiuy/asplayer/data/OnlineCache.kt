package com.nlhaiuy.asplayer.data

import android.content.Context
import com.nlhaiuy.asplayer.diagnostics.DebugLog
import androidx.paging.ExperimentalPagingApi
import androidx.paging.LoadType
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.RemoteMediator
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.nlhaiuy.asplayer.core.Extra
import com.nlhaiuy.asplayer.core.SiteQuery
import com.nlhaiuy.asplayer.core.Track
import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.OnlineWorkDto
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import com.nlhaiuy.asplayer.core.OnlinePage
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.core.OnlineWork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * ASMRONE 作品列表的本地缓存（Room）：一个“查询键”对应一份已加载的列表，按加载顺序保存。
 * 页面从这里读（Paging 的 PagingSource），网络只负责补数据（[OnlineMediator]），所以切回已看过的列表是即时的。
 */
@Entity(tableName = "work", primaryKeys = ["queryKey", "workId"], indices = [Index("queryKey", "pos")])
data class WorkRow(val queryKey: String, val workId: Long, val pos: Int, val json: String)

/** 每个查询键的翻页进度：下一页、已取回的条数（含被屏蔽的）、总数、上次更新时间、是否已到末尾。 */
@Entity(tableName = "page_key")
data class PageKeyRow(
    @PrimaryKey val queryKey: String,
    val nextPage: Int,
    val fetched: Int,
    val total: Int,
    val updatedAt: Long,
    val end: Boolean,
)

/** 网页站点（jp、a18）的收藏/历史一行：[shelf] 为 favorites 或 history，[pos] 为显示顺序（最近在前）。 */
@Entity(tableName = "site_shelf", primaryKeys = ["site", "shelf", "postKey"], indices = [Index("site", "shelf", "pos")])
data class SiteShelfRow(
    val site: String,
    val shelf: String,
    val postKey: String,
    val pos: Int,
    val url: String,
    val title: String,
    val date: String,
    val code: String?,
    val cv: String?,
    val circle: String?,
    val cover: String?,
    val adult: Boolean,
    /** 进度架的收听标记档位（PROGRESS 的 key）；收藏/历史行为 null。v4 起存，之前重启会丢档位。 */
    val progress: String? = null,
) {
    fun toPost() = SitePost(postKey, url, title, date, code, cv, circle, cover, adult, progress = progress)

    companion object {
        fun of(site: String, shelf: String, pos: Int, p: SitePost) =
            SiteShelfRow(site, shelf, p.key, pos, p.url, p.title, p.date, p.code, p.cv, p.circle, p.cover, p.adult, p.progress)
    }
}

/** DLsite 作品资料缓存一行；[json] 为空表示查不到（missing 标记，[updatedAt] 为标记时间）。 */
@Entity(tableName = "work_info", primaryKeys = ["code", "locale"])
data class WorkInfoRow(val code: String, val locale: String, val json: String?, val updatedAt: Long)

/** DLsite 系列作品列表缓存（原始 product.json，[updatedAt] 判断一天有效期）。 */
@Entity(tableName = "series_cache", primaryKeys = ["titleId", "locale"])
data class SeriesRow(val titleId: String, val locale: String, val json: String, val updatedAt: Long)

/**
 * 系列跨站查找结果一行：[siteKey] 为收录站（asmr/jp/a18/jasmr/emoe），null 表示五站都确定没有；
 * [json] 为跳转所需对象（ASMRONE 是 OnlineWorkDto，网页站是 SitePost），[updatedAt] 判断有效期
 * （找到 24 小时、确定没有 1 小时）。没查准不落盘。
 */
@Entity(tableName = "series_lookup")
data class SeriesLookupRow(
    @PrimaryKey val code: String,
    val siteKey: String?,
    val siteName: String?,
    val json: String?,
    val updatedAt: Long,
)

@Dao
interface SeriesLookupDao {
    @Query("SELECT * FROM series_lookup WHERE code = :code")
    suspend fun get(code: String): SeriesLookupRow?

    @Query("SELECT * FROM series_lookup")
    suspend fun all(): List<SeriesLookupRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(row: SeriesLookupRow)

    @Query("DELETE FROM series_lookup WHERE updatedAt < :before")
    suspend fun prune(before: Long)
}

@Dao
interface SiteShelfDao {
    @Query("SELECT * FROM site_shelf WHERE site = :site AND shelf = :shelf ORDER BY pos")
    fun flow(site: String, shelf: String): Flow<List<SiteShelfRow>>

    @Query("SELECT COUNT(*) FROM site_shelf WHERE site = :site AND shelf = :shelf")
    suspend fun count(site: String, shelf: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rows: List<SiteShelfRow>)

    @Query("DELETE FROM site_shelf WHERE site = :site AND shelf = :shelf")
    suspend fun clear(site: String, shelf: String)
}

@Dao
interface WorkInfoDao {
    @Query("SELECT * FROM work_info WHERE code = :code AND locale = :locale")
    suspend fun get(code: String, locale: String): WorkInfoRow?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(row: WorkInfoRow)

    @Query("DELETE FROM work_info WHERE code = :code")
    suspend fun deleteCode(code: String)

    @Query("DELETE FROM work_info WHERE code = :code AND locale = '' AND json IS NULL")
    suspend fun deleteMissing(code: String)

    @Query("SELECT * FROM series_cache WHERE titleId = :titleId AND locale = :locale")
    suspend fun series(titleId: String, locale: String): SeriesRow?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSeries(row: SeriesRow)
}

@Dao
interface OnlineDao {
    // 旧缓存里同一作品可能有多行（两套数据并存期写入）：只取最早一行，
    // 否则网格出现重复 key 直接闪退，且只在进 ASMRONE 时触发
    @Query(
        "SELECT * FROM work WHERE queryKey = :key AND pos = " +
            "(SELECT MIN(pos) FROM work AS w2 WHERE w2.queryKey = work.queryKey AND w2.workId = work.workId) ORDER BY pos"
    )
    fun pagingSource(key: String): PagingSource<Int, WorkRow>

    /** 返回每行 rowId，被主键冲突忽略（与已缓存作品重复）的为 -1。 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertWorks(rows: List<WorkRow>): List<Long>

    @Query("SELECT COALESCE(MAX(pos), -1) FROM work WHERE queryKey = :key")
    suspend fun lastPos(key: String): Int

    @Query("SELECT COUNT(*) FROM work WHERE queryKey = :key")
    suspend fun countWorks(key: String): Int

    @Query("DELETE FROM work WHERE queryKey = :key")
    suspend fun clearWorks(key: String)

    @Query("SELECT * FROM page_key WHERE queryKey = :key")
    suspend fun pageKey(key: String): PageKeyRow?

    @Query("SELECT total FROM page_key WHERE queryKey = :key")
    fun total(key: String): Flow<Int?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putKey(row: PageKeyRow)

    /** 只删进度，不删内容：下次打开会重新请求第一页，旧内容在新数据回来之前继续显示。 */
    @Query("DELETE FROM page_key WHERE instr(queryKey, :prefix) = 1")
    suspend fun expire(prefix: String)

    @Query("DELETE FROM page_key")
    suspend fun expireAll()

    @Query("DELETE FROM work WHERE instr(queryKey, :prefix) = 1")
    suspend fun clearPrefix(prefix: String)
}


/** 本地库曲目一行：扫描结果落 Room，[json] 为完整 Track，常用字段单独成列供查询/增量比对。 */
@Entity(tableName = "local_track", indices = [Index("workKey"), Index("folderPath")])
data class LocalTrackRow(
    @PrimaryKey val uri: String,
    val folderPath: String,
    val workKey: String,
    val size: Long,
    val modified: Long,
    val json: String,
) {
    fun toTrack(): Track? = runCatching { AppJson.decodeFromString<Track>(json) }.getOrNull()
    companion object {
        fun of(t: Track) = LocalTrackRow(t.uri, t.folderPath, t.workKey, t.size, t.modified, AppJson.encodeToString(t))
    }
}

/** 本地库附件（图片/台本/字幕）一行。 */
@Entity(tableName = "local_extra", indices = [Index("folderPath")])
data class LocalExtraRow(
    @PrimaryKey val uri: String,
    val folderPath: String,
    val kind: String,
    val json: String,
) {
    fun toExtra(): Extra? = runCatching { AppJson.decodeFromString<Extra>(json) }.getOrNull()
    companion object {
        fun of(e: Extra) = LocalExtraRow(e.uri, e.folderPath, e.kind.name, AppJson.encodeToString(e))
    }
}

/** 网页站点列表缓存的键行：一个站点+查询+页签一份，[page] 为已加载到的页数。 */
@Entity(tableName = "site_list_key", indices = [Index("updatedAt")])
data class SiteListKeyRow(
    @PrimaryKey val cacheKey: String,
    val site: String,
    val queryKey: String,
    val tabKey: String,
    val page: Int,
    val hasNext: Boolean,
    val updatedAt: Long,
)

/** 网页站点列表缓存条目行，按 [pos] 保持列表顺序。 */
@Entity(tableName = "site_list", primaryKeys = ["cacheKey", "pos"])
data class SiteListRow(val cacheKey: String, val pos: Int, val json: String) {
    fun toPost(): SitePost? = runCatching { AppJson.decodeFromString<SitePost>(json) }.getOrNull()
}

@Dao
interface LocalDao {
    @Query("SELECT * FROM local_track")
    suspend fun tracks(): List<LocalTrackRow>

    @Query("SELECT * FROM local_extra")
    suspend fun extras(): List<LocalExtraRow>

    @Query("SELECT COUNT(*) FROM local_track")
    suspend fun trackCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putTracks(rows: List<LocalTrackRow>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putExtras(rows: List<LocalExtraRow>)

    @Query("DELETE FROM local_track WHERE uri IN (:uris)")
    suspend fun deleteTracks(uris: List<String>)

    @Query("DELETE FROM local_extra WHERE uri IN (:uris)")
    suspend fun deleteExtras(uris: List<String>)
}

@Dao
interface SiteListDao {
    @Query("SELECT * FROM site_list_key WHERE cacheKey = :key")
    suspend fun key(key: String): SiteListKeyRow?

    @Query("SELECT * FROM site_list WHERE cacheKey = :key ORDER BY pos")
    suspend fun rows(key: String): List<SiteListRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putKey(row: SiteListKeyRow)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putRows(rows: List<SiteListRow>)

    @Query("DELETE FROM site_list WHERE cacheKey = :key")
    suspend fun clearRows(key: String)

    @Query("DELETE FROM site_list_key WHERE updatedAt < :before")
    suspend fun pruneKeys(before: Long)

    @Query("DELETE FROM site_list WHERE cacheKey NOT IN (SELECT cacheKey FROM site_list_key)")
    suspend fun pruneOrphanRows()

    @Query("SELECT cacheKey FROM site_list_key ORDER BY updatedAt DESC LIMIT -1 OFFSET :keep")
    suspend fun overflowKeys(keep: Int): List<String>

    @Query("DELETE FROM site_list_key WHERE cacheKey IN (:keys)")
    suspend fun deleteKeys(keys: List<String>)
}

/** 站点列表缓存的纯逻辑：键、有效期与修剪阈值，单测直接覆盖。 */
object SiteCachePolicy {
    /** 缓存新鲜期：期内先显示缓存不发请求；过期显示缓存同时后台刷新。 */
    const val FRESH_MS = 30 * 60 * 1000L
    /** 超过一周没用的列表缓存删掉。 */
    const val MAX_AGE_MS = 7 * 24 * 60 * 60 * 1000L
    /** 最多保留的列表份数（站点×查询×页签），超出按最久未更新删。 */
    const val MAX_KEYS = 120

    fun queryKey(query: SiteQuery): String = when (query) {
        SiteQuery.Home -> "home"
        is SiteQuery.Search -> "search:${query.text.trim()}"
        is SiteQuery.Term -> "term:${query.path}"
    }

    fun cacheKey(site: String, query: SiteQuery, tabKey: String): String =
        "$site|${queryKey(query)}|$tabKey"

    fun isFresh(updatedAt: Long, now: Long): Boolean = now - updatedAt in 0..FRESH_MS
}

/** 一份已缓存的站点列表。 */
data class CachedSiteList(val items: List<SitePost>, val page: Int, val hasNext: Boolean, val updatedAt: Long)

/** 站点列表缓存接口：生产走 Room，单测可注入假实现。 */
interface SiteListCache {
    suspend fun load(cacheKey: String): CachedSiteList?
    suspend fun save(cacheKey: String, site: String, query: SiteQuery, tabKey: String, items: List<SitePost>, page: Int, hasNext: Boolean)
}

/** Room 实现：整份列表事务替换；保存时顺带修剪过期与超量缓存。 */
class RoomSiteListCache(private val db: OnlineDb) : SiteListCache {
    override suspend fun load(cacheKey: String): CachedSiteList? {
        val dao = db.siteListDao()
        val key = dao.key(cacheKey) ?: return null
        val items = dao.rows(cacheKey).mapNotNull { it.toPost() }
            .filter { it.key.isNotBlank() && it.url.isNotBlank() }
        if (items.isEmpty()) return null
        return CachedSiteList(items, key.page, key.hasNext, key.updatedAt)
    }

    override suspend fun save(
        cacheKey: String, site: String, query: SiteQuery, tabKey: String,
        items: List<SitePost>, page: Int, hasNext: Boolean,
    ) {
        val dao = db.siteListDao()
        val now = System.currentTimeMillis()
        db.withTransaction {
            dao.clearRows(cacheKey)
            dao.putRows(items.distinctBy { it.key }.mapIndexed { i, post ->
                SiteListRow(cacheKey, i, AppJson.encodeToString(post))
            })
            dao.putKey(SiteListKeyRow(cacheKey, site, SiteCachePolicy.queryKey(query), tabKey, page, hasNext, now))
            dao.pruneKeys(now - SiteCachePolicy.MAX_AGE_MS)
            val overflow = dao.overflowKeys(SiteCachePolicy.MAX_KEYS)
            if (overflow.isNotEmpty()) dao.deleteKeys(overflow)
            dao.pruneOrphanRows()
        }
    }
}

/** v2→v3：只加本地库与站点列表缓存新表，收藏/历史/资料等旧表原样保留。 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `local_track` (`uri` TEXT NOT NULL, `folderPath` TEXT NOT NULL, `workKey` TEXT NOT NULL, `size` INTEGER NOT NULL, `modified` INTEGER NOT NULL, `json` TEXT NOT NULL, PRIMARY KEY(`uri`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_track_workKey` ON `local_track` (`workKey`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_track_folderPath` ON `local_track` (`folderPath`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `local_extra` (`uri` TEXT NOT NULL, `folderPath` TEXT NOT NULL, `kind` TEXT NOT NULL, `json` TEXT NOT NULL, PRIMARY KEY(`uri`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_extra_folderPath` ON `local_extra` (`folderPath`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `site_list_key` (`cacheKey` TEXT NOT NULL, `site` TEXT NOT NULL, `queryKey` TEXT NOT NULL, `tabKey` TEXT NOT NULL, `page` INTEGER NOT NULL, `hasNext` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`cacheKey`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_site_list_key_updatedAt` ON `site_list_key` (`updatedAt`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `site_list` (`cacheKey` TEXT NOT NULL, `pos` INTEGER NOT NULL, `json` TEXT NOT NULL, PRIMARY KEY(`cacheKey`, `pos`))")
    }
}

/** v3→v4：站点架子加 progress 列，进度档位重启不丢；旧行该列为 null。 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `site_shelf` ADD COLUMN `progress` TEXT")
    }
}

/** v4→v5：只加系列跨站查找结果新表，旧表原样保留。 */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `series_lookup` (`code` TEXT NOT NULL, `siteKey` TEXT, `siteName` TEXT, `json` TEXT, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`code`))")
    }
}

@Database(
    entities = [WorkRow::class, PageKeyRow::class, SiteShelfRow::class, WorkInfoRow::class, SeriesRow::class,
        LocalTrackRow::class, LocalExtraRow::class, SiteListKeyRow::class, SiteListRow::class,
        SeriesLookupRow::class],
    version = 5,
    exportSchema = true,
)
abstract class OnlineDb : RoomDatabase() {
    abstract fun dao(): OnlineDao
    abstract fun siteShelfDao(): SiteShelfDao
    abstract fun workInfoDao(): WorkInfoDao
    abstract fun localDao(): LocalDao
    abstract fun siteListDao(): SiteListDao
    abstract fun seriesLookupDao(): SeriesLookupDao

    companion object {
        // v2→v3 正式迁移只加新表，不动收藏/历史/资料；更旧版本沿用以往的重建策略
        fun build(context: Context): OnlineDb =
            Room.databaseBuilder(context, OnlineDb::class.java, "online-cache.db")
                .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .fallbackToDestructiveMigrationFrom(true, 1)
                .build()
    }
}

fun WorkRow.decode(): OnlineWork? =
    runCatching { AppJson.decodeFromString<OnlineWorkDto>(json) }.getOrNull()?.toWork()

/**
 * 网络到数据库的搬运：第一页（刷新）替换旧内容，后续页追加；有缓存时不自动刷新。
 * [keep] 过滤掉要屏蔽的作品，但翻页进度按取回的原始条数算。
 */
@OptIn(ExperimentalPagingApi::class)
class OnlineMediator(
    private val db: OnlineDb,
    private val key: String,
    private val keep: (OnlineWork) -> Boolean,
    private val onFirstPage: (List<OnlineWork>) -> Unit,
    private val fetch: suspend (page: Int) -> OnlinePage,
) : RemoteMediator<Int, WorkRow>() {

    // 同一列表的刷新/追加串行执行：发现页同一 pager 可能被多处收集，
    // 并发 APPEND 会重复取同一页、并发 REFRESH+APPEND 会互相清表/写进度，表现为作品消失。
    private val loadMutex = Mutex()

    override suspend fun initialize(): InitializeAction {
        // 有缓存就不自动刷新：点进作品再返回时整表替换会让作品换列。
        // 刷新只由下拉刷新、黑白名单变更、换站点触发（那些路径会删掉 page_key）。
        // 但进度在、内容空（刷新中途失败/旧数据残留）时必须重取，否则列表永远是空的。
        val cached = db.dao().pageKey(key) != null && db.dao().countWorks(key) > 0
        DebugLog.log("online") { "列表初始化 key=$key 有缓存=$cached" }
        return if (cached) {
            InitializeAction.SKIP_INITIAL_REFRESH
        } else {
            InitializeAction.LAUNCH_INITIAL_REFRESH
        }
    }

    override suspend fun load(loadType: LoadType, state: PagingState<Int, WorkRow>): MediatorResult =
        loadMutex.withLock { loadLocked(loadType, state) }

    private suspend fun loadLocked(loadType: LoadType, state: PagingState<Int, WorkRow>): MediatorResult {
        val dao = db.dao()
        val row = dao.pageKey(key)
        var page = when (loadType) {
            LoadType.REFRESH -> 1
            LoadType.PREPEND -> return MediatorResult.Success(endOfPaginationReached = true)
            LoadType.APPEND -> when {
                row == null -> 1
                row.end -> return MediatorResult.Success(endOfPaginationReached = true)
                else -> row.nextPage
            }
        }
        val first = page == 1
        return try {
            var fetched = if (first) 0 else row?.fetched ?: 0
            var fetchedNow = 0
            var total = 0
            var end = false
            val kept = ArrayList<OnlineWork>()
            // 一页被屏蔽/与已缓存重复太多时接着取下一页：排序动态变化（热门/销量/评分）
            // 会让相邻页重叠，重复行插入时被忽略，只补一页会让列表越滑越短、看起来作品消失。
            var tries = 0
            do {
                val result = withContext(Dispatchers.IO) { fetch(page) }
                total = result.total
                fetched += result.works.size
                fetchedNow += result.works.size
                kept += result.works.filter(keep).distinctBy { it.id }
                end = result.works.isEmpty() || fetched >= total
                page++
                tries++
            } while (kept.size < 20 && !end && tries < 5)
            var inserted = 0
            db.withTransaction {
                if (first) dao.clearWorks(key)
                val base = if (first) 0 else dao.lastPos(key) + 1
                inserted = dao.insertWorks(
                    kept.mapIndexed { i, w -> WorkRow(key, w.id, base + i, AppJson.encodeToString(OnlineWorkDto.fromWork(w))) },
                ).count { it != -1L }
                dao.putKey(PageKeyRow(key, page, fetched, total, System.currentTimeMillis(), end))
            }
            DebugLog.log("online") {
                "列表${if (first) "刷新" else "追加"} key=$key 本次取回=$fetchedNow 保留=${kept.size} " +
                    "实际插入=$inserted 重复忽略=${kept.size - inserted} 累计取回=$fetched 总数=$total 到底=$end"
            }
            if (first) onFirstPage(kept)
            MediatorResult.Success(endOfPaginationReached = end)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DebugLog.log("online", "E") { "列表加载失败 key=$key ${e.javaClass.simpleName}: ${e.message}" }
            MediatorResult.Error(e)
        }
    }
}
