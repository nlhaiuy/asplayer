package com.nlhaiuy.asplayer.core

/** 逐字（音节）时间：卡拉 OK 填充的最小单位。 */
data class CueSyllable(val startMs: Long, val endMs: Long, val text: String)

data class Cue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    /** 逐字时间（增强 LRC / VTT 内联时间戳 / ASS 的 \k 标签）；无逐字时间的字幕为空。 */
    val syllables: List<CueSyllable> = emptyList(),
)

/** WebVTT、SRT、LRC（含增强 LRC 逐字）与 ASS/SSA（含 \k 逐字）解析。 */
object Subtitles {
    private val timing = Regex(
        """^\s*((?:\d+:)?\d{1,2}:\d{2}[.,]\d{1,3})\s*-->\s*((?:\d+:)?\d{1,2}:\d{2}[.,]\d{1,3})"""
    )
    private val tag = Regex("<[^>]*>")

    /** VTT 内联时间戳 <00:00:01.500> 或 <00:01.500>。 */
    private val inlineStamp = Regex("""<((?:\d+:)?\d{1,2}:\d{2}[.,]\d{1,3})>""")
    private val lrcStamp = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\]""")

    /** 增强 LRC 逐字标签 <mm:ss.xx>。 */
    private val lrcWordStamp = Regex("""<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>""")

    fun parse(fileName: String, content: String): List<Cue> = when {
        fileName.endsWith(".lrc", ignoreCase = true) -> parseLrc(content)
        fileName.endsWith(".ass", ignoreCase = true) ||
            fileName.endsWith(".ssa", ignoreCase = true) ||
            isAss(content) -> parseAss(content)
        else -> parseTimed(content)
    }

    /** 字幕内容形态：同步（含逐字）/ 纯文本（无时间轴，Sona plain lyrics）/ 空。 */
    sealed interface Content {
        data class Synced(val cues: List<Cue>) : Content
        data class Plain(val lines: List<String>) : Content
        data object Empty : Content
    }

    /**
     * 按内容判定形态（Sona 同机制）：同步解析非空即同步（混合文件无时间戳行丢弃）；
     * 为空且有可展示文本行即纯文本。ASS 不回退纯文本（结构行会泄漏）；
     * LRC 过滤信息标签，VTT/SRT 过滤头/块/序号行。
     */
    fun parseContent(fileName: String, content: String): Content {
        val cues = parse(fileName, content)
        if (cues.isNotEmpty()) return Content.Synced(cues)
        val lower = fileName.lowercase()
        if (lower.endsWith(".ass") || lower.endsWith(".ssa") || isAss(content)) return Content.Empty
        val plain = plainLines(fileName, content)
        return if (plain.isEmpty()) Content.Empty else Content.Plain(plain)
    }

    private val lrcInfoTag = Regex(
        """^\[(ti|ar|al|by|offset|length|re|ve|au|id|hash|sign|qq|total|language)\s*:.*\]$""",
        RegexOption.IGNORE_CASE,
    )

    private fun plainLines(fileName: String, content: String): List<String> {
        val lower = fileName.lowercase()
        val raw = lines(content).map { it.trim() }
        val filtered = when {
            lower.endsWith(".lrc") ->
                raw.filterNot { lrcInfoTag.matches(it) || lrcStamp.containsMatchIn(it) }
            lower.endsWith(".vtt") || lower.endsWith(".srt") -> {
                val out = mutableListOf<String>()
                var inBlock = false
                for (line in raw) {
                    when {
                        line.startsWith("WEBVTT", ignoreCase = true) -> Unit
                        line.isEmpty() -> inBlock = false
                        line.startsWith("NOTE", ignoreCase = true) ||
                            line.startsWith("STYLE", ignoreCase = true) ||
                            line.startsWith("REGION", ignoreCase = true) -> inBlock = true
                        inBlock -> Unit
                        line.all { it.isDigit() } -> Unit
                        timing.containsMatchIn(line) -> Unit
                        else -> out += unescape(line.replace(tag, "")).trim()
                    }
                }
                out
            }
            else -> raw
        }
        return filtered.map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun lines(content: String) =
        content.removePrefix("﻿").replace("\r\n", "\n").replace('\r', '\n').split('\n')

    private fun isAss(content: String): Boolean =
        content.contains("[Events]", ignoreCase = true) &&
            content.contains("Dialogue:", ignoreCase = true)

    fun parseTimed(content: String): List<Cue> {
        val lines = lines(content)
        val cues = mutableListOf<Cue>()
        var i = 0
        while (i < lines.size) {
            val match = timing.find(lines[i])
            i++
            if (match == null) continue
            val raw = mutableListOf<String>()
            while (i < lines.size && lines[i].isNotBlank() && timing.find(lines[i]) == null) {
                raw += lines[i]
                i++
            }
            val start = toMs(match.groupValues[1])
            val end = toMs(match.groupValues[2])
            // 逐字时间只认首行正文的内联时间戳；其余行作翻译整行显示（同 cuesToSyncedLyrics）
            val syllables = raw.firstOrNull()?.let { inlineSyllables(it, start, end) }.orEmpty()
            val text = raw.map { unescape(it.replace(tag, "")).trim() }
                .filter { it.isNotEmpty() }
            if (text.isNotEmpty()) {
                cues += Cue(start, end, text.joinToString("\n"), syllables)
            }
        }
        return cues.sortedBy { it.startMs }
    }

    /**
     * VTT 内联时间戳切逐字：<00:00:01.000>字<00:00:01.500>字。
     * 时间戳前的文本从 cue 开始唱；每段结束为下一段时间戳，末段到 cue 结束。
     * 没有内联时间戳返回空（整行计时）。
     */
    private fun inlineSyllables(line: String, cueStart: Long, cueEnd: Long): List<CueSyllable> {
        val stamps = inlineStamp.findAll(line).toList()
        if (stamps.isEmpty()) return emptyList()
        val segments = mutableListOf<Pair<Long, String>>()
        val head = unescape(line.substring(0, stamps.first().range.first).replace(tag, ""))
        if (head.isNotEmpty()) segments += cueStart to head
        stamps.forEachIndexed { index, match ->
            val from = match.range.last + 1
            val to = stamps.getOrNull(index + 1)?.range?.first ?: line.length
            val text = unescape(line.substring(from, to).replace(tag, ""))
            if (text.isNotEmpty()) segments += toMs(match.groupValues[1]) to text
        }
        return segments.mapIndexed { index, (start, text) ->
            val end = segments.getOrNull(index + 1)?.first ?: cueEnd
            CueSyllable(start, end.coerceAtLeast(start + 1), text)
        }
    }

    /**
     * LRC 的时间规则照 Sona（LyricsUtils.parseLyrics 与 buildSyncedLyrics）：
     * 整行计时的行，距下一个时间戳超过 3 秒只保持 4 秒（长间奏因此出呼吸点），否则到下一个时间戳前 1ms；
     * 逐字行到最后一个字唱完为止，没有收尾时间的末字最多唱 1 秒。
     * 空行不显示，但仍作为上一行的结束点。同一时间戳的多行合并，后面的行作翻译（Sona 会丢弃，这里保留）。
     */
    fun parseLrc(content: String): List<Cue> {
        val entries = mutableListOf<Triple<Long, String, List<CueSyllable>>>()
        for (line in lines(content)) {
            val stamps = mutableListOf<Long>()
            var rest = line.trim()
            while (true) {
                val m = lrcStamp.find(rest)
                if (m == null || m.range.first != 0) break
                stamps += lrcTime(m)
                rest = rest.substring(m.range.last + 1)
            }
            if (stamps.isEmpty()) continue
            // 增强 LRC：<mm:ss.xx>字<mm:ss.xx>字，逐字时间与正文一起取出
            val syllables = lrcSyllables(rest)
            val text = rest.replace(lrcWordStamp, "").replace(whitespace, " ").trim()
            // 一行多个时间戳：逐字时间属于第一个，其余整体平移
            stamps.forEach { time ->
                val shift = time - stamps.first()
                entries += Triple(
                    time,
                    text,
                    syllables.map {
                        it.copy(
                            startMs = it.startMs + shift,
                            endMs = if (it.endMs == OPEN_END) OPEN_END else it.endMs + shift,
                        )
                    },
                )
            }
        }
        val groups = entries.groupBy { it.first }.toSortedMap().entries.toList()
        return groups.mapIndexedNotNull { index, (start, group) ->
            val sung = group.filter { it.second.isNotEmpty() }
            if (sung.isEmpty()) return@mapIndexedNotNull null
            val text = sung.map { it.second }.distinct().joinToString("\n")
            val next = groups.getOrNull(index + 1)?.key
            val syllables = sung.first().third.map { syllable ->
                if (syllable.endMs != OPEN_END) {
                    syllable
                } else {
                    val limit = syllable.startMs + OPEN_WORD_MAX_MS
                    val end = minOf(next ?: limit, limit).coerceAtLeast(syllable.startMs + 1)
                    syllable.copy(endMs = end)
                }
            }
            val end = when {
                syllables.isNotEmpty() -> syllables.maxOf { it.endMs }
                next == null -> start + LRC_LINE_HOLD_MS
                next - start > LRC_GAP_MS -> minOf(next - 1, start + LRC_LINE_HOLD_MS)
                else -> (next - 1).coerceAtLeast(start + 1)
            }
            Cue(start, end.coerceAtLeast(start + 1), text, syllables)
        }
    }

    private fun lrcTime(match: MatchResult): Long {
        val (min, sec, fraction) = match.destructured
        return min.toLong() * 60_000 + sec.toLong() * 1000 + fraction.padEnd(3, '0').toLong()
    }

    /**
     * 增强 LRC 逐字标签切分；无标签返回空。每个字唱到下一个标签（空标签即收尾时间），
     * 没有后续标签的末字记为 [OPEN_END]。首个标签前的文字并入第一个字。
     */
    private fun lrcSyllables(rest: String): List<CueSyllable> {
        val stamps = lrcWordStamp.findAll(rest).toList()
        if (stamps.isEmpty()) return emptyList()
        var head = rest.substring(0, stamps.first().range.first).trimStart()
        val words = mutableListOf<CueSyllable>()
        stamps.forEachIndexed { index, match ->
            val to = stamps.getOrNull(index + 1)?.range?.first ?: rest.length
            val text = rest.substring(match.range.last + 1, to).replace(whitespace, " ")
            if (text.isBlank()) {
                // 只有空格的一段不单独计时，空格并到前一个字上，避免两个词粘在一起
                val last = words.lastOrNull()
                if (text.isNotEmpty() && last != null && !last.text.endsWith(" ")) {
                    words[words.lastIndex] = last.copy(text = last.text + " ")
                }
                return@forEachIndexed
            }
            val start = lrcTime(match)
            val end = stamps.getOrNull(index + 1)?.let { lrcTime(it).coerceAtLeast(start + 1) } ?: OPEN_END
            words += CueSyllable(start, end, head + text.trimStart())
            head = ""
        }
        if (words.isNotEmpty()) words[words.lastIndex] = words.last().let { it.copy(text = it.text.trimEnd()) }
        return words
    }

    private const val OPEN_END = -1L
    private const val OPEN_WORD_MAX_MS = 1_000L
    private const val LRC_GAP_MS = 3_000L
    private const val LRC_LINE_HOLD_MS = 4_000L
    private val whitespace = Regex("""\s+""")

    /**
     * ASS/SSA：[Events] 的 Format 定列序，Dialogue 行取 Start/End/Text；
     * {\k50} 等卡拉 OK 标签（厘秒）切逐字，\kf/\ko/\K 同义；其余覆盖标签剥除，
     * \N 换行、\h 空格。无 \k 标签的行整行计时。
     */
    fun parseAss(content: String): List<Cue> {
        val cues = mutableListOf<Cue>()
        var format: List<String>? = null
        var inEvents = false
        for (rawLine in lines(content)) {
            val line = rawLine.trim()
            when {
                line.startsWith("[") && line.endsWith("]") ->
                    inEvents = line.equals("[Events]", ignoreCase = true)
                !inEvents -> Unit
                line.startsWith("Format:", ignoreCase = true) ->
                    format = line.substringAfter(':').split(',').map { it.trim().lowercase() }
                line.startsWith("Dialogue:", ignoreCase = true) -> {
                    val columns = format ?: DEFAULT_ASS_FORMAT
                    val fields = splitAssFields(line.substringAfter(':'), columns.size)
                    if (fields.size < columns.size) continue
                    val start = assTime(fields[columns.indexOf("start")]) ?: continue
                    val end = assTime(fields[columns.indexOf("end")]) ?: continue
                    val rawText = fields[columns.indexOf("text")]
                    val syllables = assSyllables(rawText, start)
                    val text = assPlainText(rawText)
                    if (text.isNotEmpty()) cues += Cue(start, end, text, syllables)
                }
            }
        }
        return cues.sortedBy { it.startMs }
    }

    private val DEFAULT_ASS_FORMAT = listOf(
        "layer", "start", "end", "style", "name", "marginl", "marginr", "margine", "effect", "text",
    )

    /** 按列数切分，最后一列（Text）可含逗号。 */
    private fun splitAssFields(value: String, columns: Int): List<String> {
        val fields = mutableListOf<String>()
        var rest = value.trimStart()
        repeat(columns - 1) {
            val comma = rest.indexOf(',')
            if (comma < 0) return fields
            fields += rest.substring(0, comma).trim()
            rest = rest.substring(comma + 1)
        }
        fields += rest
        return fields
    }

    /** ASS 时间 H:MM:SS.cc（厘秒）。 */
    private fun assTime(value: String): Long? {
        val parts = value.trim().split(':')
        if (parts.size != 3) return null
        val h = parts[0].toLongOrNull() ?: return null
        val m = parts[1].toLongOrNull() ?: return null
        val secParts = parts[2].split('.')
        val s = secParts[0].toLongOrNull() ?: return null
        val cs = secParts.getOrNull(1)?.padEnd(2, '0')?.take(2)?.toLongOrNull() ?: 0L
        return ((h * 60 + m) * 60 + s) * 1000 + cs * 10
    }

    private val assOverride = Regex("""\{[^}]*\}""")
    private val assKaraoke = Regex("""\\[kK][fo]?(\d+)""")

    private fun assPlainText(raw: String): String = raw
        .replace(assOverride, "")
        .replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ")
        .lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")

    /**
     * \k 逐字：标签后的文本唱标签给的厘秒数，逐段累加。
     * 标签前的文本（无时长）并入首段；换行后文本作翻译，不进逐字。
     */
    private fun assSyllables(raw: String, cueStart: Long): List<CueSyllable> {
        val firstLine = raw.substringBefore("\\N").substringBefore("\\n")
        if (!assKaraoke.containsMatchIn(firstLine)) return emptyList()
        val syllables = mutableListOf<CueSyllable>()
        var cursor = cueStart
        var pendingHead = ""
        var index = 0
        while (index < firstLine.length) {
            val open = firstLine.indexOf('{', index)
            if (open < 0) {
                val text = firstLine.substring(index).replace("\\h", " ")
                if (text.isNotEmpty()) {
                    if (syllables.isEmpty()) {
                        pendingHead += text
                    } else {
                        val last = syllables.last()
                        syllables[syllables.lastIndex] = last.copy(text = last.text + text)
                    }
                }
                break
            }
            val head = firstLine.substring(index, open).replace("\\h", " ")
            if (head.isNotEmpty()) {
                if (syllables.isEmpty()) {
                    pendingHead += head
                } else {
                    val last = syllables.last()
                    syllables[syllables.lastIndex] = last.copy(text = last.text + head)
                }
            }
            val close = firstLine.indexOf('}', open)
            if (close < 0) break
            val block = firstLine.substring(open, close + 1)
            val karaoke = assKaraoke.find(block)
            index = close + 1
            if (karaoke == null) continue
            val durationMs = karaoke.groupValues[1].toLong() * 10
            val nextOpen = firstLine.indexOf('{', index).takeIf { it >= 0 } ?: firstLine.length
            val text = pendingHead + firstLine.substring(index, nextOpen).replace("\\h", " ")
            pendingHead = ""
            index = nextOpen
            if (text.isEmpty()) {
                cursor += durationMs
                continue
            }
            syllables += CueSyllable(cursor, (cursor + durationMs).coerceAtLeast(cursor + 1), text)
            cursor += durationMs
        }
        return syllables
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
