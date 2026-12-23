package com.nlhaiuy.asplayer.core

data class Cue(val startMs: Long, val endMs: Long, val text: String)

/** WebVTT、SRT、LRC 与 ASS 解析。 */
object Subtitles {
    private val timing = Regex(
        """^\s*((?:\d+:)?\d{1,2}:\d{2}[.,]\d{1,3})\s*-->\s*((?:\d+:)?\d{1,2}:\d{2}[.,]\d{1,3})"""
    )
    private val tag = Regex("<[^>]*>")
    private val lrcStamp = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\]""")

    fun parse(fileName: String, content: String): List<Cue> = when {
        fileName.endsWith(".lrc", ignoreCase = true) -> parseLrc(content)
        fileName.endsWith(".ass", ignoreCase = true) ||
            fileName.endsWith(".ssa", ignoreCase = true) -> parseAss(content)
        else -> parseTimed(content)
    }

    private fun lines(content: String) =
        content.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').split('\n')

    fun parseTimed(content: String): List<Cue> {
        val lines = lines(content)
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
                cues += Cue(toMs(match.groupValues[1]), toMs(match.groupValues[2]), text.joinToString("\n"))
            }
        }
        return cues.sortedBy { it.startMs }
    }

    fun parseLrc(content: String): List<Cue> {
        val entries = mutableListOf<Pair<Long, String>>()
        for (line in lines(content)) {
            val stamps = mutableListOf<Long>()
            var rest = line.trim()
            while (true) {
                val m = lrcStamp.find(rest)
                if (m == null || m.range.first != 0) break
                val (min, sec, fraction) = m.destructured
                stamps += min.toLong() * 60_000 + sec.toLong() * 1000 + fraction.padEnd(3, '0').toLong()
                rest = rest.substring(m.range.last + 1)
            }
            stamps.forEach { entries += it to rest.trim() }
        }
        val sorted = entries.sortedBy { it.first }
        return sorted.mapIndexedNotNull { index, (start, text) ->
            if (text.isEmpty()) null
            else Cue(start, sorted.getOrNull(index + 1)?.first ?: (start + 10_000), text)
        }
    }


    private val assTag = Regex("""\{[^}]*\}""")

    /** ASS/SSA：读 [Events] 的 Format 定列位，Dialogue 行取 Start/End/Text，去特效标签。 */
    fun parseAss(content: String): List<Cue> {
        val cues = mutableListOf<Cue>()
        var inEvents = false
        var startCol = 1
        var endCol = 2
        var textCol = 9
        for (raw in lines(content)) {
            val line = raw.trim()
            when {
                line.startsWith("[") -> inEvents = line.equals("[Events]", ignoreCase = true)
                !inEvents -> Unit
                line.startsWith("Format:", ignoreCase = true) -> {
                    val cols = line.substringAfter(':').split(',').map { it.trim().lowercase() }
                    startCol = cols.indexOf("start").takeIf { it >= 0 } ?: startCol
                    endCol = cols.indexOf("end").takeIf { it >= 0 } ?: endCol
                    textCol = cols.indexOf("text").takeIf { it >= 0 } ?: textCol
                }
                line.startsWith("Dialogue:", ignoreCase = true) -> {
                    val body = line.substringAfter(':')
                    // Text 列在最后且可含逗号：按列数切，前面的列逐个切、余下整段是 Text
                    val parts = body.split(',', limit = textCol + 1)
                    if (parts.size <= maxOf(startCol, endCol, textCol)) continue
                    val start = assTime(parts[startCol].trim()) ?: continue
                    val end = assTime(parts[endCol].trim()) ?: continue
                    val text = parts[textCol]
                        .replace(assTag, "")
                        .replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ")
                        .trim()
                    if (text.isNotEmpty()) cues += Cue(start, end, text)
                }
            }
        }
        return cues.sortedBy { it.startMs }
    }

    /** ASS 时间 h:mm:ss.cc（百分秒）。 */
    private fun assTime(value: String): Long? {
        val m = Regex("""^(\d+):(\d{2}):(\d{2})\.(\d{1,2})$""").matchEntire(value) ?: return null
        val (h, min, sec, cs) = m.destructured
        return h.toLong() * 3_600_000 + min.toLong() * 60_000 + sec.toLong() * 1000 +
            cs.padEnd(2, '0').toLong() * 10
    }

    /** 返回应高亮的下标（最后一条已开始的字幕），尚未开始时返回 -1。 */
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

    /** 悬浮歌词要显示的一句；没有字幕或还没到第一句时为空。 */
    fun floatingLine(cues: List<Cue>, positionMs: Long): String? =
        cues.getOrNull(indexAt(cues, positionMs))?.text?.takeIf { it.isNotBlank() }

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
