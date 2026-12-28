package com.nlhaiuy.asplayer.data

import android.content.Context
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.nlhaiuy.asplayer.diagnostics.DebugLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 播放状态三表（冷启动治本）：曲目进度 / 已听 / 作品最近播放。
 * 旧实现是三份 Preferences DataStore，每首听过的曲目一条、启动整文件
 * 解析、每次存进度整文件重写，随使用时长拖慢冷启动。现在独立 Room 库
 * 逐行读写：启动不解析、存进度只写一行，增长不进启动路径。
 * 独立库文件不碰 OnlineDb 版本与 schema。
 */
@Entity(tableName = "position")
data class PositionRow(@PrimaryKey val uri: String, val ms: Long)

@Entity(tableName = "finished")
data class FinishedRow(@PrimaryKey val uri: String)

@Entity(tableName = "played")
data class PlayedRow(@PrimaryKey val workKey: String, val at: Long)

@Dao
interface PlaybackStateDao {
    @Query("SELECT * FROM position")
    suspend fun positions(): List<PositionRow>

    @Query("SELECT * FROM finished")
    suspend fun finished(): List<FinishedRow>

    @Query("SELECT * FROM played")
    suspend fun played(): List<PlayedRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putPositions(rows: List<PositionRow>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putFinished(rows: List<FinishedRow>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putPlayed(rows: List<PlayedRow>)

    @Query("DELETE FROM finished WHERE uri = :uri")
    suspend fun deleteFinished(uri: String)

    @Query("DELETE FROM position")
    suspend fun clearPositions()

    @Query("DELETE FROM finished")
    suspend fun clearFinished()

    @Query("DELETE FROM played")
    suspend fun clearPlayed()

    @Query("DELETE FROM position WHERE uri IN (:uris)")
    suspend fun deletePositions(uris: List<String>)

    @Query("DELETE FROM finished WHERE uri IN (:uris)")
    suspend fun deleteFinishedList(uris: List<String>)

    @Query("DELETE FROM played WHERE workKey IN (:keys)")
    suspend fun deletePlayed(keys: List<String>)
}

@Database(
    entities = [PositionRow::class, FinishedRow::class, PlayedRow::class],
    version = 1,
    exportSchema = true,
)
abstract class PlaybackStateDb : RoomDatabase() {
    abstract fun dao(): PlaybackStateDao

    companion object {
        fun build(context: Context): PlaybackStateDb =
            Room.databaseBuilder(context, PlaybackStateDb::class.java, "playback-state.db")
                .setDriver(AndroidSQLiteDriver())
                // 进度类数据不关键：schema 变化直接重建，不写迁移
                .fallbackToDestructiveMigration(true)
                .build()
    }
}

/**
 * 播放状态的单一数据源：内存镜像供同步读（界面勾选/起播位置），
 * 写先进镜像再串行逐行落 Room。载入在后台 IO 完成，不挡启动屏
 * 与首帧；载入前的写排队，载入后
 * 按提交顺序套到真值上，不丢、不以空镜像覆盖。载入前的读是空值，
 * 恢复/起播等不能拿空值当真值的路径先 [awaitLoaded]。
 */
class PlaybackStateStore(
    context: Context,
    private val cleanupLegacyFiles: () -> Unit = {},
) {
    data class State(
        val positions: Map<String, Long> = emptyMap(),
        val finished: Set<String> = emptySet(),
        val played: Map<String, Long> = emptyMap(),
        val loaded: Boolean = false,
    )

    /** 写操作：镜像套用与落盘共用同一份语义（纯逻辑，单测覆盖）。 */
    sealed interface Op {
        data class SavePosition(val uri: String, val ms: Long) : Op
        data class MarkFinished(val uri: String) : Op
        data class UnmarkFinished(val uri: String) : Op
        data class MarkPlayed(val workKey: String, val at: Long) : Op
        data object ClearAll : Op
        data class PruneStale(val validUris: Set<String>, val validWorkKeys: Set<String>) : Op
    }

    private val app = context.applicationContext
    private val db: PlaybackStateDb by lazy { PlaybackStateDb.build(app) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    val loaded: Boolean get() = _state.value.loaded

    private val lock = Any()
    private val pendingOps = ArrayDeque<Op>()
    private val loadedDeferred = CompletableDeferred<Unit>()
    private val writes = Channel<Op>(Channel.UNLIMITED)

    init {
        // 落盘串行队列：等载入完成才开始逐行写，载入前提交的写排在其后
        scope.launch {
            loadedDeferred.await()
            for (op in writes) {
                runCatching { applyToDb(op) }
                    .onFailure { DebugLog.log("playback-state") { "persist failed ${it.javaClass.simpleName}" } }
            }
        }
        scope.launch { load() }
    }

    suspend fun awaitLoaded() {
        if (!loaded) loadedDeferred.await()
    }

    private suspend fun load() {
        // 一次性载入：进度类数据不关键，失败不重试，以空状态继续，写照常落 Room
        val disk = try {
            loadOnce()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DebugLog.log("playback-state") { "load failed ${e.javaClass.simpleName}: ${e.message}" }
            State()
        }
        val queued = synchronized(lock) {
            var next = disk
            pendingOps.forEach { next = apply(next, it) }
            pendingOps.clear()
            _state.value = next.copy(loaded = true)
            next
        }
        DebugLog.log("playback-state") {
            "loaded positions=${queued.positions.size} finished=${queued.finished.size} played=${queued.played.size}"
        }
        // 旧三份 DataStore 文件及残留直接删，不迁移、不留尾巴
        runCatching { cleanupLegacyFiles() }
        loadedDeferred.complete(Unit)
    }

    private suspend fun loadOnce(): State {
        val dao = db.dao()
        return State(
            positions = dao.positions().associate { it.uri to it.ms },
            finished = dao.finished().map { it.uri }.toSet(),
            played = dao.played().associate { it.workKey to it.at },
        )
    }

    private fun submit(op: Op) {
        // 入队与镜像套用同锁：并发提交顺序即落盘顺序，清历史与存进度不逆序
        synchronized(lock) {
            if (_state.value.loaded) {
                _state.value = apply(_state.value, op)
            } else {
                pendingOps.addLast(op)
            }
            writes.trySend(op)
        }
    }

    private suspend fun applyToDb(op: Op) {
        val dao = db.dao()
        when (op) {
            is Op.SavePosition -> {
                dao.putPositions(listOf(PositionRow(op.uri, op.ms)))
                if (op.ms > 0) dao.deleteFinished(op.uri)
            }
            is Op.MarkFinished -> dao.putFinished(listOf(FinishedRow(op.uri)))
            is Op.UnmarkFinished -> dao.deleteFinished(op.uri)
            is Op.MarkPlayed -> dao.putPlayed(listOf(PlayedRow(op.workKey, op.at)))
            Op.ClearAll -> db.useWriterConnection {
                it.immediateTransaction {
                    dao.clearPositions()
                    dao.clearFinished()
                    dao.clearPlayed()
                }
            }
            is Op.PruneStale -> {
                val stalePositions = dao.positions().map { it.uri }.filter { staleLocal(it, op.validUris) }
                val staleFinished = dao.finished().map { it.uri }.filter { staleLocal(it, op.validUris) }
                val stalePlayed = dao.played().map { it.workKey }.filter { it !in op.validWorkKeys }
                stalePositions.chunked(400).forEach { dao.deletePositions(it) }
                staleFinished.chunked(400).forEach { dao.deleteFinishedList(it) }
                stalePlayed.chunked(400).forEach { dao.deletePlayed(it) }
            }
        }
    }

    // ---- 同步读（镜像）与写入口，语义与旧 Store 三件套逐项一致 ----

    fun position(uri: String): Long = _state.value.positions[uri] ?: 0L
    fun positions(): Map<String, Long> = _state.value.positions
    fun isFinished(uri: String): Boolean = uri in _state.value.finished
    fun finishedSet(): Set<String> = _state.value.finished
    fun playedTimes(): Map<String, Long> = _state.value.played

    /** 存进度：有进度即取消已听标记（听完重听一半不再打勾）。 */
    fun savePosition(uri: String, ms: Long) = submit(Op.SavePosition(uri, ms))
    fun markFinished(uri: String) = submit(Op.MarkFinished(uri))
    fun unmarkFinished(uri: String) = submit(Op.UnmarkFinished(uri))
    fun markPlayed(workKey: String) = submit(Op.MarkPlayed(workKey, System.currentTimeMillis()))
    fun clearAll() = submit(Op.ClearAll)
    fun pruneStale(validUris: Set<String>, validWorkKeys: Set<String>) =
        submit(Op.PruneStale(validUris, validWorkKeys))

    companion object {
        /** 本地文件已不存在才算失效；在线地址不动（旧 pruneStale 同语义）。 */
        internal fun staleLocal(key: String, validUris: Set<String>): Boolean =
            (key.startsWith("file:") || key.startsWith("content:")) && key !in validUris

        /** 写操作套到镜像的纯逻辑：与落盘语义一致，单测直接覆盖。 */
        internal fun apply(state: State, op: Op): State = when (op) {
            is Op.SavePosition -> state.copy(
                positions = state.positions + (op.uri to op.ms),
                finished = if (op.ms > 0) state.finished - op.uri else state.finished,
            )
            is Op.MarkFinished -> state.copy(finished = state.finished + op.uri)
            is Op.UnmarkFinished -> state.copy(finished = state.finished - op.uri)
            is Op.MarkPlayed -> state.copy(played = state.played + (op.workKey to op.at))
            Op.ClearAll -> state.copy(positions = emptyMap(), finished = emptySet(), played = emptyMap())
            is Op.PruneStale -> state.copy(
                positions = state.positions.filterKeys { !staleLocal(it, op.validUris) },
                finished = state.finished.filter { !staleLocal(it, op.validUris) }.toSet(),
                played = state.played.filterKeys { it in op.validWorkKeys },
            )
        }

        /** 旧三份 DataStore 及其残留的相对路径（filesDir 下），启动时全删。 */
        internal fun legacyResidualPaths(): List<String> =
            listOf("positions", "finished", "played").flatMap { name ->
                listOf(
                    "datastore/$name.preferences_pb",
                    "datastore/$name.preferences_pb.bak",
                    "shared_prefs/$name.xml",
                    "shared_prefs/$name.xml.bak",
                )
            }
    }
}
