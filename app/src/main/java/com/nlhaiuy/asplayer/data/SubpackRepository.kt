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
        scope.launch(Dispatchers.IO) { refresh() }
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
            _state.update { it.copy(importing = null, message = messages.joinToString("\n")) }
            refresh()
        }
    }

    private class Stats {
        val works = mutableSetOf<String>()
        var files = 0
        var dropped = 0
        var encrypted = 0
        var failed = 0
        /** 增量跳过：内容未变的内层包/字幕文件数。 */
        var unchanged = 0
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
        val stats = Stats()
        try {
            importArchive(paths, file.name, packId, stats, depth = 0, srcHash = "")
        } catch (e: Exception) {
            db.delete("subs", "packId = ?", arrayOf(packId.toString()))
            db.delete("packs", "id = ?", arrayOf(packId.toString()))
            throw e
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
            append("已导入 ${stats.works.size} 部、${stats.files} 个字幕文件")
            if (stats.dropped > 0) append("，无编号丢弃 ${stats.dropped} 个")
            if (stats.encrypted > 0) append("，加密跳过 ${stats.encrypted} 个")
            if (stats.failed > 0) append("，读取失败 ${stats.failed} 个")
            if (stats.unchanged > 0) append("，未变跳过 ${stats.unchanged} 个")
        }
    }

    /**
     * 递归导入一个压缩包：字幕条目落盘建索引，内层压缩包先落临时文件再递归。
     * [contextName] 是外层文件名/路径，编号从条目路径与它共同提取。
     */
    private fun importArchive(
        paths: List<String>,
        contextName: String,
        packId: Long,
        stats: Stats,
        depth: Int,
        srcHash: String,
    ) {
        val handle = ArchiveNative.nativeOpen(paths.toTypedArray())
        check(handle != 0L) { "解压引擎初始化失败" }
        try {
            // 不做整包加密预判：读条目前 libarchive 只能回答「不知道」，
            // 加密按条目逐个判定（entry.encrypted），未加密条目照常导入。
            val filesBefore = stats.files
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val entry = ArchiveNative.nativeNext(handle) ?: break
                if (entry.directory) continue
                val entryPath = SubpackRules.decodeText(entry.pathBytes)
                val entryName = entryPath.substringAfterLast('/').substringAfterLast('\\')
                if (entry.encrypted) {
                    stats.encrypted++
                    drain(handle, buffer)
                    continue
                }
                // 先读一口内容按魔数/内容判定，不信扩展名：社区包常把
                // rar5/7z 改名 .zip，也有字幕文件扩展名伪装或缺失。
                val head = readHead(handle, buffer)
                if (head == null) {
                    stats.failed++
                    continue
                }
                val kind = SubpackRules.archiveKind(head)
                when {
                    kind != null && depth < MAX_DEPTH && !SubpackRules.isDocumentName(entryName) -> {
                        val temp = File.createTempFile("subpack", ".bin", app.cacheDir)
                        try {
                            val ok = copyEntry(handle, buffer, head, temp)
                            if (ok) {
                                val innerContext = "$contextName/$entryPath"
                                // 增量：内层包内容哈希已导入过则整包跳过解压，
                                // 只把已有条目登记到本包来源（文件共享不复制）
                                val hash = SubpackRules.contentHash(temp.readBytes())
                                if (!reuseInner(hash, innerContext, packId, stats)) {
                                    importArchive(
                                        listOf(temp.absolutePath), innerContext, packId, stats, depth + 1, hash,
                                    )
                                }
                            } else {
                                stats.failed++
                            }
                        } finally {
                            temp.delete()
                        }
                    }
                    SubpackRules.isSubtitleName(entryName) ||
                        SubpackRules.subtitleKind(head) != null -> {
                        val code = SubpackRules.codeOf(entryPath) ?: SubpackRules.codeOf(contextName)
                        if (code == null) {
                            stats.dropped++
                            drain(handle, buffer)
                        } else {
                            // 扩展名伪装/缺失：按内容推断补上，播放解析靠扩展名分流
                            val name = if (SubpackRules.isSubtitleName(entryName)) {
                                entryName
                            } else {
                                "$entryName.${SubpackRules.subtitleKind(head)}"
                            }
                            saveSubtitle(handle, buffer, head, code, name, packId, stats, srcHash)
                        }
                    }
                    else -> drain(handle, buffer)
                }
            }
            val error = ArchiveNative.nativeError(handle)
            if (error.isNotEmpty()) {
                when {
                    // 条目头加密时读不出任何条目，整包值此时才可信
                    stats.files == filesBefore &&
                        SubpackRules.isEncryptedArchive(ArchiveNative.nativeEncryptedRaw(handle)) ->
                        stats.encrypted++
                    stats.files == filesBefore && depth == 0 -> error("无法读取压缩包：$error")
                    stats.files == filesBefore && depth > 0 -> stats.failed++
                }
            }
        } finally {
            ArchiveNative.nativeClose(handle)
        }
    }

    /**
     * 增量复用：内层包哈希命中已有条目时，把条目登记到本包并计数，返回 true。
     * 外层名编号与已有条目编号不一致时不复用（同内容改名冒充另一部时按新包解）。
     */
    private fun reuseInner(hash: String, contextName: String, packId: Long, stats: Stats): Boolean {
        if (hash.isEmpty()) return false
        val db = dbHelper.writableDatabase
        val rows = mutableListOf<Array<String>>()
        db.rawQuery(
            "SELECT DISTINCT code, name, path, hash, size FROM subs WHERE src = ?",
            arrayOf(hash),
        ).use { c ->
            while (c.moveToNext()) rows += arrayOf(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4).toString())
        }
        if (rows.isEmpty()) return false
        val contextCode = SubpackRules.codeOf(contextName)
        if (contextCode != null && rows.any { it[0] != contextCode }) return false
        if (rows.any { !File(it[2]).isFile }) return false
        var added = 0
        for ((code, name, path, fileHash, fileSize) in rows) {
            val inserted = db.insertWithOnConflict(
                "subs", null,
                ContentValues().apply {
                    put("code", code)
                    put("name", name)
                    put("path", path)
                    put("packId", packId)
                    put("hash", fileHash)
                    put("src", hash)
                    put("size", fileSize.toLong())
                },
                SQLiteDatabase.CONFLICT_IGNORE,
            )
            if (inserted != -1L) added++
            stats.works += code
        }
        stats.files += added
        if (added > 0) stats.unchanged += added
        return true
    }

    private fun saveSubtitle(
        handle: Long,
        buffer: ByteArray,
        head: ByteArray,
        code: String,
        name: String,
        packId: Long,
        stats: Stats,
        srcHash: String,
    ) {
        val bytes = readEntry(handle, buffer, head)
        if (bytes == null) {
            stats.failed++
            return
        }
        val text = SubpackRules.decodeText(bytes)
        val db = dbHelper.writableDatabase
        val hash = SubpackRules.contentHash(text.toByteArray(Charsets.UTF_8))
        // 增量：同编号同名同内容已落盘则复用文件，只登记本包来源行
        val existingPath = db.rawQuery(
            "SELECT path FROM subs WHERE code = ? AND name = ? AND hash = ? LIMIT 1",
            arrayOf(code, name, hash),
        ).use { c -> if (c.moveToFirst()) c.getString(0) else null }
            ?.takeIf { File(it).isFile }
        val target = if (existingPath != null) {
            stats.unchanged++
            File(existingPath)
        } else {
            val dir = File(root, code).apply { mkdirs() }
            // 存储名定长哈希带来源区分，原始名存索引供匹配：长音轨名不落盘（ENAMETOOLONG），
            // 同一作品多来源同名文件互不覆盖
            File(dir, SubpackRules.storageName(code, name, packId)).also {
                it.writeText(text, Charsets.UTF_8)
            }
        }
        db.insertWithOnConflict(
            "subs", null,
            ContentValues().apply {
                put("code", code)
                put("name", name)
                put("path", target.absolutePath)
                put("packId", packId)
                put("hash", hash)
                put("src", srcHash)
                put("size", text.toByteArray(Charsets.UTF_8).size.toLong())
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
        stats.works += code
        stats.files++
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

    private fun copyEntry(handle: Long, buffer: ByteArray, head: ByteArray, target: File): Boolean {
        FileOutputStream(target).use { out ->
            out.write(head)
            while (true) {
                val n = ArchiveNative.nativeRead(handle, buffer)
                if (n < 0) return false
                if (n == 0) break
                out.write(buffer, 0, n)
            }
        }
        return true
    }

    private fun drain(handle: Long, buffer: ByteArray) {
        while (ArchiveNative.nativeRead(handle, buffer) > 0) {
            // 跳过不需要的条目内容
        }
    }

    private companion object {
        const val MAX_DEPTH = 8
        const val MAX_SUBTITLE_BYTES = 8 * 1024 * 1024
    }
}
