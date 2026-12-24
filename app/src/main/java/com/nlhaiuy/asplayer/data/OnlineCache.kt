package com.nlhaiuy.asplayer.data

import android.content.Context
import com.nlhaiuy.asplayer.diagnostics.DebugLog
import androidx.paging.ExperimentalPagingApi
import androidx.paging.LoadType
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.RemoteMediator
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.immediateTransaction
import androidx.room3.migration.Migration
import androidx.room3.useWriterConnection
import androidx.room3.DaoReturnTypeConverters
import androidx.room3.paging.PagingSourceDaoReturnTypeConverter
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.async.executeSQL
import androidx.sqlite.driver.AndroidSQLiteDriver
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
 * 站内列表一页的条数：发现/播放列表请求都写死 pageSize=20，进度请求同样写死，
 */
internal const val ONLINE_PAGE_SIZE = 20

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
    /** 进度架的收听标记档位（PROGRESS 的 key）；收藏/历史行为 null（旧 Room 库 v4 时期加入，现行库直接存）。 */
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

    /** 一次性读整架：旧无空间行迁移到账号空间时用。 */
    @Query("SELECT * FROM site_shelf WHERE site = :site AND shelf = :shelf ORDER BY pos")
    suspend fun rows(site: String, shelf: String): List<SiteShelfRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rows: List<SiteShelfRow>)

    @Query("DELETE FROM site_shelf WHERE site = :site AND shelf = :shelf")
    suspend fun clear(site: String, shelf: String)

    /** 删某站点全部空间（无空间旧行 + 各账号空间行）的某一架：EMOE 收藏残留清理用。 */
    @Query(
        "DELETE FROM site_shelf WHERE shelf = :shelf AND (site = :site OR site LIKE :site || '|%')"
    )
    suspend fun clearShelfForSite(site: String, shelf: String)
}

@Dao
interface WorkInfoDao {
    @Query("SELECT * FROM work_info WHERE code = :code AND locale = :locale")
    suspend fun get(code: String, locale: String): WorkInfoRow?

    /** 批量读资料行（审计 19）：目录合成一次 IN 查询代替逐 code 查询。 */
    @Query("SELECT * FROM work_info WHERE code IN (:codes)")
    suspend fun getAll(codes: List<String>): List<WorkInfoRow>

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
@DaoReturnTypeConverters(PagingSourceDaoReturnTypeConverter::class)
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

}

/**
 * ASMRONE 成员列表的本地真源四表（进度各档、收藏、播放列表，见 MemberLists.kt）：
 * 作品数据按账号空间存一份，成员关系决定每个列表里有哪些作品及顺序，
 * 列表状态存计数与同步进度，未确认的本地操作单独记行供并发合并与重启恢复。
 * [scope] 是账号数据空间（AccountScope），[listKey] 是 marks|<档位>、fav 或 pl|<列表编号>。
 */
@Entity(tableName = "member_work", primaryKeys = ["scope", "workId"])
data class MemberWorkRow(val scope: String, val workId: Long, val json: String)

@Entity(
    tableName = "member_relation",
    primaryKeys = ["scope", "listKey", "workId"],
    indices = [Index("scope", "listKey", "pos")],
)
data class MemberRelationRow(val scope: String, val listKey: String, val workId: Long, val pos: Double)

@Entity(tableName = "member_state", primaryKeys = ["scope", "listKey"])
data class MemberStateRow(
    val scope: String,
    val listKey: String,
    /** 列表总数（本地真源计数）；null 表示还没从站内或本地变更得知。 */
    val total: Int? = null,
    val nextPage: Int = 1,
    /** 已同步的站内成员条数（分页进度）。 */
    val fetched: Int = 0,
    val end: Boolean = false,
    /** 是否同步过站内成员页；只有本地行/计数时为假，进列表先刷新同步。 */
    val synced: Boolean = false,
    val updatedAt: Long = 0,
)

@Entity(tableName = "member_pending", primaryKeys = ["scope", "listKey", "workId"])
data class MemberPendingRow(
    val scope: String,
    val listKey: String,
    val workId: Long,
    val member: Boolean,
    val baseMember: Boolean,
    val pos: Double?,
    val createdAt: Long,
    val confirmedAt: Long?,
) {
    fun toOp() = MemberOp(listKey, workId, member, baseMember, createdAt, confirmedAt, pos)

    companion object {
        fun of(scope: String, op: MemberOp) = MemberPendingRow(
            scope, op.listKey, op.workId, op.member, op.baseMember, op.pos, op.createdAt, op.confirmedAt,
        )
    }
}

