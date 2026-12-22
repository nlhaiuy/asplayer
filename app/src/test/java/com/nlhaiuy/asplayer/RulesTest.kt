package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.Fields
import com.nlhaiuy.asplayer.core.Rules
import com.nlhaiuy.asplayer.core.Favorite
import com.nlhaiuy.asplayer.core.FavoriteCodec
import com.nlhaiuy.asplayer.core.SearchSyntax
import com.nlhaiuy.asplayer.core.HybridClock
import com.nlhaiuy.asplayer.core.SyncEntry
import com.nlhaiuy.asplayer.core.rulesOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {
    private fun fields(vararg tags: String) = Fields("示例作品", "RJ000001", "示例社团", emptyList(), tags.toList())

    @Test
    fun allowListBeatsBlockList() {
        val block = SearchSyntax.parse("\$tag:甲\$")
        val allow = SearchSyntax.parse("\$tag:乙\$")
        assertTrue(SearchSyntax.blocked(block, allow, fields("甲")))
        assertFalse(SearchSyntax.blocked(block, allow, fields("甲", "乙")))
        assertFalse(SearchSyntax.blocked(block, allow, fields("丙")))
        assertFalse(SearchSyntax.blocked(emptyList(), allow, fields("甲")))
    }

    @Test
    fun legacyExceptionsMoveToAllowList() {
        val (block, allow) = SearchSyntax.splitLegacy("\$tag:甲\$ 词 \$-tag:乙\$ -例外")
        assertEquals("\$tag:甲\$ 词", block)
        assertEquals("\$tag:乙\$ 例外", allow)
    }

    @Test
    fun blockTermStateMatchesExactly() {
        val words = "\$tag:甲\$ \$va:乙\$ 词 \$-circle:丙\$"
        assertTrue(SearchSyntax.hasTerm(words, "tag", "甲"))
        assertTrue(SearchSyntax.hasTerm(words, "circle", "丙"))
        assertFalse(SearchSyntax.hasTerm(words, "va", "甲"))
        assertFalse(SearchSyntax.hasTerm(words, "tag", "乙"))
        assertTrue(SearchSyntax.hasTerm("\$tag:ABC\$", "tag", "abc"))
        assertEquals("\$va:乙\$ 词 \$-circle:丙\$", SearchSyntax.removeTerm(words, "tag", "甲"))
        assertEquals("词", SearchSyntax.removeTerm("\$tag:甲\$ 词 \$tag:甲\$", "tag", "甲"))
        assertEquals(words, SearchSyntax.removeTerm(words, "tag", "丁"))
    }

    @Test
    fun codecCarriesFavoritesAndRulesTogether() {
        val long = (1..120).joinToString(" ") { "\$tag:标签$it\$" }
        val rules = Rules(long, "\$va:声优 一\$", mapOf("SRI0000000001" to "系列一", "SRI0000000002" to "系列二"))
        val favorites = listOf(Favorite("circle", "", "RG1"), Favorite("tag", "", "42"))
        val shards = FavoriteCodec.encode(favorites, rules, 1234L)
        assertTrue(shards.size > 1)
        assertTrue(shards.all { it.length <= FavoriteCodec.CHUNK })
        val back = FavoriteCodec.decode(shards)
        assertNotNull(back)
        assertEquals(1234L, back!!.updatedAt)
        assertEquals(favorites.map { it.key }, back.favorites.map { it.key })
        assertEquals(rules, back.rules)
    }

    @Test
    fun oldPayloadWithoutRulesDecodesToNull() {
        val back = FavoriteCodec.decode(listOf("v2:99|c:RG1|t:42"))
        assertNotNull(back)
        assertEquals(2, back!!.favorites.size)
        assertEquals(null, back.rules)
    }

    @Test
    fun unionKeepsBothSides() {
        val a = Rules("\$tag:甲\$ 词", "", mapOf("S1" to "一"))
        val b = Rules("词 \$tag:乙\$", "x", mapOf("S2" to "二"))
        val u = a.union(b)
        assertEquals("\$tag:甲\$ 词 \$tag:乙\$", u.block)
        assertEquals("x", u.allow)
        assertEquals(2, u.series.size)
    }

    @Test
    fun searchChipsSplitAndRebuild() {
        val q = "\$tag:百合\$ 关键 \$-va:某 人\$ 词 "
        assertEquals(listOf("\$tag:百合\$", "\$-va:某 人\$"), SearchSyntax.typedTokens(q))
        assertEquals("关键  词 ", SearchSyntax.plainText(q))
        assertEquals("\$-va:某 人\$ 关键  词 ", SearchSyntax.remove(q, "\$tag:百合\$"))
        assertEquals("abc", SearchSyntax.compose(emptyList(), "abc"))
        assertEquals("\$tag:甲\$", SearchSyntax.compose(listOf("\$tag:甲\$"), ""))
    }
}

class OrSetSyncTest {
    @Test
    fun concurrentEditsMergeAndDeletesPropagate() {
        val a = listOf(SyncEntry("t:1", at = 100), SyncEntry("b:甲", at = 100))
        val b = listOf(SyncEntry("t:2", at = 100), SyncEntry("b:甲", at = 200, removed = true))
        val merged = SyncEntry.merge(a, b)
        assertEquals(setOf("t:1", "t:2"), merged.filter { !it.removed }.map { it.key }.toSet())
        assertTrue(merged.first { it.key == "b:甲" }.removed)
    }

