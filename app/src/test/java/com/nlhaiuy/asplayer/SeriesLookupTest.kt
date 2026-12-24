package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.data.OnlineException
import com.nlhaiuy.asplayer.data.SERIES_LOOKUP_TIMEOUT_MS
import com.nlhaiuy.asplayer.data.SERIES_MISSING_TTL_MS
import com.nlhaiuy.asplayer.data.SERIES_FOUND_TTL_MS
import com.nlhaiuy.asplayer.data.SeriesFailKind
import com.nlhaiuy.asplayer.data.SeriesHit
import com.nlhaiuy.asplayer.data.SeriesLookupResult
import com.nlhaiuy.asplayer.data.SeriesSiteOutcome
import com.nlhaiuy.asplayer.data.decideSeriesLookup
import com.nlhaiuy.asplayer.data.seriesCacheFresh
import com.nlhaiuy.asplayer.data.seriesFailKind
import com.nlhaiuy.asplayer.data.seriesLookupCacheable
import com.nlhaiuy.asplayer.data.seriesRetryKeys
import com.nlhaiuy.asplayer.data.seriesUnsureMessage
import java.io.IOException
import java.net.SocketTimeoutException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 系列跳转定案：五站并行、等 ASMRONE 定案，ASMRONE 没结果才跳其他站。
 * 没查准不能当作没有：全部没找到且任一站没查准是查询未完成，不缓存。
 */
class SeriesLookupTest {
    private val code = "RJ01528043"
    private fun found(key: String, name: String) =
        SeriesSiteOutcome.Found(SeriesHit(code, key, name))
    private fun missing(key: String, name: String) = SeriesSiteOutcome.Missing(key, name)
    private fun unsure(key: String, name: String, kind: SeriesFailKind = SeriesFailKind.TIMEOUT) =
        SeriesSiteOutcome.Unsure(key, name, kind)

    @Test
    fun timeoutIsUnified() {
        assertEquals(5_000L, SERIES_LOOKUP_TIMEOUT_MS)
    }

    @Test
    fun asmrFoundWinsOverOtherFound() {
        // ASMRONE 与其他站都有：跳 ASMRONE，不被先到达的其他站抢走
        val result = decideSeriesLookup(
            code, found("asmr", "ASMRONE"),
            listOf(found("jp", "JPASMR"), missing("a18", "ASMR18")),
        )
        assertTrue(result is SeriesLookupResult.Found)
        assertEquals("asmr", (result as SeriesLookupResult.Found).hit.siteKey)
        assertTrue(seriesLookupCacheable(result))
    }

    @Test
    fun asmrMissingReleasesOtherFound() {
        // ASMRONE 404 确定没有，JPASMR 找到：跳 JPASMR，结果可缓存
        val result = decideSeriesLookup(
            code, missing("asmr", "ASMRONE"),
            listOf(found("jp", "JPASMR")),
        )
        assertTrue(result is SeriesLookupResult.Found)
        assertEquals("jp", (result as SeriesLookupResult.Found).hit.siteKey)
        assertTrue(seriesLookupCacheable(result))
    }

    @Test
    fun asmrUnsureReleasesOtherFoundButDoesNotCache() {
        // ASMRONE 超时 + ASMR18 找到：等 ASMRONE 定案后跳 ASMR18，不弹窗；
        // 但不缓存，下次仍先查 ASMRONE，不把没查准锁成“ASMRONE 没有”
        val result = decideSeriesLookup(
            code, unsure("asmr", "ASMRONE"),
            listOf(found("a18", "ASMR18")),
        )
        assertTrue(result is SeriesLookupResult.Found)
        assertEquals("a18", (result as SeriesLookupResult.Found).hit.siteKey)
        assertFalse(seriesLookupCacheable(result))
    }

    @Test
    fun nothingFoundWithUnsureSiteIsUnsureWithMissingNamed() {
        // 全部没找到但 ASMRONE 超时：查询未完成可重试，不能说没有站点收录，不缓存；
        // 已确认没有的站要带出来给文案分级
        val result = decideSeriesLookup(
            code, unsure("asmr", "ASMRONE"),
            listOf(missing("jp", "JPASMR"), missing("emoe", "EMOE")),
        )
        assertTrue(result is SeriesLookupResult.Unsure)
        result as SeriesLookupResult.Unsure
        assertEquals(listOf("ASMRONE"), result.unsure.map { it.siteName })
        assertEquals(listOf("JPASMR", "EMOE"), result.missingSites)
        assertFalse(seriesLookupCacheable(result))
    }

