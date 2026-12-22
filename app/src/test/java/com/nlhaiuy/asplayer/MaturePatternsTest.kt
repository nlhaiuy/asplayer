package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.AccountScope
import com.nlhaiuy.asplayer.core.PlaybackClock
import com.nlhaiuy.asplayer.core.SearchSyntax
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MaturePatternsTest {
    @Test fun accountScopeSeparatesAccountAndHost() {
        val a = AccountScope.of("https://api.asmr.one/", "alice")
        val b = AccountScope.of("https://api.asmr.one", "bob")
        val guest = AccountScope.of("https://api.asmr.one", null)
        val otherHost = AccountScope.of("https://mirror.example", "alice")
        assertEquals("h:https://api.asmr.one|a:alice", a)
        assertTrue(a != b && a != guest && a != otherHost)
        // 同一空间切回来键不变：数据还在
        assertEquals(AccountScope.cacheKey(a, "marks|marked"),
            AccountScope.cacheKey(AccountScope.of("https://api.asmr.one/", "alice"), "marks|marked"))
        assertTrue(AccountScope.cacheKey(a, "fav") != AccountScope.cacheKey(b, "fav"))
    }

    @Test fun playbackClockExtrapolatesWithSpeed() {
        // 锚点 10s，2 秒后 1.5 倍速 → 13s
        assertEquals(13_000L, PlaybackClock.positionAt(10_000, 1_000, 3_000, 1.5f, true))
        // 暂停/缓冲不推算
        assertEquals(10_000L, PlaybackClock.positionAt(10_000, 1_000, 9_000, 1.5f, false))
        // 不超过总时长、不为负
        assertEquals(12_000L, PlaybackClock.positionAt(10_000, 0, 10_000, 1f, true, durationMs = 12_000))
        assertEquals(0L, PlaybackClock.positionAt(-5, 0, 0, 1f, true))
    }

    @Test fun nextCueDelayAccountsForSpeed() {
        val starts = listOf(0L, 5_000L, 12_000L)
        assertEquals(3_000L, PlaybackClock.nextCueDelayMs(starts, 2_000, 1f))
        assertEquals(1_500L, PlaybackClock.nextCueDelayMs(starts, 2_000, 2f))
        assertNull(PlaybackClock.nextCueDelayMs(starts, 12_000, 1f))
        assertNull(PlaybackClock.nextCueDelayMs(starts, 2_000, 0f))
    }

    @Test fun blacklistRefiltersLocallyById() {
        // 规则变化只重新过滤已缓存条目：挡/放行按 id/uuid 精确匹配，白名单优先
        val works = listOf(
            Triple(listOf("496"), "71522", listOf("uuid-a")),
            Triple(listOf("46"), "1005704", listOf("uuid-b")),
        )
        fun visible(block: String, allow: String) = works.filter { (tags, circle, vas) ->
            !SearchSyntax.blockedById(
                SearchSyntax.parse(block), SearchSyntax.parse(allow), tags, circle, vas,
            )
        }
        assertEquals(2, visible("", "").size)
        assertEquals(1, visible(SearchSyntax.token("tag", "x", "496"), "").size)
        assertEquals(2, visible(SearchSyntax.token("tag", "x", "496"), SearchSyntax.token("tag", "x", "496")).size)
        assertEquals(1, visible(SearchSyntax.token("va", "x", "uuid-b"), "").size)
        assertFalse(SearchSyntax.ruleAppliesTo("emoe"))
        assertTrue(SearchSyntax.ruleAppliesTo("asmr"))
    }
}
