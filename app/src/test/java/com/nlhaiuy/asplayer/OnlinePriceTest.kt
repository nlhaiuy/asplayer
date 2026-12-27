package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.OnlineFilters
import com.nlhaiuy.asplayer.core.OnlineWork
import com.nlhaiuy.asplayer.core.OnlineWorkDto
import com.nlhaiuy.asplayer.core.PriceRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import com.nlhaiuy.asplayer.core.mergedPrice
import com.nlhaiuy.asplayer.ui.releaseFitsOnLastLine

/** ASMRONE 价格筛选：区间语法拼装与边界、价格字段解析。 */
class OnlinePriceTest {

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
        // 预设与显示语义一致：免费/≥1000（≤1000 预设已删，旧状态以自定义芯片显示）
        assertEquals(
            listOf(null, PriceRange(null, 1), PriceRange(1000, null)),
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

    @Test fun mergedPriceFromFetched() {
        fun work(price: Long) = OnlineWork(
            id = 7, title = "t", code = "RJ7", circle = null, voices = emptyList(),
            tags = emptyList(), release = null, downloads = 0, rating = 0.0,
            ratingCount = 0, hasSubtitle = false, durationSec = 0, editions = emptyList(),
            progress = null, price = price,
        )
        // 旧缓存未知 + 补取到价格（含免费 0）：并回来
        assertEquals(990L, work(-1).mergedPrice(work(990)).price)
        assertEquals(0L, work(-1).mergedPrice(work(0)).price)
        // 已有价格不被覆盖；补取失败/仍未知/不是同一部：保持未知不冒充
        assertEquals(500L, work(500).mergedPrice(work(990)).price)
        assertEquals(-1L, work(-1).mergedPrice(null).price)
        assertEquals(-1L, work(-1).mergedPrice(work(-1)).price)
        assertEquals(-1L, work(-1).mergedPrice(work(990).copy(id = 8)).price)
    }

    @Test fun releaseFitsLastLine() {
        // 末行剩余够：同行靠右；不够：落下一行
        assertEquals(true, releaseFitsOnLastLine(400f, 1000, 200, 36))
        assertEquals(true, releaseFitsOnLastLine(764f, 1000, 200, 36))
        assertEquals(false, releaseFitsOnLastLine(765f, 1000, 200, 36))
        assertEquals(false, releaseFitsOnLastLine(1000f, 1000, 200, 36))
    }
}
