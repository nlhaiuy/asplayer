package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.CatalogItem
import com.nlhaiuy.asplayer.core.OnlineKinds
import org.junit.Assert.assertEquals
import org.junit.Test

/** 目录联想一遍扫描版：次序须与旧三遍扫描一致（类型序、前缀优先、计数降序、同键保原序）。 */
class SuggestTest {
    private val catalog = listOf(
        CatalogItem("va", "xalpha", 100, "1"),
        CatalogItem("tag", "Alpha", 5, "2"),
        CatalogItem("tag", "beta alpha", 50, "3"),
        CatalogItem("tag", "alphabet", 5, "4"),
        CatalogItem("circle", "ALPHA circle", 1, "5"),
        CatalogItem("kw", "alpha", 999, "6"),
        CatalogItem("va", "alpha va", 2, "7"),
        CatalogItem("tag", "unrelated", 999, "8"),
    )

    @Test
    fun suggestKeepsKindOrderPrefixAndCount() {
        val result = OnlineKinds.suggest(catalog, "alpha", 4)
        assertEquals(listOf("2", "4", "3", "7", "1", "5"), result.map { it.id })
    }

    @Test
    fun catalogItemPrecomputesLowerName() {
        // 目录构建时预存小写名，联想扫描不再逐项 lowercase（审计 10）
        assertEquals("alpha", CatalogItem("tag", "Alpha", 5, "2").lowerName)
        assertEquals("alpha circle", CatalogItem("circle", "ALPHA circle", 1, "5").lowerName)
        assertEquals("姐妹", CatalogItem("tag", "姐妹", 91, "42").lowerName)
    }

    @Test
    fun suggestLimitIsPerKindAndBlankIsEmpty() {
        assertEquals(listOf("2", "7", "5"), OnlineKinds.suggest(catalog, "alpha", 1).map { it.id })
        assertEquals(emptyList<CatalogItem>(), OnlineKinds.suggest(catalog, "  ", 4))
    }
}