/** 成员列表查询的一行：关系顺序与作品数据联表读出。 */
data class MemberJoinedRow(val workId: Long, val json: String, val pos: Double)

/** 成员计数查询的一行。 */
data class MemberTotalRow(val listKey: String, val total: Int?)

@Dao
interface MemberDao {
    @Query(
        "SELECT r.workId AS workId, w.json AS json, r.pos AS pos FROM member_relation AS r " +
            "JOIN member_work AS w ON w.scope = r.scope AND w.workId = r.workId " +
            "WHERE r.scope = :scope AND r.listKey = :listKey ORDER BY r.pos, r.workId"
    )
    fun worksFlow(scope: String, listKey: String): Flow<List<MemberJoinedRow>>

    @Query("SELECT listKey, total FROM member_state WHERE scope = :scope AND total IS NOT NULL")
    fun totalsFlow(scope: String): Flow<List<MemberTotalRow>>

    @Query("SELECT * FROM member_state WHERE scope = :scope AND listKey = :listKey")
    suspend fun state(scope: String, listKey: String): MemberStateRow?

    @Query("SELECT * FROM member_relation WHERE scope = :scope AND listKey = :listKey ORDER BY pos, workId")
    suspend fun relations(scope: String, listKey: String): List<MemberRelationRow>

    @Query("SELECT * FROM member_pending WHERE scope = :scope AND listKey = :listKey")
    suspend fun ops(scope: String, listKey: String): List<MemberPendingRow>

    @Query("SELECT * FROM member_pending WHERE scope = :scope AND listKey = :listKey AND workId = :workId")
    suspend fun op(scope: String, listKey: String, workId: Long): MemberPendingRow?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putWork(row: MemberWorkRow)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putRelation(row: MemberRelationRow)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putRelations(rows: List<MemberRelationRow>)

    @Query("DELETE FROM member_relation WHERE scope = :scope AND listKey = :listKey AND workId = :workId")
    suspend fun deleteRelation(scope: String, listKey: String, workId: Long)

    @Query("DELETE FROM member_relation WHERE scope = :scope AND listKey = :listKey")
    suspend fun clearRelations(scope: String, listKey: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putState(row: MemberStateRow)

    @Query("DELETE FROM member_state WHERE scope = :scope AND listKey = :listKey")
    suspend fun deleteState(scope: String, listKey: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putOp(row: MemberPendingRow)

    @Query("DELETE FROM member_pending WHERE scope = :scope AND listKey = :listKey AND workId = :workId")
    suspend fun deleteOp(scope: String, listKey: String, workId: Long)

    @Query("DELETE FROM member_pending WHERE scope = :scope AND listKey = :listKey")
    suspend fun deleteOps(scope: String, listKey: String)

    @Query(
        "UPDATE member_pending SET confirmedAt = :at " +
            "WHERE scope = :scope AND listKey = :listKey AND workId = :workId"
    )
    suspend fun confirmOp(scope: String, listKey: String, workId: Long, at: Long)

    // 启动对账只认进程启动前创建的行（审计 9）：界后新产生的乐观操作
    // 云端结果未定，误标确认会破坏失败回滚与本地优先合并语义
    @Query(
        "UPDATE member_pending SET confirmedAt = :at " +
            "WHERE confirmedAt IS NULL AND createdAt < :createdBefore"
    )
    suspend fun reconcilePending(at: Long, createdBefore: Long)

    // 无引用作品行回收（审计 39）：没有任何列表关系、也没有未确认/
    // 已确认操作行引用时才删；操作涉及的行一律保留，回滚/合并还要读它
    @Query(
        "DELETE FROM member_work WHERE NOT EXISTS (" +
            "SELECT 1 FROM member_relation AS r WHERE r.scope = member_work.scope AND r.workId = member_work.workId" +
            ") AND NOT EXISTS (" +
            "SELECT 1 FROM member_pending AS p WHERE p.scope = member_work.scope AND p.workId = member_work.workId" +
            ")"
    )
    suspend fun pruneOrphanWorks()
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
        db.useWriterConnection { it.immediateTransaction {
            dao.clearRows(cacheKey)
            dao.putRows(items.distinctBy { it.key }.mapIndexed { i, post ->
                SiteListRow(cacheKey, i, AppJson.encodeToString(post))
            })
            dao.putKey(SiteListKeyRow(cacheKey, site, SiteCachePolicy.queryKey(query), tabKey, page, hasNext, now))
            dao.pruneKeys(now - SiteCachePolicy.MAX_AGE_MS)
            val overflow = dao.overflowKeys(SiteCachePolicy.MAX_KEYS)
            if (overflow.isNotEmpty()) dao.deleteKeys(overflow)
            dao.pruneOrphanRows()
        } }
    }
}

@Database(
    entities = [WorkRow::class, PageKeyRow::class, SiteShelfRow::class, WorkInfoRow::class, SeriesRow::class,
        LocalTrackRow::class, LocalExtraRow::class, SiteListKeyRow::class, SiteListRow::class,
        SeriesLookupRow::class, MemberWorkRow::class, MemberRelationRow::class,
        MemberStateRow::class, MemberPendingRow::class],
    version = 2,
    exportSchema = true,
)
abstract class OnlineDb : RoomDatabase() {
    abstract fun dao(): OnlineDao
    abstract fun siteShelfDao(): SiteShelfDao
    abstract fun workInfoDao(): WorkInfoDao
    abstract fun localDao(): LocalDao
    abstract fun siteListDao(): SiteListDao
    abstract fun seriesLookupDao(): SeriesLookupDao
    abstract fun memberDao(): MemberDao

