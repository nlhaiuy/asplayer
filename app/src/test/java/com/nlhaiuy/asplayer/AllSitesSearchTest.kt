package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.data.SeriesFailKind
import com.nlhaiuy.asplayer.data.SeriesHit
import com.nlhaiuy.asplayer.data.SeriesLookupResult
import com.nlhaiuy.asplayer.data.SeriesSiteOutcome
import com.nlhaiuy.asplayer.data.allSitesPrefill
import com.nlhaiuy.asplayer.data.allSitesWriteback
import com.nlhaiuy.asplayer.data.seriesLookupCacheable
import com.nlhaiuy.asplayer.ui.allSiteUnsureText
import com.nlhaiuy.asplayer.ui.allSitesSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 全站搜索完整版：与系列缓存双向复用的预填/写回定案、汇总行与未查准文案。
 * 系列缓存只存定案一家，喂不饱五站明细时其余站照查，未知站不当无结果。
 */
class AllSitesSearchTest {
    private val code = "RJ01528043"
    private val sites = listOf("asmr", "jp", "a18", "jasmr", "emoe")
    private fun hit(key: String) = SeriesHit(code, key, key)
    private fun found(key: String) = SeriesSiteOutcome.Found(hit(key))
    private fun missing(key: String) = SeriesSiteOutcome.Missing(key, key)
    private fun unsure(key: String) = SeriesSiteOutcome.Unsure(key, key, SeriesFailKind.TIMEOUT)

    @Test
    fun cacheAllMissingPrefillsEverySite() {
        val prefill = allSitesPrefill(sites, cachedHit = null, cacheAllMissing = true, cacheAt = 100, last = null, lastAt = 0)
        assertEquals(sites.toSet(), prefill.settled.keys)
        assertTrue(prefill.settled.values.all { it is SeriesSiteOutcome.Missing })
        assertEquals(emptyList<String>(), prefill.toQuery)
        assertEquals(sites.toSet(), prefill.fromCacheKeys)
    }

    @Test
    fun cacheFoundOnWebSitePrefillsAsmrMissingAndQueriesRest() {
        // 缓存找到 JPASMR 是定案结果，前提是 ASMRONE 已确认没有；其余三站未知照查
        val prefill = allSitesPrefill(sites, cachedHit = hit("jp"), cacheAllMissing = false, cacheAt = 100, last = null, lastAt = 0)
        assertTrue(prefill.settled["jp"] is SeriesSiteOutcome.Found)
        assertTrue(prefill.settled["asmr"] is SeriesSiteOutcome.Missing)
        assertEquals(listOf("a18", "jasmr", "emoe"), prefill.toQuery)
        assertEquals(setOf("jp", "asmr"), prefill.fromCacheKeys)
    }

    @Test
    fun cacheFoundOnAsmrQueriesOtherSites() {
        val prefill = allSitesPrefill(sites, cachedHit = hit("asmr"), cacheAllMissing = false, cacheAt = 100, last = null, lastAt = 0)
        assertTrue(prefill.settled["asmr"] is SeriesSiteOutcome.Found)
        assertEquals(listOf("jp", "a18", "jasmr", "emoe"), prefill.toQuery)
    }

    @Test
    fun lastOutcomesPrefillSettledAndQueryUnsureOrUnknown() {
        val last = mapOf(
            "asmr" to missing("asmr"),
            "jp" to found("jp"),
            "a18" to unsure("a18"),
            // jasmr 未知、emoe 已确认没有
            "emoe" to missing("emoe"),
        )
        val prefill = allSitesPrefill(sites, cachedHit = null, cacheAllMissing = false, cacheAt = 0, last = last, lastAt = 100)
        assertEquals(setOf("asmr", "jp", "emoe"), prefill.settled.keys)
        assertEquals(listOf("a18", "jasmr"), prefill.toQuery)
        assertTrue(prefill.fromCacheKeys.isEmpty())
    }

    @Test
    fun newerLastKeepsMultiHitsOverCacheSingleHit() {
        // 同站多命中只存在上次每站结果里；缓存只有定案一条，同刻/更新时不能把多命中压回一条
        val multi = SeriesSiteOutcome.Found(listOf(hit("jp"), hit("jp")))
        val last = mapOf("asmr" to missing("asmr"), "jp" to multi)
        val prefill = allSitesPrefill(sites, cachedHit = hit("jp"), cacheAllMissing = false, cacheAt = 100, last = last, lastAt = 100)
        assertEquals(2, (prefill.settled["jp"] as SeriesSiteOutcome.Found).hits.size)
        assertFalse("jp" in prefill.fromCacheKeys)
    }

