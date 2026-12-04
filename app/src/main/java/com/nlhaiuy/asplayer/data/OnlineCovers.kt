package com.nlhaiuy.asplayer.data

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** 按作品编号从 DLsite 图床获取封面，缓存到本地。须在后台线程调用。 */
object OnlineCovers {
    private fun file(context: Context, code: String) =
        File(File(context.filesDir, "covers").apply { mkdirs() }, "online-$code.jpg")

    fun codeOf(track: Track): String? = WorkCode.find(track.folderName)
        // 作品内常见“本编”“mp3”等子目录，编号在上级路径里
        ?: WorkCode.find(Uri.decode(track.folderId))

    /** 只替换空封面和从音频提取的封面，不覆盖用户目录里的图片。 */
    private fun replaceable(cover: String?) = cover == null || cover.startsWith("file:")

    fun apply(context: Context, tracks: List<Track>): List<Track> = tracks.map { track ->
        val cached = if (replaceable(track.coverUri)) codeOf(track)?.let { file(context, it) } else null
        if (cached != null && cached.exists()) track.copy(coverUri = Uri.fromFile(cached).toString()) else track
    }

    fun missing(context: Context, tracks: List<Track>): List<String> =
        tracks.filter { replaceable(it.coverUri) }
            .mapNotNull(::codeOf)
            .distinct()
            .filter { !file(context, it).exists() && !File(file(context, it).path + ".none").exists() }

    fun download(context: Context, code: String): Boolean {
        val target = file(context, code)
        val connection = URL(WorkCode.coverUrl(code)).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            when (connection.responseCode) {
                200 -> {
                    val bytes = connection.inputStream.use { it.readBytes() }
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    if (bounds.outWidth <= 0) return false
                    val temp = File(target.path + ".tmp")
                    temp.writeBytes(bytes)
                    temp.renameTo(target)
                }
                // 作品不存在则记下来，网络错误下次再试
                404 -> {
                    File(target.path + ".none").createNewFile()
                    false
                }
                else -> false
            }
        } catch (e: Exception) {
            false
        } finally {
            connection.disconnect()
        }
    }
}
