package com.nlhaiuy.asplayer.core

import java.time.Instant
import java.time.ZoneId
import kotlin.math.floor

/** 封面右下角指标的种类：当前列表按什么条件排，角标就显示那个条件的逐作数值。 */
enum class CoverMetricKind { Date, Downloads, Rating, Duration, Price }

/**
 * 封面右下角指标（已格式化文本）。格式化全是整数拼装，不走 String.format，
 * 逐卡逐重组也便宜；调用方再 remember 缓存，文本只在数值/条件变化时重算。
 * 0/空/null 一律返回 null 不画角标，与详情信息行「>0 才显示」一致。
 */
data class CoverMetric(val kind: CoverMetricKind, val text: String)

object CoverMetrics {

    /**
     * ASMRONE 排序条件 → 指标种类。只写当前条件自己的数值：热门（popular）
     * 接口没有热门/推荐分字段，找不到就不写（不拿销量冒充）；未知条件、
     * 以及进度/收藏/播放列表/历史（order 为 null，无排序条件）同样不写。
     */
    fun onlineKind(order: String?): CoverMetricKind? = when (order) {
        "release" -> CoverMetricKind.Date
        "dl_count" -> CoverMetricKind.Downloads
        "rate_average_2dp" -> CoverMetricKind.Rating
        "price", "price_asc" -> CoverMetricKind.Price
        else -> null
    }

    /**
     * 站点分区 + 页签 → 指标种类，只写当前页签条件自己的数值，找不到就不写：
     * EMOE 最新/销量/评分有对应字段；JPASMR 最新/最旧的日期就是排序条件，
     * 热门（post_views 未解析）不写；ASMR18 男子向/全年齢是分类最新列表写日期，
     * 趋势/人气/评分的数值未解析不写；JASMR 的 post.date 实为时长字符串，
     * 不是上传日期/播放/点赞，三个页签都不写。tabKey 为 null 是收藏/历史/
     * 进度架（无排序条件），不写；未知分区/页签不写。
     */
    fun siteKind(siteKey: String, tabKey: String?): CoverMetricKind? = when (siteKey) {
        "emoe" -> when (tabKey) {
            "release" -> CoverMetricKind.Date
            "dl_count" -> CoverMetricKind.Downloads
            "rate_average_2dp" -> CoverMetricKind.Rating
            else -> null
        }
        "jp" -> when (tabKey) {
            "Newest", "Oldest" -> CoverMetricKind.Date
            else -> null
        }
        "a18" -> when (tabKey) {
            "boys", "allages" -> CoverMetricKind.Date
            else -> null
        }
        else -> null
    }

    /** 按种类从一组原始字段里取指标；各分区把自己有的字段传进来，没有的留默认。 */
    fun of(
        kind: CoverMetricKind,
        dateRaw: String? = null,
        downloads: Long = 0,
        rating: Double = 0.0,
        durationRaw: String? = null,
        wanSuffix: String = "",
        price: Long = 0,
        yenPrefix: String = "",
    ): CoverMetric? = when (kind) {
        CoverMetricKind.Date -> date(dateRaw)
        CoverMetricKind.Downloads -> downloads(downloads, wanSuffix)
        CoverMetricKind.Rating -> rating(rating)
        CoverMetricKind.Duration -> durationText(durationRaw)
        CoverMetricKind.Price -> price(price, yenPrefix)
    }

    /** 日期：取前 10 位 YYYY-MM-DD（接口可能带时间部分）；格式不对就不画。 */
    fun date(raw: String?): CoverMetric? {
        val text = raw?.trim().orEmpty()
        if (text.length < 10) return null
        val head = text.take(10)
        val shaped = head[4] == '-' && head[7] == '-' &&
            head.withIndex().all { (i, c) -> i == 4 || i == 7 || c.isDigit() }
        return if (shaped) CoverMetric(CoverMetricKind.Date, head) else null
    }

    /** 毫秒时间戳 → 本地日期 YYYY-MM-DD；0/负数（无记录）不画。 */
    fun timestampDate(ms: Long, zone: ZoneId = ZoneId.systemDefault()): CoverMetric? {
        if (ms <= 0) return null
        val d = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        val text = "${d.year}-${d.monthValue.toString().padStart(2, '0')}-${d.dayOfMonth.toString().padStart(2, '0')}"
        return CoverMetric(CoverMetricKind.Date, text)
    }

    /**
     * 销量：与详情 downloadsLabel 同规则（≥10000 用一位小数 + 万位后缀），
     * 但整数运算拼装：tenths = (value + 500) / 1000 即 %.1f 的半入舍入，无 Formatter。
     * 后缀由调用方从 strings.xml 传入，纯逻辑层不写死文案。
     */
    fun downloads(value: Long, wanSuffix: String): CoverMetric? {
        if (value <= 0) return null
        val text = if (value >= 10_000) {
            val tenths = (value + 500) / 1_000
            "${tenths / 10}.${tenths % 10}$wanSuffix"
        } else {
            value.toString()
        }
        return CoverMetric(CoverMetricKind.Downloads, text)
    }

    /** 评分：一位小数（详情 %.1f 同式）；epsilon 抵消 4.85 这类二进制表示误差，保证半入。 */
    fun rating(value: Double): CoverMetric? {
        if (value <= 0.0 || value.isNaN()) return null
        val tenths = floor(value * 10 + 0.5 + 1e-6).toInt()
        return CoverMetric(CoverMetricKind.Rating, "${tenths / 10}.${tenths % 10}")
    }

    /** 时长字符串原样（JASMR 的 duration）；空不画。 */
    fun durationText(raw: String?): CoverMetric? =
        raw?.trim()?.takeIf { it.isNotEmpty() }?.let { CoverMetric(CoverMetricKind.Duration, it) }

    /**
     * 价格（日元）：千分位拼装，前缀由调用方从 strings.xml 传入。
     * 0 是免费、是价格条件自己的数值，照常显示（与销量/评分的 0 隐藏不同）；
     * 负数是坏数据，不画。
     */
    fun price(value: Long, yenPrefix: String): CoverMetric? {
        if (value < 0) return null
        val digits = value.toString()
        val grouped = buildString {
            digits.forEachIndexed { i, c ->
                if (i > 0 && (digits.length - i) % 3 == 0) append(',')
                append(c)
            }
        }
        return CoverMetric(CoverMetricKind.Price, "$yenPrefix$grouped")
    }

    /** 时长毫秒 → Text.time 的 h:mm:ss；0 不画。 */
    fun durationMs(ms: Long): CoverMetric? =
        if (ms <= 0) null else CoverMetric(CoverMetricKind.Duration, Text.time(ms))
}
