package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.CoverMetricKind
import com.nlhaiuy.asplayer.core.CoverMetrics
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 封面右下角「当前列表条件指标」：条件→种类映射与格式化（与详情同规则、0/空隐藏）。 */
class CoverMetricTest {

    @Test fun onlineOrderMapping() {
        assertEquals(CoverMetricKind.Date, CoverMetrics.onlineKind("release"))
        assertEquals(CoverMetricKind.Downloads, CoverMetrics.onlineKind("dl_count"))
        // 热门无热门/推荐分字段，找不到就不写；未知条件同理
        assertNull(CoverMetrics.onlineKind("popular"))
        assertNull(CoverMetrics.onlineKind("unknown"))
        // 进度/收藏/列表/历史无排序条件，不写
        assertNull(CoverMetrics.onlineKind(null))
        assertEquals(CoverMetricKind.Rating, CoverMetrics.onlineKind("rate_average_2dp"))
        // 价格两向都显示价格本身，不回退销量
        assertEquals(CoverMetricKind.Price, CoverMetrics.onlineKind("price"))
        assertEquals(CoverMetricKind.Price, CoverMetrics.onlineKind("price_asc"))
    }

    @Test fun priceFormatting() {
        assertEquals("¥0", CoverMetrics.price(0, "¥")?.text)
        assertEquals("¥990", CoverMetrics.price(990, "¥")?.text)
        assertEquals("¥1,100", CoverMetrics.price(1_100, "¥")?.text)
        assertEquals("¥11,000", CoverMetrics.price(11_000, "¥")?.text)
        assertEquals(CoverMetricKind.Price, CoverMetrics.price(990, "¥")?.kind)
        // -1 是旧缓存未知价格，不画（不冒充免费）
        assertNull(CoverMetrics.price(-1, "¥"))
        assertEquals("¥1,980", CoverMetrics.of(CoverMetricKind.Price, price = 1_980, yenPrefix = "¥")?.text)
    }

    @Test fun siteTabMapping() {
        assertEquals(CoverMetricKind.Date, CoverMetrics.siteKind("emoe", "release"))
        assertEquals(CoverMetricKind.Downloads, CoverMetrics.siteKind("emoe", "dl_count"))
        assertEquals(CoverMetricKind.Rating, CoverMetrics.siteKind("emoe", "rate_average_2dp"))
        // EMOE 进度/历史架无排序条件，不写；未知页签不写
        assertNull(CoverMetrics.siteKind("emoe", null))
        assertNull(CoverMetrics.siteKind("emoe", "unknown"))
        // JP 最新/最旧的日期就是排序条件；热门（post_views 未解析）与架不写
        assertEquals(CoverMetricKind.Date, CoverMetrics.siteKind("jp", "Newest"))
        assertEquals(CoverMetricKind.Date, CoverMetrics.siteKind("jp", "Oldest"))
        assertNull(CoverMetrics.siteKind("jp", "PopularWeek"))
        assertNull(CoverMetrics.siteKind("jp", "PopularMonth"))
        assertNull(CoverMetrics.siteKind("jp", "PopularYear"))
        assertNull(CoverMetrics.siteKind("jp", "PopularAll"))
        assertNull(CoverMetrics.siteKind("jp", null))
        assertNull(CoverMetrics.siteKind("jp", "unknown"))
        // ASMR18 男子向/全年齢是分类最新列表写日期；趋势/人气/评分未解析与架不写
        assertEquals(CoverMetricKind.Date, CoverMetrics.siteKind("a18", "boys"))
        assertEquals(CoverMetricKind.Date, CoverMetrics.siteKind("a18", "allages"))
        assertNull(CoverMetrics.siteKind("a18", "trend"))
        assertNull(CoverMetrics.siteKind("a18", "popularity"))
        assertNull(CoverMetrics.siteKind("a18", "rated"))
        assertNull(CoverMetrics.siteKind("a18", null))
        assertNull(CoverMetrics.siteKind("a18", "unknown"))
        // JASMR post.date 实为时长字符串，不是上传日期/播放/点赞，三页签与架都不写
        assertNull(CoverMetrics.siteKind("jasmr", "uploadDateDescending"))
        assertNull(CoverMetrics.siteKind("jasmr", "viewsDescending"))
        assertNull(CoverMetrics.siteKind("jasmr", "likesDescending"))
        assertNull(CoverMetrics.siteKind("jasmr", null))
        // 未知分区不写
        assertNull(CoverMetrics.siteKind("unknown", "release"))
    }

