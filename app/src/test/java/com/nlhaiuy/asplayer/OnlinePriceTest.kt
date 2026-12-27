package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.OnlineFilters
import com.nlhaiuy.asplayer.core.OnlineOrders
import com.nlhaiuy.asplayer.core.OnlineWorkDto
import com.nlhaiuy.asplayer.core.PriceRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** ASMRONE 价格页签/筛选：排序参数映射、区间语法拼装与边界、价格字段解析。 */
class OnlinePriceTest {

    @Test fun orderParams() {
        assertEquals("price" to "desc", OnlineOrders.apiParams("price"))
        assertEquals("price" to "asc", OnlineOrders.apiParams("price_asc"))
        assertEquals("release" to "desc", OnlineOrders.apiParams("release"))
        assertEquals("dl_count" to "desc", OnlineOrders.apiParams("dl_count"))
        // 价格两向共用同一页签页，切换只换方向
        assertEquals("price", OnlineOrders.pageKey("price_asc"))
        assertEquals("price", OnlineOrders.pageKey("price"))
        assertEquals("release", OnlineOrders.pageKey("release"))
        assertEquals("price_asc", OnlineOrders.togglePrice("price"))
        assertEquals("price", OnlineOrders.togglePrice("price_asc"))
    }

    @Test fun priceRangeTokens() {
        // 站内语法实测：$price:N$ 是 ≥N，$-price:N$ 是 <N
        assertEquals("\$-price:1\$", PriceRange(null, 1).tokens())
        assertEquals("\$-price:501\$", PriceRange(null, 501).tokens())
        assertEquals("\$price:1000\$ \$-price:2001\$", PriceRange(1000, 2001).tokens())
        assertEquals("\$price:2000\$", PriceRange(2000, null).tokens())
        assertEquals("", PriceRange(null, null).tokens())
        assertEquals("", PriceRange(0, null).tokens())
    }

    @Test fun priceRangeParse() {
        assertEquals(PriceRange(500, 1501), PriceRange.parse("500-1500"))
        assertEquals(PriceRange(500, null), PriceRange.parse("500-"))
        assertEquals(PriceRange(null, 1501), PriceRange.parse("-1500"))
        assertEquals(PriceRange(0, 1), PriceRange.parse("0-0"))
        assertEquals(PriceRange(500, 1501), PriceRange.parse(" 500 - 1500 "))
        assertNull(PriceRange.parse(""))
        assertNull(PriceRange.parse("-"))
        assertNull(PriceRange.parse("1000"))
        assertNull(PriceRange.parse("1500-500"))
        assertNull(PriceRange.parse("abc-def"))
    }

    @Test fun filtersMergeAndCount() {
        val f = OnlineFilters(rate = 4.5, price = PriceRange(1000, 2001))
        assertEquals(2, f.count)
        assertEquals("\$rate:4.5\$ \$price:1000\$ \$-price:2001\$", f.tokens())
        // 清除价格只动价格一项；重置回全空
        assertEquals(1, f.copy(price = null).count)
        assertEquals(0, OnlineFilters().count)
        assertEquals("", OnlineFilters().tokens())
        // 预设与显示语义一致：免费/≤1000/≥1000
        assertEquals(
            listOf(null, PriceRange(null, 1), PriceRange(null, 1001), PriceRange(1000, null)),
            OnlineFilters.PRICES,
        )
    }

    @Test fun workPriceParsing() {
        val dto = OnlineWorkDto(id = 1, title = "t", price = 1100)
        assertEquals(1100L, dto.toWork()?.price)
        // 旧缓存 JSON 没有 price 字段：默认 -1 未知，不冒充免费
        assertEquals(-1L, OnlineWorkDto(id = 1, title = "t").toWork()?.price)
        assertEquals(0L, OnlineWorkDto(id = 1, title = "t", price = 0).toWork()?.price)
    }
}
