package com.nlhaiuy.asplayer

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.unit.dp
import com.nlhaiuy.asplayer.core.OnlineFilters
import com.nlhaiuy.asplayer.core.SiteDetail
import com.nlhaiuy.asplayer.core.SitePage
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.core.SiteQuery
import com.nlhaiuy.asplayer.core.SiteTab
import com.nlhaiuy.asplayer.data.Site
import com.nlhaiuy.asplayer.data.SiteListState
import com.nlhaiuy.asplayer.ui.FORWARD_ENTER_SCALE
import com.nlhaiuy.asplayer.ui.FORWARD_EXIT_SCALE
import com.nlhaiuy.asplayer.ui.POP_ENTER_SCALE
import com.nlhaiuy.asplayer.ui.POP_EXIT_SCALE
import com.nlhaiuy.asplayer.ui.PREDICTIVE_EXIT_SCALE
import com.nlhaiuy.asplayer.ui.TRANSITION_EASING
import com.nlhaiuy.asplayer.ui.TRANSITION_MS
import com.nlhaiuy.asplayer.ui.TabTokens
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第二批界面组件统一回归：站点真分页、搜索筛选独立、页签令牌、转场参数。 */
class Batch2Test {

    private class FakeSite : Site {
        override val key = "fake"
        override val name = "fake"
        override val searchHint = ""
        override val tabs = listOf(SiteTab("a", "甲"), SiteTab("b", "乙"))
        val calls = mutableListOf<String>()
        var slowGate: CompletableDeferred<Unit>? = null

        override suspend fun list(query: SiteQuery, tab: SiteTab, page: Int): SitePage {
            val q = when (query) {
                SiteQuery.Home -> "home"
                is SiteQuery.Search -> query.text
                is SiteQuery.Term -> query.label
            }
            synchronized(calls) { calls += "$q|${tab.key}|$page" }
            if (q == "slow") slowGate?.await()
            return SitePage(
                listOf(SitePost(key = "$q-${tab.key}-$page", url = "u", title = "$q ${tab.key} $page")),
                hasNext = page < 2,
            )
        }

        override suspend fun detail(post: SitePost): SiteDetail? = null
    }

    private fun newList(site: FakeSite) =
        SiteListState(site, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)) { false }

    @Test
    fun siteTabsHaveIndependentPagesAndEnsureDedupes() = runBlocking {
        val site = FakeSite()
        val list = newList(site)
        list.show()
        // 预组合相邻页 + 重复 ensure/选中不重复请求
        list.ensure(site.tabs[0])
        list.ensure(site.tabs[1])
        list.selectTab(site.tabs[1])
        list.ensure(site.tabs[1])
        delay(300)
        assertEquals(1, site.calls.count { it == "home|a|1" })
        assertEquals(1, site.calls.count { it == "home|b|1" })
        assertEquals(listOf("home-a-1"), list.pageFor(site.tabs[0]).items.map { it.key })
        assertEquals(listOf("home-b-1"), list.pageFor(site.tabs[1]).items.map { it.key })

        // 甲页加载下一页不影响乙页
        list.more(site.tabs[0])
        delay(300)
        assertEquals(listOf("home-a-1", "home-a-2"), list.pageFor(site.tabs[0]).items.map { it.key })
        assertEquals(listOf("home-b-1"), list.pageFor(site.tabs[1]).items.map { it.key })
        assertTrue(!list.pageFor(site.tabs[0]).hasNext)
        assertTrue(list.pageFor(site.tabs[1]).hasNext)
    }

    @Test
    fun siteLocalShelfPreservesTabPagesAndQueryChangeResets() = runBlocking {
        val site = FakeSite()
        val list = newList(site)
        list.show()
        list.ensure(site.tabs[1])
        delay(300)

        // 切收藏小分区再切回发现：各页签数据保留，不重发请求
        val fav = SitePost(key = "fav-1", url = "u", title = "收藏")
        list.showLocal(listOf(fav))
        assertEquals(listOf("fav-1"), list.items.map { it.key })
        val callsBefore = site.calls.size
        list.show(SiteQuery.Home, site.tabs[0])
        delay(200)
        assertEquals(callsBefore, site.calls.size)
        assertEquals(listOf("home-a-1"), list.pageFor(site.tabs[0]).items.map { it.key })
        assertEquals(listOf("home-b-1"), list.pageFor(site.tabs[1]).items.map { it.key })

        // 查询变了：各页重置，乙页按新查询重新加载
        list.show(SiteQuery.Search("x"), site.tabs[0])
        delay(300)
        assertEquals(listOf("x-a-1"), list.pageFor(site.tabs[0]).items.map { it.key })
        assertTrue(list.pageFor(site.tabs[1]).items.isEmpty())
        list.ensure(site.tabs[1])
        delay(300)
        assertEquals(listOf("x-b-1"), list.pageFor(site.tabs[1]).items.map { it.key })
    }

    @Test
    fun siteStaleQueryResultDoesNotOverwriteNewQuery() = runBlocking {
        val site = FakeSite()
        site.slowGate = CompletableDeferred()
        val list = newList(site)
        list.show(SiteQuery.Search("slow"), site.tabs[0])
        delay(100)
        list.show(SiteQuery.Search("fast"), site.tabs[0])
        delay(300)
        assertEquals(listOf("fast-a-1"), list.pageFor(site.tabs[0]).items.map { it.key })
        // 旧查询请求这时才回来：结果丢弃，不覆盖
        site.slowGate?.complete(Unit)
        delay(300)
        assertEquals(listOf("fast-a-1"), list.pageFor(site.tabs[0]).items.map { it.key })
    }

    @Test
    fun searchFilterStatesAreIndependentPerDestination() {
        val states = OnlineSearchStates()
        val root = OnlineSearchState(order = "popular", subtitleOnly = true, filters = OnlineFilters(rate = 4.0))
        // 搜索目的地 1 改排序/筛选，不影响根部快照与目的地 2
        states.update(1L, root) { it.copy(order = "dl_count", filters = OnlineFilters(sell = 1000)) }
        assertEquals("popular", root.order)
        assertEquals("dl_count", states.peek(1L)?.order)
        assertEquals(root, states.stateOf(2L, root))
        states.update(2L, root) { it.copy(subtitleOnly = false) }
        assertEquals(true, states.peek(1L)?.subtitleOnly)
        assertEquals(false, states.peek(2L)?.subtitleOnly)
        // 目的地移除后清理，再打开按新默认值
        states.close(1L)
        assertEquals(root, states.stateOf(1L, root))
    }

    @Test
    fun tabTokensAndTransitionParametersAreUnified() {
        assertEquals(32.dp, TabTokens.height)
        assertEquals(52.dp, TabTokens.rowHeight)
        assertEquals(16.dp, TabTokens.horizontalPadding)
        assertEquals(300, TRANSITION_MS)
        assertEquals(0.8f, FORWARD_ENTER_SCALE, 0.001f)
        assertEquals(1.1f, FORWARD_EXIT_SCALE, 0.001f)
        assertEquals(1.1f, POP_ENTER_SCALE, 0.001f)
        assertEquals(0.8f, POP_EXIT_SCALE, 0.001f)
        assertEquals(0.9f, PREDICTIVE_EXIT_SCALE, 0.001f)
        assertEquals(FastOutSlowInEasing, TRANSITION_EASING)
    }
}
