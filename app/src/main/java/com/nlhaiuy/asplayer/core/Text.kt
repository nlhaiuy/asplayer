package com.nlhaiuy.asplayer.core

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale

object Text {
    private val shiftJis: Charset get() = Charset.forName("windows-31j")
    private val gb18030: Charset get() = Charset.forName("GB18030")

    /** 自动识别 UTF-8 / UTF-16 / Shift_JIS / GB18030。 */
    fun decode(bytes: ByteArray): String {
        if (bytes.size >= 2) {
            val a = bytes[0].toInt() and 0xFF
            val b = bytes[1].toInt() and 0xFF
            if (a == 0xFF && b == 0xFE) return String(bytes, Charsets.UTF_16LE).removePrefix("\uFEFF")
            if (a == 0xFE && b == 0xFF) return String(bytes, Charsets.UTF_16BE).removePrefix("\uFEFF")
        }
        strict(bytes, Charsets.UTF_8)?.let { return it.removePrefix("\uFEFF") }
        // 日文文本几乎必然含大量假名；GBK 文本按 Shift_JIS 解码则很少出现全角假名
        val japanese = strict(bytes, shiftJis)
        if (japanese != null) {
            val kana = japanese.count { it in 'ぁ'..'ヿ' }
            val nonAscii = japanese.count { it.code > 127 }
            if (nonAscii > 0 && kana * 4 >= nonAscii) return japanese
        }
        return String(bytes, gb18030)
    }

    private fun strict(bytes: ByteArray, charset: Charset): String? = try {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (e: CharacterCodingException) {
        null
    }

    private fun isCjk(c: Char) =
        c in '぀'..'ヿ' || c in '一'..'鿿' || c in '　'..'〿' || c in '＀'..'ﾟ'

    /**
     * 老音频标签常把 Shift_JIS / GBK / UTF-8 字节标成 Latin-1。
     * 只有还原结果明显是中日文时才替换，避免破坏正常的西文重音字母。
     */
    fun fixMojibake(value: String): String {
        if (value.none { it.code in 0x80..0xFF } || value.any { it.code > 0xFF }) return value
        val repaired = decode(value.toByteArray(Charsets.ISO_8859_1))
        val nonAscii = repaired.count { it.code > 127 }
        val cjk = repaired.count(::isCjk)
        return if (cjk >= 2 && cjk * 10 >= nonAscii * 8 && '�' !in repaired) repaired else value
    }

    /** 自然排序：track2 排在 track10 之前。 */
    val naturalOrder = Comparator<String> { a, b ->
        var i = 0
        var j = 0
        var result = 0
        while (result == 0 && i < a.length && j < b.length) {
            if (a[i].isDigit() && b[j].isDigit()) {
                var ei = i
                var ej = j
                while (ei < a.length && a[ei].isDigit()) ei++
                while (ej < b.length && b[ej].isDigit()) ej++
                val x = a.substring(i, ei).trimStart { Character.digit(it, 10) == 0 }
                val y = b.substring(j, ej).trimStart { Character.digit(it, 10) == 0 }
                result = if (x.length != y.length) x.length - y.length else x.compareTo(y)
                i = ei
                j = ej
            } else {
                result = a[i].lowercaseChar().compareTo(b[j].lowercaseChar())
                i++
                j++
            }
        }
        if (result != 0) result else (a.length - i) - (b.length - j)
    }

    fun time(ms: Long): String {
        val total = ms.coerceAtLeast(0) / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        val mm = m.toString().padStart(if (h > 0) 2 else 1, '0')
        val ss = s.toString().padStart(2, '0')
        return if (h > 0) "$h:$mm:$ss" else "$mm:$ss"
    }

    fun size(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / (1L shl 20).toDouble())
        else -> "${bytes / 1024} KB"
    }

    fun kHz(rate: Int): String =
        if (rate % 1000 == 0) "${rate / 1000} kHz" else String.format(Locale.US, "%.1f kHz", rate / 1000.0)
}
