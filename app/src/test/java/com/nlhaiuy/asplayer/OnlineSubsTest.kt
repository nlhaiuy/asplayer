package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.OnlineSubRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 在线字幕源纯规则：索引解析去重、目录顺序、优先级判定、徽标/筛选。 */
class OnlineSubsTest {

    private val index = OnlineSubRules.parseIndex(
        """
        {"version":"5c52d391e181","updatedAt":"2026-12-18T12:20:50.212Z","sources":[
          {"key":"ai","label":"AI翻译","dir":"packages/","ids":["RJ01032464","BJ633449","RJ138490"]},
          {"key":"ai","label":"AI翻译","dir":"new1/","ids":["RJ01032464","VJ01000001"]},
          {"key":"manual","label":"人工翻译","dir":"manuals/","ids":["RJ01032464","RJ99999"]}
        ]}
        """.trimIndent(),
    )!!

    @Test
    fun parseIndexDedupesAndNormalizes() {
        assertEquals("5c52d391e181", index.version)
        assertEquals("2026-12-18T12:20:50.212Z", index.updatedAt)
        // AI 两目录重叠 RJ01032464 去重；RJ138490 保留 6 位，RJ99999 补零成 RJ099999
        assertEquals(
            setOf("RJ01032464", "BJ633449", "RJ138490", "VJ01000001"),
            index.aiCodes,
        )
        assertEquals(setOf("RJ01032464", "RJ099999"), index.manualCodes)
        assertEquals(5, index.allCodes.size)
    }

    @Test
    fun parseIndexRejectsNonIndex() {
        assertNull(OnlineSubRules.parseIndex("<html><title>Attention Required!</title></html>"))
        assertNull(OnlineSubRules.parseIndex("""{"version":"1","sources":[]}"""))
        assertNull(OnlineSubRules.parseIndex("""{"sources":[{"key":"ai","ids":[]}]}"""))
    }

    @Test
    fun dirsKeepIndexOrderForRetry() {
        assertEquals(
            listOf("packages/", "new1/"),
            index.dirsFor(OnlineSubRules.Kind.AI, "RJ01032464"),
        )
        assertEquals(
            listOf("manuals/"),
            index.dirsFor(OnlineSubRules.Kind.MANUAL, "RJ01032464"),
        )
        assertTrue(index.dirsFor(OnlineSubRules.Kind.AI, "RJ000001").isEmpty())
        assertEquals(
            "https://one.10071008.xyz/packages/BJ633449.zip",
            OnlineSubRules.zipUrl("packages/", "BJ633449"),
        )
    }

    @Test
    fun normalizeCodePadsAndRejects() {
        assertEquals("RJ099999", OnlineSubRules.normalizeCode("rj99999"))
        assertEquals("RJ01032464", OnlineSubRules.normalizeCode("RJ01032464"))
        assertEquals("BJ633449", OnlineSubRules.normalizeCode("BJ633449"))
        assertNull(OnlineSubRules.normalizeCode("没有编号"))
        assertNull(OnlineSubRules.normalizeCode(null))
    }

    @Test
    fun pendingKindFollowsPriority() {
        val manual = OnlineSubRules.Kind.MANUAL
        val ai = OnlineSubRules.Kind.AI
        // 有在线人工未缓存：本地包匹配上也要下人工（人工优先于本地包）
        assertEquals(
            manual,
            OnlineSubRules.pendingKind(index, "RJ01032464", emptySet(), localMatched = true),
        )
        // 人工已缓存、本地没匹配：下 AI 补缺
        assertEquals(
            ai,
            OnlineSubRules.pendingKind(index, "RJ01032464", setOf(manual), localMatched = false),
        )
        // 人工已缓存、本地匹配上：AI 不下（本地优先于 AI）
        assertNull(
            OnlineSubRules.pendingKind(index, "RJ01032464", setOf(manual), localMatched = true),
        )
        // 只有 AI 且本地没匹配：下 AI；本地匹配上不下
        assertEquals(
            ai,
            OnlineSubRules.pendingKind(index, "BJ633449", emptySet(), localMatched = false),
        )
        assertNull(
            OnlineSubRules.pendingKind(index, "BJ633449", emptySet(), localMatched = true),
        )
        // 索引里没有/无索引：不下
        assertNull(OnlineSubRules.pendingKind(index, "RJ000001", emptySet(), localMatched = false))
        assertNull(OnlineSubRules.pendingKind(null, "RJ01032464", emptySet(), localMatched = false))
    }

    @Test
    fun prefetchKindWorkLevel() {
        val manual = OnlineSubRules.Kind.MANUAL
        val ai = OnlineSubRules.Kind.AI
        // 站内无字幕 + 有人工：预下载人工
        assertEquals(
            manual,
            OnlineSubRules.prefetchKind(
                index, "RJ01032464", emptySet(),
                siteHasSubtitle = false, localHasWork = true,
            ),
        )
        // 站内有字幕：人工不预下载（站内优先）；本地包有这部 AI 也不下
        assertNull(
            OnlineSubRules.prefetchKind(
                index, "RJ01032464", emptySet(),
                siteHasSubtitle = true, localHasWork = true,
            ),
        )
        // 本地包没有 + 有 AI：预下载 AI
        assertEquals(
            ai,
            OnlineSubRules.prefetchKind(
                index, "BJ633449", emptySet(),
                siteHasSubtitle = true, localHasWork = false,
            ),
        )
        // 已缓存不重复下
        assertNull(
            OnlineSubRules.prefetchKind(
                index, "BJ633449", setOf(ai),
                siteHasSubtitle = false, localHasWork = false,
            ),
        )
    }

    @Test
    fun badgeAndFilter() {
        assertEquals(R.string.badge_local, OnlineSubRules.badge(localHas = true, onlineHas = true))
        assertEquals(R.string.badge_local, OnlineSubRules.badge(localHas = true, onlineHas = false))
        assertEquals(R.string.badge_online, OnlineSubRules.badge(localHas = false, onlineHas = true))
        assertNull(OnlineSubRules.badge(localHas = false, onlineHas = false))

        val local = setOf("RJ000001")
        val online = setOf("RJ000002")
        assertTrue(OnlineSubRules.subtitleVisible(true, "RJ000003", local, online))
        assertTrue(OnlineSubRules.subtitleVisible(false, "RJ000001", local, online))
        assertTrue(OnlineSubRules.subtitleVisible(false, "rj000002", local, online))
        assertFalse(OnlineSubRules.subtitleVisible(false, "RJ000003", local, online))
        // 开关关时调用方传空集：在线不计
        assertFalse(OnlineSubRules.subtitleVisible(false, "RJ000002", local, emptySet()))
    }

    @Test
    fun staleAfterOneHour() {
        val now = 10_000_000L
        assertTrue(OnlineSubRules.isStale(0L, now))
        assertFalse(OnlineSubRules.isStale(now - 59 * 60 * 1000, now))
        assertTrue(OnlineSubRules.isStale(now - 60 * 60 * 1000, now))
    }
}
