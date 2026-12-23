package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.LruMap
import com.nlhaiuy.asplayer.core.PlaybackSchedule
import com.nlhaiuy.asplayer.core.SearchSyntax
import com.nlhaiuy.asplayer.core.WorkInfo
import com.nlhaiuy.asplayer.core.putBounded
import com.nlhaiuy.asplayer.data.WorkInfoRow
import com.nlhaiuy.asplayer.data.missingAtFrom
import com.nlhaiuy.asplayer.data.pickWorkInfos
import com.nlhaiuy.asplayer.ui.LyricLine
import com.nlhaiuy.asplayer.ui.LyricStep
import com.nlhaiuy.asplayer.ui.cardCoverPx
import com.nlhaiuy.asplayer.ui.currentStepIndex
import java.io.File
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第四批回归（审计 13/17/18/19/42/43/44）：性能改动的纯逻辑等价性。 */
class Batch4Test {

    // ---- 17 LRU ----

    @Test
    fun lruEvictsLeastRecentlyUsedNotCurrent() {
        val cache = LruMap<String, Int>(3)
        cache["a"] = 1
        cache["b"] = 2
        cache["c"] = 3
        // 正在显示的 a 被读过（最近使用），新条目进来淘汰最久未用的 b
        assertEquals(1, cache["a"])
        cache["d"] = 4
        assertEquals(3, cache.size)
        assertNull(cache["b"])
        assertEquals(listOf("c", "a", "d"), cache.keysSnapshot())
        // getOrPut 命中不重建、未命中才建；淘汰不影响已取出的引用
        var built = 0
        assertEquals(4, cache.getOrPut("d") { built++; 99 })
        assertEquals(0, built)
        assertEquals(5, cache.getOrPut("e") { built++; 5 })
        assertEquals(1, built)
        assertEquals(3, cache.size)
    }

    @Test
    fun putBoundedKeepsNewestAndRefreshesExisting() {
        var map = emptyMap<String, Int>()
        for (i in 1..5) map = map.putBounded("k$i", i, maxSize = 3)
        assertEquals(listOf("k3", "k4", "k5"), map.keys.toList())
        // 重写已有键移到最新端，不被下一次淘汰
        map = map.putBounded("k3", 33, maxSize = 3)
        map = map.putBounded("k6", 6, maxSize = 3)
        assertEquals(listOf("k5", "k3", "k6"), map.keys.toList())
        assertEquals(33, map["k3"])
    }

    // ---- 44 歌词二分 ----

    private fun step(startMs: Long): LyricStep =
        LyricStep.Line(LyricLine("行$startMs", null, startMs, startMs + 1_000))

    @Test
    fun currentStepIndexMatchesIndexOfLast() {
        val cases = listOf(
            emptyList(),
            listOf(step(0)),
            listOf(step(5_000)),
            listOf(step(0), step(1_000), step(1_000), step(3_000), step(3_000), step(9_000)),
            (0..50).map { step(it * 700L) },
        )
        for (steps in cases) {
            for (pos in listOf(-1L, 0L, 1L, 999L, 1_000L, 2_999L, 3_000L, 8_999L, 9_000L, 100_000L)) {
                val expected = steps.indexOfLast { it.startMs <= pos }.coerceAtLeast(0)
                assertEquals("steps=${steps.size} pos=$pos", expected, currentStepIndex(steps, pos))
            }
        }
        // 同 startMs 取最后一条、首行未开始落 0、恰好命中取该步
        val dup = listOf(step(1_000), step(1_000), step(2_000))
        assertEquals(1, currentStepIndex(dup, 1_000))
        assertEquals(0, currentStepIndex(dup, 500))
        assertEquals(2, currentStepIndex(dup, 2_000))
    }

    @Test
    fun countdownDelaySleepsToSecondBoundary() {
        // 显示向下取整到秒：剩余 1500 显示 1，501ms 后跨到 999 显示 0
        assertEquals(501L, PlaybackSchedule.countdownDelayMs(1_500))
        assertEquals(1L, PlaybackSchedule.countdownDelayMs(2_000))
        assertEquals(1_000L, PlaybackSchedule.countdownDelayMs(1_999))
        assertEquals(1_000L, PlaybackSchedule.countdownDelayMs(0))
        assertEquals(1_000L, PlaybackSchedule.countdownDelayMs(-5))
    }

    // ---- 42 黑白名单预解析 ----

