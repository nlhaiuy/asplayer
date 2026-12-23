package com.nlhaiuy.asplayer.data

import android.app.Application
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.nlhaiuy.asplayer.core.SubpackChoice
import com.nlhaiuy.asplayer.core.SubpackRules
import com.nlhaiuy.asplayer.core.Track
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 已导入的一个字幕包。[bytes] 为该包字幕文件占用（与他包共享的文件在各包都计）。 */
data class SubpackInfo(
    val id: Long,
    val name: String,
    val works: Int,
    val importedAt: Long,
    val bytes: Long = 0L,
)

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
)

/**
 * 本地字幕包：导入 zip/rar/7z（含分卷、包中包递归），按作品编号建索引，
 * 播放 ASMRONE 且站内无字幕时补缺。字幕文本落 filesDir/subpacks/<编号>/，
 * 索引在 SQLite（包与条目两表）。同一作品多来源并存（按包区分，
 * 默认用最近导入的来源，字幕菜单可切换）；增量导入按内容哈希跳过
 * 未变的内层包与字幕文件，只处理变化部分。
 */
class SubpackRepository(
    private val app: Application,
    private val scope: CoroutineScope,
) {
    private val root = File(app.filesDir, "subpacks")
    private val dbHelper = object : SQLiteOpenHelper(app, "subpacks.db", null, 3) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE packs(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, works INTEGER, importedAt INTEGER, bytes INTEGER)",
            )
            db.execSQL(
                "CREATE TABLE subs(code TEXT, name TEXT, path TEXT, packId INTEGER, hash TEXT, src TEXT, size INTEGER, " +
                    "PRIMARY KEY(code, name, packId))",
            )
            db.execSQL("CREATE INDEX subs_code ON subs(code)")
            db.execSQL("CREATE INDEX subs_src ON subs(src)")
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
            if (old < 3) {
                // v3 占用落库：每行字幕文件大小与每包占用导入时写入，
                // 冷启动只读数字，不再遍历落盘文件算大小。旧行 -1 未知，
                // 升级后后台补算一次（见 refresh），不要求重新导入。
                db.execSQL("ALTER TABLE packs ADD COLUMN bytes INTEGER DEFAULT -1")
                db.execSQL("ALTER TABLE subs ADD COLUMN size INTEGER DEFAULT -1")
            }
        }
    }

    private val _state = MutableStateFlow(SubpackState())
    val state: StateFlow<SubpackState> = _state.asStateFlow()

    init {
        // WAL：导入批量写与界面读（徽标/详情查询）不互堵。
        dbHelper.setWriteAheadLoggingEnabled(true)
        scope.launch(Dispatchers.IO) {
            // 上次导入若中途被杀，延迟重建的索引可能缺失，启动时补齐。
            createIndexes()
            refresh()
        }
    }

    private fun dropIndexes() {
        val db = dbHelper.writableDatabase
        db.execSQL("DROP INDEX IF EXISTS subs_code")
        db.execSQL("DROP INDEX IF EXISTS subs_src")
    }

    private fun createIndexes() {
        val db = dbHelper.writableDatabase
        db.execSQL("CREATE INDEX IF NOT EXISTS subs_code ON subs(code)")
        db.execSQL("CREATE INDEX IF NOT EXISTS subs_src ON subs(src)")
    }

    /**
     * 读状态发布：只查数据库（包列表、编号集、占用聚合），不碰落盘文件。
     * 此前占用靠遍历全部字幕文件逐个 stat，且状态等全部算完才发布，
     * 冷启动徽标/设置摘要被文件遍历拖住；占用改导入时落库后这里全是索引查询。
     * 旧版本导入的行 size 未知（-1）：先发布当前状态，后台补算一次再发布。
     */
    private fun refresh() {
        val db = dbHelper.readableDatabase
        val packRows = mutableListOf<SubpackInfo>()
        db.query(
            "packs", arrayOf("id", "name", "works", "importedAt", "bytes"),
            null, null, null, null, "importedAt DESC",
        ).use { c ->
            while (c.moveToNext()) {
                packRows += SubpackInfo(
                    c.getLong(0), c.getString(1), c.getInt(2), c.getLong(3),
                    c.getLong(4).coerceAtLeast(0L),
                )
            }
        }
        val codes = mutableSetOf<String>()
        db.rawQuery("SELECT DISTINCT code FROM subs", null).use { c ->
            while (c.moveToNext()) codes += c.getString(0)
        }
        // 总占用去重路径（与他包共享的文件只算一次），各包占用含共享文件
        val totalBytes = db.rawQuery(
            "SELECT COALESCE(SUM(size), 0) FROM " +
                "(SELECT DISTINCT path, size FROM subs WHERE size >= 0)",
            null,
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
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
        refresh()
    }

    /** 某作品在各来源包中的字幕行：(来源, 文件名, 路径)，来源按导入时间新→旧。 */
    private fun rowsFor(code: String): List<Triple<SubpackRules.SourceFiles, String, String>> {
        val byPack = linkedMapOf<Long, Pair<SubpackRules.SourceFiles, MutableList<Pair<String, String>>>>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT s.packId, p.name, p.importedAt, s.name, s.path FROM subs s " +
                "JOIN packs p ON p.id = s.packId WHERE s.code = ? " +
                "ORDER BY p.importedAt DESC, s.packId DESC, s.name",
            arrayOf(code),
        ).use { c ->
            while (c.moveToNext()) {
                val packId = c.getLong(0)
                val entry = byPack.getOrPut(packId) {
                    SubpackRules.SourceFiles(packId, c.getString(1), c.getLong(2), emptyList()) to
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

    /**
     * 为 ASMRONE 曲目找字幕包字幕：多来源默认用最近导入的来源。
     * 返回 (file:// 地址, 文件名)；只在调用方确认是 ASMRONE 分区时使用，
     * 站内字幕优先由调用方保证。
     */
    fun lookup(track: Track): Pair<String, String>? {
        val code = track.code ?: return null
        val rows = rowsFor(code)
        if (rows.isEmpty()) return null
        val sources = rows.map { it.first }.distinctBy { it.packId }
        val (source, name) = SubpackRules.pickSource(track.fileName, sources) ?: return null
        val row = rows.first { it.first.packId == source.packId && it.second == name }
        if (!File(row.third).isFile) return null
        return File(row.third).toURI().toString() to row.second
    }

    /**
     * 字幕菜单用：各来源与当前音轨匹配的文件（可切换来源），
     * 以及包里有这部但没匹配上时的全部候选（诊断 + 手动选记住）。
     * 返回 (选项, 诊断文案)；包里没有这部时选项为空、诊断为 null。
     */
    fun choices(track: Track): Pair<List<SubpackChoice>, String?> {
        val code = track.code ?: return emptyList<SubpackChoice>() to null
        val rows = rowsFor(code)
        if (rows.isEmpty()) return emptyList<SubpackChoice>() to null
        val sources = rows.map { it.first }.distinctBy { it.packId }
        fun choice(source: SubpackRules.SourceFiles, name: String, matched: Boolean): SubpackChoice? {
            val row = rows.firstOrNull { it.first.packId == source.packId && it.second == name }
                ?: return null
            if (!File(row.third).isFile) return null
            return SubpackChoice(source.packName, name, File(row.third).toURI().toString(), matched)
        }
        val matched = sources.mapNotNull { source ->
            SubpackRules.match(track.fileName, source.names)?.let { choice(source, it, true) }
        }
        if (matched.isNotEmpty()) return matched to null
        val diagnosis = SubpackRules.diagnose(track.fileName, sources)
        val candidates = diagnosis.candidates.mapNotNull { (source, name) -> choice(source, name, false) }
        return candidates to
            "字幕包里有这部作品（${sources.size} 个来源），但没有与当前音轨「${track.fileName}」匹配的字幕，可手动选一份，选后会记住"
    }

    /** 某作品在各来源包中的字幕文件名（详情音轨行字幕标识判定用，匹配规则与播放一致）。 */
    fun sourcesFor(code: String): List<SubpackRules.SourceFiles> =
        rowsFor(code).map { it.first }.distinctBy { it.packId }

    fun deletePack(id: Long) {
        scope.launch(Dispatchers.IO) {
            val db = dbHelper.writableDatabase
            val paths = mutableListOf<String>()
            db.query("subs", arrayOf("path"), "packId = ?", arrayOf(id.toString()), null, null, null)
                .use { c -> while (c.moveToNext()) paths += c.getString(0) }
            db.delete("subs", "packId = ?", arrayOf(id.toString()))
            db.delete("packs", "id = ?", arrayOf(id.toString()))
            // 与他包共享的落盘文件（增量复用）只在无引用时才删
            paths.distinct().forEach { path ->
                val referenced = db.rawQuery(
                    "SELECT COUNT(*) FROM subs WHERE path = ?", arrayOf(path),
                ).use { c -> c.moveToFirst() && c.getInt(0) > 0 }
                if (!referenced) File(path).delete()
            }
            refresh()
        }
    }

    /** 导入用户选中的文件（真实路径，可多选）；分卷自动找齐同目录其余卷，逐个导入汇总结果。 */
    fun import(files: List<File>) {
        if (files.isEmpty() || _state.value.importing != null) return
        scope.launch(Dispatchers.IO) {
            val messages = mutableListOf<String>()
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
                messages += if (files.size > 1) {
                    "${file.name}：${result.getOrElse { e -> "导入失败：${e.message ?: "未知错误"}" }}"
                } else {
                    result.getOrElse { e -> "导入失败：${e.message ?: "未知错误"}" }
                }
                refresh()
            }
            } finally {
                createIndexes()
            }
            _state.update { it.copy(importing = null, message = messages.joinToString("\n")) }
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
    }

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
     * 一次导入的管线状态：去重缓存、批量写缓冲、并行内层包任务。
     *
     * 去重缓存导入开始时全表读一次进内存：增量判定（内层包哈希、
     * 同编号同名同内容）全走内存，不再每文件查一次库；本轮新行
     * 同步登记进缓存，未落库的行也能被后续重复条目复用。
     * 写库攒批：几千行一个事务提交，不逐行落盘。
     */
    private inner class ImportSession(val packId: Long) {
        val stats = Stats()
        val executor = Executors.newFixedThreadPool(
            Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
        )
        /** 限制在途内层包临时文件数；拿不到许可就内联处理，不阻塞、不死锁。 */
        val permits = Semaphore(MAX_INFLIGHT)
        private val futures = mutableListOf<Future<*>>()
        val firstError = AtomicReference<Exception?>(null)
        /** 待归因的解压错误：并行子任务未完成时产出数未定，排空后再判定。 */
        val pendingErrors = mutableListOf<Triple<FileCounter, Int, Pair<String, Int>>>()

        val cacheLock = Any()
        /** 内层包哈希 -> 该包字幕行（按编号+文件名去重）。 */
        val bySrc = mutableMapOf<String, LinkedHashMap<Pair<String, String>, CachedRow>>()
        /** (编号, 文件名, 内容哈希) -> 已落盘路径。 */
        val byContent = mutableMapOf<Triple<String, String, String>, String>()
        /** 已登记的 (编号, 文件名, 包) 行，增量复用计数口径与逐行 IGNORE 一致。 */
        val registered = mutableSetOf<Triple<String, String, Long>>()
        /** 本轮已预留/写出的落盘路径，重复条目不必 stat 等文件出现。 */
        val reservedPaths: MutableSet<String> = ConcurrentHashMap.newKeySet()

        private val batchLock = Any()
        private val batch = mutableListOf<SubRow>()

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

    private fun importBlocking(file: File): String {
        val siblings = file.parentFile?.list()?.toList().orEmpty()
        val (volumes, missing) = SubpackRules.collectVolumes(file.name, siblings)
        if (missing.isNotEmpty()) {
            return "缺分卷：第 ${missing.joinToString("、")} 卷，请把全部分卷放在同一文件夹"
        }
        val paths = volumes.map { File(file.parentFile, it).absolutePath }
        val db = dbHelper.writableDatabase
        val packId = db.insert(
            "packs", null,
            ContentValues().apply {
                put("name", file.name)
                put("works", 0)
                put("importedAt", System.currentTimeMillis())
                put("bytes", 0L)
            },
        )
        val session = ImportSession(packId)
        // 去重缓存全表读一次：之后增量判定全走内存，不逐文件查库。
        db.rawQuery("SELECT code, name, path, packId, hash, src, size FROM subs", null).use { c ->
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
        val stats = session.stats
        try {
            importArchive(paths, file.name, session, depth = 0, srcHash = "", FileCounter())
            session.drain()
            for ((counter, depth, errorAndRaw) in session.pendingErrors) {
                if (counter.count.get() > 0) continue
                val (error, encryptedRaw) = errorAndRaw
                when {
                    // 条目头加密时读不出任何条目，整包值此时才可信
                    SubpackRules.isEncryptedArchive(encryptedRaw) ->
                        stats.encrypted.incrementAndGet()
                    depth == 0 -> error("无法读取压缩包：$error")
                    else -> stats.failed.incrementAndGet()
                }
            }
            session.flush()
        } catch (e: Exception) {
            runCatching { session.drain() }
            session.discardBatch()
            db.delete("subs", "packId = ?", arrayOf(packId.toString()))
            db.delete("packs", "id = ?", arrayOf(packId.toString()))
            throw e
        } finally {
            session.executor.shutdown()
        }
        db.update(
            "packs",
            ContentValues().apply {
                put("works", stats.works.size)
                put("bytes", packBytes(db, packId))
            },
            "id = ?",
            arrayOf(packId.toString()),
        )
        return buildString {
            append("已导入 ${stats.works.size} 部、${stats.files.get()} 个字幕文件")
            if (stats.dropped.get() > 0) append("，无编号丢弃 ${stats.dropped.get()} 个")
            if (stats.encrypted.get() > 0) append("，加密跳过 ${stats.encrypted.get()} 个")
            if (stats.failed.get() > 0) append("，读取失败 ${stats.failed.get()} 个")
            if (stats.unchanged.get() > 0) append("，未变跳过 ${stats.unchanged.get()} 个")
        }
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
        check(handle != 0L) { "解压引擎初始化失败" }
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
                    drain(handle, buffer)
                    continue
                }
                // 先读一口内容按魔数/内容判定，不信扩展名：社区包常把
                // rar5/7z 改名 .zip，也有字幕文件扩展名伪装或缺失。
                val head = readHead(handle, buffer)
                if (head == null) {
                    stats.failed.incrementAndGet()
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
                            drain(handle, buffer)
                        } else {
                            // 扩展名伪装/缺失：按内容推断补上，播放解析靠扩展名分流
                            val name = if (SubpackRules.isSubtitleName(entryName)) {
                                entryName
                            } else {
                                "$entryName.${SubpackRules.subtitleKind(head)}"
                            }
                            saveSubtitle(handle, buffer, head, code, name, session, srcHash, localFiles)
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
                    session.pendingErrors += Triple(
                        localFiles, depth, error to ArchiveNative.nativeEncryptedRaw(handle),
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
        val rows = synchronized(session.cacheLock) {
            session.bySrc[hash]?.values?.toList()
        } ?: return false
        if (rows.isEmpty()) return false
        val contextCode = SubpackRules.codeOf(contextName)
        if (contextCode != null && rows.any { it.code != contextCode }) return false
        if (rows.any { it.path !in session.reservedPaths && !File(it.path).isFile }) return false
        val stats = session.stats
        val toAdd = mutableListOf<SubRow>()
        synchronized(session.cacheLock) {
            for (row in rows) {
                if (session.registered.add(Triple(row.code, row.name, session.packId))) {
                    toAdd += SubRow(
                        row.code, row.name, row.path, session.packId,
                        row.hash, hash, row.size, replace = false,
                    )
                }
                stats.works += row.code
            }
        }
        toAdd.forEach { session.addRow(it) }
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
        session: ImportSession,
        srcHash: String,
        localFiles: FileCounter,
    ) {
        val stats = session.stats
        val bytes = readEntry(handle, buffer, head)
        if (bytes == null) {
            stats.failed.incrementAndGet()
            return
        }
        val text = SubpackRules.decodeText(bytes)
        val utf8 = text.toByteArray(Charsets.UTF_8)
        val hash = SubpackRules.contentHash(utf8)
        // 增量：同编号同名同内容已落盘则复用文件，只登记本包来源行。
        // 判定与预留同锁：并行重复条目只有一个真正写文件，其余复用预留路径。
        var needWrite = false
        val targetPath = synchronized(session.cacheLock) {
            val existing = session.byContent[Triple(code, name, hash)]
            val path = if (existing != null &&
                (existing in session.reservedPaths || File(existing).isFile)
            ) {
                stats.unchanged.incrementAndGet()
                existing
            } else {
                // 存储名定长哈希带来源区分，原始名存索引供匹配：长音轨名不落盘
                // （ENAMETOOLONG），同一作品多来源同名文件互不覆盖
                needWrite = true
                File(File(root, code), SubpackRules.storageName(code, name, session.packId))
                    .absolutePath
            }
            session.byContent[Triple(code, name, hash)] = path
            session.reservedPaths += path
            session.registered += Triple(code, name, session.packId)
            if (srcHash.isNotEmpty()) {
                session.bySrc.getOrPut(srcHash) { linkedMapOf() }[code to name] =
                    CachedRow(code, name, path, hash, utf8.size.toLong())
            }
            path
        }
        if (needWrite) {
            val target = File(targetPath)
            target.parentFile?.mkdirs()
            target.writeText(text, Charsets.UTF_8)
        }
        session.addRow(
            SubRow(
                code, name, targetPath, session.packId,
                hash, srcHash, utf8.size.toLong(), replace = true,
            ),
        )
        stats.works += code
        stats.files.incrementAndGet()
        localFiles.add(1)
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

    private companion object {
        const val MAX_DEPTH = 8
        const val MAX_SUBTITLE_BYTES = 8 * 1024 * 1024
        /** 批量写库每事务行数。 */
        const val BATCH_SIZE = 2000
        /** 并行内层包在途上限（临时文件数）。 */
        const val MAX_INFLIGHT = 32
    }
}
