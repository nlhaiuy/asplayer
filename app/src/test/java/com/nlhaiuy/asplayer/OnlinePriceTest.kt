package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.OnlineFilters
import com.nlhaiuy.asplayer.core.OnlineWorkDto
import com.nlhaiuy.asplayer.core.PriceRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import com.nlhaiuy.asplayer.ui.ageFitsOnLastLine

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
        // 下限 0 归一掉：「0-0」与「-0」同为只看免费，与免费预设同一值
        assertEquals(PriceRange(null, 1), PriceRange.parse("0-0"))
        assertEquals(PriceRange(null, 1), PriceRange.parse("-0"))
        assertEquals(PriceRange(null, 1501), PriceRange.parse("0-1500"))
        // 「0-」恒真：解析为两侧不限，归一后为不限（null）
        assertEquals(PriceRange(null, null), PriceRange.parse("0-"))
        assertNull(PriceRange.parse("0-")?.normalized())
        assertNull(PriceRange(0, null).normalized())
        assertNull(PriceRange(null, null).normalized())
        assertEquals(PriceRange(null, 1), PriceRange(0, 1).normalized())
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
        // 恒真条件等同不限：价格「0-」、评分 ≥0 都不计数、不下发过滤词
        assertEquals(0, OnlineFilters(price = PriceRange(0, null)).count)
        assertEquals("", OnlineFilters(price = PriceRange(0, null)).tokens())
        assertEquals(0, OnlineFilters(price = PriceRange(null, null)).count)
        assertEquals(0, OnlineFilters(rate = 0.0).count)
        assertEquals("", OnlineFilters(rate = 0.0).tokens())
        // 只看免费是真筛选：计数且下发
        assertEquals(1, OnlineFilters(price = PriceRange(0, 1)).count)
        assertEquals("\$-price:1\$", OnlineFilters(price = PriceRange(0, 1)).tokens())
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

    @Test fun ageFitsLastLine() {
        // 末行剩余够：同行靠右；不够：落下一行
        assertEquals(true, ageFitsOnLastLine(400f, 1000, 200, 36))
        assertEquals(true, ageFitsOnLastLine(764f, 1000, 200, 36))
        assertEquals(false, ageFitsOnLastLine(765f, 1000, 200, 36))
        assertEquals(false, ageFitsOnLastLine(1000f, 1000, 200, 36))
    }
}
