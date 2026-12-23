package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.Favorite
import com.nlhaiuy.asplayer.core.FavoriteCodec
import com.nlhaiuy.asplayer.core.HybridClock
import com.nlhaiuy.asplayer.core.CatalogItem
import com.nlhaiuy.asplayer.core.RuleTerm
import com.nlhaiuy.asplayer.core.RuleTerms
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
                listOf("42"), null, emptyList(),
            )
        )
        // 没解析到 id 的词条不参与匹配、不保留
        assertFalse(
            SearchSyntax.blockedById(
                SearchSyntax.parse("\$tag:甲\$"), emptyList(),
                listOf("42"), null, emptyList(),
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
        assertEquals("\$tag:甲\$ \$va:丙\$", SearchSyntax.displayRuleTerms(text))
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
    fun ruleTermsParseStoredKeepsOnlyIdTermsAndDedupes() {
        val text = "\$tag:甲\u001F42\$ 关键词 \$kw:乙\u001F9\$ \$va:丙\$ \$tag:甲改名\u001F42\$ \$circle:丁\u001F71522\$"
        assertEquals(
            listOf(RuleTerm("tag", "甲", "42"), RuleTerm("circle", "丁", "71522")),
            RuleTerms.parseStored(text),
        )
        assertEquals(
            "\$tag:甲\u001F42\$ \$circle:丁\u001F71522\$",
            RuleTerms.encode(RuleTerms.parseStored(text)),
        )
    }

    @Test
    fun ruleTermsAddDedupesByIdentityAndRemove() {
        val a = RuleTerm("tag", "甲", "42")
        val sameIdRenamed = RuleTerm("tag", "甲改名", "42")
        val b = RuleTerm("va", "乙", vaUuid)
        var terms = RuleTerms.add(emptyList(), a)
        terms = RuleTerms.add(terms, sameIdRenamed)
        assertEquals(listOf(a), terms)
        terms = RuleTerms.add(terms, b)
        assertEquals(listOf(a, b), terms)
        assertEquals(listOf(b), RuleTerms.remove(terms, sameIdRenamed))
    }

    @Test
    fun ruleTermsMergeAppliesDraftDeltaToCloudChange() {
        val a = RuleTerm("tag", "甲", "1")
        val b = RuleTerm("tag", "乙", "2")
        val c = RuleTerm("tag", "丙", "3")
        val d = RuleTerm("tag", "丁", "4")
        // 打开时 [甲,乙]，草稿删甲加丁；期间云端删乙加丙 -> [丙,丁]
        assertEquals(
            listOf(c, d),
            RuleTerms.merge(base = listOf(a, b), draft = listOf(b, d), current = listOf(a, c)),
        )
        // 草稿没动时云端改动原样保留
        assertEquals(
            listOf(a, c),
            RuleTerms.merge(base = listOf(a, b), draft = listOf(a, b), current = listOf(a, c)),
        )
    }

    @Test
    fun ruleTermsResolveTypedExactName() {
        val catalog = listOf(
            CatalogItem("tag", "姐妹", 91, "42"),
            CatalogItem("circle", "姐妹", 3, "71522"),
            CatalogItem("va", "某声优", 10, vaUuid),
            CatalogItem("tag", "无编号", 1, ""),
        )
        assertEquals(listOf(RuleTerm("va", "某声优", vaUuid)), RuleTerms.resolveTyped(catalog, "某声优"))
        // 跨类型同名全部返回，界面提示点联想选
        assertEquals(2, RuleTerms.resolveTyped(catalog, "姐妹").size)
        // 旧写法限定类型
        assertEquals(listOf(RuleTerm("tag", "姐妹", "42")), RuleTerms.resolveTyped(catalog, "\$tag:姐妹\$"))
        // 部分名称、未找到、无编号都不加入
        assertTrue(RuleTerms.resolveTyped(catalog, "姐").isEmpty())
        assertTrue(RuleTerms.resolveTyped(catalog, "不存在").isEmpty())
        assertTrue(RuleTerms.resolveTyped(catalog, "无编号").isEmpty())
        assertTrue(RuleTerms.resolveTyped(catalog, "  ").isEmpty())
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
    fun emptyAndNonIdEntriesEncodeToEmptyGroup() {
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
        )
        val entries = SyncEntry.fromSnapshot(favorites, rules, 100)
        // 解析不到 id 的词条直接剔除，不建条目、不留本地
        assertEquals(
            setOf("f:t:42", "f:v:$vaUuid", "b:t:42", "b:c:71522"),
            entries.map { it.key }.toSet(),
        )
        assertEquals(
            entries.map { it.key }.toSet(),
            FavoriteCodec.syncable(entries).map { it.key }.toSet(),
        )
    }

    @Test
    fun rulesOfKeepsLocalOrderAndNames() {
        val entries = listOf(
            SyncEntry("b:t:43", at = 100),
            SyncEntry("b:t:42", at = 100),
            SyncEntry("b:c:71522", at = 200),
            // 旧待解析键不还原、不保留
            SyncEntry("b:v?=乙", "乙", at = 300),
        )
        val previous = Rules(
            block = "\$tag:甲\u001F42\$ \$tag:乙\u001F43\$ \$va:未解析\$",
        )
        val rules = rulesOf(entries, previous)
        // 目录还没加载时未解析词条先留着，等目录加载完再解析/剔除，不被同步误删
        assertEquals("\$tag:甲\u001F42\$ \$tag:乙\u001F43\$ \$va:未解析\$ \$circle:#71522\u001F71522\$", rules.block)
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
        try { FavoriteCodec.selectShards(listOf(1 to "payload")) } catch (e: IllegalStateException) {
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
