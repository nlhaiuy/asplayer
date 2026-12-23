package com.nlhaiuy.asplayer.data

import android.app.Application
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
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

/** 已导入的一个字幕包。 */
data class SubpackInfo(val id: Long, val name: String, val works: Int, val importedAt: Long)

/** 字幕包状态：包列表、总部数、导入进度与最近一次结果。 */
data class SubpackState(
    val packs: List<SubpackInfo> = emptyList(),
    val totalWorks: Int = 0,
    val importing: String? = null,
    val message: String? = null,
)

/**
 * 本地字幕包：导入 zip/rar/7z（含分卷、包中包递归），按作品编号建索引，
 * 播放 ASMRONE 且站内无字幕时补缺。字幕文本落 filesDir/subpacks/<编号>/，
 * 索引在 SQLite（包与条目两表），重复导入同一编号覆盖旧条目。
 */
class SubpackRepository(
    private val app: Application,
    private val scope: CoroutineScope,
) {
    private val root = File(app.filesDir, "subpacks")
    private val dbHelper = object : SQLiteOpenHelper(app, "subpacks.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE packs(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, works INTEGER, importedAt INTEGER)",
            )
            db.execSQL(
                "CREATE TABLE subs(code TEXT, name TEXT, path TEXT, packId INTEGER, PRIMARY KEY(code, name))",
            )
            db.execSQL("CREATE INDEX subs_code ON subs(code)")
        }

        override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit
    }

    private val _state = MutableStateFlow(SubpackState())
    val state: StateFlow<SubpackState> = _state.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) { refresh() }
    }

    private fun refresh() {
        val db = dbHelper.readableDatabase
        val packs = mutableListOf<SubpackInfo>()
        db.query("packs", arrayOf("id", "name", "works", "importedAt"), null, null, null, null, "importedAt DESC")
            .use { c ->
                while (c.moveToNext()) {
                    packs += SubpackInfo(c.getLong(0), c.getString(1), c.getInt(2), c.getLong(3))
                }
            }
        val total = db.rawQuery("SELECT COUNT(DISTINCT code) FROM subs", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
        _state.update { it.copy(packs = packs, totalWorks = total) }
    }

    /**
     * 为 ASMRONE 曲目找字幕包字幕：返回 (file:// 地址, 文件名)。
     * 只在调用方确认是 ASMRONE 分区时使用；站内字幕优先由调用方保证。
     */
    fun lookup(track: Track): Pair<String, String>? {
        val code = track.code ?: return null
        val rows = mutableListOf<Pair<String, String>>()
        dbHelper.readableDatabase.query(
            "subs", arrayOf("name", "path"), "code = ?", arrayOf(code), null, null, "name",
        ).use { c ->
            while (c.moveToNext()) rows += c.getString(0) to c.getString(1)
        }
        if (rows.isEmpty()) return null
        val picked = SubpackRules.match(track.fileName, rows.map { it.first }) ?: return null
        val row = rows.first { it.first == picked }
        if (!File(row.second).isFile) return null
        return File(row.second).toURI().toString() to row.first
    }

    fun deletePack(id: Long) {
        scope.launch(Dispatchers.IO) {
            val db = dbHelper.writableDatabase
            val paths = mutableListOf<String>()
            db.query("subs", arrayOf("path"), "packId = ?", arrayOf(id.toString()), null, null, null)
                .use { c -> while (c.moveToNext()) paths += c.getString(0) }
            db.delete("subs", "packId = ?", arrayOf(id.toString()))
            db.delete("packs", "id = ?", arrayOf(id.toString()))
            paths.forEach { File(it).delete() }
            refresh()
        }
    }

    /** 导入用户选中的文件（真实路径）；分卷自动找齐同目录其余卷。 */
    fun import(file: File) {
        if (_state.value.importing != null) return
        scope.launch(Dispatchers.IO) {
            _state.update { it.copy(importing = file.name, message = null) }
            val result = runCatching { importBlocking(file) }
            _state.update {
                it.copy(
                    importing = null,
                    message = result.getOrElse { e -> "导入失败：${e.message ?: "未知错误"}" },
                )
            }
            refresh()
        }
    }

    private class Stats {
        val works = mutableSetOf<String>()
        var files = 0
        var dropped = 0
        var encrypted = 0
        var failed = 0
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
            },
        )
        val stats = Stats()
        val overwritten = mutableSetOf<String>()
        try {
            importArchive(paths, file.name, packId, stats, overwritten, depth = 0)
        } catch (e: Exception) {
            db.delete("subs", "packId = ?", arrayOf(packId.toString()))
            db.delete("packs", "id = ?", arrayOf(packId.toString()))
            throw e
        }
        db.update(
            "packs",
            ContentValues().apply { put("works", stats.works.size) },
            "id = ?",
            arrayOf(packId.toString()),
        )
        return buildString {
            append("已导入 ${stats.works.size} 部、${stats.files} 个字幕文件")
            if (stats.dropped > 0) append("，无编号丢弃 ${stats.dropped} 个")
            if (stats.encrypted > 0) append("，加密跳过 ${stats.encrypted} 个")
            if (stats.failed > 0) append("，读取失败 ${stats.failed} 个")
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
        overwritten: MutableSet<String>,
        depth: Int,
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
                                importArchive(
                                    listOf(temp.absolutePath), innerContext, packId, stats, overwritten, depth + 1,
                                )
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
                            saveSubtitle(handle, buffer, head, code, name, packId, stats, overwritten)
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

    private fun saveSubtitle(
        handle: Long,
        buffer: ByteArray,
        head: ByteArray,
        code: String,
        name: String,
        packId: Long,
        stats: Stats,
        overwritten: MutableSet<String>,
    ) {
        val bytes = readEntry(handle, buffer, head)
        if (bytes == null) {
            stats.failed++
            return
        }
        val text = SubpackRules.decodeText(bytes)
        val dir = File(root, code).apply { mkdirs() }
        val target = File(dir, sanitize(name))
        target.writeText(text, Charsets.UTF_8)
        val db = dbHelper.writableDatabase
        // 同一编号首次写入本包时清掉旧包条目（重复导入覆盖），本包内同名后到覆盖先到
        if (overwritten.add(code)) {
            val oldPaths = mutableListOf<String>()
            db.query(
                "subs", arrayOf("path"), "code = ? AND packId != ?",
                arrayOf(code, packId.toString()), null, null, null,
            ).use { c -> while (c.moveToNext()) oldPaths += c.getString(0) }
            db.delete("subs", "code = ? AND packId != ?", arrayOf(code, packId.toString()))
            oldPaths.filter { it != target.absolutePath }.forEach { File(it).delete() }
        }
        db.insertWithOnConflict(
            "subs", null,
            ContentValues().apply {
                put("code", code)
                put("name", name)
                put("path", target.absolutePath)
                put("packId", packId)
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

    private fun sanitize(name: String): String =
        name.replace(Regex("""[/\\:*?"<>|]"""), "_").ifBlank { "subtitle.lrc" }

    private companion object {
        const val MAX_DEPTH = 8
        const val MAX_SUBTITLE_BYTES = 8 * 1024 * 1024
    }
}
