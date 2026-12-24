package com.nlhaiuy.asplayer.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.nlhaiuy.asplayer.core.AudioHeader
import com.nlhaiuy.asplayer.core.Extra
import com.nlhaiuy.asplayer.core.ExtraKind
import com.nlhaiuy.asplayer.core.Files
import com.nlhaiuy.asplayer.core.LibraryBuilder
import com.nlhaiuy.asplayer.core.Text
import com.nlhaiuy.asplayer.core.Track
import java.io.BufferedInputStream
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest

/** 根目录读不了的原因：没权限与路径不存在分开提示。 */
enum class ScanProblem { NO_PERMISSION, NOT_FOUND }

/**
 * 一次扫描的结果。[problems] 是读不了的根目录（文件夹名 to 原因），
 * 与“能读但里面没有音频”区分开：前者要提示用户，后者安静显示空状态。
 */
data class ScanResult(val snapshot: Snapshot, val problems: List<Pair<String, ScanProblem>>)

/** 只有读不了文件夹且一首没扫到时才弹窗；能读但为空不弹。返回弹窗文案，不弹为 null。 */
internal fun scanWarningMessage(problems: List<Pair<String, ScanProblem>>, trackCount: Int): List<com.nlhaiuy.asplayer.core.UiText>? {
    if (problems.isEmpty() || trackCount > 0) return null
    val parts = problems.distinct().map { (name, problem) ->
        when (problem) {
            ScanProblem.NO_PERMISSION -> com.nlhaiuy.asplayer.core.UiText.Res(com.nlhaiuy.asplayer.R.string.scan_no_permission, listOf(name))
            ScanProblem.NOT_FOUND -> com.nlhaiuy.asplayer.core.UiText.Res(com.nlhaiuy.asplayer.R.string.scan_not_found, listOf(name))
        }
    }
    return parts
}

/**
 * 递归扫描用户添加的目录。须在后台线程调用。
 * 根目录是绝对路径时直接读文件；是 content 地址时走系统文件访问框架。
 */
class Scanner {
    private data class Entry(val id: String, val name: String, val isDir: Boolean, val size: Long, val modified: Long)

    private class Run(val context: Context, val previousSnapshot: Snapshot) {
        val previous: Map<String, Track> = previousSnapshot.byUri
        val tracks = LinkedHashMap<String, Track>()
        val extras = LinkedHashMap<String, Extra>()
        val visited = HashSet<String>()
        val problems = mutableListOf<Pair<String, ScanProblem>>()
    }

    /** 大小和修改时间没变的文件直接沿用上次读到的标签。 */
    fun scan(context: Context, roots: Collection<String>, previous: Snapshot): ScanResult {
        val run = Run(context, previous)
        for (root in roots) {
            if (Storage.isPath(root)) {
                val dir = File(root)
                // 先判权限再判存在：没权限时 exists() 也返回假。
                // 读不了时保留上次的结果，避免资料库被清空。
                val problem = when {
                    !Storage.hasAccess(context) || (dir.exists() && !dir.canRead()) -> ScanProblem.NO_PERMISSION
                    !dir.isDirectory -> ScanProblem.NOT_FOUND
                    else -> null
                }
                if (problem != null) {
                    run.problems += dir.name to problem
                    keep(run, "${Uri.fromFile(dir)}/")
                } else {
                    walk(run, dir, dir.name, 0)
                }
                continue
            }
            val tree = Uri.parse(root)
            val rootId = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull()
            if (rootId == null) {
                run.problems += Uri.decode(root).substringAfterLast('/') to ScanProblem.NOT_FOUND
                keep(run, "$root/")
                continue
            }
            val rootName = displayName(context, tree, rootId) ?: rootId.substringAfterLast('/').substringAfterLast(':')
            walk(run, tree, rootId, rootName, 0)
        }
        val extras = run.extras.values.toList()
        val snapshot = Snapshot(LibraryBuilder.attachSubtitles(run.tracks.values.toList(), extras), extras)
        return ScanResult(snapshot, run.problems)
    }