    companion object {
        fun build(context: Context): OnlineDb =
            Room.databaseBuilder(context, OnlineDb::class.java, "online-cache.db")
                // Room 3 官方接法：显式给 SQLiteDriver，AndroidSQLiteDriver 走系统 SQLite。
                // 林原确认无旧数据要保留：schema 从 version 1 重新起步，不带 Room 2.x 迁移链，
                // 旧库文件打开时破坏性重建（缓存/架子数据重新拉取）。
                .setDriver(AndroidSQLiteDriver())
                .addMigrations(MIGRATION_1_2)
                // 降级策略（审计 5）：只有降级（装回旧版，库版本高于代码）
                // 才破坏性重建——旧代码读不了新 schema，缓存/成员行重新同步；
                // 升级缺迁移不再静默整库重建，直接报错暴露，逼迁移补齐，
                // 不让未确认操作与本地标记无声消失。1→2 走迁移保留全部数据。
                .fallbackToDestructiveMigrationOnDowngrade(true)
                .build()
    }
}

/** 1→2：新增成员列表真源四表（见 MemberLists.kt），已有表与数据原样保留。 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.executeSQL(
            "CREATE TABLE IF NOT EXISTS `member_work` (`scope` TEXT NOT NULL, " +
                "`workId` INTEGER NOT NULL, `json` TEXT NOT NULL, PRIMARY KEY(`scope`, `workId`))"
        )
        connection.executeSQL(
            "CREATE TABLE IF NOT EXISTS `member_relation` (`scope` TEXT NOT NULL, " +
                "`listKey` TEXT NOT NULL, `workId` INTEGER NOT NULL, `pos` REAL NOT NULL, " +
                "PRIMARY KEY(`scope`, `listKey`, `workId`))"
        )
        connection.executeSQL(
            "CREATE INDEX IF NOT EXISTS `index_member_relation_scope_listKey_pos` " +
                "ON `member_relation` (`scope`, `listKey`, `pos`)"
        )
        connection.executeSQL(
            "CREATE TABLE IF NOT EXISTS `member_state` (`scope` TEXT NOT NULL, " +
                "`listKey` TEXT NOT NULL, `total` INTEGER, `nextPage` INTEGER NOT NULL, " +
                "`fetched` INTEGER NOT NULL, `end` INTEGER NOT NULL, `synced` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`scope`, `listKey`))"
        )
        connection.executeSQL(
            "CREATE TABLE IF NOT EXISTS `member_pending` (`scope` TEXT NOT NULL, " +
                "`listKey` TEXT NOT NULL, `workId` INTEGER NOT NULL, `member` INTEGER NOT NULL, " +
                "`baseMember` INTEGER NOT NULL, `pos` REAL, `createdAt` INTEGER NOT NULL, " +
                "`confirmedAt` INTEGER, PRIMARY KEY(`scope`, `listKey`, `workId`))"
        )
    }
}

fun WorkRow.decode(): OnlineWork? =
    runCatching { AppJson.decodeFromString<OnlineWorkDto>(json) }.getOrNull()?.toWork()

/**
 * 网络到数据库的搬运：第一页（刷新）替换旧内容，后续页追加；有缓存时不自动刷新。
 * 作品全量进缓存（含被黑白名单挡住的）：过滤是本地查询条件，规则变化时
 * 界面原地重新过滤，不重取网络。[visible] 只用来判断可见条数够不够一页、
 * 要不要接着取下一页，以及第一页给快捷卡片选封面。
 * 刷新语义对齐官方 PullToRefresh：旧内容保留到新第一页取回，
 * 在同一事务里原子替换，失败保留旧内容。
 */
@OptIn(ExperimentalPagingApi::class)
class OnlineMediator(
    private val db: OnlineDb,
    private val key: String,
    private val visible: (OnlineWork) -> Boolean,
    private val onFirstPage: (List<OnlineWork>) -> Unit,
    private val fetch: suspend (page: Int) -> OnlinePage,
) : RemoteMediator<Int, WorkRow>() {

    // 同一列表的刷新/追加串行执行：发现页同一 pager 可能被多处收集，
    // 并发 APPEND 会重复取同一页、并发 REFRESH+APPEND 会互相清表/写进度，表现为作品消失。
    private val loadMutex = Mutex()

    override suspend fun initialize(): InitializeAction {
        // 有缓存就不自动刷新：点进作品再返回时整表替换会让作品换列。
        // 刷新只由下拉刷新触发（LazyPagingItems.refresh）。
        // 但进度在、总数不为零、内容空（刷新中途失败/旧数据残留）时必须重取，
        // 否则列表永远是空的；总数为零是真空列表（本地移除了最后一条也算），
        // 不为它发网络刷新，空状态直接显示。
        val row = db.dao().pageKey(key)
        val cached = row != null && (db.dao().countWorks(key) > 0 || row.total == 0)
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
            var visibleCount = 0
            // 一页被屏蔽/与已缓存重复太多时接着取下一页：排序动态变化（热门/销量/评分）
            // 会让相邻页重叠，重复行插入时被忽略，只补一页会让列表越滑越短、看起来作品消失。
            var tries = 0
            do {
                val result = withContext(Dispatchers.IO) { fetch(page) }
                total = result.total
                fetched += result.works.size
                fetchedNow += result.works.size
                val pageWorks = result.works.distinctBy { it.id }
                kept += pageWorks
                visibleCount += pageWorks.count(visible)
                end = result.works.isEmpty() || fetched >= total
                page++
                tries++
            } while (visibleCount < ONLINE_PAGE_SIZE && !end && tries < 5)
            var inserted = 0
            db.useWriterConnection { it.immediateTransaction {
                if (first) dao.clearWorks(key)
                val base = if (first) 0 else dao.lastPos(key) + 1
                inserted = dao.insertWorks(
                    kept.mapIndexed { i, w -> WorkRow(key, w.id, base + i, AppJson.encodeToString(OnlineWorkDto.fromWork(w))) },
                ).count { it != -1L }
                dao.putKey(PageKeyRow(key, page, fetched, total, System.currentTimeMillis(), end))
            } }
            DebugLog.log("online") {
                "列表${if (first) "刷新" else "追加"} key=$key 本次取回=$fetchedNow 保留=${kept.size} " +
                    "实际插入=$inserted 重复忽略=${kept.size - inserted} 累计取回=$fetched 总数=$total 到底=$end"
            }
            if (first) onFirstPage(kept.filter(visible))
            MediatorResult.Success(endOfPaginationReached = end)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DebugLog.log("online", "E") { "列表加载失败 key=$key ${e.javaClass.simpleName}: ${e.message}" }
            MediatorResult.Error(e)
        }
    }
}
