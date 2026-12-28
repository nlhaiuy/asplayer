package com.nlhaiuy.asplayer.data

import android.app.Application
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.nlhaiuy.asplayer.core.AppliedSubtitleSource
import com.nlhaiuy.asplayer.core.Json
import com.nlhaiuy.asplayer.core.OnlineSubRules
import com.nlhaiuy.asplayer.core.SubpackChoice
import com.nlhaiuy.asplayer.core.SubpackRules
import com.nlhaiuy.asplayer.core.SubtitleSelection
import com.nlhaiuy.asplayer.core.Track
import com.nlhaiuy.asplayer.core.list
import com.nlhaiuy.asplayer.core.long
import com.nlhaiuy.asplayer.core.obj
import com.nlhaiuy.asplayer.core.str
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import com.nlhaiuy.asplayer.R

/** 已导入的一个字幕包。[bytes] 为该包字幕文件占用（与他包共享的文件在各包都计）。 */
data class SubpackInfo(
    val id: Long,
    val name: String,
    val works: Int,
    val importedAt: Long,
    val bytes: Long = 0L,
    /** 该包字幕条目数（明细表文件列，refresh 时 JOIN 计数）。 */
    val files: Int = 0,
)

/** 导入失败/丢弃的逐项明细：条目路径与原因分类，明细表在对应包行下展开。 */
data class SubpackFailure(
    val name: String,
    val reason: String,
)

/**
 * 最近一次导入的逐包结果（明细表计数与失败明细）；[error] 非空为整包失败，计数无效。
 * 结果持久化到 filesDir（见 SubpackRepository.lastImportFile），重启后明细表仍能看到
 * 上次导入的失败项，不只活在内存里。[failures] 逐项有上限（计数仍精确），
 * 超出部分由界面按计数差提示未列出项数。
 */
data class SubpackImportRow(
    val name: String,
    val works: Int = 0,
    val files: Int = 0,
    val dropped: Int = 0,
    val encrypted: Int = 0,
    val failed: Int = 0,
    val unchanged: Int = 0,
    val error: String? = null,
    val failures: List<SubpackFailure> = emptyList(),
)

/** 最近一次导入结果的 JSON 编解码（纯函数，单测锁定往返与坏档容错）。 */
internal fun encodeSubpackImportRows(rows: List<SubpackImportRow>): String =
    Json.write(rows.map { row ->
        mapOf(
            "name" to row.name,
            "works" to row.works,
            "files" to row.files,
            "dropped" to row.dropped,
            "encrypted" to row.encrypted,
            "failed" to row.failed,
            "unchanged" to row.unchanged,
            "error" to row.error,
            "failures" to row.failures.map { mapOf("name" to it.name, "reason" to it.reason) },
        )
    })

internal fun decodeSubpackImportRows(text: String): List<SubpackImportRow> =
    Json.parse(text).list().mapNotNull { item ->
        val row = item.obj() ?: return@mapNotNull null
        val name = row.str("name") ?: return@mapNotNull null
        SubpackImportRow(
            name = name,
            works = row.long("works").toInt(),
            files = row.long("files").toInt(),
            dropped = row.long("dropped").toInt(),
            encrypted = row.long("encrypted").toInt(),
            failed = row.long("failed").toInt(),
            unchanged = row.long("unchanged").toInt(),
            error = row.str("error"),
            failures = row["failures"].list().mapNotNull { f ->
                val failure = f.obj() ?: return@mapNotNull null
                val failureName = failure.str("name") ?: return@mapNotNull null
                SubpackFailure(failureName, failure.str("reason").orEmpty())
            },
        )
    }

/** 字幕包状态：包列表、总部数、总占用、已导入编号集、导入进度与最近一次结果。 */
data class SubpackState(
    /** 冷启动首份状态是否已读到：false 时界面显示加载中，不与「未导入」混淆。 */
    val loaded: Boolean = false,
    val packs: List<SubpackInfo> = emptyList(),
    val totalWorks: Int = 0,
    val totalBytes: Long = 0L,
    val codes: Set<String> = emptySet(),
    val importing: String? = null,
    val message: String? = null,
    /** 最近一次导入逐包结果，明细表与包列表按包名合并显示。 */
    val lastImport: List<SubpackImportRow> = emptyList(),
)

/** 在线字幕源状态：索引（版本/更新时间/AI 与人工唯一部数）、已缓存部数与占用、刷新与下载进度。 */
data class OnlineSubState(
    /** 索引缓存是否已读过：false 时设置页显示加载中，不与「未拉到索引」混淆。 */
    val loaded: Boolean = false,
    val enabled: Boolean = true,
    val version: String = "",
    /** 索引在服务器上的更新时间（ISO 文本，设置页原样显示日期部分）。 */
    val updatedAt: String = "",
    val checkedAt: Long = 0L,
    val aiWorks: Int = 0,
    val manualWorks: Int = 0,
    /** 索引里全部作品编号（AI+人工去重）；开关关时界面不计入徽标/筛选。 */
    val codes: Set<String> = emptySet(),
    val cachedWorks: Int = 0,
    val cachedBytes: Long = 0L,
    val refreshing: Boolean = false,
    /** 正在下载的 "编号|kind" 集合（字幕菜单显示下载中）。 */
    val downloading: Set<String> = emptySet(),
    /** 最近一次索引刷新失败原因（手动刷新时显示；后台刷新失败不打扰）。 */
    val lastError: String? = null,
)

/**
 * 字幕来源仓库：本地字幕包导入与在线字幕源共用一套存储。
 * 本地包导入 zip/rar/7z（含分卷、包中包递归），按作品编号建索引；
 * 在线源按索引按需下载单部 zip，走同一解析/落盘，存为在线人工/在线AI
 * 两个来源包（packs.kind 区分），之后离线可用。字幕文本落
 * filesDir/subpacks/<编号>/，索引在 SQLite（包与条目两表），同一作品
 * 多来源并存、文件内容去重共享、删除按引用计数。增量导入按内容哈希
 * 跳过未变的内层包与字幕文件。播放优先级：手动 > 站内 > 在线人工 >
 * 本地包 > 在线AI（手动/站内由播放层先判，这里管其余三档）。
 * 在线索引原文存 filesDir 文件（约 300KB，整份替换，不进 DataStore），
 * ETag/检查时间存同目录 meta 文件；开关在 Settings。
 *
 * 并发与一致性设计（审计 1/2/4）：
 * - 落盘文件内容寻址（见 SubpackRules.storageName），同内容共享、
 *   异内容异路径，永不原地覆写共享文件；写入走临时文件+改名，
 *   读者只见完整文件。
 * - 导入/下载先写暂存区：条目行挂临时负 packId（packs 无此行，
 *   列表/徽标/查找的 JOIN 看不见半成品），全部完成才在一个事务里
 *   发布（本地插入包行改挂条目；在线删旧行改挂新行）。失败/被杀
 *   只留暂存行与孤儿文件，启动回收清掉。
 * - 删包/清缓存/导入/下载的落盘段由仓库级 [mutationLock] 串行化
 *   关键段（目标路径判定+预留、批量落库、删行事务、删文件前引用
 *   复查），长耗时段（解压、网络、写文件本体）在锁外；进行中会话
 *   预留的路径删文件时一律保留，行落库后由引用计数接管保护。
 *   结果确定：删除与导入并发时文件要么被引用保留、要么在导入
 *   失败回滚/启动回收时清掉，不产生孤儿行、不写进已删包。
 * - 清在线缓存递增代次：清缓存前开始的下载落盘时发现代次变化
 *   即中止回滚，不把已清缓存重新填回去。
 */