    @Test
    fun ruleFilterMatchesBlockedById() {
        val block = SearchSyntax.token("tag", "甲", "11") + " " +
            SearchSyntax.token("circle", "乙社", "222") + " " +
            SearchSyntax.token("va", "丙", "uuid-3") + " 普通词"
        val allow = SearchSyntax.token("tag", "甲", "11")
        val filter = SearchSyntax.RuleFilter(block, allow)
        val cases = listOf(
            Triple(listOf("11"), null, emptyList<String>()), // 白名单优先放行
            Triple(emptyList(), "222", emptyList()),
            Triple(emptyList(), null, listOf("uuid-3")),
            Triple(listOf("99"), "888", listOf("uuid-9")),
            Triple(emptyList(), null, emptyList()),
        )
        for ((tags, circle, voices) in cases) {
            assertEquals(
                SearchSyntax.blockedById(
                    SearchSyntax.parse(block), SearchSyntax.parse(allow), tags, circle, voices,
                ),
                filter.blocked(tags, circle, voices),
            )
        }
        assertFalse(filter.blocked(listOf("11"), "222", emptyList()))
        assertTrue(filter.blocked(emptyList(), "222", emptyList()))
        // 无 id 词条不参与（与旧语义一致）
        val noId = SearchSyntax.RuleFilter(SearchSyntax.token("tag", "甲"), "")
        assertFalse(noId.blocked(listOf("11"), null, emptyList()))
    }

    // ---- 43 卡片封面尺寸 ----

    @Test
    fun cardCoverPxMatchesGridSpec() {
        // 360dp 宽：可用 328，Adaptive(156)+间距 12 → 2 列，格宽 (328-12)/2=158dp
        assertEquals(474 to 355, cardCoverPx(360, 3f))
        // 412dp 宽：可用 380，2 列，格宽 184dp；密度 2.625
        val (w, h) = cardCoverPx(412, 2.625f)
        assertEquals((184 * 2.625f).toInt(), w)
        assertEquals((184 * 3f / 4f * 2.625f).toInt(), h)
        // 窄屏至少 1 列不崩
        assertTrue(cardCoverPx(200, 2f).first > 0)
    }

    // ---- 19 批量合成等价 ----

    @Test
    fun pickWorkInfosMatchesPerCodeLookup() {
        val infoA = WorkInfo(code = "RJ1", title = "甲")
        val infoB = WorkInfo(code = "RJ2", title = "")
        val rows = listOf(
            WorkInfoRow("RJ1", "zh_CN", AppJson.encodeToString(infoA), 1),
            WorkInfoRow("RJ1", "ja_JP", AppJson.encodeToString(infoA.copy(title = "日文")), 1),
            WorkInfoRow("RJ2", "zh_CN", AppJson.encodeToString(infoB), 1),
            WorkInfoRow("RJ3", "zh_CN", null, 1),
            WorkInfoRow("RJ4", "zh_CN", "不是JSON", 1),
            WorkInfoRow("RJ5", "", null, 123),
        )
        val codes = listOf("RJ1", "RJ2", "RJ3", "RJ4", "RJ5", "RJ6")
        val picked = pickWorkInfos(rows, codes) { "zh_CN" }
        assertEquals(setOf("RJ1", "RJ2"), picked.keys)
        assertEquals("甲", picked["RJ1"]?.title)
        // 标题为空补 code（与旧 decode 一致）
        assertEquals("RJ2", picked["RJ2"]?.title)
        // locale 精确匹配：换语言取另一行
        assertEquals("日文", pickWorkInfos(rows, listOf("RJ1")) { "ja_JP" }["RJ1"]?.title)
    }

    @Test
    fun missingAtFromPrefersRoomRowThenLegacyFile() {
        val rows = listOf(WorkInfoRow("RJ5", "", null, 123))
        assertEquals(123L, missingAtFrom(rows, emptyMap(), "RJ5"))
        val legacy = File.createTempFile("RJ6", ".none")
        try {
            var imported = -1L
            val at = missingAtFrom(emptyList(), mapOf("RJ6.none" to legacy), "RJ6") { imported = it }
            assertEquals(legacy.lastModified(), at)
            assertEquals(legacy.lastModified(), imported)
        } finally {
            legacy.delete()
        }
        assertNull(missingAtFrom(emptyList(), emptyMap(), "RJ7"))
    }

    @Test
    fun rebuildThrottleCoalescesDuringFetch() {
        assertTrue(shouldRebuildDuringFetch(0, 10_000))
        assertFalse(shouldRebuildDuringFetch(10_000, 11_999))
        assertTrue(shouldRebuildDuringFetch(10_000, 12_000))
        assertTrue(shouldRebuildDuringFetch(10_000, 99_000))
    }

    // ---- 18 派生字段 ----

    @Test
    fun onlineUiStateDerivedFields() {
        val state = OnlineUiState(
            memberTotals = mapOf("marks|marked" to 3, "marks|listening" to 2, "fav" to 9),
        )
        assertEquals(mapOf("marked" to 3, "listening" to 2), state.progressCounts)
        assertEquals(0, state.onlineTotal)
        assertEquals("local", state.currentSource)
    }
}
