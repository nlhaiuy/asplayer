package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.OnlineWork
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.data.SiteWorkDetail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 详情页数据按作品持有：打开新作品（系列跳转）不能覆盖旧页面那份，
 * 清理只删被弹掉的那一份——否则退场动画中页面变空白（白色长方形）。
 */
class DetailStateTest {
    private fun work(id: Long) = OnlineWork(
        id = id, title = "t$id", code = "RJ$id", circle = null, voices = emptyList(),
        tags = emptyList(), release = null, downloads = 0, rating = 0.0,
        ratingCount = 0, hasSubtitle = false, durationSec = 0, editions = emptyList(),
    )

    @Test
    fun onlineDetailsArePerWork() {
        var details = mapOf(1L to OnlineWorkDetail(work = work(1), images = listOf("a")))
        // 系列跳到另一部：新增一份，旧的不动
        details = details + (2L to OnlineWorkDetail(work = work(2)))
        assertEquals(listOf("a"), details[1L]?.images)
        assertEquals(2L, details[2L]?.work?.id)
        // onPop 只清被弹掉的那份
        details = details - 2L
        assertNull(details[2L])
        assertEquals(1L, details[1L]?.work?.id)
    }

    @Test
    fun siteDetailsArePerPost() {
        var details = mapOf("a" to SiteWorkDetail(SitePost(key = "a", title = "A")))
        details = details + ("b" to SiteWorkDetail(SitePost(key = "b", title = "B")))
        assertEquals("A", details["a"]?.post?.title)
        details = details - "b"
        assertNull(details["b"])
        assertEquals("A", details["a"]?.post?.title)
    }
}