class SubpackRepository(
    private val app: Application,
    private val scope: CoroutineScope,
    private val settings: SettingsRepository,
    private val http: Http,
) {
    private val root = File(app.filesDir, "subpacks")
    private val dbHelper = object : SQLiteOpenHelper(app, "subpacks.db", null, 4) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE packs(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, works INTEGER, importedAt INTEGER, bytes INTEGER, kind TEXT DEFAULT 'local')",
            )
            db.execSQL(
                "CREATE TABLE subs(code TEXT, name TEXT, path TEXT, packId INTEGER, hash TEXT, src TEXT, size INTEGER, " +
                    "PRIMARY KEY(code, name, packId))",
            )
            db.execSQL("CREATE INDEX subs_code ON subs(code)")
            db.execSQL("CREATE INDEX subs_src ON subs(src)")
            db.execSQL("CREATE INDEX subs_path ON subs(path)")
        }

        private fun hasColumn(db: SQLiteDatabase, table: String, column: String): Boolean =
            db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
                val nameIndex = cursor.getColumnIndex("name")
                generateSequence { if (cursor.moveToNext()) cursor.getString(nameIndex) else null }
                    .any { it == column }
            }

        override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
            if (old < 2) {
                // v1 单源：主键 (code,name) 改 (code,name,packId) 支持多源并存，
                // 加内容哈希与内层包哈希列（增量导入）；旧行哈希为空，照常可用，
                // 再次导入时按新行补齐。已落盘文件不动。
                db.execSQL(
                    "CREATE TABLE subs2(code TEXT, name TEXT, path TEXT, packId INTEGER, hash TEXT, src TEXT, " +
                        "PRIMARY KEY(code, name, packId))",
                )
                db.execSQL(
                    "INSERT OR IGNORE INTO subs2(code, name, path, packId, hash, src) " +
                        "SELECT code, name, path, packId, '', '' FROM subs",
                )
                db.execSQL("DROP TABLE subs")
                db.execSQL("ALTER TABLE subs2 RENAME TO subs")
                db.execSQL("CREATE INDEX subs_code ON subs(code)")
                db.execSQL("CREATE INDEX subs_src ON subs(src)")
            }
            // 加列前查列是否存在：降级保留数据（见 onDowngrade）后
            // 再升级会重跑本段，无守卫会 duplicate column 崩溃
            if (old < 4 && !hasColumn(db, "packs", "kind")) {
                // v4 来源类别：本地包与在线人工/在线AI 共用 packs/subs 两表，
                // kind 区分（旧行全是本地包），占用/删除/徽标按 kind 分开算。
                db.execSQL("ALTER TABLE packs ADD COLUMN kind TEXT DEFAULT 'local'")
            }
            if (old < 3) {
                // v3 占用落库：每行字幕文件大小与每包占用导入时写入，
                // 冷启动只读数字，不再遍历落盘文件算大小。旧行 -1 未知，
                // 升级后后台补算一次（见 refresh），不要求重新导入。
                if (!hasColumn(db, "packs", "bytes")) {
                    db.execSQL("ALTER TABLE packs ADD COLUMN bytes INTEGER DEFAULT -1")
                }
                if (!hasColumn(db, "subs", "size")) {
                    db.execSQL("ALTER TABLE subs ADD COLUMN size INTEGER DEFAULT -1")
                }
            }
        }
        /**
         * 降级（审计 5）：装回旧版不崩溃循环。策略是保留全部数据、
         * 不动表结构——新版多出的列（kind/bytes/size）旧版查询不读、
         * 无害；旧版写回的行新列取默认值。再升级时 onUpgrade 的
         * 加列守卫保证不重复加列。字幕文件本身与版本无关。
         */
        override fun onDowngrade(db: SQLiteDatabase, old: Int, new: Int) = Unit
    }

    private val _state = MutableStateFlow(SubpackState())
    val state: StateFlow<SubpackState> = _state.asStateFlow()

    private val _onlineState = MutableStateFlow(
        OnlineSubState(enabled = settings.current.onlineSubtitles),
    )
    val onlineState: StateFlow<OnlineSubState> = _onlineState.asStateFlow()

    /** 在线索引（内存份）：启动读缓存文件，刷新成功整份替换。 */
    @Volatile
    private var onlineIndex: OnlineSubRules.Index? = null
    @Volatile
    private var indexEtag: String = ""
    @Volatile
    private var indexCheckedAt: Long = 0L

    private val lastImportFile = File(app.filesDir, "subpack-last-import.json")
    private val indexFile = File(app.filesDir, "online-subs-index.json")
    private val indexMetaFile = File(app.filesDir, "online-subs-meta.json")

    /** 在线下载单飞：同作品同 kind 并发只下一次，后来者等同一结果。 */
    private val inflight = ConcurrentHashMap<String, Deferred<Boolean>>()
    /** 下载失败记录（key 同上）：菜单显示原因，冷却期内不自动重试，手动点选强制重试。 */
    private val downloadFailures = ConcurrentHashMap<String, Pair<Long, String>>()
    private val refreshLock = Any()
    private var refreshJob: Deferred<Boolean>? = null

    /**
     * 仓库级互斥：串行化删/导入/下载的落盘关键段（见类注释）。
     * 阻塞管线（解压线程池）也要进关键段，故用 JVM 锁不用协程 Mutex；
     * 只在短段持有，绝不跨解压/网络/等待子任务持有（会与子任务
     * 进关键段死锁）。锁序：batchLock -> mutationLock -> cacheLock，
     * 不反向嵌套。
     */
    private val mutationLock = ReentrantLock()

    /** 进行中会话预留的落盘路径计数（mutationLock 守护）：删文件时保留。 */
    private val reservedPathCounts = mutableMapOf<String, Int>()

    /** 已分配的暂存临时 packId（mutationLock 守护）：并发会话不碰撞。 */
    private val allocatedTempPackIds = mutableSetOf<Long>()

    /** 在线缓存代次：清缓存递增，清前开始的下载落盘时中止。 */
    private val onlineCacheGeneration = AtomicInteger(0)

    /** 启动孤儿回收完成信号：删/导入/下载落盘先等它，避免回收误删进行中文件。 */
    private val startupCleanup = CompletableDeferred<Unit>()

    /** 清在线缓存后旧代次下载的中止信号：不记失败、不冷却，下次照常下载。 */
    private class CacheClearedException(message: String) : Exception(message)

    private val onlineEnabled: Boolean get() = settings.current.onlineSubtitles

    init {
        // WAL：导入批量写与界面读（徽标/详情查询）不互堵。
        dbHelper.setWriteAheadLoggingEnabled(true)
        scope.launch(Dispatchers.IO) {
            // 上次导入若中途被杀，延迟重建的索引可能缺失，启动时补齐。
            createIndexes()
            loadLastImport()
            loadIndexCache()
            refresh()
            // 冷启动治本：孤儿回收（全表+遍历文件）延迟分级到首帧后，
            // 不与首屏抢 IO；删/导入/下载仍等 startupCleanup，语义不变
            delay(STARTUP_CLEANUP_DELAY_MS)
            // 启动孤儿回收（审计 4）：清暂存残留行、旧版半成品包与
            // 无 DB 引用的落盘文件。先发布首份状态不挡冷启动显示，
            // 回收后重新发布；删/导入/下载落盘等回收完成才动存储。
            try {
                cleanupOrphans()
            } catch (_: Exception) {
                // 回收失败不堵死仓库：残留留到下次启动再清，功能照常
            } finally {
                startupCleanup.complete(Unit)
            }
            refresh()
            ensureOnlineFresh()
        }
        scope.launch {
            settings.settings.collect { current ->
                if (_onlineState.value.enabled != current.onlineSubtitles) {
                    _onlineState.update { it.copy(enabled = current.onlineSubtitles) }
                    if (current.onlineSubtitles) ensureOnlineFresh()
                }
            }
        }
    }

    private fun dropIndexes() {
        val db = dbHelper.writableDatabase
        db.execSQL("DROP INDEX IF EXISTS subs_code")
        db.execSQL("DROP INDEX IF EXISTS subs_src")
        db.execSQL("DROP INDEX IF EXISTS subs_path")
    }

    private fun createIndexes() {
        val db = dbHelper.writableDatabase
        db.execSQL("CREATE INDEX IF NOT EXISTS subs_code ON subs(code)")
        db.execSQL("CREATE INDEX IF NOT EXISTS subs_src ON subs(src)")
        // path 索引供删文件前按路径查引用计数；旧库启动时在此补建
        db.execSQL("CREATE INDEX IF NOT EXISTS subs_path ON subs(path)")
    }

    /**
     * 启动孤儿回收（审计 4）：只动 subpacks/ 目录与 subs/packs 两表。
     * 手动字幕记录存的是地址、不拥有文件（指向包内文件时引用在
     * subs 行里），在线索引文件在 filesDir 根不在此目录，都不会误删。
     * 顺序：先删暂存残留行（packId 无对应包行）与旧版半成品包，
     * 再按剩余 DB 引用扫文件，无引用的删（共享文件有引用必保留），
     * 最后清空目录。调用时删/导入/下载被 [startupCleanup] 挡住，
     * 不会与进行中会话竞态。
     */
    private fun cleanupOrphans() {
        val db = dbHelper.writableDatabase
        mutationLock.withLock {
            db.beginTransaction()
            try {
                db.execSQL("DELETE FROM subs WHERE packId NOT IN (SELECT id FROM packs)")
                val halfIds = mutableListOf<Long>()
                db.rawQuery(
                    "SELECT p.id, p.kind, p.works, " +
                        "(SELECT COUNT(*) FROM subs s WHERE s.packId = p.id) FROM packs p",
                    null,
                ).use { c ->
                    while (c.moveToNext()) {
                        if (SubpackRules.isHalfImportedPack(
                                c.getString(1) ?: "local", c.getInt(2), c.getInt(3),
                            )
                        ) {
                            halfIds += c.getLong(0)
                        }
                    }
                }
                for (id in halfIds) {
                    db.delete("subs", "packId = ?", arrayOf(id.toString()))
                    db.delete("packs", "id = ?", arrayOf(id.toString()))
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
        val referenced = mutableSetOf<String>()
        db.rawQuery("SELECT DISTINCT path FROM subs", null).use { c ->
            while (c.moveToNext()) c.getString(0)?.let { referenced += it }
        }
        if (!root.isDirectory) return
        val existing = root.walkTopDown().filter { it.isFile }.map { it.absolutePath }.toList()
        val reserved = mutationLock.withLock { reservedPathCounts.keys.toSet() }
        SubpackRules.deletablePaths(existing, referenced, reserved)
            .forEach { File(it).delete() }
        root.listFiles()?.forEach { dir ->
            if (dir.isDirectory && dir.list().isNullOrEmpty()) dir.delete()
        }
    }

    /**
     * 删候选文件里已无引用且未被预留的那些：分块在锁内复查 DB 引用
     * （path 索引）与预留表后删文件，块间放锁让导入落盘段穿插；
     * 新引用必然先预留路径再落行，复查时要么见预留、要么见行，
     * 不会删掉刚被复用的共享文件。
     */
    private fun deleteUnreferencedFiles(candidates: Collection<String>) {
        val paths = candidates.distinct()
        if (paths.isEmpty()) return
        val db = dbHelper.writableDatabase
        for (chunk in paths.chunked(500)) {
            mutationLock.withLock {
                val referenced = mutableSetOf<String>()
                val placeholders = chunk.joinToString(",") { "?" }
                db.rawQuery(
                    "SELECT DISTINCT path FROM subs WHERE path IN ($placeholders)",
                    chunk.toTypedArray(),
                ).use { c ->
                    while (c.moveToNext()) c.getString(0)?.let { referenced += it }
                }
                SubpackRules.deletablePaths(chunk, referenced, reservedPathCounts.keys)
                    .forEach { File(it).delete() }
            }
        }
    }

    /** 分配暂存临时 packId：与 DB 现有行、其他进行中会话都不碰撞。 */
    private fun allocateTempPackId(): Long = mutationLock.withLock {
        val dbMin = dbHelper.readableDatabase.rawQuery(
            "SELECT MIN(packId) FROM subs", null,
        ).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }
        val minExisting = listOfNotNull(dbMin, allocatedTempPackIds.minOrNull()).minOrNull()
        val id = SubpackRules.nextTempPackId(minExisting)
        allocatedTempPackIds += id
        id
    }

    /**
     * 读状态发布：只查数据库（包列表、编号集、占用聚合），不碰落盘文件。
     * 此前占用靠遍历全部字幕文件逐个 stat，且状态等全部算完才发布，
     * 冷启动徽标/设置摘要被文件遍历拖住；占用改导入时落库后这里全是索引查询。
     * 旧版本导入的行 size 未知（-1）：先发布当前状态，后台补算一次再发布。
     */
    private fun refresh() {
        val db = dbHelper.readableDatabase
        // 本地包与在线缓存分开统计：包列表/总部数/总占用只算本地，
        // 在线已缓存部数/占用单独发布（共享文件两边各计，删除按引用计数）。
        val packRows = mutableListOf<SubpackInfo>()
        db.rawQuery(
            "SELECT p.id, p.name, p.works, p.importedAt, p.bytes, COUNT(s.packId) " +
                "FROM packs p LEFT JOIN subs s ON s.packId = p.id " +
                "WHERE p.kind = 'local' GROUP BY p.id ORDER BY p.importedAt DESC",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                packRows += SubpackInfo(
                    c.getLong(0), c.getString(1), c.getInt(2), c.getLong(3),
                    c.getLong(4).coerceAtLeast(0L), c.getInt(5),
                )
            }
        }
        val codes = mutableSetOf<String>()
        db.rawQuery(
            "SELECT DISTINCT s.code FROM subs s JOIN packs p ON p.id = s.packId " +
                "WHERE p.kind = 'local'",
            null,
        ).use { c ->
            while (c.moveToNext()) codes += c.getString(0)
        }
        // 总占用去重路径（与他包共享的文件只算一次），各包占用含共享文件
        val totalBytes = db.rawQuery(
            "SELECT COALESCE(SUM(size), 0) FROM " +
                "(SELECT DISTINCT s.path, s.size FROM subs s JOIN packs p ON p.id = s.packId " +
                "WHERE p.kind = 'local' AND s.size >= 0)",
            null,
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
        val cachedWorks = db.rawQuery(
            "SELECT COUNT(DISTINCT s.code) FROM subs s JOIN packs p ON p.id = s.packId " +
                "WHERE p.kind LIKE 'online-%'",
            null,
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        val cachedBytes = db.rawQuery(
            "SELECT COALESCE(SUM(size), 0) FROM " +
                "(SELECT DISTINCT s.path, s.size FROM subs s JOIN packs p ON p.id = s.packId " +
                "WHERE p.kind LIKE 'online-%' AND s.size >= 0)",
            null,
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
        _onlineState.update { it.copy(cachedWorks = cachedWorks, cachedBytes = cachedBytes) }
        _state.update {
            it.copy(
                loaded = true,
                packs = packRows,
                totalWorks = codes.size,
                totalBytes = totalBytes,
                codes = codes,
            )
        }
        backfillSizes()
    }

    /** 某包占用：该包行去重路径后的大小和（含与他包共享的文件）。 */
    private fun packBytes(db: SQLiteDatabase, packId: Long): Long = db.rawQuery(
        "SELECT COALESCE(SUM(size), 0) FROM " +
            "(SELECT DISTINCT path, size FROM subs WHERE packId = ? AND size >= 0)",
        arrayOf(packId.toString()),
    ).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }

    /**
     * 旧数据补算：size 未知的行按路径 stat 一次写回，并重算各包占用，
     * 补完重新发布。只在升级后跑一次（新导入行都带 size），
     * 在状态已发布之后执行，不挡冷启动显示。
     */
    private fun backfillSizes() {
        val db = dbHelper.writableDatabase
        val unknown = mutableListOf<String>()
        db.rawQuery("SELECT DISTINCT path FROM subs WHERE size < 0", null).use { c ->
            while (c.moveToNext()) unknown += c.getString(0)
        }
        if (unknown.isEmpty()) return
        // stat 必须在事务外：事务内逐个 stat 全部旧文件会长时间持写锁，
        // 详情页/播放的字幕查询被堵在锁上，主线程等待触发 ANR（v2.0.818 真机）。
        val sizes = unknown.map { it to File(it).length() }
        // 写段进仓库互斥：与删/导入落盘段串行，不写进已删行所在的事务间隙
        mutationLock.withLock {
            db.beginTransaction()
            try {
                val update = db.compileStatement("UPDATE subs SET size = ? WHERE path = ?")
                for ((path, size) in sizes) {
                    update.bindLong(1, size)
                    update.bindString(2, path)
                    update.executeUpdateDelete()
                    update.clearBindings()
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            db.query("packs", arrayOf("id"), null, null, null, null, null).use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    db.update(
                        "packs",
                        ContentValues().apply { put("bytes", packBytes(db, id)) },
                        "id = ?",
                        arrayOf(id.toString()),
                    )
                }
            }
        }
        refresh()
    }

    /** 某作品在各来源包中的字幕行：(来源, 文件名, 路径)，来源按导入时间新→旧。[kinds] 限定来源类别。 */
    private fun rowsFor(
        code: String,
        kinds: Set<String>? = null,
    ): List<Triple<SubpackRules.SourceFiles, String, String>> {
        val byPack = linkedMapOf<Long, Pair<SubpackRules.SourceFiles, MutableList<Pair<String, String>>>>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT s.packId, p.name, p.importedAt, s.name, s.path, p.kind FROM subs s " +
                "JOIN packs p ON p.id = s.packId WHERE s.code = ? " +
                "ORDER BY p.importedAt DESC, s.packId DESC, s.name",
            arrayOf(code),
        ).use { c ->
            while (c.moveToNext()) {
                val kind = c.getString(5) ?: "local"
                if (kinds != null && kind !in kinds) continue
                val packId = c.getLong(0)
                val entry = byPack.getOrPut(packId) {
                    SubpackRules.SourceFiles(packId, c.getString(1), c.getLong(2), emptyList(), kind) to
                        mutableListOf()
                }
                entry.second += c.getString(3) to c.getString(4)
            }
        }
        return byPack.values.flatMap { (source, files) ->
            val full = source.copy(names = files.map { it.first })
            files.map { (name, path) -> Triple(full, name, path) }
        }
    }

    private fun packKind(kind: OnlineSubRules.Kind): String = "online-${kind.key}"

    /**
     * 在已落盘来源里为曲目选字幕：来源内按音轨匹配，来源间最近导入优先。
     * 返回带来源身份键（包 id）的套用来源，菜单选中态靠它区分共享文件。
     */
    private fun lookupIn(track: Track, kinds: Set<String>): AppliedSubtitleSource? {
        val code = OnlineSubRules.normalizeCode(track.code) ?: return null
        val rows = rowsFor(code, kinds)
        if (rows.isEmpty()) return null
        val sources = rows.map { it.first }.distinctBy { it.packId }
        val (source, name) = SubpackRules.pickSource(track.fileName, sources) ?: return null
        val row = rows.first { it.first.packId == source.packId && it.second == name }
        if (!File(row.third).isFile) return null
        val uri = File(row.third).toURI().toString()
        return AppliedSubtitleSource(uri, row.second, SubtitleSelection.packKey(source.packId, uri))
    }

    /**
     * 本地字幕包补缺：多来源默认用最近导入的来源。
     * 只在调用方确认是 ASMRONE 分区时使用，站内字幕优先由调用方保证。
     */
    fun lookup(track: Track): AppliedSubtitleSource? = lookupIn(track, setOf("local"))

    /** 已缓存的在线字幕（某 kind）：没下载/文件不在返回 null。 */
    fun cachedOnlineLookup(track: Track, kind: OnlineSubRules.Kind): AppliedSubtitleSource? =
        if (onlineEnabled) lookupIn(track, setOf(packKind(kind))) else null

    /**
     * 已落盘来源的默认选择（不触发下载）：在线人工 > 本地包 > 在线AI。
     * 手动选与站内自带优先级更高，由播放层先判。
     */
    fun bestCached(track: Track): AppliedSubtitleSource? =
        com.nlhaiuy.asplayer.core.SubtitlePriority.cachedOrder.firstNotNullOfOrNull { tier ->
            when (tier) {
                com.nlhaiuy.asplayer.core.SubtitlePriority.Tier.ONLINE_MANUAL ->
                    cachedOnlineLookup(track, OnlineSubRules.Kind.MANUAL)
                com.nlhaiuy.asplayer.core.SubtitlePriority.Tier.LOCAL -> lookup(track)
                com.nlhaiuy.asplayer.core.SubtitlePriority.Tier.ONLINE_AI ->
                    cachedOnlineLookup(track, OnlineSubRules.Kind.AI)
                else -> null
            }
        }

    /** 某作品已缓存的在线 kind 集合（行存在且文件在）。 */
    private fun cachedKinds(code: String): Set<OnlineSubRules.Kind> =
        OnlineSubRules.Kind.entries.filterTo(mutableSetOf()) { kind ->
            rowsFor(code, setOf(packKind(kind))).any { File(it.third).isFile }
        }

    /**
     * 播放时需要后台下载的在线 kind（手动/站内已决定时调用方不问）：
     * 判定规则见 [OnlineSubRules.pendingKind]。开关关/无索引返回 null。
     */
    suspend fun pendingOnlineKind(track: Track): OnlineSubRules.Kind? {
        if (!onlineEnabled) return null
        val code = OnlineSubRules.normalizeCode(track.code) ?: return null
        // 冷启动直接播放（不经网格/详情）时索引可能还没载入/已过期：
        // 先刷新再判定，不然整首落空、不会再触发下载（与详情预下载同语义）
        if (onlineIndex == null ||
            OnlineSubRules.isStale(indexCheckedAt, System.currentTimeMillis())
        ) {
            refreshOnlineIndex(force = false)
        }
        return OnlineSubRules.pendingKind(
            onlineIndex, code, cachedKinds(code), localMatched = lookup(track) != null,
        )
    }

    /** 打开 ASMRONE 详情时预下载需要的在线字幕（后台，不阻塞界面）。 */
    fun prefetchOnline(code: String, siteHasSubtitle: Boolean) {
        if (!onlineEnabled) return
        val normalized = OnlineSubRules.normalizeCode(code) ?: return
        scope.launch(Dispatchers.IO) {
            // 索引还没拉到/已过期：先刷新再判定，不然首次进详情预下载直接落空
            if (onlineIndex == null ||
                OnlineSubRules.isStale(indexCheckedAt, System.currentTimeMillis())
            ) {
                refreshOnlineIndex(force = false)
            }
            val kind = OnlineSubRules.prefetchKind(
                onlineIndex, normalized, cachedKinds(normalized),
                siteHasSubtitle = siteHasSubtitle,
                localHasWork = normalized in _state.value.codes,
            ) ?: return@launch
            ensureOnline(normalized, kind, force = false)
        }
    }

    /**
     * 字幕菜单用（本地包）：各来源与当前音轨匹配的文件（可切换来源），
     * 以及包里有这部但没匹配上时的全部候选（诊断 + 手动选记住）。
     * 返回 (选项, 诊断文案)；包里没有这部时选项为空、诊断为 null。
     */
    fun choices(track: Track): Pair<List<SubpackChoice>, String?> {
        val code = OnlineSubRules.normalizeCode(track.code)
            ?: return emptyList<SubpackChoice>() to null
        val rows = rowsFor(code, setOf("local"))
        if (rows.isEmpty()) return emptyList<SubpackChoice>() to null
        val sources = rows.map { it.first }.distinctBy { it.packId }
        fun choice(source: SubpackRules.SourceFiles, name: String, matched: Boolean): SubpackChoice? {
            val row = rows.firstOrNull { it.first.packId == source.packId && it.second == name }
                ?: return null
            if (!File(row.third).isFile) return null
            val uri = File(row.third).toURI().toString()
            return SubpackChoice(
                source.packName, name, uri, matched,
                selectionKey = SubtitleSelection.packKey(source.packId, uri),
            )
        }
        val matched = sources.mapNotNull { source ->
            SubpackRules.match(track.fileName, source.names)?.let { choice(source, it, true) }
        }
        if (matched.isNotEmpty()) return matched to null
        val diagnosis = SubpackRules.diagnose(track.fileName, sources)
        val candidates = diagnosis.candidates.mapNotNull { (source, name) -> choice(source, name, false) }
        return candidates to
            app.getString(R.string.subpack_repository_candidates_1, sources.size, track.fileName)
    }

    /**
     * 字幕菜单用（在线源）：人工、AI 各一项。已缓存的给匹配文件
     * （没匹配上给全部候选手动选）；未下载的给占位项，点选触发下载，
     * 带下载中/上次失败原因。开关关或索引里没有这部时不出现。
     */
    fun onlineChoices(track: Track): List<SubpackChoice> {
        if (!onlineEnabled) return emptyList()
        val code = OnlineSubRules.normalizeCode(track.code) ?: return emptyList()
        val index = onlineIndex
        return OnlineSubRules.Kind.entries.flatMap { kind ->
            val rows = rowsFor(code, setOf(packKind(kind)))
                .filter { File(it.third).isFile }
            when {
                rows.isNotEmpty() -> {
                    val names = rows.map { it.second }
                    val matchedName = SubpackRules.match(track.fileName, names)
                    if (matchedName != null) {
                        val row = rows.first { it.second == matchedName }
                        val uri = File(row.third).toURI().toString()
                        listOf(
                            SubpackChoice(
                                app.getString(kind.labelRes), matchedName,
                                uri, matched = true,
                                onlineKind = kind,
                                selectionKey = SubtitleSelection.packKey(row.first.packId, uri),
                            ),
                        )
                    } else {
                        rows.map { row ->
                            val uri = File(row.third).toURI().toString()
                            SubpackChoice(
                                app.getString(kind.labelRes), row.second,
                                uri, matched = false,
                                onlineKind = kind,
                                selectionKey = SubtitleSelection.packKey(row.first.packId, uri),
                            )
                        }
                    }
                }
                index?.has(kind, code) == true -> listOf(
                    SubpackChoice(
                        packName = app.getString(kind.labelRes),
                        fileName = app.getString(kind.labelRes),
                        uri = "",
                        matched = false,
                        onlineKind = kind,
                        downloaded = false,
                        downloading = downloadKey(code, kind) in _onlineState.value.downloading,
                        error = downloadFailures[downloadKey(code, kind)]?.second,
                        selectionKey = SubtitleSelection.onlinePlaceholderKey(kind),
                    ),
                )
                else -> emptyList()
            }
        }
    }

    private fun downloadKey(code: String, kind: OnlineSubRules.Kind): String = "$code|${kind.key}"

    /**
     * 某作品各来源的字幕文件名（详情音轨行字幕标识判定用，匹配规则与播放一致）。
     * 在线只算已缓存的（未下载不假报逐轨匹配），开关关时不算在线。
     */
    fun sourcesFor(code: String): List<SubpackRules.SourceFiles> {
        val normalized = OnlineSubRules.normalizeCode(code) ?: code.uppercase()
        val kinds = if (onlineEnabled) {
            setOf("local", packKind(OnlineSubRules.Kind.MANUAL), packKind(OnlineSubRules.Kind.AI))
        } else {
            setOf("local")
        }
        return rowsFor(normalized, kinds).map { it.first }.distinctBy { it.packId }
    }

    /** 删一个本地包（在线来源包不在包列表里，走 [clearOnlineCache]）。 */
    fun deletePack(id: Long) {
        scope.launch(Dispatchers.IO) {
            startupCleanup.await()
            // 判定+删行同锁段：与导入/下载落盘段串行，结果确定；
            // 删文件在锁外分块复查引用（进行中导入预留的共享文件保留）
            val paths = mutationLock.withLock {
                val db = dbHelper.writableDatabase
                val kind = db.query(
                    "packs", arrayOf("kind"), "id = ?", arrayOf(id.toString()), null, null, null,
                ).use { c -> if (c.moveToFirst()) c.getString(0) else null }
                if (kind != "local") emptyList() else deletePackRows(listOf(id))
            }
            deleteUnreferencedFiles(paths)
            // 被删包的导入结果行一并去掉，明细表不留对不上包的失败明细
            val deletedName = _state.value.packs.firstOrNull { it.id == id }?.name
            if (deletedName != null && _state.value.lastImport.any { it.name == deletedName }) {
                val rows = _state.value.lastImport.filter { it.name != deletedName }
                _state.update { it.copy(lastImport = rows) }
                saveLastImport(rows)
            }
            refresh()
        }
    }

    /** 删除全部本地包（在线缓存不受影响，共享文件只在无引用时删）。 */
    fun deleteAllPacks() {
        scope.launch(Dispatchers.IO) {
            startupCleanup.await()
            val paths = mutationLock.withLock {
                val db = dbHelper.writableDatabase
                val ids = mutableListOf<Long>()
                db.query("packs", arrayOf("id"), "kind = 'local'", null, null, null, null)
                    .use { c -> while (c.moveToNext()) ids += c.getLong(0) }
                deletePackRows(ids)
            }
            deleteUnreferencedFiles(paths)
            _state.update { it.copy(message = null, lastImport = emptyList()) }
            saveLastImport(emptyList())
            refresh()
        }
    }

    /** 清除在线缓存：删在线来源行与包，共享文件只在无引用时删，本地包不受影响。 */
    fun clearOnlineCache() {
        scope.launch(Dispatchers.IO) {
            startupCleanup.await()
            val paths = mutationLock.withLock {
                // 先递增代次再删行：清前开始的下载之后落盘必见代次变化中止，
                // 不把行写进已删 packId、也不把已清缓存填回去
                onlineCacheGeneration.incrementAndGet()
                val db = dbHelper.writableDatabase
                val ids = mutableListOf<Long>()
                db.query("packs", arrayOf("id"), "kind LIKE 'online-%'", null, null, null, null)
                    .use { c -> while (c.moveToNext()) ids += c.getLong(0) }
                deletePackRows(ids)
            }
            downloadFailures.clear()
            deleteUnreferencedFiles(paths)
            refresh()
        }
    }

    /**
     * 删包行与条目行（调用方持 [mutationLock]）：一个事务全删或全不删，
     * 返回被删条目的文件路径，文件由 [deleteUnreferencedFiles] 按
     * 引用计数+预留复查后删（共享文件只在无引用时才删）。
     */
    private fun deletePackRows(ids: List<Long>): List<String> {
        if (ids.isEmpty()) return emptyList()
        val db = dbHelper.writableDatabase
        val paths = mutableListOf<String>()
        db.beginTransaction()
        try {
            for (id in ids) {
                db.query(
                    "subs", arrayOf("path"), "packId = ?", arrayOf(id.toString()), null, null, null,
                ).use { c -> while (c.moveToNext()) paths += c.getString(0) }
                db.delete("subs", "packId = ?", arrayOf(id.toString()))
                db.delete("packs", "id = ?", arrayOf(id.toString()))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return paths
    }

    /** 导入用户选中的文件（真实路径，可多选）；分卷自动找齐同目录其余卷，逐个导入汇总结果。 */
    fun import(files: List<File>) {
        if (files.isEmpty() || _state.value.importing != null) return
        // 同步占位：连点两次导入第二次立即被挡，不靠协程启动时序
        _state.update {
            it.copy(
                importing = if (files.size > 1) "(1/${files.size}) ${files[0].name}"
                else files[0].name,
                message = null,
                lastImport = emptyList(),
            )
        }
        scope.launch(Dispatchers.IO) {
            startupCleanup.await()
            // 汇总计数：逐包明细与下方包列表重复，结果只留一行总数
            val works = mutableSetOf<String>()
            var fileCount = 0
            var dropped = 0
            var encrypted = 0
            var failed = 0
            var unchanged = 0
            var succeeded = 0
            val rows = mutableListOf<SubpackImportRow>()
            // 延迟建索引：导入期不维护次要索引（十万行逐行维护是纯开销），
            // 全部包导完一次性重建；主键索引不受影响，去重走内存缓存不查库。
            dropIndexes()
            try {
            files.forEachIndexed { index, file ->
                _state.update {
                    it.copy(
                        importing = if (files.size > 1) {
                            "(${index + 1}/${files.size}) ${file.name}"
                        } else {
                            file.name
                        },
                        message = null,
                    )
                }
                val result = runCatching { importBlocking(file) }
                result.onSuccess { outcome ->
                    if (outcome.error != null) {
                        rows += SubpackImportRow(file.name, error = outcome.error)
                    } else {
                        succeeded++
                        works += outcome.works
                        fileCount += outcome.files
                        dropped += outcome.dropped
                        encrypted += outcome.encrypted
                        failed += outcome.failed
                        unchanged += outcome.unchanged
                        rows += SubpackImportRow(
                            file.name, outcome.works.size, outcome.files,
                            outcome.dropped, outcome.encrypted, outcome.failed, outcome.unchanged,
                            failures = outcome.failures,
                        )
                    }
                }.onFailure { e ->
                    val reason = app.getString(
                        R.string.subpack_repository_result_2,
                        e.message ?: app.getString(R.string.subpack_repository_result_1),
                    )
                    rows += SubpackImportRow(file.name, error = reason)
                }
                refresh()
            }
            } finally {
                createIndexes()
            }
            val summary = if (succeeded > 0) buildString {
                append(app.getString(R.string.subpack_repository_stats_1, works.size, fileCount))
                if (dropped > 0) append(app.getString(R.string.subpack_repository_stats_2, dropped))
                if (encrypted > 0) append(app.getString(R.string.subpack_repository_stats_3, encrypted))
                if (failed > 0) append(app.getString(R.string.subpack_repository_stats_4, failed))
                if (unchanged > 0) append(app.getString(R.string.subpack_repository_stats_5, unchanged))
            } else null
            // 字幕包页只留一行汇总；逐包结果与失败原因进明细表
            val message = summary ?: app.getString(R.string.subpack_import_failed_summary)
            _state.update { it.copy(importing = null, message = message, lastImport = rows) }
            saveLastImport(rows)
            refresh()
        }
    }

    /** 并行导入的计数：多线程同时累加。 */
    private class Stats {
        val works: MutableSet<String> = ConcurrentHashMap.newKeySet()
        val files = AtomicInteger()
        val dropped = AtomicInteger()
        val encrypted = AtomicInteger()
        val failed = AtomicInteger()
        /** 增量跳过：内容未变的内层包/字幕文件数。 */
        val unchanged = AtomicInteger()
        /** 失败/丢弃逐项（并行累加）：只留前 [MAX_FAILURE_DETAILS] 项，计数不受上限影响。 */
        val failures = ConcurrentLinkedQueue<SubpackFailure>()
        private val failureCount = AtomicInteger()

        fun recordFailure(name: String, reason: String) {
            if (failureCount.incrementAndGet() <= MAX_FAILURE_DETAILS) {
                failures += SubpackFailure(name, reason)
            }
        }
    }

    /** 待归因的解压错误：产出计数、深度、所在包路径、原生错误与加密原始值。 */
    private class PendingError(
        val counter: FileCounter,
        val depth: Int,
        val contextName: String,
        val error: String,
        val encryptedRaw: Int,
    )

    /** 本包及子包产出文件计数（错误归因）：子计数向父级传播。 */
    private class FileCounter(private val parent: FileCounter? = null) {
        val count = AtomicInteger()
        fun add(n: Int) {
            count.addAndGet(n)
            parent?.add(n)
        }
    }

    private data class CachedRow(
        val code: String,
        val name: String,
        val path: String,
        val hash: String,
        val size: Long,
    )

    private data class SubRow(
        val code: String,
        val name: String,
        val path: String,
        val packId: Long,
        val hash: String,
        val src: String,
        val size: Long,
        val replace: Boolean,
    )

    /**
     * 一次导入/下载的暂存会话：去重缓存、批量写缓冲、并行内层包任务。
     * [packId] 是临时负 id，条目先挂暂存区，发布才改挂真实包；
     * [onlineGeneration] 非空是在线下载，落盘时校验清缓存代次未变。
     *
     * 去重缓存导入开始时全表读一次进内存：增量判定（内层包哈希、
     * 同编号同名同内容）全走内存，不再每文件查一次库；本轮新行
     * 同步登记进缓存，未落库的行也能被后续重复条目复用。快照过期
     * （并发删除）由判定段在锁内复查文件存在兜底。
     * 写库攒批：几千行一个事务提交，不逐行落盘。
     */
    private inner class ImportSession(
        val packId: Long,
        val onlineGeneration: Int? = null,
    ) {
        val stats = Stats()
        val executor = Executors.newFixedThreadPool(
            Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
        )
        /** 限制在途内层包临时文件数；拿不到许可就内联处理，不阻塞、不死锁。 */
        val permits = Semaphore(MAX_INFLIGHT)
        private val futures = mutableListOf<Future<*>>()
        val firstError = AtomicReference<Exception?>(null)
        /** 待归因的解压错误：并行子任务未完成时产出数未定，排空后再判定。 */
        val pendingErrors = mutableListOf<PendingError>()

        val cacheLock = Any()
        /** 内层包哈希 -> 该包字幕行（按编号+文件名去重）。 */
        val bySrc = mutableMapOf<String, LinkedHashMap<Pair<String, String>, CachedRow>>()
        /** (编号, 文件名, 内容哈希) -> 已落盘路径。 */
        val byContent = mutableMapOf<Triple<String, String, String>, String>()
        /** 已登记的 (编号, 文件名, 包) 行，增量复用计数口径与逐行 IGNORE 一致。 */
        val registered = mutableSetOf<Triple<String, String, Long>>()
        /** 本轮已预留/写出的落盘路径，重复条目不必 stat 等文件出现。 */
        val reservedPaths: MutableSet<String> = ConcurrentHashMap.newKeySet()
        /** 本轮导入的 (编号, 文件名)：在线更新时据此清掉旧版残留行。 */
        val importedNames: MutableSet<Pair<String, String>> = ConcurrentHashMap.newKeySet()

        private val batchLock = Any()
        private val batch = mutableListOf<SubRow>()
        private val released = java.util.concurrent.atomic.AtomicBoolean(false)

        /**
         * 预留落盘路径（调用方持 mutationLock）：本会话行落库前，
         * 删包/清缓存/其他会话回滚都不会删这个文件。
         */
        fun reserveLocked(path: String) {
            if (reservedPaths.add(path)) {
                reservedPathCounts[path] = (reservedPathCounts[path] ?: 0) + 1
            }
        }

        /**
         * 会话结束释放预留（发布成功或回滚后调用，只生效一次）。
         * [deleteUnreferenced] 为真（回滚）时顺带删掉已无 DB 引用、
         * 也无其他会话预留的文件，不留孤儿；发布成功时行已引用
         * 文件，只释放预留不删文件。
         */
        fun releaseReservations(deleteUnreferenced: Boolean) {
            if (!released.compareAndSet(false, true)) return
            val candidates = mutationLock.withLock {
                allocatedTempPackIds -= packId
                reservedPaths.filter { path ->
                    val count = (reservedPathCounts[path] ?: 1) - 1
                    if (count <= 0) {
                        reservedPathCounts -= path
                        true
                    } else {
                        reservedPathCounts[path] = count
                        false
                    }
                }
            }
            if (deleteUnreferenced) deleteUnreferencedFiles(candidates)
        }

        fun submit(task: () -> Unit) {
            val future = executor.submit(Runnable {
                try {
                    task()
                } catch (e: Exception) {
                    firstError.compareAndSet(null, e)
                }
            })
            synchronized(futures) { futures += future }
        }

        /** 等全部并行任务结束（任务中还会再提交子任务，循环排空）。 */
        fun drain() {
            while (true) {
                val pending = synchronized(futures) {
                    val copy = futures.toList()
                    futures.clear()
                    copy
                }
                if (pending.isEmpty()) break
                pending.forEach { it.get() }
            }
            firstError.get()?.let { throw it }
        }

        fun addRow(row: SubRow) {
            synchronized(batchLock) {
                batch += row
                if (batch.size >= BATCH_SIZE) flushLocked()
            }
        }

        fun flush() {
            synchronized(batchLock) { flushLocked() }
        }

        fun discardBatch() {
            synchronized(batchLock) { batch.clear() }
        }

        private fun flushLocked() {
            if (batch.isEmpty()) return
            val rows = batch.toList()
            batch.clear()
            // 落库段进仓库互斥（锁序 batchLock -> mutationLock）：
            // 与删行事务串行；在线下载再校验清缓存代次，变了即中止
            // 回滚暂存行，绝不把行写进已删的在线包
            mutationLock.withLock {
                if (onlineGeneration != null &&
                    onlineGeneration != onlineCacheGeneration.get()
                ) {
                    throw CacheClearedException(app.getString(R.string.subpack_repository_cache_cleared_exception_1))
                }
                val db = dbHelper.writableDatabase
                db.beginTransaction()
                try {
                    val replace = db.compileStatement(
                        "INSERT OR REPLACE INTO subs(code, name, path, packId, hash, src, size) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?)",
                    )
                    val ignore = db.compileStatement(
                        "INSERT OR IGNORE INTO subs(code, name, path, packId, hash, src, size) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?)",
                    )
                    for (row in rows) {
                        val stmt = if (row.replace) replace else ignore
                        stmt.bindString(1, row.code)
                        stmt.bindString(2, row.name)
                        stmt.bindString(3, row.path)
                        stmt.bindLong(4, row.packId)
                        stmt.bindString(5, row.hash)
                        stmt.bindString(6, row.src)
                        stmt.bindLong(7, row.size)
                        stmt.executeInsert()
                        stmt.clearBindings()
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
        }
    }

    /** 回滚暂存会话：删暂存行、释放预留并清无引用文件。 */
    private fun rollbackSession(session: ImportSession) {
        mutationLock.withLock {
            dbHelper.writableDatabase.delete(
                "subs", "packId = ?", arrayOf(session.packId.toString()),
            )
        }
        session.releaseReservations(deleteUnreferenced = true)
    }

    /** 单包导入结果计数；[error] 非空表示整包未导入（如缺分卷），计数无效。 */
    private class ImportOutcome(
        val works: Set<String> = emptySet(),
        val files: Int = 0,
        val dropped: Int = 0,
        val encrypted: Int = 0,
        val failed: Int = 0,
        val unchanged: Int = 0,
        val error: String? = null,
        val failures: List<SubpackFailure> = emptyList(),
    )

    private fun importBlocking(file: File): ImportOutcome {
        val siblings = file.parentFile?.list()?.toList().orEmpty()
        val (volumes, missing) = SubpackRules.collectVolumes(file.name, siblings)
        if (missing.isNotEmpty()) {
            return ImportOutcome(
                error = app.getString(R.string.subpack_repository_siblings_1, missing.joinToString("、")),
            )
        }
        val paths = volumes.map { File(file.parentFile, it).absolutePath }
        // 先导入暂存区（临时负 packId，包列表/徽标/查找都看不见），
        // 全部完成才发布成包：失败不留半成品包，被杀残留启动回收清
        val session = importIntoPack(
            allocateTempPackId(), paths, file.name, codeScope = null,
        )
        publishLocalPack(session, file.name)
        val stats = session.stats
        return ImportOutcome(
            works = stats.works.toSet(),
            files = stats.files.get(),
            dropped = stats.dropped.get(),
            encrypted = stats.encrypted.get(),
            failed = stats.failed.get(),
            unchanged = stats.unchanged.get(),
            failures = stats.failures.toList(),
        )
    }

    /**
     * 发布本地包：一个事务插入包行并把暂存条目改挂真实 id，
     * 包在列表里出现的那一刻就是完整的。发布后释放文件预留
     * （引用计数接管保护）。
     */
    private fun publishLocalPack(session: ImportSession, name: String) {
        try {
            mutationLock.withLock {
                val db = dbHelper.writableDatabase
                db.beginTransaction()
                try {
                    val works = db.rawQuery(
                        "SELECT COUNT(DISTINCT code) FROM subs WHERE packId = ?",
                        arrayOf(session.packId.toString()),
                    ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
                    val packId = db.insert(
                        "packs", null,
                        ContentValues().apply {
                            put("name", name)
                            put("works", works)
                            put("importedAt", System.currentTimeMillis())
                            put("bytes", packBytes(db, session.packId))
                            put("kind", "local")
                        },
                    )
                    check(packId > 0) { app.getString(R.string.subpack_repository_pack_id_1) }
                    db.execSQL(
                        "UPDATE subs SET packId = ? WHERE packId = ?",
                        arrayOf<Any>(packId, session.packId),
                    )
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
        } catch (e: Exception) {
            rollbackSession(session)
            throw e
        }
        session.releaseReservations(deleteUnreferenced = false)
    }

    /**
     * 把一个压缩包导入暂存区（本地整包与在线单部共用同一管线）。
     * [codeScope] 非空时去重缓存只读该作品的行（在线单部下载不必全表读
     * 二十万行）；本地整包传 null 全表读。[onlineGeneration] 非空时
     * 落盘校验清缓存代次。失败自动回滚暂存行与无引用文件再抛异常，
     * 调用方发布（publishLocalPack/publishOnlineWork）或放弃即可。
     */
    private fun importIntoPack(
        tempPackId: Long,
        paths: List<String>,
        contextName: String,
        codeScope: String?,
        onlineGeneration: Int? = null,
    ): ImportSession {
        val db = dbHelper.writableDatabase
        val session = ImportSession(tempPackId, onlineGeneration)
        // 去重缓存读一次：之后增量判定全走内存，不逐文件查库。
        val cacheQuery = if (codeScope == null) {
            "SELECT code, name, path, packId, hash, src, size FROM subs" to emptyArray<String>()
        } else {
            "SELECT code, name, path, packId, hash, src, size FROM subs WHERE code = ?" to
                arrayOf(codeScope)
        }
        val stats = session.stats
        try {
            db.rawQuery(cacheQuery.first, cacheQuery.second).use { c ->
                while (c.moveToNext()) {
                    val row = CachedRow(
                        c.getString(0).orEmpty(), c.getString(1).orEmpty(),
                        c.getString(2).orEmpty(), c.getString(4).orEmpty(), c.getLong(6),
                    )
                    session.registered += Triple(row.code, row.name, c.getLong(3))
                    if (row.hash.isNotEmpty()) {
                        session.byContent[Triple(row.code, row.name, row.hash)] = row.path
                    }
                    val src = c.getString(5).orEmpty()
                    if (src.isNotEmpty()) {
                        session.bySrc.getOrPut(src) { linkedMapOf() }[row.code to row.name] = row
                    }
                }
            }
            importArchive(paths, contextName, session, depth = 0, srcHash = "", FileCounter())
            session.drain()
            for (pending in session.pendingErrors) {
                if (pending.counter.count.get() > 0) continue
                when {
                    // 条目头加密时读不出任何条目，整包值此时才可信
                    SubpackRules.isEncryptedArchive(pending.encryptedRaw) -> {
                        stats.encrypted.incrementAndGet()
                        stats.recordFailure(
                            pending.contextName,
                            app.getString(R.string.subpack_failure_encrypted),
                        )
                    }
                    pending.depth == 0 ->
                        error(app.getString(R.string.subpack_repository_src_1, pending.error))
                    else -> {
                        stats.failed.incrementAndGet()
                        stats.recordFailure(
                            pending.contextName,
                            app.getString(R.string.subpack_failure_inner, pending.error),
                        )
                    }
                }
            }
            session.flush()
        } catch (e: Exception) {
            // 失败回滚暂存区：等并行任务排空后删暂存行、清无引用文件，
            // 不留孤儿行/孤儿文件（被杀没机会回滚的由启动回收清）
            runCatching { session.drain() }
            session.discardBatch()
            rollbackSession(session)
            throw e
        } finally {
            session.executor.shutdown()
        }
        return session
    }

    /**
     * 递归导入一个压缩包：字幕条目落盘建索引，内层压缩包先落临时文件，
     * 拷贝时顺带算内容哈希（不整包多读一遍），再并行递归处理。
     * [contextName] 是外层文件名/路径，编号从条目路径与它共同提取。
     * [localFiles] 计本包及子包产出的文件数，错误归因用（并行任务完成后判定）。
     */
    private fun importArchive(
        paths: List<String>,
        contextName: String,
        session: ImportSession,
        depth: Int,
        srcHash: String,
        localFiles: FileCounter,
    ) {
        val stats = session.stats
        val handle = ArchiveNative.nativeOpen(paths.toTypedArray())
        check(handle != 0L) { app.getString(R.string.subpack_repository_handle_1) }
        try {
            // 不做整包加密预判：读条目前 libarchive 只能回答「不知道」，
            // 加密按条目逐个判定（entry.encrypted），未加密条目照常导入。
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val entry = ArchiveNative.nativeNext(handle) ?: break
                if (entry.directory) continue
                val entryPath = SubpackRules.decodeText(entry.pathBytes)
                val entryName = entryPath.substringAfterLast('/').substringAfterLast('\\')
                if (entry.encrypted) {
                    stats.encrypted.incrementAndGet()
                    stats.recordFailure(entryPath, app.getString(R.string.subpack_failure_encrypted))
                    drain(handle, buffer)
                    continue
                }
                // 先读一口内容按魔数/内容判定，不信扩展名：社区包常把
                // rar5/7z 改名 .zip，也有字幕文件扩展名伪装或缺失。
                val head = readHead(handle, buffer)
                if (head == null) {
                    stats.failed.incrementAndGet()
                    stats.recordFailure(entryPath, app.getString(R.string.subpack_failure_read))
                    continue
                }
                val kind = SubpackRules.archiveKind(head)
                when {
                    kind != null && depth < MAX_DEPTH && !SubpackRules.isDocumentName(entryName) -> {
                        val temp = File.createTempFile("subpack", ".bin", app.cacheDir)
                        var submitted = false
                        try {
                            val hash = copyEntry(handle, buffer, head, temp)
                            if (hash == null) {
                                stats.failed.incrementAndGet()
                                stats.recordFailure(
                                    entryPath, app.getString(R.string.subpack_failure_read),
                                )
                            } else {
                                val innerContext = "$contextName/$entryPath"
                                val innerCounter = FileCounter(localFiles)
                                val task = {
                                    // 增量：内层包内容哈希已导入过则整包跳过解压，
                                    // 只把已有条目登记到本包来源（文件共享不复制）
                                    if (!reuseInner(session, hash, innerContext, innerCounter)) {
                                        importArchive(
                                            listOf(temp.absolutePath), innerContext, session,
                                            depth + 1, hash, innerCounter,
                                        )
                                    }
                                }
                                if (session.permits.tryAcquire()) {
                                    submitted = true
                                    session.submit {
                                        try {
                                            task()
                                        } finally {
                                            temp.delete()
                                            session.permits.release()
                                        }
                                    }
                                } else {
                                    task()
                                }
                            }
                        } finally {
                            if (!submitted) temp.delete()
                        }
                    }
                    SubpackRules.isSubtitleName(entryName) ||
                        SubpackRules.subtitleKind(head) != null -> {
                        val code = SubpackRules.codeOf(entryPath) ?: SubpackRules.codeOf(contextName)
                        if (code == null) {
                            stats.dropped.incrementAndGet()
                            stats.recordFailure(
                                entryPath, app.getString(R.string.subpack_failure_dropped),
                            )
                            drain(handle, buffer)
                        } else {
                            // 扩展名伪装/缺失：按内容推断补上，播放解析靠扩展名分流
                            val name = if (SubpackRules.isSubtitleName(entryName)) {
                                entryName
                            } else {
                                "$entryName.${SubpackRules.subtitleKind(head)}"
                            }
                            saveSubtitle(handle, buffer, head, code, name, entryPath, session, srcHash, localFiles)
                        }
                    }
                    else -> drain(handle, buffer)
                }
            }
            val error = ArchiveNative.nativeError(handle)
            if (error.isNotEmpty()) {
                // 归因延到并行任务排空后：此刻子包可能还没产出文件，
                // 立刻按产出数判定会把成功误判成失败/整包不可读。
                synchronized(session.pendingErrors) {
                    session.pendingErrors += PendingError(
                        localFiles, depth, contextName, error,
                        ArchiveNative.nativeEncryptedRaw(handle),
                    )
                }
            }
        } finally {
            ArchiveNative.nativeClose(handle)
        }
    }

    /**
     * 增量复用：内层包哈希命中已有条目时，把条目登记到本包并计数，返回 true。
     * 外层名编号与已有条目编号不一致时不复用（同内容改名冒充另一部时按新包解）。
     * 判定走内存缓存，本轮刚导入未落库的行同样可复用。
     */
    private fun reuseInner(
        session: ImportSession,
        hash: String,
        contextName: String,
        localFiles: FileCounter,
    ): Boolean {
        if (hash.isEmpty()) return false
        val stats = session.stats
        val toAdd = mutableListOf<SubRow>()
        // 判定+预留同一锁段（审计 1）：快照可能已过期（文件刚被删包删掉），
        // 在锁内复查文件存在并预留，删文件方要么先删（这里复查失败改走
        // 解压）、要么见预留保留文件，不会出现行指向已删文件
        val reused = mutationLock.withLock {
            synchronized(session.cacheLock) {
                val rows = session.bySrc[hash]?.values?.toList()
                if (rows.isNullOrEmpty()) return@withLock false
                val contextCode = SubpackRules.codeOf(contextName)
                if (contextCode != null && rows.any { it.code != contextCode }) {
                    return@withLock false
                }
                if (rows.any {
                        it.path !in session.reservedPaths &&
                            it.path !in reservedPathCounts && !File(it.path).isFile
                    }
                ) {
                    return@withLock false
                }
                for (row in rows) {
                    session.reserveLocked(row.path)
                    if (session.registered.add(Triple(row.code, row.name, session.packId))) {
                        toAdd += SubRow(
                            row.code, row.name, row.path, session.packId,
                            row.hash, hash, row.size, replace = false,
                        )
                    }
                    stats.works += row.code
                }
                true
            }
        }
        if (!reused) return false
        toAdd.forEach {
            session.addRow(it)
            session.importedNames += it.code to it.name
        }
        stats.files.addAndGet(toAdd.size)
        localFiles.add(toAdd.size)
        if (toAdd.isNotEmpty()) stats.unchanged.addAndGet(toAdd.size)
        return true
    }

    private fun saveSubtitle(
        handle: Long,
        buffer: ByteArray,
        head: ByteArray,
        code: String,
        name: String,
        entryPath: String,
        session: ImportSession,
        srcHash: String,
        localFiles: FileCounter,
    ) {
        val stats = session.stats
        val bytes = readEntry(handle, buffer, head)
        if (bytes == null) {
            stats.failed.incrementAndGet()
            stats.recordFailure(entryPath, app.getString(R.string.subpack_failure_read))
            return
        }
        val text = SubpackRules.decodeText(bytes)
        val utf8 = text.toByteArray(Charsets.UTF_8)
        val hash = SubpackRules.contentHash(utf8)
        // 增量：同编号同名同内容已落盘则复用文件，只登记本包来源行。
        // 判定与预留同一锁段（审计 1）：并行重复条目只有一个真正写文件，
        // 其余复用预留路径；删包/清缓存与判定串行，复用的文件不会
        // 在判定后、落行前被删掉。快照过期（文件已删）则改写新文件。
        var needWrite = false
        val targetPath = mutationLock.withLock {
            synchronized(session.cacheLock) {
                val existing = session.byContent[Triple(code, name, hash)]
                val path = if (existing != null &&
                    (existing in session.reservedPaths ||
                        existing in reservedPathCounts || File(existing).isFile)
                ) {
                    stats.unchanged.incrementAndGet()
                    existing
                } else {
                    // 内容寻址存储名（审计 2）：内容变化必换路径，永不覆写
                    // 与其他来源共享的文件；原始名存索引供匹配，长音轨名
                    // 不落盘（ENAMETOOLONG）
                    needWrite = true
                    File(File(root, code), SubpackRules.storageName(code, name, hash))
                        .absolutePath
                }
                session.byContent[Triple(code, name, hash)] = path
                session.reserveLocked(path)
                session.registered += Triple(code, name, session.packId)
                if (srcHash.isNotEmpty()) {
                    session.bySrc.getOrPut(srcHash) { linkedMapOf() }[code to name] =
                        CachedRow(code, name, path, hash, utf8.size.toLong())
                }
                path
            }
        }
        if (needWrite) writeAtomically(File(targetPath), utf8)
        session.addRow(
            SubRow(
                code, name, targetPath, session.packId,
                hash, srcHash, utf8.size.toLong(), replace = true,
            ),
        )
        session.importedNames += code to name
        stats.works += code
        stats.files.incrementAndGet()
        localFiles.add(1)
    }

    /**
     * 原子写落盘文件：同目录临时文件写完改名，读者（播放查字幕）
     * 只见完整文件，不见写一半的；同内容并发写同一内容寻址路径时
     * 改名互相替换同内容，无截断竞态。被杀留下的临时文件无 DB
     * 引用，启动回收清掉。
     */
    private fun writeAtomically(target: File, bytes: ByteArray) {
        val dir = target.parentFile ?: error(app.getString(R.string.subpack_repository_dir_1))
        dir.mkdirs()
        val temp = File.createTempFile(".sub-", ".tmp", dir)
        try {
            temp.writeBytes(bytes)
            if (!temp.renameTo(target)) {
                // 改名失败但目标已在（同内容并发写先落）：内容寻址保证同内容
                check(target.isFile) { app.getString(R.string.subpack_repository_temp_1) }
                temp.delete()
            }
        } catch (e: Exception) {
            temp.delete()
            throw e
        }
    }

    /** 读条目第一口内容（至多一个 buffer）做魔数/内容判定；空条目返回空数组，出错 null。 */
    private fun readHead(handle: Long, buffer: ByteArray): ByteArray? {
        val n = ArchiveNative.nativeRead(handle, buffer)
        if (n < 0) return null
        return buffer.copyOf(n)
    }

    private fun readEntry(handle: Long, buffer: ByteArray, head: ByteArray): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        out.write(head)
        if (out.size() > MAX_SUBTITLE_BYTES) return null
        while (true) {
            val n = ArchiveNative.nativeRead(handle, buffer)
            if (n < 0) return null
            if (n == 0) break
            out.write(buffer, 0, n)
            if (out.size() > MAX_SUBTITLE_BYTES) return null
        }
        return out.toByteArray()
    }

    /** 内层包落临时文件，拷贝时顺带算内容哈希（增量判定用），出错返回 null。 */
    private fun copyEntry(handle: Long, buffer: ByteArray, head: ByteArray, target: File): String? {
        val digest = MessageDigest.getInstance("SHA-256")
        FileOutputStream(target).use { out ->
            out.write(head)
            digest.update(head)
            while (true) {
                val n = ArchiveNative.nativeRead(handle, buffer)
                if (n < 0) return null
                if (n == 0) break
                out.write(buffer, 0, n)
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun drain(handle: Long, buffer: ByteArray) {
        while (ArchiveNative.nativeRead(handle, buffer) > 0) {
            // 跳过不需要的条目内容
        }
    }

    // ---- 在线字幕源：索引与按需下载 ----

    /** 启动读最近一次导入结果：失败明细重启后仍在明细表；坏档当没记录，不堵启动。 */
    private fun loadLastImport() {
        val rows = runCatching {
            if (lastImportFile.isFile) decodeSubpackImportRows(lastImportFile.readText(Charsets.UTF_8))
            else emptyList()
        }.getOrDefault(emptyList())
        if (rows.isNotEmpty()) _state.update { it.copy(lastImport = rows) }
    }

    /** 持久化最近一次导入结果：临时文件写完改名，读者不见写一半的；空列表删档。 */
    private fun saveLastImport(rows: List<SubpackImportRow>) {
        runCatching {
            if (rows.isEmpty()) {
                lastImportFile.delete()
            } else {
                val temp = File(app.filesDir, "subpack-last-import.json.tmp")
                temp.writeText(encodeSubpackImportRows(rows), Charsets.UTF_8)
                if (!temp.renameTo(lastImportFile)) {
                    lastImportFile.writeText(encodeSubpackImportRows(rows), Charsets.UTF_8)
                    temp.delete()
                }
            }
        }
    }

    /** 启动读索引缓存：原文文件 + meta（ETag/检查时间），解析失败当没缓存。 */
    private fun loadIndexCache() {
        val meta = runCatching {
            Json.parse(indexMetaFile.readText(Charsets.UTF_8)).obj()
        }.getOrNull()
        indexEtag = meta?.str("etag") ?: ""
        indexCheckedAt = meta?.long("checkedAt") ?: 0L
        val index = runCatching {
            OnlineSubRules.parseIndex(indexFile.readText(Charsets.UTF_8))
        }.getOrNull()
        onlineIndex = index
        publishIndex(index)
    }

    private fun publishIndex(index: OnlineSubRules.Index?) {
        _onlineState.update {
            it.copy(
                loaded = true,
                version = index?.version ?: "",
                updatedAt = index?.updatedAt ?: "",
                checkedAt = indexCheckedAt,
                aiWorks = index?.aiCodes?.size ?: 0,
                manualWorks = index?.manualCodes?.size ?: 0,
                codes = index?.allCodes ?: emptySet(),
            )
        }
    }

    private fun saveIndexMeta() {
        runCatching {
            indexMetaFile.writeText(
                Json.write(mapOf("etag" to indexEtag, "checkedAt" to indexCheckedAt)),
                Charsets.UTF_8,
            )
        }
    }

    /** 索引过期（1 小时）且开关开时后台刷新；进入 ASMRONE 与启动都走这里，单飞防重复。 */
    fun ensureOnlineFresh() {
        if (!onlineEnabled) return
        if (OnlineSubRules.isStale(indexCheckedAt, System.currentTimeMillis())) {
            scope.launch(Dispatchers.IO) { refreshOnlineIndex(force = false) }
        }
    }

    /** 设置页「立即刷新」。 */
    fun refreshOnlineNow() {
        scope.launch(Dispatchers.IO) { refreshOnlineIndex(force = true) }
    }

    /**
     * 刷新索引：浏览器式请求头（服务器只放行这种请求，真机探针实测），
     * 带已知 version（?v=）与 ETag 条件请求，304 只更新检查时间。
     * 失败保留旧索引，只记 lastError 供设置页手动刷新时显示，不打扰播放。
     */
    suspend fun refreshOnlineIndex(force: Boolean): Boolean {
        if (!onlineEnabled) return false
        val job = synchronized(refreshLock) {
            refreshJob?.takeIf { it.isActive } ?: scope.async(Dispatchers.IO) {
                doRefreshOnlineIndex(force)
            }.also { refreshJob = it }
        }
        return runCatching { job.await() }.getOrDefault(false)
    }

    private fun doRefreshOnlineIndex(force: Boolean): Boolean {
        _onlineState.update { it.copy(refreshing = true) }
        try {
            val knownVersion = onlineIndex?.version.orEmpty()
            val url = if (!force && knownVersion.isNotEmpty()) {
                OnlineSubRules.INDEX_URL + "?v=" + java.net.URLEncoder.encode(knownVersion, "UTF-8")
            } else {
                OnlineSubRules.INDEX_URL
            }
            val request = Request.Builder().url(url).apply {
                OnlineSubRules.HEADERS.forEach { (name, value) -> header(name, value) }
                if (indexEtag.isNotEmpty()) header("If-None-Match", indexEtag)
                if (force) header("Cache-Control", "no-cache")
            }.build()
            onlineClient().newCall(request).execute().use { response ->
                if (response.code == 304) {
                    indexCheckedAt = System.currentTimeMillis()
                    saveIndexMeta()
                    publishIndex(onlineIndex)
                    _onlineState.update { it.copy(lastError = null) }
                    return true
                }
                check(response.isSuccessful) { "HTTP ${response.code}" }
                val bytes = response.body?.byteStream()?.readCapped(MAX_INDEX_BYTES)
                    ?: error(app.getString(R.string.subpack_repository_bytes_1))
                val text = bytes.toString(Charsets.UTF_8)
                val index = OnlineSubRules.parseIndex(text) ?: error(app.getString(R.string.subpack_repository_index_1))
                // 原文整份替换落盘（临时文件改名，进程被杀不留半份）
                val temp = File(app.filesDir, "online-subs-index.json.tmp")
                temp.writeText(text, Charsets.UTF_8)
                if (!temp.renameTo(indexFile)) {
                    indexFile.writeText(text, Charsets.UTF_8)
                    temp.delete()
                }
                onlineIndex = index
                indexEtag = response.header("ETag") ?: ""
                indexCheckedAt = System.currentTimeMillis()
                saveIndexMeta()
                publishIndex(index)
                _onlineState.update { it.copy(lastError = null) }
                return true
            }
        } catch (e: Exception) {
            _onlineState.update {
                it.copy(lastError = app.getString(R.string.subpack_repository_temp_2, e.message ?: e.javaClass.simpleName))
            }
            return false
        } finally {
            _onlineState.update { it.copy(refreshing = false) }
        }
    }

    /** 在线源专用客户端：共用连接池，超时放宽，不走 HTTP 磁盘缓存（索引/字幕自己落盘）。 */
    private fun onlineClient() = http.client(10, 30).newBuilder().cache(null).build()

    private fun java.io.InputStream.readCapped(cap: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            check(out.size() + read <= cap) { app.getString(R.string.subpack_repository_read_1) }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    /** 在线来源包（人工/AI 各一个单例包）：没有就建，名字即菜单标签。 */
    private fun ensureOnlinePack(kind: OnlineSubRules.Kind): Long = mutationLock.withLock {
        val db = dbHelper.writableDatabase
        db.query(
            "packs", arrayOf("id"), "kind = ?", arrayOf(packKind(kind)), null, null, "id ASC",
        ).use { c -> if (c.moveToFirst()) return@withLock c.getLong(0) }
        db.insert(
            "packs", null,
            ContentValues().apply {
                put("name", app.getString(kind.labelRes))
                put("works", 0)
                put("importedAt", System.currentTimeMillis())
                put("bytes", 0L)
                put("kind", packKind(kind))
            },
        )
    }

    /**
     * 确保某作品某 kind 的在线字幕已缓存：已缓存直接 true；否则按索引
     * 目录顺序逐个尝试下载 zip（大小上限 + PK 魔数校验），走现有导入
     * 管线存入在线来源包。单飞防重复；失败记原因、冷却期内不自动重试
     * （[force] 为菜单手动点选/重试，绕过冷却）。返回是否已缓存可用。
     */
    suspend fun ensureOnline(code: String, kind: OnlineSubRules.Kind, force: Boolean): Boolean {
        val normalized = OnlineSubRules.normalizeCode(code) ?: return false
        if (!onlineEnabled) return false
        if (kind in cachedKinds(normalized)) return true
        // 下载落盘等启动回收完成；代次在此刻捕获，清缓存后开始的
        // 下载是新代次照常进行，清之前开始的落盘时中止
        startupCleanup.await()
        val generation = onlineCacheGeneration.get()
        // 索引还没拉到（冷启动先播放/点选）：先刷新一次再判定目录
        if (onlineIndex == null) refreshOnlineIndex(force = false)
        val key = downloadKey(normalized, kind)
        if (!force) {
            val failedAt = downloadFailures[key]?.first ?: 0L
            if (System.currentTimeMillis() - failedAt < DOWNLOAD_COOLDOWN_MS) return false
        }
        // 懒启动 + putIfAbsent：任务可能极快完成并在 finally 里移除自己，
        // computeIfAbsent 会把已完成的任务又登记回去，之后永远等到旧结果
        val newJob = scope.async(Dispatchers.IO, start = kotlinx.coroutines.CoroutineStart.LAZY) {
            _onlineState.update { it.copy(downloading = it.downloading + key) }
            try {
                downloadOnline(normalized, kind, generation)
            } finally {
                _onlineState.update { it.copy(downloading = it.downloading - key) }
                inflight.remove(key)
            }
        }
        val existing = inflight.putIfAbsent(key, newJob)
        val job = if (existing != null) {
            newJob.cancel()
            existing
        } else {
            newJob.start()
            newJob
        }
        return runCatching { job.await() }.getOrDefault(false)
    }

    private fun downloadOnline(
        code: String,
        kind: OnlineSubRules.Kind,
        generation: Int,
    ): Boolean {
        val key = downloadKey(code, kind)
        val dirs = onlineIndex?.dirsFor(kind, code).orEmpty()
        if (dirs.isEmpty()) {
            downloadFailures[key] = System.currentTimeMillis() to app.getString(R.string.subpack_repository_dirs_1)
            return false
        }
        var lastError = app.getString(R.string.subpack_repository_last_error_1)
        for (dir in dirs) {
            val temp = File.createTempFile("online-sub", ".zip", app.cacheDir)
            try {
                val request = Request.Builder().url(OnlineSubRules.zipUrl(dir, code)).apply {
                    OnlineSubRules.HEADERS.forEach { (name, value) -> header(name, value) }
                }.build()
                onlineClient().newCall(request).execute().use { response ->
                    check(response.isSuccessful) { "HTTP ${response.code}" }
                    val bytes = response.body?.byteStream()?.readCapped(MAX_ZIP_BYTES)
                        ?: error(app.getString(R.string.subpack_repository_bytes_1))
                    check(
                        SubpackRules.archiveKind(bytes.copyOf(minOf(8, bytes.size))) ==
                            SubpackRules.ArchiveKind.ZIP,
                    ) { app.getString(R.string.subpack_repository_bytes_2) }
                    temp.writeBytes(bytes)
                }
                // 清缓存后旧代次下载到此为止：不建包、不落盘、不记失败
                if (generation != onlineCacheGeneration.get()) {
                    throw CacheClearedException(app.getString(R.string.subpack_repository_cache_cleared_exception_1))
                }
                val packId = ensureOnlinePack(kind)
                // 外层名带编号：包内文件名没有编号时靠它归属这部作品。
                // 先导入暂存区，发布时整部替换旧缓存：失败不留半成品行，
                // 包里串入的其他作品行在发布时一并丢弃
                val session = importIntoPack(
                    allocateTempPackId(), listOf(temp.absolutePath), "$code.zip", code,
                    onlineGeneration = generation,
                )
                val imported = session.importedNames.filter { it.first == code }
                if (imported.isEmpty()) {
                    rollbackSession(session)
                    error(app.getString(R.string.subpack_repository_imported_1))
                }
                publishOnlineWork(session, packId, code, generation)
                downloadFailures.remove(key)
                refresh()
                return true
            } catch (e: CacheClearedException) {
                downloadFailures.remove(key)
                return false
            } catch (e: Exception) {
                lastError = e.message ?: e.javaClass.simpleName
            } finally {
                temp.delete()
            }
        }
        downloadFailures[key] = System.currentTimeMillis() to lastError
        return false
    }

    /**
     * 发布在线单部字幕：一个事务里删该作品旧缓存行、把暂存行改挂
     * 在线包、丢弃暂存区里串入的其他作品行、重算包部数/占用。
     * 代次已变（清过缓存）或在线包已被删时回滚暂存并抛
     * [CacheClearedException]，行绝不写进已删 packId。旧行文件
     * 在事务后按引用计数+预留复查删（与新行/本地包共享的保留）。
     */
    private fun publishOnlineWork(
        session: ImportSession,
        packId: Long,
        code: String,
        generation: Int,
    ) {
        val stalePaths = try {
            mutationLock.withLock {
                if (generation != onlineCacheGeneration.get()) {
                    throw CacheClearedException(app.getString(R.string.subpack_repository_cache_cleared_exception_1))
                }
                val db = dbHelper.writableDatabase
                val packExists = db.query(
                    "packs", arrayOf("id"), "id = ?", arrayOf(packId.toString()),
                    null, null, null,
                ).use { it.moveToFirst() }
                if (!packExists) throw CacheClearedException(app.getString(R.string.subpack_repository_cache_cleared_exception_1))
                val paths = mutableListOf<String>()
                db.beginTransaction()
                try {
                    // 旧缓存行与串入的其他作品暂存行：收集路径后删行
                    db.query(
                        "subs", arrayOf("path"), "packId = ? AND code = ?",
                        arrayOf(packId.toString(), code), null, null, null,
                    ).use { c -> while (c.moveToNext()) paths += c.getString(0) }
                    db.query(
                        "subs", arrayOf("path"), "packId = ? AND code != ?",
                        arrayOf(session.packId.toString(), code), null, null, null,
                    ).use { c -> while (c.moveToNext()) paths += c.getString(0) }
                    db.delete(
                        "subs", "packId = ? AND code = ?",
                        arrayOf(packId.toString(), code),
                    )
                    db.delete(
                        "subs", "packId = ? AND code != ?",
                        arrayOf(session.packId.toString(), code),
                    )
                    db.execSQL(
                        "UPDATE subs SET packId = ? WHERE packId = ?",
                        arrayOf<Any>(packId, session.packId),
                    )
                    val works = db.rawQuery(
                        "SELECT COUNT(DISTINCT code) FROM subs WHERE packId = ?",
                        arrayOf(packId.toString()),
                    ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
                    db.update(
                        "packs",
                        ContentValues().apply {
                            put("works", works)
                            put("bytes", packBytes(db, packId))
                            put("importedAt", System.currentTimeMillis())
                        },
                        "id = ?",
                        arrayOf(packId.toString()),
                    )
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                paths
            }
        } catch (e: Exception) {
            rollbackSession(session)
            throw e
        }
        session.releaseReservations(deleteUnreferenced = false)
        deleteUnreferencedFiles(stalePaths)
    }

    private companion object {
        /** 启动孤儿回收延迟（自选数值）：首帧后 3 秒再跑，不与首屏抢 IO。 */
        const val STARTUP_CLEANUP_DELAY_MS = 3_000L
        const val MAX_DEPTH = 8
        const val MAX_SUBTITLE_BYTES = 8 * 1024 * 1024
        /** 批量写库每事务行数。 */
        const val BATCH_SIZE = 2000
        /** 并行内层包在途上限（临时文件数）。 */
        const val MAX_INFLIGHT = 32
        /** 失败明细逐项保留上限（每包）：计数精确，超出项数界面按差值提示。 */
        const val MAX_FAILURE_DETAILS = 200
        /** 在线索引大小上限（实测约 300KB，防异常膨胀）。 */
        const val MAX_INDEX_BYTES = 8 * 1024 * 1024
        /** 在线单部 zip 大小上限（实测十几 KB 量级，多轨大包留足余量）。 */
        const val MAX_ZIP_BYTES = 32 * 1024 * 1024
        /** 在线下载失败冷却：期内不自动重试，菜单手动点选可强制重试。 */
        const val DOWNLOAD_COOLDOWN_MS = 10L * 60 * 1000
    }
}
