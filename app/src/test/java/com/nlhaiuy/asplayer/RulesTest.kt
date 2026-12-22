package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.Favorite
import com.nlhaiuy.asplayer.core.FavoriteCodec
import com.nlhaiuy.asplayer.core.HybridClock
import com.nlhaiuy.asplayer.core.Rules
import com.nlhaiuy.asplayer.core.SearchSyntax
import com.nlhaiuy.asplayer.core.SyncEntry
import com.nlhaiuy.asplayer.core.rulesOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {
    private val vaUuid = "2072e5eb-e1e1-5fbc-8af5-0123456789ab"

    @Test
    fun blockMatchesByIdAndAllowWins() {
        val block = SearchSyntax.parse("\$tag:甲\u001F42\$ \$va:乙\u001F$vaUuid\$ \$circle:丙\u001F1005704\$ 关键词")
        val allow = SearchSyntax.parse("\$tag:丁\u001F43\$")
        fun blocked(tagIds: List<String>, circleId: String?, voiceIds: List<String>) =
            SearchSyntax.blockedById(block, allow, tagIds, circleId, voiceIds)
        assertTrue(blocked(listOf("42"), null, emptyList()))
        assertTrue(blocked(emptyList(), "1005704", emptyList()))
        assertTrue(blocked(emptyList(), null, listOf(vaUuid)))
        assertFalse(blocked(listOf("42", "43"), null, emptyList()))
        assertFalse(blocked(listOf("99"), "71522", listOf("00000000-0000-0000-0000-000000000000")))
        // 普通关键词不参与屏蔽
        assertFalse(
            SearchSyntax.blockedById(
                SearchSyntax.parse("关键词"), emptyList(),
                listOf("42"), null, emptyList(), listOf("关键词"), "关键词", listOf("关键词"),
            )
        )
        // 还没解析到 id 的词条按名称兜底
        assertTrue(
            SearchSyntax.blockedById(
                SearchSyntax.parse("\$tag:甲\$"), emptyList(),
                emptyList(), null, emptyList(), listOf("甲"),
            )
        )
    }

    @Test
    fun rulesOnlyApplyToAsmrone() {
        assertTrue(SearchSyntax.ruleAppliesTo("asmr"))
        listOf("jp", "a18", "jasmr", "emoe", "local").forEach {
            assertFalse(it, SearchSyntax.ruleAppliesTo(it))
        }
    }

    @Test
    fun keywordsStrippedFromRuleTerms() {
        val text = "\$tag:甲\u001F42\$ 关键词 \$kw:乙\$ \$code:RJ1\$ \$-va:丙\u001F$vaUuid\$"
        assertEquals("\$tag:甲\u001F42\$ \$-va:丙\u001F$vaUuid\$", SearchSyntax.onlyRuleTerms(text))
        assertEquals("\$tag:甲\$ \$-va:丙\$", SearchSyntax.displayRuleTerms(text))
    }

    @Test
    fun blockTermStateMatchesByIdOrName() {
        val words = "\$tag:甲\u001F42\$ \$va:乙\u001F$vaUuid\$"
        assertTrue(SearchSyntax.hasRuleTerm(words, "tag", "改名后", "42"))
        assertTrue(SearchSyntax.hasRuleTerm(words, "va", "乙"))
        assertFalse(SearchSyntax.hasRuleTerm(words, "tag", "丁", "43"))
        assertEquals("\$va:乙\u001F$vaUuid\$", SearchSyntax.removeTerm(words, "tag", "甲"))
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

    @Test
    fun filterEditMergesWithCloudChange() {
        val result = SearchSyntax.mergeEdit(
            base = "\$tag:甲\$ \$tag:乙\$",
            draft = "\$tag:乙\$ \$tag:丁\$",
            current = "\$tag:甲\$ \$tag:丙\$",
        )
        assertEquals("\$tag:丙\$ \$tag:丁\$", result)
    }
}

class OrSetSyncTest {
    private val vaUuid = "2072e5eb-e1e1-5fbc-8af5-0123456789ab"
    private val vaUuid2 = "aaaaaaaa-bbbb-5ccc-8ddd-eeeeeeeeeeee"

    @Test
    fun concurrentEditsMergeAndDeletesPropagate() {
        val a = listOf(SyncEntry("f:t:1", at = 100), SyncEntry("b:t:42", at = 100))
        val b = listOf(SyncEntry("f:t:2", at = 100), SyncEntry("b:t:42", at = 200, removed = true))
        val merged = SyncEntry.merge(a, b)
        assertEquals(setOf("f:t:1", "f:t:2"), merged.filter { !it.removed }.map { it.key }.toSet())
        assertTrue(merged.first { it.key == "b:t:42" }.removed)
    }

    @Test
    fun v4BinaryCompressedRoundTrip() {
        val entries = (1..120).map { SyncEntry("b:t:$it", at = 1_700_000_000_000L + it * 1000) } +
            (1..40).map { SyncEntry("f:c:${1000000 + it}", at = 1_700_000_100_000L + it) } +
            listOf(
                SyncEntry("f:v:$vaUuid", at = 1_700_000_200_000L),
                SyncEntry("a:v:$vaUuid2", at = 1_700_000_300_000L, removed = true),
                SyncEntry("b:c:71522", at = 1_700_000_400_000L),
            )
        val shards = FavoriteCodec.encodeEntries(entries, 1_700_000_500_000L)
        assertTrue(shards.all { it.length <= FavoriteCodec.CHUNK })
        assertTrue(shards.first().startsWith("v4:"))
        assertEquals(
            SyncEntry.merge(entries, emptyList()),
            FavoriteCodec.decodeEntries(shards)?.let { SyncEntry.merge(it, emptyList()) },
        )
        // 整片压缩：163 条远小于旧文本 token 的体积
        assertTrue("shards=${shards.size}", shards.size <= 4)
        // 篡改任一片校验失败整组作废
        val tampered = shards.toMutableList().also {
            it[it.lastIndex] = it[it.lastIndex].dropLast(1) + if (it[it.lastIndex].last() == 'x') 'y' else 'x'
        }
        var rejected = false
        try { FavoriteCodec.decodeEntries(tampered) } catch (e: IllegalStateException) { rejected = true }
        assertTrue(rejected)
    }

    @Test
    fun emptyAndLocalOnlyEntriesEncodeToEmptyGroup() {
        val shards = FavoriteCodec.encodeEntries(
            listOf(SyncEntry("s:S1", "系列一", 100), SyncEntry("b:t?=甲", "甲", 100)),
            1000,
        )
        assertEquals(1, shards.size)
        assertEquals(emptyList<SyncEntry>(), FavoriteCodec.decodeEntries(shards))
    }

    @Test
    fun snapshotOnlySyncsTypedIdTerms() {
        val favorites = listOf(
            Favorite("tag", "甲", "42"),
            Favorite("va", "乙", vaUuid),
            Favorite("circle", "丙", ""),
        )
        val rules = Rules(
            block = "\$tag:甲\u001F42\$ 关键词 \$va:乙\$ \$circle:丙\u001F71522\$",
            allow = "\$tag:丁\$",
            series = mapOf("S1" to "系列一"),
        )
        val entries = SyncEntry.fromSnapshot(favorites, rules, 100)
        assertEquals(
            setOf("f:t:42", "f:v:$vaUuid", "b:t:42", "b:v?=乙", "b:c:71522", "a:t?=丁"),
            entries.map { it.key }.toSet(),
        )
        // 只有 id/uuid 条目进云端，待解析词条留本地
        assertEquals(
            setOf("f:t:42", "f:v:$vaUuid", "b:t:42", "b:c:71522"),
            FavoriteCodec.syncable(entries).map { it.key }.toSet(),
        )
    }

    @Test
    fun rulesOfKeepsLocalOrderNamesAndSeries() {
        val entries = listOf(
            SyncEntry("b:t:43", at = 100),
            SyncEntry("b:t:42", at = 100),
            SyncEntry("b:c:71522", at = 200),
            SyncEntry("b:v?=乙", "乙", at = 300),
        )
        val previous = Rules(
            block = "\$tag:甲\u001F42\$ \$tag:乙\u001F43\$",
            series = mapOf("S1" to "系列一"),
        )
        val rules = rulesOf(entries, previous)
        assertEquals("\$tag:甲\u001F42\$ \$tag:乙\u001F43\$ \$circle:#71522\u001F71522\$ \$va:乙\$", rules.block)
        assertEquals(mapOf("S1" to "系列一"), rules.series)
    }

    @Test
    fun selectShardsOldFormatOverwrittenUnknownRejected() {
        val entries = (1..80).map { SyncEntry("b:t:$it", at = 1000L + it) }
        val shards = FavoriteCodec.encodeEntries(entries, 3000)
        val candidates = listOf(0 to "v4:bad|xxxx") +
            shards.mapIndexed { i, text -> i to text } +
            listOf(shards.size to "stale")
        val selection = FavoriteCodec.selectShards(candidates)
        assertEquals(shards, selection.descriptions)
        assertEquals(2, selection.extraCount)
        // 旧格式 v2/v3 不读：空组 + 全部分片待清理覆盖
        val old = FavoriteCodec.selectShards(listOf(0 to "v3:1|e:bad:a:1", 1 to "e:bad:a:1|h:x"))
        assertEquals(0, old.descriptions.size)
        assertEquals(2, old.extraCount)
        val oldV2 = FavoriteCodec.selectShards(listOf(0 to "v2:1|t:42"))
        assertEquals(0, oldV2.descriptions.size)
        // 缺第 0 片不算无数据
        var missingRejected = false
        try { FavoriteCodec.selectShards(listOf(1 to shards[1])) } catch (e: IllegalStateException) {
            missingRejected = true
        }
        assertTrue(missingRejected)
        // 未知更新版本中止，不覆盖
        var unknownRejected = false
        try {
            FavoriteCodec.selectShards(listOf(0 to "v5:1|xxxx"))
        } catch (e: FavoriteCodec.UnknownSyncVersionException) {
            unknownRejected = true
        }
        assertTrue(unknownRejected)
        assertEquals(0, FavoriteCodec.selectShards(emptyList()).descriptions.size)
    }

    @Test
    fun hashBucketsLimitShardChurn() {
        val entries = (1..300).map { SyncEntry("b:t:$it", at = 1_700_000_000_000L + it * 60_000) }
        val before = FavoriteCodec.encodeEntries(entries, 3000)
        val changed = entries.map { if (it.key == "b:t:7") it.copy(at = 1_700_000_999_000L, removed = true) else it }
        val after = FavoriteCodec.encodeEntries(changed, 3000)
        assertEquals(before.size, after.size)
        val diff = before.indices.count { before[it] != after[it] }
        assertTrue("only bucket+check shards change, diff=$diff", diff <= 2)
    }

    @Test
    fun tombstoneGcAndHybridClock() {
        val now = 1_000_000_000_000L
        val entries = listOf(
            SyncEntry("b:t:1", at = now - SyncEntry.TOMBSTONE_RETENTION_MS - 1, removed = true),
            SyncEntry("b:t:2", at = now - 1000, removed = true),
            SyncEntry("b:t:3", at = 1),
        )
        assertEquals(setOf("b:t:2", "b:t:3"), SyncEntry.gc(entries, now).map { it.key }.toSet())
        val clock = HybridClock(1000)
        assertEquals(1001, clock.stamp(500))
        clock.observe(5000)
        assertEquals(5001, clock.stamp(600))
    }
}
