package com.nlhaiuy.asplayer.diagnostics

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import com.nlhaiuy.asplayer.R

/**
 * 诊断文件写到“下载/asplayer”，不进应用也能拿到。
 * Android 10 以下没有免权限写下载目录的接口，写到应用的外部文件目录。
 */
internal object DownloadFiles {
    /** 返回写出的文件地址，供 [overwrite] 改写。 */
    fun write(context: Context, name: String, text: String): Uri {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val dir = checkNotNull(context.getExternalFilesDir(null)) { context.getString(R.string.download_files_dir_1) }
            return Uri.fromFile(File(dir, name).apply { writeText(text) })
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/asplayer")
        }
        val resolver = context.contentResolver
        val uri = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)) { context.getString(R.string.download_files_uri_1) }
        overwrite(context, uri, text)
        return uri
    }

    fun overwrite(context: Context, uri: Uri, text: String) {
        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")) { context.getString(R.string.download_files_overwrite_1) }
            .use { it.write(text.toByteArray()) }
    }

    /** 名字以 [prefix] 开头的文本文件只保留最新 [keep] 份。 */
    fun prune(context: Context, prefix: String, keep: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            context.getExternalFilesDir(null)?.listFiles { f -> f.name.startsWith(prefix) && f.name.endsWith(".txt") }
                ?.sortedByDescending { it.name }?.drop(keep)?.forEach { it.delete() }
            return
        }
        val resolver = context.contentResolver
        val uris = mutableListOf<Uri>()
        resolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.RELATIVE_PATH} LIKE ? AND ${MediaStore.Downloads.DISPLAY_NAME} LIKE ?",
            arrayOf("${Environment.DIRECTORY_DOWNLOADS}/asplayer%", "$prefix%.txt"),
            "${MediaStore.Downloads.DATE_ADDED} DESC",
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
            while (cursor.moveToNext()) {
                uris += ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cursor.getLong(idColumn))
            }
        }
        uris.drop(keep).forEach { runCatching { resolver.delete(it, null, null) } }
    }
}
