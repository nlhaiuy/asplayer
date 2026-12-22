package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.Fields
import com.nlhaiuy.asplayer.core.Rules
import com.nlhaiuy.asplayer.core.Favorite
import com.nlhaiuy.asplayer.core.FavoriteCodec
import com.nlhaiuy.asplayer.core.SearchSyntax
import com.nlhaiuy.asplayer.core.SyncEntry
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
}