    @Test
    fun allSitesDefinitelyMissingIsNotFoundAndCacheable() {
        val result = decideSeriesLookup(
            code, missing("asmr", "ASMRONE"),
            listOf(
                missing("jp", "JPASMR"), missing("a18", "ASMR18"),
                missing("jasmr", "JASMR"), missing("emoe", "EMOE"),
            ),
        )
        assertEquals(SeriesLookupResult.NotFound, result)
        assertTrue(seriesLookupCacheable(result))
    }

    @Test
    fun offlineIsNotCacheable() {
        assertFalse(seriesLookupCacheable(SeriesLookupResult.Offline))
    }

    @Test
    fun retryOnlyQueriesUnsureSites() {
        val prior = mapOf(
            "asmr" to missing("asmr", "ASMRONE"),
            "jp" to unsure("jp", "JPASMR"),
            "a18" to missing("a18", "ASMR18"),
            "emoe" to unsure("emoe", "EMOE", SeriesFailKind.NETWORK),
        )
        assertEquals(setOf("jp", "emoe"), seriesRetryKeys(prior))
    }

    @Test
    fun cacheFreshnessByKind() {
        val now = 10_000_000_000L
        assertTrue(seriesCacheFresh(found = true, updatedAt = now - SERIES_FOUND_TTL_MS + 1, now))
        assertFalse(seriesCacheFresh(found = true, updatedAt = now - SERIES_FOUND_TTL_MS, now))
        assertTrue(seriesCacheFresh(found = false, updatedAt = now - SERIES_MISSING_TTL_MS + 1, now))
        assertFalse(seriesCacheFresh(found = false, updatedAt = now - SERIES_MISSING_TTL_MS, now))
        assertFalse(seriesCacheFresh(found = true, updatedAt = now + 1, now))
    }

    @Test
    fun failKindClassification() {
        assertEquals(SeriesFailKind.TIMEOUT, seriesFailKind(SocketTimeoutException()))
        assertEquals(SeriesFailKind.NETWORK, seriesFailKind(IOException("dns")))
        assertEquals(SeriesFailKind.HTTP, seriesFailKind(OnlineException("请求失败（500）", 500)))
        assertEquals(SeriesFailKind.NETWORK, seriesFailKind(OnlineException("无法连接服务器")))
        assertEquals(SeriesFailKind.PARSE, seriesFailKind(OnlineException("返回内容无法识别", kind = OnlineException.Kind.PARSE)))
        assertEquals(SeriesFailKind.PARSE, seriesFailKind(IllegalStateException("?")))
    }

    @Test
    fun unsureMessageGrading() {
        // 五站全没查准且以超时/网络为主：网络异常
        val allNetwork = decideSeriesLookup(
            code, unsure("asmr", "ASMRONE", SeriesFailKind.NETWORK),
            listOf(
                unsure("jp", "JPASMR"), unsure("a18", "ASMR18"),
                unsure("jasmr", "JASMR", SeriesFailKind.HTTP),
                unsure("emoe", "EMOE", SeriesFailKind.NETWORK),
            ),
        ) as SeriesLookupResult.Unsure
        assertEquals(com.nlhaiuy.asplayer.core.UiText.Res(R.string.online_repository_network_like_1, listOf(code)), seriesUnsureMessage(allNetwork))

        // 部分没查准：点名未查准站 + 其余未收录
        val partial = decideSeriesLookup(
            code, missing("asmr", "ASMRONE"),
            listOf(unsure("jp", "JPASMR"), missing("emoe", "EMOE")),
        ) as SeriesLookupResult.Unsure
        assertEquals(
            com.nlhaiuy.asplayer.core.UiText.Join(listOf(
                com.nlhaiuy.asplayer.core.UiText.Res(R.string.online_repository_network_like_3, listOf("JPASMR")),
                com.nlhaiuy.asplayer.core.UiText.Res(R.string.online_repository_network_like_4, listOf(code)),
            )),
            seriesUnsureMessage(partial),
        )

        // 全站没查准但以 HTTP/解析为主：不冒充网络异常
        val allHttp = decideSeriesLookup(
            code, unsure("asmr", "ASMRONE", SeriesFailKind.HTTP),
            listOf(
                unsure("jp", "JPASMR", SeriesFailKind.HTTP),
                unsure("a18", "ASMR18", SeriesFailKind.PARSE),
                unsure("jasmr", "JASMR", SeriesFailKind.HTTP),
                unsure("emoe", "EMOE", SeriesFailKind.HTTP),
            ),
        ) as SeriesLookupResult.Unsure
        assertEquals(
            com.nlhaiuy.asplayer.core.UiText.Res(R.string.online_repository_network_like_2, listOf(code)),
            seriesUnsureMessage(allHttp),
        )
    }
}
