package com.nlhaiuy.asplayer.data

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

data class Cue(val startMs: Long, val endMs: Long, val text: String)

/** WebVTT 解析器，同时兼容 SRT 风格的逗号毫秒分隔。 */
object Vtt {
    private val timing = Regex(
        """^\s*((?:\d+:)?\d{1,2}:\d{2}[.,]\d{1,3})\s*-->\s*((?:\d+:)?\d{1,2}:\d{2}[.,]\d{1,3})"""
    )
    private val tag = Regex("<[^>]*>")

    fun parse(content: String): List<Cue> {
        val lines = content.removePrefix("﻿").replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val cues = mutableListOf<Cue>()
        var i = 0
        while (i < lines.size) {
            val match = timing.find(lines[i])
            i++
            if (match == null) continue
            val text = mutableListOf<String>()
            while (i < lines.size && lines[i].isNotBlank() && timing.find(lines[i]) == null) {
                val line = unescape(lines[i].replace(tag, "")).trim()
                if (line.isNotEmpty()) text += line
                i++
            }
            if (text.isNotEmpty()) {
                cues += Cue(
                    toMs(match.groupValues[1]),
                    toMs(match.groupValues[2]),
                    text.joinToString("\n")
                )
            }
        }
        return cues.sortedBy { it.startMs }
    }

    /** 返回 positionMs 时刻应高亮的字幕下标（最后一条已开始的字幕），尚未开始时返回 -1。 */
    fun indexAt(cues: List<Cue>, positionMs: Long): Int {
        var low = 0
        var high = cues.size - 1
        var result = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (cues[mid].startMs <= positionMs) {
                result = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return result
    }

    /** 悬浮歌词的两行内容：当前句与下一句；还没有歌词可显示时用标题占位。 */
    fun floatingLines(cues: List<Cue>, positionMs: Long, title: String): Pair<String, String?> {
        val index = indexAt(cues, positionMs)
        if (index < 0) return "♪ $title" to cues.firstOrNull()?.text
        return cues[index].text to cues.getOrNull(index + 1)?.text
    }

    /** 自动识别 UTF-8 / UTF-16 / Shift_JIS / GB18030。 */
    fun decode(bytes: ByteArray): String {
        if (bytes.size >= 2) {
            val a = bytes[0].toInt() and 0xFF
            val b = bytes[1].toInt() and 0xFF
            if (a == 0xFF && b == 0xFE) return String(bytes, Charsets.UTF_16LE).removePrefix("﻿")
            if (a == 0xFE && b == 0xFF) return String(bytes, Charsets.UTF_16BE).removePrefix("﻿")
        }
        strict(bytes, Charsets.UTF_8)?.let { return it.removePrefix("﻿") }
        // 日文字幕几乎必然含大量假名；GBK 文本按 Shift_JIS 解码则很少出现全角假名
        val japanese = strict(bytes, Charset.forName("Shift_JIS"))
        if (japanese != null) {
            val kana = japanese.count { it in 'ぁ'..'ヿ' }
            val nonAscii = japanese.count { it.code > 127 }
            if (nonAscii > 0 && kana * 4 >= nonAscii) return japanese
        }
        return String(bytes, Charset.forName("GB18030"))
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

    private fun toMs(value: String): Long {
        val parts = value.replace(',', '.').split(':')
        val seconds = parts.last().split('.')
        val s = seconds[0].toLong()
        val ms = seconds[1].padEnd(3, '0').toLong()
        val m = parts[parts.size - 2].toLong()
        val h = if (parts.size == 3) parts[0].toLong() else 0L
        return ((h * 60 + m) * 60 + s) * 1000 + ms
    }

    private fun unescape(s: String) = s
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&nbsp;", " ")
        .replace("&lrm;", "")
        .replace("&rlm;", "")
        .replace("&amp;", "&")
}
