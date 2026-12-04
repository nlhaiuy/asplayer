package com.nlhaiuy.asplayer.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.File
import java.security.MessageDigest

/** 提取音频内嵌封面并缓存；没有封面的文件也会记录，避免每次扫描重复读取。 */
object Covers {
    private const val MAX_SIZE = 1024

    fun embedded(context: Context, audioUri: String): String? {
        val dir = File(context.filesDir, "covers").apply { mkdirs() }
        val key = MessageDigest.getInstance("SHA-1").digest(audioUri.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val image = File(dir, "$key.jpg")
        val missing = File(dir, "$key.none")
        if (image.exists()) return Uri.fromFile(image).toString()
        if (missing.exists()) return null

        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, Uri.parse(audioUri))
            val bitmap = retriever.embeddedPicture?.let(::decode)
            if (bitmap == null) {
                missing.createNewFile()
                null
            } else {
                val temp = File(dir, "$key.tmp")
                temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                if (temp.renameTo(image)) Uri.fromFile(image).toString() else null
            }
        } catch (e: Exception) {
            // 读取失败可能是暂时的，下次扫描再试
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIZE) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
