package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.CoverResolutionCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverChainTest {
    @Test
    fun fallbackResolutionSharedWithDetail() {
        val cache = CoverResolutionCache()
        val chain = cache.candidates("own.jpg", listOf("original.jpg", "related.jpg"))
        assertEquals(listOf("own.jpg", "original.jpg", "related.jpg"), chain)
        assertNull(cache.resolvedFor(chain))
        assertEquals(0, cache.initialAttempt(chain))

        // 卡片端本号 404、兜底原版号成功
        cache.recordFailure("own.jpg")
        cache.recordSuccess(chain, "original.jpg")

        // 详情端同一条链：直接用已解析的兜底图，不重试本号
        assertEquals("original.jpg", cache.resolvedFor(chain))
        assertEquals(1, cache.initialAttempt(chain))
        assertTrue(cache.isFailed("own.jpg"))

        // 详情链只剩首选地址时也能查到解析结果（占位查询）
        assertEquals("original.jpg", cache.resolvedFor(listOf("own.jpg")))
    }

    @Test
    fun failedCandidatesSkippedAndDeduped() {
        val cache = CoverResolutionCache()
        val chain = cache.candidates("a.jpg", listOf("a.jpg", "", "b.jpg"))
        assertEquals(listOf("a.jpg", "b.jpg"), chain)
        cache.recordFailure("a.jpg")
        assertEquals(1, cache.initialAttempt(chain))
        cache.recordFailure("b.jpg")
        assertEquals(2, cache.initialAttempt(chain))
        // 后来成功过的地址不再算失败
        cache.recordSuccess(chain, "b.jpg")
        assertEquals(1, cache.initialAttempt(chain))
    }
}
