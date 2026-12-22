package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.AccountScope
import com.nlhaiuy.asplayer.core.PlaybackClock
import com.nlhaiuy.asplayer.core.PlaybackSchedule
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

    @Test fun emoeShelfKeySeparatesAccountSpaces() {
        val alice = AccountScope.shelfSiteKey("emoe", AccountScope.of("https://asmr.emoe.top", "alice"))
        val bob = AccountScope.shelfSiteKey("emoe", AccountScope.of("https://asmr.emoe.top", "bob"))
        val guest = AccountScope.shelfSiteKey("emoe", AccountScope.of("https://asmr.emoe.top", null))
        assertTrue(alice != bob && alice != guest && bob != guest)
        // 切回同一账号键不变：架子数据还在；旧无空间键与新键不同（迁移认领）
        assertEquals(alice, AccountScope.shelfSiteKey(
            "emoe", AccountScope.of("https://asmr.emoe.top/", "alice")))
        assertTrue(alice != "emoe")
        // 其他站点无账号，键不变
        assertEquals("jp", AccountScope.shelfSiteKey("jp", AccountScope.of("https://x", "alice")))
    }

    @Test fun playbackScheduleDelays() {
        // A-B 边界：2 倍速距 B 点 6 秒内容 → 3 秒后唤醒；已越过立即
        assertEquals(3_000L, PlaybackSchedule.delayUntilPosition(20_000, 14_000, 2f, true))
        assertEquals(0L, PlaybackSchedule.delayUntilPosition(20_000, 20_000, 1f, true))
        // 暂停不排（等播放事件重排）
        assertNull(PlaybackSchedule.delayUntilPosition(20_000, 14_000, 1f, false))
        assertNull(PlaybackSchedule.delayUntilPosition(20_000, 14_000, 0f, true))
        // 向上取整防提前唤醒
        assertEquals(2L, PlaybackSchedule.delayUntilPosition(1_003, 1_000, 2f, true))
        // 定点保存：5 秒间隔
        assertEquals(0L, PlaybackSchedule.saveDelayMs(0, 100_000))
        assertEquals(3_000L, PlaybackSchedule.saveDelayMs(100_000, 102_000))
        assertEquals(0L, PlaybackSchedule.saveDelayMs(100_000, 106_000))
        // 淡出音量
        assertEquals(1f, PlaybackSchedule.sleepVolume(60_000, 30_000))
        assertEquals(0.5f, PlaybackSchedule.sleepVolume(15_000, 30_000))
        assertEquals(0f, PlaybackSchedule.sleepVolume(0, 30_000))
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
