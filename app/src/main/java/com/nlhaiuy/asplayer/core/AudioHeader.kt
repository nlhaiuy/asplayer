package com.nlhaiuy.asplayer.core

import java.io.EOFException
import java.io.InputStream

/** 从文件头读取源文件的真实规格（系统接口拿不到位深，WAV 的标签系统也不解析）。 */
data class AudioHeader(
    val container: String,
    val sampleRate: Int,
    val bitsPerSample: Int,
    val channels: Int,
    val isFloat: Boolean = false,
    val tags: Map<String, String> = emptyMap(),
) {
    companion object {
        /** 支持 FLAC、WAV、MP3；其他格式或损坏文件返回 null。 */
        fun read(input: InputStream): AudioHeader? = try {
            val head = input.bytes(4)
            when {
                head.ascii() == "fLaC" -> flac(input)
                head.ascii() == "RIFF" -> wav(input)
                head.ascii().startsWith("ID3") -> {
                    val rest = input.bytes(6)
                    var size = 0
                    for (k in 2..5) size = (size shl 7) or (rest[k].toInt() and 0x7F)
                    input.skipFully(size.toLong())
                    val next = input.bytes(4)
                    if (next.ascii() == "fLaC") flac(input) else mp3(next, input)
                }
                else -> mp3(head, input)
            }
        } catch (e: EOFException) {
            null
        }

        private fun flac(input: InputStream): AudioHeader? {
            val block = input.bytes(4)
            if (block[0].toInt() and 0x7F != 0) return null
            val info = input.bytes(34)
            var packed = 0L
            for (k in 10..17) packed = (packed shl 8) or (info[k].toLong() and 0xFF)
            val rate = (packed ushr 44).toInt()
            val channels = ((packed ushr 41).toInt() and 7) + 1
            val bits = ((packed ushr 36).toInt() and 31) + 1
            return AudioHeader("FLAC", rate, bits, channels)
        }

        private fun wav(input: InputStream): AudioHeader? {
            input.bytes(4)
            if (input.bytes(4).ascii() != "WAVE") return null
            var header: AudioHeader? = null
            val tags = HashMap<String, String>()
            // 标签块常在音频数据之后，跳过数据继续找
            for (chunk in 0 until 64) {
                val id: String
                val size: Long
                try {
                    id = input.bytes(4).ascii()
                    size = input.bytes(4).le(0, 4)
                } catch (e: EOFException) {
                    break
                }
                val padded = size + (size and 1)
                try {
                    if (id == "fmt " && size >= 16 && size <= 4096) {
                        val b = input.bytes(padded.toInt())
                        var format = b.le(0, 2).toInt()
                        if (format == 0xFFFE && size >= 26) format = b.le(24, 2).toInt()
                        header = AudioHeader(
                            "WAV",
                            sampleRate = b.le(4, 4).toInt(),
                            bitsPerSample = b.le(14, 2).toInt(),
                            channels = b.le(2, 2).toInt(),
                            isFloat = format == 3,
                        )
                    } else if (id == "LIST" && size >= 4 && size <= 65_536) {
                        info(input.bytes(padded.toInt()), size.toInt(), tags)
                    } else {
                        input.skipFully(padded)
                    }
                } catch (e: EOFException) {
                    break
                }
            }
            return header?.copy(tags = tags)
        }

        private fun info(b: ByteArray, size: Int, out: MutableMap<String, String>) {
            if (String(b, 0, 4, Charsets.ISO_8859_1) != "INFO") return
            val keys = mapOf("INAM" to "title", "IART" to "artist", "IPRD" to "album", "IGNR" to "genre", "ITRK" to "track")
            var p = 4
            while (p + 8 <= size) {
                val id = String(b, p, 4, Charsets.ISO_8859_1)
                val length = b.le(p + 4, 4).toInt()
                if (length < 0 || length > size - p - 8) return
                keys[id]?.let { key ->
                    val value = Text.decode(b.copyOfRange(p + 8, p + 8 + length)).trimEnd('\u0000').trim()
                    if (value.isNotEmpty()) out[key] = value
                }
                p += 8 + length + (length and 1)
            }
        }

        private fun mp3(first: ByteArray, input: InputStream): AudioHeader? {
            var window = 0
            for (b in first) window = (window shl 8) or (b.toInt() and 0xFF)
            // 标签后可能有填充字节，向后寻找第一个帧头
            for (k in 0 until 8192) {
                parseFrame(window)?.let { return it }
                val next = input.read()
                if (next < 0) return null
                window = (window shl 8) or next
            }
            return null
        }

        private fun parseFrame(h: Int): AudioHeader? {
            if (h ushr 21 != 0x7FF) return null
            val version = (h ushr 19) and 3
            val layer = (h ushr 17) and 3
            val bitrate = (h ushr 12) and 15
            val rateIndex = (h ushr 10) and 3
            if (version == 1 || layer != 1 || bitrate == 15 || bitrate == 0 || rateIndex == 3) return null
            val base = intArrayOf(44100, 48000, 32000)[rateIndex]
            val rate = when (version) {
                3 -> base
                2 -> base / 2
                else -> base / 4
            }
            val channels = if ((h ushr 6) and 3 == 3) 1 else 2
            return AudioHeader("MP3", rate, 0, channels)
        }

        private fun InputStream.bytes(n: Int): ByteArray {
            val result = ByteArray(n)
            var done = 0
            while (done < n) {
                val read = read(result, done, n - done)
                if (read < 0) throw EOFException()
                done += read
            }
            return result
        }

        private fun InputStream.skipFully(n: Long) {
            var left = n
            while (left > 0) {
                val skipped = skip(left)
                if (skipped > 0) {
                    left -= skipped
                } else {
                    if (read() < 0) throw EOFException()
                    left--
                }
            }
        }

        private fun ByteArray.ascii() = String(this, Charsets.ISO_8859_1)

        private fun ByteArray.le(offset: Int, length: Int): Long {
            var value = 0L
            for (k in length - 1 downTo 0) value = (value shl 8) or (this[offset + k].toLong() and 0xFF)
            return value
        }
    }
}