    private fun walk(run: Run, tree: Uri, dirId: String, path: String, depth: Int) {
        if (depth > 8 || !run.visited.add("$tree|$dirId")) return
        val entries = try {
            children(run.context, tree, dirId)
        } catch (e: Exception) {
            // SecurityException 是授权被收回，FileNotFoundException 是文件夹没了
            val problem = if (e is FileNotFoundException) ScanProblem.NOT_FOUND else ScanProblem.NO_PERMISSION
            run.problems += path.substringBefore('/') to problem
            if (depth == 0) keep(run, "$tree/")
            return
        }
        if (entries == null) {
            // 查询返回空游标：根目录文档查不到按不存在处理，子目录直接跳过
            if (depth == 0) {
                run.problems += path to ScanProblem.NOT_FOUND
                keep(run, "$tree/")
            }
            return
        }
        for (entry in entries) {
            if (entry.name.startsWith(".")) continue
            if (entry.isDir) {
                walk(run, tree, entry.id, "$path/${entry.name}", depth + 1)
                continue
            }
            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, entry.id).toString()
            add(run, uri, entry, path)
        }
    }

    private fun walk(run: Run, dir: File, path: String, depth: Int) {
        if (depth > 8 || !run.visited.add(runCatching { dir.canonicalPath }.getOrDefault(dir.path))) return
        for (file in dir.listFiles().orEmpty().sortedBy { it.name }) {
            if (file.name.startsWith(".")) continue
            if (file.isDirectory) {
                walk(run, file, "$path/${file.name}", depth + 1)
                continue
            }
            val entry = Entry(file.path, file.name, false, file.length(), file.lastModified())
            add(run, Uri.fromFile(file).toString(), entry, path)
        }
    }

    private fun add(run: Run, uri: String, entry: Entry, path: String) {
        if (Files.isAudio(entry.name)) {
            val old = run.previous[uri]
            run.tracks[uri] = if (old != null && old.size == entry.size && old.modified == entry.modified) {
                old.copy(folderPath = path)
            } else {
                read(run.context, uri, entry, path)
            }
            return
        }
        val kind = when {
            Files.isImage(entry.name) -> ExtraKind.IMAGE
            Files.isSubtitle(entry.name) -> ExtraKind.SUBTITLE
            Files.isDocument(entry.name) -> ExtraKind.TEXT
            else -> return
        }
        run.extras[uri] = Extra(uri, entry.name, path, kind)
    }

    private fun keep(run: Run, prefix: String) {
        run.previousSnapshot.tracks.filter { it.uri.startsWith(prefix) }.forEach { run.tracks[it.uri] = it }
        run.previousSnapshot.extras.filter { it.uri.startsWith(prefix) }.forEach { run.extras[it.uri] = it }
    }

    private fun read(context: Context, uri: String, entry: Entry, path: String): Track {
        var track = Track(
            uri = uri,
            fileName = entry.name,
            folderPath = path,
            title = Files.base(entry.name),
            size = entry.size,
            modified = entry.modified,
        )
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, Uri.parse(uri))
            fun tag(key: Int) = retriever.extractMetadata(key)?.let(Text::fixMojibake)?.trim()?.takeIf { it.isNotEmpty() }
            fun number(key: Int) = tag(key)?.substringBefore('/')?.trim()?.toIntOrNull() ?: 0
            track = track.copy(
                title = tag(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: track.title,
                artist = tag(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                album = tag(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                albumArtist = tag(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                genre = tag(MediaMetadataRetriever.METADATA_KEY_GENRE),
                year = tag(MediaMetadataRetriever.METADATA_KEY_YEAR)
                    ?: tag(MediaMetadataRetriever.METADATA_KEY_DATE)?.take(4),
                composer = tag(MediaMetadataRetriever.METADATA_KEY_COMPOSER),
                trackNo = number(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER),
                discNo = number(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER),
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L,
                embeddedCover = retriever.embeddedPicture?.let { cover(context, it) },
            )
        } catch (e: Exception) {
            // 系统解析不了的文件仍按文件名收录
        } finally {
            runCatching { retriever.release() }
        }
        if (Files.ext(entry.name) == "wav") {
            val tags = header(context, uri)?.tags.orEmpty()
            track = track.copy(
                title = tags["title"] ?: track.title,
                artist = track.artist ?: tags["artist"],
                album = track.album ?: tags["album"],
                genre = track.genre ?: tags["genre"],
                trackNo = if (track.trackNo > 0) track.trackNo else tags["track"]?.toIntOrNull() ?: 0,
            )
        }
        return track
    }

    fun header(context: Context, uri: String): AudioHeader? = runCatching {
        context.contentResolver.openInputStream(Uri.parse(uri))?.let { stream ->
            BufferedInputStream(stream).use { AudioHeader.read(it) }
        }
    }.getOrNull()

    /** 内嵌封面按内容去重缓存，同一专辑只存一份。 */
    private fun cover(context: Context, bytes: ByteArray): String? = runCatching {
        val dir = File(context.filesDir, "covers").apply { mkdirs() }
        val key = MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }
        val image = File(dir, "e-$key.jpg")
        if (!image.exists()) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1280) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return@runCatching null
            image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        }
        Uri.fromFile(image).toString()
    }.getOrNull()

    private fun children(context: Context, tree: Uri, dirId: String): List<Entry>? {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId)
        val columns = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
        )
        return context.contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: continue
                    val dir = cursor.getString(2) == Document.MIME_TYPE_DIR
                    add(Entry(id, name, dir, cursor.getLong(3), cursor.getLong(4)))
                }
            }
        }
    }

    private fun displayName(context: Context, tree: Uri, id: String): String? = runCatching {
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        context.contentResolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    /**
     * 把 pdf 备成本地文件给 PdfRenderer 用（它要可随机读的文件描述符）：
     * 本地文件直接用原文件，content/在线地址复制到缓存（按地址哈希复用，上限 100MB）。
     * 须在后台线程调用；失败返回 null。
     */
    fun pdfFile(context: Context, uri: String): File? = runCatching {
        if (uri.startsWith("file://")) {
            Uri.parse(uri).path?.let { File(it) }?.takeIf { it.isFile }?.let { return@runCatching it }
        }
        val dir = File(context.cacheDir, "pdf").apply { mkdirs() }
        val name = MessageDigest.getInstance("SHA-256")
            .digest(uri.toByteArray()).joinToString("") { "%02x".format(it) } + ".pdf"
        val target = File(dir, name)
        if (target.isFile && target.length() > 0) return@runCatching target
        val stream = if (uri.startsWith("http")) {
            java.net.URL(uri).openConnection().apply { connectTimeout = 8_000; readTimeout = 30_000 }.getInputStream()
        } else {
            context.contentResolver.openInputStream(Uri.parse(uri))
        } ?: return@runCatching null
        val tmp = File(dir, "$name.tmp")
        stream.use { input ->
            tmp.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > 100_000_000L) {
                        tmp.delete()
                        return@runCatching null
                    }
                    output.write(buffer, 0, read)
                }
            }
        }
        if (tmp.length() == 0L || !tmp.renameTo(target)) {
            tmp.delete()
            null
        } else target
    }.getOrNull()

    fun readText(context: Context, uri: String): String? = runCatching {
        val stream = if (uri.startsWith("http")) {
            java.net.URL(uri).openConnection().apply { connectTimeout = 8_000; readTimeout = 15_000 }.getInputStream()
        } else {
            context.contentResolver.openInputStream(Uri.parse(uri))
        }
        stream?.use { input ->
            // 台本和字幕都很小，超大文件视为选错
            val bytes = input.readBytes()
            if (bytes.size > 2_000_000) null else Text.decode(bytes)
        }
    }.getOrNull()
}