    @Test fun downloadsFormattingMatchesDetail() {
        assertEquals("9999", CoverMetrics.downloads(9_999, "万")?.text)
        assertEquals("1.0万", CoverMetrics.downloads(10_000, "万")?.text)
        assertEquals("1.2万", CoverMetrics.downloads(12_000, "万")?.text)
        assertEquals("1.2万", CoverMetrics.downloads(12_499, "万")?.text)
        assertEquals("1.3万", CoverMetrics.downloads(12_500, "万")?.text)
        assertEquals("2.0万", CoverMetrics.downloads(19_999, "万")?.text)
        assertEquals(CoverMetricKind.Downloads, CoverMetrics.downloads(12_000, "万")?.kind)
    }

    @Test fun downloadsZeroHidden() {
        assertNull(CoverMetrics.downloads(0, "万"))
        assertNull(CoverMetrics.downloads(-1, "万"))
    }

    @Test fun ratingFormatting() {
        assertEquals("4.8", CoverMetrics.rating(4.83)?.text)
        assertEquals("4.9", CoverMetrics.rating(4.85)?.text)
        assertEquals("5.0", CoverMetrics.rating(4.97)?.text)
        assertEquals("3.0", CoverMetrics.rating(3.0)?.text)
        assertNull(CoverMetrics.rating(0.0))
        assertNull(CoverMetrics.rating(Double.NaN))
    }

    @Test fun dateTruncationAndValidation() {
        assertEquals("2024-01-02", CoverMetrics.date("2024-01-02")?.text)
        assertEquals("2024-01-02", CoverMetrics.date("2024-01-02T03:04:05")?.text)
        assertNull(CoverMetrics.date(null))
        assertNull(CoverMetrics.date(""))
        assertNull(CoverMetrics.date("2024-1-2"))
        assertNull(CoverMetrics.date("未知日期未知日期"))
    }

    @Test fun timestampDateFormatting() {
        // 2024-01-02T00:00:00Z
        val ms = 1_704_153_600_000L
        assertEquals("2024-01-02", CoverMetrics.timestampDate(ms, ZoneId.of("UTC"))?.text)
        assertEquals("2024-01-02", CoverMetrics.timestampDate(ms, ZoneId.of("Asia/Shanghai"))?.text)
        assertNull(CoverMetrics.timestampDate(0, ZoneId.of("UTC")))
    }

    @Test fun durationFormatting() {
        assertEquals("1:02:03", CoverMetrics.durationMs(3_723_000)?.text)
        assertEquals("2:03", CoverMetrics.durationMs(123_000)?.text)
        assertNull(CoverMetrics.durationMs(0))
        assertEquals("01:23:45", CoverMetrics.durationText(" 01:23:45 ")?.text)
        assertNull(CoverMetrics.durationText(""))
        assertNull(CoverMetrics.durationText(null))
    }

    @Test fun ofDispatchesByKind() {
        val metric = CoverMetrics.of(
            CoverMetricKind.Rating, dateRaw = "2024-01-02", downloads = 12_000, rating = 4.83, wanSuffix = "万",
        )
        assertEquals(CoverMetricKind.Rating, metric?.kind)
        assertEquals("4.8", metric?.text)
        assertNull(CoverMetrics.of(CoverMetricKind.Downloads, downloads = 0, wanSuffix = "万"))
    }
}
