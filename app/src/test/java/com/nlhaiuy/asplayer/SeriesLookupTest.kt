package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.data.SERIES_LOOKUP_TIMEOUT_MS
import com.nlhaiuy.asplayer.data.SeriesHit
import com.nlhaiuy.asplayer.data.SeriesLookupResult
import com.nlhaiuy.asplayer.data.classifySeriesRace
import com.nlhaiuy.asplayer.data.seriesLookupCacheable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 系列跳转竞速：ASMRONE 优先，JPASMR 与 ASMR18 先查找到先跳，不弹选站框。
 * 没查准不能当作没有：全部没找到且任一站没查准是查询未完成，不缓存。
 */
class SeriesLookupTest {
    private fun hit(siteKey: String, siteName: String) = SeriesHit("RJ01528043", siteKey, siteName)

    @Test
    fun timeoutIsUnified() {
        assertEquals(5_000L, SERIES_LOOKUP_TIMEOUT_MS)
    }

    @Test
    fun firstFoundWinsAndJumpsDirectly() {
        // ASMRONE 确定没有，JPASMR 先查找到：直接跳 JPASMR，结果可缓存
        val result = classifySeriesRace("RJ01528043", hit("jp", "JPASMR"), emptyList())
        assertTrue(result is SeriesLookupResult.Found)
        assertEquals("jp", (result as SeriesLookupResult.Found).hit.siteKey)
        assertTrue(seriesLookupCacheable(result))
    }

    @Test
    fun asmrUnsureWithSiteFoundJumpsButDoesNotCache() {
        // ASMRONE 超时 + ASMR18 先查找到：直接跳 ASMR18，不弹窗；
        // 但不缓存，下次仍先查 ASMRONE，不把没查准锁成“ASMRONE 没有”
        val result = classifySeriesRace(
            "RJ01528043", hit("a18", "ASMR18"), listOf("ASMRONE"), priorityUnsure = true,
        )
        assertTrue(result is SeriesLookupResult.Found)
        assertEquals("a18", (result as SeriesLookupResult.Found).hit.siteKey)
        assertFalse(seriesLookupCacheable(result))
    }

    @Test
    fun nothingFoundWithUnsureSiteIsUnsureNotNotFound() {
        // 全部没找到但 ASMRONE 超时：查询未完成可重试，不能说没有站点收录，不缓存
        val result = classifySeriesRace("RJ01528043", null, listOf("ASMRONE"), priorityUnsure = true)
        assertTrue(result is SeriesLookupResult.Unsure)
        assertEquals(listOf("ASMRONE"), (result as SeriesLookupResult.Unsure).unsureSites)
        assertFalse(seriesLookupCacheable(result))
    }

    @Test
    fun webSiteUnsureIsUnsureToo() {
        // 网页站超时与 ASMRONE 一致：都没找到但 JPASMR 没查准，同样查询未完成
        val result = classifySeriesRace("RJ01528043", null, listOf("JPASMR"))
        assertTrue(result is SeriesLookupResult.Unsure)
        assertFalse(seriesLookupCacheable(result))
    }

    @Test
    fun allSitesDefinitelyMissingIsNotFoundAndCacheable() {
        // 三站都确定没有（无没查准）：才是没有站点收录，缓存 1 小时
        val result = classifySeriesRace("RJ01528043", null, emptyList())
        assertEquals(SeriesLookupResult.NotFound, result)
        assertTrue(seriesLookupCacheable(result))
    }
}