    @Test
    fun newerCacheAllMissingOverridesOlderLastFound() {
        val last = mapOf("jp" to found("jp"))
        val prefill = allSitesPrefill(sites, cachedHit = null, cacheAllMissing = true, cacheAt = 200, last = last, lastAt = 100)
        assertTrue(prefill.settled.values.all { it is SeriesSiteOutcome.Missing })
        assertEquals(emptyList<String>(), prefill.toQuery)
    }

    @Test
    fun writebackNeedsEverySite() {
        // 单站重试时其余站还未知：不写系列缓存，只记每站结果
        assertNull(allSitesWriteback(code, sites, mapOf("jp" to found("jp"))))
    }

    @Test
    fun writebackAsmrUnsureDoesNotCacheOtherFound() {
        val outcomes = mapOf(
            "asmr" to unsure("asmr"),
            "jp" to found("jp"),
            "a18" to missing("a18"),
            "jasmr" to missing("jasmr"),
            "emoe" to missing("emoe"),
        )
        val result = allSitesWriteback(code, sites, outcomes)
        assertTrue(result is SeriesLookupResult.Found)
        assertEquals("jp", (result as SeriesLookupResult.Found).hit.siteKey)
        assertFalse(seriesLookupCacheable(result))
    }

    @Test
    fun writebackAllMissingIsCacheableNotFound() {
        val outcomes = sites.associateWith { missing(it) }
        val result = allSitesWriteback(code, sites, outcomes)
        assertEquals(SeriesLookupResult.NotFound, result)
        assertTrue(seriesLookupCacheable(result!!))
    }

    @Test
    fun writebackPrefersAsmrThenFixedSiteOrder() {
        val outcomes = mapOf(
            "asmr" to missing("asmr"),
            "jp" to missing("jp"),
            "a18" to found("a18"),
            "jasmr" to found("jasmr"),
            "emoe" to missing("emoe"),
        )
        val result = allSitesWriteback(code, sites, outcomes) as SeriesLookupResult.Found
        assertEquals("a18", result.hit.siteKey)
        assertTrue(seriesLookupCacheable(result))
    }

    @Test
    fun summaryTexts() {
        assertEquals(com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_sites_summary_8), allSitesSummary(0, 0, 5, 5, offline = false, hasCached = false))
        assertEquals(com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_sites_summary_7, listOf(2)), allSitesSummary(2, 0, 1, 5, offline = false, hasCached = false))
        assertEquals(com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_sites_summary_11, listOf(2)), allSitesSummary(2, 0, 0, 5, offline = false, hasCached = false))
        assertEquals(com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_sites_summary_9, listOf(1, 2)), allSitesSummary(1, 2, 0, 5, offline = false, hasCached = false))
        assertEquals(com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_sites_summary_10, listOf(5)), allSitesSummary(0, 0, 0, 5, offline = false, hasCached = false))
        assertEquals(com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_sites_summary_1), allSitesSummary(0, 0, 5, 5, offline = true, hasCached = false))
        assertEquals(
            com.nlhaiuy.asplayer.core.UiText.Join(listOf(
                com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_sites_summary_2),
                com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_sites_summary_3),
                com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_sites_summary_5, listOf(1)),
            )),
            allSitesSummary(1, 0, 3, 5, offline = true, hasCached = true),
        )
    }

    @Test
    fun unsureTextsNameTheKind() {
        assertEquals(com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_site_unsure_text_1), allSiteUnsureText(SeriesFailKind.TIMEOUT))
        assertEquals(com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_site_unsure_text_2), allSiteUnsureText(SeriesFailKind.NETWORK))
        assertEquals(com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_site_unsure_text_3), allSiteUnsureText(SeriesFailKind.HTTP))
        assertEquals(com.nlhaiuy.asplayer.core.UiText.Res(R.string.all_sites_search_all_site_unsure_text_4), allSiteUnsureText(SeriesFailKind.PARSE))
    }
}
