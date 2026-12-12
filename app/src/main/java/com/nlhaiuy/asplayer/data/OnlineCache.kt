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
import kotlinx.coroutines.withContext

/**
 * asmr.one 作品列表的本地缓存（Room）：一个“查询键”对应一份已加载的列表，按加载顺序保存。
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
) {
    fun toPost() = SitePost(postKey, url, title, date, code, cv, circle, cover, adult)

    companion object {
        fun of(site: String, shelf: String, pos: Int, p: SitePost) =
            SiteShelfRow(site, shelf, p.key, pos, p.url, p.title, p.date, p.code, p.cv, p.circle, p.cover, p.adult)
    }
}

/** DLsite 作品资料缓存一行；[json] 为空表示查不到（missing 标记，[updatedAt] 为标记时间）。 */
@Entity(tableName = "work_info", primaryKeys = ["code", "locale"])
data class WorkInfoRow(val code: String, val locale: String, val json: String?, val updatedAt: Long)

/** DLsite 系列作品列表缓存（原始 product.json，[updatedAt] 判断一天有效期）。 */
@Entity(tableName = "series_cache", primaryKeys = ["titleId", "locale"])
data class SeriesRow(val titleId: String, val locale: String, val json: String, val updatedAt: Long)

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
    // 否则网格出现重复 key 直接闪退，且只在进 asmr.one 时触发
    @Query(
        "SELECT * FROM work WHERE queryKey = :key AND pos IN " +
            "(SELECT MIN(pos) FROM work WHERE queryKey = :key GROUP BY workId) ORDER BY pos"
    )
    fun pagingSource(key: String): PagingSource<Int, WorkRow>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertWorks(rows: List<WorkRow>)

    @Query("SELECT COALESCE(MAX(pos), -1) FROM work WHERE queryKey = :key")
    suspend fun lastPos(key: String): Int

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

@Database(
    entities = [WorkRow::class, PageKeyRow::class, SiteShelfRow::class, WorkInfoRow::class, SeriesRow::class],
    version = 2,
    exportSchema = true,
)
abstract class OnlineDb : RoomDatabase() {
    abstract fun dao(): OnlineDao
    abstract fun siteShelfDao(): SiteShelfDao
    abstract fun workInfoDao(): WorkInfoDao

    companion object {
        // 列表只是缓存，结构变了直接重建；收藏/历史与作品资料重建后从旧 DataStore/文件导入，不丢数据
        fun build(context: Context): OnlineDb =
            Room.databaseBuilder(context, OnlineDb::class.java, "online-cache.db").fallbackToDestructiveMigration(true).build()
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

    override suspend fun initialize(): InitializeAction {
        // 有缓存就不自动刷新：点进作品再返回时整表替换会让作品换列。
        // 刷新只由下拉刷新、黑白名单变更、换站点触发（那些路径会删掉 page_key）。
        val cached = db.dao().pageKey(key) != null
        DebugLog.log("online") { "列表初始化 key=$key 有缓存=$cached" }
        return if (cached) {
            InitializeAction.SKIP_INITIAL_REFRESH
        } else {
            InitializeAction.LAUNCH_INITIAL_REFRESH
        }
    }

    override suspend fun load(loadType: LoadType, state: PagingState<Int, WorkRow>): MediatorResult {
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
            var total = 0
            var end = false
            val kept = ArrayList<OnlineWork>()
            // 一页全被屏蔽时接着取下一页，免得列表看起来到头了
            var tries = 0
            do {
                val result = withContext(Dispatchers.IO) { fetch(page) }
                total = result.total
                fetched += result.works.size
                kept += result.works.filter(keep).distinctBy { it.id }
                end = result.works.isEmpty() || fetched >= total
                page++
                tries++
            } while (kept.isEmpty() && !end && tries < 5)
            db.withTransaction {
                if (first) dao.clearWorks(key)
                val base = if (first) 0 else dao.lastPos(key) + 1
                dao.insertWorks(kept.mapIndexed { i, w -> WorkRow(key, w.id, base + i, AppJson.encodeToString(OnlineWorkDto.fromWork(w))) })
                dao.putKey(PageKeyRow(key, page, fetched, total, System.currentTimeMillis(), end))
            }
            DebugLog.log("online") {
                "列表${if (first) "刷新" else "追加"} key=$key 取回=$fetched 保留=${kept.size} " +
                    "过滤=${fetched - kept.size} 总数=$total 到底=$end"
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
