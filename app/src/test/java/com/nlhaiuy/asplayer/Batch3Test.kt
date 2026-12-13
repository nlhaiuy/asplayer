package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.Extra
import com.nlhaiuy.asplayer.core.ExtraKind
import com.nlhaiuy.asplayer.core.SiteDetail
import com.nlhaiuy.asplayer.core.SitePage
import com.nlhaiuy.asplayer.core.SitePost
import com.nlhaiuy.asplayer.core.SiteQuery
import com.nlhaiuy.asplayer.core.SiteTab
import com.nlhaiuy.asplayer.core.Track
import com.nlhaiuy.asplayer.data.CachedSiteList
import com.nlhaiuy.asplayer.data.LocalExtraRow
import com.nlhaiuy.asplayer.data.LocalSnapshotDiff
import com.nlhaiuy.asplayer.data.LocalTrackRow
import com.nlhaiuy.asplayer.data.MIGRATION_2_3
import com.nlhaiuy.asplayer.data.Site
import com.nlhaiuy.asplayer.data.SiteCachePolicy
import com.nlhaiuy.asplayer.data.SiteListCache
import com.nlhaiuy.asplayer.data.SiteListState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第三批回归：本地库 Room 增量、站点列表缓存、迁移版本。 */
class Batch3Test {

    @Test
    fun migrationIsAdditiveVersionStep() {
        assertEquals(2, MIGRATION_2_3.startVersion)
        assertEquals(3, MIGRATION_2_3.endVersion)
    }

    @Test
    fun localDiffOnlyChangedAndDeleted() {
        val a = LocalTrackRow.of(Track(uri = "a", title = "甲"))
        val b = LocalTrackRow.of(Track(uri = "b", title = "乙"))
        val b2 = LocalTrackRow.of(Track(uri = "b", title = "乙改"))
        val c = LocalTrackRow.of(Track(uri = "c", title = "丙"))
        assertEquals(listOf(b2, c), LocalSnapshotDiff.changedTracks(listOf(a, b), listOf(b2, c)))
        assertEquals(listOf("a"), LocalSnapshotDiff.deletedTracks(listOf(a, b), listOf(b2, c)))
        val e1 = LocalExtraRow.of(Extra(uri = "e1", name = "1.jpg", kind = ExtraKind.IMAGE))
        val e2 = LocalExtraRow.of(Extra(uri = "e2", name = "2.jpg", kind = ExtraKind.IMAGE))
        assertEquals(listOf(e2), LocalSnapshotDiff.changedExtras(listOf(e1), listOf(e1, e2)))
        assertEquals(listOf("e1"), LocalSnapshotDiff.deletedExtras(listOf(e1), listOf(e2)))
        // 行往返不丢字段
        assertEquals("乙改", b2.toTrack()?.title)
    }

    @Test
    fun siteCacheKeysIsolateSiteQueryTab() {
        val home = SiteCachePolicy.cacheKey("jp", SiteQuery.Home, "a")
        assertFalse(home == SiteCachePolicy.cacheKey("a18", SiteQuery.Home, "a"))
        assertFalse(home == SiteCachePolicy.cacheKey("jp", SiteQuery.Search("x"), "a"))
        assertFalse(home == SiteCachePolicy.cacheKey("jp", SiteQuery.Home, "b"))
        assertFalse(
            SiteCachePolicy.cacheKey("jp", SiteQuery.Term("tag/x", "标签"), "a") ==
                SiteCachePolicy.cacheKey("jp", SiteQuery.Search("x"), "a")
        )
        val now = 1_000_000_000L
        assertTrue(SiteCachePolicy.isFresh(now - 60_000, now))
        assertFalse(SiteCachePolicy.isFresh(now - SiteCachePolicy.FRESH_MS - 1, now))
    }

    private class FakeCache : SiteListCache {
        val map = mutableMapOf<String, CachedSiteList>()
        override suspend fun load(cacheKey: String) = map[cacheKey]
        override suspend fun save(
            cacheKey: String, site: String, query: SiteQuery, tabKey: String,
            items: List<SitePost>, page: Int, hasNext: Boolean,
        ) {
            map[cacheKey] = CachedSiteList(items, page, hasNext, System.currentTimeMillis())
        }
    }

    private class FakeSite(var fail: Boolean = false) : Site {
        override val key = "fake"
        override val name = "fake"
        override val searchHint = ""
        override val tabs = listOf(SiteTab("a", "甲"))
        var calls = 0
        override suspend fun list(query: SiteQuery, tab: SiteTab, page: Int): SitePage {
            calls++
            if (fail) throw RuntimeException("网络失败")
            return SitePage(listOf(SitePost(key = "net-$page", url = "u", title = "网络$page")), hasNext = false)
        }
        override suspend fun detail(post: SitePost): SiteDetail? = null
    }

    private fun post(key: String) = SitePost(key = key, url = "u", title = key)

    @Test
    fun freshCacheShowsWithoutNetwork() = runBlocking {
        val site = FakeSite()
        val cache = FakeCache()
        cache.map[SiteCachePolicy.cacheKey("fake", SiteQuery.Home, "a")] =
            CachedSiteList(listOf(post("cached")), page = 1, hasNext = true, updatedAt = System.currentTimeMillis())
        val list = SiteListState(site, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), { false }, cache)
        list.show()
        delay(200)
        assertEquals(0, site.calls)
        assertEquals(listOf("cached"), list.items.map { it.key })
        assertTrue(list.hasNext)
    }

    @Test
    fun staleCacheRefreshesAndSaves() = runBlocking {
        val site = FakeSite()
        val cache = FakeCache()
        val key = SiteCachePolicy.cacheKey("fake", SiteQuery.Home, "a")
        cache.map[key] = CachedSiteList(
            listOf(post("old")), page = 2, hasNext = true,
            updatedAt = System.currentTimeMillis() - SiteCachePolicy.FRESH_MS - 1,
        )
        val list = SiteListState(site, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), { false }, cache)
        list.show()
        delay(300)
        assertEquals(1, site.calls)
        assertEquals(listOf("net-1"), list.items.map { it.key })
        assertEquals(listOf("net-1"), cache.map[key]?.items?.map { it.key })
    }

    @Test
    fun refreshFailureKeepsCachedList() = runBlocking {
        val site = FakeSite(fail = true)
        val cache = FakeCache()
        cache.map[SiteCachePolicy.cacheKey("fake", SiteQuery.Home, "a")] =
            CachedSiteList(listOf(post("cached")), page = 1, hasNext = false, updatedAt = System.currentTimeMillis())
        val list = SiteListState(site, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), { false }, cache)
        list.show()
        delay(200)
        list.refresh(site.tabs[0])
        delay(300)
        assertEquals(listOf("cached"), list.items.map { it.key })
        assertEquals("网络失败", list.error)
    }
}
