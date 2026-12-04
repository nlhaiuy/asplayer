package com.nlhaiuy.asplayer.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document

data class Track(
    val uri: String,
    val title: String,
    val folderId: String,
    val folderName: String,
    val subtitleUri: String? = null,
    val coverUri: String? = null,
)

data class Album(val id: String, val name: String, val coverUri: String?, val tracks: List<Track>)

fun List<Track>.toAlbums(): List<Album> =
    groupBy { it.folderId }
        .map { (id, tracks) -> Album(id, tracks.first().folderName, tracks.first().coverUri, tracks) }
        .sortedWith(compareBy(Files.naturalOrder) { it.name })

/** 通过系统文件访问框架递归扫描用户选择的目录。 */
object Library {
    private data class Entry(val id: String, val name: String, val isDir: Boolean)

    fun scan(context: Context, roots: Collection<String>): List<Track> {
        val result = LinkedHashMap<String, Track>()
        for (root in roots) {
            val tree = Uri.parse(root)
            val rootId = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: continue
            val rootName = displayName(context, tree, rootId) ?: rootId.substringAfterLast('/').substringAfterLast(':')
            walk(context, tree, rootId, rootName, null, 0, result)
        }
        return result.values.toList()
    }

    private fun walk(
        context: Context,
        tree: Uri,
        dirId: String,
        dirName: String,
        inheritedCover: String?,
        depth: Int,
        out: MutableMap<String, Track>,
    ) {
        if (depth > 8) return
        val entries = children(context, tree, dirId)
        val files = entries.filterNot { it.isDir }.associateBy { it.name }
        fun uriOf(id: String) = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString()

        val folderImage = Files.pickCover(files.keys.filter(Files::isImage))
            ?.let { uriOf(files.getValue(it).id) }
        val audioNames = files.keys.filter(Files::isAudio).sortedWith(Files.naturalOrder)
        // 封面优先级：本目录图片 > 音频内嵌封面 > 上级目录图片
        val cover = folderImage
            ?: audioNames.take(3).firstNotNullOfOrNull { Covers.embedded(context, uriOf(files.getValue(it).id)) }
            ?: inheritedCover
        val subtitles = files.keys.filter(Files::isSubtitle)

        audioNames.forEach { name ->
            val uri = uriOf(files.getValue(name).id)
            out[uri] = Track(
                uri = uri,
                title = Files.title(name),
                folderId = uriOf(dirId),
                folderName = dirName,
                subtitleUri = Files.matchSubtitle(name, subtitles)?.let { uriOf(files.getValue(it).id) },
                coverUri = cover,
            )
        }
        entries.filter { it.isDir && !it.name.startsWith(".") }.forEach {
            walk(context, tree, it.id, it.name, folderImage ?: inheritedCover, depth + 1, out)
        }
    }

    private fun children(context: Context, tree: Uri, dirId: String): List<Entry> = runCatching {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        context.contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: continue
                    add(Entry(id, name, cursor.getString(2) == Document.MIME_TYPE_DIR))
                }
            }
        }.orEmpty()
    }.getOrDefault(emptyList())

    private fun displayName(context: Context, tree: Uri, id: String): String? = runCatching {
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        context.contentResolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    fun readSubtitle(context: Context, uri: String): List<Cue> = runCatching {
        context.contentResolver.openInputStream(Uri.parse(uri))?.use { input ->
            Vtt.parse(Vtt.decode(input.readBytes()))
        }.orEmpty()
    }.getOrDefault(emptyList())
}
