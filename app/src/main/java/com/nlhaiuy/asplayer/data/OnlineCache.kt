package com.nlhaiuy.asplayer.data

import android.content.Context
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
import com.nlhaiuy.asplayer.core.Json
import com.nlhaiuy.asplayer.core.OnlinePage
import com.nlhaiuy.asplayer.core.OnlineWork
import com.nlhaiuy.asplayer.core.obj
import com.nlhaiuy.asplayer.core.toMap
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

@Dao
interface OnlineDao {
    @Query("SELECT * FROM work WHERE queryKey = :key ORDER BY pos")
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

@Database(entities = [WorkRow::class, PageKeyRow::class], version = 1, exportSchema = false)
abstract class OnlineDb : RoomDatabase() {
    abstract fun dao(): OnlineDao

    companion object {
        // 只是缓存，结构变了直接重建，不写迁移
        fun build(context: Context): OnlineDb =
            Room.databaseBuilder(context, OnlineDb::class.java, "online-cache.db").fallbackToDestructiveMigration(true).build()
    }
}

fun WorkRow.decode(): OnlineWork? = runCatching { Json.parse(json).obj()?.let(OnlineWork::fromMap) }.getOrNull()

/**
 * 网络到数据库的搬运：第一页（刷新）替换旧内容，后续页追加；缓存没过期时启动不刷新。
 * [keep] 过滤掉要屏蔽的作品，但翻页进度按取回的原始条数算。
 */
@OptIn(ExperimentalPagingApi::class)
class OnlineMediator(
    private val db: OnlineDb,
    private val key: String,
    private val ttlMs: Long,
    private val keep: (OnlineWork) -> Boolean,
    private val onFirstPage: (List<OnlineWork>) -> Unit,
    private val fetch: suspend (page: Int) -> OnlinePage,
) : RemoteMediator<Int, WorkRow>() {

    override suspend fun initialize(): InitializeAction {
        val row = db.dao().pageKey(key)
        return if (row != null && System.currentTimeMillis() - row.updatedAt < ttlMs) {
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
                kept += result.works.filter(keep)
                end = result.works.isEmpty() || fetched >= total
                page++
                tries++
            } while (kept.isEmpty() && !end && tries < 5)
            db.withTransaction {
                if (first) dao.clearWorks(key)
                val base = if (first) 0 else dao.lastPos(key) + 1
                dao.insertWorks(kept.mapIndexed { i, w -> WorkRow(key, w.id, base + i, Json.write(w.toMap())) })
                dao.putKey(PageKeyRow(key, page, fetched, total, System.currentTimeMillis(), end))
            }
            if (first) onFirstPage(kept)
            MediatorResult.Success(endOfPaginationReached = end)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            MediatorResult.Error(e)
        }
    }
}