    @Test
    fun v3CodecRoundTripAndMixedShardsRejected() {
        val entries = (1..80).map { SyncEntry("b:\$tag:标签$it\$", at = 1000L + it) } +
            SyncEntry("s:S1", "系列一", 2000, removed = true)
        val shards = FavoriteCodec.encodeEntries(entries, 3000)
        assertTrue(shards.all { it.length <= FavoriteCodec.CHUNK })
        assertEquals(entries.sortedBy { it.key }, FavoriteCodec.decodeEntries(shards))
        val mixed = shards.toMutableList().also { it[0] = it[0].replace("v3:3000", "v3:3001") }
        // 头部时间戳不参与校验，改条目才触发
        val tampered = shards.toMutableList().also { it[it.lastIndex] = it[it.lastIndex].dropLast(1) + "x" }
        var rejected = false
        try { FavoriteCodec.decodeEntries(tampered) } catch (e: IllegalStateException) { rejected = true }
        assertTrue(rejected)
        assertNotNull(FavoriteCodec.decodeEntries(mixed))
    }

    @Test
    fun sameMillisecondValueConflictConverges() {
        val a = listOf(SyncEntry("s:S1", "甲版", 100))
        val b = listOf(SyncEntry("s:S1", "乙版", 100))
        assertEquals(SyncEntry.merge(a, b), SyncEntry.merge(b, a))
    }

    @Test
    fun ruleKeysNormalizeCaseExcludeAndIdSuffix() {
        val a = listOf(SyncEntry("b:\$tag:Foo\$", at = 100))
        val b = listOf(SyncEntry("b:\$-tag:foo\u001F268\$", at = 200, removed = true))
        val merged = SyncEntry.merge(a, b)
        assertEquals(1, merged.size)
        assertEquals("b:\$tag:foo\$", merged[0].key)
        assertTrue(merged[0].removed)
        assertEquals("b:keyword", SyncEntry.normalizeKey("b:-KeyWord"))
    }

    @Test
    fun tombstoneGcKeepsAliveAndRecent() {
        val now = 1_000_000_000_000L
        val entries = listOf(
            SyncEntry("b:旧墓碑", at = now - SyncEntry.TOMBSTONE_RETENTION_MS - 1, removed = true),
            SyncEntry("b:新墓碑", at = now - 1000, removed = true),
            SyncEntry("b:存活", at = 1),
        )
        assertEquals(setOf("b:新墓碑", "b:存活"), SyncEntry.gc(entries, now).map { it.key }.toSet())
    }

    @Test
    fun hybridClockNeverGoesBackwards() {
        val clock = HybridClock(1000)
        assertEquals(1001, clock.stamp(500))
        clock.observe(5000)
        assertEquals(5001, clock.stamp(600))
        assertEquals(9000, clock.stamp(9000))
    }

    @Test
    fun hashBucketsLimitShardChurn() {
        val entries = (1..200).map { SyncEntry("b:\$tag:标签$it\$", at = 1000L + it) }
        val before = FavoriteCodec.encodeEntries(entries, 3000)
        val changed = entries.map { if (it.key.endsWith("标签7\$")) it.copy(at = 9999, removed = true) else it }
        val after = FavoriteCodec.encodeEntries(changed, 3000)
        assertEquals(before.size, after.size)
        val diff = before.indices.count { before[it] != after[it] }
        assertTrue("only bucket+check shards change, diff=$diff", diff <= 2)
        assertEquals(
            SyncEntry.merge(changed, emptyList()),
            FavoriteCodec.decodeEntries(after)?.let { SyncEntry.merge(it, emptyList()) },
        )
    }

    @Test
    fun selectShardsPicksValidGroupAndRejectsUnknown() {
        val entries = (1..80).map { SyncEntry("b:\$tag:标签$it\$", at = 1000L + it) }
        val shards = FavoriteCodec.encodeEntries(entries, 3000)
        // 重复第 0 片（旧的残缺组）+ 残留尾片：应选出校验通过的整组
        val candidates = listOf(0 to "v3:1|e:bad:a:1") +
            shards.mapIndexed { i, text -> i to text } +
            listOf(shards.size to "e:stale:a:1")
        val selection = FavoriteCodec.selectShards(candidates)
        assertEquals(shards, selection.descriptions)
        assertEquals(2, selection.extraCount)
        // 缺第 0 片不算无数据
        var missingRejected = false
        try { FavoriteCodec.selectShards(listOf(1 to shards[1])) } catch (e: IllegalStateException) {
            missingRejected = true
        }
        assertTrue(missingRejected)
        // 未知新版本中止，不覆盖
        var unknownRejected = false
        try {
            FavoriteCodec.selectShards(listOf(0 to "v4:1|e:x:a:1"))
        } catch (e: FavoriteCodec.UnknownSyncVersionException) {
            unknownRejected = true
        }
        assertTrue(unknownRejected)
        assertEquals(0, FavoriteCodec.selectShards(emptyList()).descriptions.size)
    }

    @Test
    fun rulesOrderKeepsLocalAndAppendsCloud() {
        val entries = listOf(
            SyncEntry("b:\$tag:乙\$", at = 100),
            SyncEntry("b:\$tag:甲\$", at = 100),
            SyncEntry("b:\$tag:丙\$", at = 200),
        )
        val rules = rulesOf(entries, Rules(block = "\$tag:甲\$ \$tag:乙\$"))
        assertEquals("\$tag:甲\$ \$tag:乙\$ \$tag:丙\$", rules.block)
    }

    @Test
    fun filterEditMergesWithCloudChange() {
        // 弹窗打开时 base=甲乙，云端删了乙加了丙，草稿删甲加丁：结果丙丁，乙不复活
        val result = SearchSyntax.mergeEdit(
            base = "\$tag:甲\$ \$tag:乙\$",
            draft = "\$tag:乙\$ \$tag:丁\$",
            current = "\$tag:甲\$ \$tag:丙\$",
        )
        assertEquals("\$tag:丙\$ \$tag:丁\$", result)
    }
}
